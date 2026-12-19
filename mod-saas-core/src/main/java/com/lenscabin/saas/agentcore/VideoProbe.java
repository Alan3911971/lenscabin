package com.lenscabin.saas.agentcore;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 视频内容检测：调外部 Python 探针读字幕 / 音轨，带文件缓存。
 *
 * <h3>为什么检测能力要做在这里，而不是继续算了</h3>
 * 放行台原先给视频扣「无字幕 +10」「未提供字幕文本 +10」，但这两条从来是
 * **硬编码假设**（hasSubtitle 不传就当没有），不是检测结果。规矩 256 说得很清楚：
 * 「未能检测」不等于「检测为不合格」。
 *
 * <h3>实测推翻的前序结论</h3>
 * 之前记的结论是「生产没有可用 ffmpeg ⇒ 无法检测 mp4」。
 * 2026-10-31 复核：**生产 OpenCV（cv2）能直接解码 mp4**，tesseract 4.1.1
 * 带 chi_sim 语言包也在。**不需要装任何东西**，检测能力当场可用。
 *
 * <h3>为什么必须缓存</h3>
 * 单个视频 8 帧 OCR 约 3.7~3.9 秒。9 条视频串行接近 35 秒，HTTP 请求会超时。
 * 结果按「视频绝对路径的 MD5」落文件缓存，之后毫秒级返回。
 * 缓存是可重建的派生数据，**不是业务真源**，丢了大不了重算。
 *
 * <h3>降级原则</h3>
 * 探测失败（python 不在 / cv2 没装 / 超时 / JSON 解析不出）一律返回
 * {@code detected=false}，调用方把它当成「未检测」而非「不合格」。
 * 反过来——把失败当成「无字幕」——正是这次要修的那个毛病。
 */
public class VideoProbe {

    /** 生产探针脚本绝对路径 */
    public static final String DEFAULT_SCRIPT = "/opt/lenscabin/tools/video_subtitle_probe.py";
    public static final String DEFAULT_PYTHON = "python3";
    public static final String DEFAULT_CACHE_DIR = "/opt/lenscabin/var/video_probe";

    private final String script;
    private final String python;
    private final Path cacheDir;
    private final long timeoutMs;

    public VideoProbe() {
        this(DEFAULT_SCRIPT, DEFAULT_PYTHON, DEFAULT_CACHE_DIR, 60_000L);
    }

    public VideoProbe(String script, String python, String cacheDir, long timeoutMs) {
        this.script = script;
        this.python = python;
        this.cacheDir = Paths.get(cacheDir);
        this.timeoutMs = timeoutMs;
    }

    // ── 结果 ─────────────────────────────────────────────────────────────

    /** 一条视频的检测结果 */
    public static final class Result {
        /** 探针本身是否跑成功。**false 表示「没检测」，不代表「没字幕」 */
        public final boolean detected;
        public final boolean hasSubtitle;
        public final boolean hasAudio;
        public final double durationSec;
        public final int width;
        public final int height;
        /** 失败或判定的说明，页面上要显示给人看 */
        public final String note;

        public Result(boolean detected, boolean hasSubtitle, boolean hasAudio,
                      double durationSec, int width, int height, String note) {
            this.detected = detected;
            this.hasSubtitle = hasSubtitle;
            this.hasAudio = hasAudio;
            this.durationSec = durationSec;
            this.width = width;
            this.height = height;
            this.note = note;
        }

        /** 未检测：所有索引值都不可信，只能带着 note 一起返回 */
        static Result unknown(String note) {
            return new Result(false, false, false, 0, 0, 0, note);
        }

        public Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("detected", detected);
            m.put("hasSubtitle", hasSubtitle);
            m.put("hasAudio", hasAudio);
            m.put("durationSec", durationSec);
            m.put("note", note);
            return m;
        }
    }

    // ── 单条 ─────────────────────────────────────────────────────────────

    /**
     * 探测一个视频。先查缓存，缓存没有才调 Python。
     * 任何异常都兜住 —— 探测能力不可用不应该影响放行台列出来给人看。
     */
    public Result probe(String absPath) {
        if (absPath == null || absPath.isEmpty()) {
            return Result.unknown("视频路径为空");
        }
        File f = new File(absPath);
        if (!f.isFile()) {
            return Result.unknown("文件不存在: " + absPath);
        }
        try {
            Path cache = cacheFile(absPath);
            String cached = readCache(cache, f.lastModified());
            if (cached != null) {
                Result r = parse(cached);
                if (r != null && r.detected) return r;
            }
            String raw = runProbe(absPath);
            if (raw == null) return Result.unknown("探针无输出");
            writeCache(cache, raw);
            Result r = parse(raw);
            return r == null ? Result.unknown("探针输出无法解析") : r;
        } catch (Exception e) {
            return Result.unknown("检测异常: " + msg(e));
        }
    }

    private String runProbe(String absPath) {
        try {
            ProcessBuilder pb = new ProcessBuilder(python, script, absPath);
            pb.redirectErrorStream(true);
            Process p = pb.start();
            boolean done = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!done) {
                p.destroyForcibly();
                return null;
            }
            byte[] out = p.getInputStream().readAllBytes();
            return new String(out, StandardCharsets.UTF_8).trim();
        } catch (Exception e) {
            return null;
        }
    }

    // ── 批量（并发）───────────────────────────────────────────────────────

    /**
     * 并发探测。单条约 3.7s，串行 9 条会到 33s；4 并发能压到一轮的时间量级。
     * 任一条失败不影响其它条，各自返回未检测。
     */
    public Map<String, Result> probeAll(List<String> absPaths) {
        Map<String, Result> out = new ConcurrentHashMap<>();
        if (absPaths == null || absPaths.isEmpty()) return out;
        int n = Math.min(4, absPaths.size());
        ExecutorService pool = Executors.newFixedThreadPool(n, new NamedThreadFactory());
        try {
            List<Future<?>> fs = new ArrayList<>();
            for (String p : absPaths) {
                fs.add(pool.submit(() -> out.put(p, probe(p))));
            }
            for (Future<?> fu : fs) {
                try {
                    fu.get(Math.max(timeoutMs, 30_000L) * 2, TimeUnit.MILLISECONDS);
                } catch (Exception ignore) {
                    // 单条超时：out 里没有它就是没检测，够用了
                }
            }
        } finally {
            pool.shutdownNow();
        }
        // 保证顺序与入参一致，方便调用方按 index 取
        Map<String, Result> ordered = new LinkedHashMap<>();
        for (String p : absPaths) {
            Result r = out.get(p);
            ordered.put(p, r == null ? Result.unknown("检测未完成") : r);
        }
        return ordered;
    }

    private static final class NamedThreadFactory implements ThreadFactory {
        private final AtomicInteger i = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "video-probe-" + i.getAndIncrement());
            t.setDaemon(true);
            return t;
        }
    }

    // ── 缓存 ─────────────────────────────────────────────────────────────

    private Path cacheFile(String absPath) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] d = md.digest(absPath.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder();
        for (byte b : d) sb.append(String.format("%02x", b));
        Files.createDirectories(cacheDir);
        return cacheDir.resolve(sb + ".json");
    }

    /** 缓存仅在「比视频文件新」时有效 —— 视频被重新生成后旧的检测结论就作废 */
    private String readCache(Path cache, long srcMtime) {
        try {
            if (!Files.isRegularFile(cache)) return null;
            if (Files.getLastModifiedTime(cache).toMillis() < srcMtime) return null;
            return new String(Files.readAllBytes(cache), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    private void writeCache(Path cache, String raw) {
        try {
            Files.write(cache, raw.getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignore) {
            // 缓存写失败不阻断：重算一遍而已
        }
    }

    // ── 极简 JSON 解析 ────────────────────────────────────────────────────
    // 探针输出形如 [{"path":"...","ok":true,"durationSec":10.04,
    //   "width":1088,"height":1920,"hasAudio":false,"subtitle":false,
    //   "words":[],"reason":null}]
    // 只为这一个固定结构服务，不引 Jackson/Gson：agentcore 保持零第三方依赖。

    /** 解析探针输出。可单测的方法写成了 static 包级可见 */
    static Result parse(String json) {
        if (json == null || json.isEmpty()) return null;
        String arr = json.trim();
        if (arr.startsWith("[")) arr = arr.substring(1);
        int end = arr.lastIndexOf(']');
        if (end >= 0) arr = arr.substring(0, end);
        arr = arr.trim();
        if (!arr.startsWith("{")) return null;
        int objEnd = arr.indexOf('}');
        if (objEnd < 0) return null;

        Boolean ok = bool(arr, "ok");
        if (ok == null || !ok) {
            return Result.unknown(strVal(arr, "reason"));
        }
        Double dur = num(arr, "durationSec");
        if (dur == null) return Result.unknown("探针未返回时长");
        Boolean sub = bool(arr, "subtitle");
        Boolean audio = bool(arr, "hasAudio");
        if (sub == null) return Result.unknown("探针未返回字幕结论");
        // hasAudio 缺失不算失败：音轨有无不是放行与否的决定性依据
        return new Result(true, sub, Boolean.TRUE.equals(audio),
                dur, (int) numOrDefault(arr, "width", 0),
                (int) numOrDefault(arr, "height", 0),
                strVal(arr, "reason"));
    }

    private static Boolean bool(String obj, String key) {
        String v = rawVal(obj, key);
        if (v == null) return null;
        if ("true".equals(v)) return Boolean.TRUE;
        if ("false".equals(v)) return Boolean.FALSE;
        return null;
    }

    private static Double num(String obj, String key) {
        String v = rawVal(obj, key);
        if (v == null || "null".equals(v)) return null;
        try {
            return Double.valueOf(v);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static double numOrDefault(String obj, String key, double def) {
        Double d = num(obj, key);
        return d == null ? def : d;
    }

    private static String strVal(String obj, String key) {
        String v = rawVal(obj, key);
        if (v == null || "null".equals(v)) return null;
        return unescape(v);
    }

    /** 取某个 key 的原始字面量（不含外引号），够用的前提是这个 JSON 由我们自己写 */
    private static String rawVal(String obj, String key) {
        String needle = "\"" + key + "\"";
        int ki = obj.indexOf(needle);
        if (ki < 0) return null;
        int colon = obj.indexOf(':', ki + needle.length());
        if (colon < 0) return null;
        int i = colon + 1;
        while (i < obj.length() && Character.isWhitespace(obj.charAt(i))) i++;
        if (i >= obj.length()) return null;
        char c = obj.charAt(i);
        if (c == '"') {
            int e = obj.indexOf('"', i + 1);
            return e < 0 ? null : obj.substring(i + 1, e);
        }
        int e = i;
        while (e < obj.length() && ",}]".indexOf(obj.charAt(e)) < 0
                && !Character.isWhitespace(obj.charAt(e))) e++;
        return obj.substring(i, e);
    }

    private static String unescape(String s) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(i + 1);
                switch (n) {
                    case 'n': b.append('\n'); i++; break;
                    case 't': b.append('\t'); i++; break;
                    case 'r': b.append('\r'); i++; break;
                    case '"': b.append('"'); i++; break;
                    case '\\': b.append('\\'); i++; break;
                    case '/': b.append('/'); i++; break;
                    default: b.append(c);
                }
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    private static String msg(Exception e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }

    /** 不可变的空结果，给「根本没有视频」的场景兜底 */
    public static final Result NONE = Result.unknown("无视频文件");

    static {
        // 触发静态初始化顺序，避免 NONE 被误用为 null
        assert NONE != null;
        Collections.emptyList();
    }
}

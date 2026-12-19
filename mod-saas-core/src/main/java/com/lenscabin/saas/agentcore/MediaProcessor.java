package com.lenscabin.saas.agentcore;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 视频抽帧 / 语音转写的外部进程封装。
 *
 * <p>── 为什么走 python 脚本而不是纯 Java（2026-11-04 从生产包取回，此前 git 丢失）
 * ─────────────────────────────────────────────────────────────
 * 抽帧要解码 mp4、转写要跑 ASR，这两件事生产上已由
 * {@code /opt/lenscabin/tools/app_media.py} 实现（脚本内用 cv2 解帧、调云端 ASR）。
 * Java 侧只负责「起进程、超时兜底、解析最后一行 JSON」，不重复造轮子。
 *
 * <p>三个必须守住的约束：
 * <ol>
 *   <li><b>超时必须自己兜底</b>：{@code waitFor(timeout)} 返回 false 就
 *       {@code destroyForcibly()}，否则一个卡死的解码进程会把门店的开单线程吃住；</li>
 *   <li><b>只认最后一行 JSON</b>：脚本调试输出可能夹带其他内容，逐行扫、取最后一个
 *       {@code {...}}，别假设 stdout 干净；</li>
 *   <li><b>任何异常都转成 {@code fail(...)}</b>，绝不向上抛——调用方是 App 接口，
 *       要的是「抽帧失败：原因」这种可展示的文案，不是 500。</li>
 * </ol>
 *
 * <p>实测耗时：4 帧抽帧 ~2-6s（45s 超时余量充足）；60 秒内录音转写 ~10-30s
 * （故默认给 90s，控制器侧给到 150s）。
 */
public class MediaProcessor {

    public static final String DEFAULT_SCRIPT = "/opt/lenscabin/tools/app_media.py";
    public static final String DEFAULT_PYTHON = "python3";
    /** 默认抽帧数：4 帧足够覆盖验光单的上下半部分，再多只是烧 token。 */
    public static final int DEFAULT_FRAME_COUNT = 4;

    private static final ObjectMapper JSON = new ObjectMapper();

    private final String script;
    private final String python;
    private final long frameTimeoutMs;
    private final long asrTimeoutMs;

    public MediaProcessor() {
        this(DEFAULT_SCRIPT, DEFAULT_PYTHON, 45_000L, 90_000L);
    }

    public MediaProcessor(String script, String python, long frameTimeoutMs, long asrTimeoutMs) {
        this.script = script;
        this.python = python;
        this.frameTimeoutMs = frameTimeoutMs;
        this.asrTimeoutMs = asrTimeoutMs;
    }

    /**
     * 按时间均匀抽帧。
     *
     * @param videoAbsPath 视频绝对路径（服务器本地路径，不是 URL）
     * @param outDirAbs    帧输出目录绝对路径（不存在时由脚本创建）
     * @param count        期望帧数，非法值按默认 4，上限 8
     */
    public FramesResult extractFrames(String videoAbsPath, String outDirAbs, int count) {
        if (videoAbsPath == null || videoAbsPath.isEmpty()) {
            return FramesResult.fail("视频路径为空");
        }
        if (!new File(videoAbsPath).isFile()) {
            return FramesResult.fail("视频文件不存在: " + videoAbsPath);
        }
        if (script == null || !new File(script).isFile()) {
            return FramesResult.fail("抽帧脚本缺失: " + script);
        }
        int n = (count <= 0) ? DEFAULT_FRAME_COUNT : Math.min(8, count);
        String raw = run(frameTimeoutMs, python, script, "frames", videoAbsPath, outDirAbs, String.valueOf(n));
        if (raw == null) {
            return FramesResult.fail("抽帧超时或无输出");
        }
        try {
            JsonNode node = JSON.readTree(raw);
            if (!node.path("ok").asBoolean(false)) {
                return FramesResult.fail(node.path("error").asText("抽帧失败"));
            }
            List<String> paths = new ArrayList<>();
            for (JsonNode f : node.path("frames")) {
                String p = f.path("path").asText("");
                if (!p.isEmpty()) {
                    paths.add(p);
                }
            }
            if (paths.isEmpty()) {
                return FramesResult.fail("抽帧结果为空");
            }
            return FramesResult.ok(paths, node.path("duration").asDouble(0));
        } catch (Exception e) {
            return FramesResult.fail("抽帧输出无法解析: " + msg(e));
        }
    }

    /** 语音转写：返回文本 + 音频时长 + ASR 耗时。 */
    public AsrResult transcribe(String audioAbsPath) {
        if (audioAbsPath == null || audioAbsPath.isEmpty()) {
            return AsrResult.fail("音频路径为空");
        }
        if (!new File(audioAbsPath).isFile()) {
            return AsrResult.fail("音频文件不存在: " + audioAbsPath);
        }
        String raw = run(asrTimeoutMs, python, script, "asr", audioAbsPath);
        if (raw == null) {
            return AsrResult.fail("语音转写超时（长录音请控制在 60 秒内）");
        }
        try {
            JsonNode node = JSON.readTree(raw);
            if (!node.path("ok").asBoolean(false)) {
                return AsrResult.fail(node.path("error").asText("转写失败"));
            }
            String text = node.path("text").asText("");
            if (text == null || text.trim().isEmpty()) {
                return AsrResult.fail("没有识别到语音内容，请重录");
            }
            return AsrResult.ok(text.trim(),
                    node.path("duration").asDouble(0),
                    node.path("cost_ms").asLong(0));
        } catch (Exception e) {
            return AsrResult.fail("转写输出无法解析: " + msg(e));
        }
    }

    /**
     * 起子进程并在超时内收集 stdout；超时强杀返回 null。
     * stderr 直接丢 /dev/null——脚本的进度日志对业务无意义，混进 stdout 反而干扰解析。
     */
    private String run(long timeoutMs, String... cmd) {
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            pb.redirectErrorStream(false);
            File devNull = new File("/dev/null");
            if (devNull.exists()) {
                pb.redirectError(ProcessBuilder.Redirect.to(devNull));
            }
            Process p = pb.start();
            boolean done = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            if (!done) {
                p.destroyForcibly();
                return null;
            }
            byte[] out = p.getInputStream().readAllBytes();
            String s = new String(out, StandardCharsets.UTF_8);
            String picked = null;
            for (String line : s.split("\\R")) {
                String t = line.trim();
                if (t.startsWith("{") && t.endsWith("}")) {
                    picked = t;
                }
            }
            return picked;
        } catch (Exception e) {
            return null;
        }
    }

    private static String msg(Exception e) {
        String m = e.getMessage();
        return (m == null) ? e.getClass().getSimpleName() : m;
    }

    /** 抽帧结果。ok=false 时 error 一定非空，可直接展示给 App。 */
    public static class FramesResult {
        public final boolean ok;
        public final String error;
        public final List<String> frames;
        public final double duration;

        private FramesResult(boolean ok, String error, List<String> frames, double duration) {
            this.ok = ok;
            this.error = error;
            this.frames = frames;
            this.duration = duration;
        }

        static FramesResult ok(List<String> frames, double duration) {
            return new FramesResult(true, null, frames, duration);
        }

        static FramesResult fail(String error) {
            return new FramesResult(false, error, new ArrayList<>(), 0);
        }
    }

    /** 语音转写结果。 */
    public static class AsrResult {
        public final boolean ok;
        public final String error;
        public final String text;
        public final double duration;
        public final long costMs;

        private AsrResult(boolean ok, String error, String text, double duration, long costMs) {
            this.ok = ok;
            this.error = error;
            this.text = text;
            this.duration = duration;
            this.costMs = costMs;
        }

        static AsrResult ok(String text, double duration, long costMs) {
            return new AsrResult(true, null, text, duration, costMs);
        }

        static AsrResult fail(String error) {
            return new AsrResult(false, error, null, 0, 0L);
        }
    }
}

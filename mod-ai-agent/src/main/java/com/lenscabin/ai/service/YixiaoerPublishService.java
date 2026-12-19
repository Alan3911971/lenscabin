package com.lenscabin.ai.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lenscabin.common.entity.ContentPipeline;
import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.entity.StoreConfig;
import com.lenscabin.common.repository.ContentPipelineRepository;
import com.lenscabin.common.repository.SaasConfigRepository;
import com.lenscabin.common.repository.StoreConfigRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * 蚁小二（yxer CLI）多平台视频发布服务
 *
 * 流水线审核通过生成视频后，将视频+封面+标题+正文自动发布到门店在「工厂店配置」中
 * 自行绑定的各平台账号（快手/抖音/小红书/B站/头条号）。
 *
 * 工厂店级配置（lc_store_config，工厂店设置页面维护）：
 *   yixiaoer.api_key   该门店的蚁小二 apiKey
 *   yixiaoer.accounts  平台账号映射 JSON：{"快手":"69c9...","抖音":"69c9..."}
 *
 * 全局配置（lc_saas_config，SaaS后台维护）：
 *   yixiaoer.bin           yxer CLI 路径（默认 /usr/local/bin/yxer）
 *   yixiaoer.project_dir   yxer 项目/SCHEMA目录（默认 /opt/yxer-project/yixiaoer-skill-3.2.20）
 *   yixiaoer.config_path   yxer 配置JSON路径（默认 /root/.yxer/config.json，发布前写入该门店apiKey）
 *
 * 发布链路：上传视频+封面 → 校验payload → 正式发布（流量不足等平台错误原样返回）
 */
@Slf4j
@Service
public class YixiaoerPublishService {

    private static final ObjectMapper JSON = new ObjectMapper();

    // 工厂店级配置key
    public static final String KEY_API = "yixiaoer.api_key";
    public static final String KEY_ACCOUNTS = "yixiaoer.accounts";

    // 全局配置key
    private static final String CFG_BIN = "yixiaoer.bin";
    private static final String CFG_PROJECT_DIR = "yixiaoer.project_dir";
    private static final String CFG_CONFIG_PATH = "yixiaoer.config_path";

    private static final String DEFAULT_BIN = "/usr/local/bin/yxer";
    private static final String DEFAULT_PROJECT_DIR = "/opt/yxer-project/yixiaoer-skill-3.2.20";
    private static final String DEFAULT_CONFIG_PATH = "/root/.yxer/config.json";

    /** 全局发布锁：yxer apiKey 是单文件全局配置，多门店并发发布会互相覆盖，必须串行 */
    private static final Object PUBLISH_LOCK = new Object();

    @Autowired
    private StoreConfigRepository storeConfigRepo;

    @Autowired
    private SaasConfigRepository saasConfigRepo;

    @Autowired
    private ContentPipelineRepository pipelineRepository;

    @Value("${ai.upload.dir:/opt/lenscabin/uploads/ai}")
    private String uploadDir;

    @Value("${ai.upload.url-prefix:/merchant/ai-files}")
    private String uploadUrlPrefix;

    // ========== 配置读取 ==========

    private String getStoreConfig(Long storeId, String key) {
        try {
            StoreConfig cfg = storeConfigRepo.findByStoreIdAndConfigKey(storeId, key).orElse(null);
            if (cfg != null && cfg.getConfigValue() != null && !cfg.getConfigValue().isEmpty()) {
                return cfg.getConfigValue();
            }
        } catch (Exception e) {
            log.warn("读取工厂店配置[{}]失败: {}", key, e.getMessage());
        }
        return null;
    }

    private String getSaasConfig(String key, String def) {
        try {
            SaasConfig cfg = saasConfigRepo.findByConfigKey(key).orElse(null);
            if (cfg != null && cfg.getConfigValue() != null && !cfg.getConfigValue().isEmpty()) {
                return cfg.getConfigValue();
            }
        } catch (Exception e) {
            log.warn("读取全局配置[{}]失败: {}", key, e.getMessage());
        }
        return def;
    }

    private String yxerBin() { return getSaasConfig(CFG_BIN, DEFAULT_BIN); }
    private String yxerProjectDir() { return getSaasConfig(CFG_PROJECT_DIR, DEFAULT_PROJECT_DIR); }
    private String yxerConfigPath() { return getSaasConfig(CFG_CONFIG_PATH, DEFAULT_CONFIG_PATH); }

    /** 读取工厂店的平台账号映射（JSON: 平台名→账号ID）。保留旧签名：取该平台第一个账号。 */
    public Map<String, String> getStoreAccounts(Long storeId) {
        Map<String, String> result = new LinkedHashMap<>();
        Map<String, List<Map<String, String>>> list = getStoreAccountList(storeId);
        for (Map.Entry<String, List<Map<String, String>>> e : list.entrySet()) {
            if (!e.getValue().isEmpty()) {
                result.put(e.getKey(), e.getValue().get(0).get("id"));
            }
        }
        return result;
    }

    /**
     * 读取工厂店的平台账号列表（一平台可绑多个账号）。
     * 存储格式：{"抖音":[{"id":"69c9...","name":"门店主号"},{"id":"...","name":"员工号"}]}
     * 兼容旧格式：值为纯字符串（单账号），或数组元素为纯字符串（无备注名）。
     */
    public Map<String, List<Map<String, String>>> getStoreAccountList(Long storeId) {
        return normalizeAccounts(readAccountsRaw(storeId));
    }

    /** 读取原始 JSON 并解析成 JsonNode；解析失败返回 null */
    private JsonNode readAccountsRaw(Long storeId) {
        String accountsJson = getStoreConfig(storeId, KEY_ACCOUNTS);
        if (accountsJson == null || accountsJson.isEmpty()) {
            return null;
        }
        try {
            return JSON.readTree(accountsJson);
        } catch (Exception e) {
            log.warn("解析工厂店[{}]蚁小二账号配置失败: {}", storeId, e.getMessage());
            return null;
        }
    }

    /**
     * 把任意历史/新格式规范化成 {平台: [{id,name}, ...]}：
     * ① {"抖音":"abc"}                        → {"抖音":[{id:abc,name:""}]}
     * ② {"抖音":["abc","def"]}                 → {"抖音":[{id:abc},{id:def}]}
     * ③ {"抖音":[{"id":"abc","name":"主号"}]}   → 原样保留
     */
    public static Map<String, List<Map<String, String>>> normalizeAccounts(Object raw) {
        Map<String, List<Map<String, String>>> result = new LinkedHashMap<>();
        if (!(raw instanceof JsonNode)) return result;
        JsonNode node = (JsonNode) raw;
        if (node == null || !node.isObject()) return result;
        node.fields().forEachRemaining(e -> {
            String platform = e.getKey();
            if (platform == null || platform.trim().isEmpty()) return;
            JsonNode v = e.getValue();
            List<Map<String, String>> accs = new ArrayList<>();
            if (v.isArray()) {
                for (JsonNode it : v) {
                    Map<String, String> a = parseAccountNode(it);
                    if (a != null) accs.add(a);
                }
            } else {
                Map<String, String> a = parseAccountNode(v);
                if (a != null) accs.add(a);
            }
            if (!accs.isEmpty()) result.put(platform.trim(), accs);
        });
        return result;
    }

    private static Map<String, String> parseAccountNode(JsonNode it) {
        if (it == null || it.isNull()) return null;
        String id;
        String name = "";
        if (it.isObject()) {
            id = it.path("id").asText("").trim();
            name = it.path("name").asText("").trim();
        } else {
            id = it.asText("").trim();
        }
        if (id.isEmpty()) return null;
        Map<String, String> a = new LinkedHashMap<>();
        a.put("id", id);
        a.put("name", name);
        return a;
    }

    /** 保存工厂店账号配置（前端传来的任意结构先规范化再落库） */
    public Map<String, List<Map<String, String>>> saveStoreAccounts(Long storeId, Object raw) {
        JsonNode node = (raw instanceof JsonNode) ? (JsonNode) raw : JSON.valueToTree(raw);
        Map<String, List<Map<String, String>>> normalized = normalizeAccounts(node);
        saveStoreConfig(storeId, KEY_ACCOUNTS, JSON.valueToTree(normalized).toString());
        return normalized;
    }

    /** 写工厂店配置（存在则更新，不存在则新建） */
    private void saveStoreConfig(Long storeId, String key, String value) {
        StoreConfig cfg = storeConfigRepo.findByStoreIdAndConfigKey(storeId, key).orElse(new StoreConfig());
        cfg.setStoreId(storeId);
        cfg.setConfigKey(key);
        cfg.setConfigValue(value);
        cfg.setDescription("蚁小二平台账号映射(JSON，一平台可多账号)");
        storeConfigRepo.save(cfg);
    }

    /**
     * 一键发布：把任务的视频发布到指定平台
     * @param pipeline 已完成并生成视频的流水线任务
     * @param platforms 目标平台中文名列表（快手/抖音/小红书/哔哩哔哩/头条号）
     * @return 发布结果 Map（taskId/platforms/items: 各平台结果）
     */
    public Map<String, Object> publish(ContentPipeline pipeline, List<String> platforms) {
        return publish(pipeline, platforms, null);
    }

    /**
     * 一键发布（一平台可绑多账号）。
     * @param selected 平台→本次要发的账号ID列表；为 null 或不含该平台时，表示发该平台全部账号
     */
    public Map<String, Object> publish(ContentPipeline pipeline, List<String> platforms, Map<String, List<String>> selected) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("taskId", pipeline.getTaskId());
        result.put("platforms", platforms);

        // 前置校验
        if (platforms == null || platforms.isEmpty()) {
            throw new RuntimeException("请至少选择一个发布平台");
        }
        if (pipeline.getVideoUrl() == null || pipeline.getVideoUrl().isEmpty()) {
            throw new RuntimeException("任务还没有视频，请先生成视频");
        }

        String apiKey = getStoreConfig(pipeline.getStoreId(), KEY_API);
        if (apiKey == null || apiKey.isEmpty()) {
            throw new RuntimeException("未配置蚁小二 apiKey，请先在「工厂店配置-AI发布账号」中设置");
        }
        Map<String, List<Map<String, String>>> accountList = getStoreAccountList(pipeline.getStoreId());
        if (accountList.isEmpty()) {
            throw new RuntimeException("未配置平台账号，请先在「工厂店配置-AI发布账号」中绑定平台账号");
        }

        synchronized (PUBLISH_LOCK) {
            // 1. 写入该门店的 apiKey 到 yxer 配置
            writeYxerConfig(apiKey);

            // 2. 定位本地视频与封面文件
            File videoFile = resolveLocalFile(pipeline.getVideoUrl(), pipeline.getStoreId(), "videos");
            if (videoFile == null || !videoFile.exists()) {
                throw new RuntimeException("视频本地文件不存在: " + pipeline.getVideoUrl());
            }
            File coverFile = resolveCoverFile(pipeline, pipeline.getStoreId());

            // 3. 上传视频与封面到蚁小二云
            Map<String, Object> videoMeta = uploadToYxer(videoFile);
            Map<String, Object> coverMeta = uploadToYxer(coverFile);
            String videoKey = (String) videoMeta.get("key");
            String coverKey = (String) coverMeta.get("key");
            // 视频尺寸/大小需本地解析（上传响应不含）；封面上传响应含width/height
            int[] dims = parseMp4Dims(videoFile);
            int videoWidth = dims[0];
            int videoHeight = dims[1];
            int videoSize = (int) videoFile.length();
            int coverWidth = (int) coverMeta.getOrDefault("width", 0);
            int coverHeight = (int) coverMeta.getOrDefault("height", 0);
            int coverSize = (int) (coverFile != null ? coverFile.length() : 0);
            if (coverSize <= 0) coverSize = (int) coverMeta.getOrDefault("size", 0);

            // 视频时长（秒）：固定10s（流水线统一出10s竖版）；上传响应无duration时用10
            int duration = 10;

            // 标题与正文
            String title = extractTitle(pipeline);
            String description = extractDescription(pipeline);

            // 4. 逐平台发布（先做账号在线预检，掉线的直接给出可执行指引，不再浪费上传）
            Set<String> online = onlinePlatforms();
            List<Map<String, Object>> items = new ArrayList<>();
            List<String> succeeded = new ArrayList<>();
            List<String> failed = new ArrayList<>();
            for (String platform : platforms) {
                List<Map<String, String>> accs = accountList.getOrDefault(platform, Collections.emptyList());
                if (accs.isEmpty()) {
                    Map<String, Object> miss = new LinkedHashMap<>();
                    miss.put("platform", platform);
                    miss.put("status", "FAILED");
                    miss.put("message", "工厂店未绑定该平台账号，请到「AI 发布配置」里添加");
                    items.add(miss);
                    failed.add(platform);
                    continue;
                }
                for (Map<String, String> acc : accs) {
                String accountId = acc.get("id");
                String accountName = acc.get("name") == null ? "" : acc.get("name");
                if (selected != null && selected.containsKey(platform) && !selected.get(platform).contains(accountId)) {
                    continue; // 本次发布时用户取消勾选了该账号
                }
                String label = accountName.isEmpty() ? platform : (platform + "·" + accountName);
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("platform", platform);
                item.put("accountId", accountId);
                item.put("accountName", accountName);
                try {
                    if (online != null && !online.contains(platform)) {
                        throw new RuntimeException("该平台账号已掉线（status≠1），请到「工厂店配置-AI发布账号」重新授权后再发布");
                    }
                    if (accountId == null || accountId.isEmpty()) {
                        throw new RuntimeException("账号 ID 为空，请到「AI 发布配置」重新绑定");
                    }
                    Map<String, Object> payload = buildPayload(platform, accountId, title, description,
                            videoKey, videoWidth, videoHeight, videoSize, duration,
                            coverKey, coverWidth, coverHeight, coverSize);

                    // 校验（缺字段会给出明确提示；validate 参数顺序：平台 类型）
                    Map<String, Object> validateResp = runYxer("validate", platform, "video", writePayloadFile(payload));
                    if (!Boolean.TRUE.equals(validateResp.get("ok"))) {
                        String msg = extractYxerError(validateResp);
                        throw new RuntimeException("校验失败: " + msg);
                    }

                    // 正式发布（publish 参数顺序：类型 平台，与 validate 相反）
                    Map<String, Object> publishResp = runYxer("publish", "video", platform, writePayloadFile(payload));
                    if (!Boolean.TRUE.equals(publishResp.get("ok"))) {
                        String msg = extractYxerError(publishResp);
                        throw new RuntimeException("发布失败: " + msg);
                    }
                    item.put("status", "SUCCESS");
                    item.put("message", "已提交发布");
                    succeeded.add(label);
                    log.info("流水线[{}]发布到[{}]成功", pipeline.getTaskId(), label);
                } catch (Exception e) {
                    item.put("status", "FAILED");
                    item.put("message", e.getMessage());
                    failed.add(label);
                    log.error("流水线[{}]发布到[{}]失败: {}", pipeline.getTaskId(), label, e.getMessage());
                }
                items.add(item);
                }
            }

            result.put("items", items);
            result.put("succeeded", succeeded);
            result.put("failed", failed);

            // 5. 更新任务发布记录
            if (!succeeded.isEmpty()) {
                pipeline.setPublishPlatforms(String.join(",", succeeded));
                pipeline.setPublishResult(JSON.valueToTree(items).toString());
                pipeline.setPublishStatus("PUBLISHED");
                pipeline.setStatus("PUBLISHED");
                pipelineRepository.save(pipeline);
            } else {
                pipeline.setPublishResult(JSON.valueToTree(items).toString());
                pipelineRepository.save(pipeline);
            }
            return result;
        }
    }

    /** 查询当前 apiKey 下"在线（status=1）"的平台名集合；查不到返回 null 表示降级不做预检 */
    private Set<String> onlinePlatforms() {
        try {
            Map<String, Object> resp = runYxer("accounts");
            Object data = resp.get("data");
            if (!(data instanceof List)) {
                return null;
            }
            Set<String> set = new LinkedHashSet<>();
            for (Object o : (List<?>) data) {
                if (!(o instanceof Map)) continue;
                Map<?, ?> m = (Map<?, ?>) o;
                Object pf = m.get("platformName");
                Object st = m.get("status");
                int status = (st instanceof Number) ? ((Number) st).intValue()
                        : Integer.parseInt(String.valueOf(st).trim());
                if (pf != null && status == 1) {
                    set.add(String.valueOf(pf));
                }
            }
            log.info("平台账号在线预检: {}", set);
            return set;
        } catch (Exception e) {
            log.warn("查询平台账号在线状态失败，跳过预检: {}", e.getMessage());
            return null;
        }
    }

    // ========== 文件定位与封面 ==========

    /** URL(/merchant/ai-files/...) → 本地文件；外网URL则下载 */
    private File resolveLocalFile(String url, Long storeId, String subDir) {
        try {
            if (url == null || url.isEmpty()) return null;
            if (url.startsWith(uploadUrlPrefix)) {
                String rel = url.substring(uploadUrlPrefix.length());
                Path p = Paths.get(uploadDir, rel);
                return p.toFile();
            }
            if (url.startsWith("http")) {
                // 下载到本地临时目录
                String dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
                String dir = uploadDir + "/" + subDir + "/" + storeId + "/" + dateStr + "/";
                Files.createDirectories(Paths.get(dir));
                String fileName = UUID.randomUUID().toString().replace("-", "") +
                        (url.contains(".mp4") ? ".mp4" : ".png");
                Path target = Paths.get(dir + fileName);
                java.net.http.HttpClient client = java.net.http.HttpClient.newBuilder()
                        .connectTimeout(Duration.ofSeconds(30)).build();
                java.net.http.HttpRequest req = java.net.http.HttpRequest.newBuilder()
                        .uri(java.net.URI.create(url)).GET().build();
                java.net.http.HttpResponse<java.io.InputStream> resp =
                        client.send(req, java.net.http.HttpResponse.BodyHandlers.ofInputStream());
                if (resp.statusCode() >= 300) return null;
                try (java.io.InputStream in = resp.body()) {
                    Files.copy(in, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                return target.toFile();
            }
        } catch (Exception e) {
            log.warn("定位本地文件失败: url={}, err={}", url, e.getMessage());
        }
        return null;
    }

    /** 封面：优先任务产品图第一张，否则生成品牌默认封面 */
    private File resolveCoverFile(ContentPipeline pipeline, Long storeId) {
        if (pipeline.getImageUrls() != null && !pipeline.getImageUrls().isEmpty()) {
            String first = pipeline.getImageUrls().split(",")[0].trim();
            File f = resolveLocalFile(first, storeId, "store_" + storeId);
            if (f != null && f.exists() && f.length() > 1024) {
                return f;
            }
        }
        return generateDefaultCover(pipeline);
    }

    /** 用Java ImageIO生成720x1280默认封面（品牌色+简单眼镜图形，无字体依赖） */
    private File generateDefaultCover(ContentPipeline pipeline) {
        try {
            int w = 720, h = 1280;
            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            // 竖向渐变（品牌蓝白）
            for (int y = 0; y < h; y++) {
                float t = (float) y / h;
                int r = (int) (245 - 90 * t);
                int gg = (int) (247 - 60 * t);
                int b = (int) (255 - 30 * t);
                g.setColor(new Color(r, gg, b));
                g.drawLine(0, y, w, y);
            }
            // 眼镜图形
            g.setColor(new Color(40, 60, 120));
            g.setStroke(new BasicStroke(16));
            g.drawOval(180, 480, 170, 210);
            g.drawOval(370, 480, 170, 210);
            g.drawLine(350, 585, 370, 585);
            g.drawLine(175, 585, 95, 545);
            g.drawLine(545, 585, 625, 545);
            // 底部品牌条
            g.setColor(new Color(40, 60, 120, 220));
            g.fillRect(0, h - 160, w, 160);
            g.dispose();

            String dateStr = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            String dir = uploadDir + "/covers/" + pipeline.getStoreId() + "/" + dateStr + "/";
            Files.createDirectories(Paths.get(dir));
            File f = Paths.get(dir + "cover_" + UUID.randomUUID().toString().substring(0, 8) + ".png").toFile();
            ImageIO.write(img, "png", f);
            return f;
        } catch (Exception e) {
            log.warn("生成默认封面失败: {}", e.getMessage());
            return null;
        }
    }

    // ========== yxer CLI 调用 ==========

    /** 写入该门店 apiKey 到 yxer 全局配置（发布前调用，串行锁保护） */
    private void writeYxerConfig(String apiKey) {
        try {
            Map<String, Object> cfg = new LinkedHashMap<>();
            cfg.put("apiKey", apiKey);
            cfg.put("localPublishClientId", "");
            Files.write(Paths.get(yxerConfigPath()), JSON.writeValueAsBytes(cfg));
            log.info("已写入yxer配置: {}", yxerConfigPath());
        } catch (Exception e) {
            throw new RuntimeException("写入yxer配置失败: " + e.getMessage());
        }
    }

    /** 上传文件到蚁小二云，返回 key/width/height/size */
    private Map<String, Object> uploadToYxer(File file) {
        Map<String, Object> resp = runYxer("upload", file.getAbsolutePath());
        if (!Boolean.TRUE.equals(resp.get("ok"))) {
            throw new RuntimeException("上传失败: " + extractYxerError(resp));
        }
        JsonNode data = JSON.valueToTree(resp.get("data"));
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("key", data.path("key").asText(""));
        meta.put("size", data.path("size").asInt(0));
        meta.put("width", data.path("width").asInt(0));
        meta.put("height", data.path("height").asInt(0));
        if (meta.get("key").toString().isEmpty()) {
            throw new RuntimeException("上传响应缺少key: " + resp);
        }
        log.info("上传文件成功: {} -> {} ({}B)", file.getName(), meta.get("key"), meta.get("size"));
        return meta;
    }

    /** 执行 yxer 命令（阻塞等待，超时180s） */
    private Map<String, Object> runYxer(String... args) {
        List<String> cmd = new ArrayList<>();
        cmd.add(yxerBin());
        cmd.addAll(Arrays.asList(args));
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            Map<String, String> env = pb.environment();
            env.put("YIXIAOER_PROJECT_DIR", yxerProjectDir());
            // systemd 服务环境默认无 HOME，yxer 需要它定位 /root/.yxer/config.json
            env.putIfAbsent("HOME", "/root");
            Process process = pb.start();
            String out = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            String err = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
            boolean done = process.waitFor(180, TimeUnit.SECONDS);
            if (!done) {
                process.destroyForcibly();
                throw new RuntimeException("yxer命令超时: " + String.join(" ", args));
            }
            if (!out.isEmpty()) {
                try {
                    return JSON.readValue(out, Map.class);
                } catch (Exception e) {
                    // 非JSON输出（如上传进度）
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("ok", true);
                    m.put("data", Map.of("raw", out));
                    return m;
                }
            }
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("ok", false);
            m.put("error", Map.of("message", err.isEmpty() ? "无输出" : err));
            return m;
        } catch (Exception e) {
            throw new RuntimeException("执行yxer命令异常: " + String.join(" ", args) + " - " + e.getMessage());
        }
    }

    private static final java.util.regex.Pattern MSG_PAT =
            java.util.regex.Pattern.compile("\"message\"\\s*:\\s*\"([^\"]{1,200})\"");
    private static final java.util.regex.Pattern DETAIL_PAT =
            java.util.regex.Pattern.compile("\"details\"\\s*:\\s*\\[\\s*\"([^\"]{1,200})\"");

    /**
     * 提取人话错误原因。
     * 注意：yxer 部分子命令把错误JSON写到 stderr，runYxer 会整坨塞进 error.message，
     * 所以这里要能"再抠一层"，并附带 details（如账号掉线的具体原因）。
     */
    private String extractYxerError(Map<String, Object> resp) {
        String raw = resp.toString();
        String msg = null;
        try {
            Object err = resp.get("error");
            if (err instanceof Map) {
                Object m = ((Map<?, ?>) err).get("message");
                if (m != null && !m.toString().isEmpty()) msg = m.toString();
            }
        } catch (Exception ignored) {}
        if (msg == null) {
            java.util.regex.Matcher m = MSG_PAT.matcher(raw);
            if (m.find()) msg = m.group(1);
        }
        if (msg == null) {
            msg = raw.length() > 200 ? raw.substring(0, 200) : raw;
            return msg;
        }
        // message 本身还是一坨JSON时再抠一层
        java.util.regex.Matcher inner = MSG_PAT.matcher(msg);
        if (inner.find()) msg = inner.group(1);
        // 附明细（如 "account xxx: status=2; publish requires status=1"）
        java.util.regex.Matcher d = DETAIL_PAT.matcher(raw);
        if (d.find()) {
            String detail = d.group(1);
            if (!detail.equals(msg) && !msg.contains(detail)) {
                msg = msg + "（" + detail + "）";
            }
        }
        return msg;
    }

    /** 把payload写到临时json文件（yxer publish 需要文件路径参数） */
    private String writePayloadFile(Map<String, Object> payload) {
        try {
            String dir = "/tmp/yxer-payloads/";
            Files.createDirectories(Paths.get(dir));
            String file = dir + "payload_" + UUID.randomUUID().toString().substring(0, 8) + ".json";
            Files.write(Paths.get(file), JSON.writeValueAsBytes(payload));
            return file;
        } catch (Exception e) {
            throw new RuntimeException("写入payload文件失败: " + e.getMessage());
        }
    }

    // ========== payload构造 ==========

    /**
     * 解析MP4文件分辨率（从tkhd box读取width/height，16.16定点数）
     * @return [width, height]；解析失败返回[0,0]
     */
    private int[] parseMp4Dims(File file) {
        try {
            byte[] data = Files.readAllBytes(file.toPath());
            int idx = indexOf(data, "tkhd".getBytes(StandardCharsets.US_ASCII));
            if (idx < 0) return new int[]{0, 0};
            // 在tkhd后部查找相邻的16.16定点宽高（值合理且小数部分为0）
            int from = Math.max(0, idx - 4);
            int to = Math.min(data.length - 8, idx + 200);
            for (int i = from; i < to; i++) {
                int wFixed = ((data[i] & 0xFF) << 24) | ((data[i + 1] & 0xFF) << 16) | ((data[i + 2] & 0xFF) << 8) | (data[i + 3] & 0xFF);
                int hFixed = ((data[i + 4] & 0xFF) << 24) | ((data[i + 5] & 0xFF) << 16) | ((data[i + 6] & 0xFF) << 8) | (data[i + 7] & 0xFF);
                int w = wFixed >> 16;
                int h = hFixed >> 16;
                if (w > 0 && w <= 8192 && h > 0 && h <= 8192 && (wFixed & 0xFFFF) == 0 && (hFixed & 0xFFFF) == 0) {
                    return new int[]{w, h};
                }
            }
        } catch (Exception e) {
            log.warn("解析MP4分辨率失败: {} - {}", file.getName(), e.getMessage());
        }
        return new int[]{0, 0};
    }

    private int indexOf(byte[] data, byte[] pattern) {
        outer:
        for (int i = 0; i <= data.length - pattern.length; i++) {
            for (int j = 0; j < pattern.length; j++) {
                if (data[i + j] != pattern[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    /** 构造标准发布payload（已验证全平台：快手/抖音/小红书/哔哩哔哩/头条号 validate+dry-run 全通） */
    private Map<String, Object> buildPayload(String platform, String accountId, String title, String description,
                                             String videoKey, int videoWidth, int videoHeight, int videoSize, int duration,
                                             String coverKey, int coverWidth, int coverHeight, int coverSize) {
        Map<String, Object> form = new LinkedHashMap<>();
        form.put("formType", "task");
        form.put("title", title);
        form.put("description", description);

        // 平台差异字段（validate 逐步补齐验证过）
        switch (platform) {
            case "小红书":
                // visibleType: 0=公开 1=仅自己可见 2=好友可见
                form.put("visibleType", 0);
                break;
            case "哔哩哔哩":
                form.put("tags", extractTags(description));
                // category: B站分区（眼镜相关归入时尚美妆1014）
                Map<String, Object> cat = new LinkedHashMap<>();
                cat.put("yixiaoerId", "1014");
                cat.put("yixiaoerName", "时尚美妆");
                cat.put("raw", Map.of("id", 1014, "name", "时尚美妆"));
                form.put("category", List.of(cat));
                // createType: 1=自制 2=转载；pubType: 1=公开 0=私密
                form.put("createType", 1);
                form.put("pubType", 1);
                break;
            case "头条号":
                form.put("tags", extractTags(description));
                // visibleType: 0=公开 1=私密；pubType: 1=发布 0=草稿
                form.put("visibleType", 0);
                form.put("pubType", 1);
                break;
            default:
                break;
        }

        Map<String, Object> cover = new LinkedHashMap<>();
        cover.put("key", coverKey);
        if (coverWidth > 0) cover.put("width", coverWidth);
        if (coverHeight > 0) cover.put("height", coverHeight);
        if (coverSize > 0) cover.put("size", coverSize);

        Map<String, Object> video = new LinkedHashMap<>();
        video.put("key", videoKey);
        video.put("duration", duration);
        if (videoWidth > 0) video.put("width", videoWidth);
        if (videoHeight > 0) video.put("height", videoHeight);
        if (videoSize > 0) video.put("size", videoSize);

        Map<String, Object> accountForm = new LinkedHashMap<>();
        accountForm.put("platformAccountId", accountId);
        accountForm.put("video", video);
        accountForm.put("cover", cover);
        accountForm.put("coverKey", coverKey);
        accountForm.put("contentPublishForm", form);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("action", "publish");
        payload.put("platforms", List.of(platform));
        payload.put("publishType", "video");
        payload.put("publishChannel", "cloud");
        payload.put("publishArgs", Map.of("accountForms", List.of(accountForm)));
        return payload;
    }

    // ========== 标题/正文提取 ==========

    private String extractTitle(ContentPipeline pipeline) {
        String titles = pipeline.getStep2Output() != null ? pipeline.getStep2Output() : "";
        String title = titles;
        if (!titles.isEmpty()) {
            String first = titles.split("\\n")[0].trim();
            first = first.replaceAll("^\\d+[.、．)]\\s*", "").replaceAll("^[（(]?\\d+[）)]?\\s*", "");
            if (!first.isEmpty()) title = first;
        }
        if (title.length() > 50) title = title.substring(0, 50);
        return title;
    }

    private String extractDescription(ContentPipeline pipeline) {
        String content = pipeline.getStep3Output() != null ? pipeline.getStep3Output() : "";
        content = content.replaceAll("(?s)<think>.*?</think>", "").trim();
        if (content.length() > 400) {
            content = content.substring(0, 400);
        }
        return content;
    }

    /** 从正文提取#话题标签（去重，最多5个）；无#时兜底默认标签 */
    private List<String> extractTags(String content) {
        List<String> tags = new ArrayList<>();
        if (content != null) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("#[\\p{IsHan}A-Za-z0-9_]+").matcher(content);
            while (m.find() && tags.size() < 5) {
                String t = m.group();
                if (!tags.contains(t)) tags.add(t);
            }
        }
        if (tags.isEmpty()) {
            // B站/头条号 tags 至少1个，兜底用眼镜行业标签
            tags.add("眼镜");
            tags.add("护眼");
        }
        return tags;
    }
}

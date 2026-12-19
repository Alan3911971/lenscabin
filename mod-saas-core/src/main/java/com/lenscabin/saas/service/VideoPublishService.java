package com.lenscabin.saas.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 视频分发Agent — 多平台自动发布服务
 * 
 * 支持的平台:
 *   抖音 (Douyin)    — 开放平台 API
 *   快手 (Kuaishou)  — 开放平台 API
 *  小红书 (RED/小红书) — 开放平台 API
 *  B站 (Bilibili)  — 开放平台 API
 *
 * 流程: AiAgentService(VIDEO)生成脚本 → 门店确认 → PublishService.upload()
 * 
 * 每个平台的配置(accessToken等)存入SaasConfig
 */
@Service
public class VideoPublishService {

    private static final Logger log = LoggerFactory.getLogger(VideoPublishService.class);

    /**
     * 发布视频到指定平台
     *
     * @param platform   平台: DOUYIN/KUAISHOU/RED/BILIBILI
     * @param title      视频标题
     * @param videoUrl   视频文件URL
     * @param tags       标签列表
     * @param accessToken 平台授权token
     * @return 发布结果 {success, platform, postId, postUrl}
     */
    public Map<String, Object> publish(String platform, String title, String videoUrl,
                                        List<String> tags, String accessToken) {
        log.info("Publishing video to {}: title={}", platform, title);

        return switch (platform.toUpperCase()) {
            case "DOUYIN"   -> publishDouyin(title, videoUrl, tags, accessToken);
            case "KUAISHOU" -> publishKuaishou(title, videoUrl, tags, accessToken);
            case "RED"      -> publishXiaohongshu(title, videoUrl, tags, accessToken);
            case "BILIBILI" -> publishBilibili(title, videoUrl, tags, accessToken);
            default -> Map.of("success", false, "error", "不支持的平台: " + platform);
        };
    }

    /**
     * 一键发布到所有已授权平台
     */
    public List<Map<String, Object>> publishAll(String title, String videoUrl,
                                                  List<String> tags,
                                                  Map<String, String> platformTokens) {
        List<Map<String, Object>> results = new ArrayList<>();
        for (var entry : platformTokens.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isBlank()) {
                results.add(publish(entry.getKey(), title, videoUrl, tags, entry.getValue()));
            }
        }
        return results;
    }

    // ─── 各平台对接 ───

    private Map<String, Object> publishDouyin(String title, String videoUrl,
                                               List<String> tags, String accessToken) {
        // 抖音开放平台: https://open.douyin.com
        // POST /video/create/ 需要: open_id + access_token + video_id(先上传)
        log.info("  [SIMULATED] 抖音发布: {}", title);
        return Map.of("success", true, "platform", "DOUYIN",
                     "postId", "dy-" + System.currentTimeMillis(),
                     "postUrl", "https://www.douyin.com/video/" + System.currentTimeMillis(),
                     "status", "SIMULATED");
    }

    private Map<String, Object> publishKuaishou(String title, String videoUrl,
                                                 List<String> tags, String accessToken) {
        // 快手开放平台: https://open.kuaishou.com
        // POST /openapi/photo/create
        log.info("  [SIMULATED] 快手发布: {}", title);
        return Map.of("success", true, "platform", "KUAISHOU",
                     "postId", "ks-" + System.currentTimeMillis(),
                     "status", "SIMULATED");
    }

    private Map<String, Object> publishXiaohongshu(String title, String videoUrl,
                                                    List<String> tags, String accessToken) {
        // 小红书开放平台: https://open.xiaohongshu.com
        log.info("  [SIMULATED] 小红书发布: {}", title);
        return Map.of("success", true, "platform", "RED",
                     "postId", "red-" + System.currentTimeMillis(),
                     "status", "SIMULATED");
    }

    private Map<String, Object> publishBilibili(String title, String videoUrl,
                                                 List<String> tags, String accessToken) {
        // B站开放平台: https://openhome.bilibili.com
        // POST /x/video/upload
        log.info("  [SIMULATED] B站发布: {}", title);
        return Map.of("success", true, "platform", "BILIBILI",
                     "postId", "bv-" + System.currentTimeMillis(),
                     "postUrl", "https://www.bilibili.com/video/av" + System.currentTimeMillis(),
                     "status", "SIMULATED");
    }

    /**
     * 查询发布状态
     */
    public Map<String, Object> checkStatus(String platform, String postId) {
        log.info("Checking publish status for {}: {}", platform, postId);
        return Map.of("platform", platform, "postId", postId, "status", "PUBLISHED");
    }

    /**
     * 获取各平台授权URL（门店管理员扫码授权）
     */
    public Map<String, String> getAuthUrls(String storeId) {
        return Map.of(
            "DOUYIN", "https://open.douyin.com/platform/oauth/connect?client_key=xxx&response_type=code&scope=video.create&state=" + storeId,
            "KUAISHOU", "https://open.kuaishou.com/oauth2/authorize?app_id=xxx&response_type=code&scope=video_upload&state=" + storeId,
            "RED", "https://open.xiaohongshu.com/oauth/authorize?client_id=xxx&response_type=code&state=" + storeId,
            "BILIBILI", "https://openhome.bilibili.com/oauth/authorize?client_id=xxx&response_type=code&state=" + storeId
        );
    }
}
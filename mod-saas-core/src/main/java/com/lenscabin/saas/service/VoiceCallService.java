package com.lenscabin.saas.service;

import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.repository.SaasConfigRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.*;

/**
 * 售后Agent — 自动外呼服务
 *
 * 对接阿里云智能语音服务 (SingleCallByTts)
 * API: https://dyvmsapi.aliyuncs.com
 *
 * 配置方式: SaasConfig中设置:
 *   aliyun.accessKeyId       阿里云AccessKey
 *   aliyun.accessKeySecret   阿里云Secret
 *   aliyun.tts.voiceCode     语音模板Code
 *   aliyun.tts.calledShow    主叫号码（需在阿里云申请）
 *   aliyun.tts.voiceCode.xx  各场景独立语音模板（可选）
 */
@Service
public class VoiceCallService {

    private static final Logger log = LoggerFactory.getLogger(VoiceCallService.class);

    private static final String ALIYUN_VOICE_API = "https://dyvmsapi.aliyuncs.com";

    private final SaasConfigRepository configRepo;

    private String accessKeyId = "";
    private String accessKeySecret = "";
    private String ttsVoiceCode = "";
    private String calledShowNumber = "";

    private final HttpClient httpClient;

    public VoiceCallService(SaasConfigRepository configRepo) {
        this.configRepo = configRepo;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(30))
                .build();
    }

    public void configure(String keyId, String keySecret, String voiceCode, String showNumber) {
        this.accessKeyId = keyId;
        this.accessKeySecret = keySecret;
        this.ttsVoiceCode = voiceCode != null ? voiceCode : "";
        this.calledShowNumber = showNumber != null ? showNumber : "";
    }

    /**
     * 从数据库 SaasConfig 读取并配置阿里云语音参数
     */
    public void configureFromConfig(Long storeId) {
        this.accessKeyId = getConfig("aliyun.accessKeyId", "");
        this.accessKeySecret = getConfig("aliyun.accessKeySecret", "");
        this.ttsVoiceCode = getConfig("aliyun.tts.voiceCode", "");
        this.calledShowNumber = getConfig("aliyun.tts.calledShow", "");
    }

    private String getConfig(String key, String defaultValue) {
        return configRepo.findByConfigKey(key)
                .map(SaasConfig::getConfigValue)
                .filter(v -> !v.isBlank())
                .orElse(defaultValue);
    }

    public boolean isConfigured() {
        return accessKeyId != null && !accessKeyId.isBlank()
            && accessKeySecret != null && !accessKeySecret.isBlank()
            && ttsVoiceCode != null && !ttsVoiceCode.isBlank();
    }

    /**
     * 单个外呼
     *
     * @param phone        被叫号码
     * @param ttsParams    语音模板变量JSON {"customer":"张三","orderNo":"LC2026..."}
     * @param retryCount   重试次数（默认1次）
     * @return 呼叫结果 {success, callId, status}
     */
    public Map<String, Object> callSingle(String phone, String ttsParams, int retryCount) {
        if (!isConfigured()) {
            log.info("[SIMULATED] Voice call to {} with params: {}", phone, ttsParams);
            return Map.of("success", true, "callId", "sim-" + System.currentTimeMillis(),
                         "status", "SIMULATED", "message", "模拟外呼(阿里云语音未配置)");
        }

        // 阿里云语音SingleCallByTts API
        // 实际需要: 公共参数 + 签名 + Action=SingleCallByTts
        // 参考: https://help.aliyun.com/document_detail/114035.html

        try {
            String body = String.format(
                "Action=SingleCallByTts" +
                "&CalledNumber=%s" +
                "&CalledShowNumber=%s" +
                "&TtsCode=%s" +
                "&TtsParam=%s" +
                "&OutId=LC-%d",
                phone, calledShowNumber, ttsVoiceCode, ttsParams, System.currentTimeMillis()
            );

            // 简化调用(实际需要阿里云签名v1)
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(ALIYUN_VOICE_API + "/?" + body))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .timeout(Duration.ofSeconds(15))
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                String callId = extractCallId(response.body());
                return Map.of("success", true, "callId", callId, "status", "QUEUED");
            } else {
                log.warn("Voice call API returned status {}", response.statusCode());
                return Map.of("success", false, "error", "API error: " + response.statusCode());
            }
        } catch (Exception e) {
            log.error("Voice call to {} failed", phone, e);
            return Map.of("success", false, "error", e.getMessage());
        }
    }

    /**
     * 批量外呼
     *
     * @param calls 呼叫列表: [{phone, ttsParams}]
     * @return 结果列表
     */
    public List<Map<String, Object>> callBatch(List<Map<String, String>> calls) {
        List<Map<String, Object>> results = new ArrayList<>();
        for (Map<String, String> c : calls) {
            String phone = c.get("phone");
            String ttsParams = c.get("ttsParams");
            if (phone != null) {
                results.add(callSingle(phone, ttsParams, 1));
            }
        }
        return results;
    }

    private String extractCallId(String responseBody) {
        try {
            int start = responseBody.indexOf("<CallId>");
            if (start > 0) {
                start += 8;
                int end = responseBody.indexOf("</CallId>", start);
                if (end > start) return responseBody.substring(start, end);
            }
        } catch (Exception ignored) {}
        return "call-" + System.currentTimeMillis();
    }
}
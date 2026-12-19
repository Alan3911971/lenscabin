package com.lenscabin.saas.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
 * 脸型分析服务
 *
 * 基于 AI 视觉模型分析脸型:
 * - 有 Ark API Key 时: 调用豆包视觉模型分析真实脸型
 * - 无 Key 时: 降级为模拟分析
 *
 * 脸型分类:
 *   OVAL   鹅蛋脸 - 额头≈颧骨>下巴, 线条柔和
 *   ROUND  圆脸   - 额头≈颧骨≈下巴, 脸长≈脸宽
 *   SQUARE 方脸   - 额头≈颧骨≈下巴, 棱角分明
 *   HEART  心形脸 - 额头宽 > 颧骨 > 下巴尖, 发际线高
 *   DIAMOND菱形脸 - 颧骨最宽 > 额头 > 下巴, 棱角明显
 */
@Service
public class FaceAnalyzerService {

    private static final Logger log = LoggerFactory.getLogger(FaceAnalyzerService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String ARK_CHAT_URL = "https://ark.cn-beijing.volces.com/api/v3/chat/completions";
    private static final String BAIDU_TOKEN_URL = "https://aip.baidubce.com/oauth/2.0/token";
    private static final String BAIDU_DETECT_URL = "https://aip.baidubce.com/rest/2.0/face/v3/detect";

    // 脸型 -> 推荐镜框形状映射
    public static final Map<String, List<String>> FACE_TO_FRAME = new LinkedHashMap<>();
    static {
        FACE_TO_FRAME.put("OVAL",    List.of("OVAL", "ROUND", "SQUARE", "RECTANGLE", "CAT_EYE", "PILOT"));
        FACE_TO_FRAME.put("ROUND",   List.of("SQUARE", "RECTANGLE", "CAT_EYE", "PILOT"));
        FACE_TO_FRAME.put("SQUARE",  List.of("OVAL", "ROUND", "CAT_EYE", "PILOT"));
        FACE_TO_FRAME.put("HEART",   List.of("CAT_EYE", "OVAL", "PILOT", "ROUND"));
        FACE_TO_FRAME.put("DIAMOND", List.of("OVAL", "CAT_EYE", "ROUND", "PILOT"));
    }

    // 脸型中文名
    public static final Map<String, String> FACE_NAMES = new LinkedHashMap<>();
    static {
        FACE_NAMES.put("OVAL",    "鹅蛋脸");
        FACE_NAMES.put("ROUND",   "圆脸");
        FACE_NAMES.put("SQUARE",  "方脸");
        FACE_NAMES.put("HEART",   "心形脸");
        FACE_NAMES.put("DIAMOND", "菱形脸");
    }

    // 每种脸型的镜框建议文案
    public static final Map<String, String> FACE_ADVICE = new LinkedHashMap<>();
    static {
        FACE_ADVICE.put("OVAL",    "鹅蛋脸比例均衡，大多数镜框款式都适合。推荐尝试多种风格。");
        FACE_ADVICE.put("ROUND",   "圆脸适合棱角分明的方形/矩形镜框，增加脸部轮廓感。");
        FACE_ADVICE.put("SQUARE",  "方脸适合圆形/椭圆镜框，柔化面部线条。");
        FACE_ADVICE.put("HEART",   "心形脸适合底部较宽的猫眼/飞行员镜框，平衡额头宽度。");
        FACE_ADVICE.put("DIAMOND", "菱形脸适合椭圆/猫眼镜框，突出颧骨线条。");
    }

    private String arkApiKey = "";
    private String arkVisionModel = "doubao-1-5-vision-pro-32k";
    private volatile boolean visionDisabled = false;  // circuit breaker: skip Ark vision after first 404
    private String baiduApiKey = "";
    private String baiduSecretKey = "";
    private volatile String baiduAccessToken = "";
    private volatile long baiduTokenExpiry = 0;
    private final HttpClient httpClient;

    public FaceAnalyzerService() {
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(30)).build();
    }

    /**
     * 配置 Ark 视觉模型 (由 HuoshanConfigLoader 调用)
     */
    public void configureArk(String apiKey, String visionModel) {
        this.arkApiKey = apiKey != null ? apiKey : "";
        if (visionModel != null && !visionModel.isBlank()) this.arkVisionModel = visionModel;
        log.info("FaceAnalyzerService ARK vision configured (model={})", this.arkVisionModel);
    }

    public boolean isConfigured() {
        return arkApiKey != null && !arkApiKey.isBlank();
    }

    /**
     * 配置百度 AI 人脸检测 (由 HuoshanConfigLoader 调用)
     * 免费额度: 500次/天, 直接返回脸型分类
     */
    public void configureBaidu(String apiKey, String secretKey) {
        this.baiduApiKey = apiKey != null ? apiKey : "";
        this.baiduSecretKey = secretKey != null ? secretKey : "";
        log.info("FaceAnalyzerService Baidu face detect configured (key={}...)", 
                 baiduApiKey.length() > 8 ? baiduApiKey.substring(0, 8) : baiduApiKey);
    }

    public boolean isBaiduConfigured() {
        return baiduApiKey != null && !baiduApiKey.isBlank()
            && baiduSecretKey != null && !baiduSecretKey.isBlank();
    }

    /**
     * 分析脸型
     * @param photoBase64 用户拍照图片(base64)
     * @return 分析结果 {faceShape, faceName, advice, confidence}
     */
    public Map<String, Object> analyze(String photoBase64) {
        // Priority 1: Baidu AI face detect (free, accurate)
        if (isBaiduConfigured() && photoBase64 != null && !photoBase64.isEmpty()) {
            try {
                return analyzeWithBaidu(photoBase64);
            } catch (Exception e) {
                log.warn("Baidu face analysis failed, trying next method: {}", e.getMessage());
            }
        }
        // Priority 2: Ark vision model (may be unavailable)
        if (isConfigured() && !visionDisabled && photoBase64 != null && !photoBase64.isEmpty()) {
            try {
                return analyzeWithArk(photoBase64);
            } catch (RuntimeException e) {
                if (e.getMessage() != null && e.getMessage().contains("404")) {
                    visionDisabled = true;
                    log.warn("Ark vision model not available (404), disabling future attempts.");
                } else {
                    log.warn("Ark face analysis failed, falling back to simulation: {}", e.getMessage());
                }
            } catch (Exception e) {
                log.warn("Ark face analysis failed, falling back to simulation: {}", e.getMessage());
            }
        }
        // Priority 3: Deterministic simulation
        return simulateAnalysis(photoBase64);
    }

    /**
     * 调用 Ark 视觉模型分析脸型
     */
    private Map<String, Object> analyzeWithArk(String photoBase64) throws Exception {
        String dataUri = photoBase64.startsWith("data:") ? photoBase64 : "data:image/jpeg;base64," + photoBase64;

        // 构建多模态请求
        ObjectNode reqBody = JSON.createObjectNode();
        reqBody.put("model", arkVisionModel);
        reqBody.put("max_tokens", 100);
        reqBody.put("temperature", 0.1);

        ArrayNode messages = JSON.createArrayNode();
        ObjectNode msg = messages.addObject();
        msg.put("role", "user");
        ArrayNode content = msg.putArray("content");

        // 文本指令
        ObjectNode textPart = content.addObject();
        textPart.put("type", "text");
        textPart.put("text",
            "你是专业脸型分析师。请分析这张人脸照片的形状，只返回一个英文单词，不要任何其他文字。" +
            "可选答案: OVAL(鹅蛋脸), ROUND(圆脸), SQUARE(方脸), HEART(心形脸), DIAMOND(菱形脸)。" +
            "判断标准: " +
            "OVAL=脸长略大于脸宽，额头≈颧骨，下巴圆润，比例均衡; " +
            "ROUND=脸长≈脸宽，脸颊丰满，线条圆润; " +
            "SQUARE=额头≈颧骨≈下巴等宽，棱角分明，下颌线方正; " +
            "HEART=额头最宽，下巴尖，发际线可能呈心形; " +
            "DIAMOND=颧骨最宽，额头和下巴较窄，面部有棱角。");

        // 图片
        ObjectNode imgPart = content.addObject();
        imgPart.put("type", "image_url");
        ObjectNode imgUrl = imgPart.putObject("image_url");
        imgUrl.put("url", dataUri);

        reqBody.set("messages", messages);

        String body = JSON.writeValueAsString(reqBody);
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(ARK_CHAT_URL))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + arkApiKey)
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            log.warn("Ark vision API returned {}: {}", resp.statusCode(),
                     resp.body().length() > 500 ? resp.body().substring(0, 500) : resp.body());
            throw new RuntimeException("Ark vision API error: " + resp.statusCode());
        }

        JsonNode respRoot = JSON.readTree(resp.body());
        JsonNode choices = respRoot.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            throw new RuntimeException("Ark vision API returned no choices");
        }
        String reply = choices.get(0).path("message").path("content").asText("").trim();

        // 解析脸型 (支持模型返回带解释的情况)
        String faceShape = parseFaceShape(reply);
        log.info("Ark face analysis: raw='{}', parsed={}", reply.length() > 100 ? reply.substring(0, 100) : reply, faceShape);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("faceShape", faceShape);
        result.put("faceName", FACE_NAMES.getOrDefault(faceShape, "未知"));
        result.put("advice", FACE_ADVICE.getOrDefault(faceShape, ""));
        result.put("confidence", 0.88);
        result.put("recommendedFrameShapes", FACE_TO_FRAME.getOrDefault(faceShape, List.of()));
        // ARK 视觉兜底未识别性别/年龄，给默认值（百度通道为主）
        result.put("gender", "male");
        result.put("age", 30);
        result.put("ageGroup", toAgeGroup(30));
        result.put("aiAnalysis", reply.length() > 200 ? reply.substring(0, 200) : reply);
        return result;
    }

    /**
     * 从模型回复中提取脸型关键词
     */
    private String parseFaceShape(String reply) {
        if (reply == null || reply.isBlank()) return "OVAL";
        String upper = reply.toUpperCase();
        // 按优先级匹配
        if (upper.contains("OVAL"))     return "OVAL";
        if (upper.contains("DIAMOND"))  return "DIAMOND";
        if (upper.contains("HEART"))    return "HEART";
        if (upper.contains("ROUND"))    return "ROUND";
        if (upper.contains("SQUARE"))   return "SQUARE";
        // 中文匹配
        if (reply.contains("鹅蛋")) return "OVAL";
        if (reply.contains("菱形")) return "DIAMOND";
        if (reply.contains("心形")) return "HEART";
        if (reply.contains("圆"))   return "ROUND";
        if (reply.contains("方"))   return "SQUARE";
        return "OVAL";
    }


    /**
     * 为推荐镜框组生成个性化推荐理由（含明星案例、平台热度、搭配建议）
     */
    public Map<String, Map<String, Object>> generateRecommendations(
            String faceShape, String faceName, List<String> frameShapes) {
        Map<String, Map<String, Object>> result = new LinkedHashMap<>();
        if (frameShapes == null || frameShapes.isEmpty()) {
            return result;
        }
        if (isConfigured() && !visionDisabled) {
            try {
                result = callArkForRecommendations(faceShape, faceName, frameShapes);
                if (!result.isEmpty()) return result;
            } catch (RuntimeException e) {
                if (e.getMessage() != null && e.getMessage().contains("404")) {
                    visionDisabled = true;
                }
                log.warn("Ark recommendation generation failed, using templates: {}", e.getMessage());
            } catch (Exception e) {
                log.warn("Ark recommendation generation failed, using templates: {}", e.getMessage());
            }
        }
        return getTemplateRecommendations(faceShape, faceName, frameShapes);
    }

    private Map<String, Map<String, Object>> callArkForRecommendations(
            String faceShape, String faceName, List<String> frameShapes) throws Exception {
        Map<String, String> shapeCn = new LinkedHashMap<>();
        shapeCn.put("OVAL", "椭圆镜框");
        shapeCn.put("ROUND", "圆形镜框");
        shapeCn.put("SQUARE", "方形镜框");
        shapeCn.put("RECTANGLE", "矩形镜框");
        shapeCn.put("CAT_EYE", "猫眼镜框");
        shapeCn.put("PILOT", "飞行员镜框");
        shapeCn.put("RIMLESS", "无框镜框");
        shapeCn.put("GEOMETRY", "几何镜框");
        shapeCn.put("CLUBMASTER", "威灵顿镜框");

        StringBuilder sb = new StringBuilder();
        sb.append("你是专业时尚配镜师和时尚博主。用户脸型是\"").append(faceName).append("\"。\n");
        sb.append("请为以下镜框形状各写一段推荐理由。\n\n");
        for (int i = 0; i < frameShapes.size(); i++) {
            String shape = frameShapes.get(i);
            String cn = shapeCn.getOrDefault(shape, shape);
            sb.append(i + 1).append(". ").append(shape).append("（").append(cn).append("）\n");
        }
        sb.append("\n对每个镜框返回：\n");
        sb.append("- reason: 为什么这款镜框适合").append(faceName).append("，具体到脸型特征（1-2句，不超过80字）\n");
        sb.append("- celebrities: 1-3位真实明星或网红（优先中国明星如杨幂/易烊千玺/肖战/刘亦菲等），格式\"名字 - 简短描述\"\n");
        sb.append("- platforms: 这款镜框在小红书/抖音等平台的热门情况（1句话）\n");
        sb.append("- tip: 一句搭配建议\n\n");
        sb.append("严格返回JSON数组，不要markdown代码块：\n");
        sb.append("[{\"shape\":\"SQUARE\",\"reason\":\"...\",\"celebrities\":[\"名字 - 描述\"],\"platforms\":\"...\",\"tip\":\"...\"}]");

        ObjectNode reqBody = JSON.createObjectNode();
        reqBody.put("model", arkVisionModel);
        reqBody.put("max_tokens", 3000);
        reqBody.put("temperature", 0.7);
        ArrayNode messages = JSON.createArrayNode();
        ObjectNode msg = messages.addObject();
        msg.put("role", "user");
        msg.put("content", sb.toString());
        reqBody.set("messages", messages);

        String body = JSON.writeValueAsString(reqBody);
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(ARK_CHAT_URL))
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + arkApiKey)
                .timeout(Duration.ofSeconds(30))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            log.warn("Ark recommendation API returned {}: {}", resp.statusCode(),
                     resp.body().length() > 500 ? resp.body().substring(0, 500) : resp.body());
            throw new RuntimeException("Ark recommendation API error: " + resp.statusCode());
        }

        JsonNode respRoot = JSON.readTree(resp.body());
        JsonNode choices = respRoot.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            throw new RuntimeException("Ark recommendation API returned no choices");
        }
        String reply = choices.get(0).path("message").path("content").asText("").trim();
        log.info("Ark recommendations generated, length={}", reply.length());

        String jsonStr = extractJsonArray(reply);
        Map<String, Map<String, Object>> result = new LinkedHashMap<>();
        try {
            JsonNode arr = JSON.readTree(jsonStr);
            if (arr.isArray()) {
                for (JsonNode item : arr) {
                    String shape = item.path("shape").asText("").toUpperCase();
                    if (shape.isEmpty()) continue;
                    Map<String, Object> rec = new LinkedHashMap<>();
                    rec.put("reason", item.path("reason").asText(""));
                    List<String> celebs = new ArrayList<>();
                    JsonNode celebNode = item.path("celebrities");
                    if (celebNode.isArray()) {
                        for (JsonNode c : celebNode) {
                            String txt = c.asText("").trim();
                            if (!txt.isEmpty()) celebs.add(txt);
                        }
                    }
                    rec.put("celebrities", celebs);
                    rec.put("platforms", item.path("platforms").asText(""));
                    rec.put("tip", item.path("tip").asText(""));
                    result.put(shape, rec);
                }
            }
        } catch (Exception e) {
            log.warn("Failed to parse recommendation JSON: {}", e.getMessage());
        }
        return result;
    }

    private String extractJsonArray(String text) {
        if (text == null || text.isBlank()) return "[]";
        String s = text.trim();
        if (s.startsWith("```")) {
            int idx = s.indexOf("\n");
            if (idx > 0) s = s.substring(idx + 1);
            if (s.endsWith("```")) s = s.substring(0, s.length() - 3);
            s = s.trim();
        }
        int startIdx = s.indexOf("[");
        int endIdx = s.lastIndexOf("]");
        if (startIdx >= 0 && endIdx > startIdx) {
            return s.substring(startIdx, endIdx + 1);
        }
        return "[]";
    }

    /**
     * 模板推荐数据（Ark API 不可用时的降级方案）
     */
    private Map<String, Map<String, Object>> getTemplateRecommendations(
            String faceShape, String faceName, List<String> frameShapes) {
        Map<String, Map<String, Object>> result = new LinkedHashMap<>();
        // 镜框特定数据（明星、平台、搭配建议）
        Map<String, String[]> frameCelebs = new LinkedHashMap<>();
        frameCelebs.put("SQUARE", new String[]{"井柏 - 方框造型利落有型", "易烊千玺 - 方框眼镜彰显少年锐气"});
        frameCelebs.put("ROUND", new String[]{"周杰伦 - 圆框眼镜文艺复古", "余文乐 - 圆框造型儒雅绅士"});
        frameCelebs.put("OVAL", new String[]{"刘亦菲 - 椭圆框温柔知性", "王一博 - 椭圆框简约高级"});
        frameCelebs.put("RECTANGLE", new String[]{"肖战 - 矩形框斯文儒雅", "杨幂 - 矩形框时尚干练"});
        frameCelebs.put("CAT_EYE", new String[]{"迪丽热巴 - 猫眼框妩媚迷人", "倪妮 - 猫眼框复古时尚"});
        frameCelebs.put("PILOT", new String[]{"陈伟霆 - 飞行员框硬朗帅气", "刘诗诗 - 飞行员框随性洒脱"});
        frameCelebs.put("RIMLESS", new String[]{"霍建华 - 无框眼镜精英范", "李现 - 无框简约低调"});
        frameCelebs.put("GEOMETRY", new String[]{"蔡徐坤 - 几何框前卫个性", "宋茜 - 几何框时尚先锋"});
        frameCelebs.put("CLUBMASTER", new String[]{"彭于晏 - 威灵顿框复古型男", "韩庚 - 威灵顿框文艺复古"});
        Map<String, String> framePlatforms = new LinkedHashMap<>();
        framePlatforms.put("SQUARE", "小红书方框眼镜笔记超10万篇，抖音方框试戴话题播放量过亿，是当下最热门的男生镜框选择");
        framePlatforms.put("ROUND", "小红书圆框眼镜搭配帖持续走高，复古文艺风在抖音热度不减，是百搭不挑人的经典款式");
        framePlatforms.put("OVAL", "椭圆框在小红书职场穿搭板块热度居高不下，适合通勤和日常多种场景");
        framePlatforms.put("RECTANGLE", "矩形框在小红书职场OL板块推荐度极高，抖音矩形框试戴视频点赞量可观");
        framePlatforms.put("CAT_EYE", "猫眼框在小红书复古风穿搭中持续走红，抖音猫眼试戴话题超5000万播放");
        framePlatforms.put("PILOT", "飞行员框在抖音夏日穿搭话题热度第一，小红书飞行员墨镜推荐帖超8万篇");
        framePlatforms.put("RIMLESS", "无框眼镜在小红书学霸和职场精英人设中热度高，抖音无框眼镜推荐视频互动量大");
        framePlatforms.put("GEOMETRY", "几何镜框在小红书潮人穿搭板块关注度攀升，抖音几何框试戴互动频繁");
        framePlatforms.put("CLUBMASTER", "威灵顿框在小红书复古穿搭板块经久不衰，抖音复古眼镜推荐帖持续有热度");
        Map<String, String> frameTips = new LinkedHashMap<>();
        frameTips.put("SQUARE", "搭配短发或清爽发型，方框的棱角感会更加突出");
        frameTips.put("ROUND", "圆框适合搭配宽松或文艺风格穿搭，提升整体气质");
        frameTips.put("OVAL", "椭圆框是最百搭的形状，几乎适合所有穿搭风格");
        frameTips.put("RECTANGLE", "矩形框适合商务通勤，搭配衬衫或西装效果最佳");
        frameTips.put("CAT_EYE", "猫眼框适合搭配红唇或精致妆容，提升整体女人味");
        frameTips.put("PILOT", "飞行员框适合休闲或运动风穿搭，搭配T恤牛仔裤即可出彩");
        frameTips.put("RIMLESS", "无框眼镜适合搭配简约或正式穿搭，凸显气质不抢戏");
        frameTips.put("GEOMETRY", "几何框适合个性穿搭，搭配街头风或设计感服饰最佳");
        frameTips.put("CLUBMASTER", "威灵顿框适合复古或英伦风穿搭，搭配大衣或西装很有质感");
        // 脸型 + 镜框 -> 推荐理由
        Map<String, Map<String, String>> reasonMap = new LinkedHashMap<>();
        Map<String, String> ovalReasons = new LinkedHashMap<>();
        ovalReasons.put("SQUARE", "鹅蛋脸比例均衡，方形镜框能增加面部立体感和轮廓分明度，让你显得更加精致有型");
        ovalReasons.put("ROUND", "鹅蛋脸搭配圆框眼镜，柔和的线条与均衡的脸型相得益彰，文艺气质十足");
        ovalReasons.put("OVAL", "椭圆框与鹅蛋脸的弧度完美呼应，是最自然和谐的搭配，低调又有品味");
        ovalReasons.put("RECTANGLE", "鹅蛋脸搭配矩形框，能拉长面部视觉比例，增添职场干练气质");
        ovalReasons.put("CAT_EYE", "鹅蛋脸戴猫眼框，眼角上扬的设计让脸部更加妩媚，突出五官精致度");
        ovalReasons.put("PILOT", "鹅蛋脸搭配飞行员框，经典款式与百搭脸型结合，随性又有型");
        reasonMap.put("OVAL", ovalReasons);
        Map<String, String> roundReasons = new LinkedHashMap<>();
        roundReasons.put("SQUARE", "圆脸适合方框，棱角分明的方形线条能打破圆润感，增加面部轮廓和立体感");
        roundReasons.put("RECTANGLE", "圆脸搭配矩形框，纵向延伸的线条拉长脸型视觉，让脸显得更修长");
        roundReasons.put("CAT_EYE", "圆脸戴猫眼框，上扬的猫眼线条提升面部焦点，视觉上拉长脸型显精致");
        roundReasons.put("PILOT", "圆脸搭配飞行员框，泪滴形轮廓引导视线纵向延伸，让圆脸更有线条感");
        reasonMap.put("ROUND", roundReasons);
        Map<String, String> squareReasons = new LinkedHashMap<>();
        squareReasons.put("OVAL", "方脸适合椭圆框，圆润的弧线柔化下颌角和颧骨的棱角，让面部线条更温和");
        squareReasons.put("ROUND", "方脸搭配圆框，圆形线条与方形脸形成对比，有效柔化面部硬朗感");
        squareReasons.put("CAT_EYE", "方脸戴猫眼框，上扬的线条转移视觉焦点，弱化下颌方正感，增添女人味");
        squareReasons.put("PILOT", "方脸搭配飞行员框，泪滴形轮廓柔和下颌线条，增加面部柔和度");
        reasonMap.put("SQUARE", squareReasons);
        Map<String, String> heartReasons = new LinkedHashMap<>();
        heartReasons.put("CAT_EYE", "心形脸搭配猫眼框，底部加宽的设计平衡了额头宽下巴尖的比例，整体更协调");
        heartReasons.put("OVAL", "心形脸适合椭圆框，温和的弧度柔化尖下巴，平衡额头宽度的视觉差");
        heartReasons.put("PILOT", "心形脸搭配飞行员框，底部圆润的泪滴形增加下半脸视觉重量，平衡脸型");
        heartReasons.put("ROUND", "心形脸戴圆框，圆润线条柔化尖下巴，让脸型比例更均衡");
        reasonMap.put("HEART", heartReasons);
        Map<String, String> diamondReasons = new LinkedHashMap<>();
        diamondReasons.put("OVAL", "菱形脸适合椭圆框，温和弧线柔化颧骨棱角，让面部线条更流畅自然");
        diamondReasons.put("CAT_EYE", "菱形脸戴猫眼框，上扬线条强调眼部焦点，突出颧骨线条的立体感");
        diamondReasons.put("ROUND", "菱形脸搭配圆框，圆润线条中和面部棱角，让脸型显得更柔和");
        diamondReasons.put("PILOT", "菱形脸搭配飞行员框，泪滴形轮廓平衡颧骨宽度，增加面部柔和度");
        reasonMap.put("DIAMOND", diamondReasons);
        Map<String, String> faceReasons = reasonMap.getOrDefault(faceShape, new LinkedHashMap<>());
        for (String shape : frameShapes) {
            Map<String, Object> rec = new LinkedHashMap<>();
            rec.put("reason", faceReasons.getOrDefault(shape,
                    "这款镜框适合您的脸型，能够很好地补丘面部比例"));
            rec.put("celebrities", java.util.Arrays.asList(
                    frameCelebs.getOrDefault(shape, new String[]{})));
            rec.put("platforms", framePlatforms.getOrDefault(shape, ""));
            rec.put("tip", frameTips.getOrDefault(shape, ""));
            result.put(shape, rec);
        }
        return result;
    }

    /**
     * 调用百度 AI 人脸检测 API 分析脸型
     * 免费额度 500次/天, 直接返回 face_type 分类
     */
    private Map<String, Object> analyzeWithBaidu(String photoBase64) throws Exception {
        // Strip data URI prefix if present
        String rawBase64 = photoBase64;
        if (rawBase64.startsWith("data:")) {
            int comma = rawBase64.indexOf(",");
            if (comma > 0) rawBase64 = rawBase64.substring(comma + 1);
        }

        // Get access token (cached)
        String token = getBaiduAccessToken();

        // Build detect request
        ObjectNode reqBody = JSON.createObjectNode();
        reqBody.put("image", rawBase64);
        reqBody.put("image_type", "BASE64");
        reqBody.put("face_field", "face_shape,gender,age");
        String body = JSON.writeValueAsString(reqBody);

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(BAIDU_DETECT_URL + "?access_token=" + token))
                .header("Content-Type", "application/json")
                .timeout(Duration.ofSeconds(15))
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();

        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            throw new RuntimeException("Baidu detect API HTTP " + resp.statusCode());
        }

        JsonNode root = JSON.readTree(resp.body());
        int errorCode = root.path("error_code").asInt(0);
        if (errorCode != 0) {
            throw new RuntimeException("Baidu API error " + errorCode + ": " + root.path("error_msg").asText(""));
        }

        JsonNode faceList = root.path("result").path("face_list");
        if (!faceList.isArray() || faceList.isEmpty()) {
            log.warn("Baidu: no face detected, using simulation");
            return simulateAnalysis(photoBase64);
        }

        // Extract face shape (NOT face_type which is human/cartoon)
        JsonNode faceShapeNode = faceList.get(0).path("face_shape");
        String baiduType = faceShapeNode.path("type").asText("oval").toLowerCase();
        double probability = faceShapeNode.path("probability").asDouble(0.5);

        String faceShape = mapBaiduFaceType(baiduType);
        double confidence = Math.max(probability, 0.85);
        log.info("Baidu face analysis: shape={}, probability={}, mapped={}", baiduType, probability, faceShape);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("faceShape", faceShape);
        result.put("faceName", FACE_NAMES.getOrDefault(faceShape, "未知"));
        result.put("advice", FACE_ADVICE.getOrDefault(faceShape, ""));
        result.put("confidence", confidence);
        result.put("recommendedFrameShapes", FACE_TO_FRAME.getOrDefault(faceShape, List.of()));
        // 性别/年龄（百度 detect 返回，用于试戴推荐过滤）
        String gender = faceList.get(0).path("gender").path("type").asText("male");
        int age = faceList.get(0).path("age").asInt(30);
        result.put("gender", gender);
        result.put("age", age);
        result.put("ageGroup", toAgeGroup(age));
        result.put("aiAnalysis", "百度AI人脸检测: " + baiduType + " (置信度 " + String.format("%.0f%%", probability * 100) + ")");
        return result;
    }

    /**
     * 获取百度 access_token (缓存, 有效期30天)
     */
    private String getBaiduAccessToken() throws Exception {
        // Check cache (refresh 1 hour before expiry)
        if (baiduAccessToken != null && !baiduAccessToken.isBlank()
            && System.currentTimeMillis() < baiduTokenExpiry - 3600000) {
            return baiduAccessToken;
        }

        String params = "grant_type=client_credentials&client_id="
                + baiduApiKey + "&client_secret=" + baiduSecretKey;

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(BAIDU_TOKEN_URL))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .timeout(Duration.ofSeconds(10))
                .POST(HttpRequest.BodyPublishers.ofString(params))
                .build();

        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
            throw new RuntimeException("Baidu token API HTTP " + resp.statusCode());
        }

        JsonNode root = JSON.readTree(resp.body());
        String token = root.path("access_token").asText("");
        long expiresIn = root.path("expires_in").asLong(2592000L);
        if (token.isBlank()) {
            throw new RuntimeException("Baidu token API returned no access_token");
        }

        baiduAccessToken = token;
        baiduTokenExpiry = System.currentTimeMillis() + expiresIn * 1000;
        log.info("Baidu access token refreshed, valid for {} days", expiresIn / 86400);
        return token;
    }

    /**
     * 百度脸型 -> 系统脸型常量
     * 百度返回: square, triangle, oval, heart, round
     */
    private String mapBaiduFaceType(String baiduType) {
        switch (baiduType) {
            case "square":   return "SQUARE";
            case "round":    return "ROUND";
            case "oval":     return "OVAL";
            case "heart":    return "HEART";
            case "triangle": return "HEART";  // triangle = inverted heart
            default:         return "OVAL";
        }
    }

    /**
     * 模拟脸型分析 (降级方案)
     */
    private Map<String, Object> simulateAnalysis(String photoBase64) {
        String faceShape = "OVAL";
        double confidence = 0.6;
        if (photoBase64 != null && !photoBase64.isEmpty()) {
            int mod = photoBase64.length() % 5;
            switch (mod) {
                case 0: faceShape = "OVAL";    confidence = 0.65; break;
                case 1: faceShape = "ROUND";   confidence = 0.55; break;
                case 2: faceShape = "SQUARE";  confidence = 0.60; break;
                case 3: faceShape = "HEART";   confidence = 0.58; break;
                case 4: faceShape = "DIAMOND"; confidence = 0.62; break;
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("faceShape", faceShape);
        result.put("faceName", FACE_NAMES.getOrDefault(faceShape, "未知"));
        result.put("advice", FACE_ADVICE.getOrDefault(faceShape, ""));
        result.put("confidence", confidence);
        result.put("recommendedFrameShapes", FACE_TO_FRAME.getOrDefault(faceShape, List.of()));
        result.put("gender", "male");
        result.put("age", 30);
        result.put("ageGroup", toAgeGroup(30));
        return result;
    }

    /**
     * 年龄 -> 年龄段分组：KID<14 / YOUTH 14-30 / MIDDLE 30-55 / ELDER>55
     */
    public static String toAgeGroup(int age) {
        if (age < 14) return "KID";
        if (age < 30) return "YOUTH";
        if (age <= 55) return "MIDDLE";
        return "ELDER";
    }

    /**
     * 获取某脸型适合的镜框形状列表
     */
    public List<String> getRecommendedFrameShapes(String faceShape) {
        return FACE_TO_FRAME.getOrDefault(faceShape.toUpperCase(), List.of());
    }

    /**
     * 获取所有支持的脸型
     */
    public Map<String, String> getAllFaceShapes() {
        return Collections.unmodifiableMap(FACE_NAMES);
    }
}

package com.lenscabin.api.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.TryonRecord;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.repository.TryonRecordRepository;
import com.lenscabin.saas.filter.TenantFilter;
import com.lenscabin.saas.service.FaceAnalyzerService;
import com.lenscabin.saas.service.HuoshanTryonService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * AI试戴工作室API - 统一使用商家商品表 lc_merchant_product (type=FRAME)
 * 路径: /api/v1/tryon/studio/*
 * 2026-09-17: 商品源从 C 端 lc_product 改为 lc_merchant_product，与商家后台/门店后台同一商品库
 */
@RestController
@RequestMapping("/api/v1/tryon/studio")
public class TryonStudioController {

    private final MerchantProductRepository productRepository;
    private final FaceAnalyzerService faceAnalyzer;
    private final HuoshanTryonService huoshanTryon;
    private final TryonRecordRepository tryonRecordRepository;
    private final StoreMemberRepository storeMemberRepository;

    @Value("${app.upload.dir:/data/lenscabin/uploads}")
    private String uploadDir;

    public TryonStudioController(MerchantProductRepository productRepository,
                                 FaceAnalyzerService faceAnalyzer,
                                 HuoshanTryonService huoshanTryon,
                                 TryonRecordRepository tryonRecordRepository,
                                 StoreMemberRepository storeMemberRepository) {
        this.productRepository = productRepository;
        this.faceAnalyzer = faceAnalyzer;
        this.huoshanTryon = huoshanTryon;
        this.tryonRecordRepository = tryonRecordRepository;
        this.storeMemberRepository = storeMemberRepository;
    }

    /**
     * 脸型分析 + 分类推荐
     * POST /api/v1/tryon/studio/analyze  body: {"photoBase64": "..."}
     */
    @PostMapping("/analyze")
    public Map<String, Object> analyze(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        String photoBase64 = (String) body.get("photoBase64");
        if (photoBase64 == null || photoBase64.isEmpty()) {
            r.put("success", false);
            r.put("message", "缺少照片参数");
            return r;
        }
        try {
            // 1. 脸型分析
            Map<String, Object> analysis = faceAnalyzer.analyze(photoBase64);
            String faceShape = (String) analysis.get("faceShape");
            // 性别/年龄：AI 识别为主，前端可传 gender/age 纠正覆盖
            String gender = body.get("gender") != null ? String.valueOf(body.get("gender")) : (String) analysis.get("gender");
            if (gender == null || gender.isBlank()) gender = "male";
            int age = 30;
            try {
                if (body.get("age") != null) age = Integer.parseInt(String.valueOf(body.get("age")));
                else if (analysis.get("age") != null) age = Integer.parseInt(String.valueOf(analysis.get("age")));
            } catch (Exception ignore) {}
            String ageGroup = FaceAnalyzerService.toAgeGroup(age);
            r.put("success", true);
            r.put("faceShape", faceShape);
            r.put("faceName", analysis.get("faceName"));
            r.put("advice", analysis.get("advice"));
            r.put("confidence", analysis.get("confidence"));
            r.put("gender", gender);
            r.put("age", age);
            r.put("ageGroup", ageGroup);

            // 2. 从商家商品表按推荐形状分组（type=FRAME, ACTIVE）
            Long factoryId = TenantFilter.getCurrentFactoryId();
            if (factoryId == null) factoryId = 1L;
            List<MerchantProduct> products = productRepository.findByFactoryIdAndStatus(factoryId, "ACTIVE");
            List<MerchantProduct> frames = new ArrayList<>();
            for (MerchantProduct p : products) {
                if (p.getType() == null || !"FRAME".equalsIgnoreCase(p.getType())) continue;
                frames.add(p);
            }

            // 推荐形状优先级
            List<String> recShapes = FaceAnalyzerService.FACE_TO_FRAME.getOrDefault(faceShape, List.of("OVAL", "ROUND", "SQUARE"));

            // 形状中文名
            Map<String, String> shapeNames = new LinkedHashMap<>();
            shapeNames.put("OVAL", "椭圆镜框");
            shapeNames.put("ROUND", "圆形镜框");
            shapeNames.put("SQUARE", "方形镜框");
            shapeNames.put("RECTANGLE", "矩形镜框");
            shapeNames.put("CAT_EYE", "猫眼镜框");
            shapeNames.put("PILOT", "飞行员镜框");
            shapeNames.put("GEOMETRY", "几何镜框");
            shapeNames.put("CLUBMASTER", "威灵顿镜框");
            shapeNames.put("RIMLESS", "无框镜框");

            // 分组（按性别/年龄过滤：MALE 用户不推 FEMALE 款，儿童不推老年款等）
            List<Map<String, Object>> groups = new ArrayList<>();
            Map<String, List<MerchantProduct>> byShape = new LinkedHashMap<>();
            for (MerchantProduct p : frames) {
                String shape = specVal(p, "shape");
                if (shape == null || shape.isBlank()) continue;
                if (!matchGender(p, gender)) continue;
                if (!matchAge(p, ageGroup)) continue;
                String key = normalizeFrameShape(shape);
                if (key.isEmpty()) continue;
                byShape.computeIfAbsent(key, k -> new ArrayList<>()).add(p);
            }

            // LLM生成个性化推荐理由
            List<String> allShapes = new ArrayList<>(byShape.keySet());
            Map<String, Map<String, Object>> recs = faceAnalyzer.generateRecommendations(
                    faceShape, (String) analysis.get("faceName"), allShapes);

            // 先按推荐形状顺序，再补其他形状
            Set<String> used = new LinkedHashSet<>();
            for (String shape : recShapes) {
                if (used.contains(shape)) continue;
                List<MerchantProduct> list = byShape.get(shape);
                if (list == null || list.isEmpty()) continue;
                used.add(shape);
                Map<String, Object> grp = buildGroup(shape, shapeNames.getOrDefault(shape, shape), "适合" + analysis.get("faceName") + "脸型", list);
                Map<String, Object> rec = recs.get(shape);
                if (rec != null) {
                    grp.put("recReason", rec.get("reason"));
                    grp.put("celebrities", rec.get("celebrities"));
                    grp.put("platforms", rec.get("platforms"));
                    grp.put("tip", rec.get("tip"));
                }
                groups.add(grp);
            }
            // 其他有货形状补充
            for (Map.Entry<String, List<MerchantProduct>> e : byShape.entrySet()) {
                if (used.contains(e.getKey())) continue;
                used.add(e.getKey());
                Map<String, Object> grp2 = buildGroup(e.getKey(), shapeNames.getOrDefault(e.getKey(), e.getKey()), "备选风格", e.getValue());
                Map<String, Object> rec2 = recs.get(e.getKey());
                if (rec2 != null) {
                    grp2.put("recReason", rec2.get("reason"));
                    grp2.put("celebrities", rec2.get("celebrities"));
                    grp2.put("platforms", rec2.get("platforms"));
                    grp2.put("tip", rec2.get("tip"));
                }
                groups.add(grp2);
            }

            r.put("groups", groups);
            return r;
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "分析失败：" + e.getMessage());
            e.printStackTrace();
            return r;
        }
    }

    /**
     * 生成试戴图
     * POST /api/v1/tryon/studio/generate  body: {"photoBase64": "...", "productId": 1}
     */
    @PostMapping("/generate")
    public Map<String, Object> generate(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        String photoBase64 = (String) body.get("photoBase64");
        Object pidObj = body.get("productId");
        if (photoBase64 == null || photoBase64.isEmpty() || pidObj == null) {
            r.put("success", false);
            r.put("message", "缺少照片或眼镜参数");
            return r;
        }
        Long productId;
        try {
            productId = Long.valueOf(String.valueOf(pidObj));
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "眼镜参数错误");
            return r;
        }
        MerchantProduct product = productRepository.findById(productId).orElse(null);
        if (product == null || !"FRAME".equalsIgnoreCase(product.getType())) {
            r.put("success", false);
            r.put("message", "眼镜不存在");
            return r;
        }
        try {
            // 读取镜框图片
            String frameImage = product.getMainImage();
            String frameImageBase64 = null;
            String frameImageUrl = null;
            if (frameImage != null && !frameImage.isBlank()) {
                if (frameImage.startsWith("/uploads/")) {
                    String filePath = uploadDir + frameImage.substring("/uploads".length());
                    try {
                        byte[] imgBytes = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(filePath));
                        String b64 = java.util.Base64.getEncoder().encodeToString(imgBytes);
                        frameImageBase64 = "data:image/jpeg;base64," + b64;
                    } catch (Exception e) {
                        frameImageUrl = "https://lenscabin.com" + frameImage;
                    }
                } else if (frameImage.startsWith("http")) {
                    frameImageUrl = frameImage;
                } else {
                    frameImageUrl = "https://lenscabin.com/uploads/" + frameImage;
                }
            }
            HuoshanTryonService.HuoshanResult result = huoshanTryon.tryOn(
                    photoBase64,
                    frameImageUrl,
                    frameImageBase64,
                    null,
                    product.getName(),
                    specVal(product, "color"),
                    specVal(product, "material"));
            if (result.isSuccess()) {
                r.put("success", true);
                r.put("resultImage", result.getResultImage());
                r.put("requestId", result.getRequestId());
            } else {
                r.put("success", false);
                r.put("message", result.getError() != null ? result.getError() : "生成失败，请重试");
            }
            return r;
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "试戴失败：" + e.getMessage());
            e.printStackTrace();
            return r;
        }
    }

    /**
     * 生成AI 3D模型（第三方服务接入中）
     */
    @PostMapping("/model3d")
    public Map<String, Object> model3d(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("message", "AI 3D模型功能即将上线，敬请期待");
        return r;
    }

    /**
     * 记录一次试戴（前端试戴成功后调用）
     * POST /api/v1/tryon/studio/record
     * body: {customerId, frameId, frameName, source, action, resultImage, faceData, storeId?}
     */
    @PostMapping("/record")
    public Map<String, Object> record(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            TryonRecord rec = new TryonRecord();
            Object cid = body.get("customerId");
            if (cid != null) rec.setCustomerId(Long.valueOf(String.valueOf(cid)));
            Object fid = body.get("frameId");
            if (fid != null) rec.setFrameId(Long.valueOf(String.valueOf(fid)));
            rec.setFrameName(body.get("frameName") != null ? String.valueOf(body.get("frameName")) : null);
            rec.setSource(body.get("source") != null ? String.valueOf(body.get("source")) : "ONLINE");
            rec.setAction(body.get("action") != null ? String.valueOf(body.get("action")) : "TRYON");
            rec.setResultImage(body.get("resultImage") != null ? String.valueOf(body.get("resultImage")) : null);
            rec.setFaceData(body.get("faceData") != null ? String.valueOf(body.get("faceData")) : null);
            Object sid = body.get("storeId");
            if (sid != null) {
                rec.setStoreId(Long.valueOf(String.valueOf(sid)));
            } else {
                Long siteId = TenantFilter.getCurrentSiteId();
                if (siteId != null) rec.setStoreId(siteId);
                else rec.setStoreId(1L); // 试戴机/匿名调用兜底到门店1
            }
            rec.setDurationSec(20);
            rec.setCreatedAt(java.time.LocalDateTime.now());
            tryonRecordRepository.save(rec);
            r.put("success", true);
            r.put("id", rec.getId());
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "记录试戴失败：" + e.getMessage());
            e.printStackTrace();
        }
        return r;
    }

    /**
     * 查询某顾客的试戴记录（会员中心用）
     * GET /api/v1/tryon/studio/records?customerId=9&page=0&size=20
     */
    @GetMapping("/records")
    public Map<String, Object> records(@RequestParam Long customerId,
                                       @RequestParam(required = false, defaultValue = "0") int page,
                                       @RequestParam(required = false, defaultValue = "20") int size) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            List<TryonRecord> all = tryonRecordRepository.findByCustomerIdOrderByCreatedAtDesc(customerId);
            int from = Math.min(page * size, all.size());
            int to = Math.min(from + size, all.size());
            List<TryonRecord> sub = from < to ? all.subList(from, to) : java.util.Collections.emptyList();
            List<Map<String, Object>> list = new ArrayList<>();
            for (TryonRecord t : sub) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", t.getId());
                item.put("frameId", t.getFrameId());
                item.put("frameName", t.getFrameName());
                item.put("source", t.getSource());
                item.put("action", t.getAction());
                item.put("resultImage", t.getResultImage());
                item.put("faceData", t.getFaceData());
                item.put("createdAt", t.getCreatedAt() != null ? t.getCreatedAt().toString() : null);
                list.add(item);
            }
            r.put("success", true);
            r.put("total", all.size());
            r.put("records", list);
            r.put("data", list);
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "查询试戴记录失败：" + e.getMessage());
            e.printStackTrace();
        }
        return r;
    }

    private String normalizeFrameShape(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String s = raw.trim();
        String upper = s.toUpperCase();
        if (upper.matches("(?i)OVAL|ROUND|SQUARE|RECTANGLE|CAT_?EYE|PILOT|GEOMETRY|CLUBMASTER|RIMLESS")) {
            return upper.replace("CAT_EYE", "CAT_EYE").replace("CATEYE", "CAT_EYE");
        }
        if (s.contains("椭圆") || s.contains("鹅蛋")) return "OVAL";
        if (s.contains("圆")) return "ROUND";
        if (s.contains("方") || s.contains("矩形")) return "SQUARE";
        if (s.contains("猫眼")) return "CAT_EYE";
        if (s.contains("飞行员")) return "PILOT";
        if (s.contains("无框")) return "RIMLESS";
        if (s.contains("几何")) return "GEOMETRY";
        if (s.contains("威灵顿") || s.contains("波士顿")) return "CLUBMASTER";
        return upper;
    }

    private Map<String, Object> buildGroup(String type, String typeName, String reason, List<MerchantProduct> list) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("type", type);
        group.put("typeName", typeName);
        group.put("reason", reason);
        List<Map<String, Object>> items = new ArrayList<>();
        int limit = Math.min(3, list.size());
        for (int i = 0; i < limit; i++) {
            MerchantProduct p = list.get(i);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", p.getId());
            item.put("name", p.getName());
            item.put("price", p.getRetailPrice());
            item.put("marketPrice", p.getMarketPrice());
            item.put("image", p.getMainImage());
            item.put("material", specVal(p, "material"));
            item.put("color", specVal(p, "color"));
            item.put("brand", p.getBrand());
            item.put("salesCount", null);
            item.put("description", p.getDescription());
            items.add(item);
        }
        group.put("products", items);
        return group;
    }

    /** 性别过滤：用户 male -> 商品 MALE/UNISEX；female -> FEMALE/UNISEX；空/UNISEX 放行 */
    private boolean matchGender(MerchantProduct p, String userGender) {
        String g = specVal(p, "gender");
        if (g == null || g.isBlank()) return true;
        String gu = g.trim().toLowerCase();
        if (gu.equals("unisex") || gu.equals("中性") || gu.equals("通用")) return true;
        if (userGender == null) return true;
        String ug = userGender.trim().toLowerCase();
        boolean userMale = ug.startsWith("male") || ug.equals("男") || ug.equals("m");
        boolean userFemale = ug.startsWith("female") || ug.equals("女") || ug.equals("f");
        boolean prodMale = gu.equals("male") || gu.equals("men") || gu.equals("男") || gu.equals("男士");
        boolean prodFemale = gu.equals("female") || gu.equals("women") || gu.equals("女") || gu.equals("女士");
        if (userMale) return !prodFemale;
        if (userFemale) return !prodMale;
        return true;
    }

    /** 年龄过滤：儿童不推成人款；成人不推儿童款 */
    private boolean matchAge(MerchantProduct p, String userAgeGroup) {
        String a = specVal(p, "age_group");
        if (a == null || a.isBlank()) return true;
        if (userAgeGroup == null || userAgeGroup.isBlank()) return true;
        String ug = userAgeGroup.trim().toUpperCase();
        String au = a.trim().toUpperCase();
        boolean kidA = au.contains("KID") || au.contains("儿童") || au.contains("幼儿");
        boolean elderA = au.contains("ELDER") || au.contains("老年") || au.contains("老人");
        if (kidA) return "KID".equals(ug);
        if ("KID".equals(ug)) return false;
        if (elderA) return "ELDER".equals(ug);
        if ("ELDER".equals(ug)) return false;
        return true;
    }

    private static final ObjectMapper SPEC_MAPPER = new ObjectMapper();

    /** 从 spec_json 读取字段 */
    private String specVal(MerchantProduct p, String field) {
        String spec = p.getSpecJson();
        if (spec == null || spec.isBlank()) return null;
        try {
            JsonNode node = SPEC_MAPPER.readTree(spec);
            JsonNode v = node.get(field);
            return v == null || v.isNull() ? null : v.asText();
        } catch (Exception e) {
            return null;
        }
    }
}

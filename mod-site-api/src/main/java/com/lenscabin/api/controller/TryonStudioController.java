package com.lenscabin.api.controller;

import com.lenscabin.common.entity.Product;
import com.lenscabin.common.entity.TryonRecord;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.repository.ProductRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.repository.TryonRecordRepository;
import com.lenscabin.saas.filter.TenantFilter;
import com.lenscabin.saas.service.FaceAnalyzerService;
import com.lenscabin.saas.service.HuoshanTryonService;
import com.lenscabin.saas.service.SiteProductService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.*;

import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * AI试戴工作室API - 从mod-site-frontend的TryonController移植
 * 路径: /api/v1/tryon/studio/*
 */
@RestController
@RequestMapping("/api/v1/tryon/studio")
public class TryonStudioController {

    private final SiteProductService productService;
    private final ProductRepository productRepository;
    private final FaceAnalyzerService faceAnalyzer;
    private final HuoshanTryonService huoshanTryon;
    private final TryonRecordRepository tryonRecordRepository;
    private final StoreMemberRepository storeMemberRepository;

    @Value("${app.upload.dir:/data/lenscabin/uploads}")
    private String uploadDir;

    public TryonStudioController(SiteProductService productService,
                                 ProductRepository productRepository,
                                 FaceAnalyzerService faceAnalyzer,
                                 HuoshanTryonService huoshanTryon,
                                 TryonRecordRepository tryonRecordRepository,
                                 StoreMemberRepository storeMemberRepository) {
        this.productService = productService;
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

            // 2. 从当前站点商品中按推荐形状分组
            Long siteId = TenantFilter.getCurrentSiteId();
            if (siteId == null) siteId = 1L;
            List<Product> products = productRepository.findBySiteIdAndStatus(siteId, "ACTIVE", PageRequest.of(0, 200)).getContent();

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
            Map<String, List<Product>> byShape = new LinkedHashMap<>();
            for (Product p : products) {
                if (p.getFrameShape() == null || p.getFrameShape().isBlank()) continue;
                if (!matchGender(p, gender)) continue;
                if (!matchAge(p, ageGroup)) continue;
                String key = normalizeFrameShape(p.getFrameShape());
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
                List<Product> list = byShape.get(shape);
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
            for (Map.Entry<String, List<Product>> e : byShape.entrySet()) {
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
        Product product = productService.getProductById(productId);
        if (product == null) {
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
                    product.getFrameColor(),
                    product.getFrameMaterial());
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

    private Map<String, Object> buildGroup(String type, String typeName, String reason, List<Product> list) {
        Map<String, Object> group = new LinkedHashMap<>();
        group.put("type", type);
        group.put("typeName", typeName);
        group.put("reason", reason);
        List<Map<String, Object>> items = new ArrayList<>();
        int limit = Math.min(3, list.size());
        for (int i = 0; i < limit; i++) {
            Product p = list.get(i);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", p.getId());
            item.put("name", p.getName());
            item.put("price", p.getPrice());
            item.put("image", p.getMainImage());
            item.put("material", p.getFrameMaterial());
            item.put("color", p.getFrameColor());
            item.put("brand", p.getBrand());
            item.put("salesCount", p.getSalesCount());
            item.put("description", p.getDescription());
            items.add(item);
        }
        group.put("products", items);
        return group;
    }

    /** 性别过滤：用户 male -> 商品 MALE/UNISEX；female -> FEMALE/UNISEX；空/UNISEX 放行 */
    private boolean matchGender(Product p, String userGender) {
        String g = p.getGender();
        if (g == null || g.isBlank() || "UNISEX".equalsIgnoreCase(g)) return true;
        if (userGender == null) return true;
        String ug = userGender.trim().toLowerCase();
        if (ug.startsWith("male") || ug.equals("男") || ug.equals("m")) return "MALE".equalsIgnoreCase(g);
        if (ug.startsWith("female") || ug.equals("女") || ug.equals("f")) return "FEMALE".equalsIgnoreCase(g);
        return true;
    }

    /** 年龄过滤：用户 KID -> 商品 KID/ALL；YOUTH -> YOUTH/ALL；ELDER -> ELDER/ALL；MIDDLE -> MIDDLE/ALL */
    private boolean matchAge(Product p, String userAgeGroup) {
        String a = p.getAgeGroup();
        if (a == null || a.isBlank() || "ALL".equalsIgnoreCase(a)) return true;
        if (userAgeGroup == null || userAgeGroup.isBlank()) return true;
        String ug = userAgeGroup.trim().toUpperCase();
        // 儿童优先：儿童不推成人款；成人不推儿童款
        if ("KID".equalsIgnoreCase(a)) return "KID".equals(ug);
        if ("KID".equals(ug)) return "KID".equalsIgnoreCase(a) || "ALL".equalsIgnoreCase(a);
        return ug.equalsIgnoreCase(a);
    }
}
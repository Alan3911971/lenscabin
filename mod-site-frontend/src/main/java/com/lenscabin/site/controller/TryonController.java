package com.lenscabin.site.controller;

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
import com.lenscabin.saas.service.UserSession;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.beans.factory.annotation.Value;

import java.time.format.DateTimeFormatter;
import java.util.*;

@Controller
@RequestMapping("/tryon")
public class TryonController {

    private final SiteProductService productService;
    private final ProductRepository productRepository;
    private final FaceAnalyzerService faceAnalyzer;
    private final HuoshanTryonService huoshanTryon;
    private final TryonRecordRepository tryonRecordRepository;
    private final StoreMemberRepository storeMemberRepository;

    @Value("${app.upload.dir:/data/lenscabin/uploads}")
    private String uploadDir;

    public TryonController(SiteProductService productService,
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

    @GetMapping
    public String tryon(@RequestParam(required = false) Long productId, Model model) {
        // Redirect to studio, preserving productId so it can auto-select the product
        if (productId != null) {
            return "redirect:/tryon/studio?productId=" + productId;
        }
        return "redirect:/tryon/studio";
    }

    /**
     * AI试戴工作室 - 上传照片 + 脸型分析 + 分类推荐镜框
     */
    @GetMapping("/studio")
    public String studio(@RequestParam(required = false) Long productId, Model model, HttpSession session) {
        Long siteId = TenantFilter.getCurrentSiteId();
        List<Product> products = productRepository.findBySiteIdAndStatus(siteId, "ACTIVE", org.springframework.data.domain.PageRequest.of(0, 50)).getContent();
        model.addAttribute("products", products);
        model.addAttribute("faceShapes", FaceAnalyzerService.FACE_NAMES);
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("user", AuthController.getCurrentUser(session));
        // Pre-selected product for direct tryon from homepage
        if (productId != null) {
            Product selected = productService.getProductById(productId);
            if (selected != null) {
                model.addAttribute("selectedProductId", productId);
                model.addAttribute("selectedProduct", selected);
            }
        }
        return "site/tryon-studio";
    }

    /**
     * 脸型分析 + 分类推荐
     * POST /tryon/studio/analyze  body: {"photoBase64": "..."}
     * 返回: { success, faceShape, faceName, advice, confidence, groups: [{type, typeName, reason, products: [3]}] }
     */
    @PostMapping("/studio/analyze")
    @ResponseBody
    public Map<String, Object> analyze(@RequestBody Map<String, Object> body, HttpSession session) {
        Map<String, Object> r = new LinkedHashMap<>();
        UserSession user = AuthController.getCurrentUser(session);
        if (user == null) {
            r.put("success", false);
            r.put("message", "请先登录会员后再使用 AI 试戴");
            return r;
        }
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
            r.put("success", true);
            r.put("faceShape", faceShape);
            r.put("faceName", analysis.get("faceName"));
            r.put("advice", analysis.get("advice"));
            r.put("confidence", analysis.get("confidence"));

            // 2. 从当前站点商品中按推荐形状分组
            Long siteId = TenantFilter.getCurrentSiteId();
            List<Product> products = productRepository.findBySiteIdAndStatus(siteId, "ACTIVE", org.springframework.data.domain.PageRequest.of(0, 200)).getContent();

            // 推荐形状优先级（脸型 -> 镜框形状）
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

            // 分组：优先推荐的形状在前
            List<Map<String, Object>> groups = new ArrayList<>();
            Map<String, List<Product>> byShape = new LinkedHashMap<>();
            for (Product p : products) {
                if (p.getFrameShape() == null || p.getFrameShape().isBlank()) continue;
                String key = normalizeFrameShape(p.getFrameShape());
                byShape.computeIfAbsent(key, k -> new ArrayList<>()).add(p);
            }

            // LLM 生成个性化推荐理由（含明星案例、平台热度、搭配建议）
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
            return r;
        }
    }

    /**
     * 生成试戴图
     * POST /tryon/studio/generate  body: {"photoBase64": "...", "productId": 1}
     * 返回: { success, resultImage, requestId, message }
     */
    @PostMapping("/studio/generate")
    @ResponseBody
    public Map<String, Object> generate(@RequestBody Map<String, Object> body, HttpSession session) {
        Map<String, Object> r = new LinkedHashMap<>();
        UserSession user = AuthController.getCurrentUser(session);
        if (user == null) {
            r.put("success", false);
            r.put("message", "请先登录会员后再使用 AI 试戴");
            return r;
        }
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
            // Read frame image from local filesystem, convert to base64 for Ark API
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
                        frameImageUrl = "http://localhost:8080" + frameImage;
                    }
                } else if (frameImage.startsWith("http")) {
                    frameImageUrl = frameImage;
                } else {
                    frameImageUrl = "http://localhost:8080/uploads/" + frameImage;
                }
            }
            HuoshanTryonService.HuoshanResult result = huoshanTryon.tryOn(
                    photoBase64,
                    frameImageUrl,
                    frameImageBase64,
                    null,                   // C端不扣门店额度
                    product.getName(),
                    product.getFrameColor(),
                    product.getFrameMaterial());
            if (result.isSuccess()) {
                r.put("success", true);
                r.put("resultImage", result.getResultImage());
                r.put("requestId", result.getRequestId());
                // 试戴结果留存用户档案
                try {
                    TryonRecord rec = new TryonRecord();
                    rec.setCustomerId(user.getUserId());
                    rec.setStoreId(TenantFilter.getCurrentSiteId());
                    rec.setSource("ONLINE");
                    rec.setAction("TRYON");
                    rec.setFrameId(productId);
                    rec.setFrameName(product.getName());
                    rec.setResultImage(result.getResultImage());
                    rec.setSnapshotUrl(result.getResultImage());
                    tryonRecordRepository.save(rec);
                    // MEMBER-FULL-001: upsert 门店会员 (channel=ONLINE)
                    try {
                        Long siteId = TenantFilter.getCurrentSiteId();
                        StoreMember sm = storeMemberRepository.findByStoreIdAndUserId(siteId, user.getUserId()).orElse(null);
                        if (sm == null) {
                            sm = new StoreMember();
                            sm.setStoreId(siteId);
                            sm.setUserId(user.getUserId());
                            sm.setChannel("ONLINE");
                            sm.setName(user.getUsername());
                            sm.setPhone(user.getPhone());
                            sm.setStatus("ACTIVE");
                            sm.setLastVisitAt(java.time.LocalDateTime.now());
                            storeMemberRepository.save(sm);
                        } else {
                            sm.setLastVisitAt(java.time.LocalDateTime.now());
                            if (sm.getName() == null) sm.setName(user.getUsername());
                            if (sm.getPhone() == null) sm.setPhone(user.getPhone());
                            storeMemberRepository.save(sm);
                        }
                    } catch (Exception ignored) {
                        // upsert 失败不影响试戴主流程
                    }
                } catch (Exception ignored) {
                    // 记录失败不影响试戴主流程
                }
            } else {
                r.put("success", false);
                r.put("message", result.getError() != null ? result.getError() : "生成失败，请重试");
            }
            return r;
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "试戴失败：" + e.getMessage());
            return r;
        }
    }

    /**
     * 我的 AI 试戴记录（登录会员）
     * GET /tryon/studio/records
     * 返回: { success, records: [{id, image, productName, createdAt}] }
     */
    @GetMapping("/studio/records")
    @ResponseBody
    public Map<String, Object> records(HttpSession session) {
        Map<String, Object> r = new LinkedHashMap<>();
        UserSession user = AuthController.getCurrentUser(session);
        if (user == null) {
            r.put("success", false);
            r.put("message", "请先登录会员后再查看试戴记录");
            return r;
        }
        try {
            List<TryonRecord> list = tryonRecordRepository.findByCustomerIdOrderByCreatedAtDesc(user.getUserId());
            DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
            List<Map<String, Object>> records = new ArrayList<>();
            for (TryonRecord rec : list) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", rec.getId());
                String img = rec.getResultImage();
                if (img == null || img.isEmpty()) img = rec.getSnapshotUrl();
                if (img != null && img.length() > 20000) {
                    img = img.substring(0, 120) + "…(截图过大，已省略)";
                }
                m.put("image", img);
                m.put("productName", rec.getFrameName());
                m.put("createdAt", rec.getCreatedAt() == null ? "" : fmt.format(rec.getCreatedAt()));
                records.add(m);
            }
            r.put("success", true);
            r.put("records", records);
            return r;
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "加载失败：" + e.getMessage());
            return r;
        }
    }

    /**
     * 生成 AI 3D 模型（第三方服务接入中）
     * POST /tryon/studio/model3d  body: {"photoBase64": "..."}
     * 返回: { success, modelUrl, message }
     */
    @PostMapping("/studio/model3d")
    @ResponseBody
    public Map<String, Object> model3d(@RequestBody Map<String, Object> body, HttpSession session) {
        Map<String, Object> r = new LinkedHashMap<>();
        UserSession user = AuthController.getCurrentUser(session);
        if (user == null) {
            r.put("success", false);
            r.put("message", "请先登录会员后再生成 3D 模型");
            return r;
        }
        String photoBase64 = (String) body.get("photoBase64");
        if (photoBase64 == null || photoBase64.isEmpty()) {
            r.put("success", false);
            r.put("message", "缺少照片参数");
            return r;
        }
        // 第三方 3D 生成服务（Tripo/Meshy）接入中；接通后在此调用并返回 modelUrl
        r.put("success", false);
        r.put("message", "AI 3D 模型功能即将上线，敬请期待（第三方服务接入中）");
        return r;
    }

    /**
     * 将中文镜框形状归一化为英文常量
     */
    private String normalizeFrameShape(String raw) {
        if (raw == null || raw.isBlank()) return "";
        String s = raw.trim();
        // 英文直接返回
        String upper = s.toUpperCase();
        if (upper.matches("(?i)OVAL|ROUND|SQUARE|RECTANGLE|CAT_?EYE|PILOT|GEOMETRY|CLUBMASTER|RIMLESS")) {
            return upper.replace("CAT_EYE", "CAT_EYE").replace("CATEYE", "CAT_EYE");
        }
        // 中文 -> 英文映射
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
}

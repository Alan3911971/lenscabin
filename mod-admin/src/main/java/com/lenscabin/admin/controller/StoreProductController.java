package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 门店商品管理 Controller
 * 路径: /admin/store/frames
 * 统一商品库: lc_merchant_product (镜框/镜片/眼镜/耗材全品类)
 * 2026-09-19 清理: 删除废弃的 /lenses(镜片专表) 和 /products(C端商品表), 统一到 lc_merchant_product
 */
@Controller
@RequestMapping("/admin/store")
public class StoreProductController {

    private final MerchantProductRepository productRepo;
    private static final ObjectMapper JSON = new ObjectMapper();

    public StoreProductController(MerchantProductRepository productRepo) {
        this.productRepo = productRepo;
    }

    /**
     * 2026-10-23：SAAS_ADMIN 登录时按跨工厂角色构建会话（AdminHomeController: SessionUser.of(..., "SAAS_ADMIN", null, null)），
     * factoryId 恒为 null；FACTORY_ADMIN 才有工厂 ID。frameList 一直按「null → 默认工厂 1」展示列表，
     * 但 edit/save/delete/batch 却严格匹配会话工厂 → saas_admin 能看列表却打不开编辑、保存被判越权，
     * save 创建分支更会把 null 工厂 ID 写进新商品（列表按工厂 1 查不到 = 隐身商品）。
     * 统一口径：本控制器内所有工厂判定都走这个默认值，与列表一致；调用方恒为非空，equals 也不会 NPE。
     */
    private Long currentFactoryIdOrDefault() {
        Long factoryId = SessionUtils.currentFactoryId();
        return factoryId != null ? factoryId : 1L;
    }

    // ==================== 商品管理(统一商品库 lc_merchant_product) ====================

    @GetMapping("/frames")
    public String frameList(@RequestParam(required = false) String brand,
                            @RequestParam(required = false) String frameMaterial,
                            @RequestParam(required = false) String frameShape,
                            @RequestParam(required = false) String status,
                            @RequestParam(required = false) BigDecimal minPrice,
                            @RequestParam(required = false) BigDecimal maxPrice,
                            Model model) {
        Long factoryId = currentFactoryIdOrDefault();

        List<MerchantProduct> frames = productRepo.findByFactoryIdAndStatus(factoryId, "ACTIVE");
        // 只保留「可配镜的架类商品」：镜框、太阳镜成镜、儿童镜。
        // 2026-12-08：原先只认 type=FRAME / 分类含「镜框」，把样册建档的 12 款太阳镜
        // （type=SUNGLASSES、分类=成镜）和 6 款儿童镜（type=KIDS）整批漏在页面外。
        frames = frames.stream()
                .filter(p -> {
                    String type = p.getType() == null ? "" : p.getType().toUpperCase();
                    String cat = p.getProductCategory() == null ? "" : p.getProductCategory();
                    return "FRAME".equals(type) || "SUNGLASSES".equals(type)
                            || "KIDS".equals(type) || "OPTICAL".equals(type)
                            || "FRAME".equalsIgnoreCase(cat)
                            || cat.contains("镜框") || cat.contains("成镜");
                })
                .filter(p -> p.getName() != null
                        && !p.getName().contains("会员礼包")
                        && !p.getName().contains("E2E")
                        && !p.getName().contains("测试"))
                .collect(Collectors.toList());
        // 品牌/材质/形状/价格筛选
        final String b = brand, m = frameMaterial, s = frameShape, st = status;
        final BigDecimal min = minPrice, max = maxPrice;
        frames = frames.stream().filter(p ->
                        (b == null || b.isEmpty() || (p.getBrand() != null && p.getBrand().contains(b))) &&
                        (m == null || m.isEmpty() || (p.getSpecJson() != null && p.getSpecJson().contains(m))) &&
                        (s == null || s.isEmpty() || (p.getSpecJson() != null && p.getSpecJson().contains(s))) &&
                        (st == null || st.isEmpty() || st.equals(p.getStatus())) &&
                        (min == null || (p.getRetailPrice() != null && p.getRetailPrice().compareTo(min) >= 0)) &&
                        (max == null || (p.getRetailPrice() != null && p.getRetailPrice().compareTo(max) <= 0)))
                .collect(Collectors.toList());

        model.addAttribute("frames", frames);
        // 2026-10-23：模板原 ${f.aiTryon} —— MerchantProduct 实体没有 aiTryon 字段（AI试戴标记存在
        // spec_json.ai_tryon 里），EL1008E。且该错误发生在响应已提交之后，HTTP 码仍是 200 会伪装成
        // 「没坏」（页面其实在 AI试戴徽章处被截断）。预算 id → 是否支持AI试戴 的 Map。
        Map<Long, Boolean> frameAiTryonMap = new LinkedHashMap<>();
        for (MerchantProduct p : frames) {
            boolean aiTryon = false;
            if (p.getSpecJson() != null && !p.getSpecJson().isBlank()) {
                try {
                    Map<String, Object> spec = JSON.readValue(p.getSpecJson(), Map.class);
                    aiTryon = Boolean.TRUE.equals(spec.getOrDefault("ai_tryon", false));
                } catch (Exception ignored) {
                }
            }
            frameAiTryonMap.put(p.getId(), aiTryon);
        }
        model.addAttribute("frameAiTryonMap", frameAiTryonMap);
        model.addAttribute("brand", brand);
        model.addAttribute("frameMaterial", frameMaterial);
        model.addAttribute("frameShape", frameShape);
        model.addAttribute("status", status);
        model.addAttribute("minPrice", minPrice);
        model.addAttribute("maxPrice", maxPrice);
        model.addAttribute("pageTitle", "商品管理");
        return "admin/store/frames/list";
    }

    @GetMapping("/frames/create")
    public String frameCreateForm(Model model) {
        model.addAttribute("frame", new HashMap<String, Object>());
        model.addAttribute("pageTitle", "新建商品");
        return "admin/store/frames/form";
    }

    @GetMapping("/frames/edit/{id}")
    public String frameEditForm(@PathVariable Long id, Model model) {
        MerchantProduct p = productRepo.findById(id).orElse(null);
        // 2026-10-23：与 frameList 同一默认值（SAAS_ADMIN 会话无工厂 ID）；equals 放非空侧，历史 null 工厂商品不再 NPE
        Long factoryId = currentFactoryIdOrDefault();
        if (p == null || !factoryId.equals(p.getFactoryId())) {
            return "redirect:/admin/store/frames";
        }
        model.addAttribute("frame", toFrameMap(p));
        model.addAttribute("pageTitle", "编辑商品");
        return "admin/store/frames/form";
    }

    /**
     * 2026-12-05：旧「发布商品」入口(admin/store/products)自 2026-09-19 统一到商品库后已无页面，
     * 这里保留跳转避免老链接 404，统一落到商品管理。
     */
    @GetMapping("/products")
    public String legacyProductsList() {
        return "redirect:/admin/store/frames";
    }

    @GetMapping("/products/create")
    public String legacyProductsCreate() {
        return "redirect:/admin/store/frames/create";
    }

    @PostMapping("/frames/save")
    public String frameSave(@RequestParam(required = false) Long id,
                            @RequestParam String name,
                            @RequestParam(required = false) String brand,
                            @RequestParam(required = false) String frameMaterial,
                            @RequestParam(required = false) String frameColor,
                            @RequestParam(required = false) String frameShape,
                            @RequestParam(required = false) String frameSize,
                            @RequestParam(required = false) String gender,
                            @RequestParam(required = false) String faceShape,
                            @RequestParam(required = false) String scenario,
                            @RequestParam(required = false) String frameFeature,
                            @RequestParam(required = false) String lensShape,
                            @RequestParam(required = false) String frameStyle,
                            @RequestParam(required = false) String lensWidth,
                            @RequestParam(required = false) String bridgeWidth,
                            @RequestParam(required = false) String templeLength,
                            @RequestParam(required = false) String frameWidth,
                            @RequestParam(required = false) String lensHeight,
                            @RequestParam(required = false) String source,
                            @RequestParam(required = false) String mainImage,
                            @RequestParam(required = false) BigDecimal supplyPrice,
                            @RequestParam(required = false) BigDecimal costPrice,
                            @RequestParam(required = false) BigDecimal retailPrice,
                            @RequestParam(required = false) Integer stock,
                            @RequestParam(required = false) String status,
                            @RequestParam(required = false) String description,
                            @RequestParam(required = false) String recommendedFaceShapes,
                            @RequestParam(required = false, defaultValue = "false") Boolean aiTryon,
                            @RequestParam(required = false, defaultValue = "false") Boolean isHot,
                            @RequestParam(required = false, defaultValue = "false") Boolean isNew,
                            @RequestParam(required = false, defaultValue = "false") Boolean isRecommend,
                            RedirectAttributes ra) {
        MerchantProduct p = (id != null && id > 0) ? productRepo.findById(id).orElse(null) : null;
        Long factoryId = currentFactoryIdOrDefault();
        if (p == null) {
            p = new MerchantProduct();
            p.setFactoryId(factoryId);
            p.setType("FRAME");
            p.setProductCategory("镜框");
            p.setSpecJson("{}");
        }
        // 防越权: 编辑时校验归属当前商家（equals 放非空侧）
        if (p.getId() != null && !factoryId.equals(p.getFactoryId())) {
            ra.addFlashAttribute("error", "无权操作其他商家的商品");
            return "redirect:/admin/store/frames";
        }
        p.setName(name);
        p.setBrand(brand);
        p.setMainImage(mainImage);
        p.setSupplyPrice(supplyPrice);
        // 2026-12-03：总部自己的进货成本，只给总部看；门店后台展示的「成本价」是 supply_price
        if (costPrice != null) p.setCostPrice(costPrice);
        p.setRetailPrice(retailPrice);
        p.setStock(stock != null ? stock : 0);
        p.setStatus(status != null ? status : "ACTIVE");
        p.setDescription(description);
        p.setIsHot(Boolean.TRUE.equals(isHot) ? 1 : 0);
        p.setIsNew(Boolean.TRUE.equals(isNew) ? 1 : 0);
        p.setIsRecommend(Boolean.TRUE.equals(isRecommend) ? 1 : 0);
        // 材质/颜色/框型/尺寸/推荐脸型/AI试戴 存入 spec_json
        try {
            Map<String, Object> spec = new HashMap<>();
            String old = p.getSpecJson();
            if (old != null && !old.isBlank() && !"{}".equals(old.trim())) {
                spec = JSON.readValue(old, Map.class);
            }
            // 2026-12-05：眼镜属性按京东镜架类目口径存 spec_json，上架京东可直接映射
            if (frameMaterial != null && !frameMaterial.isBlank()) p.setMaterial(frameMaterial);
            putIf(spec, "material", frameMaterial);
            putIf(spec, "color", frameColor);
            putIf(spec, "shape", frameShape);
            putIf(spec, "size", frameSize);
            putIf(spec, "gender", gender);
            putIf(spec, "face_shape", faceShape);
            putIf(spec, "scenario", scenario);
            putIf(spec, "frame_feature", frameFeature);
            putIf(spec, "lens_shape", lensShape);
            putIf(spec, "frame_style", frameStyle);
            putIf(spec, "lens_width", lensWidth);
            putIf(spec, "bridge_width", bridgeWidth);
            putIf(spec, "temple_length", templeLength);
            putIf(spec, "frame_width", frameWidth);
            putIf(spec, "lens_height", lensHeight);
            spec.put("source", source != null ? source : "SELF");
            spec.put("recommended_face_shapes", recommendedFaceShapes);
            spec.put("ai_tryon", Boolean.TRUE.equals(aiTryon));
            p.setSpecJson(JSON.writeValueAsString(spec));
        } catch (Exception e) {
            p.setSpecJson("{\"material\":\"" + (frameMaterial != null ? frameMaterial : "") + "\",\"shape\":\"" + (frameShape != null ? frameShape : "") + "\"}");
        }
        productRepo.save(p);
        ra.addFlashAttribute("success", "商品已保存");
        return "redirect:/admin/store/frames";
    }

    @PostMapping("/frames/delete/{id}")
    public String frameDelete(@PathVariable Long id, RedirectAttributes ra) {
        MerchantProduct p = productRepo.findById(id).orElse(null);
        Long factoryId = currentFactoryIdOrDefault();
        if (p != null && factoryId.equals(p.getFactoryId())) {
            productRepo.deleteById(id);
            ra.addFlashAttribute("success", "商品已删除");
        } else {
            ra.addFlashAttribute("error", "商品不存在或无权删除");
        }
        return "redirect:/admin/store/frames";
    }

    @PostMapping("/frames/batch-status")
    public String frameBatchStatus(@RequestParam List<Long> ids,
                                   @RequestParam String status,
                                   RedirectAttributes ra) {
        Long factoryId = currentFactoryIdOrDefault();
        int count = 0;
        for (Long id : ids) {
            MerchantProduct p = productRepo.findById(id).orElse(null);
            if (p != null && factoryId.equals(p.getFactoryId())) {
                p.setStatus(status);
                productRepo.save(p);
                count++;
            }
        }
        ra.addFlashAttribute("success", "已批量" + ("ACTIVE".equals(status) ? "上架" : "下架") + " " + count + " 个商品");
        return "redirect:/admin/store/frames";
    }

    /** 把商品转成模板可绑定的 Map(兼容原 Frame 表单字段) */
    private Map<String, Object> toFrameMap(MerchantProduct p) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", p.getId());
        m.put("name", p.getName());
        m.put("brand", p.getBrand());
        m.put("mainImage", p.getMainImage());
        m.put("supplyPrice", p.getSupplyPrice());
        m.put("retailPrice", p.getRetailPrice());
        m.put("stock", p.getStock());
        m.put("status", p.getStatus());
        m.put("description", p.getDescription());
        m.put("source", "SELF");
        // 2026-10-22：材质用 DB material 列兜底（门店商品多数 spec_json 为空但 material 列有值）。
        // 颜色无 frame_color 列可兜底，只能来自 spec_json，保持空默认值。
        m.put("frameMaterial", p.getMaterial() != null ? p.getMaterial() : "");
        m.put("frameColor", "");
        m.put("frameShape", "");
        m.put("frameSize", "");
        m.put("gender", "");
        m.put("faceShape", "");
        m.put("scenario", "");
        m.put("frameFeature", "");
        m.put("lensShape", "");
        m.put("frameStyle", "");
        m.put("lensWidth", "");
        m.put("bridgeWidth", "");
        m.put("templeLength", "");
        m.put("frameWidth", "");
        m.put("lensHeight", "");
        m.put("recommendedFaceShapes", "");
        m.put("aiTryon", false);
        if (p.getSpecJson() != null && !p.getSpecJson().isBlank()) {
            try {
                Map<String, Object> spec = JSON.readValue(p.getSpecJson(), Map.class);
                m.put("source", spec.getOrDefault("source", "SELF"));
                // 口径统一（与 toProductMap 一致）：material 列优先，spec_json 仅在列为空时兜底
                Object specMaterial = spec.get("material");
                if (String.valueOf(m.get("frameMaterial")).isEmpty()
                        && specMaterial != null && !String.valueOf(specMaterial).isEmpty()) {
                    m.put("frameMaterial", String.valueOf(specMaterial));
                }
                m.put("frameColor", spec.getOrDefault("color", ""));
                m.put("frameShape", spec.getOrDefault("shape", ""));
                m.put("frameSize", spec.getOrDefault("size", ""));
                m.put("gender", spec.getOrDefault("gender", ""));
                m.put("faceShape", spec.getOrDefault("face_shape", ""));
                m.put("scenario", spec.getOrDefault("scenario", ""));
                m.put("frameFeature", spec.getOrDefault("frame_feature", ""));
                m.put("lensShape", spec.getOrDefault("lens_shape", ""));
                m.put("frameStyle", spec.getOrDefault("frame_style", ""));
                m.put("lensWidth", spec.getOrDefault("lens_width", ""));
                m.put("bridgeWidth", spec.getOrDefault("bridge_width", ""));
                m.put("templeLength", spec.getOrDefault("temple_length", ""));
                m.put("frameWidth", spec.getOrDefault("frame_width", ""));
                m.put("lensHeight", spec.getOrDefault("lens_height", ""));
                m.put("recommendedFaceShapes", spec.getOrDefault("recommended_face_shapes", ""));
                m.put("aiTryon", Boolean.TRUE.equals(spec.getOrDefault("ai_tryon", false)));
            } catch (Exception ignored) {}
        }
        // 2026-12-05：旧属性值归一化到京东口径枚举，避免编辑旧商品时下拉不匹配、保存丢值
        m.put("frameShape", normalizeShape(String.valueOf(m.getOrDefault("frameShape", ""))));
        m.put("frameMaterial", normalizeMaterial(String.valueOf(m.getOrDefault("frameMaterial", ""))));
        return m;
    }

    /** 空值不写，避免编辑时把已有属性清成 null */
    private static void putIf(Map<String, Object> spec, String key, String val) {
        if (val != null && !val.trim().isEmpty()) spec.put(key, val.trim());
    }

    /** 旧框型 → 京东「镜框形状」枚举 */
    private static String normalizeShape(String v) {
        if (v == null) return "";
        String s = v.trim();
        if (s.isEmpty() || "null".equals(s)) return "";
        switch (s) {
            case "圆": case "圆框": return "圆框";
            case "方": case "方框": case "方形": return "方形";
            case "椭圆": case "椭圆框": return "椭圆框";
            case "猫眼": return "猫眼";
            case "飞行员": return "飞行员";
            case "蝶形": return "蝶形";
            case "多边形": return "多边形";
            default: return s;
        }
    }

    /** 旧材质 → 京东「镜架材质」枚举 */
    private static String normalizeMaterial(String v) {
        if (v == null) return "";
        String s = v.trim();
        if (s.isEmpty() || "null".equals(s)) return "";
        switch (s) {
            case "钛合金": case "钛金属": return "钛金属";
            case "板材": case "醋酯纤维": return "醋酯纤维";
            case "TR90": case "tr90": return "TR90";
            case "金属": return "金属";
            case "塑料": return "塑料";
            default: return s;
        }
    }
}

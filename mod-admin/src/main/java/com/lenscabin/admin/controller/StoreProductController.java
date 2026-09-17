package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.Category;
import com.lenscabin.common.entity.LensProduct;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.Product;
import com.lenscabin.common.repository.CategoryRepository;
import com.lenscabin.common.repository.LensProductRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.ProductRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 门店镜架/镜片商品管理 Controller
 * 路径: /admin/store/frames 和 /admin/store/lenses
 * 2026-08-06 追加: /admin/store/products 门店商品列表/发布
 * 2026-09-17 改造: 镜架管理统一使用商品表 lc_merchant_product(FRAME), 独立镜框表已删除
 */
@Controller
@RequestMapping("/admin/store")
public class StoreProductController {

    private final MerchantProductRepository productRepo;
    private final LensProductRepository lensRepo;
    private final ProductRepository siteProductRepo;
    private final CategoryRepository categoryRepo;
    private static final ObjectMapper JSON = new ObjectMapper();

    public StoreProductController(MerchantProductRepository productRepo, LensProductRepository lensRepo,
                                  ProductRepository siteProductRepo, CategoryRepository categoryRepo) {
        this.productRepo = productRepo;
        this.lensRepo = lensRepo;
        this.siteProductRepo = siteProductRepo;
        this.categoryRepo = categoryRepo;
    }

    // ==================== 镜架管理(商品表 FRAME) ====================

    @GetMapping("/frames")
    public String frameList(@RequestParam(required = false) String brand,
                            @RequestParam(required = false) String frameMaterial,
                            @RequestParam(required = false) String frameShape,
                            @RequestParam(required = false) String status,
                            @RequestParam(required = false) BigDecimal minPrice,
                            @RequestParam(required = false) BigDecimal maxPrice,
                            Model model) {
        Long factoryId = SessionUtils.currentFactoryId();
        if (factoryId == null) factoryId = 1L;

        List<MerchantProduct> frames = productRepo.findByFactoryIdAndStatus(factoryId, "ACTIVE");
        // 只保留镜框类商品
        frames = frames.stream()
                .filter(p -> "FRAME".equalsIgnoreCase(p.getType())
                        || "镜框".equals(p.getProductCategory())
                        || (p.getProductCategory() != null && p.getProductCategory().contains("镜框")))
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
        model.addAttribute("brand", brand);
        model.addAttribute("frameMaterial", frameMaterial);
        model.addAttribute("frameShape", frameShape);
        model.addAttribute("status", status);
        model.addAttribute("minPrice", minPrice);
        model.addAttribute("maxPrice", maxPrice);
        model.addAttribute("pageTitle", "镜架管理");
        return "admin/store/frames/list";
    }

    @GetMapping("/frames/create")
    public String frameCreateForm(Model model) {
        model.addAttribute("frame", new HashMap<String, Object>());
        model.addAttribute("pageTitle", "新建镜架");
        return "admin/store/frames/form";
    }

    @GetMapping("/frames/edit/{id}")
    public String frameEditForm(@PathVariable Long id, Model model) {
        MerchantProduct p = productRepo.findById(id).orElse(null);
        if (p == null || !p.getFactoryId().equals(SessionUtils.currentFactoryId())) {
            return "redirect:/admin/store/frames";
        }
        model.addAttribute("frame", toFrameMap(p));
        model.addAttribute("pageTitle", "编辑镜架");
        return "admin/store/frames/form";
    }

    @PostMapping("/frames/save")
    public String frameSave(@RequestParam(required = false) Long id,
                            @RequestParam String name,
                            @RequestParam(required = false) String brand,
                            @RequestParam(required = false) String frameMaterial,
                            @RequestParam(required = false) String frameColor,
                            @RequestParam(required = false) String frameShape,
                            @RequestParam(required = false) String frameSize,
                            @RequestParam(required = false) String source,
                            @RequestParam(required = false) String mainImage,
                            @RequestParam(required = false) BigDecimal supplyPrice,
                            @RequestParam(required = false) BigDecimal retailPrice,
                            @RequestParam(required = false) Integer stock,
                            @RequestParam(required = false) String status,
                            @RequestParam(required = false) String description,
                            @RequestParam(required = false) String recommendedFaceShapes,
                            @RequestParam(required = false, defaultValue = "false") Boolean aiTryon,
                            RedirectAttributes ra) {
        MerchantProduct p = (id != null && id > 0) ? productRepo.findById(id).orElse(null) : null;
        if (p == null) {
            p = new MerchantProduct();
            p.setFactoryId(SessionUtils.currentFactoryId());
            p.setType("FRAME");
            p.setProductCategory("镜框");
            p.setSpecJson("{}");
        }
        // 防越权: 编辑时校验归属当前商家
        if (p.getId() != null && !p.getFactoryId().equals(SessionUtils.currentFactoryId())) {
            ra.addFlashAttribute("error", "无权操作其他商家的镜架");
            return "redirect:/admin/store/frames";
        }
        p.setName(name);
        p.setBrand(brand);
        p.setMainImage(mainImage);
        p.setSupplyPrice(supplyPrice);
        p.setRetailPrice(retailPrice);
        p.setStock(stock != null ? stock : 0);
        p.setStatus(status != null ? status : "ACTIVE");
        p.setDescription(description);
        // 材质/颜色/框型/尺寸/推荐脸型/AI试戴 存入 spec_json
        try {
            Map<String, Object> spec = new HashMap<>();
            String old = p.getSpecJson();
            if (old != null && !old.isBlank() && !"{}".equals(old.trim())) {
                spec = JSON.readValue(old, Map.class);
            }
            spec.put("material", frameMaterial);
            spec.put("color", frameColor);
            spec.put("shape", frameShape);
            spec.put("size", frameSize);
            spec.put("source", source != null ? source : "SELF");
            spec.put("recommended_face_shapes", recommendedFaceShapes);
            spec.put("ai_tryon", Boolean.TRUE.equals(aiTryon));
            p.setSpecJson(JSON.writeValueAsString(spec));
        } catch (Exception e) {
            p.setSpecJson("{\"material\":\"" + (frameMaterial != null ? frameMaterial : "") + "\",\"shape\":\"" + (frameShape != null ? frameShape : "") + "\"}");
        }
        productRepo.save(p);
        ra.addFlashAttribute("success", "镜架已保存");
        return "redirect:/admin/store/frames";
    }

    @PostMapping("/frames/delete/{id}")
    public String frameDelete(@PathVariable Long id, RedirectAttributes ra) {
        MerchantProduct p = productRepo.findById(id).orElse(null);
        if (p != null && p.getFactoryId().equals(SessionUtils.currentFactoryId())) {
            productRepo.deleteById(id);
            ra.addFlashAttribute("success", "镜架已删除");
        } else {
            ra.addFlashAttribute("error", "镜架不存在或无权删除");
        }
        return "redirect:/admin/store/frames";
    }

    @PostMapping("/frames/batch-status")
    public String frameBatchStatus(@RequestParam List<Long> ids,
                                   @RequestParam String status,
                                   RedirectAttributes ra) {
        Long factoryId = SessionUtils.currentFactoryId();
        int count = 0;
        for (Long id : ids) {
            MerchantProduct p = productRepo.findById(id).orElse(null);
            if (p != null && p.getFactoryId().equals(factoryId)) {
                p.setStatus(status);
                productRepo.save(p);
                count++;
            }
        }
        ra.addFlashAttribute("success", "已批量" + ("ACTIVE".equals(status) ? "上架" : "下架") + " " + count + " 个镜架");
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
        m.put("frameMaterial", "");
        m.put("frameColor", "");
        m.put("frameShape", "");
        m.put("frameSize", "");
        m.put("recommendedFaceShapes", "");
        m.put("aiTryon", false);
        if (p.getSpecJson() != null && !p.getSpecJson().isBlank()) {
            try {
                Map<String, Object> spec = JSON.readValue(p.getSpecJson(), Map.class);
                m.put("source", spec.getOrDefault("source", "SELF"));
                m.put("frameMaterial", spec.getOrDefault("material", ""));
                m.put("frameColor", spec.getOrDefault("color", ""));
                m.put("frameShape", spec.getOrDefault("shape", ""));
                m.put("frameSize", spec.getOrDefault("size", ""));
                m.put("recommendedFaceShapes", spec.getOrDefault("recommended_face_shapes", ""));
                m.put("aiTryon", Boolean.TRUE.equals(spec.getOrDefault("ai_tryon", false)));
            } catch (Exception ignored) {}
        }
        return m;
    }

    // ==================== 镜片管理 ====================

    @GetMapping("/lenses")
    public String lensList(@RequestParam(required = false) String brand,
                           @RequestParam(required = false) String refractiveIndex,
                           @RequestParam(required = false) String features,
                           @RequestParam(required = false) String status,
                           @RequestParam(required = false) BigDecimal minPrice,
                           @RequestParam(required = false) BigDecimal maxPrice,
                           Model model) {
        Long factoryId = SessionUtils.currentFactoryId();
        if (factoryId == null) factoryId = 1L;

        Specification<LensProduct> spec = buildLensSpec(factoryId, brand, refractiveIndex, features, status, minPrice, maxPrice);
        List<LensProduct> lenses = lensRepo.findAll(spec);

        model.addAttribute("lenses", lenses);
        model.addAttribute("brand", brand);
        model.addAttribute("refractiveIndex", refractiveIndex);
        model.addAttribute("features", features);
        model.addAttribute("status", status);
        model.addAttribute("minPrice", minPrice);
        model.addAttribute("maxPrice", maxPrice);
        model.addAttribute("pageTitle", "镜片管理");
        return "admin/store/lenses/list";
    }

    @GetMapping("/lenses/create")
    public String lensCreateForm(Model model) {
        model.addAttribute("lens", new LensProduct());
        model.addAttribute("pageTitle", "新建镜片");
        return "admin/store/lenses/form";
    }

    @GetMapping("/lenses/edit/{id}")
    public String lensEditForm(@PathVariable Long id, Model model) {
        LensProduct l = lensRepo.findById(id).orElse(null);
        if (l == null || !l.getFactoryId().equals(SessionUtils.currentFactoryId())) {
            return "redirect:/admin/store/lenses";
        }
        model.addAttribute("lens", l);
        model.addAttribute("pageTitle", "编辑镜片");
        return "admin/store/lenses/form";
    }

    @PostMapping("/lenses/save")
    public String lensSave(@RequestParam(required = false) Long id,
                           @RequestParam String name,
                           @RequestParam(required = false) String brand,
                           @RequestParam(required = false) String refractiveIndex,
                           @RequestParam(required = false) String features,
                           @RequestParam(required = false) BigDecimal supplyPrice,
                           @RequestParam(required = false) BigDecimal retailPrice,
                           @RequestParam(required = false) String status,
                           @RequestParam(required = false) String description,
                           RedirectAttributes ra) {
        LensProduct l = (id != null && id > 0) ? lensRepo.findById(id).orElse(new LensProduct()) : new LensProduct();
        // 防越权
        if (l.getId() != null && !l.getFactoryId().equals(SessionUtils.currentFactoryId())) {
            ra.addFlashAttribute("error", "无权操作其他商家的镜片");
            return "redirect:/admin/store/lenses";
        }
        if (l.getId() == null) {
            l.setFactoryId(SessionUtils.currentFactoryId());
        }
        l.setName(name);
        l.setBrand(brand);
        l.setRefractiveIndex(refractiveIndex);
        l.setFeatures(features);
        l.setSupplyPrice(supplyPrice);
        l.setRetailPrice(retailPrice);
        l.setStatus(status != null ? status : "ACTIVE");
        l.setDescription(description);
        lensRepo.save(l);
        ra.addFlashAttribute("success", "镜片已保存");
        return "redirect:/admin/store/lenses";
    }

    @PostMapping("/lenses/delete/{id}")
    public String lensDelete(@PathVariable Long id, RedirectAttributes ra) {
        LensProduct l = lensRepo.findById(id).orElse(null);
        if (l != null && l.getFactoryId().equals(SessionUtils.currentFactoryId())) {
            lensRepo.deleteById(id);
            ra.addFlashAttribute("success", "镜片已删除");
        } else {
            ra.addFlashAttribute("error", "镜片不存在或无权删除");
        }
        return "redirect:/admin/store/lenses";
    }

    @PostMapping("/lenses/batch-status")
    public String lensBatchStatus(@RequestParam List<Long> ids,
                                  @RequestParam String status,
                                  RedirectAttributes ra) {
        Long factoryId = SessionUtils.currentFactoryId();
        int count = 0;
        for (Long id : ids) {
            LensProduct l = lensRepo.findById(id).orElse(null);
            if (l != null && l.getFactoryId().equals(factoryId)) {
                l.setStatus(status);
                lensRepo.save(l);
                count++;
            }
        }
        ra.addFlashAttribute("success", "已批量" + ("ACTIVE".equals(status) ? "上架" : "下架") + " " + count + " 个镜片");
        return "redirect:/admin/store/lenses";
    }

    // ==================== 商品管理(门店商城) ====================

    @GetMapping("/products")
    public String productList(Model model) {
        Long storeId = SessionUtils.currentStoreId();
        if (storeId == null) storeId = 1L;

        final Long sid = storeId;
        List<Product> products = siteProductRepo.findAll().stream()
                .filter(p -> sid.equals(p.getSiteId()))
                .sorted(Comparator.comparing(Product::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());

        model.addAttribute("products", products);
        model.addAttribute("pageTitle", "商品列表");
        return "admin/store/products/list";
    }

    @GetMapping("/products/create")
    public String productCreateForm(Model model) {
        model.addAttribute("product", new Product());
        model.addAttribute("pageTitle", "发布商品");
        return "admin/store/products/form";
    }

    @PostMapping("/products/save")
    public String productSave(@RequestParam String name,
                              @RequestParam BigDecimal price,
                              @RequestParam(required = false) BigDecimal originalPrice,
                              @RequestParam(required = false) String mainImage,
                              @RequestParam(defaultValue = "ACTIVE") String status,
                              RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreId();
        if (storeId == null) storeId = 1L;

        Product p = new Product();
        p.setSiteId(storeId);
        // 门店未建分类时兜底用 0
        Long categoryId = categoryRepo.findBySiteId(storeId).stream()
                .findFirst().map(Category::getId).orElse(0L);
        p.setCategoryId(categoryId);
        p.setName(name);
        p.setPrice(price);
        p.setOriginalPrice(originalPrice);
        p.setMainImage(mainImage);
        p.setStatus(status);
        siteProductRepo.save(p);
        ra.addFlashAttribute("success", "商品已发布");
        return "redirect:/admin/store/products";
    }

    // ==================== 私有方法 ====================

    private Specification<LensProduct> buildLensSpec(Long factoryId, String brand, String refractiveIndex,
                                                      String features, String status,
                                                      BigDecimal minPrice, BigDecimal maxPrice) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("factoryId"), factoryId));
            if (brand != null && !brand.isEmpty()) {
                predicates.add(cb.like(root.get("brand"), "%" + brand + "%"));
            }
            if (refractiveIndex != null && !refractiveIndex.isEmpty()) {
                predicates.add(cb.equal(root.get("refractiveIndex"), refractiveIndex));
            }
            if (features != null && !features.isEmpty()) {
                predicates.add(cb.like(root.get("features"), "%" + features + "%"));
            }
            if (status != null && !status.isEmpty()) {
                predicates.add(cb.equal(root.get("status"), status));
            }
            if (minPrice != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("retailPrice"), minPrice));
            }
            if (maxPrice != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("retailPrice"), maxPrice));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }
}

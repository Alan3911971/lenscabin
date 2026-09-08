package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.Category;
import com.lenscabin.common.entity.Frame;
import com.lenscabin.common.entity.LensProduct;
import com.lenscabin.common.entity.Product;
import com.lenscabin.common.repository.CategoryRepository;
import com.lenscabin.common.repository.FrameRepository;
import com.lenscabin.common.repository.LensProductRepository;
import com.lenscabin.common.repository.ProductRepository;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 门店镜架/镜片商品管理 Controller
 * 路径: /admin/store/frames 和 /admin/store/lenses
 * 2026-08-06 追加: /admin/store/products 门店商品列表/发布
 */
@Controller
@RequestMapping("/admin/store")
public class StoreProductController {

    private final FrameRepository frameRepo;
    private final LensProductRepository lensRepo;
    private final ProductRepository productRepo;
    private final CategoryRepository categoryRepo;

    public StoreProductController(FrameRepository frameRepo, LensProductRepository lensRepo,
                                  ProductRepository productRepo, CategoryRepository categoryRepo) {
        this.frameRepo = frameRepo;
        this.lensRepo = lensRepo;
        this.productRepo = productRepo;
        this.categoryRepo = categoryRepo;
    }

    // ==================== 镜架管理 ====================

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

        Specification<Frame> spec = buildFrameSpec(factoryId, brand, frameMaterial, frameShape, status, minPrice, maxPrice);
        List<Frame> frames = frameRepo.findAll(spec);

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
        model.addAttribute("frame", new Frame());
        model.addAttribute("pageTitle", "新建镜架");
        return "admin/store/frames/form";
    }

    @GetMapping("/frames/edit/{id}")
    public String frameEditForm(@PathVariable Long id, Model model) {
        Frame f = frameRepo.findById(id).orElse(null);
        if (f == null || !f.getFactoryId().equals(SessionUtils.currentFactoryId())) {
            return "redirect:/admin/store/frames";
        }
        model.addAttribute("frame", f);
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
        Frame f = (id != null && id > 0) ? frameRepo.findById(id).orElse(new Frame()) : new Frame();
        // 防越权: 编辑时校验归属当前商家
        if (f.getId() != null && !f.getFactoryId().equals(SessionUtils.currentFactoryId())) {
            ra.addFlashAttribute("error", "无权操作其他商家的镜架");
            return "redirect:/admin/store/frames";
        }
        if (f.getId() == null) {
            f.setFactoryId(SessionUtils.currentFactoryId());
        }
        f.setName(name);
        f.setBrand(brand);
        f.setFrameMaterial(frameMaterial);
        f.setFrameColor(frameColor);
        f.setFrameShape(frameShape);
        f.setFrameSize(frameSize);
        f.setSource(source != null ? source : "SELF");
        f.setMainImage(mainImage);
        f.setSupplyPrice(supplyPrice);
        f.setRetailPrice(retailPrice);
        f.setStock(stock != null ? stock : 0);
        f.setStatus(status != null ? status : "ACTIVE");
        f.setDescription(description);
        f.setRecommendedFaceShapes(recommendedFaceShapes);
        f.setAiTryon(aiTryon);
        frameRepo.save(f);
        ra.addFlashAttribute("success", "镜架已保存");
        return "redirect:/admin/store/frames";
    }

    @PostMapping("/frames/delete/{id}")
    public String frameDelete(@PathVariable Long id, RedirectAttributes ra) {
        Frame f = frameRepo.findById(id).orElse(null);
        if (f != null && f.getFactoryId().equals(SessionUtils.currentFactoryId())) {
            frameRepo.deleteById(id);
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
            Frame f = frameRepo.findById(id).orElse(null);
            if (f != null && f.getFactoryId().equals(factoryId)) {
                f.setStatus(status);
                frameRepo.save(f);
                count++;
            }
        }
        ra.addFlashAttribute("success", "已批量" + ("ACTIVE".equals(status) ? "上架" : "下架") + " " + count + " 个镜架");
        return "redirect:/admin/store/frames";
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
        List<Product> products = productRepo.findAll().stream()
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
        productRepo.save(p);
        ra.addFlashAttribute("success", "商品已发布");
        return "redirect:/admin/store/products";
    }

    // ==================== 私有方法 ====================

    private Specification<Frame> buildFrameSpec(Long factoryId, String brand, String material,
                                                  String shape, String status,
                                                  BigDecimal minPrice, BigDecimal maxPrice) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("factoryId"), factoryId));
            if (brand != null && !brand.isEmpty()) {
                predicates.add(cb.like(root.get("brand"), "%" + brand + "%"));
            }
            if (material != null && !material.isEmpty()) {
                predicates.add(cb.equal(root.get("frameMaterial"), material));
            }
            if (shape != null && !shape.isEmpty()) {
                predicates.add(cb.equal(root.get("frameShape"), shape));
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

package com.lenscabin.admin.controller;
import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Controller; import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
@Controller @RequestMapping("/admin/store/shop-design")
public class ShopDesignController {
    private final ShopTemplateRepository templateRepo; private final ImageAssetRepository assetRepo;
    private final StoreRepository storeRepo;
    public ShopDesignController(ShopTemplateRepository templateRepo, ImageAssetRepository assetRepo, StoreRepository storeRepo){
        this.templateRepo=templateRepo;this.assetRepo=assetRepo;this.storeRepo=storeRepo;}
    @GetMapping("/templates") public String templates(Model m){
        m.addAttribute("templates",templateRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreIdOrDefault()));return "admin/store/shop-design/templates";}
    @GetMapping("/images") public String images(Model m){
        m.addAttribute("images",assetRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreIdOrDefault()));return "admin/store/shop-design/images";}
    @GetMapping("/brand") public String brand(Model m){
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        Store store = storeId == null ? null : storeRepo.findById(storeId).orElse(null);
        m.addAttribute("store", store);
        m.addAttribute("pageTitle", "品牌管理");
        return "admin/store/shop-design/brand";}
}

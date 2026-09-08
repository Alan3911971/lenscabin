package com.lenscabin.admin.controller;
import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Controller; import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
@Controller @RequestMapping("/admin/store/shop-design")
public class ShopDesignController {
    private final ShopTemplateRepository templateRepo; private final ImageAssetRepository assetRepo;
    public ShopDesignController(ShopTemplateRepository templateRepo, ImageAssetRepository assetRepo){
        this.templateRepo=templateRepo;this.assetRepo=assetRepo;}
    @GetMapping("/templates") public String templates(Model m){
        m.addAttribute("templates",templateRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreId()));return "admin/store/shop-design/templates";}
    @GetMapping("/images") public String images(Model m){
        m.addAttribute("images",assetRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreId()));return "admin/store/shop-design/images";}
    @GetMapping("/brand") public String brand(Model m){return "admin/store/shop-design/brand";}
}
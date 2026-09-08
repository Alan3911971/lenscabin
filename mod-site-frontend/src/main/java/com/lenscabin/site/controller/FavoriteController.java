package com.lenscabin.site.controller;

import com.lenscabin.common.entity.Favorite;
import com.lenscabin.common.entity.Product;
import com.lenscabin.common.repository.FavoriteRepository;
import com.lenscabin.common.repository.ProductRepository;
import com.lenscabin.saas.filter.TenantFilter;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Controller
@RequestMapping("/favorites")
public class FavoriteController {

    private final FavoriteRepository favRepo;
    private final ProductRepository productRepo;

    public FavoriteController(FavoriteRepository favRepo, ProductRepository productRepo) {
        this.favRepo = favRepo;
        this.productRepo = productRepo;
    }

    // 收藏列表页
    @GetMapping
    public String list(Model model, HttpSession session) {
        Long userId = currentUserId(session);
        if (userId == null) return "redirect:/login";
        Long siteId = TenantFilter.getCurrentSiteId();
        List<Favorite> favs = favRepo.findBySiteIdAndUserIdOrderByCreatedAtDesc(siteId != null ? siteId : 1L, userId);
        model.addAttribute("favorites", favs);
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/favorites";
    }

    // 添加收藏（AJAX）
    @PostMapping("/add")
    @ResponseBody
    public Map<String, Object> add(@RequestParam Long productId, HttpSession session) {
        Long userId = currentUserId(session);
        if (userId == null) return Map.of("success", false, "message", "请先登录");
        if (favRepo.existsByUserIdAndProductId(userId, productId))
            return Map.of("success", false, "message", "已收藏");

        Favorite fav = new Favorite();
        fav.setSiteId(TenantFilter.getCurrentSiteId() != null ? TenantFilter.getCurrentSiteId() : 1L);
        fav.setUserId(userId);
        fav.setProductId(productId);
        fav.setCreatedAt(LocalDateTime.now());
        productRepo.findById(productId).ifPresent(p -> {
            fav.setProductName(p.getName());
            fav.setProductImage(p.getMainImage());
            fav.setProductPrice(p.getPrice());
        });
        favRepo.save(fav);
        return Map.of("success", true, "message", "收藏成功");
    }

    // 取消收藏（AJAX）
    @PostMapping("/remove")
    @ResponseBody
    public Map<String, Object> remove(@RequestParam Long productId, HttpSession session) {
        Long userId = currentUserId(session);
        if (userId != null) favRepo.deleteByUserIdAndProductId(userId, productId);
        return Map.of("success", true);
    }

    // 检查是否已收藏（AJAX）
    @GetMapping("/check")
    @ResponseBody
    public Map<String, Object> check(@RequestParam Long productId, HttpSession session) {
        Long userId = currentUserId(session);
        boolean fav = userId != null && favRepo.existsByUserIdAndProductId(userId, productId);
        return Map.of("favorited", fav);
    }

    // 收藏数
    @GetMapping("/count")
    @ResponseBody
    public Map<String, Object> count(HttpSession session) {
        Long userId = currentUserId(session);
        long count = userId != null ? favRepo.countByUserId(userId) : 0;
        return Map.of("count", count);
    }

    private Long currentUserId(HttpSession session) {
        Object user = session.getAttribute("lenscabin_user");
        if (user instanceof Map) return (Long) ((Map<?,?>) user).get("id");
        return null;
    }
}

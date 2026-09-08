package com.lenscabin.site.controller;

import com.lenscabin.common.entity.CartItem;
import com.lenscabin.common.entity.Product;
import com.lenscabin.saas.filter.TenantFilter;
import com.lenscabin.saas.service.CartService;
import com.lenscabin.saas.service.UserSession;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Controller
@RequestMapping("/cart")
public class CartController {

    private final CartService cartService;

    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    @GetMapping
    public String cartPage(HttpSession session, Model model) {
        UserSession user = AuthController.getCurrentUser(session);
        if (user == null) return "redirect:/login";

        Long siteId = TenantFilter.getCurrentSiteId();
        List<CartItem> items = cartService.getCart(siteId, user.getUserId());
        BigDecimal total = cartService.getTotal(items);

        model.addAttribute("cartItems", items);
        model.addAttribute("total", total);
        model.addAttribute("cartCount", items.size());
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("user", user);
        return "site/cart";
    }

    @PostMapping("/add")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> add(@RequestParam Long productId,
                                                    @RequestParam(defaultValue = "1") int quantity,
                                                    HttpSession session) {
        UserSession user = AuthController.getCurrentUser(session);
        if (user == null) {
            return ResponseEntity.ok(Map.of("success", false, "message", "请先登录"));
        }
        Long siteId = TenantFilter.getCurrentSiteId();
        cartService.addItem(siteId, user.getUserId(), productId, quantity);
        int count = cartService.getCartCount(siteId, user.getUserId());
        return ResponseEntity.ok(Map.of("success", true, "message", "已加入购物车", "cartCount", count));
    }

    @PostMapping("/update")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> update(@RequestParam Long itemId,
                                                       @RequestParam int quantity) {
        CartItem item = cartService.updateQuantity(itemId, quantity);
        return ResponseEntity.ok(Map.of("success", true));
    }

    @PostMapping("/remove")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> remove(@RequestParam Long itemId) {
        cartService.removeItem(itemId);
        return ResponseEntity.ok(Map.of("success", true));
    }

    @GetMapping("/count")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> count(HttpSession session) {
        UserSession user = AuthController.getCurrentUser(session);
        if (user == null) return ResponseEntity.ok(Map.of("count", 0));
        Long siteId = TenantFilter.getCurrentSiteId();
        int count = cartService.getCartCount(siteId, user.getUserId());
        return ResponseEntity.ok(Map.of("count", count));
    }
}

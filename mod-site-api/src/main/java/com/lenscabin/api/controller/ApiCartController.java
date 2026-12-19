package com.lenscabin.api.controller;

import com.lenscabin.common.entity.CartItem;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.CartItemRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/cart")
public class ApiCartController {

    private final CartItemRepository cartRepo;
    private final MerchantProductRepository productRepo;

    public ApiCartController(CartItemRepository cartRepo, MerchantProductRepository productRepo) {
        this.cartRepo = cartRepo;
        this.productRepo = productRepo;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list(@RequestParam Long userId) {
        List<CartItem> items = cartRepo.findBySiteIdAndUserIdOrderByCreatedAtDesc(1L, userId);
        BigDecimal total = items.stream()
            .map(i -> i.getPrice().multiply(BigDecimal.valueOf(i.getQuantity())))
            .reduce(BigDecimal.ZERO, BigDecimal::add);
        return ResponseEntity.ok(Map.of("success", true, "items", items, "total", total));
    }

    @PostMapping("/add")
    public ResponseEntity<Map<String, Object>> add(@RequestBody Map<String, Object> body) {
        Long userId = Long.valueOf(body.get("userId").toString());
        Long productId = Long.valueOf(body.get("productId").toString());
        int quantity = Integer.parseInt(body.getOrDefault("quantity", "1").toString());

        var existing = cartRepo.findBySiteIdAndUserIdAndProductId(1L, userId, productId);
        if (existing.isPresent()) {
            CartItem ci = existing.get();
            ci.setQuantity(ci.getQuantity() + quantity);
            cartRepo.save(ci);
        } else {
            var product = productRepo.findById(productId);
            if (product.isEmpty()) {
                return ResponseEntity.ok(Map.of("success", false, "error", "商品不存在"));
            }
            CartItem ci = new CartItem();
            ci.setSiteId(1L);
            ci.setUserId(userId);
            ci.setProductId(productId);
            ci.setProductName(product.get().getName());
            ci.setProductImage(product.get().getMainImage());
            ci.setPrice(product.get().getRetailPrice());
            ci.setQuantity(quantity);
            ci.setCreatedAt(LocalDateTime.now());
            cartRepo.save(ci);
        }
        return ResponseEntity.ok(Map.of("success", true));
    }

    @PostMapping("/update")
    public ResponseEntity<Map<String, Object>> update(@RequestBody Map<String, Object> body) {
        Long itemId = Long.valueOf(body.get("itemId").toString());
        int quantity = Integer.parseInt(body.get("quantity").toString());
        cartRepo.findById(itemId).ifPresent(ci -> {
            ci.setQuantity(Math.max(0, quantity));
            if (ci.getQuantity() <= 0) cartRepo.delete(ci);
            else cartRepo.save(ci);
        });
        return ResponseEntity.ok(Map.of("success", true));
    }

    @PostMapping("/remove")
    public ResponseEntity<Map<String, Object>> remove(@RequestBody Map<String, Long> body) {
        cartRepo.deleteById(body.get("itemId"));
        return ResponseEntity.ok(Map.of("success", true));
    }
}

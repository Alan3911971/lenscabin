package com.lenscabin.api.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/v1/orders")
public class ApiOrderController {

    private final OrderRepository orderRepo;
    private final OrderItemRepository itemRepo;
    private final CartItemRepository cartRepo;
    private final ProductRepository productRepo;
    private final UserRepository userRepo;
    private final SpectacleOrderRepository spectacleOrderRepo;

    public ApiOrderController(OrderRepository orderRepo, OrderItemRepository itemRepo,
                               CartItemRepository cartRepo, ProductRepository productRepo,
                               UserRepository userRepo, SpectacleOrderRepository spectacleOrderRepo) {
        this.orderRepo = orderRepo;
        this.itemRepo = itemRepo;
        this.cartRepo = cartRepo;
        this.productRepo = productRepo;
        this.userRepo = userRepo;
        this.spectacleOrderRepo = spectacleOrderRepo;
    }

    @SuppressWarnings("unchecked")
    @PostMapping("/create")
    public ResponseEntity<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new HashMap<>();
        // userId 支持数字ID或openid字符串（兼容旧前端传openid）
        Long userId = null;
        Object userIdObj = body.get("userId");
        if (userIdObj != null) {
            String userIdStr = userIdObj.toString();
            try {
                userId = Long.valueOf(userIdStr);
            } catch (NumberFormatException e) {
                // 传的是 openid：按 openid 查用户
                String openid = userIdStr;
                String openidField = (String) body.getOrDefault("openid", "");
                if (!openidField.isBlank() && !openidField.equals(openid)) {
                    openid = openidField;
                }
                userId = userRepo.findByOpenid(openid).map(com.lenscabin.common.entity.User::getId).orElse(null);
                if (userId == null) {
                    r.put("success", false);
                    r.put("error", "用户不存在，请先登录");
                    return ResponseEntity.ok(r);
                }
            }
        }
        if (userId == null) {
            r.put("success", false);
            r.put("error", "用户不存在，请先登录");
            return ResponseEntity.ok(r);
        }
        String addr = (String) body.getOrDefault("shippingAddress", "");

        List<CartItem> items = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        List<Map<String, Object>> itemList = (List<Map<String, Object>>) body.get("items");
        if (itemList != null && !itemList.isEmpty()) {
            for (Map<String, Object> it : itemList) {
                CartItem ci = new CartItem();
                ci.setProductId(Long.valueOf(it.get("productId").toString()));
                ci.setQuantity(Integer.parseInt(it.getOrDefault("quantity", "1").toString()));
                ci.setPrice(new BigDecimal(it.getOrDefault("price", "0").toString()));
                ci.setProductName((String) it.getOrDefault("name", ""));
                ci.setProductImage((String) it.getOrDefault("image", ""));
                items.add(ci);
                total = total.add(ci.getPrice().multiply(BigDecimal.valueOf(ci.getQuantity())));
            }
        } else {
            items = cartRepo.findBySiteIdAndUserIdOrderByCreatedAtDesc(1L, userId);
            if (items.isEmpty()) { r.put("success", false); r.put("error", "购物车为空"); return ResponseEntity.ok(r); }
            for (CartItem ci : items) {
                total = total.add(ci.getPrice().multiply(BigDecimal.valueOf(ci.getQuantity())));
            }
        }
        Order order = new Order();
        order.setOrderNo("API" + System.currentTimeMillis()); order.setSiteId(1L);
        order.setUserId(userId); order.setTotalAmount(total);
        order.setStatus("PENDING"); order.setShippingAddress(addr);
        order.setCreatedAt(LocalDateTime.now());
        order = orderRepo.save(order);
        for (CartItem ci : items) {
            OrderItem oi = new OrderItem(); oi.setOrderId(order.getId());
            oi.setItemType("FRAME"); oi.setFrameId(ci.getProductId());
            oi.setFrameName(ci.getProductName()); oi.setFrameImage(ci.getProductImage());
            oi.setQuantity(ci.getQuantity()); oi.setPrice(ci.getPrice());
            oi.setSubtotal(ci.getPrice().multiply(BigDecimal.valueOf(ci.getQuantity())));
            itemRepo.save(oi);
            productRepo.findById(ci.getProductId()).ifPresent(p -> { p.setStock(p.getStock()-ci.getQuantity()); productRepo.save(p); });
        }
        if (itemList == null || itemList.isEmpty()) { cartRepo.deleteAll(items); }
        r.put("success", true); r.put("orderId", order.getId()); r.put("orderNo", order.getOrderNo());
        return ResponseEntity.ok(r);
    }

    @GetMapping("/list")
    public ResponseEntity<Map<String, Object>> list(@RequestParam(required=false) Long userId,
                                                    @RequestParam(required=false) String phone,
                                                    @RequestParam(defaultValue="1") int page,
                                                    @RequestParam(defaultValue="20") int limit,
                                                    HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        int pageIdx = page > 0 ? page - 1 : 0;
        org.springframework.data.domain.Page<SpectacleOrder> pr;
        // phone 优先：前端登录态下按手机号直接查订单（不依赖 token/userId 解析）
        if (phone != null && !phone.isEmpty()) {
            pr = spectacleOrderRepo.findByConsumerPhoneOrderByCreatedAtDesc(phone, PageRequest.of(pageIdx, limit));
        } else {
            // userId可选：优先从token解析
            if (userId == null) {
                userId = ApiAuthController.resolveUserId(request);
            }
            if (userId == null) {
                // 未登录时返回空列表，不返回401错误，避免前端进入catch分支使用演示数据
                r.put("success", true);
                r.put("total", 0);
                r.put("totalPages", 0);
                r.put("orders", new java.util.ArrayList<>());
                r.put("page", page);
                return ResponseEntity.ok(r);
            }
            pr = spectacleOrderRepo.findByMemberIdOrderByCreatedAtDesc(userId, PageRequest.of(pageIdx, limit));
        }
        java.util.List<java.util.Map<String, Object>> orderList = new java.util.ArrayList<>();
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        mapper.registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
        mapper.disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        for (var od : pr.getContent()) {
            java.util.Map<String, Object> om = mapper.convertValue(od,
                new com.fasterxml.jackson.core.type.TypeReference<java.util.Map<String, Object>>() {});
            // 从SpectacleOrder中构建items列表
            java.util.List<java.util.Map<String, Object>> items = new java.util.ArrayList<>();
            if (od.getFrameName() != null && !od.getFrameName().isEmpty()) {
                java.util.Map<String, Object> frameItem = new java.util.HashMap<>();
                frameItem.put("id", od.getFrameId());
                frameItem.put("name", od.getFrameName());
                frameItem.put("image", "");
                frameItem.put("quantity", 1);
                frameItem.put("price", od.getFramePrice());
                frameItem.put("subtotal", od.getFramePrice());
                frameItem.put("itemType", "FRAME");
                items.add(frameItem);
            }
            if (od.getLensName() != null && !od.getLensName().isEmpty()) {
                java.util.Map<String, Object> lensItem = new java.util.HashMap<>();
                lensItem.put("id", od.getLensId());
                lensItem.put("name", od.getLensName());
                lensItem.put("image", "");
                lensItem.put("quantity", 1);
                lensItem.put("price", od.getLensPrice());
                lensItem.put("subtotal", od.getLensPrice());
                lensItem.put("itemType", "LENS");
                items.add(lensItem);
            }
            om.put("items", items);
            orderList.add(om);
        }
        r.put("success", true); r.put("orders", orderList);
        r.put("total", pr.getTotalElements()); r.put("page", page);
        r.put("totalPages", pr.getTotalPages());
        return ResponseEntity.ok(r);
    }

    @GetMapping("/detail")
    public ResponseEntity<Map<String, Object>> detail(@RequestParam Long orderId) {
        Map<String, Object> r = new HashMap<>();
        var opt = spectacleOrderRepo.findById(orderId);
        if (opt.isEmpty()) { r.put("success", false); r.put("error", "订单不存在"); return ResponseEntity.ok(r); }
        r.put("success", true); r.put("order", opt.get());
        // 从SpectacleOrder中构建items列表
        java.util.List<java.util.Map<String, Object>> items = new java.util.ArrayList<>();
        SpectacleOrder od = opt.get();
        if (od.getFrameName() != null && !od.getFrameName().isEmpty()) {
            java.util.Map<String, Object> frameItem = new java.util.HashMap<>();
            frameItem.put("id", od.getFrameId());
            frameItem.put("name", od.getFrameName());
            frameItem.put("image", "");
            frameItem.put("quantity", 1);
            frameItem.put("price", od.getFramePrice());
            frameItem.put("subtotal", od.getFramePrice());
            frameItem.put("itemType", "FRAME");
            items.add(frameItem);
        }
        if (od.getLensName() != null && !od.getLensName().isEmpty()) {
            java.util.Map<String, Object> lensItem = new java.util.HashMap<>();
            lensItem.put("id", od.getLensId());
            lensItem.put("name", od.getLensName());
            lensItem.put("image", "");
            lensItem.put("quantity", 1);
            lensItem.put("price", od.getLensPrice());
            lensItem.put("subtotal", od.getLensPrice());
            lensItem.put("itemType", "LENS");
            items.add(lensItem);
        }
        r.put("items", items);
        return ResponseEntity.ok(r);
    }
}

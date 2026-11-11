package com.lenscabin.api.controller;

import com.lenscabin.api.service.WechatPayService;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/v1/orders")
public class ApiOrderController {

    private static final Logger log = LoggerFactory.getLogger(ApiOrderController.class);

    private final OrderRepository orderRepo;
    private final OrderItemRepository itemRepo;
    private final OrderLogRepository orderLogRepo;
    private final CartItemRepository cartRepo;
    private final MerchantProductRepository productRepo;
    private final UserRepository userRepo;
    private final SpectacleOrderRepository spectacleOrderRepo;
    private final StoreWechatConfigRepository wechatConfigRepo;
    private final WechatPayService wechatPayService;
    private final FirstOrderDiscountRepository firstOrderRepo;

    public ApiOrderController(OrderRepository orderRepo, OrderItemRepository itemRepo,
                               OrderLogRepository orderLogRepo,
                               CartItemRepository cartRepo, MerchantProductRepository productRepo,
                               UserRepository userRepo, SpectacleOrderRepository spectacleOrderRepo,
                               StoreWechatConfigRepository wechatConfigRepo,
                               WechatPayService wechatPayService,
                               FirstOrderDiscountRepository firstOrderRepo) {
        this.orderRepo = orderRepo;
        this.itemRepo = itemRepo;
        this.orderLogRepo = orderLogRepo;
        this.cartRepo = cartRepo;
        this.productRepo = productRepo;
        this.userRepo = userRepo;
        this.spectacleOrderRepo = spectacleOrderRepo;
        this.wechatConfigRepo = wechatConfigRepo;
        this.wechatPayService = wechatPayService;
        this.firstOrderRepo = firstOrderRepo;
    }

    /** 按商品ID解析展示图：mainImage 优先，其次 images(JSON数组)第一个 */
    private String resolveProductImage(Long productId) {
        if (productId == null) return "";
        try {
            var opt = productRepo.findById(productId);
            if (opt.isEmpty()) return "";
            var p = opt.get();
            if (p.getMainImage() != null && !p.getMainImage().isEmpty()) {
                return p.getMainImage();
            }
            if (p.getImages() != null && !p.getImages().isEmpty()) {
                try {
                    var arr = new com.fasterxml.jackson.databind.ObjectMapper().readTree(p.getImages());
                    if (arr.isArray() && arr.size() > 0) {
                        return arr.get(0).asText();
                    }
                } catch (Exception ignored) {}
            }
            return "";
        } catch (Exception e) {
            return "";
        }
    }

    /** 从 SpectacleOrder 构建前端友好的 items 列表（含真实图片） */
    private java.util.List<java.util.Map<String, Object>> buildItems(SpectacleOrder od) {
        java.util.List<java.util.Map<String, Object>> items = new java.util.ArrayList<>();
        if (od.getFrameName() != null && !od.getFrameName().isEmpty()) {
            java.util.Map<String, Object> frameItem = new java.util.HashMap<>();
            frameItem.put("id", od.getFrameId());
            frameItem.put("name", od.getFrameName());
            frameItem.put("productName", od.getFrameName());
            frameItem.put("image", resolveProductImage(od.getFrameId()));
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
            lensItem.put("productName", od.getLensName());
            lensItem.put("image", resolveProductImage(od.getLensId()));
            lensItem.put("quantity", 1);
            lensItem.put("price", od.getLensPrice());
            lensItem.put("subtotal", od.getLensPrice());
            lensItem.put("itemType", "LENS");
            items.add(lensItem);
        }
        return items;
    }

    /** 把 SpectacleOrder 转换为前端友好的订单 Map（状态小写、补收货/金额/备注等字段） */
    private java.util.Map<String, Object> toOrderMap(SpectacleOrder od) {
        var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
        mapper.registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());
        mapper.disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        java.util.Map<String, Object> om = mapper.convertValue(od,
                new com.fasterxml.jackson.core.type.TypeReference<java.util.Map<String, Object>>() {});
        if (od.getStatus() != null) om.put("status", od.getStatus().toLowerCase());
        om.put("shippingName", od.getReceiverName());
        om.put("shippingPhone", od.getReceiverPhone());
        om.put("shippingAddress", od.getReceiverAddress() != null && !od.getReceiverAddress().isEmpty()
                ? od.getReceiverAddress() : od.getShippingAddress());
        om.put("goodsAmount", od.getTotalAmount());
        om.put("remark", od.getNotes());
        om.put("deliveryType", "EXPRESS".equalsIgnoreCase(od.getDeliveryMode()) ? "express" : "pickup");
        om.put("items", buildItems(od));
        // 加工/物流真实字段（供前端订单流程展示；值为 null 时前端自行降级为"处理中"）
        om.put("processingStatus", od.getProcessingStatus());
        om.put("processingProgress", od.getProcessingProgress());
        om.put("processingNode", od.getProcessingNode());
        om.put("processorName", od.getProcessorName());
        om.put("processingStartAt", od.getProcessingStartAt());
        om.put("processingEndAt", od.getProcessingEndAt());
        om.put("expressCompany", od.getExpressCompany());
        om.put("expressNo", od.getExpressNo());
        om.put("payTime", od.getPayTime());
        om.put("arrivedAt", od.getArrivedAt());
        om.put("pickedUpAt", od.getPickedUpAt());
        // 物流信息对象（有单号/公司才返回，前端 wx:if 依赖）
        if ((od.getExpressNo() != null && !od.getExpressNo().isEmpty())
                || (od.getExpressCompany() != null && !od.getExpressCompany().isEmpty())) {
            java.util.Map<String, Object> logistics = new java.util.HashMap<>();
            logistics.put("company", od.getExpressCompany());
            logistics.put("no", od.getExpressNo());
            logistics.put("lastStatus", "商家已发货，请关注物流动态");
            logistics.put("lastTime", od.getArrivedAt());
            om.put("logistics", logistics);
        }
        // 订单操作记录时间线：lc_order 按 orderNo 关联 lc_order_log（订单创建/支付/加工/发货等真实记录）
        try {
            java.util.List<java.util.Map<String, Object>> logs = new java.util.ArrayList<>();
            orderRepo.findByOrderNo(od.getOrderNo()).ifPresent(lo -> {
                for (OrderLog lg : orderLogRepo.findByOrderIdOrderByCreatedAtAsc(lo.getId())) {
                    java.util.Map<String, Object> lm = new java.util.HashMap<>();
                    lm.put("action", lg.getAction());
                    lm.put("detail", lg.getDetail());
                    lm.put("operator", lg.getOperator());
                    lm.put("time", lg.getCreatedAt());
                    logs.add(lm);
                }
            });
            om.put("logs", logs);
        } catch (Exception e) {
            om.put("logs", new java.util.ArrayList<>());
        }
        return om;
    }

    @SuppressWarnings("unchecked")
    @PostMapping("/create")
    public ResponseEntity<Map<String, Object>> create(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new HashMap<>();
        // userId 支持数字ID或openid字符串（兼容旧前端传openid）
        Long userId = null;
        Object userIdObj = body.get("userId");
        String openid = (String) body.getOrDefault("openid", "");
        if (userIdObj != null) {
            String userIdStr = userIdObj.toString();
            try {
                userId = Long.valueOf(userIdStr);
            } catch (NumberFormatException e) {
                // 传的是 openid：按 openid 查用户
                String openidTmp = userIdStr;
                if (!openid.isBlank() && !openid.equals(openidTmp)) {
                    openid = openidTmp;
                }
                userId = userRepo.findByOpenid(openid).map(User::getId).orElse(null);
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
        String shippingName = (String) body.getOrDefault("shippingName", "");
        String shippingPhone = (String) body.getOrDefault("shippingPhone", "");
        String payMethod = (String) body.getOrDefault("payMethod", "WECHAT");
        String remark = (String) body.getOrDefault("remark", "");
        // 配送方式：express=快递配送 / pickup=门店自取（默认快递）
        String deliveryType = (String) body.getOrDefault("deliveryType", "express");
        String deliveryMode = "pickup".equalsIgnoreCase(deliveryType) ? "PICKUP" : "EXPRESS";

        List<CartItem> items = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        List<Map<String, Object>> itemList = (List<Map<String, Object>>) body.get("items");
        if (itemList != null && !itemList.isEmpty()) {
            for (Map<String, Object> it : itemList) {
                CartItem ci = new CartItem();
                ci.setProductId(Long.valueOf(it.get("productId").toString()));
                ci.setQuantity(Integer.parseInt(it.getOrDefault("quantity", "1").toString()));
                ci.setPrice(new BigDecimal(it.getOrDefault("price", "0").toString()));
                // 兼容前端字段 productName / name
                Object nameObj = it.getOrDefault("productName", it.getOrDefault("name", ""));
                ci.setProductName(nameObj != null ? nameObj.toString() : "");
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

        // ---- 新用户首单优惠（营销中心「首单优惠」配置：启用 + 未过期 + 该用户在本店无已支付订单）----
        // 折扣在后端计算并落库，不信任前端传价；微信支付取 SpectacleOrder.totalAmount，故 total 直接用折后价
        BigDecimal originalTotal = total;
        BigDecimal firstOrderDiscountAmount = BigDecimal.ZERO;
        boolean isFirstOrder = false;
        try {
            FirstOrderDiscount foCfg = firstOrderRepo.findFirstByStoreId(1L).orElse(null);
            boolean foActive = foCfg != null && foCfg.getEnabled() != null && foCfg.getEnabled() == 1
                    && (foCfg.getEndTime() == null || LocalDateTime.now().isBefore(foCfg.getEndTime()));
            if (foActive && total.compareTo(BigDecimal.ZERO) > 0) {
                long paidCount = orderRepo.countByUserIdAndStatusIn(userId,
                        List.of("PAID", "SHIPPED", "DELIVERED", "COMPLETED"));
                if (paidCount == 0) {
                    isFirstOrder = true;
                    BigDecimal rate = foCfg.getDiscountRate() != null ? foCfg.getDiscountRate() : new BigDecimal("0.80");
                    BigDecimal payAmount = total.multiply(rate).setScale(2, RoundingMode.HALF_UP);
                    firstOrderDiscountAmount = total.subtract(payAmount);
                    total = payAmount;
                    log.info("[ApiOrder] 首单优惠生效 userId={} 原价={} 折扣率={} 立减={} 应付={}",
                            userId, originalTotal, rate, firstOrderDiscountAmount, total);
                }
            }
        } catch (Exception foe) {
            // 折扣计算失败绝不阻断下单，回退原价
            log.warn("[ApiOrder] 首单优惠计算失败，按原价下单: {}", foe.getMessage());
            total = originalTotal;
            firstOrderDiscountAmount = BigDecimal.ZERO;
            isFirstOrder = false;
        }

        // 前台订单（lc_order）
        Order order = new Order();
        order.setOrderNo("API" + System.currentTimeMillis());
        order.setSiteId(1L);
        order.setUserId(userId);
        order.setTotalAmount(total);
        order.setDiscountAmount(firstOrderDiscountAmount);
        order.setIsFirstOrder(isFirstOrder ? 1 : 0);
        order.setStatus("PENDING");
        order.setProcessingStatus("PENDING");
        order.setPaymentMethod(payMethod);
        order.setShippingAddress(addr);
        order.setReceiverName(shippingName);
        order.setPhone(shippingPhone);
        order.setCreatedAt(LocalDateTime.now());
        order.setUpdatedAt(LocalDateTime.now());
        order = orderRepo.save(order);

        for (CartItem ci : items) {
            OrderItem oi = new OrderItem();
            oi.setOrderId(order.getId());
            oi.setItemType("FRAME");
            oi.setFrameId(ci.getProductId());
            oi.setFrameName(ci.getProductName());
            oi.setFrameImage(ci.getProductImage());
            oi.setQuantity(ci.getQuantity());
            oi.setPrice(ci.getPrice());
            oi.setSubtotal(ci.getPrice().multiply(BigDecimal.valueOf(ci.getQuantity())));
            itemRepo.save(oi);
            productRepo.findById(ci.getProductId()).ifPresent(p -> { p.setStock(p.getStock()-ci.getQuantity()); productRepo.save(p); });
        }
        if (itemList == null || itemList.isEmpty()) { cartRepo.deleteAll(items); }

        // 同步商家后台订单（lc_spectacle_order）——订单列表/详情/支付都依赖它
        Long spectacleOrderId = null;
        try {
            SpectacleOrder so = new SpectacleOrder();
            so.setOrderNo(order.getOrderNo());
            so.setStoreId(1L);
            so.setMemberId(userId);
            so.setConsumerName(shippingName.isEmpty() ? "小程序用户" : shippingName);
            so.setConsumerPhone(shippingPhone);
            so.setTotalAmount(total);
            so.setActualPayAmount(total);
            so.setFirstOrderDiscount(firstOrderDiscountAmount);
            so.setStatus("PENDING");
            so.setProcessingStatus("PENDING");
            so.setOrderSource("ONLINE");
            so.setOrderType("NORMAL");
            so.setMarketingType("NONE");
            so.setChannelType("ONLINE");
            so.setDeliveryMode(deliveryMode);
            so.setReceiverName(shippingName);
            so.setReceiverPhone(shippingPhone);
            so.setReceiverAddress(addr);
            so.setPaymentMethod(payMethod.toUpperCase());
            if (isFirstOrder) {
                so.setNotes((remark == null ? "" : remark)
                        + " [首单优惠]原价" + originalTotal + "元，立减" + firstOrderDiscountAmount + "元，应付" + total + "元");
            } else {
                so.setNotes(remark);
            }
            so.setCreatedAt(LocalDateTime.now());
            so.setUpdatedAt(LocalDateTime.now());
            if (!items.isEmpty()) {
                so.setFrameId(items.get(0).getProductId());
                so.setFrameName(items.get(0).getProductName());
                so.setFramePrice(items.get(0).getPrice());
            }
            so = spectacleOrderRepo.save(so);
            spectacleOrderId = so.getId();
        } catch (Exception soe) {
            log.warn("[ApiOrder] 同步后台订单失败: {}", soe.getMessage());
        }

        // 生成微信支付参数（小程序 JSAPI v3）——有 openid 才拉起真实支付，否则前端降级模拟支付
        Map<String, Object> payParams = null;
        if (!openid.isEmpty() && spectacleOrderId != null) {
            try {
                String miniAppId = wechatConfigRepo.findByStoreId(1L)
                        .map(StoreWechatConfig::getMiniAppId).orElse(null);
                payParams = wechatPayService.createJsapiPayment(1L, spectacleOrderId, openid, miniAppId);
            } catch (Exception pe) {
                log.error("[ApiOrder] 生成支付参数失败: {}", pe.getMessage());
                r.put("payError", pe.getMessage());
            }
        }
        r.put("success", true);
        r.put("orderId", order.getId());
        r.put("orderNo", order.getOrderNo());
        r.put("payParams", payParams);
        return ResponseEntity.ok(r);
    }

    /** POST /api/v1/orders/{id}/pay — 待支付订单获取小程序支付参数（id 为 SpectacleOrder.id，即列表返回的 id） */
    @PostMapping("/{id}/pay")
    public ResponseEntity<Map<String, Object>> pay(@PathVariable Long id,
                                                   @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> r = new HashMap<>();
        try {
            String openid = body != null && body.get("openid") != null ? body.get("openid").toString() : "";
            if (openid.isEmpty()) {
                r.put("success", false);
                r.put("error", "缺少openid，请先登录");
                return ResponseEntity.ok(r);
            }
            SpectacleOrder so = spectacleOrderRepo.findById(id).orElse(null);
            if (so == null) {
                r.put("success", false);
                r.put("error", "订单不存在");
                return ResponseEntity.ok(r);
            }
            String miniAppId = wechatConfigRepo.findByStoreId(1L)
                    .map(StoreWechatConfig::getMiniAppId).orElse(null);
            Map<String, Object> payParams = wechatPayService.createJsapiPayment(1L, id, openid, miniAppId);
            r.put("success", true);
            r.put("orderId", id);
            r.put("orderNo", so.getOrderNo());
            r.put("payParams", payParams);
        } catch (Exception e) {
            log.error("[ApiOrder] 获取支付参数失败 id={}", id, e);
            r.put("success", false);
            r.put("error", "获取支付参数失败: " + e.getMessage());
        }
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
        // 2026-11-11：订单归属只认登录态。旧实现「phone 优先且完全信任请求参数」，
        // 任意人构造他人手机号即可拉到订单；且无 token 时静默返回 success:true 空数组，
        // 前端显示「暂无订单」而不是提示未登录。userId / phone 入参保留只为兼容旧调用签名，
        // 不再参与身份判定。
        Long authUserId = ApiAuthController.resolveUserId(request);
        if (authUserId == null) {
            r.put("success", false);
            r.put("needLogin", true);
            r.put("error", "请先登录后再查看订单");
            r.put("orders", new java.util.ArrayList<>());
            r.put("total", 0);
            r.put("totalPages", 0);
            r.put("page", page);
            return ResponseEntity.ok(r); // 保持 200，避免前端落到演示数据分支
        }
        // 绑定手机号由服务端从用户表取，绝不取请求参数。
        String boundPhone = userRepo.findById(authUserId)
                .map(u -> u.getPhone())
                .filter(p -> p != null && !p.isBlank())
                .orElse(null);
        org.springframework.data.domain.Page<SpectacleOrder> pr = boundPhone == null
                ? spectacleOrderRepo.findByMemberIdOrderByCreatedAtDesc(authUserId, PageRequest.of(pageIdx, limit))
                : spectacleOrderRepo.findByMemberIdOrConsumerPhoneOrderByCreatedAtDesc(
                        authUserId, boundPhone, PageRequest.of(pageIdx, limit));
        java.util.List<java.util.Map<String, Object>> orderList = new java.util.ArrayList<>();
        for (var od : pr.getContent()) {
            orderList.add(toOrderMap(od));
        }
        r.put("success", true); r.put("orders", orderList);
        r.put("total", pr.getTotalElements()); r.put("page", page);
        r.put("totalPages", pr.getTotalPages());
        return ResponseEntity.ok(r);
    }

    @GetMapping("/detail")
    public ResponseEntity<Map<String, Object>> detail(@RequestParam Long orderId,
                                                      HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        // 2026-11-11：与 /list 同一口径。详情含手机号/地址/金额，
        // 旧实现只凭 orderId 就能取，列表修好后它反而成了更直接的越权入口。
        Long authUserId = ApiAuthController.resolveUserId(request);
        if (authUserId == null) {
            r.put("success", false);
            r.put("needLogin", true);
            r.put("error", "请先登录后再查看订单");
            return ResponseEntity.ok(r);
        }
        var opt = spectacleOrderRepo.findById(orderId);
        if (opt.isEmpty()) { r.put("success", false); r.put("error", "订单不存在"); return ResponseEntity.ok(r); }
        SpectacleOrder od = opt.get();
        String boundPhone = userRepo.findById(authUserId)
                .map(u -> u.getPhone())
                .filter(p -> p != null && !p.isBlank())
                .orElse(null);
        boolean owned = authUserId.equals(od.getMemberId())
                || (boundPhone != null && boundPhone.equals(od.getConsumerPhone()));
        if (!owned) {
            r.put("success", false);
            r.put("error", "无权查看该订单");
            return ResponseEntity.ok(r);
        }
        java.util.Map<String, Object> om = toOrderMap(od);
        r.put("success", true);
        r.put("order", om);
        r.put("items", om.get("items"));
        return ResponseEntity.ok(r);
    }
}

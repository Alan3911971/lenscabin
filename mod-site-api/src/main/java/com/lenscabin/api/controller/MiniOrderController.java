package com.lenscabin.api.controller;

import com.lenscabin.api.service.WechatPayService;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.OrderItem;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreWechatConfig;
import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.OrderItemRepository;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreWechatConfigRepository;
import com.lenscabin.common.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 小程序商城订单/支付接口（对齐 lenscabin-miniapp 前端协议）
 *
 * POST /api/v1/orders/create    创建订单并返回微信支付参数（wx.requestPayment）
 * POST /api/v1/orders/{id}/pay  待支付订单获取支付参数
 *
 * 支付链路：前端 wx.login(code) → /api/v1/wechat/mini-login 换 openid
 *          → 下单携带 openid → 后端 APIv3 JSAPI 统一下单 → 返回 payParams
 *          → 前端 wx.requestPayment 拉起微信支付 → 微信回调 /api/payment/wechat/notify 更新订单
 */
@RestController
@RequestMapping("/api/v1/orders")
public class MiniOrderController {

    private static final Logger log = LoggerFactory.getLogger(MiniOrderController.class);
    private static long orderSeq = 2000;

    private final OrderRepository orderRepo;
    private final OrderItemRepository itemRepo;
    private final SpectacleOrderRepository spectacleOrderRepo;
    private final StoreWechatConfigRepository wechatConfigRepo;
    private final UserRepository userRepo;
    private final WechatPayService wechatPayService;

    public MiniOrderController(OrderRepository orderRepo,
                               OrderItemRepository itemRepo,
                               SpectacleOrderRepository spectacleOrderRepo,
                               StoreWechatConfigRepository wechatConfigRepo,
                               UserRepository userRepo,
                               WechatPayService wechatPayService) {
        this.orderRepo = orderRepo;
        this.itemRepo = itemRepo;
        this.spectacleOrderRepo = spectacleOrderRepo;
        this.wechatConfigRepo = wechatConfigRepo;
        this.userRepo = userRepo;
        this.wechatPayService = wechatPayService;
    }

    /** POST /api/v1/orders/create — 小程序下单（字段对齐前端 orderData） */
    @PostMapping("/create")
    public Map<String, Object> create(@RequestBody Map<String, Object> data) {
        try {
            String openid = data.get("openid") != null ? data.get("openid").toString() : "";
            String phone = data.get("shippingPhone") != null ? data.get("shippingPhone").toString() : "";
            String recipient = data.get("shippingName") != null ? data.get("shippingName").toString() : "";
            String addr = data.get("shippingAddress") != null ? data.get("shippingAddress").toString() : "";
            String payMethod = data.get("payMethod") != null ? data.get("payMethod").toString() : "WECHAT";
            BigDecimal total = new BigDecimal(data.get("totalAmount") != null ? data.get("totalAmount").toString() : "0");

            orderSeq++;
            String orderNo = "LC" + System.currentTimeMillis() + orderSeq;

            // 通过 openid 关联用户
            Long userId = 0L;
            if (!openid.isEmpty()) {
                Optional<User> userOpt = userRepo.findByOpenid(openid);
                if (userOpt.isPresent()) userId = userOpt.get().getId();
            }

            Order order = new Order();
            order.setOrderNo(orderNo);
            order.setSiteId(1L);
            order.setUserId(userId);
            order.setPhone(phone);
            order.setReceiverName(recipient);
            order.setShippingAddress(addr);
            order.setTotalAmount(total);
            order.setStatus("PENDING");
            order.setProcessingStatus("PENDING");
            order.setPaymentMethod(payMethod);
            order.setCreatedAt(LocalDateTime.now());
            order.setUpdatedAt(LocalDateTime.now());
            Order saved = orderRepo.save(order);

            // 订单明细
            Object itemsObj = data.get("items");
            if (saved.getId() != null && itemsObj instanceof List) {
                for (Object o : (List<?>) itemsObj) {
                    if (!(o instanceof Map)) continue;
                    Map<?, ?> it = (Map<?, ?>) o;
                    try {
                        OrderItem oi = new OrderItem();
                        oi.setOrderId(saved.getId());
                        oi.setItemType("FRAME");
                        if (it.get("productId") != null) oi.setFrameId(Long.valueOf(it.get("productId").toString()));
                        oi.setFrameName(it.get("productName") != null ? it.get("productName").toString() : "眼镜");
                        oi.setFrameImage(it.get("image") != null ? it.get("image").toString() : null);
                        oi.setQuantity(it.get("quantity") != null ? Integer.parseInt(it.get("quantity").toString()) : 1);
                        BigDecimal p = new BigDecimal(it.get("price") != null ? it.get("price").toString() : "0");
                        oi.setPrice(p);
                        oi.setSubtotal(p.multiply(BigDecimal.valueOf(oi.getQuantity())));
                        itemRepo.save(oi);
                    } catch (Exception ie) {
                        log.warn("[MiniOrder] 明细落库失败: {}", ie.getMessage());
                    }
                }
            }

            // 同步创建商家后台订单（lc_spectacle_order），使订单在后台可见
            try {
                SpectacleOrder so = new SpectacleOrder();
                so.setOrderNo(orderNo);
                so.setStoreId(1L);
                so.setMemberId(userId > 0 ? userId : null);
                so.setConsumerName(recipient.isEmpty() ? "小程序用户" : recipient);
                so.setConsumerPhone(phone);
                so.setTotalAmount(total);
                so.setActualPayAmount(total);
                so.setStatus("PENDING");
                so.setProcessingStatus("PENDING");
                so.setOrderSource("ONLINE");
                so.setOrderType("NORMAL");
                so.setMarketingType("NONE");
                so.setChannelType("ONLINE");
                so.setDeliveryMode("EXPRESS");
                so.setReceiverName(recipient);
                so.setReceiverPhone(phone);
                so.setReceiverAddress(addr);
                so.setPaymentMethod(payMethod.toUpperCase());
                so.setNotes("小程序线上下单，关联订单号: " + orderNo);
                so.setCreatedAt(LocalDateTime.now());
                so.setUpdatedAt(LocalDateTime.now());
                if (itemsObj instanceof List && !((List<?>) itemsObj).isEmpty()) {
                    Map<?, ?> first = (Map<?, ?>) ((List<?>) itemsObj).get(0);
                    if (first.get("productId") != null) so.setFrameId(Long.valueOf(first.get("productId").toString()));
                    so.setFrameName(first.get("productName") != null ? first.get("productName").toString() : "眼镜");
                    if (first.get("price") != null) so.setFramePrice(new BigDecimal(first.get("price").toString()));
                }
                spectacleOrderRepo.save(so);
            } catch (Exception soe) {
                log.warn("[MiniOrder] 同步后台订单失败: {}", soe.getMessage());
            }

            // 生成微信支付参数（JSAPI v3）
            Map<String, Object> payParams = null;
            String payError = null;
            if (saved.getId() != null && openid != null && !openid.isEmpty()) {
                try {
                    String miniAppId = wechatConfigRepo.findByStoreId(1L)
                            .map(StoreWechatConfig::getMiniAppId).orElse(null);
                    payParams = wechatPayService.createJsapiPayment(1L, saved.getId(), openid, miniAppId);
                } catch (Exception pe) {
                    log.error("[MiniOrder] 生成支付参数失败: {}", pe.getMessage());
                    payError = pe.getMessage();
                }
            }

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("orderId", saved.getId());
            result.put("orderNo", orderNo);
            result.put("payParams", payParams);
            if (payError != null) result.put("payError", payError);
            return result;
        } catch (Exception e) {
            log.error("[MiniOrder] 下单失败", e);
            Map<String, Object> result = new HashMap<>();
            result.put("success", false);
            result.put("message", "下单失败: " + e.getMessage());
            return result;
        }
    }

    /** POST /api/v1/orders/{id}/pay — 待支付订单获取支付参数 */
    @PostMapping("/{id}/pay")
    public Map<String, Object> pay(@PathVariable Long id,
                                   @RequestBody(required = false) Map<String, Object> data) {
        try {
            String openid = data != null && data.get("openid") != null ? data.get("openid").toString() : "";
            Order order = orderRepo.findById(id)
                    .orElseThrow(() -> new RuntimeException("订单不存在 id=" + id));
            if (openid.isEmpty()) {
                Map<String, Object> result = new HashMap<>();
                result.put("success", false);
                result.put("message", "缺少 openid，请先登录");
                return result;
            }
            String miniAppId = wechatConfigRepo.findByStoreId(1L)
                    .map(StoreWechatConfig::getMiniAppId).orElse(null);
            Map<String, Object> payParams = wechatPayService.createJsapiPayment(1L, id, openid, miniAppId);
            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("orderId", id);
            result.put("orderNo", order.getOrderNo());
            result.put("payParams", payParams);
            return result;
        } catch (Exception e) {
            log.error("[MiniOrder] 获取支付参数失败 id={}", id, e);
            Map<String, Object> result = new HashMap<>();
            result.put("success", false);
            result.put("message", "获取支付参数失败: " + e.getMessage());
            return result;
        }
    }
}

package com.lenscabin.api.controller;

import com.lenscabin.api.service.WechatPayService;
import com.lenscabin.api.service.DouyinPayService;
import com.lenscabin.api.service.CouponRedeemService;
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

    /**
     * 允许「确认收货」的订单状态。
     *
     * <p>只认「已经离开门店、货在顾客手上/可取」的三个状态：
     * SHIPPED（快递已发出）、DELIVERED（物流已签收）、PENDING_DELIVERY（自取单已到店待取镜）。
     * PAID / PROCESSING / PENDING 是还没到顾客手里，COMPLETED / CANCELLED 是终态，
     * 这些一律拒绝 —— 否则谁都能把未发货订单直接点成已完成，绕过履约与结算口径。</p>
     */
    private static final Set<String> RECEIVABLE_STATUSES =
            Set.of("SHIPPED", "DELIVERED", "PENDING_DELIVERY", "已发货", "已送达", "待取镜");

    /** 终态：已完成的订单 */
    private static final String STATUS_COMPLETED = "COMPLETED";

    private final OrderRepository orderRepo;
    private final OrderItemRepository itemRepo;
    private final OrderLogRepository orderLogRepo;
    private final CartItemRepository cartRepo;
    private final MerchantProductRepository productRepo;
    private final UserRepository userRepo;
    private final SpectacleOrderRepository spectacleOrderRepo;
    private final StoreWechatConfigRepository wechatConfigRepo;
    private final WechatPayService wechatPayService;
    /** 2026-12-06：抖音小程序担保交易（配置齐全才真收款，否则降级为到店/客服付款） */
    private final DouyinPayService douyinPayService;
    private final FirstOrderDiscountRepository firstOrderRepo;
    private final CouponRecordRepository couponRecordRepo;
    private final CouponRepository couponRepo;
    private final StoreMemberRepository storeMemberRepo;
    private final CouponRedeemService couponRedeemService;
    private final FissionPlanRepository fissionPlanRepo;
    private final FissionPlanProductRepository fissionPlanProductRepo;
    private final StoreRepository storeRepo;
    /** 2026-12-03：判定买家是否已是知遇会员 —— 只有「首次入会那一单」算引流单，之后复购照常给店主分成 */
    private final FissionMemberRepository fissionMemberRepo;

    public ApiOrderController(OrderRepository orderRepo, OrderItemRepository itemRepo,
                               OrderLogRepository orderLogRepo,
                               CartItemRepository cartRepo, MerchantProductRepository productRepo,
                               UserRepository userRepo, SpectacleOrderRepository spectacleOrderRepo,
                               StoreWechatConfigRepository wechatConfigRepo,
                               WechatPayService wechatPayService,
                               FirstOrderDiscountRepository firstOrderRepo,
                               CouponRecordRepository couponRecordRepo,
                               CouponRepository couponRepo,
                               StoreMemberRepository storeMemberRepo,
                               CouponRedeemService couponRedeemService,
                               FissionPlanRepository fissionPlanRepo,
                               FissionPlanProductRepository fissionPlanProductRepo,
                               StoreRepository storeRepo,
                               FissionMemberRepository fissionMemberRepo,
                               DouyinPayService douyinPayService) {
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
        this.couponRecordRepo = couponRecordRepo;
        this.couponRepo = couponRepo;
        this.storeMemberRepo = storeMemberRepo;
        this.couponRedeemService = couponRedeemService;
        this.fissionPlanRepo = fissionPlanRepo;
        this.fissionPlanProductRepo = fissionPlanProductRepo;
        this.storeRepo = storeRepo;
        this.fissionMemberRepo = fissionMemberRepo;
        this.douyinPayService = douyinPayService;
    }

    /** 按商品ID解析展示图：mainImage 优先，其次 images(JSON数组)第一个 */    private String resolveProductImage(Long productId) {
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

        /* 2026-11-30 扫码进店：订单归属门店。
           小程序扫店主专属码（scene=c866）进店后，后续下单会带上 storeId。
           只认库里真实存在且 ACTIVE 的门店，非法 / 停用 / 缺失一律回落 1（平台旗舰店），
           避免构造请求把订单挂到不存在的店上导致履约与结算落空。 */
        Long orderStoreId = 1L;
        Object storeIdObj = body.get("storeId");
        if (storeIdObj != null) {
            try {
                Long sid = Long.valueOf(storeIdObj.toString().trim());
                orderStoreId = storeRepo.findById(sid)
                        .filter(s -> s.getStatus() == null || "ACTIVE".equalsIgnoreCase(s.getStatus()))
                        .map(Store::getId)
                        .orElse(1L);
            } catch (NumberFormatException ignore) {
                // 非法值按平台店处理
            }
        }

        List<CartItem> items = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        List<Map<String, Object>> itemList = (List<Map<String, Object>>) body.get("items");
        if (itemList != null && !itemList.isEmpty()) {
            for (Map<String, Object> it : itemList) {
                /* 2026-11-18 LC-ORDER-PRICE-1118：单价与数量一律由服务端裁定，不采信前端传值。
                   之前 ci.setPrice(new BigDecimal(it.getOrDefault("price","0").toString())) 直接采信前端，
                   而 total / SpectacleOrder.totalAmount / 微信支付金额全部基于该值累加 ——
                   构造请求把 price 改成 0.01（或 quantity 改成负数）即可低价甚至负价买走商品。
                   现在 productId 必须能在 lc_merchant_product 查到且 retail_price > 0，否则整单拒绝；
                   前端传来的 price / totalAmount 仅作展示，不参与任何金额计算。 */
                Object pidObj = it.get("productId");
                Long productId;
                try {
                    productId = Long.valueOf(pidObj == null ? "" : pidObj.toString().trim());
                } catch (NumberFormatException nfe) {
                    r.put("success", false);
                    r.put("error", "商品编号缺失或不合法，请返回购物车重新下单");
                    return ResponseEntity.ok(r);
                }
                MerchantProduct product = productRepo.findById(productId).orElse(null);
                if (product == null || product.getRetailPrice() == null
                        || product.getRetailPrice().compareTo(BigDecimal.ZERO) <= 0) {
                    r.put("success", false);
                    r.put("error", "商品 " + productId + " 不存在或未设置售价，请联系门店");
                    return ResponseEntity.ok(r);
                }
                int quantity;
                try {
                    quantity = Integer.parseInt(it.getOrDefault("quantity", "1").toString());
                } catch (NumberFormatException nfe) {
                    r.put("success", false);
                    r.put("error", "商品数量不合法，请返回购物车重新下单");
                    return ResponseEntity.ok(r);
                }
                if (quantity < 1 || quantity > 99) {
                    r.put("success", false);
                    r.put("error", "商品数量须在 1~99 之间，请返回购物车重新下单");
                    return ResponseEntity.ok(r);
                }
                CartItem ci = new CartItem();
                ci.setProductId(productId);
                ci.setQuantity(quantity);
                ci.setPrice(product.getRetailPrice());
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
                /* 购物车价格由 ApiCartController 落库时取自商品表，此处仍做 null/非正/数量防御，
                   避免历史脏数据把金额算成 0 或负数。 */
                if (ci.getPrice() == null || ci.getPrice().compareTo(BigDecimal.ZERO) <= 0
                        || ci.getQuantity() == null || ci.getQuantity() < 1 || ci.getQuantity() > 99) {
                    r.put("success", false);
                    r.put("error", "购物车中存在无售价商品或数量异常，请删除后重新加入");
                    return ResponseEntity.ok(r);
                }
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

        // ---- 优惠券抵扣（2026-11-17 新增：小程序结算页选券）----
        // 面额、门槛、有效期、归属一律后端校验，不信任前端传的抵扣金额；
        // 核销等配镜单生成后再做（lc_coupon_record.order_id 语义是 lc_spectacle_order.id）。
        //
        // ★ 业务规则（LC-SHARE-FIRSTBUY-1117）：**每次下单只能使用一张券**。
        // 后端只接受单个 couponRecordId；这里显式拒收数组/多值形态，
        // 防止有人构造 couponRecordIds 之类的参数绕过「一张券」的规则。
        BigDecimal couponDiscount = BigDecimal.ZERO;
        Long couponRecordId = null;
        Object crObj = body.get("couponRecordId");
        // 多券形态检测：数组、逗号分隔字符串、或另一个常见字段名，都按「违规」处理
        for (String badKey : List.of("couponRecordIds", "couponIds", "coupons")) {
            Object bad = body.get(badKey);
            if (bad instanceof List<?> lst && !lst.isEmpty()) {
                r.put("success", false);
                r.put("error", "每次下单只能使用一张优惠券");
                return ResponseEntity.ok(r);
            }
        }
        if (crObj instanceof List<?> lst) {
            if (lst.size() > 1) {
                r.put("success", false);
                r.put("error", "每次下单只能使用一张优惠券");
                return ResponseEntity.ok(r);
            }
            if (lst.size() == 1) crObj = lst.get(0);
        }
        if (crObj != null) {
            String crStr = crObj.toString().trim();
            if (crStr.contains(",")) {
                r.put("success", false);
                r.put("error", "每次下单只能使用一张优惠券");
                return ResponseEntity.ok(r);
            }
            if (!crStr.isEmpty() && !"null".equalsIgnoreCase(crStr) && !"0".equals(crStr)) {
                try { couponRecordId = Long.valueOf(crStr); } catch (NumberFormatException ignore) { }
            }
        }
        CouponRecord couponRec = null;
        Long couponMemberId = null;
        if (couponRecordId != null) {
            couponRec = couponRecordRepo.findById(couponRecordId).orElse(null);
            couponMemberId = storeMemberRepo.findByUserId(userId).stream()
                    .findFirst().map(StoreMember::getId).orElse(null);
            Coupon tpl = couponRec == null ? null
                    : couponRepo.findById(couponRec.getCouponId()).orElse(null);
            LocalDateTime nowTs = LocalDateTime.now();
            String reject = null;
            if (couponRec == null) {
                reject = "优惠券不存在";
            } else if (couponMemberId == null || !couponMemberId.equals(couponRec.getMemberId())) {
                reject = "该优惠券不属于当前账号";
            } else if (!"AVAILABLE".equals(couponRec.getStatus())) {
                reject = "优惠券已使用或已失效";
            } else if (tpl == null || !"ACTIVE".equals(tpl.getStatus())) {
                reject = "优惠券已下架";
            } else if (tpl.getStartTime() != null && nowTs.isBefore(tpl.getStartTime())) {
                reject = "优惠券未到使用时间";
            } else if (tpl.getEndTime() != null && nowTs.isAfter(tpl.getEndTime())) {
                reject = "优惠券已过期";
            } else {
                BigDecimal threshold = tpl.getThresholdAmount() == null
                        ? BigDecimal.ZERO : tpl.getThresholdAmount();
                // 券门槛口径：按「原商品金额」判定（坑 2026-11-17-12）。
                // total 在上面首单优惠里已被改成折后价，若拿折后价比门槛，
                // 会与小程序结算页 order.js 的 loadCoupons（用 this.data.total = 原商品金额）口径分叉：
                // 前端说够得着、后端说不够，用户选完券下单直接被拒。
                // originalTotal 是 L243 存下的原商品金额，与前端同口径。
                if (originalTotal.compareTo(threshold) < 0) {
                    reject = "订单金额未满 " + threshold.stripTrailingZeros().toPlainString()
                            + " 元，不能使用该券";
                }
            }
            if (reject != null) {
                r.put("success", false);
                r.put("error", reject);
                return ResponseEntity.ok(r);
            }
            // 抵扣不超过订单金额，且至少保留 0.01 元实付（微信支付不允许 0 元单）
            BigDecimal off = tpl.getDiscountAmount() == null ? BigDecimal.ZERO : tpl.getDiscountAmount();
            if (off.compareTo(total) >= 0) {
                off = total.subtract(new BigDecimal("0.01"));
            }
            if (off.compareTo(BigDecimal.ZERO) <= 0) {
                couponRec = null;
                couponRecordId = null;
                off = BigDecimal.ZERO;
            }
            couponDiscount = off;
            total = total.subtract(off);
            log.info("[ApiOrder] 券抵扣 recordId={} 抵扣={} 应付={}", couponRecordId, couponDiscount, total);
        }

        // 前台订单（lc_order）
        Order order = new Order();
        order.setOrderNo("API" + System.currentTimeMillis());
        order.setSiteId(1L);
        order.setUserId(userId);
        order.setTotalAmount(total);
        order.setDiscountAmount(firstOrderDiscountAmount.add(couponDiscount));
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
            // 2026-12-03：成本快照 —— 门店分成按「成交额 − 结算成本」算，结算成本必须在成交时固定。
            // 结算成本取「总部给店主的结算价」supply_price（= 店主后台看到的成本价）；
            // cost_price 是总部自己的进货成本，不能拿来给店主结算，只在结算价缺失时兜底。
            productRepo.findById(ci.getProductId()).ifPresent(p -> {
                java.math.BigDecimal settleCost = p.getSupplyPrice() != null
                        ? p.getSupplyPrice()
                        : p.getCostPrice();
                oi.setSupplyPrice(settleCost);
                p.setStock(p.getStock() - ci.getQuantity());
                productRepo.save(p);
            });
            itemRepo.save(oi);
        }
        if (itemList == null || itemList.isEmpty()) { cartRepo.deleteAll(items); }

        // 同步商家后台订单（lc_spectacle_order）——订单列表/详情/支付都依赖它
        Long spectacleOrderId = null;
        try {
            SpectacleOrder so = new SpectacleOrder();
            so.setOrderNo(order.getOrderNo());
            so.setStoreId(orderStoreId);
            so.setMemberId(userId);
            so.setConsumerName(shippingName.isEmpty() ? "小程序用户" : shippingName);
            so.setConsumerPhone(shippingPhone);
            so.setTotalAmount(total);
            so.setActualPayAmount(total);
            so.setFirstOrderDiscount(firstOrderDiscountAmount);
            so.setStatus("PENDING");
            so.setProcessingStatus("PENDING");
            // 定制眼镜：命中任一定制商品即打标，订单进入商家按单生产队列，
            // 门店可在小程序后台「生产过程」查看本店定制订单的真实加工节点。
            try {
                for (CartItem ci : items) {
                    MerchantProduct mp = productRepo.findById(ci.getProductId()).orElse(null);
                    if (mp != null && Boolean.TRUE.equals(mp.getIsCustom())) {
                        so.setIsCustomOrder(true);
                        break;
                    }
                }
            } catch (Exception ce) {
                log.warn("[ApiOrder] 定制眼镜标记失败: {}", ce.getMessage());
            }
            so.setOrderSource("ONLINE");
            so.setOrderType("NORMAL");
            so.setMarketingType("NONE");
            so.setChannelType("ONLINE");
            // 2026-11-30：订单命中知遇会员活动礼包商品 → 打标记，支付回调据此自动入会
            try {
                String fissionTag = null;
                for (FissionPlan fp : fissionPlanRepo.findAll()) {
                    if (!"ACTIVE".equals(fp.getStatus())) continue;
                    List<FissionPlanProduct> pps = fissionPlanProductRepo.findByPlanIdOrderBySortOrder(fp.getId());
                    for (FissionPlanProduct pp : pps) {
                        if (pp.getProductId() == null) continue;
                        for (CartItem ci : items) {
                            if (pp.getProductId().equals(ci.getProductId())) {
                                fissionTag = "FISSION_PLAN_" + fp.getId();
                                break;
                            }
                        }
                        if (fissionTag != null) break;
                    }
                    if (fissionTag != null) break;
                }
                /* 2026-12-03 老板口径回归：297 不是另买礼包，而是「自己买一副眼镜」就获得知遇会员资格。
                   判定 = 订单含整副眼镜（镜架/墨镜/儿童/运动/老花，排除单买镜片与配件）+ 实付金额 ≥ 297。
                   命中后仍打 FISSION_PLAN_{id} 标记，支付回调按原链路自动入会，不另造触发。 */
                if (fissionTag == null && total.compareTo(new BigDecimal("297")) >= 0) {
                    boolean hasEyewear = false;
                    for (CartItem ci : items) {
                        var p = productRepo.findById(ci.getProductId()).orElse(null);
                        if (p == null || p.getType() == null) continue;
                        String tp = p.getType().toUpperCase();
                        if (!"LENS".equals(tp) && !"OTHER".equals(tp)) { hasEyewear = true; break; }
                    }
                    if (hasEyewear) {
                        for (FissionPlan fp : fissionPlanRepo.findAll()) {
                            if (!"ACTIVE".equals(fp.getStatus())) continue;
                            /* 只有「还不是会员」的买家，这一单才算入会单、才打标（该单不给店主分成）。
                               已入会会员复购 → 不打标 → 按普通卖货正常分成，店主不吃亏。 */
                            if (fissionMemberRepo.findByUserIdAndPlanId(userId, fp.getId()).isPresent()) continue;
                            fissionTag = "FISSION_PLAN_" + fp.getId();
                            break;
                        }
                    }
                }
                if (fissionTag != null) {
                    so.setSubOrderType(fissionTag);
                    log.info("[ApiOrder] 知遇会员活动订单 orderNo={} tag={}", order.getOrderNo(), fissionTag);
                }
            } catch (Exception fe) {
                log.warn("[ApiOrder] 活动订单标记失败: {}", fe.getMessage());
            }
            so.setDeliveryMode(deliveryMode);
            so.setReceiverName(shippingName);
            so.setReceiverPhone(shippingPhone);
            so.setReceiverAddress(addr);
            so.setPaymentMethod(payMethod.toUpperCase());
            StringBuilder noteSb = new StringBuilder(remark == null ? "" : remark);
            if (isFirstOrder) {
                noteSb.append(" [首单优惠]原价").append(originalTotal).append("元，立减")
                        .append(firstOrderDiscountAmount).append("元");
            }
            if (couponDiscount.compareTo(BigDecimal.ZERO) > 0) {
                noteSb.append(" [优惠券]抵扣").append(couponDiscount).append("元(recordId=")
                        .append(couponRecordId).append(")");
            }
            if (isFirstOrder || couponDiscount.compareTo(BigDecimal.ZERO) > 0) {
                noteSb.append("，应付").append(total).append("元");
            }
            so.setNotes(noteSb.toString());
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

        // ---- 券核销（原子 UPDATE，影响 0 行 = 券已被并发占用 → 撤销整单）----
        if (couponRec != null && couponRecordId != null && spectacleOrderId != null) {
            boolean redeemed = couponRedeemService.redeem(couponRecordId, couponMemberId,
                    couponRec.getStoreId(), spectacleOrderId, couponDiscount);
            if (!redeemed) {
                log.warn("[ApiOrder] 券核销失败，撤销订单 orderNo={} recordId={}",
                        order.getOrderNo(), couponRecordId);
                order.setStatus("CANCELLED");
                orderRepo.save(order);
                final Long soid = spectacleOrderId;
                spectacleOrderRepo.findById(soid).ifPresent(so -> {
                    so.setStatus("CANCELLED");
                    spectacleOrderRepo.save(so);
                });
                for (CartItem ci : items) {
                    productRepo.findById(ci.getProductId()).ifPresent(p -> {
                        p.setStock(p.getStock() + ci.getQuantity());
                        productRepo.save(p);
                    });
                }
                r.put("success", false);
                r.put("error", "优惠券已被使用，请重新选择");
                return ResponseEntity.ok(r);
            }
        }

        // 生成微信支付参数（小程序 JSAPI v3）——有 openid 才拉起真实支付，否则前端降级模拟支付
        // 2026-12-06 抖音小程序接入：channel=douyin 时不走微信支付（微信 openid 在抖音侧无效，
        // 硬调只会拿一个必然失败的 payError），订单照样生成，返回 payChannel=douyin 由前端决定后续收款。
        String channel = String.valueOf(body.getOrDefault("channel", ""));
        boolean douyinChannel = "douyin".equalsIgnoreCase(channel);
        Map<String, Object> payParams = null;
        if (douyinChannel) {
            r.put("payChannel", "douyin");
            // 抖音担保交易：merchant-id / salt 配齐才真下单；没配就保持降级提示，不伪造支付
            if (douyinPayService.isConfigured() && spectacleOrderId != null) {
                try {
                    BigDecimal amount = order.getTotalAmount() != null ? order.getTotalAmount() : BigDecimal.ZERO;
                    int fen = amount.multiply(BigDecimal.valueOf(100)).setScale(0, RoundingMode.HALF_UP).intValue();
                    if (fen <= 0) throw new IllegalStateException("订单金额为 0，无法发起抖音支付");
                    // 订单号 ≤64 位；回调按 out_order_no 找回订单
                    payParams = douyinPayService.createOrder(
                            order.getOrderNo(),
                            "LensCabin 眼镜订单",
                            "LensCabin 试镜舱 · 眼镜 / 会员订单",
                            fen,
                            "https://lenscabin.com/api/v1/public/pay/douyin/notify",
                            1800);
                    r.put("payParams", payParams);
                } catch (Exception de) {
                    log.error("[ApiOrder] 抖音支付下单失败: {}", de.getMessage());
                    r.put("payError", de.getMessage());
                }
            }
        } else if (!openid.isEmpty() && spectacleOrderId != null) {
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
        r.put("couponDiscount", couponDiscount);
        r.put("payParams", payParams);
        return ResponseEntity.ok(r);
    }

    /**
     * POST /api/v1/orders/{id}/cancel — 取消待付款订单（退还优惠券 + 恢复库存）。
     *
     * <p><b>2026-11-17 新增</b>：此前小程序「取消订单」只弹了一个提示、后端没有取消接口。
     * 加上优惠券抵扣后这就成了权益漏洞 —— 用券下单又不付款，券被永久占用退不回来。
     * 取消动作必须把券退回（核销的逆向操作），库存也要还回去。</p>
     *
     * <p>只有 PENDING 可取消；已支付订单要走退款流程，不在这里处理（防止误取消吃掉已付款订单）。</p>
     */
    @PostMapping("/{id}/cancel")
    public ResponseEntity<Map<String, Object>> cancel(@PathVariable Long id, HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        var opt = spectacleOrderRepo.findById(id);
        if (opt.isEmpty()) {
            r.put("success", false);
            r.put("error", "订单不存在");
            return ResponseEntity.ok(r);
        }
        SpectacleOrder so = opt.get();
        Long authUserId = ApiAuthController.resolveUserId(request);
        String boundPhone = authUserId == null ? null : userRepo.findById(authUserId)
                .map(u -> u.getPhone()).filter(p -> p != null && !p.isBlank()).orElse(null);
        boolean owned = authUserId != null && (authUserId.equals(so.getMemberId())
                || (boundPhone != null && boundPhone.equals(so.getConsumerPhone())));
        if (!owned) {
            r.put("success", false);
            r.put("error", "无权操作该订单");
            return ResponseEntity.ok(r);
        }
        if (!"PENDING".equalsIgnoreCase(so.getStatus())) {
            r.put("success", false);
            r.put("error", "只有待付款订单可以取消");
            return ResponseEntity.ok(r);
        }

        so.setStatus("CANCELLED");
        so.setUpdatedAt(LocalDateTime.now());
        spectacleOrderRepo.save(so);

        // 前台订单同步取消，并按订单项恢复库存
        orderRepo.findByOrderNo(so.getOrderNo()).ifPresent(lo -> {
            lo.setStatus("CANCELLED");
            lo.setUpdatedAt(LocalDateTime.now());
            orderRepo.save(lo);
            for (OrderItem oi : itemRepo.findByOrderId(lo.getId())) {
                if (oi.getFrameId() != null) {
                    productRepo.findById(oi.getFrameId()).ifPresent(p -> {
                        p.setStock(p.getStock() + (oi.getQuantity() == null ? 1 : oi.getQuantity()));
                        productRepo.save(p);
                    });
                }
            }
        });

        // 退券（幂等：只退本单核销的券，重复取消不会多退）
        int refunded = couponRedeemService.restoreByOrder(so.getId());
        log.info("[ApiOrder] 取消订单 spectacleOrderId={} orderNo={} 退券={} 张",
                id, so.getOrderNo(), refunded);
        r.put("success", true);
        r.put("refundedCoupons", refunded);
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

    /**
     * POST /api/v1/orders/{id}/confirm-receive — 顾客确认收货（{@code id} 为 SpectacleOrder.id，
     * 即小程序订单列表接口返回的 {@code id}）。
     *
     * <p><b>2026-11-23 新增（端到端验收缺陷 D4）</b>：此前小程序「确认收货」按钮没有对应后端接口，
     * 点了只改本地状态、刷新即回滚；订单停在下发状态，评价入口（要求 COMPLETED）也永远打不开。</p>
     *
     * <p>身份识别与 {@link #cancel(Long, jakarta.servlet.http.HttpServletRequest)} 完全同口径
     * （token → userId；或 token 用户的绑定手机号 == 订单 consumerPhone），不新造鉴权体系。</p>
     *
     * <p>幂等：已是 COMPLETED 时直接返回成功，不报错、不覆盖已有时间戳。</p>
     */
    @PostMapping("/{id}/confirm-receive")
    public ResponseEntity<Map<String, Object>> confirmReceive(@PathVariable Long id, HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        var opt = spectacleOrderRepo.findById(id);
        if (opt.isEmpty()) {
            r.put("success", false);
            r.put("error", "订单不存在");
            r.put("message", "订单不存在");
            return ResponseEntity.ok(r);
        }
        SpectacleOrder so = opt.get();

        // ---- 归属校验：与 cancel() 同一写法（同时兼容「userId 归属」与「绑定手机号归属」）----
        Long authUserId = ApiAuthController.resolveUserId(request);
        String boundPhone = authUserId == null ? null : userRepo.findById(authUserId)
                .map(u -> u.getPhone()).filter(p -> p != null && !p.isBlank()).orElse(null);
        boolean owned = authUserId != null && (authUserId.equals(so.getMemberId())
                || (boundPhone != null && boundPhone.equals(so.getConsumerPhone())));
        if (!owned) {
            r.put("success", false);
            r.put("error", "无权操作该订单");
            r.put("message", "无权操作该订单");
            return ResponseEntity.ok(r);
        }

        String status = so.getStatus() == null ? "" : so.getStatus().trim().toUpperCase(Locale.ROOT);

        // 幂等：已完成直接成功返回（不重复写时间、不报错）
        if (STATUS_COMPLETED.equals(status)) {
            r.put("success", true);
            r.put("message", "订单已完成");
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("status", STATUS_COMPLETED);
            data.put("orderId", so.getId());
            r.put("data", data);
            return ResponseEntity.ok(r);
        }
        if (!RECEIVABLE_STATUSES.contains(status)) {
            r.put("success", false);
            r.put("error", "当前订单状态不可确认收货");
            r.put("message", "当前订单状态不可确认收货");
            return ResponseEntity.ok(r);
        }

        LocalDateTime now = LocalDateTime.now();
        so.setStatus(STATUS_COMPLETED);
        // 收货即「取镜完成」：取镜时间/到店时间缺失时补当前时间，已有值保留（不篡改真实履约时间）
        if (so.getPickedUpAt() == null) so.setPickedUpAt(now);
        if (so.getArrivedAt() == null) so.setArrivedAt(now);
        so.setUpdatedAt(now);
        spectacleOrderRepo.save(so);

        // 前台订单（lc_order）同步 COMPLETED —— 与 cancel() 复用同一 orderRepo 写法，保持两端状态一致
        try {
            orderRepo.findByOrderNo(so.getOrderNo()).ifPresent(lo -> {
                lo.setStatus(STATUS_COMPLETED);
                lo.setUpdatedAt(LocalDateTime.now());
                orderRepo.save(lo);
            });
        } catch (Exception le) {
            // lc_order 同步失败不能回滚已完成的收货动作，只记日志
            log.warn("[ApiOrder] 确认收货同步 lc_order 失败 orderNo={}: {}", so.getOrderNo(), le.getMessage());
        }

        log.info("[ApiOrder] 确认收货 spectacleOrderId={} orderNo={} 原状态={}", id, so.getOrderNo(), status);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("status", STATUS_COMPLETED);
        data.put("orderId", so.getId());
        r.put("success", true);
        r.put("data", data);
        r.put("message", "已确认收货");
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

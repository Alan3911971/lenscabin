package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.GuideProfile;
import com.lenscabin.common.entity.InboundOrder;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.OrderItem;
import com.lenscabin.common.entity.OutboundOrder;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.Stocktake;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.entity.StoreRefund;
import com.lenscabin.common.entity.TryonRecord;
import com.lenscabin.common.repository.GuideProfileRepository;
import com.lenscabin.common.repository.InboundOrderRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.OrderItemRepository;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.OutboundOrderRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StocktakeRepository;
import com.lenscabin.common.repository.StoreRefundRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.repository.TryonRecordRepository;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.saas.service.MemberWalletService;
import com.lenscabin.merchant.service.GuideOrderPricingService;
import com.lenscabin.merchant.service.AfterSaleSettlementService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 店员端 App 写接口（2026-10-17 新建）
 *
 * <p>与 {@link MerchantAppReadController} 分开：这个类会改数据，审阅时要多看两眼。
 *
 * <p>三条贯穿全类的铁律：
 * <ol>
 *   <li><b>先全量校验，一个字段都不碰实体</b> —— Spring 的 @Transactional 只对抛出的异常回滚，
 *       方法里 {@code return} 是正常提交路径。先改后校验会造成「半落库」
 *       （2026-10-17 在加工接口上真实踩到过）。</li>
 *   <li><b>门店隔离</b> —— 所有写操作必须校验目标数据属于当前登录人的门店。</li>
 *   <li><b>算价必须复用 service</b> —— 不在这里另写一套算法。</li>
 * </ol>
 */
@RestController
@RequestMapping("/merchant/api/app")
public class MerchantAppWriteController {

    private static final org.slf4j.Logger LOG =
            org.slf4j.LoggerFactory.getLogger(MerchantAppWriteController.class);

    /**
     * 加工状态 → 进度百分比。★ 必须与 MerchantProcessingController.PROCESSING_STATUS_PROGRESS
     * 保持逐项一致 —— App 与后台推进同一单时必须落到同一个 progress，否则两端显示不同百分比。
     * （不直接引用那个类的私有 Map：它被 Spring 注入前为 null，且改其可见性会扩大耦合面。）
     */
    private static final java.util.LinkedHashMap<String, Integer> PROCESSING_STATUS_PROGRESS =
            new java.util.LinkedHashMap<>();
    static {
        PROCESSING_STATUS_PROGRESS.put("PRESCRIPTION_PENDING", 10);  // 待确认验光处置单
        PROCESSING_STATUS_PROGRESS.put("PENDING", 20);                // 待加工
        // 2026-12-01：与 MerchantProcessingController 同步加两档在途状态
        // （门店已送厂 / 工厂已接单）。两份 map 必须同时改，只改一份就是「后台能推进、App 报未知状态」。
        PROCESSING_STATUS_PROGRESS.put("SENT", 30);                    // 已送厂
        PROCESSING_STATUS_PROGRESS.put("ACCEPTED", 40);                // 工厂已接单
        PROCESSING_STATUS_PROGRESS.put("PROCESSING", 50);             // 加工中
        PROCESSING_STATUS_PROGRESS.put("QC", 80);                     // 质检完成
        PROCESSING_STATUS_PROGRESS.put("READY", 100);                 // 待取货
    }

    /**
     * 能写进 {@code lc_payment_record.platform} 的收款方式。
     *
     * <p>取值与订单 {@code payment_method} 完全同枚举（App 开单页传的就是这四个 + BALANCE/空），
     * 也与 PC 财务「收款方式」下拉一致（微信 / 支付宝 / 现金 / 刷卡）。
     *
     * <p><b>刻意不含 BALANCE</b>：储值余额是「先充值、后消费」，收入在充值那一刻就已确认，
     * 余额支付时再记一笔「今日实收」等于同一笔钱算两次。也不含空串 —— 挂单根本没收到钱。
     */
    private static final java.util.Set<String> STORE_PAY_PLATFORMS =
            java.util.Set.of("WECHAT", "ALIPAY", "CASH", "CARD");

    private final SpectacleOrderRepository orderRepo;
    private final OrderItemRepository itemRepo;
    private final TryonRecordRepository tryonRepo;
    private final StoreRefundRepository refundRepo;
    private final StoreStaffRepository staffRepo;
    private final GuideProfileRepository guideRepo;
    private final OrderRepository siteOrderRepo;
    private final GuideOrderPricingService pricing;
    private final StoreMemberRepository memberRepo;
    /** 会员配镜参数档案（开单页改完自动保存，复用 lc_prescription，不新增 DDL） */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.lenscabin.common.repository.PrescriptionRepository prescriptionRepo;
    /** 本门店仓名称（新建入库单写齐仓库字段，与电脑端列表口径一致） */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private StoreRepository storeRepo;
    private final MemberWalletService walletService;
    private final AfterSaleSettlementService afterSaleSettlement;
    private final ObjectMapper objectMapper;
    /** 盘点单（2026-11-09 新增：扫码盘点建单） */
    private final StocktakeRepository stocktakeRepo;
    /** 商品（取账面数用；账面数以库为准，不信前端传值） */
    private final MerchantProductRepository productRepo;
    /** 入库单 / 出库单：与 PC 端 InboundOrder / OutboundOrder 同表同字段（不新建实体） */
    private final InboundOrderRepository inboundRepo;
    private final OutboundOrderRepository outboundRepo;
    /** 2027-01-01（LC-AUTO-OUTBOUND-0101）：订单自动出库（手动开单/发货成功/提货成功） */
    private final com.lenscabin.merchant.service.AutoOutboundService autoOutboundService;
    /**
     * 原生 SQL 读写 {@code lc_price_zone} 与门店归属 {@code lc_store.factory_id}。
     * 用 JdbcTemplate 而不是新建 JPA 实体：生产 MySQL 5.7 + ddl-auto=update 会反向改表，
     * 本次需求不允许新增表 / 字段 / DDL。
     */
    private final JdbcTemplate jdbc;

    public MerchantAppWriteController(SpectacleOrderRepository orderRepo,
                                      OrderItemRepository itemRepo,
                                      TryonRecordRepository tryonRepo,
                                      StoreRefundRepository refundRepo,
                                      StoreStaffRepository staffRepo,
                                      GuideProfileRepository guideRepo,
                                      OrderRepository siteOrderRepo,
                                      GuideOrderPricingService pricing,
                                      StoreMemberRepository memberRepo,
                                      MemberWalletService walletService,
                                      AfterSaleSettlementService afterSaleSettlement,
                                      ObjectMapper objectMapper,
                                      StocktakeRepository stocktakeRepo,
                                      MerchantProductRepository productRepo,
                                      InboundOrderRepository inboundRepo,
                                      OutboundOrderRepository outboundRepo,
                                      com.lenscabin.merchant.service.AutoOutboundService autoOutboundService,
                                      JdbcTemplate jdbc) {
        this.orderRepo = orderRepo;
        this.itemRepo = itemRepo;
        this.tryonRepo = tryonRepo;
        this.refundRepo = refundRepo;
        this.staffRepo = staffRepo;
        this.guideRepo = guideRepo;
        this.siteOrderRepo = siteOrderRepo;
        this.pricing = pricing;
        this.memberRepo = memberRepo;
        this.walletService = walletService;
        this.afterSaleSettlement = afterSaleSettlement;
        this.objectMapper = objectMapper;
        this.stocktakeRepo = stocktakeRepo;
        this.productRepo = productRepo;
        this.inboundRepo = inboundRepo;
        this.outboundRepo = outboundRepo;
        this.autoOutboundService = autoOutboundService;
        this.jdbc = jdbc;
    }

    // =================================================================
    // 开单
    // =================================================================

    /**
     * App 开单
     * POST /merchant/api/app/orders
     * body: {consumerName, consumerPhone, frameName, framePrice, lensName, lensPrice,
     *        processingFee, discount, items:[{id,name,price,qty,discount,notDiscountable}],
     *        paymentMethod, pickupMethod, applyFirstOrder, tryonRecordId, shippingAddress}
     */
    @PostMapping("/orders")
    @Transactional
    public Map<String, Object> createOrder(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("message", "未登录或门店信息缺失");
            return r;
        }

        // ---------- 第一步：校验（不碰实体）----------
        String consumerName = str(body.get("consumerName"));
        String consumerPhone = str(body.get("consumerPhone"));
        if (consumerName.isEmpty()) {
            r.put("message", "请填写顾客姓名");
            return r;
        }
        if (consumerPhone.isEmpty()) {
            r.put("message", "请填写顾客手机号");
            return r;
        }
        // ★ 2026-10-19 补：原来只判空不判格式，探针传 consumerPhone="123" 照样开单成功（订单112）。
        //   同一个类的 ship() 里本来就有这个正则，开单处漏了，统一口径。
        if (!consumerPhone.matches("^1[3-9]\\d{9}$")) {
            r.put("message", "顾客手机号格式不对，要 11 位手机号");
            return r;
        }
        String itemsJson = null;
        List<Map<String, Object>> items = null;
        Object itemsObj = body.get("items");
        if (itemsObj instanceof List && !((List<?>) itemsObj).isEmpty()) {
            try {
                items = objectMapper.convertValue(itemsObj, new TypeReference<List<Map<String, Object>>>() {});
                itemsJson = objectMapper.writeValueAsString(items);
            } catch (Exception e) {
                r.put("message", "商品列表格式错误");
                return r;
            }
        }
        // 商品列表全空时必须有镜架/镜片价格兜底，否则算不出钱
        BigDecimal framePrice = dec(body.get("framePrice"));
        BigDecimal lensPrice = dec(body.get("lensPrice"));
        if ((items == null || items.isEmpty())
                && (framePrice == null || framePrice.compareTo(BigDecimal.ZERO) <= 0)
                && (lensPrice == null || lensPrice.compareTo(BigDecimal.ZERO) <= 0)) {
            r.put("message", "请至少选择一件商品");
            return r;
        }
        BigDecimal processingFee = dec(body.get("processingFee"));
        BigDecimal discount = dec(body.get("discount"));
        // ★ 2026-10-19 补：pricing 里 globalRate 只夹逼到 [0,100]，负数会被压成 0 → 实收 0 元白送单；
        //   0~1 之间的小数会被当百分比 → 实收 0.00（探针实测 discount=0.2 / -5 各出一单 0 元单）。
        //   折扣是百分比口径，显式拒绝"明显不是百分比"的值，别让它悄悄变成 0 元单。
        //   注意 0 本身放行：清零是合法意图（赠送/全额抵扣），不能一律拦。
        if (discount != null
                && (discount.compareTo(BigDecimal.ZERO) < 0
                    || (discount.compareTo(BigDecimal.ZERO) > 0
                        && discount.compareTo(BigDecimal.valueOf(10)) < 0))) {
            r.put("message", "整体折扣应是百分比（10~100），当前值看起来不是折扣");
            return r;
        }
        String paymentMethod = str(body.get("paymentMethod"));
        String pickupMethod = str(body.get("pickupMethod"));
        boolean applyFirstOrder = bool(body.get("applyFirstOrder"));
        Long tryonRecordId = lng(body.get("tryonRecordId"));

        // ---------- 第二步：算价（复用 service）----------
        GuideOrderPricingService.Pricing p = pricing.price(
                itemsJson, processingFee, discount, consumerPhone, applyFirstOrder, storeId);
        if (items == null || items.isEmpty()) {
            // 与后台一致：商品列表为空时用镜架价 + 镜片价
            BigDecimal fallback = pricing.fallbackGoodsTotal(framePrice, lensPrice);
            p.goodsTotal = fallback;
            p.totalAmount = fallback.add(processingFee != null ? processingFee : BigDecimal.ZERO);
            BigDecimal rate = p.globalDiscountRate;
            p.actualAmount = p.totalAmount.multiply(rate)
                    .divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP);
        }

        // ---------- 第三步：赋值并落库 ----------
        SpectacleOrder o = new SpectacleOrder();
        o.setStoreId(storeId);
        o.setOrderNo(genOrderNo());
        o.setConsumerName(consumerName);
        o.setConsumerPhone(consumerPhone);
        o.setOrderSource("GUIDE");       // 导购（App）开单
        o.setChannelType("STORE");
        o.setFrameName(str(body.get("frameName")));
        o.setFramePrice(framePrice != null ? framePrice : BigDecimal.ZERO);
        o.setLensName(str(body.get("lensName")));
        o.setLensPrice(lensPrice != null ? lensPrice : BigDecimal.ZERO);
        o.setProcessingFee(processingFee != null ? processingFee : BigDecimal.ZERO);
        o.setLensSpecs(str(body.get("lensSpecs")));
        o.setShippingAddress(str(body.get("shippingAddress")));
        o.setPickupMethod(pickupMethod.isEmpty() ? "STORE_PICKUP" : pickupMethod);
        o.setTotalAmount(p.totalAmount);
        o.setDiscountRate(p.globalDiscountRate);
        o.setActualAmount(p.actualAmount);
        o.setFirstOrderDiscount(p.firstOrderDiscount);
        o.setActualPayAmount(p.actualAmount);
        o.setOrderDate(LocalDateTime.now());
        o.setCreatedAt(LocalDateTime.now());
        o.setUpdatedAt(LocalDateTime.now());

        // 验光处置单：8 个平铺列
        Map<String, Object> rx = body.get("prescription") instanceof Map
                ? castMap(body.get("prescription")) : null;
        if (rx != null) {
            o.setLeftSph(dec(rx.get("leftSph")));
            o.setLeftCyl(dec(rx.get("leftCyl")));
            o.setLeftAxis(intAxis(rx.get("leftAxis")));
            o.setLeftPd(dec(rx.get("leftPd")));
            o.setRightSph(dec(rx.get("rightSph")));
            o.setRightCyl(dec(rx.get("rightCyl")));
            o.setRightAxis(intAxis(rx.get("rightAxis")));
            o.setRightPd(dec(rx.get("rightPd")));
        }

        // 导购信息：优先用当前登录人的导购档案
        Long guideId = currentGuideId();
        if (guideId != null) o.setGuideId(guideId);
        Long staffId = MerchantAppContext.currentStaffId();
        if (staffId != null) {
            o.setStaffId(staffId);
            o.setStaffName(MerchantAppContext.currentRealName());
        }
        // 定制眼镜：明细命中任一定制商品即打标，并补齐 frameId/lensId 关联，
        // 订单进入商家按单生产队列，门店可在小程序后台查看本店定制单生产过程。
        if (items != null) {
            for (Map<String, Object> item : items) {
                Object pidObj = item == null ? null : item.get("id");
                if (pidObj == null || "".equals(pidObj.toString().trim())) continue;
                try {
                    Long pid = Long.valueOf(pidObj.toString().trim());
                    MerchantProduct mp = productRepo.findById(pid).orElse(null);
                    if (mp == null) continue;
                    if (Boolean.TRUE.equals(mp.getIsCustom())) o.setIsCustomOrder(true);
                    String it = item.get("itemType") != null
                            ? item.get("itemType").toString().trim().toUpperCase() : "";
                    if ("LENS".equals(it)) {
                        if (o.getLensId() == null) o.setLensId(pid);
                    } else if (o.getFrameId() == null) {
                        o.setFrameId(pid);
                    }
                } catch (Exception ignored) { /* 明细 id 非数字，保持原有保存流程 */ }
            }
        }
        if (applyFirstOrder && p.firstOrderDiscount.compareTo(BigDecimal.ZERO) > 0) {
            o.setNotes("[新客户首单优惠]立减" + p.firstOrderDiscount + "元 ");
        }
        if (!paymentMethod.isEmpty()) {
            o.setStatus("PAID");
            o.setPaymentMethod(paymentMethod);
            o.setPayTime(LocalDateTime.now());
        } else {
            o.setStatus("PENDING");
        }
        orderRepo.save(o);

        // 明细
        if (items != null) {
            for (Map<String, Object> item : items) {
                try {
                    OrderItem oi = new OrderItem();
                    oi.setOrderId(o.getId());
                    // ★ 2026-10-19 修：原来写死 "FRAME"，镜片也被当镜架存
                    //    （实测 E2E 订单 110 两条镜片明细 item_type 全 FRAME、lens_name 为空）
                    //    现在按前端传的 itemType 分流，缺省按 FRAME（兼容旧版 App）
                    String it = item.get("itemType") != null
                            ? item.get("itemType").toString().trim().toUpperCase() : "";
                    boolean isLens = "LENS".equals(it);
                    oi.setItemType(isLens ? "LENS" : "FRAME");
                    Long itemId = item.get("id") != null ? Long.valueOf(item.get("id").toString()) : null;
                    String itemName = item.get("name") != null ? item.get("name").toString() : (isLens ? "镜片" : "镜架");
                    if (isLens) {
                        oi.setLensId(itemId);
                        oi.setLensName(itemName);
                    } else {
                        oi.setFrameId(itemId);
                        oi.setFrameName(itemName);
                        oi.setFrameImage(item.get("image") != null ? item.get("image").toString() : null);
                    }
                    oi.setQuantity(item.get("qty") != null ? Integer.parseInt(item.get("qty").toString()) : 1);
                    oi.setPrice(dec(item.get("price")) != null ? dec(item.get("price")) : BigDecimal.ZERO);
                    oi.setSubtotal(oi.getPrice().multiply(BigDecimal.valueOf(oi.getQuantity())));
                    itemRepo.save(oi);
                } catch (Exception ie) {
                    // ★ 不再静默吞掉：明细写失败必须让调用方看到，否则前端只显示"开单成功"、
                    //   但加工台/发货拿不到镜架镜片配对关系，事后极难查
                    System.out.println("[AppOrder] 明细同步失败: " + ie.getMessage());
                    throw new IllegalArgumentException("明细同步失败: " + ie.getMessage());
                }
            }
        }

        // 前台订单（让顾客在"我的订单"里能看到）
        try {
            Order siteOrder = new Order();
            siteOrder.setOrderNo(o.getOrderNo());
            siteOrder.setSiteId(storeId);
            siteOrder.setUserId(0L);
            siteOrder.setPhone(consumerPhone);
            siteOrder.setTotalAmount(o.getTotalAmount());
            siteOrder.setStatus(o.getStatus());
            siteOrder.setShippingAddress(o.getShippingAddress());
            siteOrder.setFulfillmentType("offline");
            siteOrder.setProcessingStatus("PENDING");
            siteOrder.setPayTime(o.getPayTime());
            siteOrder.setCreatedAt(LocalDateTime.now());
            siteOrder.setUpdatedAt(LocalDateTime.now());
            siteOrderRepo.save(siteOrder);
        } catch (Exception soe) {
            System.out.println("[AppOrder] 前台订单同步失败: " + soe.getMessage());
        }

        // 试戴记录绑定（与后台同一套语义：显式指定或自动认领最近一条未归属）
        bindTryonRecord(o, storeId, tryonRecordId);

        // ★ 2026-10-20 新增：余额支付扣款
        // 放在明细与前台订单都落库<b>之后</b>是有意的：钱包扣款走 MemberWalletService
        // 自己的 @Transactional，与本方法不是同一事务。放前面的话，明细写失败虽然订单回滚，
        // 钱已经扣了 —— 变成「没单但扣了钱」，比没扣更糟。
        if ("BALANCE".equals(paymentMethod)) {
            StoreMember m = memberRepo.findByStoreIdAndPhone(storeId, consumerPhone).orElse(null);
            if (m == null || m.getId() == null) {
                throw new IllegalArgumentException("这个手机号在本店查不到会员，无法用余额支付");
            }
            boolean ok;
            try {
                ok = walletService.pay(m.getId(), storeId, o.getActualAmount(), o.getId());
            } catch (Exception we) {
                throw new IllegalArgumentException("余额扣款失败：" + we.getMessage());
            }
            if (!ok) {
                // 余额不足 / 被并发抢先扣 —— 绝不静默转成现金或挂单，店员会以为收成了
                throw new IllegalArgumentException("会员余额不足（本单需 " + o.getActualAmount() + " 元），本单未收成、未扣款");
            }
            r.put("paidByBalance", true);
        }

        // ★ 2026-11-15 新增（P0）：门店收款写收款流水（详见 writeStorePaymentRecord 注释）
        //   放在余额扣款之后是有意的：余额不足会抛异常回滚，那种情况下不该留下
        //   任何「已收款」痕迹。方法自己按白名单跳过挂单与余额支付，这里无条件调一次。
        writeStorePaymentRecord(o, paymentMethod);

        // 2027-01-01（LC-AUTO-OUTBOUND-0101）：手动开单成功自动出库；
        // 只扣明细里已关联的真实商品 ID，按订单号幂等，发货/提货不会重复扣
        autoOutboundService.outbound(o, "手动开单", MerchantAppContext.currentRealName());

        r.put("success", true);
        r.put("orderId", o.getId());
        r.put("orderNo", o.getOrderNo());
        r.put("totalAmount", o.getTotalAmount());
        r.put("actualPayAmount", o.getActualAmount());
        r.put("firstOrderDiscount", o.getFirstOrderDiscount());
        r.put("status", o.getStatus());
        r.put("message", "PAID".equals(o.getStatus()) ? "开单成功并已收款" : "开单成功，待收费");
        return r;
    }

    /**
     * 门店开单收款 → 写收款流水 {@code lc_payment_record}。
     *
     * <p><b>为什么加这个方法（2026-11-15，P0）</b>：在此之前 App「收款开单」只把订单置
     * {@code PAID}，从不写流水 —— 这张表原先只有顾客扫码（{@code WechatPayService}）、
     * PC 收款（{@code MerchantMemberOrderController#collectOrderPayment}）和模拟支付在写。
     * 后果是真机实测：门店收 ¥486 之后，财务「今日实收」仍是 ¥0.00、收款流水最新还停在
     * 10-15，而同屏「收入结构」又能用订单算出 1 单 486 —— 同一页自相矛盾，商家日结直接错。
     *
     * <p><b>口径</b>：一条收款一条流水，{@code status=PAID}、{@code paid_at=now}，
     * 与财务聚合（{@code IFNULL(paid_at, created_at) >= CURDATE()} 且 {@code status='PAID'}）
     * 完全对齐，不另立口径。
     *
     * <p><b>幂等</b>：{@code out_trade_no = "STORE-" + 订单号}，表上该列有唯一索引，
     * 也用它先查重 —— 重复提交同一单不会插出第二条；顾客扫码的流水用的是微信商户单号，
     * 前缀不同，不会撞。
     *
     * <p><b>写失败就抛</b>：宁可这笔单整体回滚（店员当场看得见报错，顾客还在柜台，
     * 重开一次即可），也不要「单成了但财务永远看不到这笔钱」—— 后者只会在月底对账时才暴露，
     * 且无法反查是哪一笔。
     *
     * <p><b>不改订单状态</b>：状态在 createOrder 里已经按支付方式置好了，这里只补流水，
     * 避免两处都写状态导致口径分叉。
     */
    private void writeStorePaymentRecord(SpectacleOrder o, String paymentMethod) {
        String platform = paymentMethod == null ? "" : paymentMethod.trim().toUpperCase();
        if (!STORE_PAY_PLATFORMS.contains(platform)) return;   // 挂单 / 余额支付不写
        if (o == null || o.getId() == null || o.getOrderNo() == null) return;

        String outTradeNo = "STORE-" + o.getOrderNo();
        BigDecimal amount = o.getActualPayAmount() != null
                ? o.getActualPayAmount() : o.getActualAmount();
        if (amount == null) amount = BigDecimal.ZERO;

        try {
            Integer dup = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_payment_record WHERE out_trade_no = ?",
                    Integer.class, outTradeNo);
            if (dup != null && dup > 0) return;

            // site_id NOT NULL，而财务与流水页是按「本店全部站点」IN 查的。
            // 门店与站点是 1:N，取 id 最小的那个；一站点都没配时退回 storeId
            // —— 与 MerchantAppFinanceController#siteIdsOf 的兜底保持一致。
            Long siteId = firstSiteId(o.getStoreId());

            String who = o.getConsumerName() == null ? "" : o.getConsumerName().trim();
            if (who.length() > 20) who = who.substring(0, 20);
            String desc = who.isEmpty() ? "门店开单收款" : "门店开单·" + who;

            LocalDateTime now = LocalDateTime.now();
            jdbc.update("INSERT INTO lc_payment_record "
                            + "(site_id, order_id, out_trade_no, platform, amount, description, "
                            + " status, paid_at, created_at, updated_at) "
                            + "VALUES (?,?,?,?,?,?,?,?,?,?)",
                    siteId, o.getId(), outTradeNo, platform, amount,
                    desc, "PAID", now, now, now);
        } catch (Exception e) {
            LOG.error("[AppOrder] 收款流水写入失败 orderNo={} platform={} amount={}",
                    o.getOrderNo(), platform, amount, e);
            throw new IllegalArgumentException("收款流水写入失败，本单已回滚：" + e.getMessage());
        }
    }

    /**
     * 门店 → 收款流水要挂的站点 id。
     *
     * <p>{@code lc_payment_record.site_id} 是 NOT NULL，而财务「今日实收 / 收款流水」是按
     * 「本店全部站点」IN 查的（{@code MerchantAppFinanceController#siteIdsOf}）。门店与站点是 1:N，
     * 统一取 id 最小的那个；一个站点都没配（或站点表查询异常）就退回 storeId —— 宁可挂个
     * 不存在的站点也不要丢流水：丢流水意味着这笔钱在财务上不存在。
     */
    private Long firstSiteId(Long storeId) {
        Long siteId = null;
        try {
            siteId = jdbc.queryForObject(
                    "SELECT id FROM lc_site WHERE store_id = ? ORDER BY id LIMIT 1",
                    Long.class, storeId);
        } catch (Exception ignore) {
            // 没配站点 / 查询异常都退回 storeId
        }
        return siteId == null ? storeId : siteId;
    }

    // =================================================================
    // 会员储值（P1-3：余额只能花、不能充 —— 2026-11-15 补上充值入口）
    // =================================================================

    /**
     * 会员钱包余额 + 最近流水。
     * GET /merchant/api/app/members/{id}/wallet
     *
     * <p><b>为什么读接口放在写控制器里</b>：它和 {@link #rechargeMember} 必须共用同一套
     * 「这个顾客属不属于本店」的判定。拆到 {@code MerchantAppReadController} 就会出现两份口径，
     * 将来只改一处时，读得到余额、充不进去（或者反过来越权充值），线上极难发现。
     * 放在一起，改校验只需要动一个方法。
     *
     * <p><b>不建钱包</b>：顾客没充过值时<b>只读不建</b>（返回 0），
     * 否则每个点开会员详情的人都会给库里插一行空钱包 —— {@code lc_member_wallet} 现在生产 0 行，
     * 别让「看一眼」变成「建了 2000 个空钱包」。
     */
    @GetMapping("/members/{id}/wallet")
    public Map<String, Object> memberWallet(@PathVariable Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) { r.put("message", "未登录或门店信息缺失"); return r; }
        StoreMember m = findStoreMember(id, storeId);
        if (m == null) { r.put("message", "顾客不存在或不属于本店"); return r; }

        com.lenscabin.common.entity.MemberWallet w = walletService.getByStore(id, storeId);
        BigDecimal cash = w == null ? BigDecimal.ZERO : nz(w.getCashBalance());
        BigDecimal bonus = w == null ? BigDecimal.ZERO : nz(w.getBonusBalance());
        BigDecimal frozen = w == null ? BigDecimal.ZERO : nz(w.getFrozenBalance());
        r.put("success", true);
        r.put("hasWallet", w != null);
        r.put("cashBalance", cash);
        r.put("bonusBalance", bonus);
        r.put("frozenBalance", frozen);
        r.put("totalBalance", cash.add(bonus).subtract(frozen));

        // 流水：@Transactional 只包读，不需要；walletId 为空直接给空表，不查库
        List<Map<String, Object>> txs = new ArrayList<>();
        if (w != null) {
            List<com.lenscabin.common.entity.WalletTransaction> rows =
                    walletService.getTransactions(w.getId());
            int n = 0;
            for (com.lenscabin.common.entity.WalletTransaction t : rows) {
                if (n++ >= 20) break;   // 详情页只列近 20 笔，多的让电脑端查
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("id", t.getId());
                o.put("type", t.getTxType());
                o.put("amount", t.getAmount());
                o.put("accountType", t.getAccountType());
                o.put("balanceAfter", t.getBalanceAfter());
                o.put("remark", t.getRemark());
                o.put("createdAt", t.getCreatedAt());
                txs.add(o);
            }
        }
        r.put("transactions", txs);
        return r;
    }

    /**
     * 会员储值充值（现金 / 微信 / 支付宝 / 刷卡收款后入账）。
     * POST /merchant/api/app/members/{id}/recharge
     * body: {amount, paymentMethod, reqNo, remark}
     *
     * <p><b>为什么必须有这个接口（2026-11-15，P1-3）</b>：
     * {@code MemberWalletService#recharge} 全仓<b>零调用方</b>，而 {@code pay}（开单余额支付）
     * 与 {@code refund}（退款回钱包）都已接 —— 结果就是<b>余额只能花、能退，但充不进来</b>，
     * 「用余额支付」在真实门店里是条死路。真机走查时「知遇会员」屏还是「功能开发中」占位。
     *
     * <p><b>口径三条</b>：
     * <ol>
     *   <li>充的是<b>现金余额</b>（{@code cash_balance}）。消费金（{@code bonus_balance}，即赠送）
     *       由营销规则发放，店员不能手工充 —— 两本账混起来，退款按原路退回时就分不清该退哪种。
     *       这也是本次<b>刻意不提供「赠送金」输入框</b>的原因：赠送档位属产品规则，未定不实现。</li>
     *   <li>收到钱就要进「今日实收」：同事务写一条 {@code lc_payment_record}
     *       （{@code out_trade_no = RCG-<reqNo>}），与开单收款同一张表同一个聚合口径。</li>
     *   <li><b>幂等</b>：前端开弹层时生成一次 {@code reqNo}，提交期间重试带同一个值。
     *       先按 {@code out_trade_no} 查重，命中就直接返回「已入账」且<b>不再加钱</b>。
     *       这不是防呆，是防重复收款：4G 抖动下双击提交给顾客多充一次，钱是要不回来的。</li>
     * </ol>
     *
     * <p><b>拒绝余额充余额</b>：{@code paymentMethod=BALANCE} 直接拒。那等于把钱从自己搬到
     * 自己，却能凭空多一条充值流水。
     */
    @PostMapping("/members/{id}/recharge")
    @RequireAppRole(RequireAppRole.Level.OPERATOR)
    @Transactional
    public Map<String, Object> rechargeMember(@PathVariable Long id,
                                              @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) { r.put("message", "未登录或门店信息缺失"); return r; }
        Map<String, Object> b = body == null ? new LinkedHashMap<>() : body;

        // ---------- ① 金额：先判空再判范围，一步都不碰实体 ----------
        BigDecimal amount = dec(b.get("amount"));
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            r.put("message", "充值金额必须大于 0");
            return r;
        }
        if (amount.compareTo(new BigDecimal("50000")) > 0) {
            r.put("message", "单笔充值不能超过 50000 元");
            return r;
        }
        if (amount.stripTrailingZeros().scale() > 2) {
            r.put("message", "充值金额最多两位小数");
            return r;
        }

        // ---------- ② 收款方式：白名单，且不许拿余额充余额 ----------
        String pay = str(b.get("paymentMethod")).toUpperCase(Locale.ROOT);
        if (pay.isEmpty()) pay = "CASH";
        if ("BALANCE".equals(pay)) {
            r.put("message", "不能用会员余额给余额充值");
            return r;
        }
        if (!STORE_PAY_PLATFORMS.contains(pay)) {
            r.put("message", "不支持的收款方式：" + pay);
            return r;
        }

        // ---------- ③ 门店隔离 ----------
        StoreMember m = findStoreMember(id, storeId);
        if (m == null) { r.put("message", "顾客不存在或不属于本店"); return r; }

        // ---------- ④ 幂等键 ----------
        String reqNo = str(b.get("reqNo")).replaceAll("[^A-Za-z0-9-]", "");
        if (reqNo.length() > 32) reqNo = reqNo.substring(0, 32);
        if (reqNo.isEmpty()) {
            reqNo = "T" + System.currentTimeMillis()
                    + String.format("%03d", ThreadLocalRandom.current().nextInt(1000));
        }
        String outTradeNo = "RCG-" + reqNo;
        Integer dup = jdbc.queryForObject(
                "SELECT COUNT(*) FROM lc_payment_record WHERE out_trade_no = ?",
                Integer.class, outTradeNo);
        if (dup != null && dup > 0) {
            com.lenscabin.common.entity.MemberWallet w0 = walletService.getByStore(id, storeId);
            r.put("success", true);
            r.put("duplicated", true);
            r.put("cashBalance", w0 == null ? BigDecimal.ZERO : nz(w0.getCashBalance()));
            r.put("outTradeNo", outTradeNo);
            r.put("message", "这笔充值已经入账，未重复记账");
            return r;
        }

        // ---------- ⑤ 入账（原子加款 + 流水），再写收款流水 ----------
        String who = m.getName() == null || m.getName().trim().isEmpty()
                ? (m.getPhone() == null ? "" : m.getPhone()) : m.getName().trim();
        if (who.length() > 20) who = who.substring(0, 20);
        String remark = "储值充值 · " + (who.isEmpty() ? "顾客" : who);
        com.lenscabin.common.entity.MemberWallet w;
        try {
            w = walletService.recharge(id, storeId, amount, remark);
        } catch (Exception e) {
            LOG.error("[AppMember] 充值入账失败 memberId={} storeId={} amount={}", id, storeId, amount, e);
            r.put("message", "充值失败，未入账：" + e.getMessage());
            return r;
        }

        try {
            LocalDateTime now = LocalDateTime.now();
            jdbc.update("INSERT INTO lc_payment_record "
                            + "(site_id, order_id, out_trade_no, platform, amount, description, "
                            + " status, paid_at, created_at, updated_at) "
                            + "VALUES (?,?,?,?,?,?,?,?,?,?)",
                    // ★ order_id 列 NOT NULL：充值没有关联开单，填 0 作哨兵
                    // （真实订单 id 从 100 起，0 明确区分「非订单收款」）。
                    // 原来传 null 会让整笔充值回滚（坑 2026-11-17-01，端到端验收抓出）。
                    firstSiteId(storeId), 0L, outTradeNo, pay, amount,
                    remark, "PAID", now, now, now);
        } catch (Exception e) {
            // 钱已经加进钱包了，流水写不进去必须整体回滚 —— 否则「钱包多了钱、财务看不到这笔收入」
            LOG.error("[AppMember] 充值收款流水写入失败 outTradeNo={} amount={}", outTradeNo, amount, e);
            throw new IllegalArgumentException("充值流水写入失败，本次充值已回滚：" + e.getMessage());
        }

        r.put("success", true);
        r.put("duplicated", false);
        r.put("memberId", id);
        r.put("amount", amount);
        r.put("cashBalance", nz(w.getCashBalance()));
        r.put("bonusBalance", nz(w.getBonusBalance()));
        r.put("outTradeNo", outTradeNo);
        r.put("message", "充值成功 · 当前余额 " + nz(w.getCashBalance()) + " 元");
        return r;
    }

    /** 按「会员 id + 本店」取会员；不属本店一律返回 null（越权与不存在同样处理，不泄露是否存在） */
    private StoreMember findStoreMember(Long memberId, Long storeId) {
        if (memberId == null || storeId == null) return null;
        StoreMember m = memberRepo.findById(memberId).orElse(null);
        if (m == null) return null;
        return storeId.equals(m.getStoreId()) ? m : null;
    }

    private BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    // =================================================================
    // 导购档案（P1-4：试戴认领被「你还没有导购档案」拦住）
    // =================================================================

    /**
     * 我的导购档案。
     * GET /merchant/api/app/guide-profile
     *
     * <p>没有档案时返回 {@code hasProfile=false}（不报错）—— 前端据此给「建立档案」入口。
     */
    @GetMapping("/guide-profile")
    public Map<String, Object> myGuideProfile() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        Long staffId = MerchantAppContext.currentStaffId();
        if (storeId == null || staffId == null) { r.put("message", "未登录或门店信息缺失"); return r; }

        StoreStaff me = staffRepo.findById(staffId).orElse(null);
        if (me == null || !storeId.equals(me.getStoreId())) { r.put("message", "账号不存在或不属于本店"); return r; }

        GuideProfile g = guideRepo.findByStaffId(staffId).orElse(null);
        r.put("success", true);
        r.put("hasProfile", g != null);
        r.put("staffName", me.getRealName());
        if (g != null) {
            // staff.guideProfileId 与档案行不一致时如实暴露：认领会用 token 里的 gp，
            // 链断了就是「有档案却认领不了」，比「没档案」更迷惑
            r.put("linked", me.getGuideProfileId() != null && me.getGuideProfileId().equals(g.getId()));
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("id", g.getId());
            p.put("guideType", g.getGuideType());
            p.put("status", g.getStatus());
            p.put("canChangePrice", g.isCanChangePrice());
            p.put("canViewInventory", g.isCanViewInventory());
            p.put("canOperateDevice", g.isCanOperateDevice());
            p.put("tryonDeviceId", g.getTryonDeviceId());
            r.put("profile", p);
        }
        return r;
    }

    /**
     * 一键建立自己的导购档案（自助建档，2026-11-16，P1-4）。
     * POST /merchant/api/app/guide-profile
     *
     * <p><b>为什么必须有这个接口</b>：`/tryon/claim` 按 {@code lc_guide_profile.staff_id}
     * 校验，而生产上店长/店员往往没有档案行 —— 点「认领」只得到
     * 「你还没有导购档案，无法认领业绩」，且 App 里没有任何能建档的入口，
     * 125 条未归属试戴的业绩链路就这么断在手机上。
     *
     * <p><b>为什么是「一键」而不是表单</b>：档案里真正需要人决定的只有
     * 可改价 / 可操作设备两个权限位 —— 那是<b>店长对别人的授权</b>，本人自助勾选等于自己给自己放权。
     * 所以这里全走默认（不可改价、可看库存、不可操作设备），权限调整仍走电脑端。
     * guideType 按登录角色推导：管理角色（MANAGER 族）建 MANAGER 型，其余建 GUIDE 型。
     *
     * <p><b>幂等</b>：已有档案时不再建第二行，只把 {@code staff.guide_profile_id} 补链上
     * （历史上档案行建了但员工没挂上的情况，认领一样是断的）。
     * 建完**当场生效**：token 校验时 `gp` 是每请求从库里重读的（见 MerchantAppTokenService#verify
     * 「权限以 DB 为准」），不需要退出重登。
     */
    @PostMapping("/guide-profile")
    @RequireAppRole(RequireAppRole.Level.OPERATOR)
    @Transactional
    public Map<String, Object> createGuideProfile() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        Long staffId = MerchantAppContext.currentStaffId();
        if (storeId == null || staffId == null) { r.put("message", "未登录或门店信息缺失"); return r; }

        StoreStaff me = staffRepo.findById(staffId).orElse(null);
        if (me == null || !storeId.equals(me.getStoreId())) { r.put("message", "账号不存在或不属于本店"); return r; }
        if (!"ACTIVE".equals(me.getStatus())) { r.put("message", "账号已停用，不能建档"); return r; }

        try {
            GuideProfile g = guideRepo.findByStaffId(staffId).orElse(null);
            boolean existed = g != null;
            if (g == null) {
                g = new GuideProfile();
                g.setStoreId(storeId);
                g.setStaffId(staffId);
                // guideType 按角色推导，不许前端传 —— 传了就能把自己写成 SENIOR/MANAGER 档
                g.setGuideType(isManagerLevel(me.getRole()) ? "MANAGER" : "GUIDE");
                g.setStatus("ACTIVE");
                g.setCanChangePrice(false);
                g.setCanViewInventory(true);
                g.setCanOperateDevice(false);
                g.setNotes("App 自助建档（" + LocalDateTime.now().toLocalDate() + "）");
                g = guideRepo.save(g);
            }

            // 补链：档案行在而 staff.guide_profile_id 断着 → token 里 gp=null，认领照样失败
            boolean relinked = false;
            if (!g.getId().equals(me.getGuideProfileId())) {
                me.setGuideProfileId(g.getId());
                staffRepo.save(me);
                relinked = true;
            }

            r.put("success", true);
            r.put("profileId", g.getId());
            r.put("guideType", g.getGuideType());
            r.put("existed", existed);
            r.put("relinked", relinked);
            r.put("message", existed
                    ? (relinked ? "档案已存在，已挂回你的账号" : "档案已存在")
                    : "导购档案已建立，现在可以认领业绩了");
        } catch (Exception e) {
            LOG.error("[AppGuideProfile] 建档失败 staffId={} storeId={}", staffId, storeId, e);
            r.put("message", "建档失败：" + e.getMessage());
        }
        return r;
    }

    /** 是否管理级角色（与 RequireAppRole.Level.MANAGER 的判定口径一致） */
    private boolean isManagerLevel(String role) {
        if (role == null) return false;
        return "MANAGER".equals(role) || "STORE_ADMIN".equals(role)
                || "FACTORY_ADMIN".equals(role) || "OWNER".equals(role);
    }

    // =================================================================
    // 会员配镜参数自动保存（开单页从会员选人 → 修改后防抖自动存档案）
    // =================================================================

    /**
     * 自动保存会员配镜参数（验光处置单档案）
     * POST /merchant/api/app/customers/{id}/prescription
     * body: {rightSph, rightCyl, rightAxis, rightPd, leftSph, leftCyl, leftAxis, leftPd}
     *
     * <p>口径：开单选会员后带出最近一次配镜参数（会员档案优先，回退历史订单验光列）；
     * 店员修改后前端防抖自动调本接口，按 member_id 更新 {@code lc_prescription} 最近一条，
     * 没有档案则新建一条。空串 = 清空该字段；8 个字段全空时返回 saved=false 不落空档案。
     * 校验失败只返回 success=false，不阻塞开单主流程。
     */
    @PostMapping("/customers/{id}/prescription")
    @Transactional
    public Map<String, Object> saveCustomerPrescription(@PathVariable Long id,
                                                        @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) { r.put("message", "未登录或门店信息缺失"); return r; }
        if (id == null) { r.put("message", "会员 ID 无效"); return r; }
        if (prescriptionRepo == null) { r.put("message", "配镜参数档案暂不可用"); return r; }
        com.lenscabin.common.entity.StoreMember m = memberRepo.findById(id).orElse(null);
        if (m == null) { r.put("message", "会员不存在"); return r; }
        if (m.getStoreId() != null && !storeId.equals(m.getStoreId())) {
            r.put("message", "该会员不属于本店"); return r;
        }
        Map<String, Object> b = (body == null) ? new LinkedHashMap<>() : body;
        Num nLSph = decIn(b.get("leftSph"), SPH_MIN, SPH_MAX, "左眼球镜(SPH)");
        Num nLCyl = decIn(b.get("leftCyl"), CYL_MIN, CYL_MAX, "左眼散光(CYL)");
        Num nLAxis = intIn(b.get("leftAxis"), 0, 180, "左眼轴位(AXIS)");
        Num nLPd = intIn(b.get("leftPd"), 20, 90, "左眼瞳距(PD)");
        Num nRSph = decIn(b.get("rightSph"), SPH_MIN, SPH_MAX, "右眼球镜(SPH)");
        Num nRCyl = decIn(b.get("rightCyl"), CYL_MIN, CYL_MAX, "右眼散光(CYL)");
        Num nRAxis = intIn(b.get("rightAxis"), 0, 180, "右眼轴位(AXIS)");
        Num nRPd = intIn(b.get("rightPd"), 20, 90, "右眼瞳距(PD)");
        for (Num n : new Num[]{nLSph, nLCyl, nLAxis, nLPd, nRSph, nRCyl, nRAxis, nRPd}) {
            if (n.err != null) { r.put("message", n.err); return r; }
        }
        boolean any = nLSph.v != null || nLCyl.v != null || nLAxis.iv != null || nLPd.iv != null
                || nRSph.v != null || nRCyl.v != null || nRAxis.iv != null || nRPd.iv != null;
        if (!any) {
            r.put("success", true);
            r.put("saved", false);
            r.put("message", "配镜参数为空，未保存");
            return r;
        }
        com.lenscabin.common.entity.Prescription p = null;
        for (com.lenscabin.common.entity.Prescription old
                : prescriptionRepo.findByMemberIdOrderByCreatedAtDesc(id)) {
            if (old != null && (old.getStoreId() == null || storeId.equals(old.getStoreId()))) {
                p = old; break;
            }
        }
        if (p == null) {
            p = new com.lenscabin.common.entity.Prescription();
            p.setStoreId(storeId);
            p.setMemberId(id);
            p.setMemberName(m.getName());
            p.setMemberPhone(m.getPhone());
            p.setStatus("ACTIVE");
        }
        p.setSphLeft(nLSph.v); p.setCylLeft(nLCyl.v); p.setAxisLeft(nLAxis.iv); p.setPdLeft(nLPd.iv);
        p.setSphRight(nRSph.v); p.setCylRight(nRCyl.v); p.setAxisRight(nRAxis.iv); p.setPdRight(nRPd.iv);
        p.setStaffName(MerchantAppContext.currentRealName());
        prescriptionRepo.save(p);
        Map<String, Object> rx = new LinkedHashMap<>();
        rx.put("leftSph", p.getSphLeft()); rx.put("leftCyl", p.getCylLeft());
        rx.put("leftAxis", p.getAxisLeft()); rx.put("leftPd", p.getPdLeft());
        rx.put("rightSph", p.getSphRight()); rx.put("rightCyl", p.getCylRight());
        rx.put("rightAxis", p.getAxisRight()); rx.put("rightPd", p.getPdRight());
        r.put("success", true);
        r.put("saved", true);
        r.put("prescription", rx);
        r.put("message", "配镜参数已自动保存");
        return r;
    }

    // =================================================================
    // 验光处置单（补录 / 核对）
    // =================================================================

    /**
     * 补录 / 核对验光处置单
     * POST /merchant/api/app/orders/{id}/prescription
     * body: {leftSph, leftCyl, leftAxis, leftPd, rightSph, rightCyl, rightAxis, rightPd, advance}
     *
     * <p><b>为什么要有这个接口（2026-10-22）</b>：加工台卡片上的「补录验光处置单 / 核对验光处置单」
     * 点了没反应 —— 那个按钮原来只是把订单取回来赋值，渲染回调 {@code window.__PROC_DETAIL}
     * 全项目只被读取、从没被赋值过。App 里从来没有一处能把验光度数<b>写回</b>订单，
     * 于是「验光处置单待确认」的单子永远推进不到「待开工」（前端 advance() 会先拦验光处置单为空）。
     *
     * <p>口径说明（与后台 {@code MerchantOrderController#updateOrderInfo} 的差异是刻意的）：
     * <ul>
     *   <li>后台那个接口<b>只写度数、不推进状态</b>；这里是店员在加工台上补录，
     *       补完就该进加工队列，所以在 {@code advance=true}（默认）时把
     *       PRESCRIPTION_PENDING → PENDING。前端可以传 advance:false 只存不推进。</li>
     *   <li>已经走到交付/完成/退款的单子<b>不回退</b>——补录验光处置单不该把已完工的单拽回待加工。</li>
     *   <li>8 个度数字段按「传了才改」处理：传空串 = 清空该字段，没传 = 不动。
     *       全部没传 / 传了但值没变 → 直接报错，不给假成功。</li>
     * </ul>
     */
    @PostMapping("/orders/{id}/prescription")
    @Transactional
    public Map<String, Object> savePrescription(@PathVariable Long id,
                                                @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) { r.put("message", "未登录或门店信息缺失"); return r; }
        if (id == null) { r.put("message", "订单 ID 无效"); return r; }
        Map<String, Object> b = (body == null) ? new LinkedHashMap<>() : body;

        // ---------- 第一步：查单 + 门店隔离 ----------
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o == null) { r.put("message", "订单不存在"); return r; }
        if (o.getStoreId() != null && !storeId.equals(o.getStoreId())) {
            r.put("message", "该订单不属于本店"); return r;
        }

        // ---------- 第二步：全量校验（不碰实体）----------
        Num nLSph = decIn(b.get("leftSph"), SPH_MIN, SPH_MAX, "左眼球镜(SPH)");
        Num nLCyl = decIn(b.get("leftCyl"), CYL_MIN, CYL_MAX, "左眼散光(CYL)");
        Num nLAxis = intIn(b.get("leftAxis"), 0, 180, "左眼轴位(AXIS)");
        Num nLPd = decIn(b.get("leftPd"), PD_MIN, PD_MAX, "左眼瞳距(PD)");
        Num nRSph = decIn(b.get("rightSph"), SPH_MIN, SPH_MAX, "右眼球镜(SPH)");
        Num nRCyl = decIn(b.get("rightCyl"), CYL_MIN, CYL_MAX, "右眼散光(CYL)");
        Num nRAxis = intIn(b.get("rightAxis"), 0, 180, "右眼轴位(AXIS)");
        Num nRPd = decIn(b.get("rightPd"), PD_MIN, PD_MAX, "右眼瞳距(PD)");
        for (Num n : new Num[]{nLSph, nLCyl, nLAxis, nLPd, nRSph, nRCyl, nRAxis, nRPd}) {
            if (n.err != null) { r.put("message", n.err); return r; }
        }

        List<Num> given = new ArrayList<>();
        List<String> keys = List.of("leftSph", "leftCyl", "leftAxis", "leftPd",
                "rightSph", "rightCyl", "rightAxis", "rightPd");
        List<Num> vals = List.of(nLSph, nLCyl, nLAxis, nLPd, nRSph, nRCyl, nRAxis, nRPd);
        for (int i = 0; i < keys.size(); i++) {
            if (b.containsKey(keys.get(i))) given.add(vals.get(i));
        }
        if (given.isEmpty()) {
            r.put("message", "没有传任何度数（8 个字段一个都没传）");
            return r;
        }

        // ★ 必须在赋值**之前**取快照：判断「这单原来有没有验光处置单」只能看旧值，
        //   放到赋值之后读到的就是刚填进去的新值，判断恒为 false，留痕永远不会打。
        boolean firstFill = o.getLeftSph() == null && o.getRightSph() == null
                && o.getLeftCyl() == null && o.getRightCyl() == null;

        // ---------- 第三步：赋值（只改真正变化的字段）----------
        List<String> changed = new ArrayList<>();
        if (b.containsKey("leftSph") && !sameDec(o.getLeftSph(), nLSph.v)) {
            o.setLeftSph(nLSph.v); changed.add("左眼球镜");
        }
        if (b.containsKey("leftCyl") && !sameDec(o.getLeftCyl(), nLCyl.v)) {
            o.setLeftCyl(nLCyl.v); changed.add("左眼散光");
        }
        if (b.containsKey("leftAxis") && !sameInt(o.getLeftAxis(), nLAxis.iv)) {
            o.setLeftAxis(nLAxis.iv); changed.add("左眼轴位");
        }
        if (b.containsKey("leftPd") && !sameDec(o.getLeftPd(), nLPd.v)) {
            o.setLeftPd(nLPd.v); changed.add("左眼瞳距");
        }
        if (b.containsKey("rightSph") && !sameDec(o.getRightSph(), nRSph.v)) {
            o.setRightSph(nRSph.v); changed.add("右眼球镜");
        }
        if (b.containsKey("rightCyl") && !sameDec(o.getRightCyl(), nRCyl.v)) {
            o.setRightCyl(nRCyl.v); changed.add("右眼散光");
        }
        if (b.containsKey("rightAxis") && !sameInt(o.getRightAxis(), nRAxis.iv)) {
            o.setRightAxis(nRAxis.iv); changed.add("右眼轴位");
        }
        if (b.containsKey("rightPd") && !sameDec(o.getRightPd(), nRPd.v)) {
            o.setRightPd(nRPd.v); changed.add("右眼瞳距");
        }
        if (changed.isEmpty()) {
            r.put("message", "验光处置单没有变化（填的度数和库里一样）");
            return r;
        }

        boolean hasRxNow = o.getLeftSph() != null || o.getRightSph() != null
                || o.getLeftCyl() != null || o.getRightCyl() != null;

        // ---------- 第四步：状态推进（与 assignProcessor 同口径）----------
        boolean advance = b.get("advance") == null || bool(b.get("advance"));
        String cur = o.getProcessingStatus();
        boolean done = o.getStatus() != null && FINISHED_ORDER_STATUS.contains(o.getStatus());
        boolean needAdvance = "PRESCRIPTION_PENDING".equals(cur)
                || ((cur == null || cur.trim().isEmpty()) && !done);
        boolean advanced = false;
        if (advance && needAdvance) {
            o.setProcessingStatus("PENDING");
            o.setProcessingProgress(PROCESSING_STATUS_PROGRESS.get("PENDING"));
            o.setProcessingNode("PENDING");
            changed.add("加工状态→PENDING");
            advanced = true;
        }

        if (firstFill && hasRxNow) {
            String line = " [App补录验光处置单 " + LocalDateTime.now().format(TS_FMT)
                    + " by " + (currentStaffName() == null ? "店员" : currentStaffName()) + "]";
            o.setNotes((o.getNotes() == null ? "" : o.getNotes()) + line);
        }

        o.setUpdatedAt(LocalDateTime.now());
        orderRepo.save(o);

        r.put("success", true);
        r.put("orderId", o.getId());
        r.put("orderNo", o.getOrderNo());
        r.put("processingStatus", o.getProcessingStatus());
        r.put("processingProgress", o.getProcessingProgress());
        r.put("advanced", advanced);
        r.put("changed", changed);
        r.put("prescription", rxOf(o));
        r.put("message", "验光处置单已保存：" + String.join("、", changed)
                + (advanced ? "，已推进到「待开工」" : ""));
        return r;
    }

    /** 已走到交付及以后的订单状态：补录验光处置单不该把它们拽回待加工 */
    private static final List<String> FINISHED_ORDER_STATUS = List.of(
            "PENDING_DELIVERY", "SHIPPED", "已发货", "COMPLETED", "REFUNDED", "CANCELLED");
    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    /** 球镜合理区间（超过这个数基本是手滑多敲一个 0） */
    private static final BigDecimal SPH_MIN = new BigDecimal("-30"), SPH_MAX = new BigDecimal("30");
    /** 散光合理区间 */
    private static final BigDecimal CYL_MIN = new BigDecimal("-10"), CYL_MAX = new BigDecimal("10");
    /** 瞳距合理区间（成人 50~80，放开到 20~90 兼容儿童与瞳距仪极值） */
    private static final BigDecimal PD_MIN = new BigDecimal("20"), PD_MAX = new BigDecimal("90");

    /** 8 个度数列回显（供前端保存后直接渲染，不用再拉一次列表） */
    private Map<String, Object> rxOf(SpectacleOrder o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("leftSph", o.getLeftSph());
        m.put("leftCyl", o.getLeftCyl());
        m.put("leftAxis", o.getLeftAxis());
        m.put("leftPd", o.getLeftPd());
        m.put("rightSph", o.getRightSph());
        m.put("rightCyl", o.getRightCyl());
        m.put("rightAxis", o.getRightAxis());
        m.put("rightPd", o.getRightPd());
        return m;
    }

    /** 小数值比较（都为空视为相同） */
    private boolean sameDec(BigDecimal a, BigDecimal b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        return a.compareTo(b) == 0;
    }

    private boolean sameInt(Integer a, Integer b) {
        if (a == null && b == null) return true;
        if (a == null || b == null) return false;
        return a.intValue() == b.intValue();
    }

    /** 解析结果：err 非空 = 校验不通过，err 里的文案可直接回给前端 */
    private static class Num {
        BigDecimal v;
        Integer iv;
        String err;
    }

    private Num decIn(Object raw, BigDecimal min, BigDecimal max, String label) {
        Num n = new Num();
        String s = str(raw);
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) { n.v = null; return n; }
        BigDecimal d;
        try {
            d = new BigDecimal(s);
        } catch (NumberFormatException e) {
            n.err = label + "不是数字（填的是「" + s + "」）";
            return n;
        }
        if (d.compareTo(min) < 0 || d.compareTo(max) > 0) {
            n.err = label + "超出合理范围（应在 " + min + " ~ " + max + "，填的是 " + s + "）";
            return n;
        }
        n.v = d;
        return n;
    }

    private Num intIn(Object raw, int min, int max, String label) {
        Num n = new Num();
        String s = str(raw);
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) { n.iv = null; return n; }
        int i;
        try {
            i = (int) Math.round(Double.parseDouble(s));
        } catch (NumberFormatException e) {
            n.err = label + "不是数字（填的是「" + s + "」）";
            return n;
        }
        if (i < min || i > max) {
            n.err = label + "应在 " + min + " ~ " + max + " 之间（填的是 " + s + "）";
            return n;
        }
        n.iv = i;
        return n;
    }

    // =================================================================
    // 发货
    // =================================================================

    /**
     * 发货
     * POST /merchant/api/app/ship  {orderId, expressCompany, expressNo, remark}
     */
    @PostMapping("/ship")
    @Transactional
    @RequireAppRole(RequireAppRole.Level.OPERATOR)
    public Map<String, Object> ship(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        Long orderId = lng(body.get("orderId"));
        String company = str(body.get("expressCompany"));
        String expressNo = str(body.get("expressNo"));

        // 校验（先做完再碰实体）
        if (orderId == null) { r.put("message", "订单 ID 无效"); return r; }
        if (company.isEmpty()) { r.put("message", "请选择快递公司"); return r; }
        if (expressNo.isEmpty()) { r.put("message", "请填写快递单号"); return r; }
        SpectacleOrder o = orderRepo.findById(orderId).orElse(null);
        if (o == null) { r.put("message", "订单不存在"); return r; }
        if (storeId != null && o.getStoreId() != null && !storeId.equals(o.getStoreId())) {
            r.put("message", "该订单不属于本店"); return r;
        }
        if (!"PENDING_DELIVERY".equals(o.getStatus())) {
            r.put("message", "当前订单状态是 " + (o.getStatus() == null ? "空" : o.getStatus())
                    + "，不是待交付，不能发货");
            return r;
        }

        // ---- 收件信息补录（2026-10-18 用户口径：允许现场手填后继续，不硬拦）----
        // 生产实测：63 个线上单里 12 单 receiver_phone 为空、1 单是脱敏号（138****8888），
        // 拿着空手机号发货 = 快递联系不上顾客。这里让店员现场补，填完照发。
        String rcvName = str(body.get("receiverName")).trim();
        String rcvPhone = str(body.get("receiverPhone")).trim();
        String rcvAddr = str(body.get("receiverAddress")).trim();
        List<String> filled = new ArrayList<>();
        if (!rcvPhone.isEmpty() && !"__KEEP__".equals(rcvPhone)) {
            // 脱敏号（138****8888）当没填处理 —— 它不能用于联系
            if (rcvPhone.contains("*")) {
                r.put("message", "收件手机号是脱敏的（" + rcvPhone + "），请填完整 11 位手机号");
                return r;
            }
            if (!rcvPhone.matches("^1\\d{10}$")) {
                r.put("message", "收件手机号格式不对（" + rcvPhone + "），要 11 位手机号");
                return r;
            }
            o.setReceiverPhone(rcvPhone);
            filled.add("手机号");
        }
        if (!rcvName.isEmpty() && !"__KEEP__".equals(rcvName)) {
            o.setReceiverName(rcvName);
            filled.add("收件人");
        }
        if (!rcvAddr.isEmpty() && !"__KEEP__".equals(rcvAddr)) {
            o.setReceiverAddress(rcvAddr);
            filled.add("地址");
        }
        // 快递发货必须有收件手机号，否则快递联系不上人
        if ((o.getReceiverPhone() == null || o.getReceiverPhone().trim().isEmpty()
                || o.getReceiverPhone().contains("*"))
                && "EXPRESS".equals(o.getDeliveryMode())) {
            r.put("message", "这单还没有收件手机号，填一个才能发货（快递要靠它联系顾客）");
            return r;
        }

        // 赋值
        o.setExpressCompany(company);
        o.setExpressNo(expressNo);
        o.setStatus("SHIPPED");
        o.setProcessingStatus("SHIPPED");
        String remark = str(body.get("remark"));
        StringBuilder note = new StringBuilder(o.getNotes() == null ? "" : o.getNotes());
        if (!filled.isEmpty()) {
            // 补录动作要留痕：事后对账时知道这单的收件信息是现场补的
            note.append(" [发货时补录").append(String.join("·", filled)).append("]");
        }
        if (!remark.isEmpty()) note.append(" [发货] ").append(remark);
        o.setNotes(note.toString().trim());
        o.setUpdatedAt(LocalDateTime.now());
        orderRepo.save(o);

        // 2027-01-01（LC-AUTO-OUTBOUND-0101）：发货成功自动出库（兜底补出，已出库单直接跳过）
        autoOutboundService.outbound(o, "发货成功", MerchantAppContext.currentRealName());

        r.put("success", true);
        r.put("orderId", o.getId());
        r.put("orderNo", o.getOrderNo());
        if (!filled.isEmpty()) {
            r.put("filled", filled);
            r.put("message", "已发货（现场补录了" + String.join("、", filled) + "）");
        } else {
            r.put("message", "已发货");
        }
        return r;
    }

    // =================================================================
    // 取镜 / 签收完成
    // =================================================================

    /**
     * 确认取镜（自取） / 确认签收（快递）
     * POST /merchant/api/app/orders/{id}/complete
     * body: {pickupCode, remark}（都可选）
     *
     * <p><b>为什么新增（2026-11-15，P1）</b>：订单状态机里有 {@code COMPLETED}，但整个仓库
     * <b>没有任何一处把订单写成 COMPLETED</b> —— 加工置 READY、发货置 SHIPPED 之后就断了。
     * 真机上「待取镜」的单在顾客拿走眼镜后没法核销，快递单签收也做不了，
     * 会员消费记录与门店完成单数就一直停在旧值。
     *
     * <p><b>允许的入口状态</b>：
     * <ul>
     *   <li>{@code PENDING_DELIVERY} 待交付 —— 自取单在这里取镜；</li>
     *   <li>{@code SHIPPED} 已发货 —— 快递单在这里签收。</li>
     * </ul>
     * 未收款（PENDING）、还在加工（PROCESSING）等状态一律拒绝并回显当前状态，
     * 免得把「还没做好的单」点成已完成。
     *
     * <p><b>快递单没发货不能签收</b>：{@code pickup_method} 只有明确写 EXPRESS 才算快递；
     * 生产存量 86 单该字段为 NULL（老数据），按自取处理 —— 眼镜零售绝大多数是到店取，
     * 而且新开单的默认值就是 STORE_PICKUP。把 NULL 当快递会把老单全卡住。
     *
     * <p><b>processingStatus 置 SHIPPED</b>：加工段列表的过滤条件是「processingStatus 非空
     * 且不在 (SHIPPED, 已发货)」，与 {@code /ship} 完全同口径。不置的话这单取完镜还会
     * 赖在加工段里，越积越多。
     *
     * <p><b>取镜码只在传了才校验</b>：门店日常就是当着顾客面确认，硬要扫码反而添乱；
     * 传了就必须对上（忽略大小写与空格）。订单没有取镜码时不做拦截。
     *
     * <p>不新增字段、不改表结构：完成时间记在 notes 留痕 + updatedAt（ddl-auto=update
     * 会反向改表，铁律不允许为一个字段动表）。
     */
    @PostMapping("/orders/{id}/complete")
    @Transactional
    @RequireAppRole(RequireAppRole.Level.OPERATOR)
    public Map<String, Object> completeOrder(@PathVariable Long id,
                                             @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o == null) { r.put("message", "订单不存在"); return r; }
        if (storeId != null && o.getStoreId() != null && !storeId.equals(o.getStoreId())) {
            r.put("message", "该订单不属于本店"); return r;
        }

        String st = o.getStatus() == null ? "" : o.getStatus();
        if ("COMPLETED".equals(st)) { r.put("message", "这单已经完成过了"); return r; }
        if (!"PENDING_DELIVERY".equals(st) && !"SHIPPED".equals(st)) {
            r.put("message", "当前状态是 " + (st.isEmpty() ? "空" : st)
                    + "，只有「待交付」或「已发货」的单才能确认完成");
            return r;
        }

        boolean express = "EXPRESS".equals(o.getPickupMethod());
        boolean pickup = !express;
        if (express && "PENDING_DELIVERY".equals(st)) {
            r.put("message", "这单是快递配送但还没发货，请先点「确认发货」");
            return r;
        }

        String code = body == null ? "" : str(body.get("pickupCode")).replace(" ", "");
        if (!code.isEmpty()) {
            String real = o.getPickupCode() == null ? "" : o.getPickupCode().trim().replace(" ", "");
            if (!real.isEmpty() && !real.equalsIgnoreCase(code)) {
                r.put("message", "取镜码不对，请核对小票上的码");
                return r;
            }
        }

        o.setStatus("COMPLETED");
        o.setProcessingStatus("SHIPPED");      // 与 /ship 同口径：离开加工段
        String remark = body == null ? "" : str(body.get("remark"));
        StringBuilder note = new StringBuilder(o.getNotes() == null ? "" : o.getNotes());
        note.append(pickup ? " [取镜完成" : " [签收完成");
        String who = MerchantAppContext.currentRealName();
        if (who != null && !who.isBlank()) note.append("·").append(who.trim());
        note.append("]");
        if (!remark.isEmpty()) note.append(" ").append(remark);
        o.setNotes(note.toString().trim());
        o.setUpdatedAt(LocalDateTime.now());
        orderRepo.save(o);

        // 2027-01-01（LC-AUTO-OUTBOUND-0101）：提货成功自动出库（取镜/签收兜底补出，已出库单直接跳过）
        autoOutboundService.outbound(o, "提货成功", who);

        r.put("success", true);
        r.put("orderId", o.getId());
        r.put("orderNo", o.getOrderNo());
        r.put("status", o.getStatus());
        r.put("message", pickup ? "已确认取镜" : "已确认签收");
        return r;
    }

    // =================================================================
    // 售后审核
    // =================================================================
    /**
     * 售后审核
     * POST /merchant/api/app/refund/audit
     * {refundId, afterSaleType, refundType, refundAmount, reason, action}
     * action: APPROVE(通过) / REJECT(驳回) / RECEIVE(确认收货)
     */
    @PostMapping("/refund/audit")
    @Transactional
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    public Map<String, Object> auditRefund(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        Long refundId = lng(body.get("refundId"));
        String action = str(body.get("action")).toUpperCase();
        String afterSaleType = str(body.get("afterSaleType"));
        String refundType = str(body.get("refundType"));
        BigDecimal refundAmount = dec(body.get("refundAmount"));
        String reason = str(body.get("reason"));
        String rejectReason = str(body.get("rejectReason"));

        if (refundId == null) { r.put("message", "售后单 ID 无效"); return r; }
        StoreRefund rf = refundRepo.findById(refundId).orElse(null);
        if (rf == null) { r.put("message", "售后单不存在"); return r; }
        if (storeId != null && rf.getStoreId() != null && !storeId.equals(rf.getStoreId())) {
            r.put("message", "该售后单不属于本店"); return r;
        }

        // 关联订单：必须用 SpectacleOrderRepository（lc_store_refund.order_id 指向它，
        // 历史上错用 lc_order 导致过 P0 静默不退款）
        SpectacleOrder so = rf.getOrderId() == null ? null
                : orderRepo.findById(rf.getOrderId()).orElse(null);
        if (so == null) {
            r.put("message", "关联订单查不到，无法处理（order_id=" + rf.getOrderId() + "）");
            return r;
        }

        // 校验
        if ("APPROVE".equals(action)) {
            if (refundAmount == null || refundAmount.compareTo(BigDecimal.ZERO) < 0) {
                r.put("message", "请填写退款金额"); return r;
            }
            if (!ALLOWED_AFTER_SALE.contains(afterSaleType)) {
                r.put("message", "售后类型不合法：" + afterSaleType); return r;
            }
            if (!ALLOWED_REFUND_TYPE.contains(refundType)) {
                r.put("message", "处理方向不合法：" + refundType); return r;
            }
        }
        if ("REJECT".equals(action) && rejectReason.isEmpty()) {
            r.put("message", "驳回必须写明原因"); return r;
        }

        // ---------- 状态机：防重复审核 / 重复退款 ----------
        // 2026-10-22 补：原来没有任何状态校验，同一张售后单可以反复 APPROVE。
        // 一旦审核通过就会真退余额，重复提交 = 重复退钱（顾客不会主动说）。
        String curStatus = str(rf.getStatus());
        if ("APPROVE".equals(action) && !"SUBMITTED".equals(curStatus)) {
            r.put("message", "该售后单当前状态为 " + curStatus + "，已处理过，不能重复审核"); return r;
        }
        if ("REJECT".equals(action) && !"SUBMITTED".equals(curStatus)) {
            r.put("message", "该售后单当前状态为 " + curStatus + "，不能再驳回"); return r;
        }
        if ("RECEIVE".equals(action) && !"APPROVED".equals(curStatus)
                && !"RETURN_SHIPPED".equals(curStatus)) {
            r.put("message", "该售后单当前状态为 " + curStatus + "，不能确认收货"); return r;
        }

        // ---------- 赋值 + 结算 ----------
        Map<String, Object> settle = null;
        if ("APPROVE".equals(action)) {
            rf.setAfterSaleType(afterSaleType);
            rf.setRefundType(refundType);
            rf.setRefundAmount(refundAmount);
            if (!reason.isEmpty()) rf.setReason(reason);
            rf.setStatus("APPROVED");
            rf.setHandledBy(currentStaffName());
            // 退货退款要等货回来，先不结算；其余（仅退款/重配/维修/换片/护理）审核通过即结算
            if (!"RETURN_REFUND".equals(afterSaleType)) {
                settle = afterSaleSettlement.settle(rf, so, storeId);
            }
        } else if ("REJECT".equals(action)) {
            rf.setStatus("REJECTED");
            rf.setRejectReason(rejectReason);
            rf.setHandledBy(currentStaffName());
        } else if ("RECEIVE".equals(action)) {
            rf.setStatus("COMPLETED");
            rf.setReturnReceivedAt(LocalDateTime.now());
            rf.setHandledBy(currentStaffName());
            // 确认收货后订单转退款完成
            so.setStatus("REFUNDED");
            so.setUpdatedAt(LocalDateTime.now());
            orderRepo.save(so);
            // 同步站点单 lc_order 状态，避免商家侧已退款、站点侧仍 PAID
            if (so.getOrderNo() != null) {
                try {
                    siteOrderRepo.findByOrderNo(so.getOrderNo()).ifPresent(lo -> {
                        if (!"REFUNDED".equals(lo.getStatus())) {
                            lo.setStatus("REFUNDED");
                            siteOrderRepo.save(lo);
                        }
                    });
                } catch (Exception ignore) {
                    // 同步失败不阻断已收货退款
                }
            }
            settle = afterSaleSettlement.settle(rf, so, storeId);
        } else {
            r.put("message", "不支持的操作：" + action); return r;
        }
        rf.setUpdatedAt(LocalDateTime.now());
        refundRepo.save(rf);

        r.put("success", true);
        r.put("refundId", rf.getId());
        r.put("status", rf.getStatus());
        if (settle != null) {
            r.put("settle", settle);
            BigDecimal bal = (BigDecimal) settle.get("balanceRefund");
            BigDecimal cpn = (BigDecimal) settle.get("couponRestored");
            BigDecimal cash = (BigDecimal) settle.get("cashPending");
            StringBuilder sb = new StringBuilder();
            if (bal.compareTo(BigDecimal.ZERO) > 0) sb.append("余额已退 ").append(bal).append(" 元；");
            if (cpn.compareTo(BigDecimal.ZERO) > 0) sb.append("券已退回顾客账户；");
            if (cash.compareTo(BigDecimal.ZERO) > 0) {
                sb.append("还需原路退 ").append(cash).append(" 元（微信/现金部分请到收款渠道退）");
            } else if (sb.length() == 0) {
                sb.append("本单没有可退入系统的金额");
            }
            r.put("settleText", sb.toString());
        }
        r.put("message", "APPROVE".equals(action) ? "已通过审核"
                : "REJECT".equals(action) ? "已驳回" : "已确认收货");
        return r;
    }

    // =================================================================
    // 加工台
    // =================================================================

    /**
     * 分配加工人 / 工费
     * POST /merchant/api/app/processing/assign
     * {orderId, processorName, processorStaffId, processWage}
     */
    @PostMapping("/processing/assign")
    @Transactional
    @RequireAppRole(RequireAppRole.Level.OPERATOR)
    public Map<String, Object> assignProcessor(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        Long orderId = lng(body.get("orderId"));
        String processorName = str(body.get("processorName"));
        Long processorStaffId = lng(body.get("processorStaffId"));
        BigDecimal wage = dec(body.get("processWage"));
        // ★ 2026-10-21 修 P0：processing.html 推进加工状态时传的是 processingStatus，
        //   而本方法原来只认 processorName/processorStaffId/processWage —— 参数被静默忽略，
        //   接口仍返回 success:"已分配"，DB 里 processing_status 一个字没变，只有 updated_at 被刷新。
        //   实测：传 PROCESSING 后 processing_status 仍 PENDING、progress 仍 20，三端全不生效。
        //   现在补上状态推进分支，口径与后台 /merchant/processing/update-status 完全一致。
        String newProcessingStatus = str(body.get("processingStatus"));
        String prepPhotoUrl = str(body.get("prepPhotoUrl"));

        if (orderId == null) { r.put("message", "订单 ID 无效"); return r; }
        SpectacleOrder o = orderRepo.findById(orderId).orElse(null);
        if (o == null) { r.put("message", "订单不存在"); return r; }
        if (storeId != null && o.getStoreId() != null && !storeId.equals(o.getStoreId())) {
            r.put("message", "该订单不属于本店"); return r;
        }
        // 演示数据不能当加工人
        if (processorName.contains("Demo眼镜工厂")) {
            r.put("message", "「Demo眼镜工厂」是系统演示数据，不是真实加工方"); return r;
        }
        if (wage != null && wage.compareTo(BigDecimal.ZERO) < 0) {
            r.put("message", "工费不能是负数"); return r;
        }
        // ★ 状态值必须校验：写进未知枚举会变成渲染层孤儿值（界面上无徽章裸文本）
        if (!newProcessingStatus.isEmpty() && !PROCESSING_STATUS_PROGRESS.containsKey(newProcessingStatus)) {
            r.put("message", "未知的加工状态：" + newProcessingStatus
                    + "（可选：" + String.join("/", PROCESSING_STATUS_PROGRESS.keySet()) + "）");
            return r;
        }

        List<String> changed = new ArrayList<>();
        if (!processorName.isEmpty()) { o.setProcessorName(processorName); changed.add("加工人"); }
        if (processorStaffId != null) { o.setProcessorStaffId(processorStaffId); changed.add("加工人ID"); }
        if (wage != null) { o.setProcessWage(wage); changed.add("工费"); }

        // ---- 状态推进：与 MerchantProcessingController.PROCESSING_STATUS_PROGRESS 同口径 ----
        if (!newProcessingStatus.isEmpty()) {
            // ★ 2026-12-01 送厂必须落到一家具体的加工厂：
            //   加工厂端是按 proc_factory_id 拉单的，送厂不写这个字段 = 工厂看不到，
            //   单子卡在「已送厂」没人能接。
            // ★ 2026-12-01 二修：门店可能挂多家厂，派单时前端可带 procFactoryId 指定送哪家；
            //   不带就落到该店默认厂。指定的厂必须真的绑过本店，否则拦下。
            if ("SENT".equals(newProcessingStatus)) {
                // 备料实拍照：可选，只允许本服务 /ai/upload 返回的相对路径，防止任意 URL 注入
                if (!prepPhotoUrl.isEmpty()
                        && (!prepPhotoUrl.startsWith("/merchant/ai-files/")
                            || prepPhotoUrl.contains(".."))) {
                    r.put("message", "备料照片地址无效，请重新拍照上传");
                    return r;
                }
                Long wantFid = lng(body.get("procFactoryId"));
                if (o.getProcFactoryId() != null && wantFid != null
                        && !wantFid.equals(o.getProcFactoryId())) {
                    r.put("message", "这单已经送给别的加工厂了，要改派先在加工厂端退回");
                    return r;
                }
                Long fid = null;
                if (wantFid != null) {
                    try {
                        List<Long> ok = jdbc.queryForList(
                                "select proc_factory_id from lc_proc_factory_bind "
                                        + "where store_id = ? and proc_factory_id = ? and status = 'ACTIVE' limit 1",
                                Long.class, o.getStoreId(), wantFid);
                        if (!ok.isEmpty()) fid = wantFid;
                    } catch (Exception e) {
                        LOG.warn("[加工] 校验指定加工厂失败 orderId={} fid={}", o.getId(), wantFid, e);
                    }
                    if (fid == null) {
                        r.put("message", "这家加工厂没有绑定本店，不能把单送给它");
                        return r;
                    }
                } else if (o.getProcFactoryId() == null) {
                    try {
                        List<Long> ids = jdbc.queryForList(
                                "select proc_factory_id from lc_proc_factory_bind "
                                        + "where store_id = ? and status = 'ACTIVE' "
                                        + "order by is_default desc, id asc limit 1",
                                Long.class, o.getStoreId());
                        if (!ids.isEmpty()) fid = ids.get(0);
                    } catch (Exception e) {
                        LOG.warn("[加工] 查门店默认加工厂失败 orderId={} storeId={}", o.getId(), o.getStoreId(), e);
                    }
                    if (fid == null) {
                        r.put("message", "这家门店还没绑定加工厂，送厂后工厂端看不到这单，先在后台绑一家再来");
                        return r;
                    }
                }
                if (fid != null) {
                    o.setProcFactoryId(fid);
                    changed.add("送厂归属加工厂");
                }
                if (!prepPhotoUrl.isEmpty()) {
                    o.setPrepPhotoUrl(prepPhotoUrl);
                    changed.add("备料实拍照");
                }
            }
            o.setProcessingStatus(newProcessingStatus);
            o.setProcessingProgress(PROCESSING_STATUS_PROGRESS.getOrDefault(newProcessingStatus, 0));
            o.setProcessingNode(newProcessingStatus);
            if ("PROCESSING".equals(newProcessingStatus)) {
                o.setProcessingStartAt(LocalDateTime.now());
            }
            // 置 READY 时联动订单状态；口径与后台完全一致（PENDING 未收款故意不放行）
            if ("READY".equals(newProcessingStatus)) {
                o.setProcessingEndAt(LocalDateTime.now());
                String st = o.getStatus();
                if (st == null || "PROCESSING".equals(st)
                        || "PAID".equals(st) || "PENDING_PROCESS".equals(st)) {
                    o.setStatus("PENDING_DELIVERY");
                }
            }
            changed.add("加工状态→" + newProcessingStatus);
        }

        // ★ 什么都不改就报成功 = 假成功，必须拦下（本次 P0 的直接成因）
        if (changed.isEmpty()) {
            r.put("message", "没有需要更新的内容（processingStatus / processorName / processWage 至少传一个）");
            return r;
        }

        o.setUpdatedAt(LocalDateTime.now());
        orderRepo.save(o);

        r.put("success", true);
        r.put("orderId", o.getId());
        r.put("processingStatus", o.getProcessingStatus());
        r.put("processingProgress", o.getProcessingProgress());
        r.put("orderStatus", o.getStatus());
        r.put("changed", changed);
        r.put("message", "已更新：" + String.join("、", changed));
        return r;
    }

    /**
     * 标记外包 / 取消外包
     * POST /merchant/api/app/outsource
     * {orderId, outsourced, outsourcedTo, outsourceCost, outsourceReason}
     */
    @PostMapping("/outsource")
    @Transactional
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    public Map<String, Object> outsource(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        Long orderId = lng(body.get("orderId"));
        boolean outsourced = bool(body.get("outsourced"));
        String to = str(body.get("outsourcedTo"));
        BigDecimal cost = dec(body.get("outsourceCost"));
        String reason = str(body.get("outsourceReason"));

        if (orderId == null) { r.put("message", "订单 ID 无效"); return r; }
        SpectacleOrder o = orderRepo.findById(orderId).orElse(null);
        if (o == null) { r.put("message", "订单不存在"); return r; }
        if (storeId != null && o.getStoreId() != null && !storeId.equals(o.getStoreId())) {
            r.put("message", "该订单不属于本店"); return r;
        }
        if (outsourced) {
            if (to.isEmpty()) { r.put("message", "请填写外包方"); return r; }
            if (to.contains("Demo眼镜工厂")) {
                r.put("message", "「Demo眼镜工厂」是系统演示数据，不是真实外包方"); return r;
            }
            if (cost == null) { r.put("message", "请填写外包成本"); return r; }
            if (reason.isEmpty()) { r.put("message", "请填写外包原因"); return r; }
        }

        o.setOutsourced(outsourced);
        if (outsourced) {
            o.setOutsourcedTo(to);
            o.setOutsourceCost(cost);
            o.setOutsourceReason(reason);
        } else {
            o.setOutsourcedTo(null);
            o.setOutsourceCost(null);
            o.setOutsourceReason(null);
        }
        o.setUpdatedAt(LocalDateTime.now());
        orderRepo.save(o);

        r.put("success", true);
        r.put("message", outsourced ? "已标记为外包" : "已取消外包，改为本店加工");
        return r;
    }

    /**
     * 加工工位参数（磨边机编号 / 中心厚 / 边缘厚）
     * POST /merchant/api/app/processing/params
     * {orderId, machineNo, centerThickness, edgeThickness}
     */
    @PostMapping("/processing/params")
    @Transactional
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    public Map<String, Object> processParams(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        Long orderId = lng(body.get("orderId"));
        String machineNo = str(body.get("machineNo"));
        BigDecimal center = dec(body.get("centerThickness"));
        BigDecimal edge = dec(body.get("edgeThickness"));

        if (orderId == null) { r.put("message", "订单 ID 无效"); return r; }
        SpectacleOrder o = orderRepo.findById(orderId).orElse(null);
        if (o == null) { r.put("message", "订单不存在"); return r; }
        if (storeId != null && o.getStoreId() != null && !storeId.equals(o.getStoreId())) {
            r.put("message", "该订单不属于本店"); return r;
        }
        if (machineNo.isEmpty()) { r.put("message", "请填写磨边机编号"); return r; }
        if (center == null || center.compareTo(BigDecimal.ZERO) <= 0) {
            r.put("message", "中心厚必须大于 0"); return r;
        }
        if (edge == null || edge.compareTo(BigDecimal.ZERO) <= 0) {
            r.put("message", "边缘厚必须大于 0"); return r;
        }
        if (center.compareTo(edge) < 0) {
            r.put("message", "中心厚不能小于边缘厚"); return r;
        }

        o.setProcessMachineNo(machineNo);
        o.setProcessCenterThickness(center);
        o.setProcessEdgeThickness(edge);
        o.setUpdatedAt(LocalDateTime.now());
        orderRepo.save(o);

        r.put("success", true);
        r.put("message", "工位参数已记录");
        return r;
    }

    // =================================================================
    // 我的
    // =================================================================

    /**
     * 我的：身份 + 权限 + 业绩
     * GET /merchant/api/app/my
     */
    @GetMapping("/my")
    public Map<String, Object> my() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        Long storeId = MerchantAppContext.currentStoreId();
        Long staffId = MerchantAppContext.currentStaffId();

        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("staffId", staffId);
        profile.put("realName", MerchantAppContext.currentRealName());
        profile.put("role", MerchantAppContext.currentRole());
        profile.put("storeId", storeId);
        profile.put("guideProfileId", MerchantAppContext.currentGuideProfileId());

        // 门店编号 + 门店名（2026-12-01）
        // App「我的」头上原来拼的是员工主键「店长张（#1）」，那是 lc_store_staff.id，
        // 店员根本看不懂、还会跟门店编号混。要显示的是 lc_store.store_code（865 / 866）。
        if (storeId != null) {
            try {
                Map<String, Object> st = jdbc.queryForMap(
                        "SELECT store_code, store_name FROM lc_store WHERE id = ?", storeId);
                profile.put("storeCode", st.get("store_code"));
                profile.put("storeName", st.get("store_name"));
            } catch (Exception ignore) {
                // 门店表异常不拖垮「我的」页：不放键，前端退回原样
            }
        }
        r.put("profile", profile);

        // 权限（来自导购档案；没有档案就没有这些权限）
        Map<String, Object> perms = new LinkedHashMap<>();
        GuideProfile gp = MerchantAppContext.currentGuideProfileId() == null ? null
                : guideRepo.findById(MerchantAppContext.currentGuideProfileId()).orElse(null);
        perms.put("canChangePrice", gp != null && gp.isCanChangePrice());
        perms.put("canOperateDevice", gp != null && gp.isCanOperateDevice());
        perms.put("canViewInventory", gp != null && gp.isCanViewInventory());
        r.put("permissions", perms);

        // 业绩：只统计本人（导购档案 ID）的订单
        Map<String, Object> perf = new LinkedHashMap<>();
        if (storeId != null) {
            List<SpectacleOrder> mine = guideProfileIdOfCurrent() == null
                    ? new ArrayList<>()
                    : orderRepo.findByGuideIdOrderByCreatedAtDesc(guideProfileIdOfCurrent());
            BigDecimal sales = BigDecimal.ZERO;
            int monthOrders = 0;
            LocalDateTime monthStart = LocalDateTime.now().withDayOfMonth(1).withHour(0)
                    .withMinute(0).withSecond(0).withNano(0);
            for (SpectacleOrder o : mine) {
                if (o.getActualPayAmount() != null) sales = sales.add(o.getActualPayAmount());
                if (o.getCreatedAt() != null && o.getCreatedAt().isAfter(monthStart)) monthOrders++;
            }
            perf.put("monthOrders", monthOrders);
            perf.put("monthSales", sales);
            perf.put("totalOrders", mine.size());
            perf.put("avgTicket", mine.isEmpty() ? null
                    : sales.divide(BigDecimal.valueOf(mine.size()), 2, java.math.RoundingMode.HALF_UP));

            // 试戴转化：分母是**本人名下**的试戴记录数
            // （库里 105 条 guide_id 全 NULL，所以之前算不出来；现在有归属的才算得出）
            long tryonCount = 0;
            Long gpId = guideProfileIdOfCurrent();
            if (gpId != null) {
                tryonCount = tryonRepo.countByStoreIdAndGuideId(storeId, gpId);
            }
            perf.put("tryonCount", tryonCount);
            perf.put("tryonConversion", (tryonCount == 0 || mine.isEmpty()) ? null
                    : BigDecimal.valueOf(mine.size())
                        .multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(tryonCount), 1, java.math.RoundingMode.HALF_UP));

            // ---- 门店侧两项（2026-11-12，App 首页经营雷达第 5、6 格）----
            // 为什么放在 /my 而不是 board/stats：board/stats 整类限 MANAGER，而首页默认是
            // 导购在用（403），所以导购那两格一直只能显示「—」。这两项都不是金额，
            // 给门店口径不越权（金额类仍然只有店长能看）。
            //
            // ① 新增会员：lc_store_member 没有 guide_id 列，会员根本不归属到导购
            //    ⇒ 只能算「本店」口径，前端必须标「本店」，不能冒充本人业绩。
            //    生产实测（2026-11-12）：本店 25 人，今日 +2，本月 +8。
            try {
                Long mToday = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM lc_store_member WHERE store_id = ? AND created_at >= CURDATE()",
                        Long.class, storeId);
                Long mMonth = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM lc_store_member WHERE store_id = ? "
                                + "AND created_at >= DATE_FORMAT(CURDATE(), '%Y-%m-01')",
                        Long.class, storeId);
                perf.put("storeNewMembersToday", mToday == null ? 0L : mToday);
                perf.put("storeNewMembersMonth", mMonth == null ? 0L : mMonth);
            } catch (Exception ignore) {
                // 表/列异常不许拖垮整个「我的」页：不放键 ⇒ 前端显示「—」并注原因
            }

            // ② 内容生产：与 PC /board/stats 的「内容总量」同源同口径
            //    （store_id + deleted=0，见 MerchantBoardStatsController 的内容工厂段），
            //    否则同一个指标 App 一个数、PC 一个数，本项目踩过太多次口径分裂。
            //    生产实测（2026-11-12）：本店 11 条（另有 12 条已删除不计），待审 2。
            try {
                Long cTotal = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM lc_ai_content_pipeline WHERE store_id = ? "
                                + "AND (deleted = 0 OR deleted IS NULL)", Long.class, storeId);
                Long cPending = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM lc_ai_content_pipeline WHERE store_id = ? "
                                + "AND (deleted = 0 OR deleted IS NULL) AND status IN ('PENDING','REVIEW')",
                        Long.class, storeId);
                perf.put("storeContentTotal", cTotal == null ? 0L : cTotal);
                perf.put("storeContentPending", cPending == null ? 0L : cPending);
            } catch (Exception ignore) {
                // 同上：内容模块未开通时前端显示「—」
            }

            // ③ 本人服务顾客数（导购自己那一格用）。
            //    会员表没有导购列 ⇒ 拆不出「我拉来的会员」；但订单有 guide_id，
            //    所以按本人名下订单的手机号去重，得到「我服务过的顾客」。
            //    ★ 空串陷阱（2026-11-12 造数实测踩到）：lc_spectacle_order.consumer_phone
            //    的空值是**空字符串 ''**不是 NULL。只写 IS NOT NULL 时 COUNT(DISTINCT) 会把
            //    '' 当成一个顾客，李导购 10 单会被算成 5 人；加 <> '' 后才是真实的 4 人。
            //    另有 5 单手机号为空串，无法判断是不是同一个人，所以 4 是下限不是精确值。
            if (gpId != null) {
                Long cuTotal = jdbc.queryForObject(
                        "SELECT COUNT(DISTINCT consumer_phone) FROM lc_spectacle_order "
                                + "WHERE store_id = ? AND guide_id = ? "
                                + "AND consumer_phone IS NOT NULL AND consumer_phone <> ''",
                        Long.class, storeId, gpId);
                Long cuMonth = jdbc.queryForObject(
                        "SELECT COUNT(DISTINCT consumer_phone) FROM lc_spectacle_order "
                                + "WHERE store_id = ? AND guide_id = ? "
                                + "AND consumer_phone IS NOT NULL AND consumer_phone <> '' "
                                + "AND created_at >= DATE_FORMAT(CURDATE(), '%Y-%m-01')",
                        Long.class, storeId, gpId);
                perf.put("myCustomersTotal", cuTotal == null ? 0L : cuTotal);
                perf.put("myCustomersMonth", cuMonth == null ? 0L : cuMonth);
            }
        }
        r.put("performance", perf);
        return r;
    }

    // =================================================================
    // 内部工具
    // =================================================================

    /**
     * 后台真实存在的售后类型。
     * 2026-11-24 业务口径：不再提供「仅退款（ONLY_REFUND）」——退款一律走退货，退货运费由顾客承担。
     * 历史单里已经存在的 ONLY_REFUND 只用于展示，不允许再作为新的审核结果提交。
     */
    private static final List<String> ALLOWED_AFTER_SALE = List.of(
            "RETURN_REFUND", "REMAKE", "REPAIR", "LENS_CHANGE", "CARE");
    /** 处理方向：只留退货/换货，「退款（不退货）」随仅退款一起下线 */
    private static final List<String> ALLOWED_REFUND_TYPE = List.of("RETURN", "EXCHANGE");

    /**
     * 绑定试戴记录到导购。
     * 显式传了 tryonRecordId → 只绑这一条；没传 → 认领本店最近一条未归属记录。
     */
    private void bindTryonRecord(SpectacleOrder order, Long storeId, Long tryonRecordId) {
        try {
            Long guideId = currentGuideId();
            if (guideId == null) return;  // 不是导购身份，不绑（店长开单不该抢导购业绩）
            TryonRecord target = null;
            if (tryonRecordId != null) {
                target = tryonRepo.findById(tryonRecordId).orElse(null);
                if (target == null) return;
                if (storeId != null && target.getStoreId() != null
                        && !storeId.equals(target.getStoreId())) return;
                if (target.getGuideId() != null && !guideId.equals(target.getGuideId())) return;
            } else {
                List<TryonRecord> unassigned =
                        tryonRepo.findUnassignedByStoreId(storeId, org.springframework.data.domain.PageRequest.of(0, 1));
                if (!unassigned.isEmpty()) target = unassigned.get(0);
            }
            if (target == null) return;
            target.setGuideId(guideId);
            tryonRepo.save(target);
            if (order != null) {
                order.setTryonRecordId(target.getId());
                orderRepo.save(order);
            }
        } catch (Exception e) {
            System.out.println("[AppOrder] 试戴记录绑定失败（不影响开单）: " + e.getMessage());
        }
    }

    /** 当前登录人的导购档案 ID（不是导购则 null） */
    private Long currentGuideId() {
        Long staffId = MerchantAppContext.currentStaffId();
        if (staffId == null) return null;
        return guideRepo.findByStaffId(staffId).map(GuideProfile::getId).orElse(null);
    }

    private Long guideProfileIdOfCurrent() {
        return currentGuideId();
    }

    private String currentStaffName() {
        return MerchantAppContext.currentRealName();
    }

    private String genOrderNo() {
        return "GO" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object o) {
        return (Map<String, Object>) o;
    }

    private String str(Object v) {
        return v == null ? "" : v.toString().trim();
    }

    private BigDecimal dec(Object v) {
        if (v == null) return null;
        String s = v.toString().trim();
        if (s.isEmpty()) return null;
        try {
            return new BigDecimal(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Long lng(Object v) {
        if (v == null) return null;
        String s = v.toString().trim();
        if (s.isEmpty()) return null;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Integer intAxis(Object v) {
        if (v == null) return null;
        String s = v.toString().trim();
        if (s.isEmpty()) return null;
        try {
            int i = (int) Math.round(Double.parseDouble(s));
            return (i >= 0 && i <= 180) ? i : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private boolean bool(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean) return (Boolean) v;
        String s = v.toString().trim();
        return "1".equals(s) || "true".equalsIgnoreCase(s);
    }

    // =================================================================
    // 修改自己的密码（2026-10-19 新增）
    //
    // ★ 为什么必须有这个接口：
    //   登录接口在 mustChangePassword=true 时返回该标志（2026-10-13 加的安全规则），
    //   App 前端据此提示「首次登录需要修改密码，请先到门店后台改好再来」——
    //   但 **App 里根本没有改密码的页面，也没有可调的接口**。
    //   结果就是：店长在后台重置了某个员工的密码 → 员工在 App 登录被挡 →
    //   按提示要去"门店后台"改，可店员手上只有手机，这条路走不通。
    //   死胡同。这个接口 + 前端页面把这条路补上。
    //
    // 口径：
    //   · 必须验**旧密码** —— 防止拿到别人手机/已登录 session 就直接改密码
    //   · 必须传当前登录的那个 staff，不能指定别人的 id（越权）
    //   · 新密码长度下限 6，与后台规则一致
    //   · 改完把 mustChangePassword 置 false，否则下次登录又被拦
    // =================================================================

    private final BCryptPasswordEncoder appPasswordEncoder = new BCryptPasswordEncoder();

    @PostMapping("/password")
    @Transactional
    public Map<String, Object> changePassword(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);

        Long staffId = MerchantAppContext.currentStaffId();
        if (staffId == null) {
            r.put("message", "未登录，请重新登录");
            return r;
        }
        StoreStaff staff = staffRepo.findById(staffId).orElse(null);
        if (staff == null) {
            r.put("message", "账号不存在");
            return r;
        }

        String oldPwd = str(body.get("oldPassword"));
        String newPwd = str(body.get("newPassword"));
        String confirm = str(body.get("confirmPassword"));

        if (oldPwd.isEmpty()) {
            r.put("message", "请输入当前密码");
            return r;
        }
        if (!appPasswordEncoder.matches(oldPwd, staff.getPassword())) {
            r.put("message", "当前密码不正确");
            return r;
        }
        if (newPwd.isEmpty()) {
            r.put("message", "请输入新密码");
            return r;
        }
        if (newPwd.length() < 6) {
            r.put("message", "新密码至少 6 位");
            return r;
        }
        if (!newPwd.equals(confirm)) {
            r.put("message", "两次输入的新密码不一致");
            return r;
        }
        if (newPwd.equals(oldPwd)) {
            r.put("message", "新密码不能与当前密码相同");
            return r;
        }

        staff.setPassword(appPasswordEncoder.encode(newPwd));
        // 改完就解除"首次登录必须改密"标记，否则下次登录又被挡在门外
        staff.setMustChangePassword(false);
        staffRepo.save(staff);

        r.put("success", true);
        r.put("message", "密码已修改");
        return r;
    }

    // =================================================================
    // 扫码盘点（2026-11-09 新增，第 2 批第 1 屏 s-scan 的真数据来源）
    // =================================================================

    /**
     * 扫码 / 手输条码建盘点单。
     *
     * <p>POST /merchant/api/app/stocktake
     * <p>body: {@code {stocktakeType:"FULL"|"RANDOM", items:[{productId, actualQty}], notes}}
     *
     * <p><b>只建 DRAFT，不动 product.stock</b>：与 PC 端 {@code MerchantStocktakeController}
     * 是同一条链路 —— PC 的 /save 也只建 DRAFT，改账面数发生在 /complete。
     * App 若直接改库存，就等于绕过了「提交 → 复核 → 完成」这道闸，事后也没人能复核。
     *
     * <p><b>账面数一律以库为准</b>：items 里的 systemQty / diff 即使传了也忽略，
     * 由后端从 {@code merchant_product.stock} 重取后计算。账面数是算差异和事后追责的依据，
     * 不能由前端决定。
     *
     * <p><b>权限 OPERATOR 及以上（不含 GUIDE）</b>：盘点会改变账面数，导购做的是销售不是盘库。
     */
    @RequireAppRole(RequireAppRole.Level.OPERATOR)
    @PostMapping("/stocktake")
    @Transactional
    public Map<String, Object> createStocktake(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);

        Long storeId = MerchantAppContext.currentStoreId();
        Long staffId = MerchantAppContext.currentStaffId();
        if (storeId == null || staffId == null) {
            r.put("message", "登录已失效，请重新登录");
            return r;
        }

        Object rawItems = body.get("items");
        if (!(rawItems instanceof List) || ((List<?>) rawItems).isEmpty()) {
            r.put("message", "还没有扫到商品，无法提交");
            return r;
        }

        String type = str(body.get("stocktakeType")).toUpperCase();
        if (!"FULL".equals(type) && !"RANDOM".equals(type)) type = "RANDOM";

        List<Map<String, Object>> rows = new ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        int diffTotal = 0;
        for (Object o : (List<?>) rawItems) {
            if (!(o instanceof Map)) continue;
            Map<?, ?> m = (Map<?, ?>) o;
            Long pid = lng(m.get("productId"));
            if (pid == null) continue;
            if (!seen.add(pid)) {
                r.put("message", "同一商品扫了两次（productId=" + pid + "），请合并成一行再提交");
                return r;
            }
            MerchantProduct p = productRepo.findById(pid).orElse(null);
            if (p == null) {
                r.put("message", "商品不存在或已删除（productId=" + pid + "）");
                return r;
            }
            Long actualRaw = lng(m.get("actualQty"));
            if (actualRaw == null || actualRaw < 0) {
                r.put("message", "「" + (p.getName() == null ? pid : p.getName()) + "」的实盘数不合法");
                return r;
            }
            int sys = p.getStock() == null ? 0 : p.getStock();
            int actual = actualRaw.intValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("productId", pid);
            row.put("name", p.getName());
            row.put("barcode", p.getBarcode());
            row.put("productNo", p.getProductNo());
            row.put("systemQty", sys);
            row.put("actualQty", actual);
            row.put("diff", actual - sys);
            rows.add(row);
            diffTotal += actual - sys;
        }
        if (rows.isEmpty()) {
            r.put("message", "没有有效的商品行");
            return r;
        }

        Stocktake s = new Stocktake();
        s.setStoreId(storeId);
        s.setStocktakeType(type);
        s.setStatus("DRAFT");
        s.setStaffId(staffId);
        s.setStaffName(currentStaffName());
        // 单号：PC 端是 "STK" + 毫秒时间戳；这里用「秒 + 4 位随机」，
        // 避免同一秒同店两人同时提交撞号。前缀 STK 保持一致，PC 盘点列表按前缀显示/搜索不受影响。
        s.setStocktakeNo("STK" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10000)));
        try {
            s.setItems(objectMapper.writeValueAsString(rows));
        } catch (Exception e) {
            r.put("message", "明细序列化失败：" + e.getMessage());
            return r;
        }
        s.setNotes(str(body.get("notes")));
        stocktakeRepo.save(s);

        r.put("success", true);
        r.put("id", s.getId());
        r.put("stocktakeNo", s.getStocktakeNo());
        r.put("status", s.getStatus());
        r.put("itemCount", rows.size());
        r.put("diffTotal", diffTotal);
        r.put("message", "盘点单已提交：" + s.getStocktakeNo()
                + "（草稿，到「进销存 · 盘点」点完成盘点才改账面数）");
        return r;
    }

    /**
     * 完成盘点（DRAFT → COMPLETED，按实盘数覆盖账面库存）
     * POST /merchant/api/app/inventory/stocktake/{id}/complete
     *
     * <p><b>为什么加（2026-11-15，P1）</b>：App 能扫码盘点建单，但建完只能停在 DRAFT
     * （真机建过 {@code STK202611151347190130}），改账面数还得回电脑端。店里一个人
     * 拿手机盘一圈，最后还要再坐到电脑前点一次，等于半件事。
     *
     * <p><b>与 PC 对齐</b>（{@code MerchantStocktakeController#complete}）：把 {@code items}
     * 里每行的 {@code actualQty} 直接覆盖到 {@code merchant_product.stock}（盘点是绝对值，
     * 不是加减），然后 status=COMPLETED、completedAt。
     *
     * <p><b>比 PC 多一道</b>：PC 那版把「解析 items → 改库存」整段包在 try 里、catch 只写注释
     * 不报错，items 解析失败时会出现「状态已 COMPLETED 但库存一点没改」的静默不一致。
     * 这里先解析、先算完差量再动库存；任何一行不合法就整单拒绝，状态不变。
     *
     * <p><b>只允许 DRAFT 进入</b>：已 COMPLETED 的单再点一次会把当时的实盘数又盖一遍，
     * 若这期间卖过货，账面会被拉回旧值 —— 这是最危险的一种「重复提交」。
     */
    @PostMapping("/inventory/stocktake/{id}/complete")
    @Transactional
    @RequireAppRole(RequireAppRole.Level.OPERATOR)
    public Map<String, Object> completeStocktake(@PathVariable Long id,
                                                 @RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        Stocktake s = stocktakeRepo.findById(id).orElse(null);
        if (s == null) { r.put("message", "盘点单不存在"); return r; }
        if (storeId != null && s.getStoreId() != null && !storeId.equals(s.getStoreId())) {
            r.put("message", "该盘点单不属于本店"); return r;
        }
        if (!"DRAFT".equals(s.getStatus())) {
            r.put("message", "该盘点单当前状态是 " + (s.getStatus() == null ? "空" : s.getStatus())
                    + "，只有草稿才能完成（已完成的重盘请新建一张）");
            return r;
        }

        // ---- 第一步：解析实盘数，算差量（不动库存）----
        List<Map<String, Object>> rows;
        try {
            rows = objectMapper.readValue(s.getItems(),
                    objectMapper.getTypeFactory().constructCollectionType(List.class, Map.class));
        } catch (Exception e) {
            r.put("message", "盘点明细解析失败，账面数未变动：" + e.getMessage());
            return r;
        }
        if (rows == null || rows.isEmpty()) {
            r.put("message", "盘点明细为空，账面数未变动");
            return r;
        }
        List<Object[]> plan = new ArrayList<>();        // {MerchantProduct, actualQty, diff}
        int diffTotal = 0;
        for (Map<String, Object> item : rows) {
            Object pidObj = item.get("productId");
            if (pidObj == null) continue;               // 只扫了条码没匹配到商品的行走这里，跳过
            Long pid;
            try {
                pid = Long.valueOf(pidObj.toString());
            } catch (NumberFormatException nfe) {
                r.put("message", "盘点明细里的商品 ID 不是数字（" + pidObj + "），账面数未变动");
                return r;
            }
            int actual;
            try {
                Object a = item.get("actualQty");
                actual = a == null ? 0 : Integer.parseInt(a.toString());
            } catch (NumberFormatException nfe) {
                r.put("message", "盘点明细里的实盘数不是整数（商品 " + pid + "），账面数未变动");
                return r;
            }
            if (actual < 0) {
                r.put("message", "实盘数不能是负数（商品 " + pid + "），账面数未变动");
                return r;
            }
            MerchantProduct p = productRepo.findById(pid).orElse(null);
            if (p == null) {
                r.put("message", "商品 " + pid + " 不存在（可能已删除），账面数未变动");
                return r;
            }
            /* 同上：MerchantProduct 没有 storeId，商品级归属无从校验，只校验盘点单归属 */
            int cur = p.getStock() == null ? 0 : p.getStock();
            plan.add(new Object[]{p, actual, actual - cur});
            diffTotal += (actual - cur);
        }
        if (plan.isEmpty()) {
            r.put("message", "盘点明细里没有可核对的商品，账面数未变动");
            return r;
        }

        // ---- 第二步：按实盘数覆盖库存 + 置完成（同事务）----
        for (Object[] pair : plan) {
            MerchantProduct p = (MerchantProduct) pair[0];
            p.setStock((Integer) pair[1]);
            productRepo.save(p);
        }
        s.setStatus("COMPLETED");
        s.setCompletedAt(LocalDateTime.now());
        String notes = body == null ? "" : str(body.get("notes"));
        if (!notes.isEmpty()) {
            s.setNotes((s.getNotes() == null ? "" : s.getNotes() + " ") + notes);
        }
        stocktakeRepo.save(s);

        r.put("success", true);
        r.put("id", s.getId());
        r.put("stocktakeNo", s.getStocktakeNo());
        r.put("status", s.getStatus());
        r.put("itemCount", plan.size());
        r.put("diffTotal", diffTotal);
        r.put("message", "盘点已完成：" + plan.size() + " 个商品账面数已按实盘调整"
                + (diffTotal == 0 ? "（账实一致）" : "（差异合计 " + (diffTotal > 0 ? "+" : "") + diffTotal + " 件）"));
        return r;
    }

    // =================================================================
    // 进销存建单 / 文本草稿 / 价格专区（2026-11-09 第 2 批最后 3 屏）
    //
    // 沿用全类三条铁律：
    //   · 先全量校验，一个字段都不碰实体 —— @Transactional 只对抛出的异常回滚，
    //     return 是正常提交路径；先改后校验会造成「半落库」。
    //   · storeId / staffId 只从 MerchantAppContext（HMAC token）取，绝不信任前端 storeId。
    //   · 落库复用 PC 端实体与字段，状态机逐项对齐 MerchantInboundController /save、
    //     MerchantOutboundController /save、MerchantStocktakeController /save：
    //     入库 PENDING（确认上架才入账）、出库 PENDING、盘点 DRAFT，不自造状态字符串，
    //     本类不改 product.stock。
    // =================================================================

    /** 价格专区能力说明：每个 price-zones 响应都带，前端要如实展示，别让门店以为能挂商品。 */
    private static final String PRICE_ZONE_SCOPE_NOTE =
            "专区目前只存名称与排序，尚未与商品关联；小程序侧专区页未接入";

    /**
     * 单据行的「数量后缀」。只认显式的「名称 + 数量」，不做语义猜测、不调大模型。
     * 顺序即优先级：先认 * / × / x 等显式分隔符，再认空格分隔，最后才认紧贴的尾数。
     */
    private static final String QTY_UNIT_SUFFIX =
            "(?:\\s*(?:件|副|片|盒|个|支|箱|条|台|付|只|套|瓶|块))?\\s*";
    private static final Pattern[] DOC_LINE_QTY_PATTERNS = new Pattern[] {
            Pattern.compile("^(.+?)\\s*[*×]\\s*(\\d{1,5})" + QTY_UNIT_SUFFIX + "$"),        // 名称*3 / 名称×3
            Pattern.compile("^(.+?)\\s+[xX]\\s*(\\d{1,5})" + QTY_UNIT_SUFFIX + "$"),        // 名称 x3 / 名称 X 3
            Pattern.compile("^(.+?)\\s+(\\d{1,5})" + QTY_UNIT_SUFFIX + "$"),               // 名称 3 / 名称 3 件
            Pattern.compile("^(.+?)\\s*[:：,，、]\\s*(\\d{1,5})" + QTY_UNIT_SUFFIX + "$"),  // 名称:3 / 名称，3
            Pattern.compile("^(.+?\\D)(\\d{1,5})" + QTY_UNIT_SUFFIX + "$")                 // 名称3（名称里可含数字）
    };

    /**
     * App 建入库单（PENDING，不入账）。
     *
     * <p>POST /merchant/api/app/inventory/inbound
     * <p>body: {@code {supplierName, remark, items:[{productId, qty, unitPrice}]}}
     *
     * <p><b>与 PC 的对齐</b>（{@code MerchantInboundController#save}）：orderNo 前缀 RK、
     * supplierName、createdBy(=purchaser)、inboundType 默认 PURCHASE、status=PENDING、
     * itemsJson、remark、createdAt 全部落 {@code lc_inbound_order}。
     * PC 的 {@code /complete/{id}} 才解析 itemsJson 累加 {@code product.stock} 并把状态改成
     * APPROVED —— 所以此处<b>绝不动库存</b>，否则等于「建单即入账」，没有二次确认这一步。
     * （2026-11-15 起 App 自己也有 /inventory/inbound/{id}/confirm 承接这一步，
     *  仍然是「先建单、再确认」，只是确认不必回电脑端。）
     *
     * <p>itemsJson 里同时写 {@code id/productId}、{@code qty/quantity}、
     * {@code unitPrice/price} 三套键：只读列表 {@code GET /inventory/orders} 的
     * {@code itemsSummary} 读 {@code name + id}，PC 的 {@code /complete} 读
     * {@code productId + qty + price}。同一个 JSON 同时喂两端，避免同一张单显示两套数。
     */
    @PostMapping("/inventory/inbound")
    @Transactional
    public Map<String, Object> createInbound(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);

        Long storeId = MerchantAppContext.currentStoreId();
        Long staffId = MerchantAppContext.currentStaffId();
        if (storeId == null || staffId == null) {
            r.put("message", "登录已失效，请重新登录");
            return r;
        }

        // 单头口径与电脑端 MerchantInboundController#save 逐项对齐（2027-01-02）
        // strict=true 仅由 App「新建入库单」表单传：采购供应商必填、进价不得空；
        // s-aierp 文本解析建单沿用旧宽松口径，避免解析不出进价时整单失败。
        boolean strict = Boolean.TRUE.equals(body.get("strict"));
        String type = str(body.get("inboundType"));
        if (type.isEmpty()) type = "PURCHASE";
        if (!"PURCHASE".equals(type) && !"TRANSFER".equals(type)
                && !"RETURN".equals(type) && !"STOCKTAKE_PROFIT".equals(type)) {
            r.put("message", "入库方式无效：" + type);
            return r;
        }
        String supplier = str(body.get("supplierName"));
        if (strict && "PURCHASE".equals(type) && supplier.isEmpty()) {
            r.put("message", "采购入库必须填写供应商");
            return r;
        }
        String purchaser = str(body.get("purchaser"));

        List<Map<String, Object>> items = itemRows(body.get("items"));
        if (items == null || items.isEmpty()) {
            r.put("message", "请至少添加一行入库商品");
            return r;
        }

        Long factoryId = storeFactoryId(storeId);
        List<Map<String, Object>> rows = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        int totalQty = 0;
        BigDecimal totalAmount = BigDecimal.ZERO;
        String[] err = new String[1];

        // 第一步：全量校验，一个实体都不碰
        for (int i = 0; i < items.size(); i++) {
            Map<String, Object> item = items.get(i);
            int lineNo = i + 1;
            Long pid = longVal(item.get("productId"));
            if (pid == null) {
                r.put("message", "第 " + lineNo + " 行缺少商品，请重新选择");
                return r;
            }
            if (!seen.add(pid)) {
                r.put("message", "同一商品（productId=" + pid + "）填了多行，请合并成一行再提交");
                return r;
            }
            MerchantProduct p = storeProduct(pid, factoryId, err);
            if (p == null) {
                r.put("message", "第 " + lineNo + " 行：" + err[0]);
                return r;
            }
            Long qtyRaw = longVal(item.get("qty"));
            if (qtyRaw == null || qtyRaw <= 0 || qtyRaw > Integer.MAX_VALUE) {
                r.put("message", "「" + p.getName() + "」的入库数量必须大于 0 的整数");
                return r;
            }
            int qty = qtyRaw.intValue();
            BigDecimal unitPrice = dec(item.get("unitPrice"));
            if (unitPrice == null && !strict) unitPrice = BigDecimal.ZERO;  // 文本解析建单兼容旧口径
            // 与 PC parseItems 同一口径：进价默认取门店可见结算价，未维护必须手填，不允许空/负数当 0 入账
            if (unitPrice == null || unitPrice.signum() < 0) {
                r.put("message", "「" + p.getName() + "」未维护进价，请手填进价");
                return r;
            }
            unitPrice = unitPrice.setScale(2, BigDecimal.ROUND_HALF_UP);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", pid);
            row.put("productId", pid);
            row.put("name", p.getName());
            row.put("productCode", p.getProductCode() == null ? "" : p.getProductCode());
            row.put("barcode", p.getBarcode());
            row.put("productNo", p.getProductNo());
            row.put("image", p.getMainImage() == null ? "" : p.getMainImage());
            row.put("qty", qty);
            row.put("quantity", qty);
            row.put("unitPrice", unitPrice);
            row.put("price", unitPrice);
            rows.add(row);
            totalQty += qty;
            totalAmount = totalAmount.add(unitPrice.multiply(BigDecimal.valueOf(qty)));
        }

        String itemsJson;
        try {
            itemsJson = objectMapper.writeValueAsString(rows);
        } catch (Exception e) {
            r.put("message", "明细序列化失败：" + e.getMessage());
            return r;
        }

        String warehouseType = "STORE";
        Long warehouseId = storeId;
        String warehouseName = "本门店仓";
        if (storeRepo != null) {
            Store st = storeRepo.findById(storeId).orElse(null);
            if (st != null && st.getStoreName() != null && !st.getStoreName().trim().isEmpty()) {
                warehouseName = st.getStoreName().trim();
            }
        }

        // 10 秒内同门店、同仓库、同供应商、同明细的待审核单复用，防止双击产生两张单（PC 同口径）
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime threshold = now.minusSeconds(10);
        for (InboundOrder old : inboundRepo.findByStoreIdOrderByCreatedAtDesc(storeId)) {
            if (!"PENDING".equals(old.getStatus())) continue;
            if (!java.util.Objects.equals(old.getWarehouseId(), warehouseId)
                    || !java.util.Objects.equals(old.getWarehouseType(), warehouseType)
                    || !supplier.equals(old.getSupplierName() == null ? "" : old.getSupplierName().trim())
                    || !itemsJson.equals(old.getItemsJson())) continue;
            if (old.getCreatedAt() == null || !old.getCreatedAt().isAfter(threshold)) break;
            r.put("success", true);
            r.put("id", old.getId());
            r.put("orderNo", old.getOrderNo());
            r.put("status", old.getStatus());
            r.put("message", "已存在相同入库单 " + old.getOrderNo() + "，未重复创建");
            return r;
        }

        // 第二步：落库（PC /save 的字段逐项对齐）
        InboundOrder o = new InboundOrder();
        o.setStoreId(storeId);
        o.setOrderNo(genInventoryNo("RK"));
        o.setSupplierName(supplier.isEmpty() ? null : supplier);
        o.setCreatedBy(purchaser.isEmpty() ? currentStaffName() : purchaser);
        o.setInboundType(type);
        o.setWarehouseType(warehouseType);
        o.setWarehouseId(warehouseId);
        o.setWarehouseName(warehouseName);
        o.setStatus("PENDING");
        o.setItemsJson(itemsJson);
        o.setRemark(str(body.get("remark")));
        // PC /save 建单时不写 total_qty/total_amount，要到 /complete 才算；这里按同一条
        // price×qty 公式预填，让只读列表能显示真实件数/成本，/complete 会按 itemsJson 重算覆盖。
        o.setTotalQty(totalQty);
        o.setTotalAmount(totalAmount);
        o.setCreatedAt(now);
        inboundRepo.save(o);

        r.put("success", true);
        r.put("id", o.getId());
        r.put("orderNo", o.getOrderNo());
        r.put("status", o.getStatus());
        r.put("message", "入库单已创建，待确认入库");
        return r;
    }

    /**
     * 确认入库（PENDING → APPROVED，同时把库存加上去）
     * POST /merchant/api/app/inventory/inbound/{id}/confirm
     *
     * <p><b>为什么加（2026-11-15，P1）</b>：App 能建入库单，但建完只能停在 PENDING，
     * 真要动账面库存必须回电脑端 —— 真机上建过 {@code RK202611151351095731}（15 件），
     * 手机上再点也没有下一步。
     *
     * <p><b>与 PC 对齐</b>（{@code MerchantInboundController#complete}）：按 itemsJson 逐行
     * 累加 {@code merchant_product.stock}，然后 status=APPROVED、算 totalQty/totalAmount、
     * 记 approvedBy/approvedAt。允许的入口状态只有 PENDING。
     *
     * <p><b>比 PC 多一道</b>：先解析完 itemsJson 再改库存。PC 那版是「边解析边加」，
     * 中途抛异常会留下「部分商品加了库存、单据还是 PENDING」的中间态；这里解析失败直接
     * 报错不动任何库存。
     *
     * <p><b>单价口径</b>：文本解析建的单只有数量、没有成本，totalAmount 会是 0.00。
     * 这是真实数据（不是 bug），页面上写清楚，别让财务拿它当采购成本。
     */
    @PostMapping("/inventory/inbound/{id}/confirm")
    @Transactional
    @RequireAppRole(RequireAppRole.Level.OPERATOR)
    public Map<String, Object> confirmInbound(@PathVariable Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        Long storeId = MerchantAppContext.currentStoreId();
        InboundOrder o = inboundRepo.findById(id).orElse(null);
        if (o == null) { r.put("message", "入库单不存在"); return r; }
        if (storeId != null && o.getStoreId() != null && !storeId.equals(o.getStoreId())) {
            r.put("message", "该入库单不属于本店"); return r;
        }
        if (!"PENDING".equals(o.getStatus())) {
            r.put("message", "该入库单当前状态是 " + (o.getStatus() == null ? "空" : o.getStatus())
                    + "，只有待确认的单才能上架");
            return r;
        }

        // ---- 第一步：先算清楚要加多少（不动任何实体）----
        List<Map<String, Object>> rows;
        try {
            rows = objectMapper.readValue(o.getItemsJson(),
                    objectMapper.getTypeFactory().constructCollectionType(List.class, Map.class));
        } catch (Exception e) {
            r.put("message", "入库明细解析失败，库存未变动：" + e.getMessage());
            return r;
        }
        if (rows == null || rows.isEmpty()) {
            r.put("message", "入库明细为空，库存未变动");
            return r;
        }
        List<Object[]> plan = new ArrayList<>();   // {MerchantProduct, qty}
        int totalQty = 0;
        BigDecimal totalAmount = BigDecimal.ZERO;
        for (Map<String, Object> item : rows) {
            Object pidObj = item.get("productId") != null ? item.get("productId") : item.get("id");
            if (pidObj == null) continue;
            Long pid;
            try {
                pid = Long.valueOf(pidObj.toString());
            } catch (NumberFormatException nfe) {
                r.put("message", "入库明细里的商品 ID 不是数字（" + pidObj + "），库存未变动");
                return r;
            }
            int qty;
            try {
                Object q = item.get("qty") != null ? item.get("qty") : item.get("quantity");
                qty = q == null ? 0 : Integer.parseInt(q.toString());
            } catch (NumberFormatException nfe) {
                r.put("message", "入库明细里的数量不是整数（商品 " + pid + "），库存未变动");
                return r;
            }
            if (qty <= 0) continue;
            MerchantProduct p = productRepo.findById(pid).orElse(null);
            if (p == null) {
                // 商品被删了还照加，等于给一个不存在的 SKU 记账
                r.put("message", "商品 " + pid + " 不存在，库存未变动（删掉这行再试）");
                return r;
            }
            /* 商品没有 storeId 字段（MerchantProduct 是总部级 SKU，门店二级库存另在
               StoreProduct 汇总），所以这里做不了商品级归属校验 —— 与电脑端
               MerchantInboundController#complete 的做法一致，只校验单据归属。 */
            BigDecimal price = BigDecimal.ZERO;
            Object pr = item.get("price") != null ? item.get("price") : item.get("unitPrice");
            if (pr != null) {
                try { price = new BigDecimal(pr.toString()); } catch (Exception ignore) { /* 没成本就按 0 */ }
            }
            plan.add(new Object[]{p, qty});
            totalQty += qty;
            totalAmount = totalAmount.add(price.multiply(BigDecimal.valueOf(qty)));
        }
        if (plan.isEmpty()) {
            r.put("message", "入库明细里没有有效数量，库存未变动");
            return r;
        }

        // ---- 第二步：落库存 + 置状态（同一个事务，任一失败一起回滚）----
        for (Object[] pair : plan) {
            MerchantProduct p = (MerchantProduct) pair[0];
            int qty = (Integer) pair[1];
            int cur = p.getStock() == null ? 0 : p.getStock();
            p.setStock(cur + qty);
            productRepo.save(p);
        }
        o.setStatus("APPROVED");
        o.setTotalQty(totalQty);
        o.setTotalAmount(totalAmount);
        o.setApprovedBy(currentStaffName());
        o.setApprovedAt(LocalDateTime.now());
        o.setUpdatedAt(LocalDateTime.now());
        inboundRepo.save(o);

        r.put("success", true);
        r.put("id", o.getId());
        r.put("orderNo", o.getOrderNo());
        r.put("status", o.getStatus());
        r.put("totalQty", totalQty);
        r.put("totalAmount", totalAmount);
        r.put("message", "已上架，库存 +" + totalQty + " 件"
                + (totalAmount.compareTo(BigDecimal.ZERO) == 0 ? "（本单没有成本价，金额记 0）" : ""));
        return r;
    }

    /**
     * App 建出库单（PENDING，不改库存）。
     *
     * <p>POST /merchant/api/app/inventory/outbound
     * <p>body: {@code {outboundType, relatedOrderNo, remark, items:[{productId, qty}]}}
     *
     * <p><b>与 PC 的对齐</b>（{@code MerchantOutboundController#save}）：orderNo 前缀 CK、
     * outboundType 默认 SALE、createdBy(=recipient)、status=PENDING、itemsJson、remark、
     * totalQty/totalAmount、createdAt 全部落 {@code lc_outbound_order}。
     *
     * <p><b>出库必须绑单据</b>：{@code GET /inventory/orders} 的注释明确写着
     * 「加工领用绑订单号，报损绑报损单，没绑就是数据问题，如实露出」；预览稿同样写
     * 「出库不许空挂…空挂后端会拒」。所以这里强制 relatedOrderNo 非空，并落到
     * {@code lc_outbound_order.related_order_no}，让只读列表的 party 列有值可追溯。
     * 注意：PC 的 {@code /save} 表单根本没有 relatedOrderNo 入参、也没做这层校验，
     * 这是 App 侧按既定业务口径补的闸（详见交付说明）；ID / 门店一律不取前端值。
     *
     * <p>App 契约的 items 只有 productId/qty，没有单价，所以成本金额按 PC /save 的
     * 同一公式（price 缺省 0）得 0；不用零售价或成本价倒推，避免凭空造金额。
     */
    @PostMapping("/inventory/outbound")
    @Transactional
    public Map<String, Object> createOutbound(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);

        Long storeId = MerchantAppContext.currentStoreId();
        Long staffId = MerchantAppContext.currentStaffId();
        if (storeId == null || staffId == null) {
            r.put("message", "登录已失效，请重新登录");
            return r;
        }

        String relatedOrderNo = str(body.get("relatedOrderNo"));
        if (relatedOrderNo.isEmpty()) {
            r.put("message", "出库必须绑定关联单据：加工领用填订单号、报损填报损单号，请填写后再提交");
            return r;
        }
        if (relatedOrderNo.length() > 50) {
            r.put("message", "关联单据号最多 50 个字");
            return r;
        }
        String outboundType = str(body.get("outboundType"));
        if (outboundType.isEmpty()) outboundType = "SALE";   // PC /save 的默认值

        List<Map<String, Object>> items = itemRows(body.get("items"));
        if (items == null || items.isEmpty()) {
            r.put("message", "请至少添加一行出库商品");
            return r;
        }

        Long factoryId = storeFactoryId(storeId);
        List<Map<String, Object>> rows = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        int totalQty = 0;
        String[] err = new String[1];

        for (int i = 0; i < items.size(); i++) {
            Map<String, Object> item = items.get(i);
            int lineNo = i + 1;
            Long pid = longVal(item.get("productId"));
            if (pid == null) {
                r.put("message", "第 " + lineNo + " 行缺少商品，请重新选择");
                return r;
            }
            if (!seen.add(pid)) {
                r.put("message", "同一商品（productId=" + pid + "）填了多行，请合并成一行再提交");
                return r;
            }
            MerchantProduct p = storeProduct(pid, factoryId, err);
            if (p == null) {
                r.put("message", "第 " + lineNo + " 行：" + err[0]);
                return r;
            }
            Long qtyRaw = longVal(item.get("qty"));
            if (qtyRaw == null || qtyRaw <= 0 || qtyRaw > Integer.MAX_VALUE) {
                r.put("message", "「" + p.getName() + "」的出库数量必须大于 0 的整数");
                return r;
            }
            int qty = qtyRaw.intValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", pid);
            row.put("productId", pid);
            row.put("name", p.getName());
            row.put("barcode", p.getBarcode());
            row.put("productNo", p.getProductNo());
            row.put("qty", qty);
            row.put("quantity", qty);
            row.put("unitPrice", BigDecimal.ZERO);
            row.put("price", BigDecimal.ZERO);
            rows.add(row);
            totalQty += qty;
        }

        String itemsJson;
        try {
            itemsJson = objectMapper.writeValueAsString(rows);
        } catch (Exception e) {
            r.put("message", "明细序列化失败：" + e.getMessage());
            return r;
        }

        OutboundOrder o = new OutboundOrder();
        o.setStoreId(storeId);
        o.setOrderNo(genInventoryNo("CK"));
        o.setOutboundType(outboundType);
        o.setRelatedOrderNo(relatedOrderNo);
        o.setCreatedBy(currentStaffName());
        o.setStatus("PENDING");
        o.setItemsJson(itemsJson);
        o.setRemark(str(body.get("remark")));
        o.setTotalQty(totalQty);
        o.setTotalAmount(BigDecimal.ZERO);
        o.setCreatedAt(LocalDateTime.now());
        outboundRepo.save(o);

        r.put("success", true);
        r.put("id", o.getId());
        r.put("orderNo", o.getOrderNo());
        r.put("status", o.getStatus());
        r.put("message", "出库单已创建");
        return r;
    }

    /**
     * 结构化文本 → 单据草稿行（确定性解析）。
     *
     * <p><b>这是「文本 → 结构化草稿」，不是 OCR、不是视频抽帧、更不是「AI 已识别」。</b>
     * 本方法不调用任何大模型 / 外部服务，只做逐行正则解析 + 本店商品精确匹配；
     * 拍照 / 视频的端上识别不在本次范围，前端必须如实标注为「文本录入」，
     * 不许写成「AI 已识别」。未匹配的行一律保留并给出原因，绝不静默丢弃、
     * 绝不按相似度瞎猜商品。
     *
     * <p>POST /merchant/api/app/inventory/ai-parse
     * <p>body: {@code {docType:"IN|OUT|PD", text}}
     *
     * <p>支持的常见写法：{@code 名称 3}、{@code 名称*3}、{@code 名称 x3}、
     * {@code 名称×3}、{@code 名称:3}、{@code 名称 3 件}、{@code 名称3}。
     * 数量必须显式出现；识别不出数量的行按未匹配返回，不默认补 1。
     */
    @PostMapping("/inventory/ai-parse")
    public Map<String, Object> parseInventoryText(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);

        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("message", "登录已失效，请重新登录");
            return r;
        }
        String docType = str(body.get("docType")).toUpperCase(Locale.ROOT);
        if (!"IN".equals(docType) && !"OUT".equals(docType) && !"PD".equals(docType)) {
            r.put("message", "单据类型只能是 IN（入库）/ OUT（出库）/ PD（盘点）");
            return r;
        }
        String text = str(body.get("text"));
        if (text.isEmpty()) {
            r.put("message", "请先输入或粘贴单据内容");
            return r;
        }

        Long factoryId = storeFactoryId(storeId);
        List<MerchantProduct> pool;
        try {
            pool = storeProductPool(factoryId);
        } catch (Exception e) {
            r.put("message", "读取本店商品失败：" + e.getMessage());
            return r;
        }

        List<Map<String, Object>> rows = new ArrayList<>();
        int matched = 0;
        int noQty = 0;
        int ambiguous = 0;
        for (String rawLine : text.split("\\r?\\n")) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;   // 空行不是数据行，不算「静默丢弃」
            String itemName = line;
            Integer qty = null;
            for (Pattern pattern : DOC_LINE_QTY_PATTERNS) {
                Matcher m = pattern.matcher(line);
                if (m.matches()) {
                    itemName = m.group(1).trim();
                    qty = Integer.parseInt(m.group(2));
                    break;
                }
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("productId", null);
            row.put("name", itemName);
            row.put("barcode", null);
            row.put("qty", qty == null ? 0 : qty);
            if (qty == null || qty <= 0) {
                row.put("matched", false);
                row.put("reason", "没能识别出数量，请写成「名称 数量」（如：镜片 3）");
                noQty++;
                rows.add(row);
                continue;
            }
            if (itemName.isEmpty()) {
                row.put("matched", false);
                row.put("reason", "未匹配到本店商品，请手动选择");
                rows.add(row);
                continue;
            }
            List<MerchantProduct> hits = exactProductHits(pool, itemName);
            if (hits.isEmpty()) {
                row.put("matched", false);
                row.put("reason", "未匹配到本店商品，请手动选择");
                rows.add(row);
                continue;
            }
            if (hits.size() > 1) {
                row.put("matched", false);
                row.put("reason", "未匹配到本店商品，请手动选择（本店有 " + hits.size() + " 个同名商品）");
                ambiguous++;
                rows.add(row);
                continue;
            }
            MerchantProduct p = hits.get(0);
            row.put("productId", p.getId());
            row.put("name", p.getName());
            row.put("barcode", p.getBarcode());
            row.put("qty", qty);
            row.put("matched", true);
            row.put("reason", "");
            matched++;
            rows.add(row);
        }
        if (rows.isEmpty()) {
            r.put("message", "没有解析到任何商品行，请检查单据内容");
            return r;
        }

        int unmatched = rows.size() - matched;
        StringBuilder extra = new StringBuilder();
        if (noQty > 0) extra.append("，其中 ").append(noQty).append(" 行没识别出数量");
        if (ambiguous > 0) extra.append("，").append(ambiguous).append(" 行同名商品需手动选择");
        r.put("success", true);
        r.put("docType", docType);
        r.put("rows", rows);
        r.put("matchedCount", matched);
        r.put("unmatchedCount", unmatched);
        r.put("message", "已解析 " + rows.size() + " 行：匹配 " + matched + " 行，待手动选择 "
                + unmatched + " 行" + extra + "（文本结构化草稿，不是 AI 识别）");
        return r;
    }

    /**
     * 价格专区列表（只读，限 MANAGER）。
     *
     * <p>GET /merchant/api/app/price-zones —— 只查当前 token 的 storeId，按 sort_order, id 排序。
     * 用 JdbcTemplate 直读 {@code lc_price_zone}：该表生产 0 行，且没有「专区 → 商品」关联字段，
     * {@code lc_merchant_product} 也没有 zoneId，所以这里<b>只返回专区自身</b>，
     * 不展示任何商品数 / 价格带的假数据。空表就如实返回空 rows。
     */
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    @GetMapping("/price-zones")
    public Map<String, Object> priceZones() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("scopeNote", PRICE_ZONE_SCOPE_NOTE);

        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("message", "登录已失效，请重新登录");
            return r;
        }
        try {
            List<Map<String, Object>> db = jdbc.queryForList(
                    "SELECT id, zone_name, sort_order, description, status FROM lc_price_zone "
                            + "WHERE store_id = ? ORDER BY sort_order, id", storeId);
            List<Map<String, Object>> rows = new ArrayList<>();
            int enabled = 0;
            for (Map<String, Object> x : db) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", asLong(x.get("id")));
                m.put("zoneName", str(x.get("zone_name")));
                m.put("sortOrder", asInt(x.get("sort_order")));
                m.put("description", str(x.get("description")));
                String st = str(x.get("status"));
                m.put("status", st);
                if ("ACTIVE".equalsIgnoreCase(st)) enabled++;
                rows.add(m);
            }
            r.put("success", true);
            r.put("rows", rows);
            r.put("total", rows.size());
            r.put("enabledCount", enabled);
            r.put("message", rows.isEmpty()
                    ? "本店还没有价格专区（库里没有记录，不展示演示数据）"
                    : "共 " + rows.size() + " 个专区，其中 " + enabled + " 个启用");
        } catch (Exception e) {
            r.put("message", "读取价格专区失败：" + e.getMessage());
        }
        return r;
    }

    /**
     * 新增 / 编辑价格专区（限 MANAGER）。
     *
     * <p>POST /merchant/api/app/price-zones —— body 里 {@code id} 为空走 INSERT，非空走 UPDATE。
     * UPDATE 的 WHERE 带 {@code store_id = 当前门店}，越店改别人的专区直接拒绝。
     * 与 PC {@code MerchantPriceZoneController#save} 一致：status 默认 ACTIVE，
     * 只写 zone_name / sort_order / description / status 四个业务字段（外加时间戳），
     * 不碰任何「专区 → 商品」关联（库里没有这个字段）。
     */
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    @PostMapping("/price-zones")
    @Transactional
    public Map<String, Object> savePriceZone(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("scopeNote", PRICE_ZONE_SCOPE_NOTE);

        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("message", "登录已失效，请重新登录");
            return r;
        }
        String zoneName = str(body.get("zoneName"));
        if (zoneName.isEmpty()) {
            r.put("message", "请填写专区名称");
            return r;
        }
        if (zoneName.length() > 100) {
            r.put("message", "专区名称最多 100 个字（当前 " + zoneName.length() + " 字）");
            return r;
        }
        String description = str(body.get("description"));
        // PriceZone.description 没有显式 length，JPA 默认 varchar(255)；超长会被 DB 拒，
        // 与其让 SQL 报错不如在这里如实拦住，也不做静默截断。
        if (description.length() > 255) {
            r.put("message", "专区说明最多 255 个字（当前 " + description.length() + " 字）");
            return r;
        }
        String rawStatus = str(body.get("status")).toUpperCase(Locale.ROOT);
        if (!rawStatus.isEmpty() && !"ACTIVE".equals(rawStatus) && !"DISABLED".equals(rawStatus)) {
            r.put("message", "专区状态只能是 ACTIVE 或 DISABLED");
            return r;
        }
        // 单次赋值 → 实际上的 final，下面的 PreparedStatement lambda 才能捕获
        final String status = rawStatus.isEmpty() ? "ACTIVE" : rawStatus;
        int sortOrder = intVal(body.get("sortOrder"), 0);
        Long id = longVal(body.get("id"));
        Timestamp now = Timestamp.valueOf(LocalDateTime.now());

        try {
            if (id == null) {
                final String sql = "INSERT INTO lc_price_zone "
                        + "(store_id, zone_name, sort_order, description, status, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)";
                KeyHolder kh = new GeneratedKeyHolder();
                jdbc.update(conn -> {
                    PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
                    ps.setLong(1, storeId);
                    ps.setString(2, zoneName);
                    ps.setInt(3, sortOrder);
                    ps.setString(4, description);
                    ps.setString(5, status);
                    ps.setTimestamp(6, now);
                    ps.setTimestamp(7, now);
                    return ps;
                }, kh);
                Number key = kh.getKey();
                if (key == null) {
                    // 抛异常让 @Transactional 回滚这条 INSERT，避免出现「写进去了但没返回 id」的半落库
                    throw new IllegalStateException("INSERT 成功但未取到自增主键");
                }
                id = key.longValue();
            } else {
                Integer owned = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM lc_price_zone WHERE id = ? AND store_id = ?",
                        Integer.class, id, storeId);
                if (owned == null || owned == 0) {
                    r.put("message", "专区不存在或不属于当前门店，无法修改");
                    return r;
                }
                jdbc.update("UPDATE lc_price_zone SET zone_name = ?, sort_order = ?, description = ?, "
                                + "status = ?, updated_at = ? WHERE id = ? AND store_id = ?",
                        zoneName, sortOrder, description, status, now, id, storeId);
            }
        } catch (Exception e) {
            r.put("message", "保存专区失败：" + e.getMessage());
            return r;
        }
        r.put("success", true);
        r.put("id", id);
        r.put("message", "专区已保存");
        return r;
    }

    /**
     * 价格专区启停（限 MANAGER）。
     *
     * <p>POST /merchant/api/app/price-zones/{id}/toggle —— 与 PC
     * {@code MerchantPriceZoneController#toggle} 同一状态机：ACTIVE ↔ DISABLED。
     * WHERE 带 store_id，越店启停直接拒绝。
     */
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    @PostMapping("/price-zones/{id}/toggle")
    @Transactional
    public Map<String, Object> togglePriceZone(@PathVariable Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("scopeNote", PRICE_ZONE_SCOPE_NOTE);

        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            r.put("message", "登录已失效，请重新登录");
            return r;
        }
        if (id == null) {
            r.put("message", "缺少专区 ID");
            return r;
        }
        try {
            List<Map<String, Object>> found = jdbc.queryForList(
                    "SELECT status FROM lc_price_zone WHERE id = ? AND store_id = ?", id, storeId);
            if (found.isEmpty()) {
                r.put("message", "专区不存在或不属于当前门店");
                return r;
            }
            String old = str(found.get(0).get("status"));
            String next = "ACTIVE".equalsIgnoreCase(old) ? "DISABLED" : "ACTIVE";
            jdbc.update("UPDATE lc_price_zone SET status = ?, updated_at = ? WHERE id = ? AND store_id = ?",
                    next, Timestamp.valueOf(LocalDateTime.now()), id, storeId);
            r.put("success", true);
            r.put("status", next);
            r.put("message", "ACTIVE".equals(next) ? "专区已启用" : "专区已停用");
        } catch (Exception e) {
            r.put("message", "切换专区状态失败：" + e.getMessage());
        }
        return r;
    }

    // -----------------------------------------------------------------
    // 本段私有工具
    // -----------------------------------------------------------------

    /**
     * 单号：PC 端是 {@code "RK"/"CK" + System.currentTimeMillis()}；
     * 这里沿用前缀，改用「秒 + 4 位随机」，与 {@link #createStocktake} 的 STK 同口径，
     * 避免同一秒同店两人同时提交撞号（orderNo 有唯一约束）。
     */
    private String genInventoryNo(String prefix) {
        return prefix + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }

    /**
     * 取门店所属厂商（{@code lc_store.factory_id}）。取不到一律返回 null，不编造。
     *
     * <p><b>为什么需要它</b>：{@code lc_merchant_product} 没有 store_id 列，商品只按
     * factory_id 归属；门店隔离真正落到单据的 {@code store_id}（token 取）与只读列表的
     * {@code findByStoreId...}。门店若未绑定厂商主体（与 MerchantAppBoardController 同口径），
     * 就退化为只校验 status，避免整个进销存屏因配置缺失而不可用。
     */
    private Long storeFactoryId(Long storeId) {
        if (storeId == null) return null;
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT factory_id FROM lc_store WHERE id = ?", storeId);
            if (rows.isEmpty() || rows.get(0).get("factory_id") == null) return null;
            return ((Number) rows.get(0).get("factory_id")).longValue();
        } catch (Exception e) {
            LOG.warn("[AppInventory] 查门店厂商失败 storeId={}: {}", storeId, e.getMessage());
            return null;
        }
    }

    /**
     * 校验商品是否属于当前门店可用的商品库。返回 null 表示不合法，错误文案写入 err[0]
     * （调用方原样回显到 UI，不吞掉服务端原文）。
     */
    private MerchantProduct storeProduct(Long pid, Long factoryId, String[] err) {
        if (pid == null) {
            err[0] = "商品 ID 为空，请重新选择商品";
            return null;
        }
        MerchantProduct p = productRepo.findById(pid).orElse(null);
        if (p == null) {
            err[0] = "商品不存在或已删除（productId=" + pid + "）";
            return null;
        }
        if ("INACTIVE".equalsIgnoreCase(str(p.getStatus()))) {
            err[0] = "「" + (p.getName() == null ? pid : p.getName()) + "」已停用，不能建单";
            return null;
        }
        if (factoryId != null && p.getFactoryId() != null && !factoryId.equals(p.getFactoryId())) {
            err[0] = "「" + (p.getName() == null ? pid : p.getName()) + "」不属于当前门店的商品库";
            return null;
        }
        return p;
    }

    /** 当前门店可选商品集：与 {@code GET /merchant/api/app/products} 同源（status=ACTIVE + 门店可见口径）。 */
    private List<MerchantProduct> storeProductPool(Long factoryId) {
        Long storeId = MerchantAppContext.currentStoreId();
        List<MerchantProduct> all = productRepo.findByStatusVisibleToStore("ACTIVE", storeId);
        if (factoryId == null) return all;
        List<MerchantProduct> scoped = new ArrayList<>();
        for (MerchantProduct p : all) {
            if (p.getFactoryId() == null || factoryId.equals(p.getFactoryId())) scoped.add(p);
        }
        return scoped;
    }

    /**
     * 只做精确匹配（名称 / 条码 / 货号，忽略大小写与首尾空格），不做模糊相似度推荐。
     * 返回多个命中时交给调用方标成「需手动选择」，绝不擅自挑第一个。
     */
    private List<MerchantProduct> exactProductHits(List<MerchantProduct> pool, String key) {
        String k = key == null ? "" : key.trim().toLowerCase(Locale.ROOT);
        List<MerchantProduct> hits = new ArrayList<>();
        if (k.isEmpty()) return hits;
        for (MerchantProduct p : pool) {
            String barcode = p.getBarcode() == null ? "" : p.getBarcode().trim().toLowerCase(Locale.ROOT);
            String productNo = p.getProductNo() == null ? "" : p.getProductNo().trim().toLowerCase(Locale.ROOT);
            String name = p.getName() == null ? "" : p.getName().trim().toLowerCase(Locale.ROOT);
            if (k.equals(barcode) || k.equals(productNo) || k.equals(name)) hits.add(p);
        }
        return hits;
    }

    /** 把 body.items 安全转成 {@code List<Map<String,Object>>}；不是非空数组或转换失败一律 null。 */
    private List<Map<String, Object>> itemRows(Object raw) {
        if (!(raw instanceof List) || ((List<?>) raw).isEmpty()) return null;
        try {
            return objectMapper.convertValue(raw, new TypeReference<List<Map<String, Object>>>() {});
        } catch (Exception e) {
            return null;
        }
    }

    /** 安全转 long：兼容 JSON 整数 / 小数字符串（3 与 3.0 都认），非整数或非法值返回 null。 */
    private Long longVal(Object v) {
        if (v == null) return null;
        String s = v.toString().trim();
        if (s.isEmpty()) return null;
        try {
            return new BigDecimal(s).longValueExact();
        } catch (Exception e) {
            return null;
        }
    }

    /** 安全转 int，非法 / 缺省 / 越界一律用 defaultValue。 */
    private int intVal(Object v, int defaultValue) {
        Long n = longVal(v);
        if (n == null || n < Integer.MIN_VALUE || n > Integer.MAX_VALUE) return defaultValue;
        return n.intValue();
    }

    private Long asLong(Object v) {
        if (v == null) return null;
        if (v instanceof Number) return ((Number) v).longValue();
        return longVal(v);
    }

    private int asInt(Object v) {
        if (v == null) return 0;
        if (v instanceof Number) return ((Number) v).intValue();
        Long n = longVal(v);
        return n == null ? 0 : n.intValue();
    }
}

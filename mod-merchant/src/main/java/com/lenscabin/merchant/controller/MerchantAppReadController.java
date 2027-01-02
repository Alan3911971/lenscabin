package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.GuideProfile;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.OrderItem;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.entity.StoreConfig;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.entity.MemberWallet;
import com.lenscabin.common.entity.StoreRefund;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.entity.TryonRecord;
import com.lenscabin.common.audit.LoginFailCheckService;
import com.lenscabin.common.util.MemberNames;
import com.lenscabin.common.entity.InboundOrder;
import com.lenscabin.common.entity.OutboundOrder;
import com.lenscabin.common.entity.Stocktake;
import com.lenscabin.common.repository.GuideProfileRepository;
import com.lenscabin.common.repository.InboundOrderRepository;
import com.lenscabin.common.repository.OrderItemRepository;
import com.lenscabin.common.repository.OutboundOrderRepository;
import com.lenscabin.common.repository.StocktakeRepository;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.ProductCreateLogRepository;
import com.lenscabin.common.entity.ProductCreateLog;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreConfigRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.repository.StoreRefundRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.repository.TryonRecordRepository;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.merchant.service.MerchantAppTokenService;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 店员端 App 只读接口（2026-10-17 新建）
 *
 * <p>为什么单独一个 Controller：门店后台 99 个 JSON 接口里，
 * <b>订单/加工/售后/顾客这些店员 App 需要的核心数据全是页面式路由</b>，
 * App 拿不到结构化数据。这里补一套干净的只读 JSON 接口。
 *
 * <p>核心原则（贯穿本类）：
 * <ul>
 *   <li><b>NULL 字段就返回 null</b>，绝不返回 0 或空串冒充 —— 前端据此显示「—」</li>
 *   <li>只读，不改任何现有路由的行为</li>
 *   <li>所有数据按当前登录人的门店过滤（storeId 来自 token）</li>
 * </ul>
 */
@RestController
@RequestMapping("/merchant/api/app")
public class MerchantAppReadController {

    private final SpectacleOrderRepository orderRepo;
    private final OrderItemRepository itemRepo;
    /** 只用于明细兜底查询（历史/部分链路把明细挂同号 lc_order.id），见 itemsOf() */
    private final OrderRepository siteOrderRepo;
    private final MerchantProductRepository productRepo;
    private final ProductCreateLogRepository createLogRepo;
    private final TryonRecordRepository tryonRepo;
    private final StoreMemberRepository memberRepo;
    /** 会员配镜参数档案（开单页改完自动保存后，下次开单优先带出） */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.lenscabin.common.repository.PrescriptionRepository prescriptionRepo;
    /** 本门店仓名称（新建入库单单头元信息，与电脑端对齐） */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private StoreRepository storeRepo;
    private final GuideProfileRepository guideRepo;
    private final StoreStaffRepository staffRepo;
    private final StoreRefundRepository refundRepo;
    private final StoreConfigRepository configRepo;
    /** 进销存三张单据（只读列表用，2026-11-09） */
    private final InboundOrderRepository inboundRepo;
    private final OutboundOrderRepository outboundRepo;
    private final StocktakeRepository stocktakeRepo;
    private final MerchantAppTokenService tokenService;
    private final LoginFailCheckService loginFailCheckService;
    private final com.lenscabin.saas.service.MemberWalletService walletService;
    private final ObjectMapper objectMapper;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public MerchantAppReadController(SpectacleOrderRepository orderRepo,
                                     OrderItemRepository itemRepo,
                               MerchantProductRepository productRepo,
                               ProductCreateLogRepository createLogRepo,
                                     TryonRecordRepository tryonRepo,
                                     StoreMemberRepository memberRepo,
                                     GuideProfileRepository guideRepo,
                                     StoreStaffRepository staffRepo,
                                     StoreRefundRepository refundRepo,
                                     StoreConfigRepository configRepo,
                                     InboundOrderRepository inboundRepo,
                                     OutboundOrderRepository outboundRepo,
                                     StocktakeRepository stocktakeRepo,
                                     MerchantAppTokenService tokenService,
                                     LoginFailCheckService loginFailCheckService,
                                     com.lenscabin.saas.service.MemberWalletService walletService,
                                     ObjectMapper objectMapper,
                                     OrderRepository siteOrderRepo) {
        this.orderRepo = orderRepo;
        this.itemRepo = itemRepo;
        this.siteOrderRepo = siteOrderRepo;
        this.productRepo = productRepo;
        this.createLogRepo = createLogRepo;
        this.tryonRepo = tryonRepo;
        this.memberRepo = memberRepo;
        this.guideRepo = guideRepo;
        this.staffRepo = staffRepo;
        this.refundRepo = refundRepo;
        this.configRepo = configRepo;
        this.inboundRepo = inboundRepo;
        this.outboundRepo = outboundRepo;
        this.stocktakeRepo = stocktakeRepo;
        this.tokenService = tokenService;
        this.loginFailCheckService = loginFailCheckService;
        this.walletService = walletService;
        this.objectMapper = objectMapper;
    }

    // =================================================================
    // 登录（唯一免 token 的接口）
    // =================================================================

    /**
     * App 登录：用户名 + 密码 → token
     * POST /merchant/api/app/login  {username, password}
     *
     * <p>校验规则与后台登录一致（防刷锁定、停用检查、BCrypt 校验），
     * 差别只在成功后不写 session，而是签发 token。
     */
    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody Map<String, Object> body,
                                     jakarta.servlet.http.HttpServletRequest request) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        String username = body.get("username") == null ? null : body.get("username").toString().trim();
        String password = body.get("password") == null ? null : body.get("password").toString();
        if (username == null || username.isEmpty() || password == null || password.isEmpty()) {
            r.put("message", "请输入用户名和密码");
            return r;
        }
        String ip = clientIp(request);

        // 1) 防刷锁定（与后台同一套）
        if (loginFailCheckService.isLockedByUsername(username)) {
            long min = loginFailCheckService.getLockRemainingMinutes(username);
            r.put("message", "登录失败次数过多，账号已锁定，请" + min + "分钟后重试");
            return r;
        }

        // 2) 只认门店员工（App 是店员端，商家后台账号不在这里登录）
        Optional<StoreStaff> opt = staffRepo.findByUsername(username);
        if (!opt.isPresent()) {
            loginFailCheckService.recordFail("MERCHANT_APP", username, ip);
            r.put("message", "用户名或密码错误");
            return r;
        }
        StoreStaff staff = opt.get();
        if (!"ACTIVE".equals(staff.getStatus())) {
            r.put("message", "账号已停用，请联系商家管理员");
            return r;
        }
        if (!passwordEncoder.matches(password, staff.getPassword())) {
            loginFailCheckService.recordFail("MERCHANT_APP", username, ip);
            r.put("message", "用户名或密码错误");
            return r;
        }
        loginFailCheckService.clearFail(username, ip);

        // 3) 签发 token
        String token = tokenService.issue(staff);
        r.put("success", true);
        r.put("token", token);
        r.put("staffId", staff.getId());
        r.put("storeId", staff.getStoreId());
        r.put("role", staff.getRole());
        r.put("realName", staff.getRealName());
        r.put("guideProfileId", staff.getGuideProfileId());
        // 首次登录必须改密时，App 要提示（后台也有这条规则）
        r.put("mustChangePassword", staff.getMustChangePassword() != null && staff.getMustChangePassword());
        return r;
    }

    // =================================================================
    // 待办聚合
    // =================================================================

    /**
     * 待办首屏：四组聚合计数 + 卡片
     * GET /merchant/api/app/todo
     */
    @GetMapping("/todo")
    public Map<String, Object> todo() {
        Long storeId = requireStore();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);

        // 待交付（发货触发态，与后台 orders.html 的发货按钮判据一致）
        List<SpectacleOrder> pendingDelivery =
                orderRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "PENDING_DELIVERY");
        // 待取货（加工完成）
        List<SpectacleOrder> readyPickup = orderRepo
                .findByStoreIdAndProcessingStatusOrderByCreatedAtDesc(storeId, "READY")
                .stream().filter(x -> !isDeadOrder(x)).toList();
        // 待加工：排除已取消/已退款。
        // 商城下单无条件写 processing_status=PENDING（含护理液这类非加工品），
        // 不排除的话废单会永久占着队列，首页"待加工"数字虚高。
        List<SpectacleOrder> pendingProcess = orderRepo
                .findByStoreIdAndProcessingStatusOrderByCreatedAtDesc(storeId, "PENDING")
                .stream().filter(x -> !isDeadOrder(x)).toList();
        // 退费待审
        List<StoreRefund> refundReview =
                refundRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "SUBMITTED");

        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("pendingDelivery", pendingDelivery.size());
        counts.put("readyPickup", readyPickup.size());
        counts.put("pendingProcess", pendingProcess.size());
        counts.put("refundReview", refundReview.size());
        r.put("counts", counts);

        r.put("pendingDeliveryList", pendingDelivery.stream().limit(20).map(this::briefOrder).toList());
        r.put("readyPickupList", readyPickup.stream().limit(20).map(this::briefOrder).toList());
        r.put("pendingProcessList", pendingProcess.stream().limit(20).map(this::briefOrder).toList());
        r.put("refundReviewList", refundReview.stream().limit(20).map(this::briefRefund).toList());
        return r;
    }

    // =================================================================
    // 订单列表
    // =================================================================

    /**
     * 订单列表
     * GET /merchant/api/app/orders?status=&processingStatus=&keyword=&page=&size=
     */
    @GetMapping("/orders")
    public Map<String, Object> orders(@RequestParam(required = false) String status,
                                      @RequestParam(required = false) String processingStatus,
                                      @RequestParam(required = false) String keyword,
                                      @RequestParam(required = false) Long id,
                                      @RequestParam(defaultValue = "0") int page,
                                      @RequestParam(defaultValue = "20") int size,
                                      @RequestParam(defaultValue = "false") boolean withItems) {
        Long storeId = requireStore();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);

        // ---- 2026-11-09 P1-3：改真分页 ----
        // 原来是 findByStoreIdOrderByCreatedAtDesc 全店拉进内存 → stream 过滤 → subList 切片。
        // 生产单量再涨一截就是整表扫描 + 全量实体加载，App 端直接拖死。
        // 现在把 storeId/status/processingStatus/keyword 全下推成 SQL 条件，只取当前页。
        // 返回结构（success/total/page/size/list）一字未改，前端不用动。
        final String st = (status != null && !status.isEmpty() && !"ALL".equalsIgnoreCase(status)) ? status : null;
        final String ps = (processingStatus != null && !processingStatus.isEmpty()
                && !"ALL".equalsIgnoreCase(processingStatus)) ? processingStatus : null;
        final String kw = (keyword != null && !keyword.trim().isEmpty()) ? keyword.trim() : null;
        final Long wantId = id;

        Specification<SpectacleOrder> spec = (root, q, cb) -> {
            List<Predicate> conds = new ArrayList<>();
            conds.add(cb.equal(root.get("storeId"), storeId));
            // id 精确查（2026-10-18 新增）：订单详情页只拉这一笔。
            // 不能用 keyword 传 ID —— keyword 只匹配订单号/顾客名/手机/镜架/镜片、
            // **不含 id**（实测传 108 会命中 id=74 的 Alan 单），前端再 filter 就会误报「找不到」。
            // 传了 id 就精确按主键取，同时仍按 storeId 校验 —— 不能越店查单。
            if (wantId != null) conds.add(cb.equal(root.get("id"), wantId));
            if (st != null) conds.add(cb.equal(root.get("status"), st));
            if (ps != null) conds.add(cb.equal(root.get("processingStatus"), ps));
            if (kw != null) {
                // 姓名 / 手机 / 订单号 / 镜架 / 镜片 任一命中即可。
                // 原实现是 toLowerCase().contains()，这里用 LOWER(col) LIKE 显式复刻 ——
                // 不能指望表的排序规则是 _ci：一旦上线时目录/表被建成 _bin（区分大小写），
                // LIKE 就会突然变成敏感匹配，搜「alan」搜不到「Alan」。显式 lower 与 collation 无关。
                // LIKE 里的 % _ 必须转义，否则搜「_」这种字符会变成通配符（原 contains 是字面匹配）。
                String like = "%" + escapeLike(kw.toLowerCase()) + "%";
                conds.add(cb.or(
                        cb.like(cb.lower(root.get("orderNo").as(String.class)), like, '\\'),
                        cb.like(cb.lower(root.get("consumerName").as(String.class)), like, '\\'),
                        cb.like(cb.lower(root.get("consumerPhone").as(String.class)), like, '\\'),
                        cb.like(cb.lower(root.get("frameName").as(String.class)), like, '\\'),
                        cb.like(cb.lower(root.get("lensName").as(String.class)), like, '\\')
                ));
            }
            return cb.and(conds.toArray(new Predicate[0]));
        };

        Pageable pageable = pageRequest(page, size, "createdAt");
        Page<SpectacleOrder> pg = orderRepo.findAll(spec, pageable);

        List<Map<String, Object>> list = new ArrayList<>();
        for (SpectacleOrder o : pg.getContent()) {
            Map<String, Object> m = fullOrder(o);
            if (withItems) m.put("items", itemsOf(o));
            list.add(m);
        }
        r.put("total", pg.getTotalElements());
        // 回传实际生效的分页参数（size 被夹紧过），前端据 total/size 算总页数才不会错
        r.put("page", pageable.getPageNumber());
        r.put("size", pageable.getPageSize());
        r.put("list", list);
        return r;
    }

    // =================================================================
    // 试戴记录
    // =================================================================

    /**
     * 试戴记录列表
     * GET /merchant/api/app/tryon-records?unassignedOnly=&page=&size=
     */
    @GetMapping("/tryon-records")
    public Map<String, Object> tryonRecords(@RequestParam(defaultValue = "false") boolean unassignedOnly,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size) {
        Long storeId = requireStore();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);

        // ---- 2026-11-09 P1-3：改真分页（原来是全店记录拉进内存再 subList 切片）----
        final boolean onlyUnassigned = unassignedOnly;
        Specification<TryonRecord> spec = (root, q, cb) -> {
            List<Predicate> conds = new ArrayList<>();
            conds.add(cb.equal(root.get("storeId"), storeId));
            if (onlyUnassigned) conds.add(cb.isNull(root.get("guideId")));
            return cb.and(conds.toArray(new Predicate[0]));
        };
        Page<TryonRecord> pg = tryonRepo.findAll(spec, pageRequest(page, size, "createdAt"));
        int total = (int) pg.getTotalElements();
        int effPage = pg.getNumber();
        int effSize = pg.getSize();

        List<Map<String, Object>> list = new ArrayList<>();
        for (TryonRecord t : pg.getContent()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", t.getId());
            m.put("customerId", t.getCustomerId());
            m.put("frameId", t.getFrameId());
            m.put("frameName", t.getFrameName());
            m.put("source", t.getSource());
            m.put("deviceSn", t.getDeviceSn());
            m.put("action", t.getAction());
            m.put("durationSec", t.getDurationSec());
            m.put("createdAt", t.getCreatedAt() == null ? null : t.getCreatedAt().toString());
            m.put("resultImage", t.getResultImage());
            m.put("snapshotUrl", t.getSnapshotUrl());
            m.put("guideId", t.getGuideId());
            m.put("unassigned", t.getGuideId() == null);
            // 试戴记录表**没有顾客姓名字段**，只有 customerId 指向会员表。
            // 记录页要显示"谁试戴的"，必须回会员表反查一次（查不到留 null，前端显「—」）。
            m.put("customerName", null);
            m.put("customerPhone", null);
            if (t.getCustomerId() != null) {
                StoreMember mem = memberRepo.findById(t.getCustomerId()).orElse(null);
                if (mem != null) {
                    m.put("customerName", MemberNames.of(mem));   // MEMBER-NAME-002
                    m.put("customerPhone", mem.getPhone());
                }
            }
            // 试戴照留证：两张图任一存在就算留证
            m.put("hasImages", t.getResultImage() != null || t.getSnapshotUrl() != null);
            // 导购名（可能为 null —— guide_id 全 NULL 时没有）
            m.put("guideName", guideNameOf(t.getGuideId()));
            list.add(m);
        }
        r.put("total", total);
        r.put("page", effPage);
        r.put("size", effSize);
        r.put("list", list);

        // 记录页顶部三格统计（全店口径，与列表筛选条件无关）
        // 2026-11-09：原来这三格是在已按 unassignedOnly 过滤过的 all 上算的 ——
        // 勾「只看未分配」后今日/7日会退化成「未分配里的今日/7日」，未分配数恒等于 total。
        // 改真分页后本来就拿不到全量列表，顺势改成独立 count，把这个口径 bug 一起修掉。
        Map<String, Object> stats = new LinkedHashMap<>();
        final LocalDateTime weekAgo = LocalDateTime.now().minusDays(7);
        final LocalDateTime todayStart = LocalDateTime.now().toLocalDate().atStartOfDay();
        stats.put("week7", (int) tryonRepo.count((root, q, cb) -> cb.and(
                cb.equal(root.get("storeId"), storeId),
                cb.greaterThan(root.get("createdAt"), weekAgo))));
        stats.put("today", (int) tryonRepo.count((root, q, cb) -> cb.and(
                cb.equal(root.get("storeId"), storeId),
                cb.greaterThan(root.get("createdAt"), todayStart))));
        stats.put("unassigned", (int) tryonRepo.count((root, q, cb) -> cb.and(
                cb.equal(root.get("storeId"), storeId),
                cb.isNull(root.get("guideId")))));
        stats.put("members", memberRepo.count());
        r.put("stats", stats);
        return r;
    }

    // =================================================================
    // 商品搜索（App 专用）
    // =================================================================

    /**
     * App 商品搜索。
     *
     * <p>为什么不复用后台的 {@code /merchant/guide-orders/search-frames}：
     * 它取门店用的是 {@code MerchantSessionUtils.currentFactoryId()}（session 登录态），
     * 而 App 走的是 token + {@code MerchantAppContext}，session 里没有 factoryId，
     * 直接调会查不到数据。这里按 App 上下文重写一份。
     *
     * <p>筛选口径照抄后台开单页：<b>type=='FRAME' 或 productCategory=='镜框'</b> 双条件
     * （生产 15 个商品里 12 个 type 是空串，缺一不可）。
     *
     * <p>{@code needProcessing} 原样透传：它是 {@code bit(1)} 三态，
     * {@code 01}=需要加工 / {@code NULL}=没勾选，<b>NULL 不等于 0</b>。
     */
    @GetMapping("/products")
    public Map<String, Object> products(@RequestParam(required = false) String keyword,
                                        @RequestParam(defaultValue = "30") int size) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        try {
            // 2027-01-01 门店隔离：商家库同步 + 本店新建，不含其它门店新建商品
            Long storeId = MerchantAppContext.currentStoreId();
            List<MerchantProduct> all = productRepo.findByStatusVisibleToStore("ACTIVE", storeId);
            List<Map<String, Object>> frames = new ArrayList<>();
            List<Map<String, Object>> lenses = new ArrayList<>();
            String kw = keyword == null ? null : keyword.trim().toLowerCase();
            for (MerchantProduct p : all) {
                // 镜架/镜片分组：三级判定（与 MerchantAppAiController.isLensProduct 同口径）。
                // 原写法 "FRAME".equals(type) || "镜框".equals(productCategory) 有死条件：
                // 生产 10/11 商品 type=''，而 product_category 存英文码 FRAME/LENS/FINISHED/CARE，
                // "镜框".equals("FRAME") 恒为 false → 镜架全被归进 lenses，
                // 而前端 order.html 用分组派生 isFrame → 提交 itemType，镜架会被写成 LENS（见踩坑 2026-10-22-27）。
                boolean isFrame = !isLensProduct(p);
                if (kw != null && !kw.isEmpty()) {
                    String hay = (p.getName() == null ? "" : p.getName())
                            + " " + (p.getBarcode() == null ? "" : p.getBarcode())
                            + " " + (p.getProductNo() == null ? "" : p.getProductNo())
                            + " " + (p.getBrand() == null ? "" : p.getBrand());
                    if (!hay.toLowerCase().contains(kw)) continue;
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", p.getId());
                m.put("name", p.getName());
                m.put("brand", p.getBrand());
                m.put("retailPrice", p.getRetailPrice());
                // 2026-12-03：APP 端（店主/店员）只能看到结算价，总部进货成本 cost_price 不下发
                m.put("costPrice", p.getSupplyPrice());
                m.put("stock", p.getStock());
                // 安全库存（2026-11-09 补）：App「进销存 · 库存」页签要判「低于安全库存」，
                // 不补这个字段前端只能拿 stock<10 硬编码阈值——那是猜，不是门店设的值。
                m.put("safetyStock", p.getSafetyStock());
                m.put("type", p.getType());
                m.put("productCategory", p.getProductCategory());
                m.put("barcode", p.getBarcode());
                m.put("productNo", p.getProductNo());
                // 2027-01-01：App 入库选品改带图卡片，补商品主图（主图可能为空，前端用文字角标兜底）
                m.put("image", p.getMainImage());
                m.put("notDiscountable", p.getNotDiscountable());
                // bit(1) 三态：true / false / null（null = 没勾选，不是"不需要"）
                m.put("needProcessing",
                        p.getNeedProcessing() == null ? null : p.getNeedProcessing());
                if (isFrame) frames.add(m); else lenses.add(m);
                if (frames.size() + lenses.size() >= size) break;
            }
            r.put("frames", frames);
            r.put("lenses", lenses);
            r.put("total", frames.size() + lenses.size());
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "搜商品失败：" + e.getMessage());
        }
        return r;
    }

    // =================================================================
    // 现场建档（2026-10-18 新增）
    // =================================================================

    /**
     * 现场建档商品。
     *
     * <p>以前 App 的「＋ 现场建档」只是弹个输入框，<b>什么都不落库</b> ——
     * 商品建完就没了记录，价格填错也查不到是谁建的。现在真落库 + 记日志。
     *
     * <p>口径（2026-10-18 用户确认）：
     * <ul>
     *   <li><b>工厂归属用库里现有的</b>（全部 15 个商品都在 factory_id=1），
     *       不新建工厂 —— 用户明确说「Demo眼镜工厂就是门店」</li>
     *   <li><b>不审核直接可用</b>（用户定）—— 建完就能开单</li>
     * </ul>
     *
     * <p>标签照是硬要求：没照片的建档一律拦住 —— 它是店长事后审价格的唯一依据。
     *
     * <p><b>权限（2026-11-09 补）</b>：OPERATOR 及以上（MANAGER / STORE_ADMIN / FACTORY_ADMIN /
     * OWNER / STAFF），<b>不含 GUIDE 导购</b>。理由：建档是「往商品库新增可售 SKU」，
     * 直接影响开单与结算价；导购建框走的是既有商品搜索（/products），不该凭空造新 SKU。
     * 与 P0-2 的另外 7 处同属「写接口零角色校验」的补丁，之前把它留作业务口径悬而未决。
     * 若门店确实需要导购现场建档，把这一行改成 {@code Level.ANY} 或删掉即可回退。
     */
    @RequireAppRole(RequireAppRole.Level.OPERATOR)
    @PostMapping("/products/quick-create")
    public Map<String, Object> quickCreate(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            Long staffId = MerchantAppContext.currentStaffId();
            if (storeId == null) { r.put("success", false); r.put("message", "登录态缺失门店"); return r; }

            String name = str(body.get("name")).trim();
            String tagPhoto = str(body.get("tagPhotoUrl")).trim();

            // ---- 第一步：全量校验，一个字段都不碰 ----
            List<String> miss = new ArrayList<>();
            if (name.isEmpty()) miss.add("商品名");
            BigDecimal price = dec(body.get("retailPrice"));
            if (price == null) miss.add("售价（必须是数字）");
            else if (price.compareTo(BigDecimal.ZERO) <= 0) miss.add("售价必须大于 0");
            if (tagPhoto.isEmpty()) miss.add("商品标签照");
            if (!miss.isEmpty()) {
                r.put("success", false);
                r.put("message", "还差：" + String.join(" · ", miss));
                return r;
            }

            // factory_id：沿用现有商品的归属（库里 15 个商品全在同一个工厂）
            Long factoryId = body.get("factoryId") == null ? null
                    : Long.valueOf(String.valueOf(body.get("factoryId")));
            if (factoryId == null) {
                factoryId = defaultFactoryId();
                if (factoryId == null) {
                    r.put("success", false);
                    r.put("message", "系统里没有可用的工厂，商品无法归属，请联系管理员");
                    return r;
                }
            }

            // ---- 第二步：落商品 ----
            MerchantProduct p = new MerchantProduct();
            p.setFactoryId(factoryId);
            // 2027-01-01 门店隔离：App 建档商品只归属当前门店，其它门店商品页不可见
            p.setSourceStoreId(storeId);
            p.setName(name);
            p.setRetailPrice(price);
            p.setType(str(body.get("type")).isEmpty() ? null : str(body.get("type")));
            p.setProductCategory(str(body.get("productCategory")).isEmpty()
                    ? null : str(body.get("productCategory")));
            // 2026-12-03：店主建档填的这个价是他的拿货成本 = 结算价 supply_price；
            // 总部真实进货成本 cost_price 由总部维护，店主端不写它（避免把总部底价冲掉）。
            p.setSupplyPrice(dec(body.get("costPrice")));
            p.setBarcode(str(body.get("barcode")).isEmpty() ? null : str(body.get("barcode")));
            p.setProductNo(str(body.get("productNo")).isEmpty() ? null : str(body.get("productNo")));
            p.setBrand(str(body.get("brand")).isEmpty() ? null : str(body.get("brand")));
            p.setStatus("ACTIVE");
            // ★ needProcessing 三态：true=勾选 / false=明确不需要 / null=没设置。
            //   绝不用 false 兜底 —— "没勾"和"明确不需要"是两件事。
            Object np = body.get("needProcessing");
            p.setNeedProcessing(np == null ? null
                    : (Boolean.TRUE.equals(np) || "1".equals(String.valueOf(np))
                       || "true".equals(String.valueOf(np))));

            // 库里有 15 个商品里 12 个 type 是空串 —— 这里显式写清楚，避免后续筛不出来
            if (p.getType() == null && p.getProductCategory() != null) {
                p.setType("镜框".equals(p.getProductCategory()) ? "FRAME" : null);
            }
            MerchantProduct saved = productRepo.save(p);

            // ---- 第三步：记建档日志（否则这件事永远查不到）----
            ProductCreateLog log = new ProductCreateLog();
            log.setFactoryId(factoryId);
            log.setProductId(saved.getId());
            log.setStoreId(storeId);
            log.setStaffId(staffId);
            log.setProductName(name);
            log.setRetailPrice(price);
            log.setCostPrice(dec(body.get("costPrice")));
            log.setProductType(saved.getType());
            log.setProductCategory(saved.getProductCategory());
            log.setBarcode(saved.getBarcode());
            log.setNeedProcessing(saved.getNeedProcessing());
            log.setTagPhotoUrl(tagPhoto);
            log.setSource("APP");
            log.setAuditStatus("NONE");
            createLogRepo.save(log);

            r.put("productId", saved.getId());
            r.put("name", saved.getName());
            r.put("retailPrice", saved.getRetailPrice());
            r.put("needProcessing", saved.getNeedProcessing());
            r.put("message", "已建档，可直接开单");
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "建档失败：" + e.getMessage());
        }
        return r;
    }

    /** 建档统计（记录页「现场建档」tab 用）+ 补货线索 */
    @GetMapping("/products/create-logs")
    public Map<String, Object> createLogs(@RequestParam(defaultValue = "30") int size) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        try {
            Long factoryId = defaultFactoryId();
            List<Map<String, Object>> list = new ArrayList<>();
            if (factoryId != null) {
                for (ProductCreateLog l : createLogRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId)) {
                    if (list.size() >= size) break;
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", l.getId());
                    m.put("productId", l.getProductId());
                    m.put("name", l.getProductName());
                    m.put("retailPrice", l.getRetailPrice());
                    m.put("productCategory", l.getProductCategory());
                    m.put("needProcessing", l.getNeedProcessing());
                    m.put("staffId", l.getStaffId());
                    m.put("createdAt", l.getCreatedAt() == null ? null : l.getCreatedAt().toString());
                    list.add(m);
                }
                LocalDateTime monthStart = LocalDateTime.now().withDayOfMonth(1)
                        .withHour(0).withMinute(0).withSecond(0).withNano(0);
                r.put("monthCount", createLogRepo.countByFactoryIdAndCreatedAtAfter(factoryId, monthStart));
                // 补货线索：同一商品名被录 ≥2 次
                List<Map<String, Object>> repeat = new ArrayList<>();
                for (Object[] row : createLogRepo.findRepeatedlyCreated(factoryId, monthStart)) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("name", row[0]);
                    m.put("count", row[1]);
                    m.put("lastAt", row[2] == null ? null : row[2].toString());
                    m.put("minPrice", row[3]);
                    m.put("maxPrice", row[4]);
                    repeat.add(m);
                }
                r.put("restockHints", repeat);
            }
            r.put("list", list);
            r.put("total", list.size());
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "读建档日志失败：" + e.getMessage());
        }
        return r;
    }

    /** 取默认工厂：沿用现有商品的归属（库里 15 个商品全在同一个工厂） */
    private Long defaultFactoryId() {
        List<MerchantProduct> all = productRepo.findByStatus("ACTIVE");
        for (MerchantProduct p : all) {
            if (p.getFactoryId() != null) return p.getFactoryId();
        }
        return null;
    }

    private String str(Object v) { return v == null ? "" : String.valueOf(v); }

    /** 安全转 BigDecimal：空/非数字一律 null（绝不返回 0 冒充） */
    private BigDecimal dec(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) return null;
        try { return new BigDecimal(s); } catch (NumberFormatException e) { return null; }
    }

    // =================================================================
    // 顾客详情
    // =================================================================

    /**
     * 顾客详情（含历史订单与验光处置单）
     * GET /merchant/api/app/customers/{memberId}
     */
    @GetMapping("/customers/{memberId}")
    public Map<String, Object> customer(@PathVariable Long memberId) {
        Long storeId = requireStore();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);

        StoreMember m = memberRepo.findById(memberId).orElse(null);
        if (m == null) {
            r.put("success", false);
            r.put("message", "顾客不存在");
            return r;
        }
        // 门店隔离：不能看别家店顾客
        if (m.getStoreId() != null && !m.getStoreId().equals(storeId)) {
            r.put("success", false);
            r.put("message", "该顾客不属于本店");
            return r;
        }

        Map<String, Object> info = new LinkedHashMap<>();
        info.put("id", m.getId());
        info.put("name", MemberNames.of(m));      // MEMBER-NAME-002：四级降级后的显示名
        info.put("rawName", m.getName());         // 商家录入的原始姓名（可能为空）
        info.put("nameSource", MemberNames.source(m));
        info.put("phone", m.getPhone());
        info.put("memberLevel", m.getMemberLevel());
        info.put("points", m.getPoints());
        info.put("tags", m.getTags());
        info.put("channel", m.getChannel());
        info.put("lastVisitAt", m.getLastVisitAt() == null ? null : m.getLastVisitAt().toString());
        info.put("wechatNickname", m.getWechatNickname());

        // 试戴次数
        List<TryonRecord> trs = tryonRepo.findByCustomerIdOrderByCreatedAtDesc(m.getId());
        info.put("tryonCount", trs.size());

        // 历史订单（含验光处置单平铺列）
        List<SpectacleOrder> orders = orderRepo.findByMemberIdOrderByCreatedAtDesc(m.getId());
        info.put("orderCount", orders.size());
        BigDecimal totalSales = BigDecimal.ZERO;
        List<Map<String, Object>> orderList = new ArrayList<>();
        List<Map<String, Object>> prescriptions = new ArrayList<>();
        // 配镜参数档案优先：开单页修改后自动保存到 lc_prescription，
        // 下次从会员选人时优先带出这份最新值，再回退历史订单里的验光列。
        if (prescriptionRepo != null) {
            for (com.lenscabin.common.entity.Prescription p
                    : prescriptionRepo.findByMemberIdOrderByCreatedAtDesc(m.getId())) {
                if (p == null || (p.getStoreId() != null && !p.getStoreId().equals(storeId))) continue;
                boolean any = p.getSphRight() != null || p.getSphLeft() != null
                        || p.getCylRight() != null || p.getCylLeft() != null
                        || p.getAxisRight() != null || p.getAxisLeft() != null
                        || p.getPdRight() != null || p.getPdLeft() != null;
                if (!any) continue;
                Map<String, Object> rx = new LinkedHashMap<>();
                rx.put("source", "PROFILE");
                rx.put("updatedAt", p.getUpdatedAt() == null ? null : p.getUpdatedAt().toString());
                rx.put("leftSph", p.getSphLeft());
                rx.put("leftCyl", p.getCylLeft());
                rx.put("leftAxis", p.getAxisLeft());
                rx.put("leftPd", p.getPdLeft());
                rx.put("rightSph", p.getSphRight());
                rx.put("rightCyl", p.getCylRight());
                rx.put("rightAxis", p.getAxisRight());
                rx.put("rightPd", p.getPdRight());
                prescriptions.add(rx);
            }
        }
        for (SpectacleOrder o : orders) {
            orderList.add(fullOrder(o));
            if (o.getActualPayAmount() != null) totalSales = totalSales.add(o.getActualPayAmount());
            // 验光处置单：只有真有值才产出条目（生产 90 单里仅 2 单有）
            Map<String, Object> rx = prescriptionOf(o);
            if (rx != null) prescriptions.add(rx);
        }
        info.put("orders", orderList);
        info.put("prescriptions", prescriptions);
        info.put("totalSales", totalSales);
        r.put("member", info);
        return r;
    }

    // =================================================================
    // 加工台
    // =================================================================

    /**
     * 加工台队列
     * GET /merchant/api/app/processing?processingStatus=
     */
    /** 已取消 / 已退款 / 已关闭都算废单：不进待办，也不进加工台。 */
    private boolean isDeadOrder(SpectacleOrder o) {
        if (o == null) return false;
        String st = o.getStatus();
        return "CANCELLED".equals(st) || "REFUNDED".equals(st) || "CLOSED".equals(st);
    }

    @GetMapping("/processing")
    public Map<String, Object> processing(@RequestParam(required = false) String processingStatus,
                                          @RequestParam(defaultValue = "0") int page,
                                          @RequestParam(defaultValue = "20") int size) {
        Long storeId = requireStore();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);

        // ---- 2026-11-09 P1-3：改真分页 ----
        // 原来把全店订单（或该状态全部订单）拉进内存，再算分组计数 + subList 切片。
        // 现在基础范围下沉成 Specification，计数走 count、列表走 findAll(spec, pageable)，
        // 只取当前页 20 条。返回结构（success/counts/outsourcedCount/total/list）未变。
        final String wanted = (processingStatus != null && !processingStatus.isEmpty()
                && !"ALL".equalsIgnoreCase(processingStatus)) ? processingStatus : null;

        Specification<SpectacleOrder> base = (root, q, cb) -> {
            List<Predicate> conds = new ArrayList<>();
            conds.add(cb.equal(root.get("storeId"), storeId));
            if (wanted != null) {
                conds.add(cb.equal(root.get("processingStatus"), wanted));
            } else {
                // 加工台只关心进了加工流程的单
                conds.add(cb.isNotNull(root.get("processingStatus")));
                conds.add(cb.not(root.get("processingStatus").in("SHIPPED", "已发货")));
            }
            // 2026-12-01：已取消/已退款/已关闭的单不进加工台。
            // status 可能为 null，NOT IN 遇 null 会被判 UNKNOWN，故显式放行 null。
            conds.add(cb.or(
                    cb.isNull(root.get("status")),
                    cb.not(root.get("status").in("CANCELLED", "REFUNDED", "CLOSED"))));
            return cb.and(conds.toArray(new Predicate[0]));
        };

        // 分组计数（口径与列表一致：在当前筛选范围内分状态数）
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (String st : new String[]{"PENDING", "SENT", "ACCEPTED", "PROCESSING", "QC", "READY", "PRESCRIPTION_PENDING"}) {
            counts.put(st, (int) orderRepo.count((root, q, cb) -> cb.and(
                    base.toPredicate(root, q, cb),
                    cb.equal(root.get("processingStatus"), st))));
        }
        r.put("counts", counts);
        r.put("outsourcedCount", (int) orderRepo.count((root, q, cb) -> cb.and(
                base.toPredicate(root, q, cb),
                cb.isTrue(root.get("outsourced")))));

        Page<SpectacleOrder> pg = orderRepo.findAll(base, pageRequest(page, size, "createdAt"));
        List<Map<String, Object>> list = new ArrayList<>();
        for (SpectacleOrder o : pg.getContent()) list.add(fullOrder(o));
        r.put("total", pg.getTotalElements());
        r.put("list", list);
        return r;
    }

    /**
     * 定制眼镜生产过程（小程序后台专用，仅本店）
     * GET /merchant/api/app/custom-production?status=&processingStatus=&keyword=&page=&size=
     *
     * <p>只返回命中「定制眼镜」商品的订单（is_custom_order=1），节点时间线全部取自订单已有真实字段
     * （createdAt / processingStatus / processingStartAt / processingEndAt / processorName / outsourcedTo），
     * 没有独立时间戳的节点如实留空，绝不编造进度时间。</p>
     */
    @GetMapping("/custom-production")
    public Map<String, Object> customProduction(@RequestParam(required = false) String status,
                                                @RequestParam(required = false) String processingStatus,
                                                @RequestParam(required = false) String keyword,
                                                @RequestParam(defaultValue = "0") int page,
                                                @RequestParam(defaultValue = "20") int size) {
        Long storeId = requireStore();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);

        final String st = (status != null && !status.isEmpty() && !"ALL".equalsIgnoreCase(status)) ? status : null;
        final String ps = (processingStatus != null && !processingStatus.isEmpty()
                && !"ALL".equalsIgnoreCase(processingStatus)) ? processingStatus : null;
        final String kw = (keyword != null && !keyword.trim().isEmpty()) ? keyword.trim() : null;

        Specification<SpectacleOrder> base = (root, q, cb) -> {
            List<Predicate> conds = new ArrayList<>();
            conds.add(cb.equal(root.get("storeId"), storeId));
            conds.add(cb.isTrue(root.get("isCustomOrder")));
            conds.add(cb.or(
                    cb.isNull(root.get("status")),
                    cb.not(root.get("status").in("CANCELLED", "REFUNDED", "CLOSED"))));
            return cb.and(conds.toArray(new Predicate[0]));
        };
        // 汇总口径不受筛选影响，全部下推到 SQL count
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("total", (int) orderRepo.count(base));
        counts.put("processing", (int) orderRepo.count(base.and((root, q, cb) ->
                cb.equal(root.get("processingStatus"), "PROCESSING"))));
        counts.put("ready", (int) orderRepo.count(base.and((root, q, cb) ->
                cb.or(cb.equal(root.get("processingStatus"), "READY"),
                        cb.equal(root.get("status"), "SHIPPED")))));

        Specification<SpectacleOrder> spec = base.and((root, q, cb) -> {
            List<Predicate> conds = new ArrayList<>();
            if (st != null) conds.add(cb.equal(root.get("status"), st));
            if (ps != null) conds.add(cb.equal(root.get("processingStatus"), ps));
            if (kw != null) {
                String like = "%" + escapeLike(kw.toLowerCase()) + "%";
                conds.add(cb.or(
                        cb.like(cb.lower(root.get("orderNo").as(String.class)), like, '\\'),
                        cb.like(cb.lower(root.get("consumerName").as(String.class)), like, '\\'),
                        cb.like(cb.lower(root.get("consumerPhone").as(String.class)), like, '\\'),
                        cb.like(cb.lower(root.get("frameName").as(String.class)), like, '\\'),
                        cb.like(cb.lower(root.get("lensName").as(String.class)), like, '\\')));
            }
            return conds.isEmpty() ? cb.conjunction() : cb.and(conds.toArray(new Predicate[0]));
        });

        long total = orderRepo.count(spec);
        Pageable pageable = pageRequest(page, size, "createdAt");
        List<Map<String, Object>> list = new ArrayList<>();
        for (SpectacleOrder o : orderRepo.findAll(spec, pageable).getContent()) {
            Map<String, Object> m = fullOrder(o);
            m.put("steps", productionSteps(o));
            list.add(m);
        }
        r.put("total", total);
        r.put("page", pageable.getPageNumber());
        r.put("size", pageable.getPageSize());
        r.put("counts", counts);
        r.put("list", list);
        return r;
    }

    /** 定制订单生产过程节点：只用订单真实字段，未记录时间/加工人的节点留空。 */
    private List<Map<String, Object>> productionSteps(SpectacleOrder o) {
        String ps = o.getProcessingStatus() == null ? "" : o.getProcessingStatus();
        String st = o.getStatus() == null ? "" : o.getStatus();
        boolean delivered = "SHIPPED".equals(st) || "ARRIVED".equals(st)
                || "PICKED_UP".equals(st) || "COMPLETED".equals(st);
        boolean qcDone = "READY".equals(ps) || delivered;
        boolean procDone = "PROCESSING".equals(ps) || "QC".equals(ps) || qcDone;
        boolean accepted = !ps.isEmpty() && !"PRESCRIPTION_PENDING".equals(ps);
        String actor = o.isOutsourced()
                ? (o.getOutsourcedTo() != null ? o.getOutsourcedTo() : "外发加工")
                : o.getProcessorName();
        String deliveredTime = o.getProcessingEndAt() != null ? o.getProcessingEndAt().toString()
                : (delivered && o.getUpdatedAt() != null ? o.getUpdatedAt().toString() : null);

        List<Map<String, Object>> steps = new ArrayList<>();
        steps.add(step("ORDERED", "门店下单", true, false, 0,
                o.getCreatedAt() == null ? null : o.getCreatedAt().toString(),
                o.getConsumerName() != null ? o.getConsumerName() : o.getStaffName()));
        steps.add(step("ACCEPTED", "商家接单排产", accepted, !accepted && !ps.isEmpty(), 20, null, null));
        steps.add(step("PROCESSING", "定制加工", procDone, "PROCESSING".equals(ps), 50,
                o.getProcessingStartAt() == null ? null : o.getProcessingStartAt().toString(), actor));
        steps.add(step("QC", "质检完成", qcDone, "QC".equals(ps), 80, null, null));
        steps.add(step("DELIVERED", "交付门店", delivered, "READY".equals(ps), 100, deliveredTime, null));
        return steps;
    }

    private Map<String, Object> step(String key, String label, boolean done, boolean active,
                                     int progress, String time, String actor) {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("key", key);
        s.put("label", label);
        s.put("done", done);
        s.put("active", active);
        s.put("progress", progress);
        s.put("time", time);
        s.put("actor", actor);
        return s;
    }

    // =================================================================
    // 售后
    // =================================================================

    /**
     * 售后列表
     * GET /merchant/api/app/refunds?status=
     */
    @GetMapping("/refunds")
    public Map<String, Object> refunds(@RequestParam(required = false) String status) {
        Long storeId = requireStore();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);

        List<StoreRefund> all = refundRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        if (status != null && !status.isEmpty() && !"ALL".equalsIgnoreCase(status)) {
            final String s = status;
            all = all.stream().filter(x -> s.equals(x.getStatus())).toList();
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (StoreRefund x : all) list.add(fullRefund(x));
        r.put("total", all.size());
        r.put("list", list);
        return r;
    }

    // =================================================================
    // 进销存（只读）—— 2026-11-09
    // =================================================================

    /**
     * 入库 / 出库 / 盘点单列表（只读）
     * GET /merchant/api/app/inventory/orders?type=IN|OUT|PD&amp;status=&amp;size=30
     *
     * <p><b>为什么只读</b>：这三张单据的「确认 / 驳回 / 完成」在 PC 端
     * （{@code MerchantInboundController} / {@code MerchantOutboundController} /
     * {@code MerchantStocktakeController}）都有完整链路，确认入库还要同时写库存与成本；
     * 出库必须绑加工单或报损单才能追溯账实差。App 端放一个「确认上架」按钮，
     * 就等于绕开 PC 那道复核闸——预览稿上确实有这两个按钮，这里<b>故意不做</b>，
     * 宁可让店员回电脑端点。
     *
     * <p><b>金额是成本金额</b>（{@code total_amount}），不是售价。成本口径不该让导购看，
     * 所以整节限 {@code OPERATOR}（MANAGER / STORE_ADMIN / FACTORY_ADMIN / OWNER / STAFF，不含 GUIDE）。
     *
     * <p>NULL 一律返回 null：{@code lc_inbound_order} 有历史单 {@code total_qty} 为空，
     * 前端显示「—」，不能拿 0 冒充「0 件」。
     */
    @RequireAppRole(RequireAppRole.Level.OPERATOR)
    @GetMapping("/inventory/orders")
    public Map<String, Object> inventoryOrders(@RequestParam(defaultValue = "IN") String type,
                                               @RequestParam(required = false) String status,
                                               @RequestParam(defaultValue = "30") int size) {
        Long storeId = requireStore();
        String t = (type == null || type.trim().isEmpty()) ? "IN" : type.trim().toUpperCase();
        int lim = Math.max(1, Math.min(size <= 0 ? 30 : size, 100));
        String st = (status == null || status.isEmpty() || "ALL".equalsIgnoreCase(status))
                ? null : status.trim().toUpperCase();

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("type", t);
        List<Map<String, Object>> list = new ArrayList<>();
        int pending = 0;

        if ("PD".equals(t)) {
            List<Stocktake> all = stocktakeRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            for (Stocktake x : all) {
                if ("DRAFT".equals(x.getStatus()) || "IN_PROGRESS".equals(x.getStatus())) pending++;
            }
            for (Stocktake x : all) {
                if (st != null && !st.equals(x.getStatus())) continue;
                if (list.size() >= lim) break;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", x.getId());
                m.put("no", x.getStocktakeNo());
                m.put("status", x.getStatus());
                m.put("kind", x.getStocktakeType());
                m.put("party", "FULL".equalsIgnoreCase(String.valueOf(x.getStocktakeType())) ? "全盘" : "抽盘");
                ItemSummary s = itemsSummary(x.getItems(), "productId");
                m.put("itemCount", s.count);
                m.put("itemsText", s.text);
                m.put("diff", s.diff);
                m.put("qty", null);
                m.put("amount", null);
                m.put("by", x.getStaffName());
                m.put("at", x.getCreatedAt() == null ? null : x.getCreatedAt().toString());
                list.add(m);
            }
            r.put("total", all.size());
        } else if ("OUT".equals(t)) {
            List<OutboundOrder> all = outboundRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            for (OutboundOrder x : all) {
                if ("PENDING".equals(x.getStatus())) pending++;
            }
            for (OutboundOrder x : all) {
                if (st != null && !st.equals(x.getStatus())) continue;
                if (list.size() >= lim) break;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", x.getId());
                m.put("no", x.getOrderNo());
                m.put("status", x.getStatus());
                m.put("kind", x.getOutboundType());
                // 出库必须挂单据：加工领用绑订单号，报损绑报损单。没绑就是数据问题，如实露出
                m.put("party", x.getRelatedOrderNo() == null || x.getRelatedOrderNo().isEmpty()
                        ? null : x.getRelatedOrderNo());
                ItemSummary s = itemsSummary(x.getItemsJson(), "id");
                m.put("itemCount", s.count);
                m.put("itemsText", s.text);
                m.put("diff", null);
                m.put("qty", x.getTotalQty());
                m.put("amount", x.getTotalAmount());
                m.put("by", x.getCreatedBy());
                m.put("at", x.getCreatedAt() == null ? null : x.getCreatedAt().toString());
                list.add(m);
            }
            r.put("total", all.size());
        } else {
            List<InboundOrder> all = inboundRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            for (InboundOrder x : all) {
                if ("PENDING".equals(x.getStatus())) pending++;
            }
            for (InboundOrder x : all) {
                if (st != null && !st.equals(x.getStatus())) continue;
                if (list.size() >= lim) break;
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", x.getId());
                m.put("no", x.getOrderNo());
                m.put("status", x.getStatus());
                m.put("kind", x.getInboundType());
                m.put("party", x.getSupplierName());
                ItemSummary s = itemsSummary(x.getItemsJson(), "id");
                m.put("itemCount", s.count);
                m.put("itemsText", s.text);
                m.put("diff", null);
                m.put("qty", x.getTotalQty());
                m.put("amount", x.getTotalAmount());
                m.put("by", x.getCreatedBy());
                m.put("at", x.getCreatedAt() == null ? null : x.getCreatedAt().toString());
                list.add(m);
            }
            r.put("total", all.size());
        }

        r.put("pending", pending);
        r.put("list", list);
        return r;
    }

    /**
     * 新建入库单单头元信息（2027-01-02 与电脑端 inbound-create.html 全量对齐）
     * <p>GET /merchant/api/app/inventory/inbound/meta
     * <p>返回服务器制单日期、当前采购人、本店员工、历史供应商（真实入库单去重）、
     * 本门店仓与入库方式四类。全部按当前登录门店隔离，不暴露总部仓库与其它门店数据。
     */
    @GetMapping("/inventory/inbound/meta")
    public Map<String, Object> inboundMeta() {
        Long storeId = requireStore();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("todayText", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd")));
        r.put("purchaser", MerchantAppContext.currentRealName());

        List<String> staff = new ArrayList<>();
        for (StoreStaff s : staffRepo.findByStoreIdOrderByCreatedAtDesc(storeId)) {
            String name = (s.getRealName() == null || s.getRealName().trim().isEmpty())
                    ? (s.getUsername() == null ? "" : s.getUsername().trim())
                    : s.getRealName().trim();
            if (!name.isEmpty() && !staff.contains(name)) staff.add(name);
        }
        r.put("staff", staff);

        List<String> suppliers = new ArrayList<>();
        for (InboundOrder o : inboundRepo.findByStoreIdOrderByCreatedAtDesc(storeId)) {
            String n = o.getSupplierName() == null ? "" : o.getSupplierName().trim();
            if (!n.isEmpty() && !suppliers.contains(n)) {
                suppliers.add(n);
                if (suppliers.size() >= 20) break;
            }
        }
        r.put("suppliers", suppliers);

        String storeName = "本门店仓";
        if (storeRepo != null) {
            Store st = storeRepo.findById(storeId).orElse(null);
            if (st != null && st.getStoreName() != null && !st.getStoreName().trim().isEmpty()) {
                storeName = st.getStoreName().trim();
            }
        }
        Map<String, Object> wh = new LinkedHashMap<>();
        wh.put("warehouseType", "STORE");
        wh.put("warehouseId", storeId);
        wh.put("warehouseName", storeName);
        r.put("warehouse", wh);

        String[][] typeDefs = {
            {"PURCHASE", "采购入库"},
            {"TRANSFER", "调拨入库"},
            {"RETURN", "退货入库"},
            {"STOCKTAKE_PROFIT", "盘盈入库"}
        };
        List<Map<String, Object>> types = new ArrayList<>();
        for (String[] d : typeDefs) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("value", d[0]);
            m.put("label", d[1]);
            types.add(m);
        }
        r.put("inboundTypes", types);
        return r;
    }

    // =================================================================
    // 员工 / 字典
    // =================================================================

    /**
     * 门店员工 + 导购档案（店长分配业绩时要用）
     * GET /merchant/api/app/staff
     */
    @GetMapping("/staff")
    public Map<String, Object> staff() {
        Long storeId = requireStore();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        List<Map<String, Object>> list = new ArrayList<>();
        for (StoreStaff s : staffRepo.findByStoreIdOrderByIdAsc(storeId)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("username", s.getUsername());
            m.put("realName", s.getRealName());
            m.put("role", s.getRole());
            m.put("phone", s.getPhone());
            m.put("status", s.getStatus());
            m.put("guideProfileId", s.getGuideProfileId());
            list.add(m);
        }
        r.put("list", list);
        return r;
    }

    /**
     * 快递公司字典（App 与后台读同一份，不各硬编码）
     * GET /merchant/api/app/express-companies
     */
    @GetMapping("/express-companies")
    public Map<String, Object> expressCompanies() {
        Long storeId = requireStore();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        List<Map<String, Object>> list = new ArrayList<>();
        Optional<StoreConfig> cfg = configRepo.findByStoreIdAndConfigKey(storeId, "express_companies");
        if (cfg.isPresent() && cfg.get().getConfigValue() != null) {
            try {
                com.fasterxml.jackson.databind.JsonNode arr = objectMapper.readTree(cfg.get().getConfigValue());
                for (com.fasterxml.jackson.databind.JsonNode n : arr) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("code", n.path("code").asText(null));
                    m.put("name", n.path("name").asText(null));
                    list.add(m);
                }
            } catch (Exception e) {
                // 字典解析失败不该让整个接口挂掉，返回空列表 + 明确错误
                r.put("message", "快递公司字典解析失败：" + e.getMessage());
            }
        }
        r.put("list", list);
        return r;
    }

    // =================================================================
    // 试戴记录操作（2026-10-18 补：App 原来调不通后台接口）
    //
    // 背景：App 前端一直调 /merchant/guide-orders/claim-tryon 和
    //       /merchant/guide-orders/tryon-unassigned-count，
    //       但那两个是**后台 session 接口**，App 走的是 token 鉴权 →
    //       生产实测返回 302（认领接口 500），功能实际是坏的。
    //       这里补 App 专用版本，鉴权与数据口径都跟 App 一致。
    //
    // 归因规则与后台完全一致（不重写成另一套规矩）：
    //   跨店拒绝 / 已归属他人不覆盖 / 认领失败不阻断开单。
    // =================================================================

    /**
     * 本店未归属的试戴记录数（记录页角标用）。
     * GET /merchant/api/app/tryon-unassigned-count
     */
    @GetMapping("/tryon-unassigned-count")
    public Map<String, Object> tryonUnassignedCount() {
        Long storeId = requireStore();
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            List<TryonRecord> list =
                    tryonRepo.findUnassignedByStoreId(storeId, org.springframework.data.domain.PageRequest.of(0, 100));
            r.put("success", true);
            r.put("count", list.size());
            // 满 100 就是「至少 100」，不假装精确
            r.put("capped", list.size() >= 100);
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "查询失败：" + e.getMessage());
        }
        return r;
    }

    /**
     * 认领 / 分配试戴记录。
     * POST /merchant/api/app/tryon/claim   body: {tryonRecordId, guideId?}
     *
     * <p>guideId 不传 = 认领为自己名下；传了 = 店长指定给某导购。
     * 非店长不能指定别人（那是替别人决定业绩）。
     */
    @PostMapping("/tryon/claim")
    public Map<String, Object> claimTryon(@RequestBody Map<String, Object> body) {
        Long storeId = requireStore();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        try {
            Long tryonRecordId = body.get("tryonRecordId") == null ? null
                    : Long.valueOf(body.get("tryonRecordId").toString().trim());
            if (tryonRecordId == null) {
                r.put("message", "缺少试戴记录编号");
                return r;
            }
            Long myGuideId = MerchantAppContext.currentGuideProfileId();
            Long requested = body.get("guideId") == null || body.get("guideId").toString().trim().isEmpty()
                    ? null : Long.valueOf(body.get("guideId").toString().trim());

            // ---- 先查记录，再谈权限 ----
            // 2026-10-18 修正：原先先判「你有没有导购档案」，再去查记录，
            // 导致传一个根本不存在的 tryonRecordId，回报的还是「你还没有导购档案」——
            // 报错信息与真实原因无关，会把排查带偏。
            TryonRecord rec = tryonRepo.findById(tryonRecordId).orElse(null);
            if (rec == null) {
                r.put("message", "试戴记录不存在");
                return r;
            }
            if (storeId != null && rec.getStoreId() != null && !storeId.equals(rec.getStoreId())) {
                r.put("message", "这条记录不属于本店，不能认领");
                return r;
            }

            Long targetGuideId;
            String mode;
            if (requested == null) {
                if (myGuideId == null) {
                    r.put("message", "你还没有导购档案，无法认领业绩");
                    return r;
                }
                targetGuideId = myGuideId;
                mode = "CLAIM";
            } else {
                if (!requested.equals(myGuideId) && !isStoreManager()) {
                    r.put("message", "只有店长可以分配给其他导购");
                    return r;
                }
                targetGuideId = requested;
                mode = "ASSIGN";
            }

            // 指定的目标必须真属于本店，否则能把别家店的业绩算到自己头上
            GuideProfile target = guideRepo.findById(targetGuideId).orElse(null);
            if (target == null || (storeId != null && target.getStoreId() != null
                    && !storeId.equals(target.getStoreId()))) {
                r.put("message", "该导购不属于本店");
                return r;
            }

            if (rec.getGuideId() != null && !rec.getGuideId().equals(targetGuideId)) {
                r.put("message", "这条记录已归属其他导购，不能重复认领");
                return r;
            }
            rec.setGuideId(targetGuideId);
            tryonRepo.save(rec);
            r.put("success", true);
            r.put("message", "CLAIM".equals(mode) ? "已认领，业绩归到你名下" : "已分配给该导购");
            r.put("mode", mode);
            r.put("tryonRecordId", rec.getId());
            r.put("guideId", targetGuideId);
        } catch (NumberFormatException e) {
            r.put("message", "参数格式不正确");
        } catch (Exception e) {
            r.put("message", "认领失败：" + e.getMessage());
        }
        return r;
    }

    /**
     * 查本店顾客（开单时带出顾客信息）。
     * GET /merchant/api/app/members?keyword=
     *
     * <p>原来 App 调的是后台 /merchant/guide-orders/search-member，同样是 session 接口调不通。
     *
     * <p><b>2026-10-19 改（用户反馈"登录后查不到顾客"）</b>：
     * <ul>
     *   <li>原来只匹配手机号（{@code phone.contains(kw)}），搜「王芳」「Alan」一律 0 条——
     *       店员脑子里记的是人名不是号码。</li>
     *   <li>空关键词直接返回空列表，搜不了全店顾客。</li>
     *   <li>库里存在不少 name/phone 为空的脏记录，直接返回 null 前端显示空白。</li>
     * </ul>
     * 现在：姓名 + 手机号 + 微信昵称一起匹配；空关键词返回本店最近到店顾客；
     * 空名字用手机号兜底显示。
     */
    @GetMapping("/members")
    public Map<String, Object> searchMember(
            @RequestParam(name = "keyword", required = false) String keyword,
            // 兼容旧参数名 phone=（前端历史调用）
            @RequestParam(name = "phone", required = false) String legacyPhone) {
        Long storeId = requireStore();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        try {
            String kw = (keyword != null && !keyword.trim().isEmpty()) ? keyword.trim()
                    : (legacyPhone != null ? legacyPhone.trim() : "");
            List<StoreMember> all = memberRepo.findByStoreId(storeId);
            List<StoreMember> matched = new ArrayList<>();
            for (StoreMember m : all) {
                if (kw.isEmpty()) {
                    // 空关键词：不搜，直接给本店顾客（按最近到店排序在后面统一做）
                    matched.add(m);
                    continue;
                }
                // 姓名 / 手机号 / 微信昵称 任一命中即可 —— 店员用哪个键找都说得通
                // MEMBER-NAME-003：姓名改用降级后的显示名匹配，name 为空时也能按昵称/尾号搜到
                boolean hit = (m.getPhone() != null && m.getPhone().contains(kw))
                        || MemberNames.of(m).contains(kw)
                        || (m.getWechatNickname() != null && m.getWechatNickname().contains(kw));
                if (hit) matched.add(m);
            }

            // ★ 排序：下过单的排前面（按最近下单时间），没下过的排后面（按最后到店时间）。
            //   2026-11-09（P1-3 配套）：原来无论搜什么词都把全店订单拉一遍归组，纯属白打库。
            //   现在只查「本轮匹配到的顾客手机号」对应的订单；手机号集合过大（>200）时退回全量，
            //   避免 IN 子句膨胀反而变成新的慢查询。排序语义与原来完全一致（按时间倒序，首条即最新）。
            java.util.Map<String, java.time.LocalDateTime> lastOrderAt = new java.util.HashMap<>();
            List<String> matchedPhones = matched.stream()
                    .map(StoreMember::getPhone)
                    .filter(ph -> ph != null && !ph.isEmpty())
                    .distinct()
                    .toList();
            List<SpectacleOrder> ordersForSort;
            if (!matchedPhones.isEmpty() && matchedPhones.size() <= 200) {
                ordersForSort = orderRepo.findAll((root, q, cb) -> cb.and(
                        cb.equal(root.get("storeId"), storeId),
                        root.get("consumerPhone").in(matchedPhones)),
                        Sort.by(Sort.Direction.DESC, "createdAt"));
            } else if (matchedPhones.isEmpty()) {
                ordersForSort = List.of();          // 一个带手机号的顾客都没有，查了必空
            } else {
                ordersForSort = orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            }
            for (SpectacleOrder so : ordersForSort) {
                String ph = so.getConsumerPhone();
                if (ph == null || ph.isEmpty()) continue;
                lastOrderAt.putIfAbsent(ph, so.getCreatedAt());
            }
            matched.sort((a, b) -> {
                java.time.LocalDateTime ta = lastOrderAt.get(a.getPhone() == null ? "" : a.getPhone());
                java.time.LocalDateTime tb = lastOrderAt.get(b.getPhone() == null ? "" : b.getPhone());
                if (ta != null && tb != null) return tb.compareTo(ta);
                if (ta != null) return -1;            // 下过单的在前
                if (tb != null) return 1;
                java.time.LocalDateTime va = a.getLastVisitAt(), vb = b.getLastVisitAt();
                if (va != null && vb != null) return vb.compareTo(va);
                if (va != null) return -1;
                if (vb != null) return 1;
                return Long.compare(
                        b.getId() == null ? 0 : b.getId(), a.getId() == null ? 0 : a.getId());
            });

            List<Map<String, Object>> list = new ArrayList<>();
            for (StoreMember m : matched) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("id", m.getId());
                o.put("userId", m.getUserId());
                // 空名兜底：给「手机号」或「未命名顾客」，不把 null 抛给前端
                String disp = MemberNames.of(m);   // MEMBER-NAME-002：真名 → 昵称 → 尾号 → 未命名顾客
                o.put("name", disp);
                o.put("nameSource", MemberNames.source(m));
                o.put("rawName", m.getName());          // 原始值，前端要区分就自己判断
                o.put("phone", m.getPhone());
                o.put("channel", m.getChannel());
                o.put("memberLevel", m.getMemberLevel());
                o.put("lastVisitAt", m.getLastVisitAt() == null ? null : m.getLastVisitAt().toString());
                java.time.LocalDateTime lo = lastOrderAt.get(m.getPhone() == null ? "" : m.getPhone());
                o.put("lastOrderAt", lo == null ? null : lo.toString());
                // ★ 2026-10-20 新增：赠送余额 + 积分余额，供结算区显示。
                //   钱包表生产 0 行（盲盒未启用，从没发放过赠送余额）→ 如实给 0，不返 null。
                //   points 生产有 7 条 0、5 条 NULL；用户拍板 NULL 按 0 显示。
                try {
                    MemberWallet w = walletService.getByStore(m.getId(), storeId);
                    o.put("bonusBalance", (w == null || w.getBonusBalance() == null)
                            ? BigDecimal.ZERO : w.getBonusBalance());
                    o.put("totalBalance", (w == null || w.getTotalBalance() == null)
                            ? BigDecimal.ZERO : w.getTotalBalance());
                } catch (Exception we) {
                    o.put("bonusBalance", BigDecimal.ZERO);
                    o.put("totalBalance", BigDecimal.ZERO);
                }
                o.put("points", m.getPoints() == null ? BigDecimal.ZERO
                        : new BigDecimal(m.getPoints()));
                list.add(o);
                if (list.size() >= 20) break;   // 别把整店会员一次吐给 App
            }
            r.put("list", list);
            r.put("total", list.size());
            r.put("keyword", kw);
            r.put("isRecent", kw.isEmpty());    // 前端据此显示"最近到店"标题而不是"搜索结果"
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "查询失败：" + e.getMessage());
        }
        return r;
    }

    // =================================================================
    // 内部工具
    // =================================================================

    /** 单据行摘要（入库/出库的 items_json、盘点的 items 都是 JSON 数组，只是键名不同） */
    private static final class ItemSummary {
        final int count;
        final String text;
        final Integer diff;   // 只有盘点有；其它单据为 null（不是 0）
        ItemSummary(int count, String text, Integer diff) {
            this.count = count;
            this.text = text;
            this.diff = diff;
        }
    }

    /**
     * 把单据里的 items JSON 数组压成「前两条名称 + 共 N 种」和条数。
     *
     * <p>为什么容错到不抛：items_json 是历史字段，早期单据可能为空串或非法 JSON。
     * 列表接口不该因为一条脏数据整页 500 —— 解析失败就返回 0 条摘要，行照常显示，
     * 让店长看到「这张单没有明细」这个事实，而不是白屏。
     *
     * @param idField 盘点用 {@code productId}，入库/出库用 {@code id}；当前只用于兜底命名
     */
    private ItemSummary itemsSummary(String json, String idField) {
        if (json == null || json.trim().isEmpty()) return new ItemSummary(0, "", null);
        try {
            var arr = objectMapper.readTree(json);
            if (arr == null || !arr.isArray()) return new ItemSummary(0, "", null);
            int n = arr.size();
            StringBuilder sb = new StringBuilder();
            Integer diffSum = null;
            for (int i = 0; i < n; i++) {
                var node = arr.get(i);
                if (node == null || node.isNull()) continue;
                if (node.has("diff") && !node.get("diff").isNull()) {
                    if (diffSum == null) diffSum = 0;
                    diffSum += node.get("diff").asInt();
                }
                if (i >= 2) continue;                       // 只取前两条做摘要
                String name = node.hasNonNull("name") ? node.get("name").asText()
                        : (node.hasNonNull(idField) ? "商品#" + node.get(idField).asText() : null);
                if (name == null || name.isEmpty()) continue;
                if (sb.length() > 0) sb.append('、');
                sb.append(name);
            }
            if (sb.length() > 0 && n > 2) sb.append(" 等 ").append(n).append(" 种");
            return new ItemSummary(n, sb.toString(), diffSum);
        } catch (Exception e) {
            return new ItemSummary(0, "", null);
        }
    }

    /** 当前登录人是否是店长/管理员（可分配业绩给他人） */
    private boolean isStoreManager() {
        String role = MerchantAppContext.currentRole();
        return "MANAGER".equals(role) || "STORE_ADMIN".equals(role)
                || "FACTORY_ADMIN".equals(role) || "OWNER".equals(role);
    }

    /** 取当前门店；取不到直接抛 401（理论上拦截器已挡住，这里是双保险） */
    private Long requireStore() {
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            throw new IllegalStateException("未登录或门店信息缺失");
        }
        return storeId;
    }

    /**
     * 分页参数归一化（2026-11-09 P1-3 配套）。
     *
     * <p>原来 subList 那套对 size=0 / 负数 / 超大值是「静默返回空或全量」，
     * 换成 PageRequest 后会直接抛 IllegalArgumentException，所以必须在入口夹紧：
     * <ul>
     *   <li>{@code size <= 0} → 20（默认页大小，不能让一次误传把页面变空）</li>
     *   <li>{@code size > 500} → 500。**上限取 500 不是随手定的**：开单页
     *       {@code order.html} 用 {@code size=500} 一次拉本店全部历史订单，
     *       在前端按手机号过滤算「该顾客历史成交价」，夹到更小会静默截断历史价。
     *       （已知遗留：门店总单量超过 500 后那份历史价本身会漏，属前端设计问题，
     *       真到那天应改成按手机号+商品精确查接口，不要继续放大 size。）</li>
     *   <li>{@code page < 0} → 0</li>
     * </ul>
     * 排序恒定 {@code <field> desc, id desc}：只按时间排时同秒订单顺序不稳定，
     * 翻页会出现「上一页最后一条 = 下一页第一条」或漏条。
     */
    private Pageable pageRequest(int page, int size, String sortField) {
        int sz = size <= 0 ? 20 : Math.min(size, 500);
        int pg = Math.max(0, page);
        return PageRequest.of(pg, sz,
                Sort.by(Sort.Direction.DESC, sortField).and(Sort.by(Sort.Direction.DESC, "id")));
    }

    /**
     * LIKE 通配符转义（2026-11-09 P1-3 配套）。
     *
     * <p>原实现在 Java 里 {@code String.contains}，是纯字面匹配；
     * 下推成 SQL LIKE 之后 {@code %} 和 {@code _} 会变成通配符 ——
     * 搜「_」或「%」会命中全表。这里按 MySQL 默认转义符 {@code \} 处理，
     * 配合 CriteriaBuilder.like(..., '\\') 使用。
     */
    private static String escapeLike(String kw) {
        return kw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** 订单简要信息（待办卡片用） */
    private Map<String, Object> briefOrder(SpectacleOrder o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", o.getId());
        m.put("orderNo", o.getOrderNo());
        m.put("consumerName", o.getConsumerName());
        m.put("consumerPhone", o.getConsumerPhone());
        m.put("totalAmount", o.getTotalAmount());
        m.put("actualPayAmount", o.getActualPayAmount());
        m.put("status", o.getStatus());
        m.put("processingStatus", o.getProcessingStatus());
        m.put("createdAt", o.getCreatedAt() == null ? null : o.getCreatedAt().toString());
        m.put("frameName", o.getFrameName());
        m.put("lensName", o.getLensName());
        // 待办卡片要显示「验光处置单未录入」还是度数，就必须把验光处置单带出来。
        // 库里没有独立验光处置单表，这 8 列平铺在订单表上；全为 null 时前端显「验光处置单未录入」。
        m.put("leftSph", o.getLeftSph());
        m.put("leftCyl", o.getLeftCyl());
        m.put("leftAxis", o.getLeftAxis());
        m.put("leftPd", o.getLeftPd());
        m.put("rightSph", o.getRightSph());
        m.put("rightCyl", o.getRightCyl());
        m.put("rightAxis", o.getRightAxis());
        m.put("rightPd", o.getRightPd());
        // 加工完成时间：待取镜卡片显示"制作完成 xx"
        m.put("processingEndAt", o.getProcessingEndAt() == null ? null : o.getProcessingEndAt().toString());
        m.put("updatedAt", o.getUpdatedAt() == null ? null : o.getUpdatedAt().toString());
        return m;
    }

    /** 订单完整信息 */
    private Map<String, Object> fullOrder(SpectacleOrder o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", o.getId());
        m.put("orderNo", o.getOrderNo());
        m.put("consumerName", o.getConsumerName());
        m.put("consumerPhone", o.getConsumerPhone());
        m.put("totalAmount", o.getTotalAmount());
        m.put("actualPayAmount", o.getActualPayAmount());
        m.put("discountAmount", o.getDiscountAmount());
        m.put("discountRate", o.getDiscountRate());
        m.put("firstOrderDiscount", o.getFirstOrderDiscount());
        m.put("processingFee", o.getProcessingFee());
        m.put("status", o.getStatus());
        m.put("orderSource", o.getOrderSource());
        m.put("channelType", o.getChannelType());
        m.put("paymentMethod", o.getPaymentMethod());
        m.put("pickupMethod", o.getPickupMethod());
        m.put("deliveryMode", o.getDeliveryMode());
        m.put("expressCompany", o.getExpressCompany());
        m.put("expressNo", o.getExpressNo());
        m.put("receiverName", o.getReceiverName());
        m.put("receiverPhone", o.getReceiverPhone());
        m.put("receiverAddress", o.getReceiverAddress());
        m.put("urgent", o.getUrgent());
        m.put("memberId", o.getMemberId());
        m.put("staffName", o.getStaffName());
        m.put("guideId", o.getGuideId());
        m.put("tryonRecordId", o.getTryonRecordId());
        m.put("frameId", o.getFrameId());
        m.put("frameName", o.getFrameName());
        m.put("framePrice", o.getFramePrice());
        m.put("lensId", o.getLensId());
        m.put("lensName", o.getLensName());
        m.put("lensPrice", o.getLensPrice());
        m.put("lensSpecs", o.getLensSpecs());
        m.put("notes", o.getNotes());
        m.put("createdAt", o.getCreatedAt() == null ? null : o.getCreatedAt().toString());
        m.put("payTime", o.getPayTime() == null ? null : o.getPayTime().toString());

        // 加工相关
        m.put("processingStatus", o.getProcessingStatus());
        m.put("processingProgress", o.getProcessingProgress());
        m.put("processingNode", o.getProcessingNode());
        m.put("processorName", o.getProcessorName());
        m.put("processorStaffId", o.getProcessorStaffId());
        m.put("processWage", o.getProcessWage());
        m.put("outsourced", o.isOutsourced());
        m.put("outsourcedTo", o.getOutsourcedTo());
        m.put("outsourceCost", o.getOutsourceCost());
        m.put("outsourceReason", o.getOutsourceReason());
        m.put("processMachineNo", o.getProcessMachineNo());
        m.put("processCenterThickness", o.getProcessCenterThickness());
        m.put("processEdgeThickness", o.getProcessEdgeThickness());
        m.put("processingStartAt", o.getProcessingStartAt() == null ? null : o.getProcessingStartAt().toString());
        m.put("processingEndAt", o.getProcessingEndAt() == null ? null : o.getProcessingEndAt().toString());
        m.put("isCustomOrder", Boolean.TRUE.equals(o.getIsCustomOrder()));

        // 验光处置单：8 个平铺列（库里 90 单只有 2 单有值，其余为 null）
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

    /** 订单明细（发货拣货扫码用）
     *
     * <p>★ 2026-10-22 修：明细外键在两条链路语义不同 ——
     * 手动开单（MerchantAppWriteController）挂 <b>lc_spectacle_order.id</b>，
     * AI 开单与部分历史链路挂 <b>同号 lc_order.id</b>。本接口原先只用配镜单 id 查，
     * 导致后者（生产实测 11 单，如 LC17894466838661001 / API1790693388291）在 App 详情与
     * 发货拣货里明细为空 —— 店员扫码拣不到货。
     * 这里做读端兜底：先按配镜单 id 查，为空再按 order_no 找同号 lc_order 的明细。
     * 只在"配镜单查不到"时才兜底，不动写入语义、不改历史数据，新旧订单都能查到。</p>
     */
    private List<Map<String, Object>> itemsOf(SpectacleOrder o) {
        if (o == null || o.getId() == null) return Collections.emptyList();
        List<OrderItem> rows = itemRepo.findByOrderId(o.getId());
        if (rows.isEmpty() && o.getOrderNo() != null && siteOrderRepo != null) {
            Order site = siteOrderRepo.findByOrderNo(o.getOrderNo()).orElse(null);
            if (site != null && site.getId() != null) rows = itemRepo.findByOrderId(site.getId());
        }
        List<Map<String, Object>> list = new ArrayList<>();
        for (OrderItem it : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", it.getId());
            m.put("itemType", it.getItemType());
            m.put("frameId", it.getFrameId());
            m.put("frameName", it.getFrameName());
            m.put("frameImage", it.getFrameImage());
            m.put("lensId", it.getLensId());
            m.put("lensName", it.getLensName());
            m.put("material", it.getMaterial());
            m.put("quantity", it.getQuantity());
            m.put("price", it.getPrice());
            m.put("subtotal", it.getSubtotal());
            list.add(m);
        }
        return list;
    }

    /** 售后简要（待办卡片用） */
    private Map<String, Object> briefRefund(StoreRefund x) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", x.getId());
        m.put("customerName", x.getCustomerName());
        m.put("customerPhone", x.getCustomerPhone());
        m.put("refundType", x.getRefundType());
        m.put("afterSaleType", x.getAfterSaleType());
        m.put("refundAmount", x.getRefundAmount());
        m.put("status", x.getStatus());
        m.put("createdAt", x.getCreatedAt() == null ? null : x.getCreatedAt().toString());
        m.put("orderId", x.getOrderId());
        // 售后表**没有自己的单号列**（只有退货运单号 return_express_no），
        // 所以店员唯一能对上的标识是「关联订单号」。这里按 orderId 反查一次。
        if (x.getOrderId() != null) {
            orderRepo.findById(x.getOrderId())
                    .ifPresent(o -> m.put("orderNo", o.getOrderNo()));
        }
        // 原因也带出来，待办卡片要显示"为什么退"
        m.put("reason", x.getReason());
        return m;
    }

    /** 售后完整（关联订单用 SpectacleOrderRepository —— 历史 P0 就是这里错用 lc_order） */
    private Map<String, Object> fullRefund(StoreRefund x) {
        Map<String, Object> m = briefRefund(x);
        m.put("orderId", x.getOrderId());
        m.put("reason", x.getReason());
        m.put("rejectReason", x.getRejectReason());
        m.put("handledBy", x.getHandledBy());
        m.put("orderSource", x.getOrderSource());
        m.put("remakeCount", x.getRemakeCount());
        m.put("warrantyStatus", x.getWarrantyStatus());
        m.put("returnExpressCompany", x.getReturnExpressCompany());
        m.put("returnExpressNo", x.getReturnExpressNo());
        m.put("returnShippedAt", x.getReturnShippedAt() == null ? null : x.getReturnShippedAt().toString());
        m.put("returnReceivedAt", x.getReturnReceivedAt() == null ? null : x.getReturnReceivedAt().toString());
        m.put("platform", x.getPlatform());
        m.put("transactionId", x.getTransactionId());
        m.put("refundTransactionId", x.getRefundTransactionId());

        // 关联订单：必须用 SpectacleOrderRepository（lc_store_refund.order_id 指向它）
        SpectacleOrder so = x.getOrderId() == null ? null : orderRepo.findById(x.getOrderId()).orElse(null);
        if (so != null) {
            m.put("relatedOrderNo", so.getOrderNo());
            m.put("relatedOrderStatus", so.getStatus());
            m.put("relatedTotalAmount", so.getTotalAmount());
            m.put("relatedActualPayAmount", so.getActualPayAmount());
            m.put("relatedFrameName", so.getFrameName());
            m.put("relatedLensName", so.getLensName());
        } else {
            // 查不到就如实返回 null，不要编一个订单号
            m.put("relatedOrderNo", null);
            m.put("relatedOrderMissing", true);
        }
        return m;
    }

    /** 验光处置单条目：只有真有值才产出（没有值返回 null，不产出空条目） */
    private Map<String, Object> prescriptionOf(SpectacleOrder o) {
        boolean any = o.getLeftSph() != null || o.getRightSph() != null
                || o.getLeftCyl() != null || o.getRightCyl() != null
                || o.getLeftAxis() != null || o.getRightAxis() != null
                || o.getLeftPd() != null || o.getRightPd() != null;
        if (!any) return null;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("orderId", o.getId());
        m.put("orderNo", o.getOrderNo());
        m.put("createdAt", o.getCreatedAt() == null ? null : o.getCreatedAt().toString());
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

    /** 导购名（guide_id 为 null 时返回 null） */
    private String guideNameOf(Long guideId) {
        if (guideId == null) return null;
        GuideProfile g = guideRepo.findById(guideId).orElse(null);
        if (g == null) return null;
        Long staffId = g.getStaffId();
        if (staffId == null) return null;
        StoreStaff s = staffRepo.findById(staffId).orElse(null);
        return s == null ? null : s.getRealName();
    }

    /**
     * 是否镜片（三级判定，与 MerchantAppAiController.isLensProduct 同口径）：
     * ① type 明确 LENS → 镜片；② type 明确非空且非 LENS → 镜架；
     * ③ type 为空（生产 11 个 ACTIVE 商品有 10 个如此）→ 名称兜底优先，再用 product_category 英文码兜底。
     * 为什么名称优先于 product_category：名称是强语义（「老花镜」「护理液」「镜片」），
     * 而 product_category 是机器码（FRAME/LENS/FINISHED/CARE），两者冲突时以人写的中文名为准。
     */
    private boolean isLensProduct(MerchantProduct p) {
        if (p == null) return false;
        String t = p.getType() == null ? "" : p.getType().trim().toUpperCase();
        if ("LENS".equals(t)) return true;
        if (!t.isEmpty()) return false;
        if (nameLooksLens(p.getName())) return true;
        String pc = p.getProductCategory() == null ? "" : p.getProductCategory().trim().toUpperCase();
        return "LENS".equals(pc);
    }

    /**
     * 名称兜底判镜片：先排除表再白名单（顺序不能反）。
     * 中文名里「验光检查/镜盒/太阳镜/镜腿」都含「镜」字，用 contains("镜") 会全判错。
     */
    private boolean nameLooksLens(String nm) {
        if (nm == null) return false;
        String s = nm.trim();
        if (s.isEmpty()) return false;
        if (s.contains("镜片") || s.contains("镜架")) return s.contains("镜片") && !s.contains("镜架");
        if (s.contains("隐形") || s.contains("护理液") || s.contains("美瞳")) return true;
        if (s.contains("眼镜") || s.contains("墨镜") || s.contains("太阳镜")
                || s.contains("镜框") || s.contains("镜盒") || s.contains("镜布")
                || s.contains("镜链") || s.contains("镜腿")) return false;
        return s.contains("老花镜") || s.contains("远视镜") || s.contains("近视镜")
                || s.contains("护目镜") || s.contains("夜视镜");
    }

    private String clientIp(jakarta.servlet.http.HttpServletRequest request) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip != null && !ip.isBlank() && !"unknown".equalsIgnoreCase(ip)) {
            return ip.split(",")[0].trim();
        }
        String rip = request.getHeader("X-Real-IP");
        if (rip != null && !rip.isBlank() && !"unknown".equalsIgnoreCase(rip)) return rip;
        return request.getRemoteAddr();
    }
}

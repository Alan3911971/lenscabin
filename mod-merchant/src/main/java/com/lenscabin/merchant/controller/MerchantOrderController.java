package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.entity.TryonRecord;
import com.lenscabin.common.entity.OrderLog;
import com.lenscabin.common.entity.FissionMember;
import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.TryonRecordRepository;
import com.lenscabin.common.repository.PaymentRecordRepository;
import com.lenscabin.common.repository.OrderLogRepository;
import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.repository.FissionMemberRepository;
import com.lenscabin.common.repository.UserRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.OrderService;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 商家后台 — 订单管理
 */
@Controller
@RequestMapping("/merchant")
public class MerchantOrderController {

    private final SpectacleOrderRepository orderRepo;
    private final StoreRepository storeRepo;
    private final TryonRecordRepository tryonRepo;
    private final PaymentRecordRepository paymentRepo;
    private final OrderLogRepository orderLogRepo;
    private final FissionMemberRepository fissionMemberRepo;
    private final UserRepository userRepo;
    private final OrderService orderService;

    public MerchantOrderController(SpectacleOrderRepository orderRepo,
                                  StoreRepository storeRepo,
                                  TryonRecordRepository tryonRepo,
                                  PaymentRecordRepository paymentRepo,
                                  OrderLogRepository orderLogRepo,
                                  FissionMemberRepository fissionMemberRepo,
                                  UserRepository userRepo,
                                  OrderService orderService) {
        this.orderRepo = orderRepo;
        this.storeRepo = storeRepo;
        this.tryonRepo = tryonRepo;
        this.paymentRepo = paymentRepo;
        this.orderLogRepo = orderLogRepo;
        this.fissionMemberRepo = fissionMemberRepo;
        this.userRepo = userRepo;
        this.orderService = orderService;
    }

    /** 聚合统计用（订单页今日/本周/本月单量与成交额），只读查询，不参与实体写回 */
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;
    /**
     * 当前后台账号可见的门店集合（工厂管理员看本厂全部门店）。
     *
     * <p>2026-11-09：原来这里配 {@code orderRepo.findAll()} 把整张订单表读进内存再按门店过滤，
     * 是本后台最重的一处假分页——订单表只会越来越大，全表扫描迟早把页面拖死。
     * 现在门店范围与其余筛选条件一起下推成 {@link Specification}，列表走数据库分页，
     * 统计走同一份条件的聚合查询（口径与原来「在过滤结果上统计」完全一致）。
     */
    static Set<Long> visibleStoreIds(StoreRepository storeRepo) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        if (factoryId == null) return Collections.emptySet();
        /* 2026-12-02 二级分店数据隔离：
           个人开的二级分店（store_type 非 SELF）登录后只看自己店的单；
           母店（SELF，如 865 Demo门店-旗舰店）和厂商管理员仍看整个商家下所有门店。 */
        Long storeId = MerchantSessionUtils.currentStoreId();
        String role = MerchantSessionUtils.currentRole();
        if (storeId != null && !"FACTORY_ADMIN".equals(role)) {
            Store self = storeRepo.findById(storeId).orElse(null);
            if (self != null && !"SELF".equalsIgnoreCase(self.getStoreType())) {
                return new HashSet<>(Collections.singletonList(storeId));
            }
        }
        return storeRepo.findByFactoryId(factoryId).stream().map(Store::getId).collect(Collectors.toSet());
    }


    /**
     * 订单列表/导出/统计共用的筛选条件。
     *
     * <p>三个可变筛选项（subOrderType / processingStatus / hasPrescriptionService / groupStatus）
     * 原来只作用于列表、不作用于导出，所以这里做成可选参数，导出侧传 null 即保持原行为。
     */
    static Specification<SpectacleOrder> orderSpec(Set<Long> storeIds,
            String orderType, String orderSource, String status, String channelType,
            String keyword, String startDate, String endDate,
            String subOrderType, String processingStatus, String hasPrescriptionService, String groupStatus) {
        return (root, q, cb) -> {
            List<jakarta.persistence.criteria.Predicate> ps = new ArrayList<>();
            // 无可见门店时必须是空集，不能省掉这个条件（省掉等于全表）
            ps.add(storeIds.isEmpty() ? cb.disjunction() : root.get("storeId").in(storeIds));

            if (orderType != null && !orderType.isEmpty() && !"ALL".equals(orderType)) {
                ps.add(cb.equal(root.get("marketingType"), orderType));
            }
            if (orderSource != null && !orderSource.isEmpty()) {
                ps.add(cb.equal(root.get("orderSource"), orderSource));
            }
            if (status != null && !status.isEmpty()) {
                ps.add(cb.equal(root.get("status"), status));
            }
            if (channelType != null && !channelType.isEmpty()) {
                ps.add(cb.equal(root.get("channelType"), channelType));
            }
            if (subOrderType != null && !subOrderType.isEmpty()) {
                ps.add(cb.equal(root.get("subOrderType"), subOrderType));
            }
            if (processingStatus != null && !processingStatus.isEmpty()) {
                ps.add(cb.equal(root.get("processingStatus"), processingStatus));
            }
            if (hasPrescriptionService != null && !hasPrescriptionService.isEmpty()) {
                ps.add(cb.equal(root.get("hasPrescriptionService"), hasPrescriptionService));
            }
            if (groupStatus != null && !groupStatus.isEmpty()) {
                ps.add(cb.equal(root.get("groupStatus"), groupStatus));
            }
            if (keyword != null && !keyword.isEmpty()) {
                // 订单号 / 顾客名 / 手机号 任一命中。原实现是 Java 侧 toLowerCase().contains()，
                // 这里显式 LOWER(col) LIKE 复刻（不依赖表排序规则），% 和 _ 已转义成字面量。
                String like = "%" + escapeLike(keyword.trim().toLowerCase()) + "%";
                ps.add(cb.or(
                        cb.like(cb.lower(root.get("orderNo")), like, '\\'),
                        cb.like(cb.lower(root.get("consumerName")), like, '\\'),
                        cb.like(cb.lower(root.get("consumerPhone")), like, '\\')));
            }
            if (startDate != null && !startDate.isEmpty()) {
                ps.add(cb.greaterThanOrEqualTo(root.<LocalDateTime>get("createdAt"),
                        LocalDateTime.parse(startDate + "T00:00:00")));
            }
            if (endDate != null && !endDate.isEmpty()) {
                ps.add(cb.lessThanOrEqualTo(root.<LocalDateTime>get("createdAt"),
                        LocalDateTime.parse(endDate + "T23:59:59")));
            }
            return cb.and(ps.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
    }

    /** LIKE 里的 % 与 _ 必须转义，否则搜「_」会变成通配符（原 contains 是字面匹配） */
    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /**
     * 今日/本周/本月的单量与成交额，在「当前筛选结果」上统计（与原口径一致）。
     *
     * <p>用 {@link jakarta.persistence.criteria.CriteriaBuilder} 的 CASE 聚合一次查三组，
     * 避免过去那种把全部订单实体拉回 JVM 再 stream 过滤三次的写法。
     * 返回 6 个值：今日单量、今日金额、本周单量、本周金额、本月单量、本月金额。
     */
    static Object[] orderPeriodStats(jakarta.persistence.EntityManager em, Specification<SpectacleOrder> spec,
            LocalDateTime todayStart, LocalDateTime weekStart, LocalDateTime monthStart) {
        jakarta.persistence.criteria.CriteriaBuilder cb = em.getCriteriaBuilder();
        jakarta.persistence.criteria.CriteriaQuery<Object[]> cq = cb.createQuery(Object[].class);
        jakarta.persistence.criteria.Root<SpectacleOrder> root = cq.from(SpectacleOrder.class);
        jakarta.persistence.criteria.Predicate p = spec.toPredicate(root, cq, cb);
        if (p != null) cq.where(p);

        jakarta.persistence.criteria.Expression<LocalDateTime> createdAt = root.get("createdAt");
        jakarta.persistence.criteria.Expression<java.math.BigDecimal> amount = root.get("actualPayAmount");

        cq.multiselect(
                cb.sum(periodCount(cb, createdAt, todayStart)),
                cb.sum(periodAmount(cb, createdAt, amount, todayStart)),
                cb.sum(periodCount(cb, createdAt, weekStart)),
                cb.sum(periodAmount(cb, createdAt, amount, weekStart)),
                cb.sum(periodCount(cb, createdAt, monthStart)),
                cb.sum(periodAmount(cb, createdAt, amount, monthStart)));
        return em.createQuery(cq).getSingleResult();
    }

    private static jakarta.persistence.criteria.Expression<Long> periodCount(
            jakarta.persistence.criteria.CriteriaBuilder cb,
            jakarta.persistence.criteria.Expression<LocalDateTime> createdAt, LocalDateTime from) {
        return cb.<Long>selectCase().when(cb.greaterThanOrEqualTo(createdAt, from), 1L).otherwise(0L);
    }

    private static jakarta.persistence.criteria.Expression<java.math.BigDecimal> periodAmount(
            jakarta.persistence.criteria.CriteriaBuilder cb,
            jakarta.persistence.criteria.Expression<LocalDateTime> createdAt,
            jakarta.persistence.criteria.Expression<java.math.BigDecimal> amount, LocalDateTime from) {
        return cb.<java.math.BigDecimal>selectCase()
                .when(cb.greaterThanOrEqualTo(createdAt, from), amount)
                .otherwise(java.math.BigDecimal.ZERO);
    }

    private static long asLong(Object v) {
        return v instanceof Number n ? n.longValue() : 0L;
    }

    private static java.math.BigDecimal asAmount(Object v) {
        if (v instanceof java.math.BigDecimal b) return b;
        if (v instanceof Number n) return java.math.BigDecimal.valueOf(n.doubleValue());
        return java.math.BigDecimal.ZERO;
    }


    @GetMapping("/orders")
    public String orders(@RequestParam(required = false) String orderType,
                         @RequestParam(required = false) String orderSource,
                         @RequestParam(required = false) String status,
                         @RequestParam(required = false) String channelType,
                         @RequestParam(required = false) String subOrderType,
                         @RequestParam(required = false) String processingStatus,
                         @RequestParam(required = false) String lensType,
                         @RequestParam(required = false) String refractiveIndex,
                         @RequestParam(required = false) String hasPrescriptionService,
                         @RequestParam(required = false) String keyword,
                         @RequestParam(required = false) String startDate,
                         @RequestParam(required = false) String endDate,
                         @RequestParam(required = false) String groupStatus,
                         @RequestParam(required = false) String commissionStatus,
                         @RequestParam(required = false) Long storeId,
                         @RequestParam(defaultValue = "1") int page,
                         @RequestParam(defaultValue = "10") int size,
                         Model model) {
        Set<Long> storeIds = visibleStoreIds(storeRepo);
        Specification<SpectacleOrder> spec = orderSpec(storeIds, orderType, orderSource, status, channelType,
                keyword, startDate, endDate, subOrderType, processingStatus, hasPrescriptionService, groupStatus);
        // 2026-12-02 店主编号筛选：按门店归属看单，只在可见门店范围内生效
        if (storeId != null && storeIds.contains(storeId)) {
            final Long sid = storeId;
            spec = spec.and((root, q, cb) -> cb.equal(root.get("storeId"), sid));
        }
        // 店主编号（门店编号）映射：订单只存 storeId，列表要显示 865 / 866 这种编号
        List<Store> visibleStores = storeIds.isEmpty() ? List.of() : storeRepo.findAllById(storeIds);
        Map<Long, String> storeCodeMap = new HashMap<>();
        for (Store s : visibleStores) {
            storeCodeMap.put(s.getId(), s.getStoreCode() == null ? "" : s.getStoreCode());
        }

        int pageSize = size <= 0 ? 10 : Math.min(size, 500);
        int curPage = page < 1 ? 1 : page;

        // 2026-12-30 排序改为下单时间倒序：门店要看最新单，原来主键升序让 9 月演示单
        // 占满第 1 页，当天新单被挤到最后一页（用户反馈「线下消费订单没显示」）。
        // 次级键用 id DESC，避免同秒下单走不同索引时翻页顺序漂移（同一条出现在两页/漏条）。
        Page<SpectacleOrder> pg = orderRepo.findAll(spec,
                PageRequest.of(curPage - 1, pageSize,
                        Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"))));
        List<SpectacleOrder> pageList = pg.getContent();
        long total = pg.getTotalElements();
        int totalPages = pg.getTotalPages();

        // 销售统计数据（在「当前筛选结果」上统计，与原口径一致）
        LocalDateTime todayStart = LocalDateTime.now().toLocalDate().atStartOfDay();
        LocalDateTime weekStart = todayStart.minusDays(todayStart.getDayOfWeek().getValue() - 1);
        LocalDateTime monthStart = todayStart.withDayOfMonth(1);
        Object[] stats = orderPeriodStats(em, spec, todayStart, weekStart, monthStart);
        long todayCount = asLong(stats[0]);
        java.math.BigDecimal todayAmount = asAmount(stats[1]);
        long weekCount = asLong(stats[2]);
        java.math.BigDecimal weekAmount = asAmount(stats[3]);
        long monthCount = asLong(stats[4]);
        java.math.BigDecimal monthAmount = asAmount(stats[5]);

        // Compute receiveStatus for each order
        // 一次 IN 查回本页所有订单的支付流水，避免每行一次查询（原来一页 10 行 = 10 次）
        List<Long> pageOrderIds = pageList.stream().map(SpectacleOrder::getId).toList();
        Map<Long, List<PaymentRecord>> paymentsByOrder = pageOrderIds.isEmpty()
                ? Collections.emptyMap()
                : paymentRepo.findByOrderIdInOrderByCreatedAtDesc(pageOrderIds).stream()
                        .collect(Collectors.groupingBy(PaymentRecord::getOrderId));
        /* 2026-12-17：付款方式 / 支付时间补全。
           订单主表 lc_spectacle_order.paymentMethod / payTime 大量为 NULL（历史数据如此），
           真实支付渠道与时间只在 lc_payment_record（platform / paidAt）。
           这里复用上面已按 IN 查好的 paymentsByOrder，取每单最新一笔 PAID 流水的
           platform + paidAt，做展示层映射（Map），不回写订单表、不动历史数据。
           Template 优先读 Map，Map 无值再回退订单主表字段，兼容老数据。 */
        Map<Long, String> paymentMethodMap = new HashMap<>();
        Map<Long, String> paymentLabelMap = new HashMap<>();
        Map<Long, String> paymentClassMap = new HashMap<>();
        Map<Long, String> paymentTimeMap = new HashMap<>();
        java.time.format.DateTimeFormatter payFmt = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
        for (SpectacleOrder o : pageList) {
            List<PaymentRecord> payments = paymentsByOrder.getOrDefault(o.getId(), List.of());
            java.math.BigDecimal totalPaid = java.math.BigDecimal.ZERO;
            java.math.BigDecimal totalRefund = java.math.BigDecimal.ZERO;
            for (PaymentRecord p : payments) {
                if ("PAID".equals(p.getStatus()) && p.getAmount() != null) totalPaid = totalPaid.add(p.getAmount());
                if ("REFUNDED".equals(p.getStatus()) && p.getAmount() != null) totalRefund = totalRefund.add(p.getAmount());
            }
            java.math.BigDecimal orderTotal = o.getTotalAmount() != null ? o.getTotalAmount() : java.math.BigDecimal.ZERO;
            if (totalRefund.compareTo(orderTotal) >= 0 && orderTotal.compareTo(java.math.BigDecimal.ZERO) > 0) {
                o.setReceiveStatus("full_refund");
            } else if (totalRefund.compareTo(java.math.BigDecimal.ZERO) > 0) {
                o.setReceiveStatus("partial_refund");
            } else if (totalPaid.compareTo(orderTotal) >= 0) {
                o.setReceiveStatus("paid");
            } else if (totalPaid.compareTo(java.math.BigDecimal.ZERO) > 0) {
                o.setReceiveStatus("partial");
            } else {
                o.setReceiveStatus("pending");
            }
            // 最新一笔成功支付：payments 已按 createdAt DESC 排序，findFirst 即最新
            PaymentRecord latestPaid = payments.stream()
                    .filter(p -> "PAID".equals(p.getStatus()))
                    .findFirst().orElse(null);
            if (latestPaid != null) {
                String platform = latestPaid.getPlatform();
                if (platform != null && !platform.isEmpty()) {
                    paymentMethodMap.put(o.getId(), platform);
                    // 与收款明细弹窗 platMap 口径一致：WECHAT/ALIPAY/CASH/CARD
                    String p = platform.toLowerCase();
                    String label, css;
                    if ("wechat".equals(p)) { label = "微信支付"; css = "pay-wechat"; }
                    else if ("alipay".equals(p)) { label = "支付宝"; css = "pay-alipay"; }
                    else if ("cash".equals(p)) { label = "现金"; css = "pay-cash"; }
                    else if ("card".equals(p)) { label = "银行卡"; css = "pay-card"; }
                    else { label = platform; css = "pay-other"; }
                    paymentLabelMap.put(o.getId(), label);
                    paymentClassMap.put(o.getId(), css);
                }
                java.time.LocalDateTime payAt = latestPaid.getPaidAt() != null
                        ? latestPaid.getPaidAt() : latestPaid.getCreatedAt();
                if (payAt != null) paymentTimeMap.put(o.getId(), payAt.format(payFmt));
            }
        }
        model.addAttribute("paymentMethodMap", paymentMethodMap);
        model.addAttribute("paymentLabelMap", paymentLabelMap);
        model.addAttribute("paymentClassMap", paymentClassMap);
        model.addAttribute("paymentTimeMap", paymentTimeMap);
        model.addAttribute("orders", pageList);
        // 2026-12-02：按店主编号筛选时，顶部标明「当前查看：xxx」，避免母店误读成自己店的数据
        if (storeId != null && storeIds.contains(storeId)) {
            Store sel = visibleStores.stream().filter(s -> s.getId().equals(storeId)).findFirst().orElse(null);
            if (sel != null) model.addAttribute("storeName", sel.getStoreName());
        }
        model.addAttribute("total", total);
        model.addAttribute("todayCount", todayCount);
        model.addAttribute("todayAmount", todayAmount);
        model.addAttribute("weekCount", weekCount);
        model.addAttribute("weekAmount", weekAmount);
        model.addAttribute("monthCount", monthCount);
        model.addAttribute("monthAmount", monthAmount);
        model.addAttribute("page", curPage);
        model.addAttribute("size", pageSize);
        model.addAttribute("totalPages", Math.max(1, totalPages));
        model.addAttribute("orderType", orderType);
        model.addAttribute("orderSource", orderSource);
        model.addAttribute("status", status);
        model.addAttribute("channelType", channelType);
        model.addAttribute("subOrderType", subOrderType);
        model.addAttribute("processingStatus", processingStatus);
        model.addAttribute("hasPrescriptionService", hasPrescriptionService);
        model.addAttribute("keyword", keyword);
        model.addAttribute("startDate", startDate);
        model.addAttribute("endDate", endDate);
        model.addAttribute("groupStatus", groupStatus);
        model.addAttribute("commissionStatus", commissionStatus);
        model.addAttribute("storeId", storeId);
        model.addAttribute("storeCodeMap", storeCodeMap);
        // 2026-12-17：店主编号下拉一律只显示「本门店 + 本门店名下的二级店」，
        // 包括厂商管理员在内的所有账号都收窄，不留"看全部"的例外。
        // 判据复用 MerchantScope（与门店列表层级、越权校验同源），不写死门店编号。
        List<Store> storeOptions = new ArrayList<>();
        Long curStoreId = MerchantSessionUtils.currentStoreId();
        Store mine = curStoreId != null
                ? visibleStores.stream().filter(s -> s.getId().equals(curStoreId)).findFirst().orElse(null)
                : null;
        if (mine == null) {
            // 管理员账号的 storeId 常被设成 factoryId，对不上具体门店：以本商家母店作为"自己的门店"兜底
            Long masterId = com.lenscabin.merchant.config.MerchantScope.masterStoreId(
                    storeRepo, MerchantSessionUtils.currentFactoryId());
            if (masterId != null) {
                mine = visibleStores.stream().filter(s -> s.getId().equals(masterId)).findFirst().orElse(null);
            }
        }
        if (mine != null) {
            storeOptions.add(mine); // 本门店自己
            // 只有母店（最早创建的 SELF）才挂二级店；二级店自己没有下级
            if (com.lenscabin.merchant.config.MerchantScope.isMasterStore(storeRepo, mine)) {
                for (Store s : visibleStores) {
                    if (!s.getId().equals(mine.getId())
                            && com.lenscabin.merchant.config.MerchantScope.isSubStore(s)) {
                        storeOptions.add(s);
                    }
                }
            }
        }
        model.addAttribute("storeOptions", storeOptions);
        model.addAttribute("pageTitle", "订单管理");
        return "orders";
    }
    @GetMapping("/orders/{id}")
    public String orderDetail(@PathVariable Long id, Model model) {
        SpectacleOrder order = orderRepo.findById(id).orElse(null);
        // 2026-12-02 归属校验：二级分店不能靠改 URL 看别家店的单
        if (order == null) return "redirect:/merchant/orders";
        Set<Long> storeIds = visibleStoreIds(storeRepo);
        if (order.getStoreId() != null && !storeIds.contains(order.getStoreId())) {
            return "redirect:/merchant/orders";
        }
        if (order != null && order.getStoreId() != null) {
            storeRepo.findById(order.getStoreId()).ifPresent(store -> {
                model.addAttribute("storeName", store.getStoreName());
                model.addAttribute("storeCode", store.getStoreCode() == null ? "" : store.getStoreCode());
            });
        }
        // 关联试戴会话: 如果订单有 tryonRecordId，加载试戴记录
        if (order != null && order.getTryonRecordId() != null) {
            tryonRepo.findById(order.getTryonRecordId()).ifPresent(tr -> {
                model.addAttribute("tryonRecord", tr);
                model.addAttribute("tryonSourceName",
                    "ONLINE".equals(tr.getSource()) ? "线上试戴" :
                    "DEVICE".equals(tr.getSource()) ? "AI试戴机" : tr.getSource());
            });
        }
        // 订单来源标签
        if (order != null && order.getOrderSource() != null) {
            String srcLabel = switch (order.getOrderSource()) {
                case "ONLINE" -> "线上用户下单";
                case "GUIDE" -> "导购开单(页面手动)";
                case "AGENT" -> "Agent语音对话开单";
                // 试戴转化：AI 开单带 tryonRecordId 时落这个值。
                // 不加这条映射，订单详情页会直接把英文 TRYON_CONVERT 显示出来。
                case "TRYON_CONVERT" -> "试戴转化开单";
                default -> order.getOrderSource();
            };
            model.addAttribute("orderSourceLabel", srcLabel);
        }
        // 2026-12-03：订单成本与利润 —— 结算成本取「下单时快照」的 lc_order_item.supply_price，
        // 按 order_no 关联（lc_order_item.order_id 指向 lc_order.id，与 lc_spectacle_order.id 不同号）
        if (order != null && order.getOrderNo() != null) {
            try {
                Object costObj = em.createNativeQuery(
                                "select ifnull(sum(ifnull(i.supply_price,0)*ifnull(i.quantity,1)),0) "
                                        + "from lc_order l join lc_order_item i on i.order_id = l.id "
                                        + "where l.order_no = :no")
                        .setParameter("no", order.getOrderNo())
                        .getSingleResult();
                java.math.BigDecimal cost = costObj == null ? java.math.BigDecimal.ZERO
                        : new java.math.BigDecimal(costObj.toString());
                java.math.BigDecimal pay = order.getActualPayAmount() != null ? order.getActualPayAmount()
                        : (order.getTotalAmount() == null ? java.math.BigDecimal.ZERO : order.getTotalAmount());
                model.addAttribute("settleCost", cost);
                model.addAttribute("orderProfit", pay.subtract(cost));
            } catch (Exception e) {
                // 老单没有成本快照时不影响页面渲染，只是不显示利润块
            }
        }
        model.addAttribute("order", order);
        model.addAttribute("pageTitle", "订单详情");
        // 查询订单操作日志
        if (order != null) {
            List<OrderLog> orderLogs = orderLogRepo.findByOrderIdOrderByCreatedAtAsc(order.getId());
            model.addAttribute("orderLogs", orderLogs);
        }
        // 裂变订单：查询裂变会员和推荐人信息
        if (order != null && "FISSION".equals(order.getMarketingType())) {
            FissionMember fm = fissionMemberRepo.findByOrderNo(order.getOrderNo()).orElse(null);
            // order_no为空时，通过消费者手机号/会员ID关联User，再查FissionMember
            if (fm == null) {
                Long userId = null;
                if (order.getConsumerPhone() != null && !order.getConsumerPhone().isEmpty()) {
                    userId = userRepo.findByPhone(order.getConsumerPhone()).map(User::getId).orElse(null);
                }
                if (userId == null && order.getMemberId() != null) {
                    userId = order.getMemberId();
                }
                if (userId != null) {
                    fm = fissionMemberRepo.findByUserId(userId).orElse(null);
                }
            }
            if (fm != null) {
                model.addAttribute("fissionMember", fm);
                // 查询推荐人信息
                if (fm.getPromoterId() != null) {
                    userRepo.findById(fm.getPromoterId()).ifPresent(promoter ->
                            model.addAttribute("fissionPromoter", promoter));
                }
                // 查询直推下级数量
                List<FissionMember> downlines = fissionMemberRepo.findByPromoterIdOrderByJoinedAtDesc(fm.getUserId());
                model.addAttribute("fissionDownlineCount", downlines.size());
            }
        }
        return "order-detail";
    }

    /**
     * 导出订单 Excel(含订单类型字段), 遵循当前全部筛选条件
     */
    @GetMapping("/orders/export")
    public void exportOrders(@RequestParam(required = false) String orderType,
                             @RequestParam(required = false) String status,
                             @RequestParam(required = false) String channelType,
                             @RequestParam(required = false) String keyword,
                             @RequestParam(required = false) String startDate,
                             @RequestParam(required = false) String endDate,
                             HttpServletResponse response) throws Exception {
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=orders_export.csv");
        // BOM for Excel UTF-8
        PrintWriter writer = new PrintWriter(new java.io.OutputStreamWriter(response.getOutputStream(), "UTF-8"));
        writer.write("\uFEFF");
        writer.write("订单号,订单类型,订单来源,渠道,用户,手机号,商品,金额,状态,加工进度,试戴会话ID,试戴来源,操作员工,下单时间\n");

        List<SpectacleOrder> list = orderRepo.findAll(
                orderSpec(visibleStoreIds(storeRepo), orderType, null, status, channelType, keyword, startDate, endDate,
                        null, null, null, null),
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));

        for (SpectacleOrder o : list) {
            String mt = o.getMarketingType();
            String typeLabel = (mt == null || mt.isEmpty() || "NONE".equals(mt)) ? "普通" : mt;
            writer.write(String.valueOf(o.getOrderNo()) + ",");
            writer.write(typeLabel + ",");
            writer.write(String.valueOf(o.getOrderSource() != null ? o.getOrderSource() : "") + ",");
            writer.write(String.valueOf(o.getChannelType() != null ? o.getChannelType() : "") + ",");
            writer.write(String.valueOf(o.getConsumerName() != null ? o.getConsumerName() : "") + ",");
            writer.write(String.valueOf(o.getConsumerPhone() != null ? o.getConsumerPhone() : "") + ",");
            writer.write(String.valueOf(o.getFrameName() != null ? o.getFrameName() : "") + ",");
            writer.write(String.valueOf(o.getTotalAmount() != null ? o.getTotalAmount() : "0") + ",");
            writer.write(String.valueOf(o.getStatus() != null ? o.getStatus() : "") + ",");
            writer.write(String.valueOf(o.getProcessingStatus() != null ? o.getProcessingStatus() : "") + ",");
            writer.write(String.valueOf(o.getTryonRecordId() != null ? o.getTryonRecordId() : "") + ",");
            writer.write(String.valueOf(o.getMarketingType() != null ? o.getMarketingType() : "") + ",");
            writer.write(String.valueOf(o.getStaffName() != null ? o.getStaffName() : "") + ",");
            writer.write(String.valueOf(o.getCreatedAt() != null ? o.getCreatedAt() : "") + "\n");
        }
        writer.flush();
    }

    private boolean canTouchOrder(Long orderId) {
        if (orderId == null) return false;
        SpectacleOrder o = orderRepo.findById(orderId).orElse(null);
        if (o == null) return false;
        return o.getStoreId() == null || visibleStoreIds(storeRepo).contains(o.getStoreId());
    }

    @PostMapping("/orders/status/{id}")
    public String updateOrderStatus(@PathVariable Long id,
                                    @RequestParam String status,
                                    RedirectAttributes ra) {
        if (!canTouchOrder(id)) {
            ra.addFlashAttribute("error", "无权操作其他门店的订单");
            return "redirect:/merchant/orders";
        }
        orderService.updateStatus(id, status);
        ra.addFlashAttribute("success", "订单状态已更新");
        return "redirect:/merchant/orders";
    }

    /**
     * 发货 - 填写快递公司和快递单号
     */
    @PostMapping("/orders/ship/{id}")
    public String shipOrder(@PathVariable Long id,
                            @RequestParam String expressCompany,
                            @RequestParam String expressNo,
                            @RequestParam(required = false) String shipRemark,
                            RedirectAttributes ra) {
        if (!canTouchOrder(id)) {
            ra.addFlashAttribute("error", "无权对其他门店的订单发货");
            return "redirect:/merchant/orders";
        }
        boolean ok = orderService.ship(id, expressCompany, expressNo, shipRemark);
        if (ok) {
            ra.addFlashAttribute("success", "发货成功！快递公司：" + expressCompany + "，快递单号：" + expressNo);
        } else {
            ra.addFlashAttribute("error", "订单不存在");
        }
        return "redirect:/merchant/orders/" + id;
    }

    /**
     * 更新订单信息（验光数据、镜片规格、品牌等）
     */
    @PostMapping("/orders/update-info/{id}")
    public String updateOrderInfo(@PathVariable Long id,
                                  @RequestParam(required = false) BigDecimal leftSph,
                                  @RequestParam(required = false) BigDecimal leftCyl,
                                  @RequestParam(required = false) Integer leftAxis,
                                  @RequestParam(required = false) BigDecimal leftPd,
                                  @RequestParam(required = false) BigDecimal rightSph,
                                  @RequestParam(required = false) BigDecimal rightCyl,
                                  @RequestParam(required = false) Integer rightAxis,
                                  @RequestParam(required = false) BigDecimal rightPd,
                                  @RequestParam(required = false) String lensSpecs,
                                  @RequestParam(required = false) String lensBrand,
                                  RedirectAttributes ra) {
        if (!canTouchOrder(id)) {
            ra.addFlashAttribute("error", "无权修改其他门店的订单");
            return "redirect:/merchant/orders";
        }
        boolean ok = orderService.updateInfo(id, leftSph, leftCyl, leftAxis, leftPd,
                rightSph, rightCyl, rightAxis, rightPd, lensSpecs, lensBrand);
        if (ok) {
            ra.addFlashAttribute("success", "订单信息已更新");
        } else {
            ra.addFlashAttribute("error", "订单不存在");
        }
        return "redirect:/merchant/orders/" + id;
    }

    /**
     * 更新收货信息（顾客姓名/电话/收件人/地址）
     * 2026-12-02：顾客在小程序下单后临时改地址或电话，店主可直接在后台改，改完顾客端立刻按新地址履约。
     * 只改履约信息，不碰金额、状态和商品，避免误改订单事实。
     */
    @PostMapping("/orders/update-contact/{id}")
    public String updateOrderContact(@PathVariable Long id,
                                     @RequestParam(required = false) String consumerName,
                                     @RequestParam(required = false) String consumerPhone,
                                     @RequestParam(required = false) String receiverName,
                                     @RequestParam(required = false) String receiverPhone,
                                     @RequestParam(required = false) String receiverAddress,
                                     RedirectAttributes ra) {
        if (!canTouchOrder(id)) {
            ra.addFlashAttribute("error", "无权修改其他门店的订单");
            return "redirect:/merchant/orders";
        }
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o == null) {
            ra.addFlashAttribute("error", "订单不存在");
            return "redirect:/merchant/orders";
        }
        if (consumerName != null && !consumerName.isBlank()) o.setConsumerName(consumerName.trim());
        if (consumerPhone != null && !consumerPhone.isBlank()) o.setConsumerPhone(consumerPhone.trim());
        if (receiverName != null && !receiverName.isBlank()) o.setReceiverName(receiverName.trim());
        if (receiverPhone != null && !receiverPhone.isBlank()) o.setReceiverPhone(receiverPhone.trim());
        if (receiverAddress != null && !receiverAddress.isBlank()) o.setReceiverAddress(receiverAddress.trim());
        o.setUpdatedAt(LocalDateTime.now());
        orderRepo.save(o);
        ra.addFlashAttribute("success", "收货信息已更新");
        return "redirect:/merchant/orders/" + id;
    }

    // ====== 生产管理 ======

    /**
     * 生产看板 — 按门店/按状态汇总、按产品聚合生产量
     */
    @GetMapping("/production")
    public String production(@RequestParam(required = false) String custom, Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        Set<Long> storeIds = getStoreIds(factoryId);
        List<SpectacleOrder> allOrders = getFactoryOrders(factoryId);

        // 1. 按状态统计
        Map<String, Long> statusStats = new LinkedHashMap<>();
        for (String s : List.of("PENDING", "PRODUCING", "SHIPPED", "ARRIVED", "PICKED_UP", "CANCELLED")) {
            long count = allOrders.stream().filter(o -> s.equals(o.getStatus())).count();
            if (count > 0) statusStats.put(s, count);
        }
        long totalPending = allOrders.stream().filter(o -> "PENDING".equals(o.getStatus())).count();

        // 2. 按门店汇总（店主编号 = store_code，区分一级店与个人二级分店）
        List<Map<String, Object>> storeStats = new ArrayList<>();
        Map<Long, Store> storeById = storeRepo.findAllById(storeIds).stream()
                .collect(Collectors.toMap(Store::getId, s -> s));
        Map<Long, String> storeCodes = new HashMap<>();
        Map<Long, String> storeNames = new HashMap<>();
        for (Store st : storeById.values()) {
            storeCodes.put(st.getId(), st.getStoreCode() == null ? "" : st.getStoreCode());
            storeNames.put(st.getId(), st.getStoreName() == null ? "门店#" + st.getId() : st.getStoreName());
        }
        for (Long sid : storeIds) {
            Store st = storeById.get(sid);
            String name = storeNames.getOrDefault(sid, "门店#" + sid);
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("storeId", sid);
            s.put("storeCode", storeCodes.getOrDefault(sid, ""));
            s.put("storeName", name);
            s.put("total", allOrders.stream().filter(o -> sid.equals(o.getStoreId())).count());
            s.put("pending", allOrders.stream().filter(o -> sid.equals(o.getStoreId()) && "PENDING".equals(o.getStatus())).count());
            s.put("producing", allOrders.stream().filter(o -> sid.equals(o.getStoreId()) && "PRODUCING".equals(o.getStatus())).count());
            s.put("shipped", allOrders.stream().filter(o -> sid.equals(o.getStoreId()) && "SHIPPED".equals(o.getStatus())).count());
            s.put("arrived", allOrders.stream().filter(o -> sid.equals(o.getStoreId()) && "ARRIVED".equals(o.getStatus())).count());
            s.put("pickedUp", allOrders.stream().filter(o -> sid.equals(o.getStoreId()) && "PICKED_UP".equals(o.getStatus())).count());
            storeStats.add(s);
        }
        // 门店分布按待处理单量降序排列，优先展示产能压力大的门店（仅改变展示顺序）
        storeStats.sort(Comparator
                .comparingLong((Map<String, Object> s) -> (Long) s.get("pending")).reversed()
                .thenComparing(Comparator.comparingLong((Map<String, Object> s) -> (Long) s.get("total")).reversed()));

        // 3. 按镜架汇总待生产订单
        Map<String, Long> frameSummary = allOrders.stream()
                .filter(o -> "PENDING".equals(o.getStatus()) || "PRODUCING".equals(o.getStatus()))
                .filter(o -> o.getFrameName() != null)
                .collect(Collectors.groupingBy(SpectacleOrder::getFrameName, Collectors.counting()));

        // 4. 按镜片汇总待生产订单
        Map<String, Long> lensSummary = allOrders.stream()
                .filter(o -> "PENDING".equals(o.getStatus()) || "PRODUCING".equals(o.getStatus()))
                .filter(o -> o.getLensName() != null)
                .collect(Collectors.groupingBy(SpectacleOrder::getLensName, Collectors.counting()));

        // 5. 待处理订单列表（PENDING状态）；?custom=1 时只看定制眼镜按单生产队列
        boolean customOnly = "1".equals(custom);
        long customCount = allOrders.stream().filter(o -> Boolean.TRUE.equals(o.getIsCustomOrder())).count();
        long customPending = allOrders.stream()
                .filter(o -> Boolean.TRUE.equals(o.getIsCustomOrder()) && "PENDING".equals(o.getStatus())).count();
        List<SpectacleOrder> pendingOrders = allOrders.stream()
                .filter(o -> "PENDING".equals(o.getStatus()))
                .filter(o -> !customOnly || Boolean.TRUE.equals(o.getIsCustomOrder()))
                .sorted(Comparator.comparing(SpectacleOrder::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());

        model.addAttribute("totalOrders", allOrders.size());
        model.addAttribute("totalPending", totalPending);
        model.addAttribute("statusStats", statusStats);
        model.addAttribute("storeStats", storeStats);
        model.addAttribute("storeCodeMap", storeCodes);
        model.addAttribute("storeNameMap", storeNames);
        model.addAttribute("frameSummary", frameSummary);
        model.addAttribute("lensSummary", lensSummary);
        model.addAttribute("pendingOrders", pendingOrders);
        model.addAttribute("custom", customOnly ? "1" : "");
        model.addAttribute("customCount", customCount);
        model.addAttribute("customPending", customPending);
        model.addAttribute("pageTitle", "生产管理");
        // 指标卡（2026-12-17 列表页标准块）：口径为本商家当前可见门店的全量订单，
        // 与原先页面顶部「总订单 / 待处理 / 各状态单量」那三张色块卡同源同值，只是换成标准块外壳。
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("总订单", allOrders.size()),
                ListStats.stat("待处理", totalPending, "warn"),
                ListStats.stat("生产中", statusStats.getOrDefault("PRODUCING", 0L)),
                ListStats.stat("已发货", statusStats.getOrDefault("SHIPPED", 0L)),
                ListStats.stat("已到店", statusStats.getOrDefault("ARRIVED", 0L)),
                ListStats.stat("已取镜", statusStats.getOrDefault("PICKED_UP", 0L)),
                ListStats.stat("已取消", statusStats.getOrDefault("CANCELLED", 0L), "danger")
        ));
        return "production";
    }

    /**
     * 批量更新订单状态 — 选中多个订单统一推进
     */
    @PostMapping("/production/batch-status")
    public String batchUpdateStatus(@RequestParam List<Long> orderIds,
                                    @RequestParam String status,
                                    RedirectAttributes ra) {
        if (orderIds == null || orderIds.isEmpty()) {
            ra.addFlashAttribute("error", "请选择订单");
            return "redirect:/merchant/production";
        }
        int count = orderService.batchUpdateStatus(orderIds, status);
        ra.addFlashAttribute("success", "已更新 " + count + " 个订单状态为 " + getStatusText(status));
        return "redirect:/merchant/production";
    }

    // ====== 辅助方法 ======

    /**
     * 2026-12-02：生产看板/生产订单也按二级分店隔离，统一走 {@link #visibleStoreIds(StoreRepository)}，
     * 避免个人二级店主看到母店 865 的生产量。
     */
    private Set<Long> getStoreIds(Long factoryId) {
        return visibleStoreIds(storeRepo);
    }


    // ========== 营销订单路由已废弃 ==========
    // 拼团/秒杀/裂变订单已合并到 /orders 统一查询, 旧路由删除
    // 营销活动管理(拼团活动/秒杀活动)接口保留, 仅删除订单页面路由

    private List<SpectacleOrder> getFactoryOrders(Long factoryId) {
        Set<Long> storeIds = getStoreIds(factoryId);
        if (storeIds.isEmpty()) return List.of();
        return orderRepo.findAll().stream()
                .filter(o -> o.getStoreId() != null && storeIds.contains(o.getStoreId()))
                .collect(Collectors.toList());
    }

    private String getStatusText(String status) {
        return switch (status) {
            case "PENDING" -> "待处理";
            case "PRODUCING" -> "生产中";
            case "SHIPPED" -> "已发货";
            case "ARRIVED" -> "已到店";
            case "PICKED_UP" -> "已取镜";
            case "CANCELLED" -> "已取消";
            default -> status;
        };
    }

    /**
     * 删除订单（只能删除未收费的订单）
     */
    @PostMapping("/orders/delete/{id}")
    public String deleteOrder(@PathVariable Long id, HttpServletRequest request, RedirectAttributes ra) {
        if (!canTouchOrder(id)) {
            ra.addFlashAttribute("error", "无权删除其他门店的订单");
            return "redirect:/merchant/orders";
        }
        String result = orderService.deleteOrder(id);
        switch (result) {
            case "NOT_FOUND" -> ra.addFlashAttribute("error", "订单不存在");
            case "PAID" -> ra.addFlashAttribute("error", "已收费的订单不能删除");
            default -> ra.addFlashAttribute("success", "订单删除成功");
        }
        // 回到发起删除的页面（订单管理 / 导购开单都能删未支付单）
        String to = "/merchant/orders";
        String referer = request.getHeader("Referer");
        if (referer != null) {
            int idx = referer.indexOf("/merchant/");
            if (idx >= 0) {
                String path = referer.substring(idx);
                int q = path.indexOf('?');
                to = q > 0 ? path.substring(0, q) : path;
            }
        }
        return "redirect:" + to;
    }
}





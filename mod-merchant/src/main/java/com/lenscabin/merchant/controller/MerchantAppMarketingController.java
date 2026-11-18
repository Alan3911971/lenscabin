package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.entity.FlashSale;
import com.lenscabin.common.entity.GroupBuy;
import com.lenscabin.common.repository.CouponRepository;
import com.lenscabin.common.repository.FlashSaleRepository;
import com.lenscabin.common.repository.GroupBuyRepository;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.merchant.support.AppErrorText;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 店员端 App「经营 → 优惠券 / 秒杀 / 拼团」三屏的只读数据接口（2026-11-19 新建）。
 *
 * <p><b>为什么是新建而不是复用 PC 的 Controller</b>：PC 那几套
 * {@code /merchant/marketing/**} 走 {@code MerchantSessionUtils}（session 登录态）并返回
 * Thymeleaf 页面；App 是 Android WebView + token，拿不到 session，且只需要 JSON。
 * 所以这里按 {@link MerchantAppDiscountController} 的既有写法另起一套只读 JSON 端点。
 *
 * <p><b>鉴权</b>：类级 {@code @RequireAppRole(MANAGER)}，与折扣配置屏同档。
 * 路径挂在 {@code /merchant/api/app/**} 下，由 {@code MerchantAppAuthInterceptor}
 * 统一做 token 鉴权；角色不足时拦截器返回 {@code {success:false,code:403,message:…}}，
 * 前端原样上屏，不自行预判角色。
 *
 * <p><b>门店隔离</b>：storeId 只从 {@link MerchantAppContext} 取，不接受前端传参、不回落默认门店。
 * 三个仓储方法本身都带 {@code storeId} 条件，天然隔离。
 *
 * <p><b>真值口径（本类最重要的一条）</b>：
 * <ul>
 *   <li>查不到数据 ⇒ {@code hasData:false} + 空 {@code list} + {@code emptyReason} 一句人话。
 *       <b>不造数、不编金额、不补 0 冒充「查过了」</b>；</li>
 *   <li>状态中文（{@code statusCn}）由服务端算，前端只显示、不自己拼「进行中」；</li>
 *   <li>{@code running} = 后台状态是进行中 <b>且</b> now 落在 [startTime, endTime] 内，
 *       endTime 为空视为不限。判定集中写在 {@link #isLiveStatus} / {@link #inWindow} /
 *       {@link #running} 三个私有方法里，三个端点复用同一份写法，避免口径漂移；</li>
 *   <li>库里状态不会因为到点就自动变。所以会出现「status=ACTIVE 但 endTime 已过」：
 *       这时 {@code statusCn} 说「已过期」、{@code running=false}，并在
 *       {@code statusNote} 里点明要回 PC 后台结束活动 —— 不把「状态列写着 ACTIVE」
 *       偷换成「活动还在跑」；</li>
 *   <li>金额一律 {@code BigDecimal} 原样输出，不做四舍五入、不补默认值；null 就是 null，
 *       前端显示「—」。</li>
 * </ul>
 *
 * <p><b>只读</b>：本类只有 3 个 GET，没有任何 POST/PUT/DELETE，也不写任何表。
 * 新建 / 编辑 / 结束活动仍在 PC 商家后台，App 这一屏只做查询（topbar 的「＋新建」按钮
 * 由前端给出「去电脑端」的真话提示）。
 */
@RestController
@RequestMapping("/merchant/api/app")
@RequireAppRole(RequireAppRole.Level.MANAGER)
public class MerchantAppMarketingController {

    /** 三屏时间字段统一口径，与 MerchantAppDiscountController 的 DT 一致 */
    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    /** 单屏最多给 200 行：门店现场 4G，一次拉全量表会把首屏拖死；超出用 truncated 明说 */
    private static final int MAX_ROWS = 200;

    private static final String SCOPE_NOTE =
            "只显示当前登录门店的数据；新建、编辑与结束活动仍需到 PC 商家后台，App 这一屏只读。";

    private final CouponRepository couponRepo;
    private final FlashSaleRepository flashSaleRepo;
    private final GroupBuyRepository groupBuyRepo;

    @Autowired
    public MerchantAppMarketingController(CouponRepository couponRepo,
                                          FlashSaleRepository flashSaleRepo,
                                          GroupBuyRepository groupBuyRepo) {
        this.couponRepo = couponRepo;
        this.flashSaleRepo = flashSaleRepo;
        this.groupBuyRepo = groupBuyRepo;
    }

    /**
     * 优惠券模板列表：GET /merchant/api/app/coupons
     *
     * <p>数据源 {@code lc_coupon}（券模板本身），不是 {@code lc_coupon_record}（领取记录）。
     * 模板上已有 {@code issued_quantity / used_quantity}，且由 {@code incIssued / incUsed}
     * 原子递增维护，所以不需要额外查记录表就能给出发放/使用数；「优惠券记录」是另一个屏
     * （目录里的 {@code data-mktt="coupon:rec"}），不在本批。
     */
    @GetMapping("/coupons")
    public Map<String, Object> coupons() {
        try {
            Long storeId = requireStore();
            LocalDateTime now = LocalDateTime.now();
            List<Coupon> rows = couponRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            List<Map<String, Object>> list = new ArrayList<>();
            int activeCount = 0;
            int runningCount = 0;
            for (Coupon c : rows) {
                boolean live = isLiveStatus(c.getStatus());
                if (live) {
                    activeCount++;
                }
                if (running(c.getStatus(), c.getStartTime(), c.getEndTime(), now)) {
                    runningCount++;
                }
                if (list.size() >= MAX_ROWS) {
                    continue;
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", c.getId());
                m.put("name", c.getTitle());
                m.put("couponNo", c.getCouponNo());
                m.put("type", c.getCouponType());
                m.put("typeCn", couponTypeCn(c.getCouponType()));
                m.put("amount", c.getDiscountAmount());
                m.put("minAmount", c.getThresholdAmount());
                /* 折扣券（DISCOUNT）的优惠力度存在 discount_rate，discount_amount 可能为 null。
                   不补这个字段，前端就只能把折扣券显示成「金额 —」，等于隐去真实优惠内容。 */
                m.put("discountRate", c.getDiscountRate());
                m.put("status", c.getStatus());
                m.put("statusCn", statusCn(c.getStatus(), c.getStartTime(), c.getEndTime(), now));
                m.put("statusNote", statusNote(c.getStatus(), c.getStartTime(), c.getEndTime(), now));
                m.put("startTime", fmt(c.getStartTime()));
                m.put("endTime", fmt(c.getEndTime()));
                m.put("totalQty", c.getTotalQuantity());
                m.put("issuedQty", c.getIssuedQuantity());
                m.put("usedQty", c.getUsedQuantity());
                m.put("limitPerPerson", c.getLimitPerPerson());
                m.put("channel", c.getChannel());
                list.add(m);
            }
            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("activeCount", activeCount);
            extra.put("runningCount", runningCount);
            return ok(storeId, now, rows.size(), list, extra,
                    "本店还没有配置优惠券 · 可在电脑端商家后台创建");
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "优惠券列表", "优惠券列表读取失败，请稍后重试"));
        }
    }

    /**
     * 秒杀活动列表：GET /merchant/api/app/flash-sales
     *
     * <p>{@code stockLeft} 是派算值：{@code totalStock - soldStock - lockedStock}。
     * <b>故意不夹到 0</b> —— 真出现负数说明后台三个库存字段对不上，夹掉等于把数据问题藏起来；
     * 前端会把计算口径写出来，让店员看得懂负数是什么意思。
     */
    @GetMapping("/flash-sales")
    public Map<String, Object> flashSales() {
        try {
            Long storeId = requireStore();
            LocalDateTime now = LocalDateTime.now();
            List<FlashSale> rows = flashSaleRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            List<Map<String, Object>> list = new ArrayList<>();
            int runningCount = 0;
            for (FlashSale f : rows) {
                if (running(f.getStatus(), f.getStartTime(), f.getEndTime(), now)) {
                    runningCount++;
                }
                if (list.size() >= MAX_ROWS) {
                    continue;
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", f.getId());
                m.put("productName", f.getProductName());
                m.put("activityNo", f.getActivityNo());
                m.put("originalPrice", f.getOriginalPrice());
                m.put("seckillPrice", f.getSeckillPrice());
                m.put("totalStock", f.getTotalStock());
                m.put("soldStock", f.getSoldStock());
                m.put("lockedStock", f.getLockedStock());
                m.put("stockLeft", f.getTotalStock() - f.getSoldStock() - f.getLockedStock());
                m.put("limitPerPerson", f.getLimitPerPerson());
                m.put("startTime", fmt(f.getStartTime()));
                m.put("endTime", fmt(f.getEndTime()));
                m.put("status", f.getStatus());
                m.put("statusCn", statusCn(f.getStatus(), f.getStartTime(), f.getEndTime(), now));
                m.put("statusNote", statusNote(f.getStatus(), f.getStartTime(), f.getEndTime(), now));
                m.put("running", running(f.getStatus(), f.getStartTime(), f.getEndTime(), now));
                list.add(m);
            }
            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("runningCount", runningCount);
            return ok(storeId, now, rows.size(), list, extra,
                    "本店还没有配置秒杀活动 · 可在电脑端商家后台创建");
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "秒杀列表", "秒杀活动列表读取失败，请稍后重试"));
        }
    }

    /**
     * 拼团活动列表：GET /merchant/api/app/group-buys
     *
     * <p>数据源 {@code lc_group_buy}（活动主表），不是 {@code lc_group_buy_instance}（团实例）。
     * {@code formedGroups / maxGroups / groupSize} 都是主表上的真实字段，直接读，不估算。
     */
    @GetMapping("/group-buys")
    public Map<String, Object> groupBuys() {
        try {
            Long storeId = requireStore();
            LocalDateTime now = LocalDateTime.now();
            List<GroupBuy> rows = groupBuyRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            List<Map<String, Object>> list = new ArrayList<>();
            int runningCount = 0;
            for (GroupBuy g : rows) {
                if (running(g.getStatus(), g.getStartTime(), g.getEndTime(), now)) {
                    runningCount++;
                }
                if (list.size() >= MAX_ROWS) {
                    continue;
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", g.getId());
                m.put("productName", g.getProductName());
                m.put("activityNo", g.getActivityNo());
                m.put("originalPrice", g.getOriginalPrice());
                m.put("groupPrice", g.getGroupPrice());
                m.put("groupSize", g.getGroupSize());
                m.put("maxGroups", g.getMaxGroups());
                m.put("formedGroups", g.getFormedGroups());
                m.put("orderCount", g.getOrderCount());
                m.put("saleAmount", g.getSaleAmount());
                m.put("startTime", fmt(g.getStartTime()));
                m.put("endTime", fmt(g.getEndTime()));
                m.put("status", g.getStatus());
                m.put("statusCn", statusCn(g.getStatus(), g.getStartTime(), g.getEndTime(), now));
                m.put("statusNote", statusNote(g.getStatus(), g.getStartTime(), g.getEndTime(), now));
                m.put("running", running(g.getStatus(), g.getStartTime(), g.getEndTime(), now));
                list.add(m);
            }
            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("runningCount", runningCount);
            return ok(storeId, now, rows.size(), list, extra,
                    "本店还没有配置拼团活动 · 可在电脑端商家后台创建");
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "拼团列表", "拼团活动列表读取失败，请稍后重试"));
        }
    }

    // ------------------------------------------------------------------
    // 响应组装
    // ------------------------------------------------------------------

    /**
     * 三个端点共用的成功响应骨架，保证 hasData / emptyReason / truncated 口径完全一致。
     *
     * @param total       符合门店条件的总行数（截断前的真实值）
     * @param list        最多 {@link #MAX_ROWS} 行
     * @param extra       端点各自的汇总字段（activeCount / runningCount）
     * @param emptyReason 无数据时的一句人话
     */
    private Map<String, Object> ok(Long storeId, LocalDateTime now, int total,
                                   List<Map<String, Object>> list,
                                   Map<String, Object> extra, String emptyReason) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("storeId", storeId);
        r.put("hasData", total > 0);
        r.put("total", total);
        if (extra != null) {
            r.putAll(extra);
        }
        r.put("list", list);
        r.put("generatedAt", now.format(DT));
        r.put("truncated", total > list.size());
        /* 有数据时给 null，避免前端把一句「还没有配置…」误贴到有数据的列表下面 */
        r.put("emptyReason", total == 0 ? emptyReason : null);
        r.put("scopeNote", SCOPE_NOTE);
        return r;
    }

    private Map<String, Object> fail(String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("hasData", false);
        r.put("list", new ArrayList<Map<String, Object>>());
        r.put("message", message == null || message.isEmpty() ? "读取失败，请稍后重试" : message);
        return r;
    }

    /** 取当前门店；取不到直接抛（拦截器已挡住，这里是双保险，绝不回落默认门店） */
    private Long requireStore() {
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            throw new IllegalStateException("未登录或门店信息缺失");
        }
        return storeId;
    }

    // ------------------------------------------------------------------
    // 状态与时间的唯一判定处（三个端点复用，避免口径漂移）
    // ------------------------------------------------------------------

    private static String norm(String s) {
        return s == null ? "" : s.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * 「状态为进行中」的判据。
     *
     * <p>库里真实枚举是 {@code DRAFT/ACTIVE/ENDED/CANCELLED}（见三个实体的注释）；
     * {@code RUNNING} 是营销中心另一套页面用过的同义词，一并兼容。
     * {@code PAUSED} 明确不算进行中。
     */
    private static boolean isLiveStatus(String status) {
        String s = norm(status);
        return "ACTIVE".equals(s) || "RUNNING".equals(s);
    }

    /**
     * now 是否落在 [startTime, endTime] 内。
     * startTime 为空视为「已开始」，endTime 为空视为「不限」（规格要求）。
     */
    private static boolean inWindow(LocalDateTime start, LocalDateTime end, LocalDateTime now) {
        if (start != null && now.isBefore(start)) {
            return false;
        }
        return end == null || !now.isAfter(end);
    }

    /** running = 状态为进行中 且 now 在活动时间内。三处只允许调这一个方法。 */
    private static boolean running(String status, LocalDateTime start,
                                   LocalDateTime end, LocalDateTime now) {
        return isLiveStatus(status) && inWindow(start, end, now);
    }

    /**
     * 服务端算好的中文状态。前端只显示这个字符串，不许自己拼「进行中」。
     *
     * <p>ACTIVE/RUNNING 会再看时间：还没到开始时间 →「未开始」，已过结束时间 →「已过期」。
     * 这样「库里状态是 ACTIVE」和「活动现在真的在跑」两件事不会被混成一句。
     */
    private static String statusCn(String status, LocalDateTime start,
                                   LocalDateTime end, LocalDateTime now) {
        String s = norm(status);
        if (s.isEmpty()) {
            return "状态未设置";
        }
        if ("DRAFT".equals(s)) {
            return "草稿";
        }
        if ("ENDED".equals(s) || "FINISHED".equals(s)) {
            return "已结束";
        }
        if ("CANCELLED".equals(s) || "CANCELED".equals(s)) {
            return "已取消";
        }
        if ("PAUSED".equals(s)) {
            return "已暂停";
        }
        if (!isLiveStatus(status)) {
            return "其他(" + status.trim() + ")";
        }
        if (start != null && now.isBefore(start)) {
            return "未开始";
        }
        if (end != null && now.isAfter(end)) {
            return "已过期";
        }
        return "进行中";
    }

    /** 状态为什么是这个值：尤其解释「ACTIVE 但已过期」，免得店员以为数据错了 */
    private static String statusNote(String status, LocalDateTime start,
                                     LocalDateTime end, LocalDateTime now) {
        String s = norm(status);
        if (s.isEmpty()) {
            return "后台没有登记状态";
        }
        if ("DRAFT".equals(s)) {
            return "草稿状态，顾客领不到、也用不了";
        }
        if ("ENDED".equals(s) || "FINISHED".equals(s)) {
            return "后台已结束该活动";
        }
        if ("CANCELLED".equals(s) || "CANCELED".equals(s)) {
            return "后台已取消该活动";
        }
        if ("PAUSED".equals(s)) {
            return "后台已暂停该活动";
        }
        if (!isLiveStatus(status)) {
            return "后台状态不是已知枚举，按原值展示";
        }
        if (start != null && now.isBefore(start)) {
            return "还没到开始时间";
        }
        if (end != null && now.isAfter(end)) {
            return "已过结束时间，但后台状态仍是 " + status.trim()
                    + "；请到 PC 后台把活动改成已结束";
        }
        return "状态与活动时间都在有效期内";
    }

    /** lc_coupon.coupon_type 的中文说法；未知值照实包起来，不编一个类型名 */
    private static String couponTypeCn(String type) {
        String s = norm(type);
        switch (s) {
            case "FULL_REDUCTION":
                return "满减券";
            case "DISCOUNT":
                return "折扣券";
            case "NO_THRESHOLD":
                return "无门槛券";
            case "FREE_SERVICE":
                return "免费服务券";
            case "CATEGORY":
                return "品类券";
            case "":
                return "类型未设置";
            default:
                return "其他(" + (type == null ? "" : type.trim()) + ")";
        }
    }

    private static String fmt(LocalDateTime t) {
        return t == null ? null : t.format(DT);
    }
}

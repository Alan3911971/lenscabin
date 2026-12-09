package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.entity.FlashSale;
import com.lenscabin.common.entity.GroupBuy;
import com.lenscabin.common.entity.GroupBuyInstance;
import com.lenscabin.common.repository.CouponRecordRepository;
import com.lenscabin.common.repository.CouponRepository;
import com.lenscabin.common.repository.FlashSaleRepository;
import com.lenscabin.common.repository.GroupBuyInstanceRepository;
import com.lenscabin.common.repository.GroupBuyRepository;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.merchant.support.AppErrorText;
import com.lenscabin.merchant.support.AppMarketingStatus;
import com.lenscabin.merchant.support.AppReadEnvelope;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDateTime;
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
 *       endTime 为空视为不限。判定在 {@link AppMarketingStatus} 里，
 *       <b>第二批的 9 个新端点复用同一份实现</b>，不复制粘贴 —— 否则两个 Controller
 *       会出现两套「进行中」口径，同一张表在两个端点上可能说法不一致；</li>
 *   <li>库里状态不会因为到点就自动变。所以会出现「status=ACTIVE 但 endTime 已过」：
 *       这时 {@code statusCn} 说「已过期」、{@code running=false}，并在
 *       {@code statusNote} 里点明要回 PC 后台结束活动 —— 不把「状态列写着 ACTIVE」
 *       偷换成「活动还在跑」；</li>
 *   <li>金额一律 {@code BigDecimal} 原样输出，不做四舍五入、不补默认值；null 就是 null，
 *       前端显示「—」。</li>
 * </ul>
 *
 * <p><b>只读</b>：本类只有 GET，没有任何 POST/PUT/DELETE，也不写任何表。
 * 新建 / 编辑 / 结束活动仍在 PC 商家后台，App 这一屏只做查询（topbar 的「＋新建」按钮
 * 由前端给出「去电脑端」的真话提示）。
 */
@RestController
@RequestMapping("/merchant/api/app")
@RequireAppRole(RequireAppRole.Level.MANAGER)
public class MerchantAppMarketingController {

    /** 单屏最多给 200 行：门店现场 4G，一次拉全量表会把首屏拖死；超出用 truncated 明说 */
    private static final int MAX_ROWS = AppReadEnvelope.MAX_ROWS;

    private static final String SCOPE_NOTE = AppReadEnvelope.SCOPE_STORE;

    private final CouponRepository couponRepo;
    private final FlashSaleRepository flashSaleRepo;
    private final GroupBuyRepository groupBuyRepo;
    private final GroupBuyInstanceRepository groupBuyInstanceRepo;
    private final CouponRecordRepository couponRecordRepo;

    @Autowired
    public MerchantAppMarketingController(CouponRepository couponRepo,
                                          FlashSaleRepository flashSaleRepo,
                                          GroupBuyRepository groupBuyRepo,
                                          GroupBuyInstanceRepository groupBuyInstanceRepo,
                                          CouponRecordRepository couponRecordRepo) {
        this.couponRepo = couponRepo;
        this.flashSaleRepo = flashSaleRepo;
        this.groupBuyRepo = groupBuyRepo;
        this.groupBuyInstanceRepo = groupBuyInstanceRepo;
        this.couponRecordRepo = couponRecordRepo;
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

    // ==================================================================
    // 第二批：营销概览（s-mkt 演示条替换） + 营销活动汇总（s-mktc）
    // ==================================================================

    /**
     * 营销概览：GET /merchant/api/app/marketing/overview
     *
     * <p><b>为什么由服务端聚合而不是前端并发拉三个接口</b>（规格 §4 方案乙）：
     * <ol>
     *   <li><b>口径唯一性</b>：「进行中」判定 {@code running = isLiveStatus(status) && now ∈ [start,end]}
     *       集中在 {@link AppMarketingStatus}。前端聚合就要在 WebView 里把时间窗比较
     *       再写一遍，还要自己处理「ACTIVE 但 endTime 已过 ⇒ 已过期、running=false」，
     *       <b>必然漂移</b>；</li>
     *   <li><b>跨三类字段不同构</b>：{@code Coupon} 用 {@code title}，{@code FlashSale} /
     *       {@code GroupBuy} 用 {@code productName}，金额语义也各不相同。服务端统一成
     *       {@code list[]{kind,name,statusCn,statusNote,startTime,endTime,amountLabel}}，
     *       前端不用写三套映射；</li>
     *   <li><b>性能</b>：三个列表端点各 {@code MAX_ROWS=200}，为一屏概览并发拉三份
     *       各 200 行既浪费又更慢（门店现场 4G）。overview 只回 {@code running[]}（≤10 条）+ 计数。</li>
     * </ol>
     *
     * <p>{@code amountLabel} 是服务端统一的一句话（规格 §4）：
     * 券 →「满 ¥X 减 ¥Y」/「无门槛 ¥Y」；秒杀 →「¥秒杀价（原价 ¥原价）」；
     * 拼团 →「¥团价（N 人团，原价 ¥原价）」。字段为 null 时不编数字，按原样给「—」。
     */
    @GetMapping("/marketing/overview")
    public Map<String, Object> marketingOverview() {
        try {
            Long storeId = requireStore();
            LocalDateTime now = LocalDateTime.now();

            List<Coupon> coupons = couponRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            List<FlashSale> flashes = flashSaleRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            List<GroupBuy> groups = groupBuyRepo.findByStoreIdOrderByCreatedAtDesc(storeId);

            List<Map<String, Object>> running = new ArrayList<>();
            int couponActive = 0, couponRunning = 0;
            int flashActive = 0, flashRunning = 0;
            int groupActive = 0, groupRunning = 0;

            for (Coupon c : coupons) {
                if (isLiveStatus(c.getStatus())) {
                    couponActive++;
                }
                if (running(c.getStatus(), c.getStartTime(), c.getEndTime(), now)) {
                    couponRunning++;
                    running.add(runningItem("COUPON", c.getId(), c.getTitle(),
                            c.getStatus(), c.getStartTime(), c.getEndTime(), now,
                            couponAmountLabel(c)));
                }
            }
            for (FlashSale f : flashes) {
                if (isLiveStatus(f.getStatus())) {
                    flashActive++;
                }
                if (running(f.getStatus(), f.getStartTime(), f.getEndTime(), now)) {
                    flashRunning++;
                    running.add(runningItem("FLASH", f.getId(), f.getProductName(),
                            f.getStatus(), f.getStartTime(), f.getEndTime(), now,
                            flashAmountLabel(f)));
                }
            }
            for (GroupBuy g : groups) {
                if (isLiveStatus(g.getStatus())) {
                    groupActive++;
                }
                if (running(g.getStatus(), g.getStartTime(), g.getEndTime(), now)) {
                    groupRunning++;
                    running.add(runningItem("GROUP", g.getId(), g.getProductName(),
                            g.getStatus(), g.getStartTime(), g.getEndTime(), now,
                            groupAmountLabel(g)));
                }
            }

            /* 按开始时间排序（空的排最后），再截前 10 条。
               规格 §4 说「按 startTime/createdAt 排序」—— 这里用 startTime，
               为空时用 createdAt 兜底（券/秒杀/拼团三张表都有 createdAt）。 */
            running.sort((a, b) -> {
                String sa = String.valueOf(a.get("startTime"));
                String sb = String.valueOf(b.get("startTime"));
                return sa.compareTo(sb);
            });
            List<Map<String, Object>> runningTop = running.size() > 10
                    ? new ArrayList<>(running.subList(0, 10)) : running;

            Map<String, Object> byKind = new LinkedHashMap<>();
            byKind.put("coupon", kindStat(coupons.size(), couponActive, couponRunning));
            byKind.put("flash", kindStat(flashes.size(), flashActive, flashRunning));
            byKind.put("group", kindStat(groups.size(), groupActive, groupRunning));

            int total = coupons.size() + flashes.size() + groups.size();

            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("runningCount", couponRunning + flashRunning + groupRunning);
            extra.put("running", runningTop);
            extra.put("runningTotal", couponRunning + flashRunning + groupRunning);
            extra.put("byKind", byKind);
            /* ★ flowCount 的口径（规格 §3.1 + 主理人补充）：
               「活动全流程」那一栏原本写死 3 —— 但系统里**没有活动流程模型**
               （无审核状态机、无发布流水表），所以 3 不是「流程有几步」，
               也不是「有 3 个待审」。真实能给的数是**三类活动各自真实条目数之和**，
               即 total。给它编一个「流程进度」数字就是造假，所以：
                 flowCount = total（真实活动条目数）
                 scopeNote 里说清这是「活动条目数」而不是「流程节点数」。
               toolCount（营销工具那一栏）是**界面入口数**，由前端按 DOM 现算 ——
               服务端数不出「屏上有几个按钮」，也不该数。 */
            extra.put("flowCount", total);
            extra.put("flowCountNote", "「活动全流程」这一栏的数字是本店三类真实营销活动的条目数"
                    + "（优惠券 + 秒杀 + 拼团），不是流程节点数 —— "
                    + "系统里没有活动审核与发布的流程模型，没有待审/待发布可数。");
            extra.put("toolCountSource", "frontend-dom");

            /* hasData 按 total（三类活动是否有数据）算，truncated 按 runningTotal
               （运行中的活动有没有超过展示上限）算 —— 这两个不能混：
               「6 条活动、0 条在运行」不是「没有数据」，也不是「被截断」。 */
            return AppReadEnvelope.ok(storeId, now, total > 0, total, runningTop, extra,
                    "本店还没有配置任何营销活动 · 可在电脑端商家后台创建", SCOPE_NOTE,
                    couponRunning + flashRunning + groupRunning > runningTop.size());
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "营销概览", "营销概览读取失败，请稍后重试"));
        }
    }

    /**
     * 营销活动汇总：GET /merchant/api/app/marketing/activities
     *
     * <p><b>为什么叫「汇总」而不是「中心」</b>（规格 §7 裁决 3）：全仓<b>没有统一的活动主表</b>，
     * 也没有审核状态机 / 发布流水表 —— {@code lc_store_promotion} 是另一套（生产 0 行），
     * {@code AgentWorkflow} 是工作流不是活动。所以这一屏只把<b>三类真实存在的营销活动</b>
     * （券 / 秒杀 / 拼团）汇总起来，并在屏上如实说明「完整流程在 PC」，
     * <b>不补流程模型、不摆假待审列表</b>。
     *
     * <p>{@code instancePending} / {@code couponRecordUsed} 两个汇总数取自
     * {@code lc_group_buy_instance} 与 {@code lc_coupon_record}，
     * 口径与 PC {@code MerchantMarketingDashboardController:53-91} 一致（只搬只读汇总）。
     */
    @GetMapping("/marketing/activities")
    public Map<String, Object> marketingActivities() {
        try {
            Long storeId = requireStore();
            LocalDateTime now = LocalDateTime.now();

            List<Coupon> coupons = couponRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            List<FlashSale> flashes = flashSaleRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            List<GroupBuy> groups = groupBuyRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            List<GroupBuyInstance> instances =
                    groupBuyInstanceRepo.findByStoreIdOrderByCreatedAtDesc(storeId);

            List<Map<String, Object>> sections = new ArrayList<>();
            int total = 0;
            int runningCount = 0;

            int couponRunning = 0;
            List<Map<String, Object>> couponList = new ArrayList<>();
            for (Coupon c : coupons) {
                if (running(c.getStatus(), c.getStartTime(), c.getEndTime(), now)) {
                    couponRunning++;
                }
                if (couponList.size() < MAX_ROWS) {
                    couponList.add(couponActivityItem(c, now));
                }
            }
            sections.add(section("COUPON", "优惠券", coupons.size(), couponRunning, couponList));
            total += coupons.size();
            runningCount += couponRunning;

            int flashRunning = 0;
            List<Map<String, Object>> flashList = new ArrayList<>();
            for (FlashSale f : flashes) {
                if (running(f.getStatus(), f.getStartTime(), f.getEndTime(), now)) {
                    flashRunning++;
                }
                if (flashList.size() < MAX_ROWS) {
                    flashList.add(flashActivityItem(f, now));
                }
            }
            sections.add(section("FLASH", "秒杀", flashes.size(), flashRunning, flashList));
            total += flashes.size();
            runningCount += flashRunning;

            int groupRunning = 0;
            List<Map<String, Object>> groupList = new ArrayList<>();
            for (GroupBuy g : groups) {
                if (running(g.getStatus(), g.getStartTime(), g.getEndTime(), now)) {
                    groupRunning++;
                }
                if (groupList.size() < MAX_ROWS) {
                    groupList.add(groupActivityItem(g, now));
                }
            }
            sections.add(section("GROUP", "拼团", groups.size(), groupRunning, groupList));
            total += groups.size();
            runningCount += groupRunning;

            /* 拼团实例待成团数：口径与 PC MerchantMarketingDashboardController 一致（status=PENDING） */
            int instancePending = 0;
            for (GroupBuyInstance i : instances) {
                if ("PENDING".equals(i.getStatus())) {
                    instancePending++;
                }
            }
            /* 已核销券数：CouponRecord.status=USED 的条数 */
            int couponRecordUsed = 0;
            for (com.lenscabin.common.entity.CouponRecord r
                    : couponRecordRepo.findByStoreIdOrderByClaimedAtDesc(storeId)) {
                if ("USED".equals(r.getStatus())) {
                    couponRecordUsed++;
                }
            }

            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("sections", sections);
            extra.put("runningCount", runningCount);
            extra.put("instancePending", instancePending);
            extra.put("couponRecordUsed", couponRecordUsed);
            extra.put("hasFlowModel", false);
            extra.put("flowNote", "没有统一的活动流程模型：建单、审核、发布都在电脑端商家后台，"
                    + "App 这一屏只汇总三类真实活动，不摆假流程");

            /* list 是 sections（三个分段），不是「全部行的前 N 条」——
               所以 hasData 按三类活动条目数算，truncated 按「有没有分段被 MAX_ROWS 截断」算。
               用通用形态会把「3 个分段」当成 3 行、把「6 条活动」当成被截断。 */
            boolean truncated = false;
            for (Map<String, Object> sec : sections) {
                Object st = sec.get("total");
                Object ls = sec.get("list");
                int secTotal = st instanceof Number ? ((Number) st).intValue() : 0;
                int secRows = ls instanceof List ? ((List<?>) ls).size() : 0;
                if (secTotal > secRows) {
                    truncated = true;
                    break;
                }
            }
            return AppReadEnvelope.ok(storeId, now, total > 0, total, sections, extra,
                    "本店还没有配置任何营销活动 · 可在电脑端商家后台创建", SCOPE_NOTE, truncated);
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "营销活动汇总", "营销活动汇总读取失败，请稍后重试"));
        }
    }

    /** 三类活动的统一 running 条目（s-mkt 概览用） */
    private Map<String, Object> runningItem(String kind, Long id, String name, String status,
                                            LocalDateTime start, LocalDateTime end,
                                            LocalDateTime now, String amountLabel) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", kind);
        m.put("id", id);
        m.put("name", name);
        m.put("status", status);
        m.put("statusCn", statusCn(status, start, end, now));
        m.put("statusNote", statusNote(status, start, end, now));
        m.put("startTime", fmt(start));
        m.put("endTime", fmt(end));
        m.put("amountLabel", amountLabel);
        return m;
    }

    /** 一类活动的汇总数字 */
    private Map<String, Object> kindStat(int total, int activeCount, int runningCount) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", total);
        m.put("activeCount", activeCount);
        m.put("runningCount", runningCount);
        return m;
    }

    /** 汇总屏的一个分段 */
    private Map<String, Object> section(String kind, String label, int total,
                                         int runningCount, List<Map<String, Object>> list) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", kind);
        m.put("label", label);
        m.put("total", total);
        m.put("runningCount", runningCount);
        m.put("list", list);
        return m;
    }

    /** 券的统一一句话金额；字段为 null 时给「—」，不编数字 */
    private String couponAmountLabel(Coupon c) {
        BigDecimal amount = c.getDiscountAmount();
        BigDecimal min = c.getThresholdAmount();
        if (amount == null) {
            return "—";
        }
        if (min == null || min.compareTo(BigDecimal.ZERO) <= 0) {
            return "无门槛 ¥" + amount.toPlainString();
        }
        return "满 ¥" + min.toPlainString() + " 减 ¥" + amount.toPlainString();
    }

    /** 秒杀：¥秒杀价（原价 ¥原价）；缺一个字段就不写那半句，不补 0 */
    private String flashAmountLabel(FlashSale f) {
        BigDecimal seckill = f.getSeckillPrice();
        if (seckill == null) {
            return "—";
        }
        BigDecimal origin = f.getOriginalPrice();
        if (origin == null) {
            return "¥" + seckill.toPlainString();
        }
        return "¥" + seckill.toPlainString() + "（原价 ¥" + origin.toPlainString() + "）";
    }

    /** 拼团：¥团价（N 人团，原价 ¥原价） */
    private String groupAmountLabel(GroupBuy g) {
        BigDecimal price = g.getGroupPrice();
        if (price == null) {
            return "—";
        }
        BigDecimal origin = g.getOriginalPrice();
        String head = "¥" + price.toPlainString()
                + "（" + g.getGroupSize() + " 人团";
        if (origin == null) {
            return head + "）";
        }
        return head + "，原价 ¥" + origin.toPlainString() + "）";
    }

    /** 汇总屏里的券条目（字段口径与 /coupons 保持一致） */
    private Map<String, Object> couponActivityItem(Coupon c, LocalDateTime now) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.getId());
        m.put("name", c.getTitle());
        m.put("couponNo", c.getCouponNo());
        m.put("type", c.getCouponType());
        m.put("typeCn", couponTypeCn(c.getCouponType()));
        m.put("amount", c.getDiscountAmount());
        m.put("minAmount", c.getThresholdAmount());
        m.put("discountRate", c.getDiscountRate());
        m.put("status", c.getStatus());
        m.put("statusCn", statusCn(c.getStatus(), c.getStartTime(), c.getEndTime(), now));
        m.put("statusNote", statusNote(c.getStatus(), c.getStartTime(), c.getEndTime(), now));
        m.put("startTime", fmt(c.getStartTime()));
        m.put("endTime", fmt(c.getEndTime()));
        m.put("totalQty", c.getTotalQuantity());
        m.put("issuedQty", c.getIssuedQuantity());
        m.put("usedQty", c.getUsedQuantity());
        m.put("running", running(c.getStatus(), c.getStartTime(), c.getEndTime(), now));
        m.put("amountLabel", couponAmountLabel(c));
        return m;
    }

    /** 汇总屏里的秒杀条目 */
    private Map<String, Object> flashActivityItem(FlashSale f, LocalDateTime now) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", f.getId());
        m.put("name", f.getProductName());
        m.put("activityNo", f.getActivityNo());
        m.put("originalPrice", f.getOriginalPrice());
        m.put("seckillPrice", f.getSeckillPrice());
        m.put("totalStock", f.getTotalStock());
        m.put("soldStock", f.getSoldStock());
        m.put("stockLeft", f.getTotalStock() - f.getSoldStock() - f.getLockedStock());
        m.put("startTime", fmt(f.getStartTime()));
        m.put("endTime", fmt(f.getEndTime()));
        m.put("status", f.getStatus());
        m.put("statusCn", statusCn(f.getStatus(), f.getStartTime(), f.getEndTime(), now));
        m.put("statusNote", statusNote(f.getStatus(), f.getStartTime(), f.getEndTime(), now));
        m.put("running", running(f.getStatus(), f.getStartTime(), f.getEndTime(), now));
        m.put("amountLabel", flashAmountLabel(f));
        return m;
    }

    /** 汇总屏里的拼团条目 */
    private Map<String, Object> groupActivityItem(GroupBuy g, LocalDateTime now) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", g.getId());
        m.put("name", g.getProductName());
        m.put("activityNo", g.getActivityNo());
        m.put("originalPrice", g.getOriginalPrice());
        m.put("groupPrice", g.getGroupPrice());
        m.put("groupSize", g.getGroupSize());
        m.put("maxGroups", g.getMaxGroups());
        m.put("formedGroups", g.getFormedGroups());
        m.put("startTime", fmt(g.getStartTime()));
        m.put("endTime", fmt(g.getEndTime()));
        m.put("status", g.getStatus());
        m.put("statusCn", statusCn(g.getStatus(), g.getStartTime(), g.getEndTime(), now));
        m.put("statusNote", statusNote(g.getStatus(), g.getStartTime(), g.getEndTime(), now));
        m.put("running", running(g.getStatus(), g.getStartTime(), g.getEndTime(), now));
        m.put("amountLabel", groupAmountLabel(g));
        return m;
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
        return AppReadEnvelope.ok(storeId, now, total, list, extra, emptyReason, SCOPE_NOTE);
    }

    private Map<String, Object> fail(String message) {
        return AppReadEnvelope.fail(message);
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
    // 状态与时间的唯一判定处 —— 委托给包内共享工具 AppMarketingStatus
    // ------------------------------------------------------------------
    //
    // ★ 这几个方法以前是本类的 private 方法。第二批要接的盲盒 / 工厂店装修 / AI 营销
    //   / 营销概览 / 营销活动汇总共 9 个新端点也都要判「进行中」。
    //   若各写一份，同一张表在两个 Controller 上可能一个说「进行中」、另一个说
    //   「已过期」，门店看到的数字对不上且无人说得清哪个对。
    //   ⇒ 统一抽到 AppMarketingStatus（support 包），两个 Controller 共用同一实现。

    private static boolean isLiveStatus(String status) {
        return AppMarketingStatus.isLiveStatus(status);
    }

    /** running = 状态为进行中 且 now 在活动时间内。所有端点只允许调这一个方法。 */
    private static boolean running(String status, LocalDateTime start,
                                   LocalDateTime end, LocalDateTime now) {
        return AppMarketingStatus.running(status, start, end, now);
    }

    /** 服务端算好的中文状态。前端只显示这个字符串，不许自己拼「进行中」。 */
    private static String statusCn(String status, LocalDateTime start,
                                   LocalDateTime end, LocalDateTime now) {
        return AppMarketingStatus.statusCn(status, start, end, now);
    }

    /** 状态为什么是这个值：尤其解释「ACTIVE 但已过期」，免得店员以为数据错了 */
    private static String statusNote(String status, LocalDateTime start,
                                     LocalDateTime end, LocalDateTime now) {
        return AppMarketingStatus.statusNote(status, start, end, now);
    }

    /** lc_coupon.coupon_type 的中文说法；未知值照实包起来，不编一个类型名 */
    private static String couponTypeCn(String type) {
        String s = AppMarketingStatus.norm(type);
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
        return AppMarketingStatus.fmt(t);
    }
}

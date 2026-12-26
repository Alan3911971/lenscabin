package com.lenscabin.merchant.controller;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantScope;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.saas.service.FissionService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
/** * 二级店分成与提现（2026-12-02 新增） * * <p>规则（老板确认后写死，改规则只改这里）： * <ul> *   <li>分成比例按门店配置，单位 %，是<b>二级店所得</b>比例；</li> *   <li>比例带<b>生效时间</b>：某单按「该单支付时间之前最近一次生效」的比例结算， *       之后设的新比例不影响它——老单永远按老比例，不追溯；首次设比例之前的单不参与分成；</li> *   <li>每单：毛分成 = 成交额 × 比例；实得 = 毛分成 − 该单优惠让利（优惠券/首单立减/盲盒抵扣），最低 0；</li> *   <li>订单退款/取消：该单分成作废并从余额直接扣回（deducted_amount 留痕，不删记录）；</li> *   <li>支付满 30 天才从冻结转可提现（available_at = 支付时间 + 30 天，无支付时间按创建时间）；</li> *   <li>二级店主在后台申请提现，865 母店/商家管理员审核。</li> * </ul> * * <p>幂等：每次进页面先 sync 一遍该商家的分成流水（order_id+store_id 唯一键 upsert）。 * 因为比例按支付时间取版本，补录/改比例都不会把老单算错。 */@Controller@RequestMapping("/merchant/store-share")public class MerchantStoreShareController {
    private static final String PAID_IN =            "'PAID','PENDING_PROCESS','PROCESSING','SHIPPED','COMPLETED','PENDING_DELIVERY'";
    private static final String VOID_IN = "'CANCELLED','REFUNDED','REFUNDING'";
    private static final int FREEZE_DAYS = 30;
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter MIN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private final JdbcTemplate jdbc;
    private final StoreRepository storeRepo;
    private final FissionService fissionService;
    public MerchantStoreShareController(JdbcTemplate jdbc, StoreRepository storeRepo, FissionService fissionService) {
        this.jdbc = jdbc;
        this.storeRepo = storeRepo;
        this.fissionService = fissionService;
    }
    // ==================== 页面 ====================
    @GetMapping("")
    public String index(Model model, RedirectAttributes ra) {
        String redirect = populate(model);
        return redirect != null ? redirect : "store-share";
    }

    /**
     * 2026-12-26 二级店分成并入商家数据大屏：大屏与独立页共用的取数入口。
     * 返回 null = model 已填充完成、可渲染模板；返回 "redirect:..." = 需要跳转。
     */
    public String populate(Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        Long myStoreId = MerchantSessionUtils.currentStoreId();
        String role = MerchantSessionUtils.currentRole();
        if (factoryId == null) {
            model.addAttribute("error", "请先登录");
            return "redirect:/merchant/login";
        }
        Store mine = myStoreId == null ? null : storeRepo.findById(myStoreId).orElse(null);
        boolean factoryAdmin = "FACTORY_ADMIN".equals(role);
        boolean master = MerchantScope.isMasterStore(storeRepo, mine);
        boolean canManage = factoryAdmin || master;
        if (!canManage) {
            if (myStoreId == null) return "redirect:/merchant/login";
            Integer cnt = jdbc.queryForObject(                    "SELECT COUNT(*) FROM lc_store_share_config WHERE store_id = ? AND status = 'ACTIVE'",                    Integer.class, myStoreId);
            if (cnt == null || cnt == 0) {
                model.addAttribute("error", "本店未开通分成结算");
                return "redirect:/merchant/stores/" + myStoreId;
            }
        }
        sync(factoryId);
        model.addAttribute("pageTitle", "二级店分成");
        model.addAttribute("canManage", canManage);
        model.addAttribute("myStoreId", myStoreId);
        if (canManage) {
            List<Map<String, Object>> stores = new ArrayList<>();
            BigDecimal totalAvailable = BigDecimal.ZERO, totalFrozen = BigDecimal.ZERO, totalSettled = BigDecimal.ZERO;
            BigDecimal totalFissionPending = BigDecimal.ZERO, totalFissionPaid = BigDecimal.ZERO;
            for (Store s : storeRepo.findByFactoryId(factoryId)) {
                if (MerchantScope.isMasterStore(storeRepo, s)) continue;
                Map<String, Object> cur = currentRate(s.getId());
                Map<String, Object> next = pendingRate(s.getId());
                Map<String, Object> bal = balance(s.getId());
                Map<String, Object> fw = fissionWithdrawSum(s.getId());
                Map<String, Object> it = new LinkedHashMap<>();
                it.put("storeId", s.getId());
                it.put("code", code(s.getStoreCode()));
                it.put("name", s.getStoreName());
                it.put("typeLabel", com.lenscabin.merchant.config.MerchantScope.storeTypeLabel(s));
                it.put("rate", cur == null ? null : cur.get("share_rate"));
                it.put("effFrom", cur == null ? null : fmtMin(cur.get("effective_from")));
                it.put("nextRate", next == null ? null : next.get("share_rate"));
                it.put("nextFrom", next == null ? null : fmtMin(next.get("effective_from")));
                it.put("configured", cur != null || next != null);
                it.put("frozen", bal.get("frozen"));
                it.put("available", bal.get("available"));
                it.put("settled", bal.get("settled"));
                it.put("deducted", bal.get("deducted"));
                it.put("grossTotal", bal.get("grossTotal"));
                it.put("fissionPending", fw.get("pendingText"));
                it.put("fissionPaid", fw.get("paidText"));
                stores.add(it);
                totalAvailable = totalAvailable.add((BigDecimal) bal.get("available"));
                totalFrozen = totalFrozen.add((BigDecimal) bal.get("frozen"));
                totalSettled = totalSettled.add((BigDecimal) bal.get("settled"));
            }
            // 会员提现按本商家全部门店汇总（含母店自身，明细表也是全商家口径）
            Map<String, Object> totF = jdbc.queryForList(                    "SELECT IFNULL(SUM(CASE WHEN w.status = 'PENDING' THEN w.amount ELSE 0 END),0) pending,"                            + " IFNULL(SUM(CASE WHEN w.status IN ('SUCCESS','PAID') THEN w.amount ELSE 0 END),0) paid"                            + " FROM lc_fission_withdraw w"                            + " WHERE w.store_id IN (SELECT id FROM lc_store WHERE factory_id = ?)", factoryId)                    .stream().findFirst().orElse(Collections.emptyMap());
            totalFissionPending = dec(totF.get("pending"));
            totalFissionPaid = dec(totF.get("paid"));
            model.addAttribute("stores", stores);
            model.addAttribute("sumAvailable", money(totalAvailable));
            model.addAttribute("sumFrozen", money(totalFrozen));
            model.addAttribute("sumSettled", money(totalSettled));
            model.addAttribute("sumFissionPending", money(totalFissionPending));
            model.addAttribute("sumFissionPaid", money(totalFissionPaid));
            model.addAttribute("grandTotal", money(totalAvailable.add(totalFissionPending)));
            // 知遇会员提现明细（会员本人提现，钱直接打给会员）
    model.addAttribute("fissionRows", jdbc.queryForList(                    "SELECT w.id, w.amount, w.fee_amount, w.status, w.created_at, w.paid_at,"                            + " DATEDIFF(NOW(), w.created_at) AS age_days,"                            + " s.store_code, s.store_name,"                            + " IFNULL(NULLIF(u.real_name,''), IFNULL(u.nickname, CONCAT('会员#', w.user_id))) member_name"                            + " FROM lc_fission_withdraw w"                            + " LEFT JOIN lc_store s ON s.id = w.store_id"                            + " LEFT JOIN lc_user u ON u.id = w.user_id"                            + " WHERE w.store_id IN (SELECT id FROM lc_store WHERE factory_id = ?)"                            + " ORDER BY w.created_at DESC LIMIT 100", factoryId));
            // 比例变更记录（谁在什么时间把比例调成多少）
            model.addAttribute("rateHistory", jdbc.queryForList(                    "SELECT c.share_rate, c.effective_from, c.created_at, s.store_code, s.store_name"                            + " FROM lc_store_share_config c LEFT JOIN lc_store s ON s.id = c.store_id"                            + " WHERE c.factory_id = ? ORDER BY c.effective_from DESC, c.id DESC LIMIT 40", factoryId));
            List<Map<String, Object>> audits = jdbc.queryForList(                    "SELECT w.id, w.amount, w.status, w.created_at, w.paid_at, w.reject_reason, w.bank_account,"                            + " s.store_code, s.store_name, st.username applicant"                            + " FROM lc_withdrawal w"                            + " LEFT JOIN lc_store s ON s.id = w.store_id"                            + " LEFT JOIN lc_store_staff st ON st.id = w.applicant_id"                            + " WHERE w.biz_type = 'SHARE' AND w.store_id IN"                            + " (SELECT id FROM lc_store WHERE factory_id = ?)"                            + " ORDER BY w.created_at DESC LIMIT 50", factoryId);
            model.addAttribute("audits", audits);
            // 指标卡（2026-12-17 列表页标准块）：口径为本商家全部二级店的分成/会员提现汇总（全量，不受表格分页 limit 影响）
            model.addAttribute("stats", ListStats.of(
                    ListStats.stat("二级店可提现合计", money(totalAvailable), "ok"),
                    ListStats.stat("冻结中（未满 30 天）", money(totalFrozen)),
                    ListStats.stat("已提现（含在途）", money(totalSettled), "accent"),
                    ListStats.stat("会员提现待审", money(totalFissionPending), totalFissionPending.compareTo(BigDecimal.ZERO) > 0 ? "warn" : ""),
                    ListStats.stat("会员提现已到账", money(totalFissionPaid), "ok")
            ));
        }
 else {
            Map<String, Object> cur = currentRate(myStoreId);
            Map<String, Object> bal = balance(myStoreId);
            model.addAttribute("rate", cur == null ? BigDecimal.ZERO : cur.get("share_rate"));
            model.addAttribute("effFrom", cur == null ? null : fmtMin(cur.get("effective_from")));
            model.addAttribute("balance", bal);
            model.addAttribute("fission", fissionWithdrawSum(myStoreId));
            model.addAttribute("records", jdbc.queryForList(                    "SELECT order_no, order_amount, share_rate, gross_share, activity_fee, share_amount,"                            + " deducted_amount, status, available_at, created_at"                            + " FROM lc_store_share_record WHERE store_id = ?"                            + " ORDER BY created_at DESC, id DESC LIMIT 100", myStoreId));
            model.addAttribute("myWithdrawals", jdbc.queryForList(                    "SELECT id, amount, status, created_at, paid_at, reject_reason"                            + " FROM lc_withdrawal WHERE store_id = ? AND biz_type = 'SHARE'"                            + " ORDER BY created_at DESC LIMIT 30", myStoreId));
            // 指标卡（2026-12-17 列表页标准块）：我的分成视角，口径为本店全量余额（balance 为账号级聚合）
            model.addAttribute("stats", ListStats.of(
                    ListStats.stat("分成比例", (cur == null || cur.get("share_rate") == null ? BigDecimal.ZERO : cur.get("share_rate")) + "%", "accent"),
                    ListStats.stat("可提现", bal.get("availableText"), "ok"),
                    ListStats.stat("冻结中（满 30 天转可提）", bal.get("frozenText")),
                    ListStats.stat("已提现", bal.get("settledText")),
                    ListStats.stat("退款冲减", bal.get("deductedText"), "danger")
            ));
        }
        return null;
    }
    // ==================== 设置比例（带生效时间） ====================
    @PostMapping("/rate")    public String setRate(@RequestParam Long storeId,                          @RequestParam BigDecimal rate,                          @RequestParam(required = false) String effectiveFrom,                          RedirectAttributes ra) {
        if (!MerchantScope.canManageStore(storeRepo, storeId)) {
            ra.addFlashAttribute("error", "无权设置该门店分成");
            return "redirect:/merchant/store-share";
        }
        Store s = storeRepo.findById(storeId).orElse(null);
        if (s == null) {
            ra.addFlashAttribute("error", "门店不存在");
            return "redirect:/merchant/store-share";
        }
        if (MerchantScope.isMasterStore(storeRepo, s)) {
            ra.addFlashAttribute("error", "母店不参与分成，只能给二级店设置");
            return "redirect:/merchant/store-share";
        }
        if (rate.compareTo(BigDecimal.ZERO) < 0 || rate.compareTo(new BigDecimal("100")) > 0) {
            ra.addFlashAttribute("error", "分成比例必须在 0-100 之间");
            return "redirect:/merchant/store-share";
        }
        LocalDateTime eff;
        try {
            eff = (effectiveFrom == null || effectiveFrom.trim().isEmpty())                    ? LocalDateTime.now().withSecond(0).withNano(0)                    : LocalDateTime.parse(effectiveFrom.trim().replace(' ', 'T'));
        }
 catch (Exception e) {
            ra.addFlashAttribute("error", "生效时间格式不正确");
            return "redirect:/merchant/store-share";
        }
        eff = eff.withSecond(0).withNano(0);
        BigDecimal r = rate.setScale(2, RoundingMode.HALF_UP);
        jdbc.update("INSERT INTO lc_store_share_config"                        + " (factory_id, store_id, share_rate, status, effective_from, created_at, updated_at)"                        + " VALUES (?, ?, ?, 'ACTIVE', ?, NOW(), NOW())"                        + " ON DUPLICATE KEY UPDATE share_rate = VALUES(share_rate), status = 'ACTIVE', updated_at = NOW()",                s.getFactoryId(), storeId, r, java.sql.Timestamp.valueOf(eff));
        ra.addFlashAttribute("success", "已设置 " + code(s.getStoreCode()) + " 分成 "                + r.toPlainString() + "%，自 " + eff.format(MIN) + " 起生效；此时间之前的订单仍按原比例结算");
        return "redirect:/merchant/store-share";
    }
    // ==================== 申请提现（二级店） ====================
    @PostMapping("/withdraw")    public String withdraw(@RequestParam BigDecimal amount,                           @RequestParam(required = false) String bankAccount,                           RedirectAttributes ra) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        Long storeId = MerchantSessionUtils.currentStoreId();
        if (factoryId == null || storeId == null) {
            ra.addFlashAttribute("error", "请先登录");
            return "redirect:/merchant/store-share";
        }
        sync(factoryId);
        Map<String, Object> bal = balance(storeId);
        BigDecimal available = (BigDecimal) bal.get("available");
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            ra.addFlashAttribute("error", "提现金额必须大于 0");
            return "redirect:/merchant/store-share";
        }
        if (amount.compareTo(available) > 0) {
            ra.addFlashAttribute("error", "可提现余额不足：当前可提 ¥" + money(available)                    + "（成交满 " + FREEZE_DAYS + " 天的分成才能提）");
            return "redirect:/merchant/store-share";
        }
        jdbc.update("INSERT INTO lc_withdrawal (store_id, applicant_id, amount, bank_account, status, biz_type, created_at)"                        + " VALUES (?, ?, ?, ?, 'PENDING', 'SHARE', NOW())",                storeId, MerchantSessionUtils.currentUserId(), amount.setScale(2, RoundingMode.HALF_UP),                bankAccount == null ? "" : bankAccount.trim());
        ra.addFlashAttribute("success", "提现申请已提交：¥" + money(amount) + "，等待母店审核");
        return "redirect:/merchant/store-share";
    }
    // ==================== 审核（母店/商家管理员） ====================
    @PostMapping("/audit/{id}")    public String audit(@PathVariable Long id,                        @RequestParam String action,                        @RequestParam(required = false) String rejectReason,                        RedirectAttributes ra) {
        Map<String, Object> w = jdbc.queryForList(                "SELECT id, store_id, status FROM lc_withdrawal WHERE id = ? AND biz_type = 'SHARE'", id)                .stream().findFirst().orElse(null);
        if (w == null) {
            ra.addFlashAttribute("error", "提现申请不存在");
            return "redirect:/merchant/store-share";
        }
        Long storeId = ((Number) w.get("store_id")).longValue();
        // 审核权只给母店/商家管理员：canManageStore 对「自己店」也返回 true，
        // 若只用它，二级店主能自己批自己的提现。
        Long myStoreId = MerchantSessionUtils.currentStoreId();
        Store mine = myStoreId == null ? null : storeRepo.findById(myStoreId).orElse(null);
        boolean canAudit = "FACTORY_ADMIN".equals(MerchantSessionUtils.currentRole())                || MerchantScope.isMasterStore(storeRepo, mine);
        if (!canAudit || !MerchantScope.canManageStore(storeRepo, storeId)) {
            ra.addFlashAttribute("error", "只有母店可以审核提现");
            return "redirect:/merchant/store-share";
        }
        if (!"PENDING".equals(w.get("status"))) {
            ra.addFlashAttribute("error", "该申请已处理");
            return "redirect:/merchant/store-share";
        }
        if ("approve".equals(action)) {
            jdbc.update("UPDATE lc_withdrawal SET status = 'APPROVED', paid_at = NOW() WHERE id = ?", id);
            ra.addFlashAttribute("success", "已通过并标记打款");
        }
 else {
            jdbc.update("UPDATE lc_withdrawal SET status = 'REJECTED', reject_reason = ? WHERE id = ?",                    rejectReason == null ? "未说明原因" : rejectReason, id);
            ra.addFlashAttribute("success", "已驳回");
        }
        return "redirect:/merchant/store-share";
    }
    /**     * 知遇会员提现审核（2026-12-02 起会员提现走母店审核）     * <p>action=pay 真调微信商家转账；action=reject 退会员余额。只允许 PENDING。</p>     */    @PostMapping("/fission-audit/{id}")    public String fissionAudit(@PathVariable Long id,                               @RequestParam String action,                               @RequestParam(required = false) String rejectReason,                               @RequestParam(required = false) String realName,                               RedirectAttributes ra) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        Map<String, Object> w = jdbc.queryForList(                "SELECT w.id, w.store_id, w.status FROM lc_fission_withdraw w"                        + " JOIN lc_store s ON s.id = w.store_id"                        + " WHERE w.id = ? AND s.factory_id = ?", id, factoryId)                .stream().findFirst().orElse(null);
        if (w == null) {
            ra.addFlashAttribute("error", "会员提现记录不存在");
            return "redirect:/merchant/store-share";
        }
        long storeId = ((Number) w.get("store_id")).longValue();
        Long myStoreId = MerchantSessionUtils.currentStoreId();
        Store mine = myStoreId == null ? null : storeRepo.findById(myStoreId).orElse(null);
        boolean canAudit = "FACTORY_ADMIN".equals(MerchantSessionUtils.currentRole())                || MerchantScope.isMasterStore(storeRepo, mine);
        if (!canAudit || !MerchantScope.canManageStore(storeRepo, storeId)) {
            ra.addFlashAttribute("error", "只有母店可以处理会员提现");
            return "redirect:/merchant/store-share";
        }
        if (!"PENDING".equals(w.get("status"))) {
            ra.addFlashAttribute("error", "该会员提现已处理（状态 " + w.get("status") + "）");
            return "redirect:/merchant/store-share";
        }
        try {
            if ("pay".equals(action)) {
                Map<String, Object> r = fissionService.payWithdrawByAudit(id, realName);
                boolean ok = Boolean.TRUE.equals(r.get("success"));
                ra.addFlashAttribute(ok ? "success" : "error", String.valueOf(r.get("message")));
            }
 else {
                if (rejectReason == null || rejectReason.trim().isEmpty()) {
                    ra.addFlashAttribute("error", "驳回要填原因（会同步给会员）");
                    return "redirect:/merchant/store-share";
                }
                fissionService.rejectWithdraw(id, rejectReason.trim());
                ra.addFlashAttribute("success", "已驳回，金额已退回会员余额");
            }
        }
 catch (Exception e) {
            ra.addFlashAttribute("error", ("pay".equals(action) ? "打款失败：" : "驳回失败：") + e.getMessage());
        }
        return "redirect:/merchant/store-share";
    }
    // ==================== 核心：分成流水同步 ====================
    /**     * 按「订单支付时间对应的比例版本」重算逐单分成，幂等。     *     * <p>比例版本按 effective_from 升序挂在门店上；每单取 paid_at 之前最近的一版。     * 找不到（该单发生在首次设置比例之前）就不分成——不拿今天的比例去算昨天的单。     */
    private void sync(Long factoryId) {
        List<Map<String, Object>> cfgs = jdbc.queryForList(                "SELECT store_id, share_rate, effective_from FROM lc_store_share_config"                        + " WHERE factory_id = ? AND status = 'ACTIVE' ORDER BY store_id, effective_from", factoryId);
        if (cfgs.isEmpty()) return;
        Map<Long, List<RateVer>> versions = new LinkedHashMap<>();
        for (Map<String, Object> c : cfgs) {
            long sid = ((Number) c.get("store_id")).longValue();
            LocalDateTime from = toLocal(c.get("effective_from"));
            if (from == null) continue;
            versions.computeIfAbsent(sid, k -> new ArrayList<>())                    .add(new RateVer(from, (BigDecimal) c.get("share_rate")));
        }
        LocalDateTime now = LocalDateTime.now();
        for (Map.Entry<Long, List<RateVer>> e : versions.entrySet()) {
            long storeId = e.getKey();
            List<RateVer> vs = e.getValue();
            vs.sort(Comparator.comparing(v -> v.from));
            /* 2026-12-03 老板口径：分成观察期 —— 店主首次登录后台后 24 小时内的订单不结算，               防止「开通当天自己刷单套差价」。从未登录过（first_login_at 为空）一律不结算。 */            LocalDateTime firstLoginAt = null;
            try {
                List<Map<String, Object>> fl = jdbc.queryForList(                        "SELECT first_login_at FROM lc_store WHERE id = ?", storeId);
                if (!fl.isEmpty()) firstLoginAt = toLocal(fl.get(0).get("first_login_at"));
            }
 catch (Exception ignore) {
                // 列不存在等异常：按未登录处理，宁可不结算也不误付
                firstLoginAt = null;
                System.out.println("[StoreShare] 读取 store " + storeId + " first_login_at 失败，本次跳过该店");
            }
            if (firstLoginAt == null) continue;
            LocalDateTime settleFrom = firstLoginAt.plusHours(24);
            List<Map<String, Object>> orders = jdbc.queryForList(                    "SELECT o.id, o.order_no, o.status, o.total_amount,"                            + " IFNULL(o.discount_amount,0) + IFNULL(o.first_order_discount,0) + IFNULL(o.blind_box_discount,0) AS activity,"                            + " COALESCE(o.pay_time, o.created_at) AS paid_at,"                            + " IFNULL(c.cost, 0) AS cost"                            + " FROM lc_spectacle_order o"                            + " LEFT JOIN (SELECT l.order_no, SUM(IFNULL(i.supply_price,0) * IFNULL(i.quantity,1)) AS cost"                            + "            FROM lc_order l JOIN lc_order_item i ON i.order_id = l.id"                            + "            GROUP BY l.order_no) c ON c.order_no = o.order_no"                            + " WHERE o.store_id = ? AND o.status NOT IN ('PENDING')"                            // 2026-12-03 老板口径：知遇会员「入会那一单」是引流单，不参与门店分成
                            + "   AND IFNULL(o.sub_order_type,'') NOT LIKE 'FISSION_PLAN%'",                    storeId);
            for (Map<String, Object> o : orders) {
                LocalDateTime paidAt = toLocal(o.get("paid_at"));
                if (paidAt == null) continue;
                if (paidAt.isBefore(settleFrom)) continue;
                // 首登 24 小时内的单不结算
                BigDecimal rate = resolveRate(vs, paidAt);
                if (rate == null) continue;
                // 首设比例之前的老单不分
                long orderId = ((Number) o.get("id")).longValue();
                String status = String.valueOf(o.get("status"));
                BigDecimal amt = dec(o.get("total_amount"));
                // 2026-12-03 老板口径：分成按利润结算，不按流水。
                // 利润 = 成交额 − 供货成本（下单时快照，商品调价不影响历史单）
                BigDecimal cost = dec(o.get("cost")).min(amt.max(BigDecimal.ZERO));
                BigDecimal profit = amt.subtract(cost).max(BigDecimal.ZERO);
                BigDecimal activity = dec(o.get("activity")).min(amt.max(BigDecimal.ZERO));
                BigDecimal gross = profit.multiply(rate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
                boolean voided = VOID_IN.contains("'" + status + "'");
                boolean paidOk = PAID_IN.contains("'" + status + "'");
                BigDecimal share = BigDecimal.ZERO;
                BigDecimal deducted = BigDecimal.ZERO;
                String recStatus;
                LocalDateTime availAt = null;
                if (voided) {
                    deducted = gross.subtract(activity).max(BigDecimal.ZERO);
                    recStatus = "DEDUCTED";
                }
 else if (paidOk) {
                    share = gross.subtract(activity).max(BigDecimal.ZERO);
                    availAt = paidAt.plusDays(FREEZE_DAYS);
                    recStatus = availAt.isAfter(now) ? "FROZEN" : "AVAILABLE";
                }
 else {
                    continue;
                }
                jdbc.update("INSERT INTO lc_store_share_record"                                + " (factory_id, store_id, order_id, order_no, order_amount, cost_amount, profit_amount,"                                + " share_rate, gross_share, activity_fee, share_amount, deducted_amount, status, available_at, created_at, updated_at)"                                + " VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,NOW(),NOW())"                                + " ON DUPLICATE KEY UPDATE"                                + " order_amount=VALUES(order_amount), cost_amount=VALUES(cost_amount),"                                + " profit_amount=VALUES(profit_amount), share_rate=VALUES(share_rate),"                                + " gross_share=VALUES(gross_share), activity_fee=VALUES(activity_fee),"                                + " share_amount=VALUES(share_amount), deducted_amount=VALUES(deducted_amount),"                                + " status=VALUES(status), available_at=VALUES(available_at), updated_at=NOW()",                        factoryId, storeId, orderId, String.valueOf(o.get("order_no")),                        amt, cost, profit, rate, gross, activity, share, deducted, recStatus,                        availAt == null ? null : java.sql.Timestamp.valueOf(availAt));
            }
        }
    }
    /** 取 at 时刻生效的比例：<= at 的最后一版 */    private static BigDecimal resolveRate(List<RateVer> vs, LocalDateTime at) {
        BigDecimal r = null;
        for (RateVer v : vs) {
            if (!v.from.isAfter(at)) r = v.rate;
            else break;
        }
        return r;
    }
    private static class RateVer {
        final LocalDateTime from;
        final BigDecimal rate;
        RateVer(LocalDateTime from, BigDecimal rate) {
            this.from = from;
            this.rate = rate;
        }
    }
    /** 当前生效比例（effective_from <= now 的最新一版） */    private Map<String, Object> currentRate(long storeId) {
        return jdbc.queryForList(                "SELECT share_rate, effective_from FROM lc_store_share_config"                        + " WHERE store_id = ? AND status = 'ACTIVE' AND effective_from <= NOW()"                        + " ORDER BY effective_from DESC LIMIT 1", storeId)                .stream().findFirst().orElse(null);
    }
    /** 已设置但还没到生效时间的下一版 */    private Map<String, Object> pendingRate(long storeId) {
        return jdbc.queryForList(                "SELECT share_rate, effective_from FROM lc_store_share_config"                        + " WHERE store_id = ? AND status = 'ACTIVE' AND effective_from > NOW()"                        + " ORDER BY effective_from ASC LIMIT 1", storeId)                .stream().findFirst().orElse(null);
    }
    /** 某店知遇会员提现汇总（会员本人提现，钱直接打给会员，不计入店主余额） */    private Map<String, Object> fissionWithdrawSum(long storeId) {
        Map<String, Object> row = jdbc.queryForList(                "SELECT IFNULL(SUM(CASE WHEN status = 'PENDING' THEN amount ELSE 0 END),0) pending,"                        + " IFNULL(SUM(CASE WHEN status IN ('SUCCESS','PAID') THEN amount ELSE 0 END),0) paid,"                        + " COUNT(*) cnt FROM lc_fission_withdraw WHERE store_id = ?", storeId)                .stream().findFirst().orElse(Collections.emptyMap());
        BigDecimal pending = dec(row.get("pending"));
        BigDecimal paid = dec(row.get("paid"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("pending", pending);
        m.put("paid", paid);
        m.put("pendingText", money(pending));
        m.put("paidText", money(paid));
        m.put("count", row.get("cnt") == null ? 0 : ((Number) row.get("cnt")).longValue());
        return m;
    }
    /** 某店分成余额（可提现 = AVAILABLE − 已申请/已通过的提现） */    private Map<String, Object> balance(long storeId) {
        Map<String, Object> row = jdbc.queryForList(                "SELECT IFNULL(SUM(CASE WHEN status='FROZEN' THEN share_amount ELSE 0 END),0) frozen,"                        + " IFNULL(SUM(CASE WHEN status='AVAILABLE' THEN share_amount ELSE 0 END),0) avail,"                        + " IFNULL(SUM(CASE WHEN status='DEDUCTED' THEN deducted_amount ELSE 0 END),0) deducted,"                        + " IFNULL(SUM(gross_share),0) gross"                        + " FROM lc_store_share_record WHERE store_id = ?", storeId)                .stream().findFirst().orElse(Collections.emptyMap());
        BigDecimal frozen = dec(row.get("frozen"));
        BigDecimal avail = dec(row.get("avail"));
        BigDecimal deducted = dec(row.get("deducted"));
        BigDecimal gross = dec(row.get("gross"));
        BigDecimal settled = dec(jdbc.queryForList(                "SELECT IFNULL(SUM(amount),0) s FROM lc_withdrawal"                        + " WHERE store_id = ? AND biz_type = 'SHARE' AND status IN ('PENDING','APPROVED')",                storeId).stream().findFirst().orElse(Collections.emptyMap()).get("s"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("frozen", frozen);
        m.put("available", avail.subtract(settled).max(BigDecimal.ZERO));
        m.put("settled", settled);
        m.put("deducted", deducted);
        m.put("grossTotal", gross);
        m.put("frozenText", money(frozen));
        m.put("availableText", money(avail.subtract(settled).max(BigDecimal.ZERO)));
        m.put("settledText", money(settled));
        m.put("deductedText", money(deducted));
        return m;
    }
    private static LocalDateTime toLocal(Object o) {
        if (o == null) return null;
        if (o instanceof java.sql.Timestamp) return ((java.sql.Timestamp) o).toLocalDateTime();
        if (o instanceof LocalDateTime) return (LocalDateTime) o;
        return null;
    }
    private static String fmtMin(Object o) {
        LocalDateTime t = toLocal(o);
        return t == null ? "" : t.format(MIN);
    }
    private static BigDecimal dec(Object o) {
        if (o == null) return BigDecimal.ZERO;
        if (o instanceof BigDecimal) return (BigDecimal) o;
        return new BigDecimal(o.toString());
    }
    private static String money(BigDecimal v) {
        return "¥" + (v == null ? BigDecimal.ZERO : v).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
    private static String code(String c) {
        return c == null || c.trim().isEmpty() ? "—" : c.trim();
    }
}
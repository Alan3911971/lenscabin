package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.AgentTask;
import com.lenscabin.common.entity.AiMarketingSkill;
import com.lenscabin.common.entity.BlindBox;
import com.lenscabin.common.entity.BlindBoxPrize;
import com.lenscabin.common.entity.BlindBoxRecord;
import com.lenscabin.common.entity.StoreDecoration;
import com.lenscabin.common.repository.AgentTaskRepository;
import com.lenscabin.common.repository.AiMarketingSkillRepository;
import com.lenscabin.common.repository.BlindBoxPrizeRepository;
import com.lenscabin.common.repository.BlindBoxRecordRepository;
import com.lenscabin.common.repository.BlindBoxRepository;
import com.lenscabin.common.repository.FissionMemberRepository;
import com.lenscabin.common.repository.StoreDecorationRepository;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.merchant.support.AppErrorText;
import com.lenscabin.merchant.support.AppMarketingStatus;
import com.lenscabin.merchant.support.AppReadEnvelope;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App「经营页」第二批只读接口（2026-11-19 新建）。
 *
 * <p>本类覆盖规格 §2 的 A1~A7 七个端点：开盲盒（A1/A2/A3）、工厂店装修（A4）、
 * AI 营销任务与技能目录（A5/A6）、知遇会员概览（A7）。
 * 营销概览（B1）与营销活动汇总（C1）在 {@link MerchantAppMarketingController}，
 * 因为它们复用同一批活动表；两个类共用 {@link AppMarketingStatus} 的状态判定，
 * <b>不复制粘贴</b>。
 *
 * <p><b>四条共同红线</b>：
 * <ol>
 *   <li><b>只读</b>：本类全是 GET，零 POST/PUT/DELETE、零 save/delete/update、零写表。
 *       「暂停盲盒」「重播开盒」「新建活动」「活动审核」「活动发布」一律不在 App 端做
 *       —— 盲盒开奖接口（{@code BlindBoxService.openBox()}）没有 HTTP 出口，
 *       做成假动画比不做更糟；</li>
 *   <li><b>门店隔离</b>：storeId 只从 {@link MerchantAppContext} 取，
 *       <b>绝不接受前端传 storeId、绝不回落默认门店</b>。A2 的单条查询额外做
 *       「盲盒归属门店 == 当前门店」校验（跨店拒绝）；</li>
 *   <li><b>不造数据</b>：查不到 ⇒ {@code hasData:false} + 空 list + 一句人话
 *       {@code emptyReason}；不补 0 冒充、不编活动名/金额/数量；</li>
 *   <li><b>状态中文与 running 服务端算</b>，前端只显示。金额 {@code BigDecimal} 原样输出，
 *       null 就是 null（前端显示「—」）。</li>
 * </ol>
 *
 * <p><b>权限</b>：类级 {@code @RequireAppRole(MANAGER)}，与经营页其余端点同档。
 */
@RestController
@RequestMapping("/merchant/api/app")
@RequireAppRole(RequireAppRole.Level.MANAGER)
public class MerchantAppBizController {

    private static final int MAX_ROWS = AppReadEnvelope.MAX_ROWS;

    /** A5 的取数口径：与 PC {@code MerchantAiMarketingController:406-430} 逐字一致 */
    private static final String MARKETING_TASK_SQL =
            "SELECT id, title, status, tokens_used, started_at, completed_at, error_message "
                    + "FROM lc_agent_task WHERE store_id = :storeId AND agent_type = 'MARKETING' "
                    + "ORDER BY id DESC LIMIT 20";

    private static final String MARKETING_TASK_COUNT_SQL =
            "SELECT COUNT(*) FROM lc_agent_task WHERE store_id = :storeId AND agent_type = 'MARKETING'";

    private final BlindBoxRepository blindBoxRepo;
    private final BlindBoxPrizeRepository blindBoxPrizeRepo;
    private final BlindBoxRecordRepository blindBoxRecordRepo;
    private final StoreDecorationRepository decorationRepo;
    private final AiMarketingSkillRepository skillRepo;
    private final FissionMemberRepository fissionMemberRepo;
    private final NamedParameterJdbcTemplate namedJdbc;

    @Autowired
    public MerchantAppBizController(BlindBoxRepository blindBoxRepo,
                                    BlindBoxPrizeRepository blindBoxPrizeRepo,
                                    BlindBoxRecordRepository blindBoxRecordRepo,
                                    StoreDecorationRepository decorationRepo,
                                    AiMarketingSkillRepository skillRepo,
                                    FissionMemberRepository fissionMemberRepo,
                                    NamedParameterJdbcTemplate namedJdbc) {
        this.blindBoxRepo = blindBoxRepo;
        this.blindBoxPrizeRepo = blindBoxPrizeRepo;
        this.blindBoxRecordRepo = blindBoxRecordRepo;
        this.decorationRepo = decorationRepo;
        this.skillRepo = skillRepo;
        this.fissionMemberRepo = fissionMemberRepo;
        this.namedJdbc = namedJdbc;
    }

    // ==================================================================
    // A1 开盲盒列表
    // ==================================================================

    /**
     * 开盲盒活动列表：GET /merchant/api/app/blind-boxes
     *
     * <p>生产实查（2026-11-19 15:05 主理人复核，store_id=1）：{@code lc_blind_box} <b>0 行</b>、
     * {@code lc_blind_box_prize} 0 行、{@code lc_blind_box_record} 0 行 ⇒ 本端点上线即
     * <b>真实空态</b>，前端显示 {@code emptyReason}，绝不摆三条假奖品。
     *
     * <p>{@code prizeCount} / {@code recordCount} 用两次分组计数查询拿（不是 N+1 逐行查）。
     */
    @GetMapping("/blind-boxes")
    public Map<String, Object> blindBoxes() {
        try {
            Long storeId = requireStore();
            LocalDateTime now = LocalDateTime.now();
            List<BlindBox> rows = blindBoxRepo.findByStoreIdOrderByCreatedAtDesc(storeId);

            Map<Long, Integer> prizeCount = countPrizesByBox(storeId);
            Map<Long, Integer> recordCount = countRecordsByBox(storeId);

            List<Map<String, Object>> list = new ArrayList<>();
            int activeCount = 0;
            for (BlindBox b : rows) {
                if (AppMarketingStatus.isLiveStatus(b.getStatus())) {
                    activeCount++;
                }
                if (list.size() >= MAX_ROWS) {
                    continue;
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", b.getId());
                m.put("title", b.getTitle());
                m.put("description", b.getDescription());
                m.put("coverImage", b.getCoverImage());
                m.put("status", b.getStatus());
                m.put("statusCn", AppMarketingStatus.statusCn(b.getStatus(),
                        b.getStartTime(), b.getEndTime(), now));
                m.put("statusNote", AppMarketingStatus.statusNote(b.getStatus(),
                        b.getStartTime(), b.getEndTime(), now));
                m.put("startTime", AppMarketingStatus.fmt(b.getStartTime()));
                m.put("endTime", AppMarketingStatus.fmt(b.getEndTime()));
                m.put("minOrderAmount", b.getMinOrderAmount());
                m.put("maxOpenPerPerson", b.getMaxOpenPerPerson());
                m.put("prizeCount", prizeCount.getOrDefault(b.getId(), 0));
                m.put("recordCount", recordCount.getOrDefault(b.getId(), 0));
                list.add(m);
            }

            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("activeCount", activeCount);
            return ok(storeId, now, rows.size(), list, extra,
                    "本店还没有配置开盲盒活动 · 可在电脑端商家后台创建");
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "开盲盒列表", "开盲盒活动读取失败，请稍后重试"));
        }
    }

    /**
     * 某个盲盒的奖品：GET /merchant/api/app/blind-boxes/{id}/prizes
     *
     * <p><b>跨店拒绝</b>：盲盒 id 是自增的，能猜到别人的 id。查到之后必须校验
     * {@code box.storeId == 当前门店}，不等就当「不存在」，不泄露别的店有没有这个盲盒。
     *
     * <p>奖品状态口径：{@code BlindBoxPrize.status} 是 {@code ACTIVE/DISABLED/EXHAUSTED}，
     * <b>与活动状态不是同一套枚举</b>，所以这里单独给中文，不复用
     * {@link AppMarketingStatus#statusCn}（那套是给 DRAFT/ACTIVE/ENDED/CANCELLED 用的，
     * 套过来会把 DISABLED 说成「其他(DISABLED)」）。
     */
    @GetMapping("/blind-boxes/{id}/prizes")
    public Map<String, Object> blindBoxPrizes(@PathVariable Long id) {
        try {
            Long storeId = requireStore();
            LocalDateTime now = LocalDateTime.now();
            BlindBox box = blindBoxRepo.findById(id).orElse(null);
            /* 跨店拒绝：别人的盲盒一律当「不存在」，不区分「不存在」与「不是你的店」，
               否则就成了「能探测别店有没有这个盲盒」的接口。 */
            if (box == null || !storeId.equals(box.getStoreId())) {
                return fail("盲盒不存在或不属于当前门店");
            }

            List<BlindBoxPrize> rows = blindBoxPrizeRepo.findByBlindBoxId(id);
            List<Map<String, Object>> list = new ArrayList<>();
            int activeCount = 0;
            for (BlindBoxPrize p : rows) {
                String st = p.getStatus();
                if ("ACTIVE".equalsIgnoreCase(st)) {
                    activeCount++;
                }
                if (list.size() >= MAX_ROWS) {
                    continue;
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", p.getId());
                m.put("prizeType", p.getPrizeType());
                m.put("prizeTypeCn", prizeTypeCn(p.getPrizeType()));
                m.put("prizeName", p.getPrizeName());
                m.put("prizeValue", p.getPrizeValue());
                m.put("discountRate", p.getDiscountRate());
                m.put("totalQuantity", p.getTotalQuantity());
                m.put("usedQuantity", p.getUsedQuantity());
                m.put("probability", p.getProbability());
                m.put("status", st);
                m.put("statusCn", prizeStatusCn(st));
                list.add(m);
            }

            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("boxId", box.getId());
            extra.put("boxTitle", box.getTitle());
            extra.put("activeCount", activeCount);
            return ok(storeId, now, rows.size(), list, extra,
                    "这个盲盒还没有配置奖品 · 可在电脑端商家后台配置");
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "盲盒奖品", "盲盒奖品读取失败，请稍后重试"));
        }
    }

    /**
     * 盲盒抽取记录：GET /merchant/api/app/blind-box-records
     *
     * <p>生产 0 行 ⇒ 上线即真实空态。
     * <p>记录状态口径 {@code PENDING/CLAIMED/EXPIRED/USED} 单独给中文。
     */
    @GetMapping("/blind-box-records")
    public Map<String, Object> blindBoxRecords() {
        try {
            Long storeId = requireStore();
            LocalDateTime now = LocalDateTime.now();
            List<BlindBoxRecord> rows = blindBoxRecordRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            List<Map<String, Object>> list = new ArrayList<>();
            for (BlindBoxRecord r : rows) {
                if (list.size() >= MAX_ROWS) {
                    continue;
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", r.getId());
                m.put("blindBoxId", r.getBlindBoxId());
                m.put("prizeName", r.getPrizeName());
                m.put("prizeType", r.getPrizeType());
                m.put("prizeTypeCn", prizeTypeCn(r.getPrizeType()));
                m.put("prizeValue", r.getPrizeValue());
                m.put("discountRate", r.getDiscountRate());
                m.put("status", r.getStatus());
                m.put("statusCn", recordStatusCn(r.getStatus()));
                m.put("consumedAmount", r.getConsumedAmount());
                m.put("claimedAt", AppMarketingStatus.fmt(r.getClaimedAt()));
                m.put("createdAt", AppMarketingStatus.fmt(r.getCreatedAt()));
                list.add(m);
            }
            return ok(storeId, now, rows.size(), list, null,
                    "本店还没有开盲盒记录");
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "盲盒记录", "开盲盒记录读取失败，请稍后重试"));
        }
    }

    // ==================================================================
    // A4 工厂店装修
    // ==================================================================

    /**
     * 装修方案列表：GET /merchant/api/app/decorations
     *
     * <p>{@code currentId} 的判定照 PC {@code MerchantDecorationController:11-15}：
     * <b>优先已发布（PUBLISHED），没有已发布才回落最近一条</b>（草稿也算，
     * 避免刚配完看不到）。都没有 ⇒ null。
     *
     * <p><b>只接了方案列表</b>：{@code StoreDecoration} 只有 {@code layoutConfig} /
     * {@code homeModules} 两份 JSON，没有「模板 / 页面 / 媒体 / 文案」四个独立数据源，
     * 所以目录里那四个子入口统一落这一屏，前端如实说明「只接了装修方案列表」。
     */
    @GetMapping("/decorations")
    public Map<String, Object> decorations() {
        try {
            Long storeId = requireStore();
            LocalDateTime now = LocalDateTime.now();
            List<StoreDecoration> rows = decorationRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            List<StoreDecoration> published =
                    decorationRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "PUBLISHED");

            Long currentId = null;
            if (!published.isEmpty()) {
                currentId = published.get(0).getId();
            } else if (!rows.isEmpty()) {
                currentId = rows.get(0).getId();
            }

            List<Map<String, Object>> list = new ArrayList<>();
            for (StoreDecoration d : rows) {
                if (list.size() >= MAX_ROWS) {
                    continue;
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", d.getId());
                m.put("templateName", d.getTemplateName());
                m.put("primaryColor", d.getPrimaryColor());
                m.put("secondaryColor", d.getSecondaryColor());
                m.put("backgroundColor", d.getBackgroundColor());
                m.put("bannerImage", d.getBannerImage());
                m.put("logoImage", d.getLogoImage());
                m.put("homeModules", d.getHomeModules());
                m.put("status", d.getStatus());
                m.put("statusCn", decorationStatusCn(d.getStatus()));
                m.put("isCurrent", d.getId() != null && d.getId().equals(currentId));
                m.put("publishedAt", AppMarketingStatus.fmt(d.getPublishedAt()));
                m.put("createdAt", AppMarketingStatus.fmt(d.getCreatedAt()));
                list.add(m);
            }

            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("currentId", currentId);
            extra.put("publishedCount", published.size());
            extra.put("scopeNote", "只显示当前登录门店的装修方案；装修的编辑与发布仍需到 PC 商家后台。");
            return ok(storeId, now, rows.size(), list, extra,
                    "本店还没有配置工厂店装修方案 · 可在电脑端商家后台配置");
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "工厂店装修", "工厂店装修方案读取失败，请稍后重试"));
        }
    }

    // ==================================================================
    // A5 / A6 AI 营销
    // ==================================================================

    /**
     * AI 营销任务历史：GET /merchant/api/app/marketing/tasks
     *
     * <p>取数口径照 PC {@code MerchantAiMarketingController:406-430}：
     * {@code lc_agent_task WHERE store_id=? AND agent_type='MARKETING' ORDER BY id DESC LIMIT 20}，
     * 但把 session 换成 {@link MerchantAppContext#currentStoreId()}（App 是 token 鉴权，
     * session 那套拿不到），并用命名参数避免拼接。
     *
     * <p>生产实查 38 条 ⇒ 这一屏有真历史可看。
     */
    @GetMapping("/marketing/tasks")
    public Map<String, Object> marketingTasks() {
        try {
            Long storeId = requireStore();
            LocalDateTime now = LocalDateTime.now();
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("storeId", storeId);

            List<Map<String, Object>> rows =
                    namedJdbc.queryForList(MARKETING_TASK_SQL, params);
            Long total = namedJdbc.queryForObject(MARKETING_TASK_COUNT_SQL, params, Long.class);

            List<Map<String, Object>> list = new ArrayList<>();
            for (Map<String, Object> r : rows) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", r.get("id"));
                m.put("title", r.get("title"));
                m.put("status", r.get("status"));
                m.put("statusCn", agentTaskStatusCn(r.get("status")));
                m.put("tokens", r.get("tokens_used"));
                m.put("startedAt", AppMarketingStatus.fmt(toTime(r.get("started_at"))));
                m.put("completedAt", AppMarketingStatus.fmt(toTime(r.get("completed_at"))));
                m.put("error", r.get("error_message"));
                list.add(m);
            }

            int realTotal = total == null ? rows.size() : total.intValue();
            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("limit", 20);
            return ok(storeId, now, realTotal, list, extra,
                    "本店还没有 AI 营销任务记录");
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "AI 营销任务", "AI 营销任务读取失败，请稍后重试"));
        }
    }

    /**
     * AI 营销技能目录：GET /merchant/api/app/marketing/skills
     *
     * <p><b>平台级目录，不是本店数据</b>：{@code lc_ai_marketing_skill} 表<b>没有 store_id 列</b>，
     * 是全局技能表（生产实查 50 条）。所以：
     * <ul>
     *   <li>不按门店过滤（表里也没有可过滤的列）；</li>
     *   <li>{@code scopeNote} 必须写明「平台级技能目录，非本店数据」，
     *       前端据此显示，不能说成「本店 50 个技能」—— 那是把平台的目录说成本店资产，
     *       店长会以为本店有 50 项专属技能能力。</li>
     * </ul>
     */
    @GetMapping("/marketing/skills")
    public Map<String, Object> marketingSkills() {
        try {
            Long storeId = requireStore();
            LocalDateTime now = LocalDateTime.now();
            List<AiMarketingSkill> rows = skillRepo.findAllByOrderByCategoryAscPriorityAsc();

            List<Map<String, Object>> list = new ArrayList<>();
            int activeCount = 0;
            for (AiMarketingSkill s : rows) {
                Integer st = s.getStatus();
                boolean on = st != null && st == 1;
                if (on) {
                    activeCount++;
                }
                if (list.size() >= MAX_ROWS) {
                    continue;
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("skillId", s.getSkillId());
                m.put("skillName", s.getSkillName());
                m.put("skillDescription", s.getSkillDescription());
                m.put("category", s.getCategory());
                m.put("status", st);
                m.put("statusCn", on ? "启用" : "停用");
                m.put("priority", s.getPriority());
                list.add(m);
            }

            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("activeCount", activeCount);
            extra.put("scopeNote", "平台级技能目录，非本店数据；"
                    + "所有门店共用同一份技能表（lc_ai_marketing_skill 没有门店列）。");
            return ok(storeId, now, rows.size(), list, extra, null);
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "AI 营销技能", "AI 营销技能读取失败，请稍后重试"));
        }
    }

    // ==================================================================
    // A7 知遇会员概览
    // ==================================================================

    /**
     * 知遇会员概览：GET /merchant/api/app/zy/overview
     *
     * <p>只给「裂变会员与提现」这一块的摘要：待审提现笔数/金额、本店裂变会员数。
     * <b>收款流水、对账单、会员余额、储值</b>各有既有端点（{@code /finance/overview}、
     * {@code /settlements}、{@code /members}、{@code /members/{id}/wallet}），
     * 这里<b>不重复造</b>，前端按子态分别去取。
     *
     * <p>口径与 {@code MerchantFissionAppApiController:70-97} 一致：待审 = 提现状态 PENDING。
     */
    @GetMapping("/zy/overview")
    public Map<String, Object> zyOverview() {
        try {
            Long storeId = requireStore();
            LocalDateTime now = LocalDateTime.now();

            int pendingWithdrawCount = 0;
            BigDecimal pendingWithdrawAmount = BigDecimal.ZERO;
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("storeId", storeId);
            List<Map<String, Object>> withdraws = namedJdbc.queryForList(
                    "SELECT amount FROM lc_fission_withdraw "
                            + "WHERE store_id = :storeId AND status = 'PENDING'", params);
            for (Map<String, Object> w : withdraws) {
                pendingWithdrawCount++;
                BigDecimal amt = toDecimal(w.get("amount"));
                if (amt != null) {
                    pendingWithdrawAmount = pendingWithdrawAmount.add(amt);
                }
            }

            int memberCount = fissionMemberRepo.findByStoreId(storeId).size();

            Map<String, Object> extra = new LinkedHashMap<>();
            extra.put("pendingWithdrawCount", pendingWithdrawCount);
            extra.put("pendingWithdrawAmount", pendingWithdrawAmount);
            extra.put("memberCount", memberCount);
            extra.put("scopeNote", "只显示当前登录门店的知遇会员裂变数据；"
                    + "提现打款与驳回在「提现审核」屏办理。");
            return ok(storeId, now, memberCount + pendingWithdrawCount, new ArrayList<>(), extra,
                    "本店还没有知遇会员裂变数据");
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "知遇会员概览", "知遇会员概览读取失败，请稍后重试"));
        }
    }

    // ==================================================================
    // 私有工具
    // ==================================================================

    private Map<String, Object> ok(Long storeId, LocalDateTime now, int total,
                                   List<Map<String, Object>> list,
                                   Map<String, Object> extra, String emptyReason) {
        String scope = extra != null && extra.get("scopeNote") != null
                ? String.valueOf(extra.get("scopeNote")) : null;
        return AppReadEnvelope.ok(storeId, now, total, list, extra, emptyReason, scope);
    }

    private Map<String, Object> fail(String message) {
        return AppReadEnvelope.fail(message);
    }

    private Long requireStore() {
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            throw new IllegalStateException("未登录或门店信息缺失");
        }
        return storeId;
    }

    /**
     * 按盲盒统计奖品数：一次分组查询拿全店，而不是每个盲盒查一次（N+1）。
     *
     * <p>{@code lc_blind_box_prize} 没有 store_id 列，只能经盲盒表关联；
     * 这里先取本店盲盒 id 集合，再按 blind_box_id 分组计数。
     */
    private Map<Long, Integer> countPrizesByBox(Long storeId) {
        Map<Long, Integer> result = new LinkedHashMap<>();
        List<BlindBox> boxes = blindBoxRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        if (boxes.isEmpty()) {
            return result;
        }
        List<Long> ids = new ArrayList<>();
        for (BlindBox b : boxes) {
            ids.add(b.getId());
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("ids", ids);
        List<Map<String, Object>> rows = namedJdbc.queryForList(
                "SELECT blind_box_id AS boxId, COUNT(*) AS n FROM lc_blind_box_prize "
                        + "WHERE blind_box_id IN (:ids) GROUP BY blind_box_id", params);
        for (Map<String, Object> r : rows) {
            Object bid = r.get("boxId");
            Object n = r.get("n");
            if (bid instanceof Number && n instanceof Number) {
                result.put(((Number) bid).longValue(), ((Number) n).intValue());
            }
        }
        return result;
    }

    /** 按盲盒统计抽取记录数（同上，一次分组查询） */
    private Map<Long, Integer> countRecordsByBox(Long storeId) {
        Map<Long, Integer> result = new LinkedHashMap<>();
        List<BlindBox> boxes = blindBoxRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        if (boxes.isEmpty()) {
            return result;
        }
        List<Long> ids = new ArrayList<>();
        for (BlindBox b : boxes) {
            ids.add(b.getId());
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("ids", ids);
        List<Map<String, Object>> rows = namedJdbc.queryForList(
                "SELECT blind_box_id AS boxId, COUNT(*) AS n FROM lc_blind_box_record "
                        + "WHERE blind_box_id IN (:ids) GROUP BY blind_box_id", params);
        for (Map<String, Object> r : rows) {
            Object bid = r.get("boxId");
            Object n = r.get("n");
            if (bid instanceof Number && n instanceof Number) {
                result.put(((Number) bid).longValue(), ((Number) n).intValue());
            }
        }
        return result;
    }

    /** BlindBoxPrize.prize_type 的中文；未知值照实包起来，不编一个类型名 */
    private String prizeTypeCn(String type) {
        String s = AppMarketingStatus.norm(type);
        switch (s) {
            case "DISCOUNT":
                return "折扣";
            case "FREE_ORDER":
                return "免单";
            case "FISSION_TASK":
                return "裂变任务";
            case "CONSUME_BALANCE":
                return "消费余额";
            case "PHYSICAL":
                return "实物";
            case "COUPON":
                return "优惠券";
            case "SERVICE":
                return "服务";
            case "":
                return "类型未设置";
            default:
                return "其他(" + (type == null ? "" : type.trim()) + ")";
        }
    }

    /** BlindBoxPrize.status（ACTIVE/DISABLED/EXHAUSTED）—— 与活动状态不同套枚举，单独给 */
    private String prizeStatusCn(String status) {
        String s = AppMarketingStatus.norm(status);
        if ("ACTIVE".equals(s)) {
            return "可抽取";
        }
        if ("DISABLED".equals(s)) {
            return "已停用";
        }
        if ("EXHAUSTED".equals(s)) {
            return "已抽完";
        }
        return s.isEmpty() ? "状态未设置" : "其他(" + status.trim() + ")";
    }

    /** BlindBoxRecord.status（PENDING/CLAIMED/EXPIRED/USED）—— 单独给 */
    private String recordStatusCn(String status) {
        String s = AppMarketingStatus.norm(status);
        if ("PENDING".equals(s)) {
            return "待领取";
        }
        if ("CLAIMED".equals(s)) {
            return "已领取";
        }
        if ("EXPIRED".equals(s)) {
            return "已过期";
        }
        if ("USED".equals(s)) {
            return "已使用";
        }
        return s.isEmpty() ? "状态未设置" : "其他(" + status.trim() + ")";
    }

    /** StoreDecoration.status（DRAFT/PUBLISHED）—— 单独给 */
    private String decorationStatusCn(String status) {
        String s = AppMarketingStatus.norm(status);
        if ("PUBLISHED".equals(s)) {
            return "已发布";
        }
        if ("DRAFT".equals(s)) {
            return "草稿";
        }
        return s.isEmpty() ? "状态未设置" : "其他(" + status.trim() + ")";
    }

    /** AgentTask.status（QUEUED/PROCESSING/COMPLETED/FAILED）—— 单独给 */
    private String agentTaskStatusCn(Object status) {
        String s = AppMarketingStatus.norm(status == null ? "" : String.valueOf(status));
        if ("QUEUED".equals(s)) {
            return "排队中";
        }
        if ("PROCESSING".equals(s)) {
            return "执行中";
        }
        if ("COMPLETED".equals(s)) {
            return "已完成";
        }
        if ("FAILED".equals(s)) {
            return "失败";
        }
        return s.isEmpty() ? "状态未设置" : ("其他(" + s + ")");
    }

    /** JDBC 取回的时间列可能是 Timestamp / LocalDateTime / String，统一转 LocalDateTime */
    private LocalDateTime toTime(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof LocalDateTime) {
            return (LocalDateTime) v;
        }
        if (v instanceof java.sql.Timestamp) {
            return ((java.sql.Timestamp) v).toLocalDateTime();
        }
        if (v instanceof java.util.Date) {
            return new java.sql.Timestamp(((java.util.Date) v).getTime()).toLocalDateTime();
        }
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return LocalDateTime.parse(s.replace(' ', 'T'));
        } catch (Exception e) {
            return null;
        }
    }

    private BigDecimal toDecimal(Object v) {
        if (v == null) {
            return null;
        }
        if (v instanceof BigDecimal) {
            return (BigDecimal) v;
        }
        try {
            return new BigDecimal(String.valueOf(v));
        } catch (Exception e) {
            return null;
        }
    }
}

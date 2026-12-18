package com.lenscabin.merchant.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.StoreAiBriefing;
import com.lenscabin.common.repository.StoreAiBriefingRepository;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MemberTouchService;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.saas.service.AiCreditService;
import com.lenscabin.saas.service.ModelRouterService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 每日经营简报（2026-11-30）
 *
 * <p>店主打开 APP 的第一个理由：昨天怎么样、今天该干什么。</p>
 *
 * <p><b>省钱设计</b>：一天一张卡。当天第一次打开才调 AI（消耗 {@code BRIEFING} 1 分）
 * 并落 {@code lc_store_ai_briefing}；同一天再打开直接读缓存，不再扣分。
 * AI 未配置/调用失败时退化为规则版建议（{@code ai_used=0}），不扣分、不报错。</p>
 *
 * <p><b>口径</b>：与 {@code /analytics/deep} 完全一致——成交 = PAID/PENDING_PROCESS/PROCESSING/SHIPPED/COMPLETED，
 * 金额取 {@code total_amount}，时间按 {@code created_at}。不另立第二套口径。</p>
 */
@RestController
@RequestMapping("/merchant/api/app/ai")
@RequireAppRole(RequireAppRole.Level.OPERATOR)
public class MerchantAppBriefingController {

    private static final Logger log = LoggerFactory.getLogger(MerchantAppBriefingController.class);

    private static final String DEAL_IN = "'PAID','PENDING_PROCESS','PROCESSING','SHIPPED','COMPLETED'";
    private static final ZoneId SH = ZoneId.of("Asia/Shanghai");

    private final JdbcTemplate jdbc;
    private final StoreAiBriefingRepository briefRepo;
    private final ModelRouterService modelRouter;
    private final AiCreditService creditService;
    private final MemberTouchService touchService;
    private final ObjectMapper mapper = new ObjectMapper();

    public MerchantAppBriefingController(JdbcTemplate jdbc,
                                         StoreAiBriefingRepository briefRepo,
                                         ModelRouterService modelRouter,
                                         AiCreditService creditService,
                                         MemberTouchService touchService) {
        this.jdbc = jdbc;
        this.briefRepo = briefRepo;
        this.modelRouter = modelRouter;
        this.creditService = creditService;
        this.touchService = touchService;
    }

    /**
     * GET /merchant/api/app/ai/briefing
     * → {success, date, cached, aiUsed, summary, todos[], stats{...}, balance}
     */
    @GetMapping("/briefing")
    public Map<String, Object> briefing(@RequestParam(value = "refresh", required = false) Integer refresh) {
        Long storeId = MerchantAppContext.currentStoreId();
        Map<String, Object> r = new LinkedHashMap<>();
        if (storeId == null) {
            r.put("success", false);
            r.put("message", "未登录或门店信息缺失");
            return r;
        }
        LocalDate today = LocalDate.now(SH);

        boolean force = refresh != null && refresh == 1;
        if (!force) {
            StoreAiBriefing cached = briefRepo.findByStoreIdAndBriefDate(storeId, today).orElse(null);
            if (cached != null) {
                return render(storeId, cached, true);
            }
        }

        Map<String, Object> stats;
        try {
            stats = collectStats(storeId, today);
        } catch (Exception e) {
            log.error("[简报] 数据聚合失败 storeId={}", storeId, e);
            r.put("success", false);
            r.put("message", "经营数据读取失败，请稍后重试");
            return r;
        }

        String summary = null;
        List<Map<String, Object>> todos = null;
        boolean aiUsed = false;
        int credits = 0;
        try {
            String ai = modelRouter.chatCompletion(storeId, "BRIEFING",
                    systemPrompt(), userPrompt(stats), null, 700, null);
            JsonNode node = parseJson(ai);
            if (node != null) {
                summary = node.path("summary").asText("");
                JsonNode arr = node.path("todos");
                if (arr.isArray() && arr.size() > 0) {
                    todos = new ArrayList<>();
                    for (JsonNode t : arr) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("t", t.path("t").asText(""));
                        m.put("why", t.path("why").asText(""));
                        m.put("go", t.path("go").asText(""));
                        if (!String.valueOf(m.get("t")).isEmpty()) todos.add(m);
                        if (todos.size() >= 3) break;
                    }
                    aiUsed = true;
                    credits = creditService.creditsOf("BRIEFING");
                }
            }
        } catch (Exception e) {
            // 失败已由 ModelRouterService 全额退分，这里只降级，不向店主抛错
            log.warn("[简报] AI 生成失败，转规则版 storeId={} err={}", storeId, e.getMessage());
        }

        if (todos == null || todos.isEmpty()) {
            todos = ruleTodos(stats);
            aiUsed = false;
            credits = 0;
        }
        if (summary == null || summary.trim().isEmpty()) {
            summary = ruleSummary(stats);
        }

        // 复用当天已有行：refresh 时是覆盖，不是新增（否则撞 uk_store_date 静默失败，缓存永远停在第一条）
        StoreAiBriefing row = briefRepo.findByStoreIdAndBriefDate(storeId, today).orElseGet(StoreAiBriefing::new);
        row.setStoreId(storeId);
        row.setBriefDate(today);
        try {
            row.setStatsJson(mapper.writeValueAsString(stats));
            row.setTodosJson(mapper.writeValueAsString(todos));
        } catch (Exception ignore) {
        }
        row.setSummary(trim(summary, 480));
        row.setAiUsed(aiUsed ? 1 : 0);
        row.setCredits(credits);
        try {
            briefRepo.save(row);
        } catch (Exception e) {
            log.warn("[简报] 缓存写入失败（不影响本次展示）storeId={}", storeId, e);
        }
        return render(storeId, row, false);
    }

    // ---------------- 数据 ----------------

    /**
     * 昨日实绩 + 前 7 日日均 + 待办基数。
     * 金额单位：元。
     */
    private Map<String, Object> collectStats(Long storeId, LocalDate today) {
        LocalDate yday = today.minusDays(1);
        LocalDate yStart = yday;
        LocalDate yEnd = today;

        Map<String, Object> y = jdbc.queryForMap(
                "SELECT COUNT(*) c, IFNULL(SUM(total_amount),0) amt FROM lc_spectacle_order " +
                        "WHERE store_id = ? AND status IN (" + DEAL_IN + ") AND created_at >= ? AND created_at < ?",
                storeId, yStart.atStartOfDay(), yEnd.atStartOfDay());
        int yOrders = ((Number) y.get("c")).intValue();
        double yRevenue = ((Number) y.get("amt")).doubleValue();

        // lc_tryon_record 的顾客列是 customer_id（不是 member_id），不要凭印象写
        Map<String, Object> tryon = jdbc.queryForMap(
                "SELECT COUNT(*) c, COUNT(DISTINCT customer_id) m FROM lc_tryon_record " +
                        "WHERE store_id = ? AND created_at >= ? AND created_at < ?",
                storeId, yStart.atStartOfDay(), yEnd.atStartOfDay());
        int yTryon = ((Number) tryon.get("c")).intValue();

        // 前 7 日（不含昨天）日均
        LocalDate pStart = yday.minusDays(7);
        Map<String, Object> prev = jdbc.queryForMap(
                "SELECT COUNT(*) c, IFNULL(SUM(total_amount),0) amt FROM lc_spectacle_order " +
                        "WHERE store_id = ? AND status IN (" + DEAL_IN + ") AND created_at >= ? AND created_at < ?",
                storeId, pStart.atStartOfDay(), yStart.atStartOfDay());
        double prevAvgOrders = ((Number) prev.get("c")).doubleValue() / 7.0;
        double prevAvgAmt = ((Number) prev.get("amt")).doubleValue() / 7.0;

        // 昨日新客（首次在本店下单）
        Integer newCust = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT o.member_id) FROM lc_spectacle_order o " +
                        "WHERE o.store_id = ? AND o.member_id IS NOT NULL " +
                        "AND o.created_at >= ? AND o.created_at < ? " +
                        "AND NOT EXISTS (SELECT 1 FROM lc_spectacle_order p WHERE p.member_id = o.member_id " +
                        "                AND p.store_id = o.store_id AND p.created_at < ?)",
                Integer.class, storeId, yStart.atStartOfDay(), yEnd.atStartOfDay(), yStart.atStartOfDay());

        // 2026-12-01：待取镜只数「眼镜已经做好、客人可以来拿」的单。
        // 原口径 = status IN DEAL_IN 且未核销，会把还在排队加工、快递在途、待付定金的单全算进来
        // （store 1 实测报 38 单，真正 READY 只有 4 单），简报因此催店主去通知一批根本不存在的到货。
        long pendingPickup = safeLong(
                "SELECT COUNT(*) FROM lc_spectacle_order WHERE store_id = ? AND status IN (" + DEAL_IN + ") " +
                        "AND picked_up_at IS NULL " +
                        "AND processing_status IN ('READY','PENDING_DELIVERY')", storeId);

        long sleep60 = safeLong(
                "SELECT COUNT(*) FROM (SELECT member_id FROM lc_spectacle_order " +
                        "WHERE store_id = ? AND member_id IS NOT NULL GROUP BY member_id " +
                        "HAVING MAX(created_at) < ?) t", storeId, today.minusDays(60).atStartOfDay());

        long monthOrders = safeLong(
                "SELECT COUNT(*) FROM lc_spectacle_order WHERE store_id = ? AND status IN (" + DEAL_IN + ") " +
                        "AND created_at >= ?", storeId, today.withDayOfMonth(1).atStartOfDay());

        // 「今天该联系几位老客」用会员触达的同一套分层，避免简报和触达页报两个数
        long dueTouch = 0;
        try {
            dueTouch = touchService.dueCount(storeId);
        } catch (Exception e) {
            log.warn("[简报] 取回访人数失败 storeId={}", storeId, e);
        }

        Double conv = yTryon > 0 ? (yOrders * 100.0 / yTryon) : null;

        Map<String, Object> s = new LinkedHashMap<>();
        s.put("yOrders", yOrders);
        s.put("yRevenue", round2(yRevenue));
        s.put("yTryon", yTryon);
        s.put("yNewCust", newCust == null ? 0 : newCust);
        s.put("conv", conv == null ? null : round2(conv));
        s.put("prevAvgOrders", round2(prevAvgOrders));
        s.put("prevAvgRevenue", round2(prevAvgAmt));
        s.put("pendingPickup", pendingPickup);
        s.put("sleep60", sleep60);
        s.put("dueTouch", dueTouch);
        s.put("monthOrders", monthOrders);
        s.put("daysInMonth", today.getDayOfMonth());
        s.put("monthDaysTotal", today.lengthOfMonth());
        s.put("dataDays", ChronoUnit.DAYS.between(yStart, yEnd));
        return s;
    }

    private long safeLong(String sql, Object... args) {
        try {
            Long v = jdbc.queryForObject(sql, Long.class, args);
            return v == null ? 0L : v;
        } catch (Exception e) {
            return 0L;
        }
    }

    // ---------------- AI ----------------

    private String systemPrompt() {
        return "你是眼镜零售门店的经营助理，服务对象是自己开店的小店主，不是连锁总部。\n" +
                "只输出一个 JSON 对象，不要 markdown、不要解释、不要多余文字。格式：\n" +
                "{\"summary\":\"一句话说清昨天怎么样（不超过60字，口语，像同事汇报）\",\n" +
                " \"todos\":[{\"t\":\"今天该做的一件具体事（不超过20字，动词开头）\",\"why\":\"依据（不超过28字，引用具体数字）\",\"go\":\"orders|members|touch|tryon|bizana\"}]}\n" +
                "规则：\n" +
                "1. todos 必须正好 3 条，按优先级排序，第一条是今天最该做的。\n" +
                "2. 每条必须是店主今天能亲手做完的动作，比如「给 3 位客人发到货提醒」，不要写「提升复购率」这种空话。\n" +
                "3. 只能用给定数据里的数字，不要编造订单、金额、人名。数据为 0 时就说「昨天没成交」，不要假装有生意。\n" +
                "4. 不要建议降价、打折、发券、退款这类涉及钱的动作；需要涉及钱时，写成「找店主确认」。\n" +
                "5. go 只能从 orders、members、touch、tryon、bizana 里选，分别对应订单、会员列表、会员回访名单、试戴、经营诊断页面。"
                + "凡是「联系老客 / 回访 / 发微信问候」这类动作，go 用 touch（那里有分层名单和现成话术，可直接复制）。";
    }

    private String userPrompt(Map<String, Object> s) {
        StringBuilder sb = new StringBuilder();
        sb.append("昨天（营业日）实绩：\n");
        sb.append("- 成交 ").append(s.get("yOrders")).append(" 单，成交金额 ").append(s.get("yRevenue")).append(" 元\n");
        sb.append("- 试戴 ").append(s.get("yTryon")).append(" 人次，新客 ").append(s.get("yNewCust")).append(" 人\n");
        sb.append("- 试戴转化率 ").append(s.get("conv") == null ? "无法计算（昨天没有试戴记录）" : s.get("conv") + "%").append("\n");
        sb.append("- 前 7 日日均：").append(s.get("prevAvgOrders")).append(" 单 / ").append(s.get("prevAvgRevenue")).append(" 元\n\n");
        sb.append("当前待办基数：\n");
        sb.append("- 眼镜已做好、等客人来取 ").append(s.get("pendingPickup")).append(" 单\n");
        sb.append("- 需要回访的老客 ").append(s.get("dueTouch")).append(" 人（已按流失程度分层，名单里有现成话术）\n");
        sb.append("- 本月累计成交 ").append(s.get("monthOrders")).append(" 单\n");
        sb.append("\n请给出今天的简报。");
        return sb.toString();
    }

    private JsonNode parseJson(String ai) {
        if (ai == null) return null;
        String t = ai.trim();
        int a = t.indexOf('{');
        int b = t.lastIndexOf('}');
        if (a < 0 || b <= a) return null;
        try {
            return mapper.readTree(t.substring(a, b + 1));
        } catch (Exception e) {
            return null;
        }
    }

    // ---------------- 规则兜底 ----------------

    private String ruleSummary(Map<String, Object> s) {
        int o = (Integer) s.get("yOrders");
        double amt = (Double) s.get("yRevenue");
        if (o == 0 && amt == 0) {
            return "昨天没有成交，试戴 " + s.get("yTryon") + " 人次。今天先把进店的人留到试戴这一步。";
        }
        return "昨天成交 " + o + " 单、" + amt + " 元，试戴 " + s.get("yTryon") + " 人次"
                + (s.get("conv") == null ? "。" : "，转化 " + s.get("conv") + "%。");
    }

    private List<Map<String, Object>> ruleTodos(Map<String, Object> s) {
        List<Map<String, Object>> list = new ArrayList<>();
        long pickup = (Long) s.get("pendingPickup");
        if (pickup > 0) {
            list.add(todo("给 " + pickup + " 位客人发到货提醒", "眼镜已做好 " + pickup + " 副，等客人来取", "orders"));
        }
        long sleep = (Long) s.get("sleep60");
        long dueTouch = (Long) s.get("dueTouch");
        if (dueTouch > 0) {
            list.add(todo("回访 " + dueTouch + " 位该联系的老客", "按流失程度排好了，点开看名单和话术", "touch"));
        } else if (sleep > 0) {
            list.add(todo("联系该回访的老客", "60 天没来的老客有 " + sleep + " 人，点开看名单", "touch"));
        }
        int tryon = (Integer) s.get("yTryon");
        if (tryon == 0) {
            list.add(todo("今天用 AI 试戴拉一位客人进店试", "昨天没有试戴记录，试戴是成交的前一步", "tryon"));
        }
        list.add(todo("看一眼这周的成交走势", "本月已成交 " + s.get("monthOrders") + " 单", "bizana"));
        return list.size() > 3 ? new ArrayList<>(list.subList(0, 3)) : list;
    }

    private Map<String, Object> todo(String t, String why, String go) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("t", t);
        m.put("why", why);
        m.put("go", go);
        return m;
    }

    // ---------------- 输出 ----------------

    private Map<String, Object> render(Long storeId, StoreAiBriefing row, boolean cached) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("date", row.getBriefDate() == null ? "" : row.getBriefDate().toString());
        r.put("cached", cached);
        r.put("aiUsed", row.getAiUsed() != null && row.getAiUsed() == 1);
        r.put("credits", row.getCredits() == null ? 0 : row.getCredits());
        r.put("summary", row.getSummary());
        List<Map<String, Object>> todos = new ArrayList<>();
        if (row.getTodosJson() != null) {
            try {
                JsonNode arr = mapper.readTree(row.getTodosJson());
                if (arr.isArray()) {
                    for (JsonNode n : arr) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("t", n.path("t").asText(""));
                        m.put("why", n.path("why").asText(""));
                        m.put("go", n.path("go").asText(""));
                        todos.add(m);
                    }
                }
            } catch (Exception ignore) {
            }
        }
        r.put("todos", todos);
        if (row.getStatsJson() != null) {
            try {
                r.put("stats", mapper.readTree(row.getStatsJson()));
            } catch (Exception ignore) {
            }
        }
        r.put("balance", creditService.readBalance(storeId));
        return r;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static String trim(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}

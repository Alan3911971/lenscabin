package com.lenscabin.admin.service.agentcore;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.admin.service.agentcore.tools.CouponQueryTool;
import com.lenscabin.admin.service.agentcore.tools.InventoryQueryTool;
import com.lenscabin.admin.service.agentcore.tools.IssueCouponTool;
import com.lenscabin.admin.service.agentcore.tools.MemberQueryTool;
import com.lenscabin.admin.service.agentcore.tools.ReachOutTool;
import com.lenscabin.admin.service.agentcore.tools.SalesQueryTool;
import com.lenscabin.common.entity.AgentTask;
import com.lenscabin.common.repository.AgentTaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数字员工门面：装配工具 → 跑引擎 → 落任务轨迹。
 *
 * 上层（Controller）只调这一个入口，不关心引擎内部。
 * 任务落 lc_agent_task：status 走 PROCESSING→COMPLETED/FAILED，
 * outputContent 存 JSON（答案 + 轨迹 + 待确认项），便于事后复盘「它到底怎么想的」。
 */
@Service
public class DigitalEmployeeService {

    private static final Logger log = LoggerFactory.getLogger(DigitalEmployeeService.class);

    /** 数字员工档案：哪些 agent 装配哪些工具、人设是什么 */
    public enum Profile {
        MARKETING("MARKETING", "营销推广"),
        OPERATIONS("OPERATIONS", "智能运营官");

        public final String code;
        public final String label;

        Profile(String code, String label) {
            this.code = code;
            this.label = label;
        }

        public static Profile of(String code) {
            for (Profile p : values()) {
                if (p.code.equalsIgnoreCase(code)) return p;
            }
            return null;
        }
    }

    private final AgentEngine engine;
    private final AgentTaskRepository taskRepo;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json = new ObjectMapper();

    /** 任务线程池。刻意只开 2 个：模型网关并发能力有限（池子 6 且排队会超时），
     *  开多了只会互相排队，不如串行稳定。 */
    private final ExecutorService pool = Executors.newFixedThreadPool(2);

    private final MemberQueryTool memberTool;
    private final SalesQueryTool salesTool;
    private final InventoryQueryTool inventoryTool;
    private final CouponQueryTool couponTool;
    private final IssueCouponTool issueCouponTool;
    private final ReachOutTool reachOutTool;

    @Autowired
    public DigitalEmployeeService(AgentEngine engine, AgentTaskRepository taskRepo, JdbcTemplate jdbc,
                                  MemberQueryTool memberTool, SalesQueryTool salesTool,
                                  InventoryQueryTool inventoryTool, CouponQueryTool couponTool,
                                  IssueCouponTool issueCouponTool, ReachOutTool reachOutTool) {
        this.engine = engine;
        this.taskRepo = taskRepo;
        this.jdbc = jdbc;
        this.memberTool = memberTool;
        this.salesTool = salesTool;
        this.inventoryTool = inventoryTool;
        this.couponTool = couponTool;
        this.issueCouponTool = issueCouponTool;
        this.reachOutTool = reachOutTool;
    }

    /**
     * 提交一次数字员工任务（异步）。
     *
     * 为什么必须异步：一次任务 5~8 轮模型调用，实测 40~90 秒，
     * 而 nginx proxy_read_timeout 是 60 秒 —— 同步必然 504（2026-10-28 实测）。
     * 所以这里只建任务行 + 提交线程池，立即返回 taskId，前端轮询结果。
     *
     * @return 已落库的任务行（status=PROCESSING）
     * @throws IllegalArgumentException agent 编码不认识 / 目标太短
     */
    public AgentTask submit(String agentCode, Long storeId, Long userId, String username, String goal) {
        Profile profile = Profile.of(agentCode);
        if (profile == null) {
            throw new IllegalArgumentException("未知的数字员工：" + agentCode);
        }
        if (goal == null || goal.trim().length() < 4) {
            throw new IllegalArgumentException("请把任务说清楚（至少 4 个字）");
        }
        if (storeId == null) {
            throw new IllegalArgumentException("未绑定门店");
        }

        AgentTask task = new AgentTask();
        task.setStoreId(storeId);
        task.setAgentType(profile.code);
        task.setTitle(profile.label + "：" + clip(goal, 60));
        task.setInputContent(goal);
        task.setStatus("PROCESSING");
        task.setTriggeredBy(username);
        task.setStartedAt(LocalDateTime.now());
        task.setCreatedAt(LocalDateTime.now());
        taskRepo.save(task);

        final Long taskId = task.getId();
        final String code = profile.code;
        pool.submit(() -> execute(taskId, code, storeId, userId, username, goal));
        return task;
    }

    /** 后台真正跑引擎的地方（不在 HTTP 线程里，所以不能碰 SessionUtils） */
    private void execute(Long taskId, String agentCode, Long storeId, Long userId,
                         String username, String goal) {
        Profile profile = Profile.of(agentCode);
        AgentTask task = taskRepo.findById(taskId).orElse(null);
        if (task == null || profile == null) return;

        AgentEngine.RunRequest req = new AgentEngine.RunRequest();
        req.storeId = storeId;
        req.userId = userId;
        req.username = username;
        req.agentType = profile.code;
        req.goal = goal;
        req.tools = toolsFor(profile);
        req.systemExtra = systemExtraFor(profile);
        req.jdbc = jdbc;
        req.taskId = taskId;
        // 4 轮 / 90s：网关 provider 队列上限 15s，单轮实测 5~12s，
        // 轮数开到 6~8 必然撞 504 或墙钟超时（2026-10-28 评测：6 轮版 3/3 失败）。
        // 4 轮 = 最多 2 次工具 + 1 次收尾，成功率优先于方案深度。
        req.budget = new AgentBudget(4, 90_000L, AgentBudget.DEFAULT_MAX_TOKENS);

        AgentResult result;
        try {
            result = engine.run(req);
        } catch (Exception e) {
            result = AgentResult.error(e.getMessage());
            log.error("[数字员工] 运行异常 profile={} storeId={} taskId={}", profile.code, storeId, taskId, e);
        }

        task.setStatus(result.ok() ? "COMPLETED" : "FAILED");
        task.setTokensUsed(result.trace.totalTokens);
        task.setErrorMessage(result.errorMsg == null ? null : clip(result.errorMsg, 450));
        task.setCompletedAt(LocalDateTime.now());
        try {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("answer", result.answer);
            out.put("stopReason", result.trace.stopReason);
            out.put("trace", result.trace.toCompactText());
            out.put("elapsedMs", result.trace.elapsedMs);
            List<Map<String, Object>> pend = new ArrayList<>();
            if (result.pending != null) {
                for (AgentToolContext.PendingAction p : result.pending) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("tool", p.tool);
                    m.put("args", p.args);
                    m.put("confirmText", p.confirmText);
                    pend.add(m);
                }
            }
            out.put("pending", pend);
            task.setOutputContent(json.writeValueAsString(out));
        } catch (Exception e) {
            task.setOutputContent(result.answer);
        }
        taskRepo.save(task);
        log.info("[数字员工] 任务完成 taskId={} status={} tokens={} elapsed={}ms",
                taskId, task.getStatus(), result.trace.totalTokens, result.trace.elapsedMs);
    }

    private List<AgentTool> toolsFor(Profile p) {
        List<AgentTool> t = new ArrayList<>();
        switch (p) {
            case MARKETING:
                // 营销：查客群 → 查券 → 提方案（发券/触达走确认卡片）
                t.add(memberTool);
                t.add(couponTool);
                t.add(salesTool);
                t.add(inventoryTool);
                t.add(issueCouponTool);
                t.add(reachOutTool);
                break;
            case OPERATIONS:
                // 运营官：看经营 → 找问题 → 给建议（不需要写工具）
                t.add(salesTool);
                t.add(inventoryTool);
                t.add(memberTool);
                t.add(couponTool);
                break;
            default:
                break;
        }
        return t;
    }

    private String systemExtraFor(Profile p) {
        switch (p) {
            case MARKETING:
                return "## 你的角色：营销推广专员\n"
                        + "任务：围绕店长给的目标，产出一份能直接执行的营销方案。\n"
                        + "工作流程：先用 query_members 看清客群规模和结构 → 用 query_sales/query_inventory "
                        + "找主推品和库存支撑 → 用 query_coupons 确认可用的券 → 再给方案。\n"
                        + "产出要求（FINAL 里必须包含）：\n"
                        + "1. 目标客群：人数 + 筛选依据（要写真实查到的数字）\n"
                        + "2. 主推商品：结合销量与库存，卖点一句话\n"
                        + "3. 优惠机制：用哪张券（写券ID和名称）、门槛与面额\n"
                        + "4. 触达话术：短信/微信文案各一版，不超过 70 字\n"
                        + "5. 执行步骤与时间：谁在什么时间做什么\n"
                        + "6. 需要人工确认的动作：发券、发短信都要落成待确认项\n"
                        + "禁止：编造券ID、编造会员数、承诺疗效或「包治」类表述。";
            case OPERATIONS:
                return "## 你的角色：智能运营官\n"
                        + "任务：诊断门店经营状况，给出可执行的改进动作。\n"
                        + "工作流程：query_sales 看趋势和客单价 → query_inventory 看缺货/滞销 → "
                        + "query_members 看客群健康度 → 综合给结论。\n"
                        + "产出要求（FINAL 里必须包含）：\n"
                        + "1. 经营快照：订单数、成交额、客单价（必须来自工具真实数据）\n"
                        + "2. 三个最值得处理的问题：按影响排序，每个写清数据依据\n"
                        + "3. 每个问题给出一个本周内能做完的动作，写清负责人角色和验收标准\n"
                        + "4. 不确定的地方明确说「数据不足，需要人工确认」，不要猜\n"
                        + "禁止：把「暂无数据」写成经营正常；禁止编造对比数据（如「同比增长」但没查过同期）。";
            default:
                return "";
        }
    }

    private String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}

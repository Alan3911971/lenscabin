package com.lenscabin.merchant.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.AgentTask;
import com.lenscabin.common.repository.AgentTaskRepository;
import com.lenscabin.saas.agentcore.DigitalEmployeeService;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.AiAutomationQueryService;
import com.lenscabin.merchant.service.DigitalEmployeeRosterService;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数字员工通用 REST API（商家后台 /merchant/ai/workbench）
 *
 *   GET  /merchant/api/ai/employee/profiles        有哪些数字员工可用
 *   POST /merchant/api/ai/employee/run             下达任务 {agentCode, goal}
 *   GET  /merchant/api/ai/employee/tasks           最近任务（闭环记录：状态/产出/待确认）
 *   GET  /merchant/api/ai/employee/task/{id}       轮询任务结果与执行轨迹
 *
 * 为什么要单独建这个而不是改 MerchantAiMarketingController：
 *   那个 controller 把 agentCode 写死成 "MARKETING"，并且耦合了微信群发/短信的执行通道。
 *   通用员工（如运营官 OPERATIONS）不需要那些通道，硬塞进去只会互相拖累 —— 这里只做
 *   「提交 + 轮询」，保持它职责单一。营销类任务产生的待确认动作，仍走原有的
 *   /merchant/api/ai/marketing/confirm 执行，不重复实现。
 *
 * 执行模型与 admin 侧一致：**异步 submit + 前端轮询**（一次任务 4 轮模型调用，
 * 实测 20~48s，同步等待必撞 nginx 读超时）。
 */
@RestController
@RequestMapping("/merchant/api/ai/employee")
public class MerchantDigitalEmployeeController {

    private static final Logger log = LoggerFactory.getLogger(MerchantDigitalEmployeeController.class);

    private final DigitalEmployeeService employeeService;
    private final AgentTaskRepository agentTaskRepo;
    private final ObjectMapper json = new ObjectMapper();
    private final DigitalEmployeeRosterService rosterService;
    private final AiAutomationQueryService queryService;

    /* 2026-11-13：名册取数逻辑搬进 DigitalEmployeeRosterService 后，本类不再直接用 JdbcTemplate，
       构造器里的 jdbc 参数一并去掉（避免留下「看起来还在查库」的假依赖） */
    @Autowired
    public MerchantDigitalEmployeeController(DigitalEmployeeService employeeService,
                                             AgentTaskRepository agentTaskRepo,
                                             DigitalEmployeeRosterService rosterService,
                                             AiAutomationQueryService queryService) {
        this.employeeService = employeeService;
        this.agentTaskRepo = agentTaskRepo;
        this.rosterService = rosterService;
        this.queryService = queryService;
    }

    // ── session 取值沿用 MerchantAiMarketingController 的口径 ──
    private Long storeId(HttpSession session) {
        /* 2026-11-13-05：原实现 s == null ? 1L : s 会在未登录/缺归属时静默落到 1 号店（读少 + 写错店），
           统一改走权威规则 AiAutomationQueryService#resolvePcStore：身份看角色，不看 id 撞号 */
        return queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
    }

    private String username(HttpSession session) {
        Object u = session.getAttribute("merchantUser");
        if (u == null) u = session.getAttribute("sessionUser");
        if (u == null) u = session.getAttribute("storeName");
        return u == null ? "店长" : String.valueOf(u);
    }

    private Long userId(HttpSession session) {
        Object v = session.getAttribute("merchantUserId");
        if (v instanceof Long) return (Long) v;
        if (v instanceof Number) return ((Number) v).longValue();
        return null;
    }

    private Map<String, Object> fail(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("error", msg);
        return m;
    }

    /** 可用数字员工清单。前端据此渲染员工选择，不写死在页面里。 */
    @GetMapping("/profiles")
    @ResponseBody
    public Map<String, Object> profiles() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (DigitalEmployeeService.Profile p : DigitalEmployeeService.Profile.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("code", p.code);
            m.put("label", p.label);
            m.put("desc", descOf(p));
            list.add(m);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("list", list);
        return r;
    }

    private String descOf(DigitalEmployeeService.Profile p) {
        switch (p) {
            case CHIEF:
                return "把一件事拆给专业同事去做（数据/运营/营销/关怀/开单/进销存/客服/技术），"
                        + "子任务各自留下任务记录，最后由它汇总成一份台账";
            case MARKETING:
                return "圈人 → 出方案 → 生成待确认发送单（涉及真发送的动作只登记、不自动执行）";
            case OPERATIONS:
                return "看经营 → 找问题 → 给建议（只读查询销售/库存/会员/优惠券，不写数据）";
            case CONCIERGE:
                return "找该联系的老客 → 起草关怀话术 → 需要权益才生成待确认发券单（不代你发送）";
            default:
                return "";
        }
    }

    // ══════════════════════════════════════════════════════════════════════
    //  数字员工名册：每个 Agent「到底有没有真在干活」
    //  取数逻辑已整体搬入 DigitalEmployeeRosterService（2026-11-13，纯搬迁，
    //  PC 与店员端 App 共用同一份口径），这里只做委托。口径说明见该 service。
    // ══════════════════════════════════════════════════════════════════════

    @GetMapping("/roster")
    @ResponseBody
    public Map<String, Object> roster(HttpSession session) {
        return rosterService.roster(storeId(session));
    }

    /** 下达任务。返回 taskId 后前端轮询 /task/{id}。 */
    @PostMapping("/run")
    @ResponseBody
    public Map<String, Object> run(@RequestBody Map<String, Object> body, HttpSession session) {
        Long sid = storeId(session);
        String agentCode = body.get("agentCode") == null ? "" : String.valueOf(body.get("agentCode")).trim();
        String goal = body.get("goal") == null ? "" : String.valueOf(body.get("goal")).trim();

        if (DigitalEmployeeService.Profile.of(agentCode) == null) {
            return fail("没有这个数字员工：" + agentCode);
        }
        if (goal.length() < 4) {
            return fail("把想做的事说清楚一点（至少 4 个字），例如「最近一个月哪些镜架卖得最好」");
        }

        try {
            AgentTask task = employeeService.submit(agentCode, sid, userId(session), username(session), goal);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("success", true);
            r.put("taskId", task.getId());
            r.put("status", task.getStatus());
            r.put("message", "已接到任务，正在执行");
            return r;
        } catch (IllegalArgumentException e) {
            return fail(e.getMessage());
        } catch (Exception e) {
            log.error("[数字员工] 提交失败 storeId={} agentCode={}", sid, agentCode, e);
            return fail("任务提交失败：" + e.getMessage());
        }
    }

    private static final DateTimeFormatter TASK_TIME = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    /** 待确认项（从任务 outputContent 的 pending 数组里取）：执行态按「真正回写过的 executed」为准，前端不猜。 */
    private List<Map<String, Object>> pendingOf(JsonNode node) {
        List<Map<String, Object>> pending = new ArrayList<>();
        JsonNode arr = node == null ? null : node.path("pending");
        if (arr == null || !arr.isArray()) return pending;
        int i = 0;
        for (JsonNode p : arr) {
            Map<String, Object> pm = new LinkedHashMap<>();
            pm.put("index", i++);
            pm.put("tool", p.path("tool").asText());
            pm.put("confirmText", p.path("confirmText").asText());
            try {
                pm.put("args", json.convertValue(p.path("args"), Map.class));
            } catch (Exception ignore) {
                pm.put("args", null);
            }
            pm.put("executed", p.path("executed").asBoolean(false));
            if (p.has("receipt")) pm.put("receipt", p.path("receipt").asText());
            if (p.has("executedAt")) pm.put("executedAt", p.path("executedAt").asText());
            pending.add(pm);
        }
        return pending;
    }

    /**
     * 最近任务（2026-12-21 闭环改造新增）。
     *
     * <p>为什么要这个接口：原工作台只有「当前这一单」的内存态，刷新就丢，失败任务也没法回看/重办。
     * 这里按门店读 lc_agent_task 的父任务行（parent_id 为空、引擎岗位、排除自动化定义行），
     * 连同 outputContent 里的 pending 执行态一起回传，工作台才能把「待你确认 → 确认执行 → 已闭环」串起来。
     */
    @GetMapping("/tasks")
    @ResponseBody
    public Map<String, Object> tasks(@RequestParam(defaultValue = "15") int limit, HttpSession session) {
        try {
            Long sid = storeId(session);
            int lim = Math.max(1, Math.min(limit, 30));
            List<Map<String, Object>> list = new ArrayList<>();
            for (AgentTask t : agentTaskRepo.findByStoreIdOrderByCreatedAtDesc(sid)) {
                if (t.getParentId() != null) continue;                     // 子任务属于派单明细，只在父任务下钻里看
                String st = t.getStatus() == null ? "" : t.getStatus().toUpperCase();
                if ("SCHEDULED".equals(st) || "PAUSED".equals(st) || "RUNNING".equals(st)) continue; // 自动化定义行
                if (DigitalEmployeeService.Profile.of(t.getAgentType()) == null) continue;          // 内容/GEO 等非引擎岗不在本页历史里

                Map<String, Object> m = new LinkedHashMap<>();
                m.put("taskId", t.getId());
                m.put("agentType", t.getAgentType());
                m.put("goal", t.getInputContent() == null ? "" : t.getInputContent());
                m.put("title", t.getTitle() == null ? "" : t.getTitle());
                m.put("status", t.getStatus());
                m.put("tokens", t.getTokensUsed());
                m.put("error", t.getErrorMessage());
                m.put("createdAt", t.getCreatedAt() == null ? "" : t.getCreatedAt().format(TASK_TIME));
                m.put("completedAt", t.getCompletedAt() == null ? "" : t.getCompletedAt().format(TASK_TIME));

                List<Map<String, Object>> pending = new ArrayList<>();
                boolean delivered = false;
                long elapsedMs = 0;
                String out = t.getOutputContent();
                if (out != null && !out.isEmpty()) {
                    try {
                        JsonNode node = json.readTree(out);
                        if (node.has("delivered")) delivered = node.get("delivered").asBoolean();
                        if (node.has("elapsedMs")) elapsedMs = node.get("elapsedMs").asLong();
                        pending = pendingOf(node);
                    } catch (Exception ignore) {
                        // outputContent 不是 JSON（旧任务/纯文本结论）：按无待确认项处理，不拖垮列表
                    }
                }
                int open = 0;
                for (Map<String, Object> p : pending) if (!Boolean.TRUE.equals(p.get("executed"))) open++;
                m.put("delivered", delivered);
                m.put("elapsedMs", elapsedMs);
                m.put("pending", pending);
                m.put("pendingOpen", open);
                list.add(m);
                if (list.size() >= lim) break;
            }
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("success", true);
            r.put("tasks", list);
            r.put("count", list.size());
            r.put("generatedAt", LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")));
            return r;
        } catch (IllegalStateException e) {
            return fail(e.getMessage());
        } catch (Exception e) {
            log.error("[数字员工] 最近任务读取失败", e);
            return fail("最近任务读取失败：" + e.getMessage());
        }
    }

    /** 轮询任务。返回结构与 /api/ai/marketing/task/{id} 保持一致，前端可复用同一套渲染。 */
    @GetMapping("/task/{id}")
    @ResponseBody
    public Map<String, Object> task(@PathVariable Long id, HttpSession session) {
        Long sid = storeId(session);
        AgentTask t = agentTaskRepo.findById(id).orElse(null);
        if (t == null) return fail("任务不存在");
        if (t.getStoreId() != null && !sid.equals(t.getStoreId())) return fail("任务不属于当前门店");

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("taskId", t.getId());
        m.put("agentType", t.getAgentType());
        m.put("status", t.getStatus());
        m.put("title", t.getTitle());
        m.put("goal", t.getInputContent() == null ? "" : t.getInputContent());
        m.put("tokens", t.getTokensUsed());
        m.put("error", t.getErrorMessage());
        m.put("startedAt", t.getStartedAt() == null ? null : String.valueOf(t.getStartedAt()));
        m.put("completedAt", t.getCompletedAt() == null ? null : String.valueOf(t.getCompletedAt()));

        String out = t.getOutputContent();
        if (out != null && !out.isEmpty()) {
            try {
                JsonNode node = json.readTree(out);
                if (node.has("answer")) m.put("answer", node.get("answer").asText());
                if (node.has("trace")) m.put("trace", node.get("trace").asText());
                if (node.has("elapsedMs")) m.put("elapsedMs", node.get("elapsedMs").asLong());
                if (node.has("stopReason")) m.put("stopReason", node.get("stopReason").asText());
                if (node.has("delivered")) m.put("delivered", node.get("delivered").asBoolean());
                // 总管家派出去的子任务树：让人能一路点到每个同事自己的结论，
                // 而不是只在汇总里听说「已安排」。子节点本身也是标准任务，
                // 复用本接口再查一次即可（/task/{子任务id}），这里只给索引。
                JsonNode kids = node.path("children");
                if (kids.isArray() && kids.size() > 0) {
                    List<Map<String, Object>> children = new ArrayList<>();
                    for (JsonNode k : kids) {
                        Map<String, Object> cm = new LinkedHashMap<>();
                        cm.put("taskId", k.path("taskId").asLong());
                        cm.put("agentType", k.path("agentType").asText());
                        cm.put("status", k.path("status").asText());
                        cm.put("tokens", k.path("tokens").asLong());
                        cm.put("elapsedSec", k.path("elapsedSec").asLong());
                        cm.put("delivered", k.path("delivered").asBoolean());
                        children.add(cm);
                    }
                    m.put("children", children);
                }
                m.put("pending", pendingOf(node));
            } catch (Exception e) {
                m.put("answer", out);
            }
        }
        return m;
    }
}

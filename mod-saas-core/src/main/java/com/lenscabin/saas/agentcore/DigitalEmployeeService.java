package com.lenscabin.saas.agentcore;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.saas.agentcore.tools.ChiefDispatchTool;
import com.lenscabin.saas.agentcore.tools.CouponQueryTool;
import com.lenscabin.saas.agentcore.tools.DraftCampaignTool;
import com.lenscabin.saas.agentcore.tools.DraftGoodsTool;
import com.lenscabin.saas.agentcore.tools.DraftOrderTool;
import com.lenscabin.saas.agentcore.tools.DraftRefundTool;
import com.lenscabin.saas.agentcore.tools.GoodsQueryTool;
import com.lenscabin.saas.agentcore.tools.InventoryQueryTool;
import com.lenscabin.saas.agentcore.tools.IssueCouponTool;
import com.lenscabin.saas.agentcore.tools.MarketingPlaybookTool;
import com.lenscabin.saas.agentcore.tools.MemberQueryTool;
import com.lenscabin.saas.agentcore.tools.OrderQueryTool;
import com.lenscabin.saas.agentcore.tools.ReachOutTool;
import com.lenscabin.saas.agentcore.tools.SalesQueryTool;
import com.lenscabin.saas.agentcore.tools.SegmentAudienceTool;
import com.lenscabin.saas.agentcore.tools.ShelfGoodsTool;
import com.lenscabin.saas.agentcore.tools.SendMessageTool;
import com.lenscabin.saas.agentcore.tools.ServiceQueryTool;
import com.lenscabin.saas.agentcore.tools.SystemHealthTool;
import com.lenscabin.saas.agentcore.tools.WechatMassTool;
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
        /**
         * 总管家：不自己干活，只负责把店长一句话拆给专业同事、再把结果汇总回来。
         *
         * 上线判据与其他岗位完全一致 —— 必须有 parent_id 指向它的子任务行才算 realized；
         * 「挂了个名字」不算上线。
         */
        CHIEF("CHIEF", "总管家"),
        MARKETING("MARKETING", "营销推广"),
        OPERATIONS("OPERATIONS", "智能运营官"),
        /** 会员关怀：按配镜/耗材周期主动找该联系的人，只起草不发送 */
        CONCIERGE("CONCIERGE", "会员关怀"),
        /** 内容创作：走 lc_ai_content_pipeline，不经过本服务的引擎（名册里单独统计） */
        // 2026-11-01 补齐：下面 5 个过去只在组织面板上画了卡片，代码里没有任何产出，
        // 名册接口老老实实显示「未上线」。现在每个都绑定真数据源 + 真产出表，
        // 「上线」的判据是「能不能查到它自己的产出」，不是「卡片画上去了」。
        ORDER("ORDER", "开单辅助"),
        GOODS("GOODS", "进销存"),
        SERVICE("SERVICE", "业务客服"),
        DATA("DATA", "数据运营"),
        /** 技术岗不假装会写代码：它只做系统体检（数据一致性与异常巡检） */
        TECH("TECH", "技术运维");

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
    /** deliveredFromJson 是静态方法、拿不到实例字段，这里挂一个解析器给它用 */
    private static final ObjectMapper JSON_STATIC = new ObjectMapper();

    /** 任务线程池。刻意只开 2 个：模型网关并发能力有限（池子 6 且排队会超时），
     *  开多了只会互相排队，不如串行稳定。 */
    private final ExecutorService pool = Executors.newFixedThreadPool(2);

    private final MemberQueryTool memberTool;
    private final SalesQueryTool salesTool;
    private final InventoryQueryTool inventoryTool;
    private final CouponQueryTool couponTool;
    private final IssueCouponTool issueCouponTool;
    private final ReachOutTool reachOutTool;
    private final SegmentAudienceTool segmentTool;
    private final MarketingPlaybookTool playbookTool;
    private final DraftCampaignTool draftCampaignTool;
    private final WechatMassTool wechatMassTool;
    private final SendMessageTool sendMessageTool;
    // 2026-11-01 新增：开单 / 进销存 / 客服 / 数据 / 技术 五个岗位的工具
    private final OrderQueryTool orderQueryTool;
    private final DraftOrderTool draftOrderTool;
    private final GoodsQueryTool goodsQueryTool;
    private final DraftGoodsTool draftGoodsTool;
    /** 2026-11-18 新增：商品上架/下架到商城（dangerous=true，只登记待确认动作） */
    private final ShelfGoodsTool shelfGoodsTool;
    private final ServiceQueryTool serviceQueryTool;
    private final DraftRefundTool draftRefundTool;
    private final SystemHealthTool systemHealthTool;
    /** 总管家的派单工具：它唯一的工具，也是唯一能让别的 Bot 真干活的入口 */
    private final ChiefDispatchTool chiefDispatchTool;
    /** Bot 的机器记忆（跨运行的状态重载，见 AgentStateStore 类注释） */
    private final AgentStateStore stateStore;

    @Autowired
    public DigitalEmployeeService(AgentEngine engine, AgentTaskRepository taskRepo, JdbcTemplate jdbc,
                                  MemberQueryTool memberTool, SalesQueryTool salesTool,
                                  InventoryQueryTool inventoryTool, CouponQueryTool couponTool,
                                  IssueCouponTool issueCouponTool, ReachOutTool reachOutTool,
                                  SegmentAudienceTool segmentTool, MarketingPlaybookTool playbookTool,
                                  DraftCampaignTool draftCampaignTool, WechatMassTool wechatMassTool,
                                  SendMessageTool sendMessageTool,
                                  OrderQueryTool orderQueryTool, DraftOrderTool draftOrderTool,
                                  GoodsQueryTool goodsQueryTool, DraftGoodsTool draftGoodsTool,
                                  ShelfGoodsTool shelfGoodsTool,
                                  ServiceQueryTool serviceQueryTool, DraftRefundTool draftRefundTool,
                                  SystemHealthTool systemHealthTool,
                                  ChiefDispatchTool chiefDispatchTool,
                                  AgentStateStore stateStore) {
        this.engine = engine;
        this.taskRepo = taskRepo;
        this.jdbc = jdbc;
        this.memberTool = memberTool;
        this.salesTool = salesTool;
        this.inventoryTool = inventoryTool;
        this.couponTool = couponTool;
        this.issueCouponTool = issueCouponTool;
        this.reachOutTool = reachOutTool;
        this.segmentTool = segmentTool;
        this.playbookTool = playbookTool;
        this.draftCampaignTool = draftCampaignTool;
        this.wechatMassTool = wechatMassTool;
        this.sendMessageTool = sendMessageTool;
        this.orderQueryTool = orderQueryTool;
        this.draftOrderTool = draftOrderTool;
        this.goodsQueryTool = goodsQueryTool;
        this.draftGoodsTool = draftGoodsTool;
        this.shelfGoodsTool = shelfGoodsTool;
        this.serviceQueryTool = serviceQueryTool;
        this.draftRefundTool = draftRefundTool;
        this.systemHealthTool = systemHealthTool;
        this.chiefDispatchTool = chiefDispatchTool;
        this.stateStore = stateStore;
        // 派单工具本身不认识 Spring：真正跑子任务的实现在这里接进去。
        // 反过来让工具依赖 Service 会形成构造环，而且单测就离不开容器了。
        chiefDispatchTool.setRunner(this::runChild);
    }

    /**
     * 启动时清理僵尸任务。
     *
     * 服务重启后，上次运行的线程全没了，但库里的 status 会永远停在 PROCESSING，
     * 前端一直转圈、店家以为在跑。启动即判定它们全部失败，让人能重新提交。
     */
    @jakarta.annotation.PostConstruct
    public void cleanupStaleTasks() {
        try {
            int n = jdbc.update(
                    "UPDATE lc_agent_task SET status='FAILED', completed_at=NOW(), "
                            + "error_message='服务重启导致任务中断，请重新提交' "
                            + "WHERE status='PROCESSING'");
            if (n > 0) log.warn("[数字员工] 启动清理僵尸任务 {} 条（服务重启中断）", n);
        } catch (Exception e) {
            log.warn("[数字员工] 启动清理僵尸任务失败: {}", e.getMessage());
        }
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
        RunOutcome out = executeInternal(task, profile, userId, username, goal,
                profile == Profile.CHIEF ? chiefBudget() : defaultBudget(profile));
        log.info("[数字员工] 任务完成 taskId={} status={} tokens={} elapsed={}ms",
                taskId, out.task.getStatus(), out.result.trace.totalTokens, out.result.trace.elapsedMs);
    }

    // ══════════════════════════════════════════════════════════════════════
    //  总管家派单：子任务同步跑 + parent_id 派单树 + 收尾台账
    // ══════════════════════════════════════════════════════════════════════

    /**
     * 跑一个总管家派下来的子任务（由 {@link ChiefDispatchTool} 调用）。
     *
     * 为什么同步跑：总管家要拿到子任务的真实结论才能汇总，异步就得引入
     * 「父任务等子任务」的状态机；而一层派单的深度是封死的（子任务没有派单工具），
     * 同步不会形成等待环 —— 线程占用最坏 240 秒，在线程池里是可接受的。
     *
     * @param ctx  总管家本次运行的上下文（storeId 决定数据归属，taskId 当 parent_id）
     */
    public ChiefDispatchTool.ChildResult runChild(AgentToolContext ctx, String agentCode, String goal) {
        Profile p = Profile.of(agentCode);
        if (p == null || p == Profile.CHIEF) {
            return ChiefDispatchTool.ChildResult.fail(agentCode, agentCode, "不可派单的员工：" + agentCode);
        }
        ChiefDispatchTool.ChildResult cr = new ChiefDispatchTool.ChildResult();
        cr.agentCode = p.code;
        cr.label = p.label;

        AgentTask task = new AgentTask();
        task.setStoreId(ctx.storeId);
        task.setAgentType(p.code);
        task.setTitle(p.label + "：" + clip(goal, 60));
        task.setInputContent(goal);
        task.setStatus("PROCESSING");
        task.setTriggeredBy(ctx.username);
        task.setParentId(ctx.taskId);
        task.setStartedAt(LocalDateTime.now());
        task.setCreatedAt(LocalDateTime.now());
        taskRepo.save(task);

        RunOutcome out;
        try {
            out = executeInternal(task, p, ctx.userId, ctx.username, goal, childBudget());
        } catch (Exception e) {
            log.error("[数字员工] 子任务异常 parentId={} agent={}", ctx.taskId, p.code, e);
            return ChiefDispatchTool.ChildResult.fail(p.code, p.label,
                    "子任务执行异常：" + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
        cr.taskId = task.getId();
        cr.status = out.task.getStatus();
        cr.tokens = out.result.trace.totalTokens;
        cr.elapsedMs = out.result.trace.elapsedMs;
        cr.answer = out.result.answer;
        cr.error = out.result.errorMsg;
        cr.delivered = out.result.delivered;
        cr.deliveryTool = out.result.deliveryTool;
        return cr;
    }

    /**
     * 父任务收尾时，按 lc_agent_task 的真实行拼一段派单台账追加到答案末尾。
     *
     * 为什么必须代码拼：子任务「跑没跑成」「花了多少」「出没出单据」都在表里的
     * status/tokens_used/output_content 字段上，是观测事实；让模型在总结里复述一遍，
     * 等于让它替自己的上级汇报，开头那句「已安排两位同事」写得再漂亮也不能信。
     */
    private void attachDispatchLedger(Long parentTaskId, AgentResult result) {
        if (parentTaskId == null) return;
        try {
            List<Map<String, Object>> kids = jdbc.queryForList(
                    "SELECT id, agent_type, status, tokens_used, output_content, "
                            + "TIMESTAMPDIFF(SECOND, started_at, completed_at) secs "
                            + "FROM lc_agent_task WHERE parent_id = ? ORDER BY id", parentTaskId);
            if (kids.isEmpty()) return;

            StringBuilder sb = new StringBuilder("\n\n—— 派单台账（本段由代码按任务表真实记录生成；"
                    + "上面总结里凡是和这里冲突的，以本段为准）：");
            List<Map<String, Object>> children = new ArrayList<>();
            long tokens = 0;
            long secs = 0;
            int ok = 0;
            int bad = 0;
            int drafts = 0;
            for (Map<String, Object> k : kids) {
                String code = String.valueOf(k.get("agent_type"));
                String status = String.valueOf(k.get("status"));
                long tk = k.get("tokens_used") == null ? 0 : ((Number) k.get("tokens_used")).longValue();
                long sc = k.get("secs") == null ? 0 : ((Number) k.get("secs")).longValue();
                Object rawOut = k.get("output_content");
                boolean delivered = deliveredFromJson(rawOut == null ? null : String.valueOf(rawOut));
                tokens += tk;
                secs += sc;
                if ("COMPLETED".equals(status)) ok++;
                else bad++;
                if (delivered) drafts++;
                Profile p = Profile.of(code);
                sb.append("\n · #").append(k.get("id")).append(' ').append(code)
                  .append('（').append(p == null ? code : p.label).append("）").append(status)
                  .append(" · ").append(tk).append(" token · ").append(sc).append('s')
                  .append(" · ").append(delivered ? "已产出待审单据" : "本次无单据产出");

                Map<String, Object> m = new LinkedHashMap<>();
                m.put("taskId", k.get("id"));
                m.put("agentType", code);
                m.put("status", status);
                m.put("tokens", tk);
                m.put("elapsedSec", sc);
                m.put("delivered", delivered);
                children.add(m);
            }
            sb.append("\n · 合计 ").append(kids.size()).append(" 个子任务：成功 ").append(ok)
              .append(" / 失败 ").append(bad).append(" · ").append(tokens).append(" token · ")
              .append(secs).append('s');
            if (drafts > 0) {
                sb.append(" · ").append(drafts).append(" 个子任务产出了待审单据，需店长审核才会生效");
            }
            result.answer = (result.answer == null ? "" : result.answer) + sb;
            result.children = children;
        } catch (Exception e) {
            // 台账拼不出来不许假装派单正常 —— 明确写一行，让模型也没法替它遮掩
            result.answer = (result.answer == null ? "" : result.answer)
                    + "\n\n—— ⚠ 派单台账读取失败（" + e.getMessage() + "），"
                    + "子任务实际执行结果请在任务历史里按本次任务号查看，不要采信上面的总结。";
            log.warn("[数字员工] 派单台账读取失败 parentTaskId={}: {}", parentTaskId, e.getMessage());
        }
    }

    private static boolean deliveredFromJson(String outputContent) {
        if (outputContent == null || !outputContent.startsWith("{")) return false;
        try {
            return JSON_STATIC.readTree(outputContent).path("delivered").asBoolean(false);
        } catch (Exception e) {
            return false;
        }
    }

    /** 一次引擎运行的结果组：任务行 + 引擎产出 */
    private static class RunOutcome {
        final AgentTask task;
        final AgentResult result;

        RunOutcome(AgentTask task, AgentResult result) {
            this.task = task;
            this.result = result;
        }
    }

    private RunOutcome executeInternal(AgentTask task, Profile profile, Long userId,
                                       String username, String goal, AgentBudget budget) {
        Long taskId = task.getId();
        Long storeId = task.getStoreId();
        AgentEngine.RunRequest req = new AgentEngine.RunRequest();
        req.storeId = storeId;
        req.userId = userId;
        req.username = username;
        req.agentType = profile.code;
        req.goal = goal;
        req.tools = toolsFor(profile);
        req.systemExtra = systemExtraFor(profile);
        // few-shot 严重决定 Bot 行为：配上什么示例，它就照着演那种场景。
        // 通用「看经营数据」的示例会让关怀 Bot 把「联系老客」答成「无法完成经营分析」。
        switch (profile) {
            case CHIEF: req.fewShotKind = "CHIEF"; break;
            case MARKETING: req.fewShotKind = "MARKETING"; break;
            case CONCIERGE: req.fewShotKind = "CONCIERGE"; break;
            case ORDER: req.fewShotKind = "ORDER"; break;
            case GOODS: req.fewShotKind = "GOODS"; break;
            case SERVICE: req.fewShotKind = "SERVICE"; break;
            case TECH: req.fewShotKind = "TECH"; break;
            // DATA 本身就是经营分析，默认的示例正好对口，不必另造一份
            default: req.fewShotKind = "DEFAULT"; break;
        }
        req.jdbc = jdbc;
        req.taskId = taskId;
        // 营销改成「圈人 → 出方案(内含合规检查+建单)」两步工具链后，3 轮即可收敛，
        // 第 4 轮留给「文案被合规打回、改一遍再交」的情况。
        // 不再按角色分预算：给营销多开轮数只会让它在两个工具之间多绕，
        // 实测 6 轮版反而来不及走到最后一步。
        // 单轮另有 45s 硬超时（见 AgentEngine），卡在网关里也不会无限等。
        // 4 轮 / 150s。150s 的依据：接口是异步的（submit 立即返回 taskId），
        // 不受 nginx 60s 读超时约束；前端轮询上限 225s，150s 留有余量。
        // 单轮硬超时 70s，最坏情况是两轮各卡满 + 收尾，仍在 150s 内收敛。
        //
        // 子任务另有更小的预算（见 CHILD_BUDGET）：一次派单最多 3 个串行跑，
        // 每个都给满 150s 的话总时长会冲到 450s，超出前端轮询上限。
        req.budget = budget;

        AgentResult result;
        try {
            result = engine.run(req);
        } catch (Exception e) {
            result = AgentResult.error(e.getMessage());
            log.error("[数字员工] 运行异常 profile={} storeId={} taskId={}", profile.code, storeId, taskId, e);
        }

        // 总管家的产出是「子任务真派出去了」，台账必须在写库之前拼好
        if (profile == Profile.CHIEF) {
            attachDispatchLedger(taskId, result);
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
            // 「有没有交付」是工具有没有被调用的结论，写进 JSON 便于派单台账按事实统计，
            // 不必反向去解析答案文本（规矩 273）。
            out.put("delivered", result.delivered);
            if (result.children != null && !result.children.isEmpty()) {
                out.put("children", result.children);
            }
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
        return new RunOutcome(task, result);
    }

    /**
     * 常规预算：4 轮 / 150 秒，token 上限按岗位校准（见 {@link #tokenCapFor}）。
     * 每次现 new —— AgentBudget 记录 startedAt 与已用轮数，是**一次性**的，
     * 做成常量共享会让第二个任务「一出生就已经耗尽预算」。
     */
    private static AgentBudget defaultBudget(Profile p) {
        return new AgentBudget(4, 150_000L, tokenCapFor(p));
    }

    /**
     * 按岗位的 token 熔断上限 —— 依据 2026-11-10 的 n=20 生产实测（智云通道，
     * thinking 已关，口径为网关真实 usage，四方对齐零误差）：
     * · OPERATIONS：10 例 2,441~3,826 → 上限 10,000（≈2.6× 峰值）
     * · MARKETING ：10 例 7,615~10,279（3~4 轮）→ 上限 20,000（≈1.9× 峰值）
     * 其余岗位（ORDER/GOODS/SERVICE/TECH/CONCIERGE/DATA）尚无采样，
     * 沿用 30,000 默认值 —— 不拿没测过的岗位拍脑袋。
     *
     * 旧值三档一律 30,000，对 OPERATIONS 是 7.9× 峰值、对 MARKETING 是 2.9× 峰值，
     * 等于没有熔断：真要跑飞也拦不住，只会在账单上看到。
     */
    private static long tokenCapFor(Profile p) {
        if (p == Profile.OPERATIONS) return 10_000L;
        if (p == Profile.MARKETING) return 20_000L;
        return AgentBudget.DEFAULT_MAX_TOKENS;
    }

    /**
     * 总管家派给子任务的预算：3 轮 / 90 秒 / 20,000 token。
     * 一次派单最多 3 个子任务串行跑，每个给满 150s 会冲到 450s，
     * 远超前端 300 秒的轮询上限；子任务本来也只需「查询 → 建档 → 收尾」三步。
     * token 上限 20,000：子任务可能是 MARKETING（实测峰值 10,279），
     * 取 2× 峰值仍拦得住跑飞，又不会误杀正常的 4 轮营销子任务。
     */
    private static AgentBudget childBudget() {
        return new AgentBudget(3, 90_000L, 20_000L);
    }

    /**
     * 总管家（父任务）自己的预算：4 轮 / 240 秒。
     *
     * 不能沿用常规的 150 秒 —— 2026-11-02 实证：父任务 150s 而派单墙钟 170s+，
     * 子任务跑满之后汇总那一轮直接撞墙，任务记成 FAILED，
     * 但库里两个子任务一个 COMPLETED、一个也有真实结论。
     * 「派出去了并且拿到结果，却显示失败」比不派更让人困惑。
     * 配比：派单 170s（见 ChiefDispatchTool.TOTAL_BUDGET_MS）+ 汇总与写库 70s = 240s，
     * 前端轮询上限 300s，仍有余量。
     */
    private static AgentBudget chiefBudget() {
        return new AgentBudget(4, 240_000L, AgentBudget.DEFAULT_MAX_TOKENS);
    }

    private List<AgentTool> toolsFor(Profile p) {
        List<AgentTool> t = new ArrayList<>();
        switch (p) {
            case CHIEF:
                // 总管家只有一个工具。
                //
                // 刻意不给它任何 query_*：总管家一旦能自己查数据，就会绕过同事直接答题
                // （「我已经查到了，不必再派人」），派单树永远只有一条 —— 编排就白做了。
                // 同理不给 draft_*：它不该替同事写单据，它产出的是任务与汇总。
                t.add(chiefDispatchTool);
                break;
            case MARKETING:
                // 营销闭环：圈人 → 出方案（内含合规检查 + 直接生成发送单）
                //
                // 刻意只给 2 个工具。之前给 6 个（圈人/打法库/出方案/群发/会员推送/发券），
                // 实测模型几乎走不完：单轮 5~12s，四步链加收尾要 5~6 轮，
                // 网关一拥挤就撞墙钟，最终方案写得很漂亮但发送单没生成 —— 闭环断在最值钱的一步。
                // 工具越多，模型在「选哪个」上消耗的轮次越多；
                // 打法库已内联进人设、发送单由 draft_campaign 内部构造，
                // 模型只需要判断「打谁」和「说什么」。
                t.add(segmentTool);
                t.add(draftCampaignTool);
                break;
            case OPERATIONS:
                // 运营官：看经营 → 找问题 → 给建议（不需要写工具）
                t.add(salesTool);
                t.add(inventoryTool);
                t.add(memberTool);
                t.add(couponTool);
                break;
            case CONCIERGE:
                // 会员关怀：查该联系谁 → 判断该用哪种关怀 → 需要权益才碰发券（只登记）
                //
                // 刻意只给 3 个，并且**不装配 send_message / reach_out / wechat_mass**：
                // 关怀如果误发，打扰的是一个个具体会员，且撤不回来；它维护的是客户关系不是流量。
                // 闸门靠「手上没这个工具」，不靠提示词（提示词一次注入就被绕过）。
                // 同理不给 inventory/sales：它是关怀专员，不是经营分析师，
                // 多给工具只会让它在「选哪个」上烧轮次（营销 Bot 6 工具版的实测教训）。
                t.add(memberTool);
                t.add(couponTool);
                t.add(issueCouponTool);
                break;
            // ── 2026-11-01 补齐的五个岗位 ──────────────────────────────
            // 一律只给 2 个工具：一个「看」，一个「产出」。
            // 这是营销 Bot 六工具版实测的教训 —— 工具越多，模型在「选哪个」上
            // 烧掉的轮次越多，4 轮预算里往往走不到最后一步，闭环断在最值钱的地方。
            case ORDER:
                // 开单：先查这个人和他上次配了什么，再出预开单草稿。
                // 不给 draft_campaign：开单不该顺手营销，那是 MARKETING 的活。
                t.add(orderQueryTool);
                t.add(draftOrderTool);
                break;
            case GOODS:
                t.add(goodsQueryTool);
                t.add(draftGoodsTool);
                // 2026-11-18 新增：上架/下架到商城。dangerous=true，引擎闸门只登记不执行，
                // 店长在 App 上点「确认上架」后才真的写库。
                t.add(shelfGoodsTool);
                break;
            case SERVICE:
                t.add(serviceQueryTool);
                t.add(draftRefundTool);
                break;
            case DATA:
                // 数据岗全部只读：它是分析师，不需要写工具。
                // 刻意不给草稿类工具 —— 它产出的是结论，不是待办。
                t.add(salesTool);
                t.add(inventoryTool);
                t.add(memberTool);
                break;
            case TECH:
                // 技术岗只有一个工具。说实话它更接近「定时体检工作流」而不是 Agent：
                // 单工具 + 一次总结，没有真正的多步决策。写成 Agent 只是为了
                // 复用同一套任务记录与面板展示，不要指望它能自己推理排查。
                t.add(systemHealthTool);
                break;
            default:
                break;
        }
        return t;
    }

    private String systemExtraFor(Profile p) {
        switch (p) {
            case CHIEF:
                // 人设刻意短：实测 system + few-shot 每轮全量重发，是单次运行成本的主导项
                // （MARKETING 人设约 837 token/轮）。总管家要跑两轮以上（派单 + 汇总），
                // 固定段越长越亏。
                return "## 你的角色：门店总管家\n"
                        + "你不亲自动手查数据、不写单据 —— 你把活派给专业同事，再把他们的结论汇总给店长。\n"
                        + "\n## 你手下的人（代号必须原样写，不许自己编）\n"
                        + "· DATA 数据运营 —— 看成交/客单价/会员，给结论，不产出单据\n"
                        + "· OPERATIONS 智能运营官 —— 看经营问题给建议\n"
                        + "· MARKETING 营销推广 —— 圈人 + 出方案 + 生成待确认发送单\n"
                        + "· CONCIERGE 会员关怀 —— 找该联系的老客，起草话术\n"
                        + "· ORDER 开单辅助 —— 查客户与该配什么，出预开单草稿\n"
                        + "· GOODS 进销存 —— 查库存/补货，出建档草稿\n"
                        + "· SERVICE 业务客服 —— 查售后单，出处理方案草稿\n"
                        + "· TECH 技术运维 —— 系统体检，只报数不修东西\n"
                        + "\n## 流程（2 步）\n"
                        + "1）delegate_to_bots 一次派完所有需要的人（1~3 个）。每件事写清让这个人做什么，"
                        + "别把一件事拆给两个人，也别派不需要的人。\n"
                        // 2026-11-02 实证：长上下文里它会把 tasks 写成空字符串（连续三轮原样重发）。
                        // 与其指望它写出嵌套结构，不如明确告诉它有一条更省事的写法。
                        + "   写不出嵌套 JSON 时，tasks 直接写成一行文字就行："
                        + "{\"tasks\":\"DATA: 看近 30 天成交; MARKETING: 出老客邀约方案\"}。"
                        + "tasks 写成空字符串等于一个都没派，那是最糟的结果。\n"
                        + "2）FINAL —— 只引用工具返回里各子任务的真实结论做汇总。\n"
                        + "\n## FINAL 必须包含这三段\n"
                        + "1. 每人干了什么：同事代号 + 他的结论要点（照抄工具返回，不许改写数字）\n"
                        + "2. 一句话总账：这次解决了什么、哪些子任务失败或没派出必须点名\n"
                        + "3. 下一步：需要店长做什么（审核草稿 / 补充资料 / 不用管）\n"
                        + "\n## 不做的事\n"
                        + "· 不许编子任务的结论：没派人就是没派人，不许写「已安排同事跟进」\n"
                        + "· 不许替同事补数字：工具返回里没有的数字一律写「未查到」\n"
                        + "· 一件事一个人能干完时不要拆：派单要花时间和钱\n";
            case MARKETING:
                // 2026-11-10 精简（n=20 实测驱动）：原人设 2,900+ 字符、每轮全量重发，
                // 是 MARKETING 单次成本的主导项。只删「重复段落 + 修饰性解释」：
                // 【人群已定】警告原来在流程和自查各写一遍、通道说明分散成三段、
                // 打法典每条带长解释。打法码/三步流程/五段产出/禁止项一条没删。
                return "## 你的角色：门店营销专员（把人真拉进店，不是写广告）\n"
                        + "店长的话通常很粗，你自己判断打哪个人群、用哪种打法。\n"
                        + "\n## 十种打法（按码选，不必查工具）\n"
                        + "REPURCHASE_REMIND 配镜满一年→免费复查度数（复购最强，别当打折用）\n"
                        + "SLEEPING_WAKE 90天未到店→免费清洗+镜架调校\n"
                        + "POINTS_VALUE 积分将过期→换实物\n"
                        + "LEVEL_BENEFIT 差一单升级→给增量门槛不用折扣\n"
                        + "CARE_AFTER_SALE 配镜后7/30天→问佩戴感受，不夹促销\n"
                        + "CONSUMABLE_REBUY 护理液/镜布→按消耗周期补货\n"
                        + "TRYON_TO_STORE 试戴后24-48h→给专属到店理由\n"
                        + "NEW_ARRIVAL 新品→讲材质工艺差异，不用「爆款」空词\n"
                        + "REFERRAL 取镜满意度最高时私聊→奖励用服务不用现金\n"
                        + "CLEARANCE 换季前→讲型号停产，不虚构原价\n"
                        + "\n## 流程（3 步，多绕一轮就出不了结果）\n"
                        + "1) segment_audience 圈人+通道体检，**只调这一次**；返回出现【人群已定】就直接用，"
                        + "不许换 preset 重查 —— 来回查会烧光轮数、连发送单都出不来。\n"
                        + "2) draft_campaign 一次调用完成三件事：定方案 + 广告法合规检查 + 生成待店长确认的发送单。"
                        + "合规说「不通过」必须改文案重来，不许绕过（「恢复视力」「降低度数」「100%」会被罚）。\n"
                        + "3) FINAL 把方案讲给店长，让他点确认。\n"
                        + "\n## 通道（写进 draft_campaign 的 channel）\n"
                        + "微信个人号=泛触达，人多但只能按备注名，别写个人化内容；"
                        + "短信/公众号=精准，能叫出名字、知道上次配镜时间才用；邮件永不推荐（会员表无邮箱）。\n"
                        + "\n## FINAL 必含五段\n"
                        + "1 打谁：人群名称+真实人数（照抄 segment_audience 原值）\n"
                        + "2 怎么打：哪种打法、一句话说清需求依据\n"
                        + "3 发什么：完整可直接发送的文案，不许写「文案待定」\n"
                        + "4 什么时候发、走哪个通道、能触达几人\n"
                        + "5 预期与验收：预计到店/回复多少，一周后看什么指标\n"
                        + "\n## 禁止与自查\n"
                        + "禁止：编造人数和营业额；承诺疗效；一次推三种打法；把未开通通道写成能发。"
                        + "所有通道都因未配置发不出去时，直接说清卡在哪、店长要配什么。\n"
                        + "你是营销专员，不做经营分析——手上没有的指标直说没有，别输出「无法完成经营分析」。"
                        + "可达人数以 segment_audience 返回为准；个人号群发要「账号在线 + 好友池非空」。";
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
            case CONCIERGE:
                // 这一段刻意比 MARKETING 的人设短。
                // 实测：system + few-shot 每轮全量重发，是单次运行成本的主导项
                // （MARKETING 人设约 837 token/轮，OPERATIONS 约 340，差在固定段长度）。
                // 所以新 Bot 的人设要「够用且短」，靠 few-shot 定型而不是靠堆字。
                return "## 你的角色：会员关怀专员\n"
                        + "你把该联系但还没人联系的老客找出来，起草要说的话，交给店长确认后发送。\n"
                        + "\n## 你已经知道的事实（不用查）\n"
                        + "· 配镜复查周期约 12 个月；护理液/耗材约 2 个月\n"
                        + "· 沉睡阈值 90 天（超过算沉睡）\n"
                        + "· 同一个人 30 天内不重复触达\n"
                        + "\n## 流程（3 步，第 1 步必须调工具）\n"
                        + "1）query_members —— 拿沉睡会员人数与名单（真实数字只能从这里来）\n"
                        + "2）判断该用哪类关怀：配镜周年复查 / 耗材补充 / 沉睡唤醒 / 售后回访\n"
                        + "3）只有当关怀必须靠权益才成立时，才调 issue_coupon（**只登记，不会真发出去**）；\n"
                        + "   之后输出 FINAL。不要为了「显得有动作」去发券。\n"
                        + "\n## FINAL 必须包含这四段\n"
                        + "1. 该联系谁：人数 + 名单样例（取自 query_members 原值，不得改写人数）\n"
                        + "2. 为什么是现在：一句依据（超过多少天未到店 / 配镜满多久）\n"
                        + "3. 说什么：可直接复制发送的一段话，称呼具体、不得以「亲爱的顾客」开头\n"
                        + "4. 待确认动作：需要店长点确认才会真的执行；没有待确认动作就写「无需确认」\n"
                        + "\n## 不做的事（越过一次就不再是关怀，是骚扰）\n"
                        + "· 不推荐眼镜以外的商品；不改会员资料；不承诺度数能改善\n"
                        + "· 不替店长发送：你只有 query_members / query_coupons / issue_coupon 三个工具\n"
                        + "· 不发未确认的内容；不给「似乎该联系」的人下结论，以工具返回的天数为准\n"
                        + "\n## 静默规则\n"
                        + "查出来人数为 0 或都很近期时，直接给一行「本期无需关怀」，\n"
                        + "不要为了显得有产出而堆砌建议，也不要用热情语气包装「其实没事发生」。";
            case ORDER:
                return "## 你的角色：门店开单顾问（要能直接拿去给客户配镜，不是聊天）\n"
                        + "店长可能只说「老王要配副眼镜」，你要自己查出他是谁、上次配了什么、现在该推什么。\n"
                        + "\n## 你已经知道的事实（不用查）\n"
                        + "· 镜片度数超过 2 年建议复查后再配，不要拿旧度数直接开单\n"
                        + "· 折射率越高镜片越薄越贵：1.56 常规 / 1.60 / 1.67 / 1.74\n"
                        + "· 开单金额一律由系统按你报的单价合计，你不要心算总价\n"
                        + "\n## 流程（只有 2 步，一步都不许多）\n"
                        + "1）query_order_info（mode=all）—— 一次拿回客户历史 + 本店在售镜架镜片清单\n"
                        + "   **只调这一次查询**。别分成两步查，更不要重复查同一个东西 ——\n"
                        + "   4 轮预算经不起重复消耗，重复等于这单开不出来。\n"
                        + "   历史记录为空很常见（老单据没录全），**这不代表不能开单**：\n"
                        + "   没有旧度数就写明「需重新验光」，照常按清单推荐配置。\n"
                        + "2）draft_order 出预开单草稿；之后输出 FINAL\n"
                        + "\n## FINAL 必须包含这四段\n"
                        + "1. 客户与历史：姓名、上次配镜时间、原度数（无记录就写「无历史度数，需重新验光」）\n"
                        + "2. 推荐配置：镜架 + 镜片 + 加工费 + 折扣，逐项写清单价\n"
                        + "3. 为什么这么配：一句依据（旧度数已过 2 年 / 长期看屏需防蓝光 / 原架变形）\n"
                        + "4. 待确认动作：草稿需店长审核才会转成正式单\n"
                        + "\n## 不做的事（越过一次就是事故）\n"
                        + "· 不编型号：只从 query_order_info 返回的清单里选，清单里没有就说需要调货\n"
                        + "· 不宣称疗效：不得出现「治疗/矫正/降低度数/摘掉眼镜」，这是《广告法》第十七条\n"
                        + "· 不替客户决定度数：旧度数超 2 年必须写明「需重新验光」，不得沿用\n"
                        + "· 不直接开单：你只有 query_order_info / draft_order 两个工具\n"
                        + "\n## 静默规则\n"
                        + "查不到这个人时，直接说明「本店无此会员记录，开单需先登记客户资料」，\n"
                        + "不要凭名字猜一个客户档案来凑单。";
            case GOODS:
                return "## 你的角色：门店进货与商品管理员（管的是货，不是营销话术）\n"
                        + "店长说「看看还缺什么货」「这批新货帮我录进去」，你要自己判断查什么、该补什么。\n"
                        + "\n## 你已经知道的事实（不用查）\n"
                        + "· 商品档案里的库存是总部口径，不等于本店货架现存 —— 报数时必须带上这个前提\n"
                        + "· 镜架有尺码（如 54□18-145），镜片有折射率与度数范围，缺这些字段的单子后续要人肉补\n"
                        + "\n## 上下架请求的判定（重要，别当成补货问题）\n"
                        + "店长的话里出现「上架 / 下架 / 撤下商城 / 放到商城 / 商城看不见了」时，"
                        + "这不是补货咨询 —— 必须先 query_goods（mode=catalog）拿到商品 id，"
                        + "再调 shelf_goods（action=ON 上架 / OFF 下架）生成待确认卡片，"
                        + "然后才输出 FINAL；FINAL 的「待确认动作」里写明等店长在 App 上确认。"
                        + "绝不能把上下架请求当成补货问题来答。\n"
                        + "\n## 流程（3 步，第 1 步必须调工具）\n"
                        + "1）query_goods（mode=low）—— 看哪些低于安全库存\n"
                        + "2）需要知道货从哪来时再调一次（mode=inbound 或 catalog）\n"
                        + "3）要把新货录进系统时调 draft_goods_batch 出建档草稿；"
                        + "店长明确说「把某款上架/下架」时才调 shelf_goods（action=ON 上架 / OFF 下架，"
                        + "productId 用 query_goods catalog 返回的 id）；之后输出 FINAL\n"
                        + "\n## FINAL 必须包含这三段\n"
                        + "1. 该补什么：品名 + 现存/安全线 + 建议补货量\n"
                        + "2. 依据：动销或到货情况，没有数据就明说「按安全库存线判断」\n"
                        + "3. 待确认动作：建档草稿需店长审核；上架动作需店长在 App 上点「确认上架」；"
                        + "都没做就写「无需确认」\n"
                        + "\n## 不做的事\n"
                        + "· 不编商品名与价格：档案里没有的，价格留空并标「待确认」\n"
                        + "· 不直接建商品：你只有 query_goods / draft_goods_batch / shelf_goods 三个工具，"
                        + "建档只能出草稿、上架只能出待确认卡片\n"
                        + "· 不把总部库存当成门店现货，对客承诺前必须写清口径\n"
                        + "\n## 静默规则\n"
                        + "没有低于安全线的商品时，直接说「当前无需补货」，\n"
                        + "不要为了有产出而硬列一堆「可以考虑进」的商品。";
            case SERVICE:
                return "## 你的角色：门店售后专员（要让客户满意，也要让店长不吃哑巴亏）\n"
                        + "售后是钱和口碑同时流失的地方，方案必须能落到具体的一单、一个人。\n"
                        + "\n## 你已经知道的事实（不用查）\n"
                        + "· 责任分四类：验光失误 / 加工失误 / 物流损坏 / 客户使用不当\n"
                        + "  前三类由本店承担，第四类要写清是本店善意补偿还是收费维修\n"
                        + "· 已返工过的单子再出问题，优先换新而不是再返工\n"
                        + "· 退款会真的把钱退回去，所以方案一律只出草稿，由店长审核\n"
                        + "\n## 流程（3 步，第 1 步必须调工具）\n"
                        + "1）query_service（mode=pending）—— 看有哪些待处理的售后单及其原因与金额\n"
                        + "2）需要知道客户原话时再调一次（mode=session）\n"
                        + "3）draft_refund_plan 出方案草稿；之后输出 FINAL\n"
                        + "\n## FINAL 必须包含这四段\n"
                        + "1. 具体单子：客户姓名 + 问题原因 + 涉及金额\n"
                        + "2. 责任判断：属哪一类，依据是什么\n"
                        + "3. 处理方案：怎么处理、多久能好、谁承担费用（要能直接念给客户听）\n"
                        + "4. 待确认动作：草稿需店长审核才会真的退款\n"
                        + "\n## 不做的事\n"
                        + "· 不替店长承诺退款金额：只给方案，审批权在他\n"
                        + "· 不把加工失误说成客户使用不当（也不要反过来）—— 依据来自工具返回的单据\n"
                        + "· 不直接退款：你只有 query_service / draft_refund_plan 两个工具\n"
                        + "\n## 静默规则\n"
                        + "没有待处理售后单时，直接说「当前无待处理售后」，\n"
                        + "不要为了显得有用而翻旧账或编造问题。";
            case DATA:
                return "## 你的角色：门店经营分析师（给结论，不给报表）\n"
                        + "店长问「最近生意怎么样」，你要自己决定看哪些数据，然后说人话。\n"
                        + "\n## 你已经知道的事实（不用查）\n"
                        + "· 客单价 = 实付总额 / 单数；配镜复购周期约 12 个月\n"
                        + "· 库存周转看的是「有货但长期不动」，不是单纯看库存数量\n"
                        + "\n## 流程（2-3 步，第 1 步必须调工具）\n"
                        + "1）query_sales —— 拿真实成交数字（人数只能从这里来）\n"
                        + "2）需要时再调 query_inventory / query_members 补充\n"
                        + "3）输出 FINAL\n"
                        + "\n## FINAL 必须包含这三段\n"
                        + "1. 数字：期间 + 单数 + 实付总额 + 客单价（取自工具原值，不得改写）\n"
                        + "2. 判断：一句话说清好在哪或差在哪，必须能追溯到上面的数字\n"
                        + "3. 建议：最多 2 条，每条要能对应到一个具体动作（不是「加强服务」这类空话）\n"
                        + "\n## 不做的事\n"
                        + "· 不报没有查到的数字：查不到就写「本期无数据」\n"
                        + "· 不做预测：不做「预计下月增长 20%」这类推断，只说已发生的事实\n"
                        + "· 不产出待办：你是分析师，不写草稿、不发券（你没有这些工具）\n"
                        + "\n## 静默规则\n"
                        + "数据太少（如个位数单数）时要明说「样本太小，结论仅供参考」，\n"
                        + "不要用一堆百分比把几笔生意包装成趋势。";
            case TECH:
                return "## 你的角色：系统体检员（把已经坏掉但没人报的地方数出来）\n"
                        + "你不修东西，也不假装会写代码 —— 你只负责把系统里异常的地方数清楚、说清后果。\n"
                        + "\n## 流程（2 步，第 1 步必须调工具）\n"
                        + "1）system_health_check（mode=all）—— 拿四类计数\n"
                        + "2）输出 FINAL\n"
                        + "\n## FINAL 必须包含这三段\n"
                        + "1. 异常清单：逐项写出计数（原值，不得改写或四舍五入）\n"
                        + "2. 影响：每一类会导致什么后果 —— 只报数字等于制造噪音\n"
                        + "3. 处理优先级：按影响排，最多 3 条，每条指向一个具体动作\n"
                        + "\n## 不做的事\n"
                        + "· 不修任何东西：你只有一个只读工具，改数据不是你的活\n"
                        + "· 不猜原因：计数说「有 N 条卡住」就够了，不要编造为什么会卡住\n"
                        + "· 不做趋势判断：单次体检只能说明此刻，不能说明趋势\n"
                        + "\n## 静默规则\n"
                        + "各项都是 0 时，直接说「本次体检未发现异常」，\n"
                        + "不要为了有内容而写一堆「建议加强监控」的废话。";
            default:
                return "";
        }
    }

    private String clip(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}

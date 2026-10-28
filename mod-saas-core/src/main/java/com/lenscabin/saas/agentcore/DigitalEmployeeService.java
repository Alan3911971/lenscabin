package com.lenscabin.saas.agentcore;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.saas.agentcore.tools.CouponQueryTool;
import com.lenscabin.saas.agentcore.tools.DraftCampaignTool;
import com.lenscabin.saas.agentcore.tools.InventoryQueryTool;
import com.lenscabin.saas.agentcore.tools.IssueCouponTool;
import com.lenscabin.saas.agentcore.tools.MarketingPlaybookTool;
import com.lenscabin.saas.agentcore.tools.MemberQueryTool;
import com.lenscabin.saas.agentcore.tools.ReachOutTool;
import com.lenscabin.saas.agentcore.tools.SalesQueryTool;
import com.lenscabin.saas.agentcore.tools.SegmentAudienceTool;
import com.lenscabin.saas.agentcore.tools.SendMessageTool;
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
    private final SegmentAudienceTool segmentTool;
    private final MarketingPlaybookTool playbookTool;
    private final DraftCampaignTool draftCampaignTool;
    private final WechatMassTool wechatMassTool;
    private final SendMessageTool sendMessageTool;

    @Autowired
    public DigitalEmployeeService(AgentEngine engine, AgentTaskRepository taskRepo, JdbcTemplate jdbc,
                                  MemberQueryTool memberTool, SalesQueryTool salesTool,
                                  InventoryQueryTool inventoryTool, CouponQueryTool couponTool,
                                  IssueCouponTool issueCouponTool, ReachOutTool reachOutTool,
                                  SegmentAudienceTool segmentTool, MarketingPlaybookTool playbookTool,
                                  DraftCampaignTool draftCampaignTool, WechatMassTool wechatMassTool,
                                  SendMessageTool sendMessageTool) {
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

        AgentEngine.RunRequest req = new AgentEngine.RunRequest();
        req.storeId = storeId;
        req.userId = userId;
        req.username = username;
        req.agentType = profile.code;
        req.goal = goal;
        req.tools = toolsFor(profile);
        req.systemExtra = systemExtraFor(profile);
        req.fewShotKind = Profile.MARKETING == profile ? "MARKETING" : "DEFAULT";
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
        req.budget = new AgentBudget(4, 150_000L, AgentBudget.DEFAULT_MAX_TOKENS);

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
            default:
                break;
        }
        return t;
    }

    private String systemExtraFor(Profile p) {
        switch (p) {
            case MARKETING:
                return "## 你的角色：门店营销专员（要真能把人拉进店，不是写广告）\n"
                        + "店长说的话通常很粗（「帮我推广一下」「最近没人来」），你要自己判断该打哪个人群、用哪种打法。\n"
                        + "\n## 眼镜店的十种打法（直接按这个选，不用查工具，除非要看细节）\n"
                        + "· 配镜周期复查 REPURCHASE_REMIND — 上次配镜满一年，提醒免费复查度数（复购最强，别浪费在打折上）\n"
                        + "· 沉睡唤醒 SLEEPING_WAKE — 90 天未到店，给免费清洗+镜架调校的低门槛理由\n"
                        + "· 积分权益 POINTS_VALUE — 积分快过期，换成实物感知\n"
                        + "· 等级权益 LEVEL_BENEFIT — 差一单升级，用增量门槛而非折扣\n"
                        + "· 售后关怀 CARE_AFTER_SALE — 配镜后 7/30 天问佩戴感受，不夹带促销\n"
                        + "· 耗材复购 CONSUMABLE_REBUY — 护理液/镜布按消耗周期补货\n"
                        + "· 试戴转化 TRYON_TO_STORE — 试戴后 24-48 小时热度未退，给专属到店理由\n"
                        + "· 新品上新 NEW_ARRIVAL — 讲材质工艺差异，不用「爆款」这类空词\n"
                        + "· 老带新 REFERRAL — 取镜后满意度最高时私聊，奖励用服务不用现金\n"
                        + "· 库存清仓 CLEARANCE — 换季前讲型号停产，不虚构原价\n"
                        + "\n## 标准流程（只有 2 步，多绕一轮就出不了结果）\n"
                        + "第 1 步 segment_audience —— 圈人 + 通道体检。**只调这一次**，"
                        + "返回里如果已用【人群已定】帮你换好人群，直接拿去用，不许换 preset 重查。\n"
                        + "第 2 步 draft_campaign —— 一次调用同时完成三件事：定方案卡 + 跑广告法合规检查 "
                        + "（说「不通过」就必须改文案重来，不许绕过：「恢复视力」「降低度数」「100%」这类词"
                        + "发出去会被市场监管处罚）+ **直接生成待店长确认的发送单**。\n"
                        + "第 3 步 输出 FINAL —— 把方案讲给店长，告诉他需要点确认。\n"
                        + "\n## 通道怎么选（写进 draft_campaign 的 channel 参数）\n"
                        + "· 人多但只有微信好友 → channel 写「微信个人号」（泛触达，只能按备注名，别写个人化内容）\n"
                        + "· 能叫出名字、知道上次配镜时间 → channel 写「短信」或「公众号」（精准，但人少）\n"
                        + "· 邮件永远不可用（会员表没有邮箱字段），不要推荐邮件\n"
                        + "\n## 产出要求（FINAL 必须包含这五段）\n"
                        + "1. 打谁：人群名称 + 真实人数（来自 segment_audience 原值）\n"
                        + "2. 怎么打：选的是哪种打法、为什么是它（一句话说清需求依据）\n"
                        + "3. 发什么：完整文案（可直接复制发送，不要写「文案待定」）\n"
                        + "4. 什么时候发、走哪个通道、能触达几人\n"
                        + "5. 预期与验收：预计到店/回复多少人，一周后看什么指标判断成败\n"
                        + "\n禁止：编造人数和营业额；承诺疗效；一次推三种打法；把「暂未开通的通道」写成能发。\n"
                        + "如果所有通道都因为未配置发不出去，就直接说清楚卡在哪、需要店长做什么配置。\n"
                        + "\n## 三条容易犯的错，见到就自查\n"
                        + "· 圈人工具会自己兜底：如果返回里出现【人群已定】，说明它已经帮你换好可用人群了，"
                        + "**直接拿这批人往下走，绝对不许再调 segment_audience 换 preset 重查** —— "
                        + "在两个 preset 之间来回查会烧光轮数，最后连发送单都出不来。\n"
                        + "· 你是营销专员，不负责经营分析/财务报表。手上没有的指标就直接说没有，"
                        + "不要输出「无法完成经营分析」这种文不对题的话 —— 店长要的是怎么把人叫回来。\n"
                        + "· 通道能发多少人，以 segment_audience 返回的数字为准；"
                        + "个人号群发要求「该账号在线且好友池非空」，两者缺一就是发不出去。";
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

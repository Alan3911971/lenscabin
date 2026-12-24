package com.lenscabin.merchant.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lenscabin.common.entity.AgentTask;
import com.lenscabin.common.entity.WxAgentAccount;
import com.lenscabin.common.entity.WxSendTask;
import com.lenscabin.common.repository.AgentTaskRepository;
import com.lenscabin.common.repository.WxAgentAccountRepository;
import com.lenscabin.common.repository.WxSendTaskRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.AiAutomationQueryService;
import com.lenscabin.merchant.service.MerchantWxMpService;
import com.lenscabin.saas.agentcore.DigitalEmployeeService;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 门店后台 · 营销 Agent 执行层。
 *
 * ── 职责边界 ─────────────────────────────────────────────────────
 * 引擎（mod-saas-core）只负责「想」和「生成待确认单」，绝不真发；
 * 这里负责「确认之后真发」—— 因为发微信要 WxSendTaskRepository、
 * 发公众号要 MerchantWxMpService，这两个都在本模块，反向依赖会成环。
 *
 * ── 为什么所有发送都要人点确认 ────────────────────────────────────
 * 触达不可撤回：发错人、发错文案就是真实客诉，且朋友圈截图会传开。
 * 所以 Agent 只能出「发送单」，店长看过人、文案、人数、通道状态后才落到执行。
 *
 * ── 三个必须如实报的口径 ─────────────────────────────────────────
 * 1. 没有 ONLINE 微信号 → 任务下发不出去，返回「请先扫码上线」，不许假装已排队。
 * 2. 公众号未配置 / 超过 48h 互动窗口（45015）→ 逐条记录失败原因。
 * 3. 短信未开通服务商、邮件无收件人 → 直接拒绝执行并说明缺什么配置。
 */
@Controller
@RequestMapping(value = {"/merchant"})
public class MerchantAiMarketingController {

    private static final Logger log = LoggerFactory.getLogger(MerchantAiMarketingController.class);

    private final DigitalEmployeeService employeeService;
    private final AgentTaskRepository agentTaskRepo;
    private final WxSendTaskRepository wxTaskRepo;
    private final WxAgentAccountRepository wxAccountRepo;
    private final MerchantWxMpService wxMpService;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json = new ObjectMapper();
    private final AiAutomationQueryService queryService;

    public MerchantAiMarketingController(DigitalEmployeeService employeeService,
                                         AgentTaskRepository agentTaskRepo,
                                         WxSendTaskRepository wxTaskRepo,
                                         WxAgentAccountRepository wxAccountRepo,
                                         MerchantWxMpService wxMpService,
                                         JdbcTemplate jdbc,
                                         AiAutomationQueryService queryService) {
        this.employeeService = employeeService;
        this.agentTaskRepo = agentTaskRepo;
        this.wxTaskRepo = wxTaskRepo;
        this.wxAccountRepo = wxAccountRepo;
        this.wxMpService = wxMpService;
        this.jdbc = jdbc;
        this.queryService = queryService;
    }

    private Long storeId(HttpSession session) {
        /* 2026-11-13-05：原实现 s == null ? 1L : s 会把营销任务静默落到 1 号店（读少 + 发错店），
           统一改走权威规则 AiAutomationQueryService#resolvePcStore */
        return queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
    }

    /** 会话里登录态的真实 key 是 merchantUser / merchantUserId（见 MerchantAuthController:211） */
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

    // ==================== 提交营销任务 ====================

    @PostMapping(value = {"/api/ai/marketing/run"})
    @ResponseBody
    public Map<String, Object> run(@RequestBody Map<String, Object> body, HttpSession session) {
        Long sid = storeId(session);
        String goal = body.get("goal") == null ? "" : String.valueOf(body.get("goal")).trim();
        if (goal.length() < 4) {
            return fail("把想做的事说清楚一点（至少 4 个字），例如「帮我把配镜满一年的老客叫回来」");
        }
        try {
            AgentTask task = employeeService.submit("MARKETING", sid, userId(session), username(session), goal);
            return ok(Map.of("taskId", task.getId(), "status", task.getStatus(),
                    "message", "营销 Agent 已接到任务，正在圈人核算通道"));
        } catch (IllegalArgumentException e) {
            return fail(e.getMessage());
        } catch (Exception e) {
            log.error("[营销Agent] 提交失败 storeId={}", sid, e);
            return fail("任务提交失败：" + e.getMessage());
        }
    }

    // ==================== 轮询任务结果 ====================

    @GetMapping(value = {"/api/ai/marketing/task/{id}"})
    @ResponseBody
    public Map<String, Object> task(@PathVariable Long id, HttpSession session) {
        Long sid = storeId(session);
        AgentTask t = agentTaskRepo.findById(id).orElse(null);
        if (t == null) return fail("任务不存在");
        if (!sid.equals(t.getStoreId())) return fail("任务不属于当前门店");

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.put("taskId", t.getId());
        m.put("status", t.getStatus());
        m.put("title", t.getTitle());
        m.put("tokens", t.getTokensUsed());
        m.put("error", t.getErrorMessage());

        String out = t.getOutputContent();
        if (out != null && !out.isEmpty()) {
            try {
                JsonNode node = json.readTree(out);
                if (node.has("answer")) m.put("answer", node.get("answer").asText());
                if (node.has("trace")) m.put("trace", node.get("trace").asText());
                if (node.has("elapsedMs")) m.put("elapsedMs", node.get("elapsedMs").asLong());
                if (node.has("stopReason")) m.put("stopReason", node.get("stopReason").asText());
                List<Map<String, Object>> pending = new ArrayList<>();
                JsonNode arr = node.path("pending");
                if (arr.isArray()) {
                    int i = 0;
                    for (JsonNode p : arr) {
                        Map<String, Object> pm = new LinkedHashMap<>();
                        pm.put("index", i++);
                        pm.put("tool", p.path("tool").asText());
                        pm.put("confirmText", p.path("confirmText").asText());
                        pm.put("args", json.convertValue(p.path("args"), Map.class));
                        // 2026-12-21：执行态以 outputContent 里回写的 executed 为准，刷新页面后仍显示「已执行」
                        pm.put("executed", p.path("executed").asBoolean(false));
                        if (p.has("receipt")) pm.put("receipt", p.path("receipt").asText());
                        if (p.has("executedAt")) pm.put("executedAt", p.path("executedAt").asText());
                        pending.add(pm);
                    }
                }
                m.put("pending", pending);
            } catch (Exception e) {
                m.put("answer", out);
            }
        }
        return m;
    }

    // ==================== 确认并真正执行 ====================

    /**
     * 店长点「确认发送」后走这里。
     * 必须重新校验：任务属于本门店 + 该待确认项确实在待确认列表里（防前端伪造 index）。
     */
    @PostMapping(value = {"/api/ai/marketing/confirm"})
    @ResponseBody
    public Map<String, Object> confirm(@RequestBody Map<String, Object> body, HttpSession session) {
        Long sid = storeId(session);
        Long taskId;
        int index;
        try {
            taskId = Long.valueOf(String.valueOf(body.get("taskId")));
            index = Integer.parseInt(String.valueOf(body.get("index")));
        } catch (Exception e) {
            return fail("参数错误：需要 taskId 和 index");
        }

        AgentTask task = agentTaskRepo.findById(taskId).orElse(null);
        if (task == null || !sid.equals(task.getStoreId())) {
            return fail("任务不存在或不属于当前门店");
        }
        JsonNode pending;
        try {
            JsonNode out = json.readTree(task.getOutputContent());
            pending = out.path("pending");
        } catch (Exception e) {
            return fail("该任务没有可执行的动作");
        }
        if (!pending.isArray() || index < 0 || index >= pending.size()) {
            return fail("待确认动作不存在（可能已被执行或任务已过期）");
        }

        JsonNode action = pending.get(index);
        String tool = action.path("tool").asText();
        Map<String, Object> args = json.convertValue(action.path("args"), Map.class);

        Map<String, Object> res;
        try {
            switch (tool) {
                case "wechat_mass":
                    res = executeWechatMass(sid, args, taskId, username(session));
                    break;
                case "send_message":
                    res = executeSendMessage(sid, args, taskId);
                    break;
                case "reach_out":
                    res = fail("这是旧版触达动作，请重新让营销 Agent 生成发送单");
                    break;
                case "issue_coupon":
                    res = fail("发券执行通道未接入，请到「营销管理 → 优惠券」里手动定向发放");
                    break;
                default:
                    res = fail("不支持执行的动作类型：" + tool);
                    break;
            }
        } catch (Exception e) {
            log.error("[营销Agent] 确认执行失败 storeId={} tool={}", sid, tool, e);
            res = fail("执行失败：" + e.getMessage());
        }
        /* 2026-12-21 闭环：只有真正执行成功才把该条待确认动作回写为 executed=true + 回执，
           这样刷新/重进任务时不会重复出现「确认执行」，避免同一条群发被点两次。 */
        if (Boolean.TRUE.equals(res.get("success"))) {
            Object msg = res.get("message");
            markPendingExecuted(task, index, msg == null ? "已执行" : String.valueOf(msg));
            res.put("executed", true);
        }
        return res;
    }

    /** 把某条待确认动作标记为已执行（只改 outputContent 的 pending[index]，其余字段原样保留） */
    private void markPendingExecuted(AgentTask task, int index, String receipt) {
        try {
            JsonNode out = json.readTree(task.getOutputContent());
            if (!(out instanceof ObjectNode)) return;
            JsonNode pend = out.path("pending");
            if (!pend.isArray() || index < 0 || index >= pend.size()) return;
            JsonNode item = pend.get(index);
            if (!(item instanceof ObjectNode)) return;
            ObjectNode on = (ObjectNode) item;
            on.put("executed", true);
            on.put("executedAt", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            on.put("receipt", receipt == null ? "" : receipt);
            task.setOutputContent(json.writeValueAsString(out));
            agentTaskRepo.save(task);
        } catch (Exception e) {
            log.warn("[营销Agent] 回写待确认动作执行状态失败 taskId={} index={}: {}", task.getId(), index, e.getMessage());
        }
    }

    /** 微信个人号群发 → 落到门店已有的群发任务表，由店内 Agent 客户端真正逐条发送 */
    private Map<String, Object> executeWechatMass(Long sid, Map<String, Object> args, Long taskId, String operator) {
        String content = str(args.get("content"));
        String groupFilter = str(args.get("groupFilter"));
        if (content.isEmpty()) return fail("文案为空，无法下发");

        // 账号选择：优先「在线且好友池非空」的那个。
        // 生产现状（2026-10-28）：唯一有 348 位好友的账号是 WAIT_SCAN，
        // 唯一 ONLINE 的账号好友为 0 —— 所以必须把「谁有好友但没上线」讲清楚，
        // 否则店家看到「好友池为空」会以为系统坏了。
        List<Map<String, Object>> rows;
        if (args.get("accountId") != null) {
            rows = jdbc.queryForList(
                    "SELECT a.id, a.name, a.status, "
                            + "(SELECT COUNT(*) FROM lc_wx_contact c WHERE c.store_id=a.store_id AND c.account_id=a.id) AS friends "
                            + "FROM lc_wx_agent_account a WHERE a.id=? AND a.store_id=?",
                    toLong(args.get("accountId")), sid);
        } else {
            rows = jdbc.queryForList(
                    "SELECT a.id, a.name, a.status, "
                            + "(SELECT COUNT(*) FROM lc_wx_contact c WHERE c.store_id=a.store_id AND c.account_id=a.id) AS friends "
                            + "FROM lc_wx_agent_account a WHERE a.store_id=? "
                            + "ORDER BY (a.status='ONLINE') DESC, friends DESC", sid);
        }
        if (rows.isEmpty()) {
            return fail("本店还没有接入微信账号。请先在「微信营销 Agent」里新建账号，用手机扫码登录。");
        }

        Map<String, Object> pick = null;
        Map<String, Object> offlineWithFriends = null;
        for (Map<String, Object> r : rows) {
            boolean online = "ONLINE".equals(str(r.get("status")));
            long f = ((Number) r.get("friends")).longValue();
            if (online && f > 0) {
                pick = r;
                break;
            }
            if (!online && f > 0 && offlineWithFriends == null) {
                offlineWithFriends = r;
            }
        }
        if (pick == null && offlineWithFriends != null) {
            long f = ((Number) offlineWithFriends.get("friends")).longValue();
            return fail("账号「" + str(offlineWithFriends.get("name")) + "」有 " + f + " 位好友，"
                    + "但当前状态是 " + str(offlineWithFriends.get("status")) + "（未上线），现在发不出去。\n"
                    + "去「微信营销 Agent」里用手机扫码把这个号登录上线，再回来点确认，"
                    + "任务会自动下发给它。");
        }
        if (pick == null) {
            return fail("已接入的微信号好友池都是空的，没有可发的对象。"
                    + "先让店内 Agent 客户端同步一次好友列表（或用手机重新扫码登录后同步）。");
        }

        Long accountId = ((Number) pick.get("id")).longValue();
        String accountName = str(pick.get("name"));

        // 目标人数：按账号 + 分组算，回执里要让人知道这一单发给多少人
        long targets;
        if (groupFilter.isEmpty()) {
            targets = ((Number) pick.get("friends")).longValue();
        } else {
            targets = 0;
            for (String g : groupFilter.split("[,，]")) {
                String name = g.trim();
                if (name.isEmpty()) continue;
                Long c = jdbc.queryForObject(
                        "SELECT COUNT(*) FROM lc_wx_contact WHERE store_id=? AND account_id=? AND group_name=?",
                        Long.class, sid, accountId, name);
                targets += c == null ? 0 : c;
            }
            if (targets == 0) {
                return fail("账号「" + accountName + "」里没有分组「" + groupFilter + "」的好友，无法按该分组发送。");
            }
        }

        WxSendTask t = new WxSendTask();
        t.setStoreId(sid);
        t.setAccountId(accountId);
        t.setContent(content);
        t.setGroupFilter(groupFilter);
        t.setTargetType("GROUP_CONTACT");
        t.setRoundLimit(100);
        t.setStatus("PENDING");
        t.setProgress(0);
        t.setCreatedAt(LocalDateTime.now());
        t.setUpdatedAt(LocalDateTime.now());
        wxTaskRepo.save(t);

        log.info("[营销Agent] 群发任务已下发 storeId={} taskId={} wxTask={} account={} targets={} by={}",
                sid, taskId, t.getId(), accountName, targets, operator);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("wxTaskId", t.getId());
        data.put("account", accountName);
        data.put("targets", targets);
        data.put("message", "已下发到「" + accountName + "」，共 " + targets
                + " 位好友。店内 Agent 会逐条发送（已发过的自动跳过，每轮 100 人）。");
        return ok(data);
    }

    /** 公众号 / 短信 / 邮件 */
    private Map<String, Object> executeSendMessage(Long sid, Map<String, Object> args, Long taskId) {
        String channel = str(args.get("channel")).toUpperCase();
        String content = str(args.get("content"));
        if (content.isEmpty()) return fail("文案为空，无法下发");

        if ("MP".equals(channel)) {
            Integer cfg = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_store_wechat_config WHERE store_id=? "
                            + "AND mp_app_id IS NOT NULL AND mp_app_id<>'' "
                            + "AND mp_app_secret IS NOT NULL AND mp_app_secret<>''", Integer.class, sid);
            if (cfg == null || cfg == 0) {
                return fail("公众号未配置 appid/appsecret，发不出去。请先到门店设置里配置公众号。");
            }
            List<Map<String, Object>> members = jdbc.queryForList(
                    "SELECT id,name,wechat_openid FROM lc_store_member WHERE store_id=? AND status='ACTIVE' "
                            + "AND wechat_openid IS NOT NULL AND wechat_openid<>'' ORDER BY id DESC LIMIT 50", sid);
            if (members.isEmpty()) {
                return fail("没有关注公众号的会员（openid 为空），公众号消息无人可发。");
            }
            int okc = 0;
            List<String> errs = new ArrayList<>();
            for (Map<String, Object> m : members) {
                String openid = str(m.get("wechat_openid"));
                String nm = str(m.get("name"));
                boolean sent;
                try {
                    sent = wxMpService.sendText(sid, openid, content);
                } catch (Exception e) {
                    sent = false;
                }
                if (sent) {
                    okc++;
                } else if (errs.size() < 5) {
                    errs.add((nm.isEmpty() ? "会员" + m.get("id") : nm) + " 发送失败（多为超出 48 小时互动窗口 45015）");
                }
                try {
                    Thread.sleep(250); // 公众号客服消息有频率限制，串行且留间隔
                } catch (InterruptedException ignore) {
                    Thread.currentThread().interrupt();
                }
            }
            log.info("[营销Agent] 公众号发送 storeId={} taskId={} ok={}/{}", sid, taskId, okc, members.size());
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("sent", okc);
            data.put("total", members.size());
            data.put("failed", errs);
            if (okc == 0) {
                data.put("message", "全部发送失败。公众号客服消息要求会员 48 小时内与公众号互动过，"
                        + "超窗口会被微信拒绝（45015）。这批人需要改用模板消息（需服务号报备模板）。");
            } else {
                data.put("message", "已发送 " + okc + "/" + members.size() + " 人"
                        + (errs.isEmpty() ? "" : "，其余因超 48 小时互动窗口被微信拒绝"));
            }
            return ok(data);
        }

        if ("SMS".equals(channel)) {
            Integer cfg = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM lc_saas_config WHERE config_key LIKE 'sms.%' "
                            + "AND config_value IS NOT NULL AND config_value<>''", Integer.class);
            if (cfg == null || cfg == 0) {
                return fail("短信通道未开通：系统里没有短信服务商账号（sms.* 配置为空）。"
                        + "需要填入阿里云/腾讯云的 AccessKey、签名和模板ID 才能真正下发。这次不扣费、也没发出去。");
            }
            return fail("短信服务商已配置，但发送通道尚未接入代码（本期只打通微信与公众号）。");
        }

        if ("EMAIL".equals(channel)) {
            Integer hasCol = jdbc.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() "
                            + "AND TABLE_NAME='lc_store_member' AND COLUMN_NAME='email'", Integer.class);
            if (hasCol == null || hasCol == 0) {
                return fail("会员表没有 email 字段，收件人为 0，邮件发不出去。"
                        + "要用邮件得先加字段并让门店补录，当前建议改用微信或短信。");
            }
            return fail("邮件通道本期未接入发送代码。");
        }

        return fail("未知通道：" + channel);
    }

    // ==================== 历史与通道状态 ====================

    @GetMapping(value = {"/api/ai/marketing/history"})
    @ResponseBody
    public Map<String, Object> history(HttpSession session) {
        Long sid = storeId(session);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id,title,status,tokens_used,started_at,completed_at,error_message "
                        + "FROM lc_agent_task WHERE store_id=? AND agent_type='MARKETING' "
                        + "ORDER BY id DESC LIMIT 20", sid);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", r.get("id"));
            m.put("title", r.get("title"));
            m.put("status", r.get("status"));
            m.put("tokens", r.get("tokens_used"));
            m.put("startedAt", timeStr(r.get("started_at")));
            m.put("completedAt", timeStr(r.get("completed_at")));
            m.put("error", r.get("error_message"));
            list.add(m);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("list", list);
        return res;
    }

    /** 通道体检：让门店先看清哪条腿能走，再决定方案 */
    @GetMapping(value = {"/api/ai/marketing/channels"})
    @ResponseBody
    public Map<String, Object> channels(HttpSession session) {
        Long sid = storeId(session);
        Map<String, Object> d = new LinkedHashMap<>();

        Long friends = jdbc.queryForObject("SELECT COUNT(*) FROM lc_wx_contact WHERE store_id=?", Long.class, sid);
        Long online = jdbc.queryForObject(
                "SELECT COUNT(*) FROM lc_wx_agent_account WHERE store_id=? AND status='ONLINE'", Long.class, sid);
        Long openid = jdbc.queryForObject(
                "SELECT COUNT(*) FROM lc_store_member WHERE store_id=? AND status='ACTIVE' "
                        + "AND wechat_openid IS NOT NULL AND wechat_openid<>''", Long.class, sid);
        Long phone = jdbc.queryForObject(
                "SELECT COUNT(*) FROM lc_store_member WHERE store_id=? AND status='ACTIVE' "
                        + "AND phone IS NOT NULL AND phone<>''", Long.class, sid);
        Long members = jdbc.queryForObject(
                "SELECT COUNT(*) FROM lc_store_member WHERE store_id=? AND status='ACTIVE'", Long.class, sid);
        Integer mpCfg = jdbc.queryForObject(
                "SELECT COUNT(*) FROM lc_store_wechat_config WHERE store_id=? AND mp_app_id IS NOT NULL "
                        + "AND mp_app_id<>'' AND mp_app_secret IS NOT NULL AND mp_app_secret<>''", Integer.class, sid);

        d.put("members", members == null ? 0 : members);
        d.put("friends", friends == null ? 0 : friends);
        d.put("onlineAccounts", online == null ? 0 : online);

        // 「能不能群发」必须看【在线账号自己的好友数】，不是全店好友总数。
        // 生产踩过：唯一有 345 位好友的号是 WAIT_SCAN，唯一在线的号好友为 0，
        // 用全店总数判断就会误报「可发」，店家点了确认才发现根本发不出去。
        Long onlineFriends = 0L;
        try {
            onlineFriends = jdbc.queryForObject(
                    "SELECT IFNULL(SUM(t.cnt),0) FROM ("
                            + " SELECT (SELECT COUNT(*) FROM lc_wx_contact c "
                            + "         WHERE c.store_id=a.store_id AND c.account_id=a.id) AS cnt"
                            + " FROM lc_wx_agent_account a WHERE a.store_id=? AND a.status='ONLINE'"
                            + ") t", Long.class, sid);
        } catch (Exception ignore) {
        }
        if (onlineFriends == null) onlineFriends = 0L;
        d.put("onlineFriends", onlineFriends);
        d.put("wechatMassReady", onlineFriends > 0);

        // 好友最多的那个号是谁、在线没在线 —— 决定「差一步扫码」还是「真没好友」
        try {
            List<Map<String, Object>> top = jdbc.queryForList(
                    "SELECT a.name, a.status, "
                            + "(SELECT COUNT(*) FROM lc_wx_contact c WHERE c.store_id=a.store_id AND c.account_id=a.id) AS f "
                            + "FROM lc_wx_agent_account a WHERE a.store_id=? "
                            + "ORDER BY f DESC, (a.status='ONLINE') DESC LIMIT 1", sid);
            if (!top.isEmpty()) {
                d.put("topAccount", top.get(0).get("name"));
                d.put("topAccountStatus", top.get(0).get("status"));
                d.put("topAccountFriends", top.get(0).get("f"));
            }
        } catch (Exception ignore) {
        }
        d.put("mpReady", mpCfg != null && mpCfg > 0);
        d.put("mpReach", openid == null ? 0 : openid);
        d.put("smsReady", false);
        d.put("smsReach", phone == null ? 0 : phone);
        d.put("emailReady", false);
        d.put("emailReach", 0);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("data", d);
        return res;
    }

    // ==================== 工具方法 ====================

    private static String str(Object o) {
        if (o == null) return "";
        String s = String.valueOf(o);
        return "—".equals(s) ? "" : s;
    }

    private static Long toLong(Object o) {
        if (o == null) return null;
        if (o instanceof Number) return ((Number) o).longValue();
        try {
            return Long.valueOf(String.valueOf(o).trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static String timeStr(Object o) {
        if (o == null) return "";
        String s = String.valueOf(o).replace('T', ' ');
        return s.length() > 16 ? s.substring(0, 16) : s;
    }

    private Map<String, Object> ok(Map<String, Object> data) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", true);
        m.putAll(data);
        return m;
    }

    private Map<String, Object> fail(String msg) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("success", false);
        m.put("message", msg);
        return m;
    }
}

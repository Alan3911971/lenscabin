package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.support.AppErrorText;

import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App — Agent 营销（微信/QQ 营销通道）只读快照（2026-11-13 新建）。
 *
 * <p><b>这一屏回答什么</b>：门店挂在店内部署的微信上的「营销号」现在到底能不能发出去 ——
 * 号还在不在线（掉线/待扫码 = 一条也发不出去）、群发单排了多少、发到第几个了。
 * PC 端对应 {@code MerchantWxAgentController#accounts}（{@code /merchant/api/wx/accounts}）
 * 与发送单接口，但那是 HttpSession 鉴权，App 调不到，所以这里另开一个只读口。
 *
 * <p><b>口径</b>：
 * <ul>
 *   <li>在线 = {@code status <> 'UNBOUND'} 且 {@code last_active_at} 在 3 分钟内。
 *       这条与 PC 账号页 {@code MerchantWxAgentController#accounts}（{@code minusMinutes(3L)}）同值，
 *       改了要一起改。<b>注意它与名册不同源</b>：{@code DigitalEmployeeRosterService#channelAgent}
 *       的「在线」是直接 {@code SUM(status='ONLINE')}，没有 3 分钟窗口，所以名册的在线数
 *       与本屏可能差 1 个数（名册口径是搬运自 PC 的旧统计，未在本轮改动范围内）。
 *       本屏采用 PC 账号页口径 —— 店长在这个屏就是要判断「此刻这个号能不能发得出去」。</li>
 *   <li>「已发送」只数 {@code status='DONE'} 的群发单，不数单条发送日志 ——
 *       App 看的是「这轮群发跑完没有」，不是逐条流水。</li>
 * </ul>
 *
 * <p><b>为什么不给写操作</b>：下发群发（{@code POST /api/wx/send-tasks}）是真发给顾客、
 * 每轮上限 100 且去重；应急停止是直接 kill 微信进程。这两件事都不该在手机上点。
 *
 * <p><b>鉴权</b>：整类限 {@code MANAGER}。微信号与好友规模属经营信息，普通店员不放开。
 *
 * <p><b>门店隔离</b>：storeId 只从 {@link MerchantAppContext} 取，两条 SQL 均 {@code store_id = ?}；
 * 取不到直接失败，<b>绝不回落默认门店</b>（PC 端 {@code storeId(session)} 是回落 1L 的，这里不学）。
 *
 * <p><b>表结构风险</b>：{@code lc_wx_agent_account} / {@code lc_wx_send_task} 在 {@code db/*.sql}
 * 里没有建表脚本，只有 JPA 实体（{@code WxAgentAccount} / {@code WxSendTask}）。
 * 本类只选这两个实体上存在、且 PC 端 {@code accountRepo.findByStoreIdAndPlatformOrderByIdDesc}
 * 这类整实体查询（会带出全部列）在生产上跑得通的列；不额外选实体之外的列。
 */
@RestController
@RequestMapping("/merchant/api/app/ai")
@RequireAppRole(RequireAppRole.Level.MANAGER)
public class MerchantAppAiWxController {

    private final JdbcTemplate jdbc;

    public MerchantAppAiWxController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 账号状态码 → 中文。取值真源是 PC 端 {@code MerchantWxAgentController} 实际写入的六种：
     * 新建 → {@code WAIT_SCAN}；上传二维码 → {@code WAIT_SCAN}；Agent 上报 →
     * {@code SCANNED}（已扫码待确认）/ {@code ONLINE} / {@code OFFLINE}；解绑 → {@code UNBOUND}；
     * 另有历史/默认值 {@code CREATED}、{@code PENDING}。
     * <p>只认 PENDING 会造成真实「待扫码」的号被渲染成红灯「离线」—— 这是会误判的判断，必须补全。
     */
    private static final Map<String, String> ACCT_ZH = new LinkedHashMap<>() {{
        put("ONLINE", "在线");
        put("WAIT_SCAN", "待扫码");
        put("PENDING", "待出码");
        put("CREATED", "待出码");
        put("SCANNED", "已扫码待确认");
        put("OFFLINE", "离线");
        put("UNBOUND", "已解绑");
    }};

    /**
     * 群发单状态码 → 中文。实际写入值不一致，两种都要认：
     * PC {@code MerchantWxAgentController} 发送时写 {@code RUNNING}（L490），
     * 而名册 {@code DigitalEmployeeRosterService#channelAgent} 统计的是 {@code PROCESSING}；
     * 其余为 {@code PENDING} / {@code DONE} / {@code CANCELED} / {@code FAILED}。
     * <p>只认一个会导致「正在发」的单子显示成「待执行」—— 店长会以为没在发。
     */
    private static final Map<String, String> TASK_ZH = new LinkedHashMap<>() {{
        put("PENDING", "待执行");
        put("RUNNING", "发送中");
        put("PROCESSING", "发送中");
        put("DONE", "已完成");
        put("FAILED", "失败");
        put("CANCELED", "已取消");
    }};

    /**
     * Agent 营销总览（只读）
     * GET /merchant/api/app/ai/wx
     *
     * <p>返回 {@code {success, stats, accounts, tasks, note, appStoreId}}，全部只统计本店。
     */
    @GetMapping("/wx")
    public Map<String, Object> wx() {
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) {
                return fail("登录态缺失门店");
            }

            /* ① 账号：在线判据与 PC 同值（3 分钟内活跃且未解绑） */
            List<Map<String, Object>> accRows = jdbc.queryForList(
                    "SELECT a.id, IFNULL(a.name,'') AS nm, IFNULL(a.platform,'') AS pf, "
                            + "IFNULL(a.status,'') AS st, a.last_active_at, "
                            + "IFNULL(a.contact_total,0) AS ct, IFNULL(a.group_total,0) AS gt, "
                            + "CAST(IFNULL(a.auto_reply,0) AS UNSIGNED) AS ar, "
                            + "CASE WHEN IFNULL(a.status,'') <> 'UNBOUND' "
                            + "     AND a.last_active_at IS NOT NULL "
                            + "     AND a.last_active_at > DATE_SUB(NOW(), INTERVAL 3 MINUTE) "
                            + "     THEN 1 ELSE 0 END AS online "
                            + "FROM lc_wx_agent_account a WHERE a.store_id = ? ORDER BY a.id DESC",
                    storeId);

            List<Object> accounts = new ArrayList<>();
            int onlineCount = 0;
            for (Map<String, Object> m : accRows) {
                String st = str(m.get("st"));
                boolean online = num(m.get("online")) > 0;
                if (online) onlineCount++;
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("id", m.get("id"));
                x.put("name", str(m.get("nm")).isEmpty() ? ("账号#" + str(m.get("id"))) : str(m.get("nm")));
                x.put("platform", str(m.get("pf")));
                x.put("platformZh", zhPlatform(str(m.get("pf"))));
                x.put("status", st);
                x.put("statusZh", ACCT_ZH.getOrDefault(st.toUpperCase(), st.isEmpty() ? "状态未知" : st));
                x.put("online", online);
                x.put("lastActiveAt", ft(m.get("last_active_at")));
                x.put("contactTotal", num(m.get("ct")));
                x.put("groupTotal", num(m.get("gt")));
                x.put("autoReply", num(m.get("ar")) > 0);
                accounts.add(x);
            }

            /* ② 群发单：最近 20 条，带账号名，正文只回前 40 字（App 不做预览阅读器） */
            List<Object> tasks = new ArrayList<>();
            int running = 0;
            int done = 0;
            int failed = 0;
            for (Map<String, Object> m : jdbc.queryForList(
                    "SELECT t.id, t.account_id, IFNULL(a.name,'') AS acct, IFNULL(t.status,'') AS st, "
                            + "IFNULL(t.progress,0) AS pg, t.round_limit, t.created_at, t.updated_at, "
                            + "IFNULL(t.content,'') AS ct "
                            + "FROM lc_wx_send_task t "
                            + "LEFT JOIN lc_wx_agent_account a ON a.id = t.account_id "
                            + "WHERE t.store_id = ? ORDER BY t.id DESC LIMIT 20",
                    storeId)) {
                String st = str(m.get("st")).toUpperCase();
                /* RUNNING 是 PC 实际写的值，PROCESSING 是名册统计的值 —— 两个都算「发送中」 */
                if ("PROCESSING".equals(st) || "RUNNING".equals(st)) running++;
                else if ("DONE".equals(st)) done++;
                else if ("FAILED".equals(st)) failed++;

                String content = str(m.get("ct"));
                if (content.length() > 40) content = content.substring(0, 40) + "…";

                Map<String, Object> x = new LinkedHashMap<>();
                x.put("id", m.get("id"));
                x.put("accountName", str(m.get("acct")).isEmpty() ? ("账号#" + str(m.get("account_id"))) : str(m.get("acct")));
                x.put("status", st);
                x.put("statusZh", TASK_ZH.getOrDefault(st, st));
                x.put("progress", num(m.get("pg")));
                x.put("roundLimit", m.get("round_limit") == null ? null : num(m.get("round_limit")));
                /* 统一用 updated_at：它就是「这单最后一次有动静」的时间，
                   完成/失败/发送中三种情况都用得上，不必按状态换列 */
                x.put("at", ft(m.get("updated_at")));
                x.put("brief", content);
                tasks.add(x);
            }

            Map<String, Object> stats = new LinkedHashMap<>();
            stats.put("accountTotal", accounts.size());
            stats.put("online", onlineCount);
            stats.put("running", running);
            stats.put("done", done);
            stats.put("failed", failed);

            Map<String, Object> r = new LinkedHashMap<>();
            r.put("success", true);
            r.put("stats", stats);
            r.put("accounts", accounts);
            r.put("tasks", tasks);
            r.put("note", "账号与群发单取自本店的微信营销通道记录。"
                    + "在线 = 未解绑且 3 分钟内有活跃；号掉线时一条也发不出去，需在电脑端重新扫码。"
                    + "新建群发、应急停止都在电脑端「经营 › 数字员工 › Agent 营销」操作。");
            r.put("appStoreId", storeId);
            r.put("appRole", MerchantAppContext.currentRole());
            return r;
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "Agent 营销", "营销账号读取失败，请稍后重试"));
        }
    }

    /** 通道码 → 中文；wechat/qq 是 PC 端 {@code MerchantWxAgentController} 传入的小写值 */
    private static String zhPlatform(String p) {
        if (p == null || p.isEmpty()) return "";
        String k = p.toLowerCase();
        if ("wechat".equals(k)) return "微信";
        if ("qq".equals(k)) return "QQ";
        return p;
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    /**
     * 数值兜底。**不能直接 (Number) 强转**：MySQL 的 {@code BIT(1)} 列（如
     * {@code lc_wx_agent_account.auto_reply}）经 JDBC 取回来是 {@code byte[]}，
     * 强转会抛 {@code class [B cannot be cast to class java.lang.Number}，
     * 整个接口 500、屏上只剩异常原文（2026-11-15 真机实测）。
     */
    private static long num(Object o) {
        if (o == null) return 0L;
        if (o instanceof Number) return ((Number) o).longValue();
        if (o instanceof Boolean) return ((Boolean) o) ? 1L : 0L;
        if (o instanceof byte[]) {
            byte[] b = (byte[]) o;
            return (b.length > 0 && b[b.length - 1] != 0) ? 1L : 0L;
        }
        try {
            return Long.parseLong(String.valueOf(o).trim());
        } catch (NumberFormatException ignore) {
            return 0L;
        }
    }

    /** 时间格式化 yyyy-MM-dd HH:mm —— 与 AiAutomationQueryService#ft 同一写法 */
    private static String ft(Object o) {
        if (o == null) return "";
        String s = String.valueOf(o).replace('T', ' ');
        return s.length() >= 16 ? s.substring(0, 16) : s;
    }

    /** 统一失败体：App 端只认 success/message，不外抛异常（外抛会被拦截器包成 500） */
    private static Map<String, Object> fail(String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        /* 异常可能没有 message（如 NPE）：null 会原样发到前端变成「没拉到」而看不到原因 */
        r.put("message", message == null || message.isEmpty() ? "读取失败（后端未返回具体原因）" : message);
        return r;
    }
}

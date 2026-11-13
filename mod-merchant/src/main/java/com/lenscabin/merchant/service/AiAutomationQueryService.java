package com.lenscabin.merchant.service;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 自动化任务只读取数口（2026-11-13 新建）。
 *
 * <p><b>为什么要有本类</b>：PC 端 {@code MerchantAiAutomationController} 与店员端 App 都要读
 * 「自动化任务定义 + 执行历史」，若各写一套 SQL，同一张 {@code lc_agent_task} 会出现两种口径
 * （本项目反复踩过口径分裂的坑）。这里把读 SQL 收敛成唯一一份，PC 与 App 都调它。
 *
 * <p><b>越权边界</b>：原 PC 端 {@code GET /merchant/api/ai/automation} 的 SQL 没有 store_id 过滤
 * （P0：任意门店账号能读到全平台任务），本类所有查询一律限定在 {@link #scopeStores(Long, Long, String)}
 * 解析出的门店集合内；集合解析不出来时直接抛异常，<b>绝不</b>回落「第一个门店」之类的默认值，
 * 也<b>绝不</b>退化成查全表——回落等于把 A 店的数据发给 B 店。
 *
 * <p><b>门店范围按角色判定，不按 id 猜测</b>：
 * <ul>
 *   <li>{@code merchantRole == 'FACTORY_ADMIN'} → 按 {@code lc_store.factory_id} 展开全厂商门店
 *       （厂商管理员登录时 session storeId 被写成 factoryId，见 MerchantAuthController:139，
 *       该值不代表任何门店）；</li>
 *   <li>其余角色 → session storeId 必须是真实门店，查不到就抛异常。</li>
 * </ul>
 * <b>为什么不能用「storeId 在 lc_store 里存不存在」反推身份</b>：登录处未绑域名时
 * {@code factoryId = 1L}，而 {@code lc_store.id} 从 1 自增，撞号概率最高；一旦撞上，
 * 厂商管理员就会被静默收窄成 1 号店（读少 + 写错店）。身份只有 session 角色说得准。
 *
 * <p><b>表结构</b>：{@code lc_agent_task} 没有 deleted 列（硬删），只按 id 排序取最近 N 条。
 *
 * <p><b>口径（与 AgentTaskRunService 一致，勿另编）</b>：
 * <ul>
 *   <li>任务定义行：{@code status IN ('SCHEDULED','PAUSED','RUNNING')}</li>
 *   <li>执行历史行：{@code status IN ('COMPLETED','FAILED','SUCCESS')}（原 PC 口径，不按 title 前缀裁剪）</li>
 *   <li>历史条数：{@code created_at} 由大到小取 100 条（按 id DESC）</li>
 * </ul>
 *
 * <p><b>sched</b>：直接委托 {@link AgentTaskScheduler#status()}，该方法内部即按
 * {@code lc_saas_config.config_key='ai.schedule.enabled'}（默认 true）读取总开关，
 * 并附带 dailyLimit/todayUsed 等展示字段。委托而不是自己再写一遍读配置，
 * 是为了让 App 与 PC 的开关口径永远一致。
 *
 * <p>所有 SQL 均用占位符参数绑定，不拼字符串。
 */
@Service
public class AiAutomationQueryService {

    private final JdbcTemplate jdbc;

    /** 懒取调度器：调度引擎未装配时 sched 只回落「enabled=false + error」，不影响任务列表 */
    private final ObjectProvider<AgentTaskScheduler> schedulerProvider;

    private static final DateTimeFormatter FT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    public AiAutomationQueryService(JdbcTemplate jdbc,
                                    ObjectProvider<AgentTaskScheduler> schedulerProvider) {
        this.jdbc = jdbc;
        this.schedulerProvider = schedulerProvider;
    }

    /** 厂商管理员角色值（与全仓既有写法一致，如 MerchantMemberController:62） */
    public static final String ROLE_FACTORY_ADMIN = "FACTORY_ADMIN";

    /**
     * 双参重载：不带角色 → 只按门店解析（App 端用，App 只有真实门店）。
     * <p>App 的 token 里 storeId 是 {@code lc_store_staff.store_id}，来自 DB 回查，
     * 不存在「变成 factoryId」的情形，因此不需要厂商回落。
     */
    public List<Long> scopeStores(Long storeId, Long factoryId) {
        return scopeStores(storeId, factoryId, null);
    }

    /**
     * 解析本次查询允许的门店集合（**身份判据是角色，不是 id 猜测**）。
     *
     * @param storeId   session 门店（厂商管理员登录时该值实为 factoryId）
     * @param factoryId session 厂商
     * @param role      session 角色（{@code merchantRole}）；null 表示调用方明确要求只按门店解析（App 端）
     */
    public List<Long> scopeStores(Long storeId, Long factoryId, String role) {
        if (ROLE_FACTORY_ADMIN.equals(role)) {
            /* 厂商管理员：session storeId 是被写成 factoryId 的假门店，一律忽略它，按厂商展开 */
            if (factoryId == null) throw new IllegalArgumentException("厂商管理员会话缺少商家归属，拒绝查询");
            List<Long> ids = jdbc.queryForList(
                    "SELECT id FROM lc_store WHERE factory_id=? ORDER BY id", Long.class, factoryId);
            if (ids.isEmpty()) throw new IllegalArgumentException("该商家下没有门店，拒绝查询");
            return ids;
        }
        /* 门店员工（MANAGER/STORE_ADMIN/OPERATOR/STAFF/GUIDE）或 App 端：storeId 必须是真实门店 */
        if (storeId != null) {
            Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM lc_store WHERE id=?", Integer.class, storeId);
            if (n != null && n > 0) return List.of(storeId);
            throw new IllegalArgumentException("会话门店不存在（" + storeId + "），拒绝查询");
        }
        throw new IllegalArgumentException("未取到门店归属，拒绝查询");
    }

    /**
     * PC 端单店解析：厂商管理员取其商家下第一家门店；其余角色必须是真实存在门店。
     * <p>解析失败一律抛 {@link IllegalStateException}（中文消息），绝不静默回落默认店。
     * 与 {@link #scopeStores(Long, Long, String)} 同族：身份看角色，不看 id 撞号
     * （坑 2026-11-13-05：登录处未绑域名时 factoryId=1L，与 lc_store.id 自增主键撞号概率最高，
     * 用「storeId 是否存在于 lc_store」反推身份会把厂商管理员静默收窄成 1 号店）。
     *
     * <p>用途：{@code MerchantDigitalEmployeeController} 等叶子控制器的 {@code storeId(HttpSession)}
     * 原先写死 {@code xxx == null ? 1L : xxx}，未登录/缺归属时会静默落到 1 号店（读少 + 写错店），
     * 统一收敛到本方法后由权威规则判定。
     *
     * @param storeId   session 门店（厂商管理员登录时该值实为 factoryId，本方法对厂商管理员完全忽略它）
     * @param factoryId session 厂商
     * @param role      session 角色（{@code merchantRole}）
     * @return 本次请求应使用的唯一门店 id
     */
    public Long resolvePcStore(Long storeId, Long factoryId, String role) {
        if (ROLE_FACTORY_ADMIN.equals(role)) {
            /* 厂商管理员：session storeId 是被写成 factoryId 的假门店，一律忽略，取商家下第一家店 */
            if (factoryId == null) {
                throw new IllegalStateException("厂商管理员会话缺少商家归属，拒绝查询");
            }
            List<Long> ids = jdbc.queryForList(
                    "SELECT id FROM lc_store WHERE factory_id=? ORDER BY id LIMIT 1", Long.class, factoryId);
            if (ids.isEmpty()) {
                throw new IllegalStateException("该商家下没有门店，拒绝查询");
            }
            return ids.get(0);
        }
        /* 其余角色：storeId 必须是真实门店，查不到就抛异常，绝不回落默认店 */
        if (storeId == null) {
            throw new IllegalStateException("会话缺少门店归属，拒绝查询");
        }
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM lc_store WHERE id=?", Integer.class, storeId);
        if (n == null || n == 0) {
            throw new IllegalStateException("会话门店不存在（" + storeId + "），拒绝查询");
        }
        return storeId;
    }

    /**
     * 单店口径重载：App 端只有真实门店，不需要厂商回落。
     * 保留单参签名，App 控制器不必感知厂商维度。
     *
     * @param storeId 当前门店
     */
    public Map<String, Object> snapshot(Long storeId) {
        return snapshot(storeId, null, null);
    }

    /**
     * 双参重载（不带角色）：只按门店解析，等价于厂商回落被关闭。
     * <p>仅供 App 端与历史调用使用；PC 端必须用三参重载传 session 角色。
     */
    public Map<String, Object> snapshot(Long storeId, Long factoryId) {
        return snapshot(storeId, factoryId, null);
    }

    /**
     * 自动化总览：任务定义 + 执行历史 + 调度开关状态。
     *
     * <p>返回结构与原 PC 接口 {@code GET /merchant/api/ai/automation} 完全一致：
     * {@code tasks} / {@code history} / {@code sched} / {@code generatedAt}。
     *
     * <p>门店集合由 {@link #scopeStores(Long, Long, String)} 解析，解析不出即抛异常（不查全表）。
     *
     * @param storeId   session 门店（厂商管理员登录时该值实为 factoryId）
     * @param factoryId session 厂商
     * @param role      session 角色（merchantRole），厂商管理员据此展开全厂商门店
     */
    public Map<String, Object> snapshot(Long storeId, Long factoryId, String role) {
        /* 先解析作用域再拼 SQL：集合为空时这里就抛异常，绝不会拼出 IN () 的空集合语句 */
        List<Long> scope = scopeStores(storeId, factoryId, role);
        Object[] scopeArgs = scope.toArray();
        String in = placeholders(scope.size());

        Map<String, Object> r = new LinkedHashMap<>();

        /* ---------- 任务定义行（与 PC 原接口同一映射，仅补 store_id 过滤） ---------- */
        List<Map<String, Object>> defs = jdbc.queryForList(
                "SELECT id, title, IFNULL(agent_type,'') AS atype, status, IFNULL(input_content,'') AS inp, "
                        + "completed_at FROM lc_agent_task "
                        + "WHERE store_id IN (" + in + ") AND status IN ('SCHEDULED','PAUSED','RUNNING') "
                        + "ORDER BY id DESC LIMIT 100", scopeArgs);

        List<Object> tasks = new ArrayList<>();
        for (Map<String, Object> m : defs) {
            String status = str(m.get("status")).toUpperCase();
            Map<String, String> inp = parseKv(str(m.get("inp")));
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("id", m.get("id"));
            t.put("name", str(m.get("title")));
            t.put("type", "AUTO_PUBLISH".equals(str(m.get("atype"))) ? "自动发布" : "定时生成");
            t.put("freq", inp.getOrDefault("freq", "每天") + " " + inp.getOrDefault("time", "09:00"));
            t.put("keywords", inp.getOrDefault("keywords", "—"));
            t.put("contentType", inp.getOrDefault("contentType", "文章"));
            t.put("platform", inp.getOrDefault("platform", "—"));
            t.put("status", "PAUSED".equals(status) ? "PAUSED" : "RUNNING");
            t.put("lastRun", m.get("completed_at") == null ? "—" : ft(m.get("completed_at")));
            tasks.add(t);
        }

        /* ---------- 执行历史行（最近 100 条；原 PC 口径：只看执行状态，不看 title 前缀） ---------- */
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, title, status, IFNULL(output_content,'') AS outc, tokens_used, "
                        + "IFNULL(error_message,'') AS err, created_at, completed_at FROM lc_agent_task "
                        + "WHERE store_id IN (" + in + ") AND status IN ('COMPLETED','FAILED','SUCCESS') "
                        + "ORDER BY id DESC LIMIT 100", scopeArgs);

        List<Object> history = new ArrayList<>();
        for (Map<String, Object> m : rows) {
            String status = str(m.get("status")).toUpperCase();
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("time", m.get("completed_at") == null ? ft(m.get("created_at")) : ft(m.get("completed_at")));
            h.put("task", str(m.get("title")));
            h.put("ok", !"FAILED".equals(status));
            h.put("result", "FAILED".equals(status) ? str(m.get("err")) : "成功");
            h.put("duration", AgentTaskRunService.parseSeconds(str(m.get("outc"))));
            h.put("count", m.get("tokens_used") == null ? "" : ("消耗 " + m.get("tokens_used") + " tokens"));
            history.add(h);
        }

        r.put("tasks", tasks);
        r.put("sched", schedStatus());
        r.put("history", history);

        /* 多店账号（厂商管理员）可见多店时，把门店清单给页面：新建任务必须能选门店，
           否则 PC 端「+ 新建任务」对这些账号是死的（任务必须落到具体门店，不允许猜）。 */
        if (scope.size() > 1) {
            r.put("stores", jdbc.queryForList(
                    "SELECT id, IFNULL(store_name,'') AS name FROM lc_store WHERE id IN (" + in + ") ORDER BY id",
                    scopeArgs));
            r.put("storeCount", scope.size());
        }

        r.put("generatedAt", FT.format(LocalDateTime.now()));
        return r;
    }

    /**
     * 单店口径重载：App 端只有真实门店，不需要厂商回落。
     *
     * @param storeId 当前门店
     */
    public List<Map<String, Object>> tasks(Long storeId) {
        return tasks(storeId, null, null);
    }

    /**
     * 双参重载（不带角色）：只按门店解析。仅供 App 端与历史调用使用。
     */
    public List<Map<String, Object>> tasks(Long storeId, Long factoryId) {
        return tasks(storeId, factoryId, null);
    }

    /**
     * 自动化任务扁平列表（PC {@code GET /merchant/api/ai/automation/tasks} 与 App 共用）。
     *
     * <p>agent_type 同时覆盖历史值与现值：{@code SCHEDULE_GEN}/{@code AUTO_PUBLISH} 是
     * {@code /automation/save} 实际写入的值，{@code AUTOMATION}/{@code SCHEDULED} 是老数据留下的值。
     * 原接口只查后两个 ⇒ 新建的任务永远查不到（P1 恒空）。这里四个值都收。
     *
     * @param storeId   session 门店（厂商管理员登录时该值实为 factoryId）
     * @param factoryId session 厂商
     * @param role      session 角色（merchantRole）
     */
    public List<Map<String, Object>> tasks(Long storeId, Long factoryId, String role) {
        List<Long> scope = scopeStores(storeId, factoryId, role);
        String in = placeholders(scope.size());

        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, title, agent_type, status, started_at, completed_at, error_message "
                        + "FROM lc_agent_task WHERE store_id IN (" + in + ") "
                        + "AND agent_type IN ('SCHEDULE_GEN','AUTO_PUBLISH','AUTOMATION','SCHEDULED') "
                        + "ORDER BY id DESC LIMIT 50", scope.toArray());

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", row.get("id"));
            m.put("name", row.get("title"));
            m.put("agentType", row.get("agent_type"));
            m.put("status", row.get("status"));
            m.put("lastRunAt", ft(row.get("started_at")));
            m.put("lastStatus", row.get("status"));
            m.put("lastError", row.get("error_message"));
            m.put("completedAt", ft(row.get("completed_at")));
            list.add(m);
        }
        return list;
    }

    /* ============================ 内部工具 ============================ */

    /** 生成 n 个逗号分隔的「?」占位符；门店 id 只能走参数绑定，绝不拼进 SQL */
    private static String placeholders(int n) {
        return String.join(",", Collections.nCopies(n, "?"));
    }

    /** 调度开关状态：与 PC 同源，避免两套读法漂移 */
    private Map<String, Object> schedStatus() {
        AgentTaskScheduler s = schedulerProvider == null ? null : schedulerProvider.getIfAvailable();
        if (s == null) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("enabled", false);
            m.put("error", "调度器未加载");
            return m;
        }
        return s.status();
    }

    /** 与原接口 AiCenterBaseController#str 保持一致 */
    private String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    /** 与原接口 AiCenterBaseController#ft 保持一致：T 换空格，截到分钟 */
    private String ft(Object o) {
        if (o == null) return "";
        String s = String.valueOf(o).replace('T', ' ');
        return s.length() >= 16 ? s.substring(0, 16) : s;
    }

    /** input_content 形如 freq=每天;time=09:00;keywords=眼镜类 → 解析为 Map */
    private Map<String, String> parseKv(String s) {
        Map<String, String> m = new LinkedHashMap<>();
        if (s == null || s.isEmpty()) return m;
        for (String part : s.split(";")) {
            int i = part.indexOf('=');
            if (i > 0) m.put(part.substring(0, i).trim(), part.substring(i + 1).trim());
        }
        return m;
    }
}

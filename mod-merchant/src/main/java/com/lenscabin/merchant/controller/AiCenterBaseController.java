package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.service.AgentTaskRunService;
import com.lenscabin.merchant.service.AgentTaskScheduler;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.jdbc.core.JdbcTemplate;

import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * AI 数字员工中心 — 各子域 Controller 的公共基类（2026-10-21 从 MerchantAiCenterController 抽取）。
 *
 * <p>原 1269 行 MerchantAiCenterController 混杂 config/automation/member/monitor/distribute/publish
 * 6 个子域，且 20 个工具方法（str/ft/ymd/zhRole/zhCat/maskPhone 等）被多个子域共享。
 * 本基类收敛这些共享依赖字段、静态常量与工具方法，供各子域 Controller 继承，
 * 避免「工具方法复制多份导致两套实现漂移」。
 *
 * <p>存储约定与 SQL 兼容性（与原类一致，见原类 javadoc）：
 *  · 品牌/AI 模型/启用商品 → lc_saas_config 键值表
 *  · 提示词模板 → lc_ai_prompt_template（惰性创建）
 *  · 自动化任务 → 复用 lc_agent_task
 *  · SQL 兼容 MySQL 5.7
 */
public abstract class AiCenterBaseController {

    protected final JdbcTemplate jdbc;

    /** 自动化任务执行器（手动「立即执行」与定时调度共用同一套执行逻辑） */
    protected final AgentTaskRunService runner;

    /** 定时调度引擎（ObjectProvider 懒取） */
    protected final ObjectProvider<AgentTaskScheduler> schedulerProvider;

    protected AiCenterBaseController(JdbcTemplate jdbc, AgentTaskRunService runner,
                                     ObjectProvider<AgentTaskScheduler> schedulerProvider) {
        this.jdbc = jdbc;
        this.runner = runner;
        this.schedulerProvider = schedulerProvider;
    }

    /** 新增成员时给初始密码用（与 MerchantStaffController 保持同一算法） */
    protected static final BCryptPasswordEncoder PWD = new BCryptPasswordEncoder();

    protected static final DecimalFormat MONEY = new DecimalFormat("#,##0.00");
    protected static final SimpleDateFormat FT = new SimpleDateFormat("yyyy-MM-dd HH:mm");
    protected static final SimpleDateFormat YMD = new SimpleDateFormat("yyyy-MM-dd");

    private boolean promptTableReady = false;

    /** 调度器当前状态（页面展示用） */
    protected Map<String, Object> schedStatus() {
        AgentTaskScheduler s = schedulerProvider == null ? null : schedulerProvider.getIfAvailable();
        if (s == null) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("enabled", false);
            m.put("error", "调度器未加载");
            return m;
        }
        return s.status();
    }

    /**
     * 当前门店（PC 端单店口径）：厂商管理员取其商家下第一家门店；其余角色必须是真实存在门店。
     *
     * <p><b>权威实现在 {@link com.lenscabin.merchant.service.AiAutomationQueryService#resolvePcStore}
     * （坑 2026-11-13-05），两处规则必须同步。</b>本基类不加构造器参数（避免 6 个子类构造器连锁改动），
     * 就地用已有的 jdbc 字段实现同一规则。</p>
     *
     * <p>原实现是三段回落：session storeId → 厂商第一家店 → 全库第一家店，最后一段等于把
     * A 商家的数据发给 B 商家（跨商家泄漏），已删除；解析失败一律抛 IllegalStateException，
     * 绝不静默回落默认店。身份判据是 session 角色（{@code merchantRole}），不是 id 猜测：
     * 登录处未绑域名时 factoryId=1L，与 lc_store.id 自增主键撞号概率最高，
     * 用「storeId 是否存在」反推身份会把厂商管理员静默收窄成 1 号店。</p>
     *
     * @return 当前请求应使用的唯一门店 id
     */
    protected Long resolveStoreId() {
        Long storeId = MerchantSessionUtils.currentStoreId();
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        String role = MerchantSessionUtils.currentRole();
        if ("FACTORY_ADMIN".equals(role)) {
            /* 厂商管理员：session storeId 是被写成 factoryId 的假门店，一律忽略，取商家下第一家店 */
            if (factoryId == null) {
                throw new IllegalStateException("厂商管理员会话缺少商家归属，拒绝查询");
            }
            List<Long> s = jdbc.queryForList(
                    "SELECT id FROM lc_store WHERE factory_id=? ORDER BY id LIMIT 1", Long.class, factoryId);
            if (s.isEmpty()) {
                throw new IllegalStateException("该商家下没有门店，拒绝查询");
            }
            return s.get(0);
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

    /** 角色英文枚举 → 中文 */
    protected String zhRole(String c) {
        if (c == null || c.isEmpty()) return "未设置";
        switch (c.toUpperCase()) {
            case "MANAGER": return "店长";
            case "STORE_ADMIN": return "门店管理员";
            case "GUIDE": return "导购";
            case "OPTICIAN": return "验光师";
            case "ADMIN": return "管理员";
            case "OWNER": return "创建人";
            default: return c;
        }
    }

    /** 真实角色枚举（供前端展示） */
    protected List<Object> realRoles() {
        List<Object> list = new ArrayList<>();
        try {
            for (Map<String, Object> m : jdbc.queryForList(
                    "SELECT role, COUNT(*) c FROM lc_store_staff GROUP BY role ORDER BY c DESC")) {
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("code", str(m.get("role")));
                x.put("name", zhRole(str(m.get("role"))));
                x.put("count", m.get("c"));
                list.add(x);
            }
        } catch (Exception ignore) {
        }
        return list;
    }

    /** 手机号脱敏：138****1234 */
    protected String maskPhone(String p) {
        if (p == null || p.isEmpty()) return "—";
        String v = p.trim();
        if (v.length() < 7) return v;
        return v.substring(0, 3) + "****" + v.substring(v.length() - 4);
    }

    protected Long requireLogin(Map<String, Object> r) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        if (factoryId == null) {
            r.put("success", false);
            r.put("error", "未登录或会话已过期");
        }
        return factoryId;
    }

    protected String cfgOr(String key, String def) {
        try {
            List<String> v = jdbc.queryForList(
                    "SELECT IFNULL(config_value,'') FROM lc_saas_config WHERE config_key=? LIMIT 1", String.class, key);
            if (v.isEmpty() || v.get(0) == null || v.get(0).trim().isEmpty()) return def;
            return v.get(0);
        } catch (Exception e) {
            return def;
        }
    }

    /** 键值写入（存在则更新，不存在则插入）——MySQL 5.7 无 upsert 语法糖 */
    protected void setCfg(String key, String value, String desc) {
        int n = jdbc.update("UPDATE lc_saas_config SET config_value=?, description=?, updated_at=NOW() WHERE config_key=?",
                value, desc, key);
        if (n == 0) {
            jdbc.update("INSERT INTO lc_saas_config (config_key, config_value, description, updated_at) VALUES (?,?,?,NOW())",
                    key, value, desc);
        }
    }

    protected synchronized void ensurePromptTable() {
        if (promptTableReady) return;
        jdbc.execute("CREATE TABLE IF NOT EXISTS lc_ai_prompt_template ("
                + "id BIGINT NOT NULL AUTO_INCREMENT,"
                + "factory_id BIGINT NULL,"
                + "prompt_type VARCHAR(32) NULL,"
                + "name VARCHAR(128) NOT NULL,"
                + "content_type VARCHAR(64) NULL,"
                + "content TEXT NULL,"
                + "refs VARCHAR(512) NULL,"
                + "created_at DATETIME NULL,"
                + "updated_at DATETIME NULL,"
                + "PRIMARY KEY (id), KEY idx_factory (factory_id)"
                + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        promptTableReady = true;
    }

    /** 截断（落库字段有长度限制） */
    protected String cut(String s, int n) {
        if (s == null) return "";
        String v = s.trim();
        return v.length() <= n ? v : v.substring(0, n) + "…";
    }

    /** 去掉模型偶尔吐出的思维残留 */
    protected String cleanText(String s) {
        if (s == null) return "";
        String v = s.replaceAll("(?s)<think>.*?</think>", "").trim();
        return v;
    }

    /** input_content 形如 freq=每天;time=09:00;keywords=眼镜类 → 解析为 Map */
    protected Map<String, String> parseKv(String s) {
        Map<String, String> m = new LinkedHashMap<>();
        if (s == null || s.isEmpty()) return m;
        for (String part : s.split(";")) {
            int i = part.indexOf('=');
            if (i > 0) m.put(part.substring(0, i).trim(), part.substring(i + 1).trim());
        }
        return m;
    }

    protected String maskKey(String k) {
        if (k == null || k.isEmpty()) return "";
        if (k.length() <= 8) return "****";
        return k.substring(0, 4) + "****************" + k.substring(k.length() - 4);
    }

    /** spec_json 是 JSON，这里只取可读片段 */
    protected String specText(String json) {
        String s = json.replaceAll("[{}\"\\[\\]]", " ").replaceAll("\\s+", " ").trim();
        return s.length() > 40 ? s.substring(0, 40) + "…" : s;
    }

    protected String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    /** 库内时间值 → 字符串（MySQL Connector/J 8 可能返回 LocalDateTime） */
    protected String ymd(Object o) {
        if (o == null) return "";
        String s = String.valueOf(o);
        return s.length() >= 10 ? s.substring(0, 10) : s;
    }

    protected String ft(Object o) {
        if (o == null) return "";
        String s = String.valueOf(o).replace('T', ' ');
        return s.length() >= 16 ? s.substring(0, 16) : s;
    }

    /** 商品分类英文枚举 → 中文 */
    protected String zhCat(String c) {
        if (c == null || c.isEmpty()) return "未分类";
        switch (c.toUpperCase()) {
            case "FRAME": return "镜架";
            case "LENS": return "镜片";
            case "FINISHED": return "成品眼镜";
            case "CARE": return "护理用品";
            case "SUNGLASSES": return "太阳镜";
            case "KIDS": return "儿童镜";
            default: return c;
        }
    }

    protected static String zhPlatform(String p) {
        if (p == null) return "";
        switch (p) {
            case "WECHAT_FRIENDS": return "微信好友";
            case "WECHAT_MOMENTS":  return "朋友圈";
            case "WECHAT_OA":       return "公众号";
            case "DOUYIN":          return "抖音";
            case "XHS":             return "小红书";
            case "KUAISHOU":        return "快手";
            case "BILIBILI":        return "B站";
            case "ZHIHU":           return "知乎";
            case "WEIBO":           return "微博";
            case "BAIDU":           return "百度";
            default:                return p;
        }
    }

    protected double num(Object o) {
        return o == null ? 0 : ((Number) o).doubleValue();
    }
}

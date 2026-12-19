package com.lenscabin.saas.agentcore;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Bot 的机器状态存储（记忆三件套里的「表」这一层）。
 *
 * ── 为什么必须有这张表 ────────────────
 * Bot 记忆分三种介质，混用会出事：
 *   文件  = 人类资产（草稿/名单/成品），店长能直接 cat，不需要登录数据库
 *   表    = 机器状态（跑到哪/上次联系时间/累计失败），需要并发与事务，文件做不到
 *   台账  = 不可变审计
 * 这个类是第二种。它的存在是为了满足「**每次运行前重载**」这条硬要求：
 * Bot 不许靠上下文里「刚才聊过」来记事实 —— 服务重启、换线程、被重试，都会让它失忆。
 * 每次 execute 开头从这张表把状态读回来，才是可靠的。
 *
 * ── 为什么不用 JPA 实体 ──────────────────────────────
 * 生产 ddl-auto=update，JPA 实体会被反向用来改表结构，风险不可控。
 * 这里纯 JdbcTemplate + 幂等建表，缺表也只是该 Bot 记不住事，不影响主流程。
 */
@Service
public class AgentStateStore {

    private static final Logger log = LoggerFactory.getLogger(AgentStateStore.class);

    private final JdbcTemplate jdbc;

    public AgentStateStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 幂等建表。
     * 为什么不写迁移 SQL 手工执行：Bot 数量会持续增加，每加一个 Bot 都让人手工跑一次 DDL
     * 必然漏掉，最后变成「线上缺表」这种难查的运行时故障。CREATE TABLE IF NOT EXISTS 是幂等的。
     * 失败只 warn 不抛：这里不是核心链路，不能因为一张状态表把整个 Spring 容器拉起不来。
     */
    @jakarta.annotation.PostConstruct
    public void ensureTable() {
        try {
            jdbc.execute("CREATE TABLE IF NOT EXISTS lc_agent_state ("
                    + "id BIGINT AUTO_INCREMENT PRIMARY KEY, "
                    + "store_id BIGINT NOT NULL, "
                    + "bot_code VARCHAR(50) NOT NULL, "
                    + "state_key VARCHAR(100) NOT NULL, "
                    + "state_val VARCHAR(500), "
                    + "state_num BIGINT NOT NULL DEFAULT 0, "
                    + "updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP, "
                    + "UNIQUE KEY uk_agent_state (store_id, bot_code, state_key), "
                    + "INDEX idx_updated (updated_at)"
                    + ") ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        } catch (Exception e) {
            log.warn("[AgentState] 状态表初始化失败，Bot 将失去跨运行记忆能力: {}", e.getMessage());
        }
    }

    /** 读状态值；不存在返回 null */
    public String get(Long storeId, String botCode, String key) {
        try {
            return jdbc.queryForObject(
                    "SELECT state_val FROM lc_agent_state WHERE store_id=? AND bot_code=? AND state_key=?",
                    String.class, storeId, botCode, key);
        } catch (org.springframework.dao.EmptyResultDataAccessException e) {
            return null;
        } catch (Exception e) {
            log.warn("[AgentState] 读取失败 {}/{}/{}: {}", storeId, botCode, key, e.getMessage());
            return null;
        }
    }

    /** 读状态值；不存在或有异常都返回默认值，避免 Bot 因为读不到状态就崩 */
    public String getOr(Long storeId, String botCode, String key, String def) {
        String v = get(storeId, botCode, key);
        return (v == null || v.isEmpty()) ? def : v;
    }

    /** 写状态值（存在则覆盖） */
    public void put(Long storeId, String botCode, String key, String val) {
        try {
            jdbc.update("INSERT INTO lc_agent_state(store_id,bot_code,state_key,state_val) "
                    + "VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE state_val=VALUES(state_val)",
                    storeId, botCode, key, clip(val));
        } catch (Exception e) {
            log.warn("[AgentState] 写入失败 {}/{}/{}: {}", storeId, botCode, key, e.getMessage());
        }
    }

    /**
     * 计数器自增（原子）。返回自增后的值。
     *
     * 走 ON DUPLICATE KEY UPDATE state_num = state_num + VALUES(state_num)，
     * 而不是「读出来 +1 再写回」 —— 后者在并发下会算丢。
     * 典型用法恰好是
     * 「同一会员 30 天内触达次数」这类不能算错的配额，必须用原子 UPDATE。
     */
    public long increment(Long storeId, String botCode, String key, long delta) {
        try {
            jdbc.update("INSERT INTO lc_agent_state(store_id,bot_code,state_key,state_num) "
                    + "VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE state_num = state_num + VALUES(state_num)",
                    storeId, botCode, key, delta);
            Long cur = jdbc.queryForObject(
                    "SELECT state_num FROM lc_agent_state WHERE store_id=? AND bot_code=? AND state_key=?",
                    Long.class, storeId, botCode, key);
            return cur == null ? delta : cur;
        } catch (Exception e) {
            log.warn("[AgentState] 计数失败 {}/{}/{}: {}", storeId, botCode, key, e.getMessage());
            return 0L;
        }
    }

    /** 读计数器的当前值 */
    public long count(Long storeId, String botCode, String key) {
        try {
            Long c = jdbc.queryForObject(
                    "SELECT state_num FROM lc_agent_state WHERE store_id=? AND bot_code=? AND state_key=?",
                    Long.class, storeId, botCode, key);
            return c == null ? 0L : c;
        } catch (Exception e) {
            return 0L;
        }
    }

    private static String clip(String s) {
        if (s == null) return null;
        return s.length() <= 500 ? s : s.substring(0, 500);
    }
}

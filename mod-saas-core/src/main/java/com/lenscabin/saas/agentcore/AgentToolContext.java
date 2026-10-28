package com.lenscabin.admin.service.agentcore;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 工具执行上下文。
 *
 * 只给工具「够用」的东西，不给全量 Spring 上下文：
 * storeId 用于数据隔离（所有查询必须带 storeId，防止越权看别家门店数据）。
 */
public class AgentToolContext {

    public final Long storeId;
    public final Long userId;
    public final String username;
    public final JdbcTemplate jdbc;
    /** 本次运行的任务ID，便于工具侧打点 */
    public final Long taskId;
    /** 待确认动作收集器：危险工具不执行，而是往这里塞一条待确认项 */
    public final java.util.List<PendingAction> pending = new java.util.ArrayList<>();

    public AgentToolContext(Long storeId, Long userId, String username, JdbcTemplate jdbc, Long taskId) {
        this.storeId = storeId;
        this.userId = userId;
        this.username = username;
        this.jdbc = jdbc;
        this.taskId = taskId;
    }

    /** 危险动作：只登记不执行，等人工确认 */
    public static class PendingAction {
        public final String tool;
        public final java.util.Map<String, Object> args;
        public final String confirmText;

        public PendingAction(String tool, java.util.Map<String, Object> args, String confirmText) {
            this.tool = tool;
            this.args = args;
            this.confirmText = confirmText;
        }
    }
}

package com.lenscabin.ai.core;

import lombok.Data;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Agent 统一请求封装
 */
@Data
public class AgentRequest {
    /** 目标Agent类型 */
    private String agentType;

    /** 用户自然语言输入 */
    private String userInput;

    /** 门店ID */
    private Long storeId;

    /** 商家ID */
    private Long factoryId;

    /** 提交用户ID */
    private Long userId;

    /** 用户角色 */
    private String userRole;

    /** 用户名 */
    private String username;

    /** 会话ID（对话上下文） */
    private String sessionId;

    /** 请求来源：PC / WECHAT_MINIAPP / WECHAT_H5 / API */
    private String source = "PC";

    /** 附加上下文（如订单号/商品ID/客户信息） */
    private Map<String, Object> context = new HashMap<>();

    /** 对话历史 */
    private List<ChatMessage> history = new ArrayList<>();

    /** 预估最大token */
    private int maxTokens = 2000;

    /** 温度参数 */
    private double temperature = 0.7;

    // ========== 便捷方法 ==========

    public void addContext(String key, Object value) {
        this.context.put(key, value);
    }

    public Object getContextValue(String key) {
        return this.context.get(key);
    }

    public String getContextString(String key) {
        Object v = this.context.get(key);
        return v != null ? v.toString() : null;
    }

    public void addHistory(ChatMessage message) {
        this.history.add(message);
    }
}

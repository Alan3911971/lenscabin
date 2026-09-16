package com.lenscabin.ai.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Agent 统一请求封装
 */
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

    /** 是否跳过边界校验（流水线步骤间传递AI输出时使用，用户直接输入仍校验） */
    private boolean skipBoundaryCheck = false;

    /** 是否跳过边界校验 */
    public boolean isSkipBoundaryCheck() { return skipBoundaryCheck; }
    public void setSkipBoundaryCheck(boolean skipBoundaryCheck) { this.skipBoundaryCheck = skipBoundaryCheck; }

    // ========== 多媒体输入 ==========

    /** 图片URL列表 */
    private List<String> imageUrls = new ArrayList<>();

    /** PDF文件URL列表 */
    private List<String> pdfUrls = new ArrayList<>();

    /** Excel文件URL列表 */
    private List<String> excelUrls = new ArrayList<>();

    /** PDF提取的文本内容（key=文件名, value=文本内容） */
    private Map<String, String> pdfTexts = new HashMap<>();

    /** 附件文件信息列表 */
    private List<Map<String, Object>> attachments = new ArrayList<>();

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

    // ========== Getter / Setter ==========

    public String getAgentType() { return agentType; }
    public void setAgentType(String agentType) { this.agentType = agentType; }

    public String getUserInput() { return userInput; }
    public void setUserInput(String userInput) { this.userInput = userInput; }

    public Long getStoreId() { return storeId; }
    public void setStoreId(Long storeId) { this.storeId = storeId; }

    public Long getFactoryId() { return factoryId; }
    public void setFactoryId(Long factoryId) { this.factoryId = factoryId; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getUserRole() { return userRole; }
    public void setUserRole(String userRole) { this.userRole = userRole; }

    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }

    public String getSessionId() { return sessionId; }
    public void setSessionId(String sessionId) { this.sessionId = sessionId; }

    public String getSource() { return source; }
    public void setSource(String source) { this.source = source; }

    public Map<String, Object> getContext() { return context; }
    public void setContext(Map<String, Object> context) { this.context = context; }

    public List<ChatMessage> getHistory() { return history; }
    public void setHistory(List<ChatMessage> history) { this.history = history; }

    public int getMaxTokens() { return maxTokens; }
    public void setMaxTokens(int maxTokens) { this.maxTokens = maxTokens; }

    public double getTemperature() { return temperature; }
    public void setTemperature(double temperature) { this.temperature = temperature; }

    public List<String> getImageUrls() { return imageUrls; }
    public void setImageUrls(List<String> imageUrls) { this.imageUrls = imageUrls; }

    public List<String> getPdfUrls() { return pdfUrls; }
    public void setPdfUrls(List<String> pdfUrls) { this.pdfUrls = pdfUrls; }

    public List<String> getExcelUrls() { return excelUrls; }
    public void setExcelUrls(List<String> excelUrls) { this.excelUrls = excelUrls; }

    public Map<String, String> getPdfTexts() { return pdfTexts; }
    public void setPdfTexts(Map<String, String> pdfTexts) { this.pdfTexts = pdfTexts; }

    public List<Map<String, Object>> getAttachments() { return attachments; }
    public void setAttachments(List<Map<String, Object>> attachments) { this.attachments = attachments; }
}

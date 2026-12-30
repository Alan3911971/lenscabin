package com.lenscabin.ai.core;

import lombok.Data;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Agent 统一响应封装
 */
@Data
public class AgentResponse {
    /** 是否成功 */
    private boolean success;

    /** 给用户的回复文本 */
    private String message;

    /** 生成的草稿类型（如 REFUND_COMPENSATE / SALES_ORDER / MARKETING_ACTIVITY） */
    private String draftType;

    /** 生成的草稿ID（写入草稿库后） */
    private Long draftId;

    /** 一次拍照识别多位顾客时生成的全部草稿ID（首张仍放在 draftId 兼容旧调用方） */
    private List<Long> draftIds = new ArrayList<>();

    /** 草稿内容（JSON结构） */
    private Map<String, Object> draftData = new HashMap<>();

    /** 后续操作建议 */
    private List<String> suggestions = new ArrayList<>();

    /** 错误码 */
    private String errorCode;

    /** 错误信息 */
    private String errorMessage;

    /** 消耗的token数 */
    private long tokensUsed;

    /** AI 原始回复 */
    private String rawAiReply;

    /** 是否被边界拦截 */
    private boolean blocked;

    /** 拦截原因 */
    private String blockReason;

    // ========== 静态工厂方法 ==========

    public static AgentResponse ok(String message) {
        AgentResponse r = new AgentResponse();
        r.setSuccess(true);
        r.setMessage(message);
        return r;
    }

    public static AgentResponse error(String errorCode, String errorMessage) {
        AgentResponse r = new AgentResponse();
        r.setSuccess(false);
        r.setErrorCode(errorCode);
        r.setErrorMessage(errorMessage);
        r.setMessage(errorMessage);
        return r;
    }

    public static AgentResponse blocked(String reason) {
        AgentResponse r = new AgentResponse();
        r.setSuccess(false);
        r.setBlocked(true);
        r.setBlockReason(reason);
        r.setMessage("请求被拦截：" + reason);
        r.setErrorCode("BLOCKED");
        return r;
    }

    public AgentResponse withDraft(String draftType, Map<String, Object> draftData) {
        this.draftType = draftType;
        this.draftData = draftData != null ? draftData : new HashMap<>();
        return this;
    }

    public AgentResponse withSuggestion(String suggestion) {
        this.suggestions.add(suggestion);
        return this;
    }

    // ========== 手动 setter（确保 Lombok 失效时也能编译） ==========

    public void setSuccess(boolean success) { this.success = success; }
    public void setMessage(String message) { this.message = message; }
    public void setDraftType(String draftType) { this.draftType = draftType; }
    public void setDraftId(Long draftId) { this.draftId = draftId; }
    public void setDraftIds(List<Long> draftIds) { this.draftIds = draftIds == null ? new ArrayList<>() : draftIds; }
    public void setDraftData(Map<String, Object> draftData) { this.draftData = draftData; }
    public void setSuggestions(List<String> suggestions) { this.suggestions = suggestions; }
    public void setErrorCode(String errorCode) { this.errorCode = errorCode; }
    public void setErrorMessage(String errorMessage) { this.errorMessage = errorMessage; }
    public void setTokensUsed(long tokensUsed) { this.tokensUsed = tokensUsed; }
    public void setRawAiReply(String rawAiReply) { this.rawAiReply = rawAiReply; }
    public void setBlocked(boolean blocked) { this.blocked = blocked; }
    public void setBlockReason(String blockReason) { this.blockReason = blockReason; }
}

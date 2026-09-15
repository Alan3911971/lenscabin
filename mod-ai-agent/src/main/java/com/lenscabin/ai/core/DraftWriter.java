package com.lenscabin.ai.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 草稿统一写入入口
 * <p>
 * 负责将 Agent 生成的草稿数据写入对应的草稿表。
 * 每个具体 Agent 应实现自己的草稿写入逻辑（调用对应的 Repository）。
 * 此类提供通用字段设置和辅助方法。
 * </p>
 */
@Component
public class DraftWriter {

    private static final Logger log = LoggerFactory.getLogger(DraftWriter.class);

    /**
     * 草稿状态枚举
     */
    public static final String STATUS_PENDING = "PENDING";     // 待审核
    public static final String STATUS_REJECTED = "REJECTED";   // 已驳回
    public static final String STATUS_APPROVED = "APPROVED";   // 已通过
    public static final String STATUS_APPLIED = "APPLIED";     // 已生效

    /**
     * 构建通用草稿字段（所有草稿表共有的字段）
     * @param request Agent 请求
     * @return 通用字段 Map
     */
    public Map<String, Object> buildCommonFields(AgentRequest request) {
        Map<String, Object> fields = new java.util.HashMap<>();
        fields.put("storeId", request.getStoreId());
        fields.put("factoryId", request.getFactoryId());
        fields.put("agentType", request.getAgentType());
        fields.put("draftStatus", STATUS_PENDING);
        fields.put("createdBy", request.getUserId());
        fields.put("createdAt", LocalDateTime.now());
        fields.put("updatedAt", LocalDateTime.now());
        return fields;
    }

    /**
     * 记录草稿写入日志
     */
    public void logDraftCreated(String agentType, String draftTable, Long draftId, Long storeId, Long userId) {
        log.info("草稿已创建: agentType={}, table={}, draftId={}, storeId={}, userId={}",
                agentType, draftTable, draftId, storeId, userId);
    }

    /**
     * 记录草稿写入失败
     */
    public void logDraftFailed(String agentType, String draftTable, Long storeId, String error) {
        log.error("草稿写入失败: agentType={}, table={}, storeId={}, error={}",
                agentType, draftTable, storeId, error);
    }
}

package com.lenscabin.ai.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Agent 路由器 —— 统一入口
 * <p>
 * 负责：
 * 1. 网关二次边界拦截（第二层防护）
 * 2. 路由到对应 Agent
 * 3. Agent 内部硬编码边界校验（第一层防护）
 * 4. 执行 Agent 业务逻辑
 * 5. 统一草稿写入（如果 Agent 产出了草稿）
 * 6. 审计日志
 * </p>
 * <p>
 * 双层安全防护：插件内部硬编码边界校验 + Harness网关二次拦截；
 * 越界请求直接拦截，不进入审批流程，写入审计日志。
 * </p>
 */
@Service
public class AgentRouter {

    private static final Logger log = LoggerFactory.getLogger(AgentRouter.class);

    private final AgentPluginRegistry registry;
    private final BoundaryInterceptor boundaryInterceptor;
    private final DraftWriter draftWriter;

    @Autowired
    public AgentRouter(AgentPluginRegistry registry,
                       BoundaryInterceptor boundaryInterceptor,
                       DraftWriter draftWriter) {
        this.registry = registry;
        this.boundaryInterceptor = boundaryInterceptor;
        this.draftWriter = draftWriter;
    }

    /**
     * 路由并执行 Agent 请求
     * @param request Agent 请求
     * @return Agent 响应
     */
    public AgentResponse route(AgentRequest request) {
        long startTime = System.currentTimeMillis();
        log.info("Agent请求开始: agentType={}, storeId={}, userId={}, input={}",
                request.getAgentType(), request.getStoreId(), request.getUserId(),
                abbrev(request.getUserInput(), 100));

        // ========== 第一层防护：网关二次边界拦截 ==========
        BoundaryCheckResult gateResult = boundaryInterceptor.intercept(request);
        if (!gateResult.isPassed()) {
            log.warn("网关边界拦截: agentType={}, code={}, reason={}",
                    request.getAgentType(), gateResult.getCode(), gateResult.getReason());
            // 写入审计日志（越界拦截）
            writeAuditLog(request, null, "BLOCKED_GATE", gateResult.getReason());
            return AgentResponse.blocked(gateResult.getReason());
        }

        // ========== 路由到对应 Agent ==========
        AgentPlugin plugin = registry.getPlugin(request.getAgentType());
        if (plugin == null) {
            log.error("未找到Agent插件: agentType={}", request.getAgentType());
            return AgentResponse.error("AGENT_NOT_FOUND",
                    "未找到对应Agent: " + request.getAgentType());
        }

        log.info("路由到Agent: {} - {}", plugin.getAgentType(), plugin.getAgentName());

        // ========== 第二层防护：Agent 内部硬编码边界校验 ==========
        BoundaryCheckResult pluginResult = plugin.checkBoundary(request);
        if (!pluginResult.isPassed()) {
            log.warn("Agent边界拦截: agentType={}, code={}, reason={}",
                    plugin.getAgentType(), pluginResult.getCode(), pluginResult.getReason());
            // 写入审计日志（越界拦截）
            writeAuditLog(request, plugin, "BLOCKED_PLUGIN", pluginResult.getReason());
            return AgentResponse.blocked(pluginResult.getReason());
        }

        // ========== 执行 Agent 业务逻辑 ==========
        AgentResponse response;
        try {
            response = plugin.handle(request);
        } catch (Exception e) {
            log.error("Agent执行异常: agentType={}", plugin.getAgentType(), e);
            response = AgentResponse.error("AGENT_EXECUTION_ERROR",
                    "Agent执行异常: " + e.getMessage());
        }

        // ========== 统一处理草稿写入 ==========
        // 注意：具体的草稿表写入由各 Agent 在 handle() 中自行完成，
        // 因为每个 Agent 的草稿表结构不同。这里只做日志记录。
        if (response.isSuccess() && response.getDraftId() != null) {
            List<Long> ids = response.getDraftIds();
            if (ids == null || ids.isEmpty()) ids = java.util.Collections.singletonList(response.getDraftId());
            for (Long did : ids) {
                if (did == null) continue;
                draftWriter.logDraftCreated(
                        plugin.getAgentType(),
                        plugin.getDraftTableName(),
                        did,
                        request.getStoreId(),
                        request.getUserId()
                );
            }
        }

        // ========== 审计日志 ==========
        writeAuditLog(request, plugin,
                response.isSuccess() ? (response.isBlocked() ? "BLOCKED" : "SUCCESS") : "FAILED",
                response.isSuccess() ? null : response.getErrorMessage());

        long costTime = System.currentTimeMillis() - startTime;
        log.info("Agent请求完成: agentType={}, success={}, cost={}ms, draftId={}",
                plugin.getAgentType(), response.isSuccess(), costTime, response.getDraftId());

        return response;
    }

    /**
     * 写入审计日志
     * <p>
     * 全链路审计日志完整留存 Agent 请求、校验结果、审核人、操作时间。
     * 这里先写日志，后续可对接现有的 AuditLogger。
     * </p>
     */
    private void writeAuditLog(AgentRequest request, AgentPlugin plugin,
                                String result, String remark) {
        try {
            log.info("[AUDIT] Agent调用审计: agentType={}, storeId={}, userId={}, " +
                            "username={}, source={}, result={}, time={}, input={}, remark={}",
                    request.getAgentType(), request.getStoreId(), request.getUserId(),
                    request.getUsername(), request.getSource(), result,
                    LocalDateTime.now(), abbrev(request.getUserInput(), 200), remark);
            // TODO: 后续对接现有的 com.lenscabin.common.audit.AuditLogger，写入数据库审计表
        } catch (Exception e) {
            log.error("审计日志写入失败", e);
        }
    }

    private static String abbrev(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }
}

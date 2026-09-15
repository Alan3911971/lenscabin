package com.lenscabin.ai.controller;

import com.lenscabin.ai.core.AgentRequest;
import com.lenscabin.ai.core.AgentResponse;
import com.lenscabin.ai.core.AgentRouter;
import com.lenscabin.ai.core.AgentPlugin;
import com.lenscabin.ai.core.AgentPluginRegistry;
import com.lenscabin.ai.core.ChatMessage;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Agent 对话 REST 接口
 * <p>
 * 提供 Agent 对话的 REST API，供前端调用。
 * </p>
 */
@RestController
@RequestMapping("/merchant/api/ai")
public class AgentChatController {

    private static final Logger log = LoggerFactory.getLogger(AgentChatController.class);

    private final AgentRouter agentRouter;
    private final AgentPluginRegistry pluginRegistry;

    @Autowired
    public AgentChatController(AgentRouter agentRouter, AgentPluginRegistry pluginRegistry) {
        this.agentRouter = agentRouter;
        this.pluginRegistry = pluginRegistry;
    }

    /**
     * 发送消息给 Agent
     */
    @PostMapping("/chat")
    public ResponseEntity<Map<String, Object>> chat(@RequestBody Map<String, Object> requestBody,
                                                      HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();

        try {
            // 获取登录态
            HttpSession session = request.getSession();
            Object merchantUser = session.getAttribute("merchantUser");
            if (merchantUser == null) {
                result.put("success", false);
                result.put("message", "未登录，请先登录");
                return ResponseEntity.status(401).body(result);
            }

            Long storeId = (Long) session.getAttribute("storeId");
            Long factoryId = (Long) session.getAttribute("factoryId");
            String merchantRole = (String) session.getAttribute("merchantRole");
            Long userId = (Long) session.getAttribute("merchantUserId");
            String username = (String) session.getAttribute("merchantUsername");

            // 解析请求参数
            String agentType = (String) requestBody.get("agentType");
            String userInput = (String) requestBody.get("userInput");
            String sessionId = (String) requestBody.get("sessionId");
            Integer maxTokens = requestBody.get("maxTokens") != null
                    ? ((Number) requestBody.get("maxTokens")).intValue() : 2000;

            // 解析对话历史
            List<ChatMessage> history = new ArrayList<>();
            Object historyObj = requestBody.get("history");
            if (historyObj instanceof List) {
                for (Object item : (List<?>) historyObj) {
                    if (item instanceof Map) {
                        Map<?, ?> msgMap = (Map<?, ?>) item;
                        String role = (String) msgMap.get("role");
                        String content = (String) msgMap.get("content");
                        if (role != null && content != null) {
                            history.add(new ChatMessage(role, content));
                        }
                    }
                }
            }

            // 解析附加上下文
            Map<String, Object> context = new HashMap<>();
            Object contextObj = requestBody.get("context");
            if (contextObj instanceof Map) {
                context.putAll((Map<String, Object>) contextObj);
            }

            // 构建 Agent 请求
            AgentRequest agentRequest = new AgentRequest();
            agentRequest.setAgentType(agentType);
            agentRequest.setUserInput(userInput);
            agentRequest.setStoreId(storeId);
            agentRequest.setFactoryId(factoryId);
            agentRequest.setUserId(userId);
            agentRequest.setUsername(username);
            agentRequest.setUserRole(merchantRole);
            agentRequest.setSessionId(sessionId);
            agentRequest.setSource("PC");
            agentRequest.setContext(context);
            agentRequest.setHistory(history);
            agentRequest.setMaxTokens(maxTokens);

            // 路由执行
            AgentResponse response = agentRouter.route(agentRequest);

            // 构建返回结果
            result.put("success", response.isSuccess());
            result.put("message", response.getMessage());
            result.put("draftType", response.getDraftType());
            result.put("draftId", response.getDraftId());
            result.put("draftData", response.getDraftData());
            result.put("suggestions", response.getSuggestions());
            result.put("blocked", response.isBlocked());
            result.put("blockReason", response.getBlockReason());
            result.put("tokensUsed", response.getTokensUsed());

            if (!response.isSuccess()) {
                result.put("errorCode", response.getErrorCode());
                result.put("errorMessage", response.getErrorMessage());
            }

            return ResponseEntity.ok(result);

        } catch (Exception e) {
            log.error("Agent对话接口异常", e);
            result.put("success", false);
            result.put("message", "系统异常: " + e.getMessage());
            result.put("errorCode", "SYSTEM_ERROR");
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 获取 Agent 列表
     */
    @GetMapping("/agents")
    public ResponseEntity<Map<String, Object>> getAgents(HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        List<Map<String, Object>> agents = new ArrayList<>();
        for (AgentPlugin plugin : pluginRegistry.getAllPlugins()) {
            Map<String, Object> agentInfo = new HashMap<>();
            agentInfo.put("type", plugin.getAgentType());
            agentInfo.put("name", plugin.getAgentName());
            agentInfo.put("description", plugin.getDescription());
            agentInfo.put("capabilities", plugin.getAllowedCapabilities());
            agentInfo.put("draftTable", plugin.getDraftTableName());
            agents.add(agentInfo);
        }
        result.put("success", true);
        result.put("agents", agents);
        result.put("total", agents.size());
        return ResponseEntity.ok(result);
    }

    /**
     * 健康检查
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> result = new HashMap<>();
        result.put("status", "UP");
        result.put("module", "mod-ai-agent");
        return ResponseEntity.ok(result);
    }
}

package com.lenscabin.ai.controller;

import com.lenscabin.ai.core.AgentRequest;
import com.lenscabin.ai.core.AgentResponse;
import com.lenscabin.ai.core.AgentRouter;
import com.lenscabin.ai.core.AgentPlugin;
import com.lenscabin.ai.core.AgentPluginRegistry;
import com.lenscabin.ai.core.ChatMessage;
import com.lenscabin.ai.service.DraftService;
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
    private final DraftService draftService;

    @Autowired
    public AgentChatController(AgentRouter agentRouter, AgentPluginRegistry pluginRegistry,
                                DraftService draftService) {
        this.agentRouter = agentRouter;
        this.pluginRegistry = pluginRegistry;
        this.draftService = draftService;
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

            // 解析图片URL
            Object imageUrlsObj = requestBody.get("imageUrls");
            if (imageUrlsObj instanceof List) {
                for (Object url : (List<?>) imageUrlsObj) {
                    if (url != null) {
                        agentRequest.getImageUrls().add(url.toString());
                    }
                }
            }

            // 解析PDF URL
            Object pdfUrlsObj = requestBody.get("pdfUrls");
            if (pdfUrlsObj instanceof List) {
                for (Object url : (List<?>) pdfUrlsObj) {
                    if (url != null) {
                        agentRequest.getPdfUrls().add(url.toString());
                    }
                }
            }

            // 解析Excel URL
            Object excelUrlsObj = requestBody.get("excelUrls");
            if (excelUrlsObj instanceof List) {
                for (Object url : (List<?>) excelUrlsObj) {
                    if (url != null) {
                        agentRequest.getExcelUrls().add(url.toString());
                    }
                }
            }

            // 解析附件信息
            Object attachmentsObj = requestBody.get("attachments");
            if (attachmentsObj instanceof List) {
                for (Object item : (List<?>) attachmentsObj) {
                    if (item instanceof Map) {
                        agentRequest.getAttachments().add((Map<String, Object>) item);
                    }
                }
            }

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
     * 待审草稿清单（2026-12-21 工作台闭环新增）。
     *
     * <p>店长在 AI 工作台「待你处理」里直接看到待审草稿并操作通过/驳回，不必再跳草稿箱逐条找。
     * 只返回店长该审的：商品上架 / 仓库业务 / 退款赔付（可在工作台直接审核）+ 预开单（只读，引导去开单页）。
     * Bug 工单是开发侧事项，不混进店长待办。
     */
    @GetMapping("/drafts")
    public ResponseEntity<Map<String, Object>> listDrafts(@RequestParam(required = false, defaultValue = "PENDING") String status,
                                                           @RequestParam(defaultValue = "12") int limit,
                                                           HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        HttpSession session = request.getSession();
        Object merchantUser = session.getAttribute("merchantUser");
        if (merchantUser == null) {
            result.put("success", false);
            result.put("message", "未登录，请先登录");
            return ResponseEntity.status(401).body(result);
        }
        Object sidObj = session.getAttribute("storeId");
        Long storeId = sidObj instanceof Number ? ((Number) sidObj).longValue() : null;
        if (storeId == null) {
            result.put("success", false);
            result.put("message", "未取到门店归属");
            return ResponseEntity.ok(result);
        }
        try {
            String st = status == null || status.trim().isEmpty() ? null : status.trim().toUpperCase();
            List<Map<String, Object>> all = new ArrayList<>();
            for (Map<String, Object> d : draftService.getDraftList(storeId, st)) {
                Object dt = d.get("draftType");
                if ("PRODUCT_IMPORT".equals(dt) || "WAREHOUSE".equals(dt) || "REFUND_COMPENSATE".equals(dt)) {
                    all.add(d);
                }
            }
            all.addAll(draftService.getSalesOrderDrafts(storeId, st));
            all.sort((a, b) -> String.valueOf(b.get("createdAt")).compareTo(String.valueOf(a.get("createdAt"))));
            int lim = Math.max(1, Math.min(limit, 30));
            if (all.size() > lim) all = new ArrayList<>(all.subList(0, lim));
            result.put("success", true);
            result.put("list", all);
            result.put("count", all.size());
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("待审草稿列表查询异常", e);
            result.put("success", false);
            result.put("message", "查询失败：" + e.getMessage());
            return ResponseEntity.ok(result);
        }
    }

    /**
     * 审核草稿（通过/驳回）
     */
    @PostMapping("/drafts/audit")
    public ResponseEntity<Map<String, Object>> auditDraft(@RequestBody Map<String, Object> requestBody,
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

            Long adminId = (Long) session.getAttribute("merchantUserId");
            String adminName = (String) session.getAttribute("merchantUsername");

            // 解析参数
            String draftType = (String) requestBody.get("draftType");
            Long draftId = requestBody.get("draftId") != null
                    ? Long.valueOf(requestBody.get("draftId").toString()) : null;
            String action = (String) requestBody.get("action"); // APPROVE / REJECT
            String remark = (String) requestBody.get("remark");

            if (draftType == null || draftId == null || action == null) {
                result.put("success", false);
                result.put("message", "参数不完整");
                return ResponseEntity.badRequest().body(result);
            }

            // 执行审核
            boolean success = draftService.auditDraft(draftType, draftId, action, remark, adminId);

            if (success) {
                result.put("success", true);
                result.put("message", "审核成功：" + ("APPROVE".equals(action) ? "已通过" : "已驳回"));
                log.info("草稿审核成功: draftType={}, draftId={}, action={}, admin={}",
                        draftType, draftId, action, adminName);
            } else {
                result.put("success", false);
                result.put("message", "审核失败，草稿不存在或已被处理");
            }

            return ResponseEntity.ok(result);

        } catch (Exception e) {
            log.error("草稿审核接口异常", e);
            result.put("success", false);
            result.put("message", "系统异常: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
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

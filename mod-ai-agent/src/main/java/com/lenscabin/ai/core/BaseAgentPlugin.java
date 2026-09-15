package com.lenscabin.ai.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.saas.service.ModelRouterService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Agent 插件基类
 * <p>
 * 提供通用方法：
 * 1. AI 模型调用（通过 ModelRouterService 对接 OmniRoute）
 * 2. 系统提示词构建
 * 3. JSON 解析
 * 4. 对话历史管理
 * </p>
 * <p>
 * 所有具体 Agent 应继承此类，实现 handle() 方法和 getAgentType() 等抽象方法。
 * </p>
 */
public abstract class BaseAgentPlugin implements AgentPlugin {

    protected static final Logger log = LoggerFactory.getLogger(BaseAgentPlugin.class);
    protected static final ObjectMapper JSON = new ObjectMapper();

    @Autowired(required = false)
    protected ModelRouterService modelRouterService;

    @Autowired(required = false)
    protected DraftWriter draftWriter;

    public BaseAgentPlugin() {
    }

    /**
     * 调用 AI 模型（带配额扣费）
     * @param request Agent 请求（含 storeId, agentType, history）
     * @param systemPrompt 系统提示词
     * @param userInput 用户输入
     * @param maxTokens 最大token
     * @return AI 回复内容
     */
    protected String callAiModel(AgentRequest request, String systemPrompt,
                                  String userInput, int maxTokens) {
        if (modelRouterService == null) {
            log.error("ModelRouterService 未注入，无法调用AI模型");
            return null;
        }

        try {
            // 转换对话历史
            List<ModelRouterService.ChatMessage> history = new ArrayList<>();
            if (request.getHistory() != null) {
                history = request.getHistory().stream()
                        .map(msg -> new ModelRouterService.ChatMessage(msg.getRole(), msg.getContent()))
                        .collect(Collectors.toList());
            }

            return modelRouterService.chatCompletion(
                    request.getStoreId(),
                    getAgentType(),
                    systemPrompt,
                    userInput,
                    history,
                    maxTokens
            );
        } catch (ModelRouterService.QuotaInsufficientException e) {
            log.warn("配额不足: storeId={}, agentType={}", request.getStoreId(), getAgentType());
            throw e;
        } catch (ModelRouterService.ModelCallException e) {
            log.error("模型调用失败: agentType={}", getAgentType(), e);
            return null;
        } catch (Exception e) {
            log.error("AI模型调用异常: agentType={}", getAgentType(), e);
            return null;
        }
    }

    /**
     * 调用 AI 模型（简化版，使用默认系统提示词）
     */
    protected String callAiModel(AgentRequest request, String userInput, int maxTokens) {
        return callAiModel(request, getSystemPrompt(), userInput, maxTokens);
    }

    /**
     * 调用 AI 模型（无配额扣费，用于系统内部调用）
     */
    protected String callAiModelNoQuota(String systemPrompt, String userInput,
                                          List<ChatMessage> history, int maxTokens) {
        if (modelRouterService == null) {
            log.error("ModelRouterService 未注入");
            return null;
        }
        try {
            List<ModelRouterService.ChatMessage> msgs = new ArrayList<>();
            if (history != null) {
                msgs = history.stream()
                        .map(msg -> new ModelRouterService.ChatMessage(msg.getRole(), msg.getContent()))
                        .collect(Collectors.toList());
            }
            return modelRouterService.chatCompletionNoQuota(systemPrompt, userInput, msgs, maxTokens);
        } catch (Exception e) {
            log.error("AI模型调用异常(无配额)", e);
            return null;
        }
    }

    /**
     * 从 AI 回复中提取 JSON（AI 可能返回 markdown 代码块包裹的 JSON）
     */
    protected String extractJson(String aiReply) {
        if (aiReply == null) return null;
        String trimmed = aiReply.trim();
        // 去除 markdown 代码块标记
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
            trimmed = trimmed.trim();
        }
        // 去除可能的 "json" 标记
        if (trimmed.startsWith("json")) {
            trimmed = trimmed.substring(4).trim();
        }
        return trimmed;
    }

    /**
     * 解析 AI 回复为 JSON 对象
     */
    protected JsonNode parseJson(String aiReply) {
        try {
            String jsonStr = extractJson(aiReply);
            if (jsonStr != null) {
                return JSON.readTree(jsonStr);
            }
        } catch (Exception e) {
            log.error("解析AI回复JSON失败: reply={}", abbrev(aiReply, 200), e);
        }
        return null;
    }

    /**
     * 字符串截断
     */
    protected static String abbrev(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }
}

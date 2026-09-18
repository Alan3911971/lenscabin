package com.lenscabin.ai.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.ai.service.MediaParseService;
import com.lenscabin.saas.service.ModelRouterService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

    @Autowired(required = false)
    protected MediaParseService mediaParseService;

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

            // 判断是否有图片，有图片走多模态调用
            if (request.getImageUrls() != null && !request.getImageUrls().isEmpty()) {
                log.info("使用多模态调用: imageCount={}", request.getImageUrls().size());
                // PDF 信息拼接到文本中
                String enhancedInput = enhanceInputWithPdf(request, userInput);
                return modelRouterService.chatCompletionWithImages(
                        request.getStoreId(),
                        getAgentType(),
                        systemPrompt,
                        enhancedInput,
                        request.getImageUrls(),
                        history,
                        maxTokens
                );
            } else {
                // 无图片，普通调用，把所有多媒体信息拼接到文本中
                String enhancedInput = enhanceInputWithMedia(request, userInput);
                return modelRouterService.chatCompletion(
                        request.getStoreId(),
                        getAgentType(),
                        systemPrompt,
                        enhancedInput,
                        history,
                        maxTokens
                );
            }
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
     * 把多媒体信息（图片/PDF/Excel）拼接到用户输入中
     * PDF 和 Excel 会先解析提取文本内容，再拼接到输入中
     */
    protected String enhanceInputWithMedia(AgentRequest request, String userInput) {
        StringBuilder sb = new StringBuilder();

        if (userInput != null && !userInput.isEmpty()) {
            sb.append(userInput);
        }

        // 添加图片信息（图片走多模态，这里只在无图片多模态时作为备用）
        if (request.getImageUrls() != null && !request.getImageUrls().isEmpty()) {
            sb.append("\n\n【附件图片】\n");
            for (int i = 0; i < request.getImageUrls().size(); i++) {
                sb.append("图片").append(i + 1).append(": ").append(request.getImageUrls().get(i)).append("\n");
            }
            sb.append("请根据图片内容识别相关信息。");
        }

        // 添加PDF文本内容（先解析提取文本）
        if (request.getPdfUrls() != null && !request.getPdfUrls().isEmpty()) {
            for (int i = 0; i < request.getPdfUrls().size(); i++) {
                String pdfUrl = request.getPdfUrls().get(i);
                String localPath = urlToLocalPath(pdfUrl);
                String pdfText = extractPdfText(localPath);

                sb.append("\n\n【附件PDF文档").append(i + 1).append("内容】\n");
                if (pdfText != null && !pdfText.isEmpty()) {
                    sb.append(pdfText);
                } else {
                    sb.append("（PDF解析失败或为空，URL: ").append(pdfUrl).append("）");
                }
            }
        }

        // 添加Excel数据内容（先解析提取表格）
        if (request.getExcelUrls() != null && !request.getExcelUrls().isEmpty()) {
            for (int i = 0; i < request.getExcelUrls().size(); i++) {
                String excelUrl = request.getExcelUrls().get(i);
                String localPath = urlToLocalPath(excelUrl);
                String excelText = parseExcelText(localPath);

                sb.append("\n\n【附件Excel文件").append(i + 1).append("内容】\n");
                if (excelText != null && !excelText.isEmpty()) {
                    sb.append(excelText);
                } else {
                    sb.append("（Excel解析失败或为空，URL: ").append(excelUrl).append("）");
                }
            }
        }

        // 添加附件名称信息
        if (request.getAttachments() != null && !request.getAttachments().isEmpty()) {
            sb.append("\n\n【附件列表】\n");
            for (Map<String, Object> att : request.getAttachments()) {
                sb.append("- ").append(att.get("name"));
                if (att.get("type") != null) {
                    sb.append(" (").append(att.get("type")).append(")");
                }
                sb.append("\n");
            }
        }

        return sb.toString();
    }

    /**
     * 仅把PDF信息拼接到用户输入中（图片走多模态时使用）
     */
    protected String enhanceInputWithPdf(AgentRequest request, String userInput) {
        StringBuilder sb = new StringBuilder();

        if (userInput != null && !userInput.isEmpty()) {
            sb.append(userInput);
        }

        // 添加PDF文本内容（先解析提取文本）
        if (request.getPdfUrls() != null && !request.getPdfUrls().isEmpty()) {
            for (int i = 0; i < request.getPdfUrls().size(); i++) {
                String pdfUrl = request.getPdfUrls().get(i);
                String localPath = urlToLocalPath(pdfUrl);
                String pdfText = extractPdfText(localPath);

                sb.append("\n\n【附件PDF文档").append(i + 1).append("内容】\n");
                if (pdfText != null && !pdfText.isEmpty()) {
                    sb.append(pdfText);
                } else {
                    sb.append("（PDF解析失败或为空，URL: ").append(pdfUrl).append("）");
                }
            }
        }

        // 添加Excel数据内容
        if (request.getExcelUrls() != null && !request.getExcelUrls().isEmpty()) {
            for (int i = 0; i < request.getExcelUrls().size(); i++) {
                String excelUrl = request.getExcelUrls().get(i);
                String localPath = urlToLocalPath(excelUrl);
                String excelText = parseExcelText(localPath);

                sb.append("\n\n【附件Excel文件").append(i + 1).append("内容】\n");
                if (excelText != null && !excelText.isEmpty()) {
                    sb.append(excelText);
                } else {
                    sb.append("（Excel解析失败或为空，URL: ").append(excelUrl).append("）");
                }
            }
        }

        return sb.toString();
    }

    /**
     * URL 转换为本地文件路径
     */
    protected String urlToLocalPath(String url) {
        if (url == null) return null;
        // URL 前缀 /merchant/ai-files/ 对应本地目录 /opt/lenscabin/uploads/ai/
        String urlPrefix = "/merchant/ai-files/";
        String uploadDir = "/opt/lenscabin/uploads/ai/";

        if (url.startsWith(urlPrefix)) {
            return uploadDir + url.substring(urlPrefix.length());
        }
        // 如果是完整URL，提取文件名
        if (url.startsWith("http")) {
            int lastSlash = url.lastIndexOf('/');
            if (lastSlash >= 0) {
                return uploadDir + url.substring(lastSlash + 1);
            }
        }
        return url;
    }

    /**
     * 提取 PDF 文本
     */
    protected String extractPdfText(String localPath) {
        if (mediaParseService == null || localPath == null) {
            return "";
        }
        try {
            return mediaParseService.extractPdfText(localPath, 8000);
        } catch (Exception e) {
            log.error("PDF文本提取异常: {}", localPath, e);
            return "[PDF解析异常: " + e.getMessage() + "]";
        }
    }

    /**
     * 解析 Excel 文本
     */
    protected String parseExcelText(String localPath) {
        if (mediaParseService == null || localPath == null) {
            return "";
        }
        try {
            return mediaParseService.parseExcelToText(localPath, 100, 20);
        } catch (Exception e) {
            log.error("Excel解析异常: {}", localPath, e);
            return "[Excel解析异常: " + e.getMessage() + "]";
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
     * 从 AI 回复中提取 JSON（AI 可能返回 think 推理块 + markdown 代码块包裹的 JSON）
     */
    protected String extractJson(String aiReply) {
        if (aiReply == null) return null;
        String trimmed = aiReply.trim();
        // 去除 <think>...</think> 推理块（可能多次出现）
        while (trimmed.contains("<think>") && trimmed.contains("</think>")) {
            int ts = trimmed.indexOf("<think>");
            int te = trimmed.indexOf("</think>", ts) + "</think>".length();
            trimmed = (trimmed.substring(0, ts) + trimmed.substring(te)).trim();
        }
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
        // 兜底：截取第一个 { 到最后一个 }（AI 可能混入额外文本）
        int firstBrace = trimmed.indexOf('{');
        int lastBrace = trimmed.lastIndexOf('}');
        if (firstBrace >= 0 && lastBrace > firstBrace) {
            trimmed = trimmed.substring(firstBrace, lastBrace + 1).trim();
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

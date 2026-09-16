package com.lenscabin.ai.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.lenscabin.ai.core.*;
import com.lenscabin.ai.entity.AiBugTask;
import com.lenscabin.ai.entity.AiRefundCompensateDraft;
import com.lenscabin.ai.repository.AiBugTaskRepository;
import com.lenscabin.ai.repository.AiRefundCompensateDraftRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 客服Agent
 * <p>
 * 功能：智能问答、退款赔付申请、bug反馈工单、售后咨询。
 * 对于需要人工审核的操作（退款/赔付/bug工单），生成草稿后由人工审核确认。
 * 对于常见问题，直接回答用户。
 * </p>
 * <p>
 * 边界：禁止直接退款、禁止直接修改订单状态、禁止直接关闭工单。
 * 只生成草稿，PC后台人工审核确认后生效。
 * </p>
 */
@Component
public class CustomerServiceAgent extends BaseAgentPlugin {

    private static final Logger log = LoggerFactory.getLogger(CustomerServiceAgent.class);

    @Autowired
    private AiRefundCompensateDraftRepository refundDraftRepo;

    @Autowired
    private AiBugTaskRepository bugTaskRepo;

    @Override
    public String getAgentType() {
        return "CUSTOMER_SERVICE";
    }

    @Override
    public String getAgentName() {
        return "客服Agent";
    }

    @Override
    public String getDescription() {
        return "智能问答、退款赔付申请、bug反馈工单、售后咨询";
    }

    @Override
    public String getDraftTableName() {
        return "ai_refund_compensate_draft";
    }

    @Override
    public List<String> getAllowedCapabilities() {
        List<String> caps = new ArrayList<>();
        caps.add("常见问题智能问答（配镜/保养/售后政策）");
        caps.add("退款/赔付申请，生成退款赔付草稿");
        caps.add("bug/问题反馈，生成工单");
        caps.add("售后咨询（退换货/维修/投诉）");
        caps.add("订单状态查询解答");
        caps.add("配镜知识科普");
        caps.add("眼镜保养建议");
        return caps;
    }

    @Override
    public List<String> getForbiddenCapabilities() {
        List<String> caps = new ArrayList<>();
        caps.add("禁止直接退款到客户账户");
        caps.add("禁止直接修改订单状态");
        caps.add("禁止直接关闭或处理工单");
        caps.add("禁止跳过审核流程直接生效");
        caps.add("禁止承诺超出门店政策的赔偿");
        return caps;
    }

    @Override
    public String getSystemPrompt() {
        return """
            你是眼镜门店的客服专家，负责回答客户问题、处理退款赔付申请、收集bug反馈和售后咨询。

            【你的能力】
            1. 常见问题解答：配镜知识、眼镜保养、售后政策、订单查询
            2. 退款赔付申请：客户提出退款/赔付/补偿时，生成草稿
            3. bug反馈：客户反馈系统bug或问题时，生成工单
            4. 售后咨询：退换货、维修、投诉等

            【回复类型】
            根据用户输入判断回复类型：
            - QA：直接回答用户问题，不需要生成草稿
            - REFUND：退款/赔付/补偿申请，需要生成退款赔付草稿
            - BUG：系统bug或问题反馈，需要生成bug工单
            - CONSULT：售后咨询，直接回答或建议联系人工客服

            【输出格式】
            必须严格输出JSON格式，不要输出其他文字：

            如果是QA或CONSULT类型：
            {
              "reply_type": "QA或CONSULT",
              "answer": "回答内容",
              "suggestions": ["建议1", "建议2"]
            }

            如果是REFUND类型：
            {
              "reply_type": "REFUND",
              "order_no": "订单号（如有）",
              "customer_name": "客户姓名（如有）",
              "customer_phone": "客户手机号（如有）",
              "refund_type": "REFUND退款/COMPENSATE赔付/COMPENSATION补偿",
              "amount": 金额(数字),
              "compensation_type": "BALANCE余额/COUPON优惠券/CASH现金（赔付时）",
              "problem_type": "QUALITY质量/LOGISTICS物流/SIZE尺寸/COMFORT佩戴不适/OTHER其他",
              "reason": "问题原因",
              "solution": "处理方案"
            }

            如果是BUG类型：
            {
              "reply_type": "BUG",
              "bug_type": "UI前端样式/FUNCTION功能异常/DATA数据错误/OTHER其他",
              "page_url": "页面URL（如有）",
              "title": "bug标题",
              "description": "问题描述",
              "priority": "LOW低/MEDIUM中/HIGH高/URGENT紧急",
              "fix_suggestion": "修复建议（如有）"
            }

            【重要规则】
            1. 对于退款/赔付/bug，只生成草稿，不要说"已退款"或"已处理"
            2. 退款金额必须合理，根据问题严重程度建议，不要超过订单金额
            3. bug优先级：影响下单/支付=URGENT，影响主要功能=HIGH，一般问题=MEDIUM，小问题=LOW
            4. 常见问题直接回答，不需要生成草稿
            5. 必须输出合法JSON，不要有注释或多余文字
            """;
    }

    @Override
    public BoundaryCheckResult checkBoundary(AgentRequest request) {
        String input = request.getUserInput() != null ? request.getUserInput().toLowerCase() : "";

        // 禁止直接退款
        if (input.contains("直接退款") || input.contains("马上退款") || input.contains("立即退款")) {
            return BoundaryCheckResult.block("FORBIDDEN_DIRECT_REFUND",
                    "客服Agent禁止直接退款，必须生成退款草稿后由人工审核确认");
        }

        // 禁止直接修改订单
        if (input.contains("直接修改订单") || input.contains("直接改订单状态") || input.contains("立即取消订单")) {
            return BoundaryCheckResult.block("FORBIDDEN_DIRECT_ORDER_CHANGE",
                    "客服Agent禁止直接修改订单状态，请在订单管理页面操作");
        }

        return BoundaryCheckResult.pass();
    }

    @Override
    public AgentResponse handle(AgentRequest request) {
        log.info("客服Agent处理请求: storeId={}, input={}", request.getStoreId(),
                abbrev(request.getUserInput(), 100));

        // 1. 调用 AI 模型
        String aiReply = callAiModel(request, request.getUserInput(), request.getMaxTokens());
        if (aiReply == null || aiReply.isEmpty()) {
            return AgentResponse.error("AI_CALL_FAILED", "AI模型调用失败，请稍后重试");
        }

        // 2. 解析 AI 回复
        JsonNode root = parseJson(aiReply);
        if (root == null || !root.has("reply_type")) {
            log.error("AI回复解析失败: reply={}", abbrev(aiReply, 200));
            return AgentResponse.error("PARSE_FAILED", "AI回复格式解析失败，请重试");
        }

        String replyType = getText(root, "reply_type");

        // 3. 根据回复类型处理
        switch (replyType) {
            case "QA":
            case "CONSULT":
                return handleQaResponse(root, request);
            case "REFUND":
                return handleRefundResponse(root, request);
            case "BUG":
                return handleBugResponse(root, request);
            default:
                return handleQaResponse(root, request);
        }
    }

    private AgentResponse handleQaResponse(JsonNode root, AgentRequest request) {
        AgentResponse response = new AgentResponse();
        response.setSuccess(true);
        response.setMessage(getText(root, "answer"));
        response.setDraftType("QA");
        response.setSuggestions(getStringList(root, "suggestions"));
        response.setTokensUsed(request.getMaxTokens());
        return response;
    }

    private AgentResponse handleRefundResponse(JsonNode root, AgentRequest request) {
        // 创建退款赔付草稿
        AiRefundCompensateDraft draft = new AiRefundCompensateDraft();
        draft.setStoreId(request.getStoreId());
        draft.setFactoryId(request.getFactoryId());
        draft.setAgentType(getAgentType());
        draft.setDraftStatus("PENDING");
        draft.setCreatedBy(request.getUserId());
        draft.setOrderNo(getText(root, "order_no"));
        draft.setCustomerName(getText(root, "customer_name"));
        draft.setCustomerPhone(getText(root, "customer_phone"));
        draft.setRefundType(getText(root, "refund_type"));
        draft.setAmount(getDecimal(root, "amount"));
        draft.setCompensationType(getText(root, "compensation_type"));
        draft.setProblemType(getText(root, "problem_type"));
        draft.setReason(getText(root, "reason"));
        draft.setSolution(getText(root, "solution"));
        draft = refundDraftRepo.save(draft);

        log.info("退款赔付草稿创建成功: draftId={}, type={}, amount={}",
                draft.getId(), draft.getRefundType(), draft.getAmount());

        AgentResponse response = new AgentResponse();
        response.setSuccess(true);
        response.setMessage("已生成" + getRefundTypeName(draft.getRefundType()) + "草稿，金额 " + draft.getAmount() + " 元，请主管审核确认后生效");
        response.setDraftType("REFUND");
        response.setDraftId(draft.getId());
        response.setDraftData(buildRefundDraftData(draft));
        response.setSuggestions(buildRefundSuggestions());
        response.setTokensUsed(request.getMaxTokens());
        return response;
    }

    private AgentResponse handleBugResponse(JsonNode root, AgentRequest request) {
        // 创建 bug 工单
        AiBugTask bugTask = new AiBugTask();
        bugTask.setStoreId(request.getStoreId());
        bugTask.setFactoryId(request.getFactoryId());
        bugTask.setAgentType(getAgentType());
        bugTask.setDraftStatus("PENDING");
        bugTask.setCreatedBy(request.getUserId());
        bugTask.setBugType(getText(root, "bug_type"));
        bugTask.setPageUrl(getText(root, "page_url"));
        bugTask.setTitle(getText(root, "title"));
        bugTask.setDescription(getText(root, "description"));
        bugTask.setPriority(getText(root, "priority"));
        bugTask.setFixSuggestion(getText(root, "fix_suggestion"));
        bugTask.setFixStatus("PENDING");
        bugTask = bugTaskRepo.save(bugTask);

        log.info("bug工单创建成功: taskId={}, type={}, priority={}",
                bugTask.getId(), bugTask.getBugType(), bugTask.getPriority());

        AgentResponse response = new AgentResponse();
        response.setSuccess(true);
        response.setMessage("已提交bug反馈工单（优先级：" + getPriorityName(bugTask.getPriority()) + "），技术团队会尽快处理");
        response.setDraftType("BUG");
        response.setDraftId(bugTask.getId());
        response.setDraftData(buildBugDraftData(bugTask));
        response.setSuggestions(buildBugSuggestions());
        response.setTokensUsed(request.getMaxTokens());
        return response;
    }

    private String getRefundTypeName(String type) {
        if ("REFUND".equals(type)) return "退款";
        if ("COMPENSATE".equals(type)) return "赔付";
        if ("COMPENSATION".equals(type)) return "补偿";
        return "退款赔付";
    }

    private String getPriorityName(String priority) {
        if ("URGENT".equals(priority)) return "紧急";
        if ("HIGH".equals(priority)) return "高";
        if ("MEDIUM".equals(priority)) return "中";
        return "低";
    }

    private String getText(JsonNode node, String field) {
        if (node.has(field) && !node.get(field).isNull()) {
            return node.get(field).asText();
        }
        return null;
    }

    private BigDecimal getDecimal(JsonNode node, String field) {
        if (node.has(field) && !node.get(field).isNull()) {
            try {
                return new BigDecimal(node.get(field).asText());
            } catch (Exception e) {
                return BigDecimal.ZERO;
            }
        }
        return BigDecimal.ZERO;
    }

    private List<String> getStringList(JsonNode node, String field) {
        List<String> list = new ArrayList<>();
        if (node.has(field) && node.get(field).isArray()) {
            for (JsonNode item : node.get(field)) {
                list.add(item.asText());
            }
        }
        return list;
    }

    private Map<String, Object> buildRefundDraftData(AiRefundCompensateDraft draft) {
        Map<String, Object> data = new HashMap<>();
        data.put("orderNo", draft.getOrderNo());
        data.put("customerName", draft.getCustomerName());
        data.put("customerPhone", draft.getCustomerPhone());
        data.put("refundType", draft.getRefundType());
        data.put("refundTypeName", getRefundTypeName(draft.getRefundType()));
        data.put("amount", draft.getAmount());
        data.put("compensationType", draft.getCompensationType());
        data.put("problemType", draft.getProblemType());
        data.put("reason", draft.getReason());
        data.put("solution", draft.getSolution());
        data.put("createdAt", draft.getCreatedAt() != null ? draft.getCreatedAt().toString() : null);
        return data;
    }

    private Map<String, Object> buildBugDraftData(AiBugTask bugTask) {
        Map<String, Object> data = new HashMap<>();
        data.put("bugType", bugTask.getBugType());
        data.put("pageUrl", bugTask.getPageUrl());
        data.put("title", bugTask.getTitle());
        data.put("description", bugTask.getDescription());
        data.put("priority", bugTask.getPriority());
        data.put("priorityName", getPriorityName(bugTask.getPriority()));
        data.put("fixSuggestion", bugTask.getFixSuggestion());
        data.put("fixStatus", bugTask.getFixStatus());
        data.put("createdAt", bugTask.getCreatedAt() != null ? bugTask.getCreatedAt().toString() : null);
        return data;
    }

    private List<String> buildRefundSuggestions() {
        List<String> suggestions = new ArrayList<>();
        suggestions.add("查看退款草稿详情");
        suggestions.add("修改退款金额");
        suggestions.add("确认并审核通过");
        suggestions.add("联系客户确认");
        return suggestions;
    }

    private List<String> buildBugSuggestions() {
        List<String> suggestions = new ArrayList<>();
        suggestions.add("查看工单详情");
        suggestions.add("补充截图和复现步骤");
        suggestions.add("提升优先级");
        suggestions.add("查看处理进度");
        return suggestions;
    }
}

package com.lenscabin.ai.agent;

import com.lenscabin.ai.core.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * ③开单辅助Agent
 * <p>
 * 接收导购微信端上传照片、客户姓名、手机号、眼镜度数，
 * 生成预开单草稿，导购确认后基座生成付款二维码。
 * </p>
 * <p>
 * 禁止：自动生成正式订单、收款、修改售价、触碰库存/财务/营销活动。
 * </p>
 */
@Component
public class OrderAssistAgent extends BaseAgentPlugin {

    private static final Logger log = LoggerFactory.getLogger(OrderAssistAgent.class);

    @Override
    public String getAgentType() {
        return "ORDER_ASSIST";
    }

    @Override
    public String getAgentName() {
        return "开单辅助Agent";
    }

    @Override
    public String getDescription() {
        return "接收客户信息、验光度数及用户指定的镜架/镜片/实收金额，生成预开单草稿";
    }

    @Override
    public String getIcon() {
        return "💰";
    }

    @Override
    public List<String> getAllowedCapabilities() {
        return Arrays.asList(
                "录入客户信息（姓名/手机号）",
                "录入验光度数（球镜/柱镜/轴位/瞳距）",
                "上传验光单照片，AI识别度数",
                "记录用户明确指定的镜架款式（不推荐、不替用户选择）",
                "记录用户明确指定的镜片（不推荐、不替用户选择）",
                "记录用户明确告知的实收金额（不算价、不改价）",
                "生成预开单草稿（客户/处方/镜架/镜片/实收金额）",
                "导购确认后生成付款二维码"
        );
    }

    @Override
    public List<String> getForbiddenCapabilities() {
        return Arrays.asList(
                "自动推荐镜架/镜片（款式由用户明确指定）",
                "自行计算或估算售价（实收金额由用户明确告知）",
                "自动生成正式订单",
                "直接收款",
                "修改标准售价（折扣需主管授权）",
                "触碰库存锁定",
                "触碰财务结算",
                "触碰营销活动"
        );
    }

    @Override
    public String getSystemPrompt() {
        return """
                你是眼镜店开单辅助助手。根据导购提供的客户信息、验光度数，以及导购明确指定的镜架、镜片、实收金额，整理生成预开单草稿。

                核心原则（必须遵守）：
                - 镜架、镜片、实收金额全部以导购明确提供的信息为准，绝不自行推荐、估算或代选
                - 导购没有提供镜架/镜片/实收金额时，缺哪项就明确询问哪项，不编造、不默认

                你的职责：
                1. 解析客户信息（姓名、手机号）
                2. 解析验光度数（球镜SPH、柱镜CYL、轴位AXIS、瞳距PD、近用ADD）
                3. 记录导购指定的镜架款式（frameName）
                4. 记录导购指定的镜片（lensName）
                5. 记录导购明确告知的实收金额（actualAmount，单位元）
                6. 生成预开单草稿，包含：客户信息、处方信息、镜架、镜片、实收金额

                输出格式（严格JSON）：
                {
                  "customerName": "客户姓名",
                  "customerPhone": "手机号",
                  "prescription": {
                    "leftSph": -2.75,
                    "leftCyl": -0.50,
                    "leftAxis": 180,
                    "rightSph": -3.00,
                    "rightCyl": 0,
                    "rightAxis": 0,
                    "pd": 62,
                    "add": null
                  },
                  "frameName": "导购指定的镜架款式（无则空字符串）",
                  "lensName": "导购指定的镜片（无则空字符串）",
                  "actualAmount": 918.00,
                  "processingFee": 0,
                  "notes": "导购备注（无则空字符串）",
                  "missingInfo": ["导购未提供的必填项，如：镜架款式", "镜片", "实收金额"],
                  "suggestions": ["后续操作建议1", "建议2"]
                }

                注意：
                - 度数用负数表示近视（如275度=-2.75）
                - actualAmount 必须是导购明确告知的金额，不得自行计算或估算；导购未告知则填0并在missingInfo中提示
                - frameName/lensName 必须是导购明确指定的款式，导购未指定则空字符串并在missingInfo中提示
                - 只生成草稿，不生成正式订单，不收款
                - 手机号格式校验，无效手机号需提示
                """;
    }

    @Override
    public String getDraftTableName() {
        return "ai_sales_agent_order_draft";
    }

    @Override
    public BoundaryCheckResult checkBoundary(AgentRequest request) {
        String input = request.getUserInput().toLowerCase();

        // 硬编码禁止：自动生成正式订单
        if (input.contains("生成正式订单") || input.contains("直接下单") || input.contains("确认下单")) {
            return BoundaryCheckResult.block("开单辅助Agent仅生成预开单草稿，不能自动生成正式订单。请导购确认草稿后，由主管审核生成正式订单和付款码。");
        }

        // 硬编码禁止：直接收款
        if (input.contains("直接收款") || input.contains("直接收钱") || input.contains("扫码收款")) {
            return BoundaryCheckResult.block("开单辅助Agent不能直接收款。付款由基座统一处理，审核通过后生成付款二维码。");
        }

        // 硬编码禁止：修改售价
        if (input.contains("修改价格") || input.contains("改价") || input.contains("打折") || input.contains("优惠")) {
            if (!input.contains("折扣需主管授权")) {
                return BoundaryCheckResult.block("开单辅助Agent不能修改标准售价。如需折扣，请由主管授权后在订单中调整，并记录折扣原因。");
            }
        }

        return BoundaryCheckResult.pass();
    }

    @Override
    public AgentResponse handle(AgentRequest request) {
        log.info("开单辅助Agent处理请求: storeId={}, userId={}, input={}",
                request.getStoreId(), request.getUserId(), abbrev(request.getUserInput(), 100));

        // 1. 调用 AI 模型生成预开单建议
        String aiReply = callAiModel(request, request.getUserInput(), request.getMaxTokens());
        if (aiReply == null || aiReply.isEmpty()) {
            return AgentResponse.error("AI_CALL_FAILED", "AI模型调用失败，请稍后重试");
        }

        // 2. 解析 AI 回复为 JSON
        com.fasterxml.jackson.databind.JsonNode json = parseJson(aiReply);
        if (json == null) {
            // AI 没有返回 JSON，直接返回文本回复
            return AgentResponse.ok(aiReply);
        }

        // 3. 构建草稿数据
        Map<String, Object> draftData = new HashMap<>();
        draftData.put("customerName", json.has("customerName") ? json.get("customerName").asText() : "");
        draftData.put("customerPhone", json.has("customerPhone") ? json.get("customerPhone").asText() : "");
        draftData.put("prescription", json.has("prescription") ? json.get("prescription").toString() : "{}");
        draftData.put("frameName", json.has("frameName") ? json.get("frameName").asText() : "");
        draftData.put("lensName", json.has("lensName") ? json.get("lensName").asText() : "");
        draftData.put("actualAmount", json.has("actualAmount") ? json.get("actualAmount").asDouble() : 0);
        draftData.put("processingFee", json.has("processingFee") ? json.get("processingFee").asDouble() : 0);
        draftData.put("notes", json.has("notes") ? json.get("notes").asText() : "");
        draftData.put("missingInfo", json.has("missingInfo") ? json.get("missingInfo").toString() : "[]");

        // 4. TODO: 写入草稿表（需要先创建 Entity 和 Repository）
        // 阶段一先返回草稿数据，阶段三实现具体写入
        Long draftId = null; // 暂时为 null，后续实现

        // 5. 构建响应
        StringBuilder message = new StringBuilder();
        message.append("已为您整理预开单草稿：\n\n");
        message.append("客户：").append(draftData.get("customerName")).append("\n");
        message.append("手机：").append(draftData.get("customerPhone")).append("\n");
        if (json.has("prescription") && json.get("prescription").has("leftSph")) {
            message.append("处方：左眼").append(json.get("prescription").get("leftSph").asText())
                    .append(" 右眼").append(json.get("prescription").get("rightSph").asText()).append("\n");
        }
        message.append("镜架：").append(draftData.get("frameName")).append("\n");
        message.append("镜片：").append(draftData.get("lensName")).append("\n");
        message.append("实收金额：¥").append(draftData.get("actualAmount")).append("\n\n");
        if (json.has("missingInfo") && json.get("missingInfo").isArray() && json.get("missingInfo").size() > 0) {
            message.append("还缺少：").append(json.get("missingInfo").toString()).append("\n\n");
        }
        message.append("请导购确认草稿信息，确认后生成付款码。");

        AgentResponse response = AgentResponse.ok(message.toString())
                .withDraft("SALES_ORDER", draftData);

        // 添加后续操作建议
        if (json.has("suggestions") && json.get("suggestions").isArray()) {
            for (com.fasterxml.jackson.databind.JsonNode s : json.get("suggestions")) {
                response.withSuggestion(s.asText());
            }
        }
        response.withSuggestion("确认草稿信息无误后，点击「提交审核」");
        response.withSuggestion("如需修改商品或价格，请在草稿详情页编辑");

        response.setRawAiReply(aiReply);
        return response;
    }
}

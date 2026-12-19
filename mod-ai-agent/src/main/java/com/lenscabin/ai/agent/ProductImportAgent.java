package com.lenscabin.ai.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.lenscabin.ai.core.*;
import com.lenscabin.ai.entity.AiBatchGoodsDraft;
import com.lenscabin.ai.entity.AiBatchGoodsItemDraft;
import com.lenscabin.ai.repository.AiBatchGoodsDraftRepository;
import com.lenscabin.ai.repository.AiBatchGoodsItemDraftRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * 商品录入Agent
 * <p>
 * 功能：接收商品图片或文字描述，AI识别商品属性（名称/规格/颜色/材质/形状/品牌），
 * 智能填充商品信息，生成建议售价，写入商品批量上架草稿。
 * </p>
 * <p>
 * 边界：禁止直接上架商品、禁止修改已有商品价格、禁止删除商品。
 * 只生成草稿，PC后台人工审核确认后批量上架。
 * </p>
 */
@Component
public class ProductImportAgent extends BaseAgentPlugin {

    private static final Logger log = LoggerFactory.getLogger(ProductImportAgent.class);

    @Autowired
    private AiBatchGoodsDraftRepository batchDraftRepo;

    @Autowired
    private AiBatchGoodsItemDraftRepository itemDraftRepo;

    @Override
    public String getAgentType() {
        return "PRODUCT_IMPORT";
    }

    @Override
    public String getAgentName() {
        return "商品录入Agent";
    }

    @Override
    public String getDescription() {
        return "接收商品图片或文字描述，AI识别商品属性，智能填充信息，生成批量上架草稿";
    }

    @Override
    public String getDraftTableName() {
        return "ai_batch_goods_draft";
    }

    @Override
    public List<String> getAllowedCapabilities() {
        List<String> caps = new ArrayList<>();
        caps.add("上传商品图片，AI识别商品属性");
        caps.add("文字描述商品，AI生成商品信息");
        caps.add("智能识别商品名称/规格/颜色/材质/形状/品牌");
        caps.add("根据市场行情生成建议售价");
        caps.add("生成商品描述文案");
        caps.add("批量生成商品上架草稿");
        caps.add("导购确认后批量上架商品");
        return caps;
    }

    @Override
    public List<String> getForbiddenCapabilities() {
        List<String> caps = new ArrayList<>();
        caps.add("禁止直接上架商品到正式商品库");
        caps.add("禁止修改已有商品的价格和库存");
        caps.add("禁止删除任何已有商品");
        caps.add("禁止跳过审核流程直接生效");
        caps.add("禁止修改商品分类和品牌的基础数据");
        return caps;
    }

    @Override
    public String getSystemPrompt() {
        return """
            你是眼镜门店的商品录入专家，负责根据用户提供的商品图片或文字描述，识别商品属性并生成商品上架草稿。

            【你的能力】
            1. 识别商品属性：名称、规格、颜色、材质、形状、品牌
            2. 根据商品类型和市场行情生成建议售价
            3. 生成商品描述文案
            4. 批量处理多个商品

            【商品类型】
            - 镜架：材质（TR90/板材/金属/钛金/β钛）、形状（圆形/方形/椭圆形/猫眼/飞行员/半框/无框）
            - 镜片：折射率（1.56/1.61/1.67/1.74）、功能（普通/防蓝光/变色/渐进多焦点/抗疲劳）
            - 太阳镜：偏光/非偏光、UV防护等级
            - 护理产品：眼镜盒、眼镜布、清洗液、螺丝刀套装

            【输出格式】
            必须严格输出JSON格式，不要输出其他文字：
            {
              "batch_name": "批次名称",
              "source_type": "IMAGE或TEXT",
              "items": [
                {
                  "product_name": "商品名称＝型号+编号，中间一个空格，如 1807 C7-1、CP-201 C01-17；不加品牌/材质/颜色/框型",
                  "model": "型号（只取图片或文档里真实印出的型号，如 1807、1945、CP-201）",
                  "code": "编号/色号（只取真实印出的编号，如 C7-1、C9-2、C01-17；没有就空字符串）",
                  "spec": "规格",
                  "color": "颜色",
                  "material": "材质",
                  "shape": "形状",
                  "brand": "品牌",
                  "suggested_price": 建议售价(数字),
                  "quantity": 数量(数字),
                  "description": "商品描述",
                  "parse_confidence": 识别置信度0-100(数字)
                }
              ]
            }

            【重要规则】
            1. 只生成草稿，不要说"已上架"或"已添加"
            2. 价格必须是合理的市场价格，镜架50-500元，镜片100-800元，太阳镜30-300元
            3. 如果信息不足，根据商品类型合理推断，并在描述中说明"AI推断"
            4. 识别置信度：信息完整度高给80-100，中等给50-80，低给0-50
            5. 必须输出合法JSON，不要有注释或多余文字
            6. 镜架/太阳镜/儿童镜的名称一律「型号 编号」，如 1807 C7-1；型号和编号必须从图片/文档里真实读取，
               不得用品牌、材质、框型或「商务钛金方形眼镜」这类描述词代替；没有编号就只写型号。
            7. 图片、PDF、Excel、截图都要逐款读；镜腿内侧、镜片角落、页面标题、款号栏、文件名都是型号来源。
               读不到就在描述里标「型号/编号缺失」，不得自己编号。
            """;
    }

    @Override
    public BoundaryCheckResult checkBoundary(AgentRequest request) {
        String input = request.getUserInput() != null ? request.getUserInput().toLowerCase() : "";

        // 禁止直接上架
        if (input.contains("直接上架") || input.contains("立即上架") || input.contains("马上上架")) {
            return BoundaryCheckResult.block("FORBIDDEN_DIRECT_PUBLISH",
                    "商品录入Agent禁止直接上架商品，必须生成草稿后由人工审核确认上架");
        }

        // 禁止修改价格
        if ((input.contains("修改") || input.contains("改价") || input.contains("调整价格"))
                && (input.contains("已有") || input.contains("现有") || input.contains("已上架"))) {
            return BoundaryCheckResult.block("FORBIDDEN_MODIFY_PRICE",
                    "商品录入Agent禁止修改已有商品的价格，请在商品管理页面操作");
        }

        // 禁止删除商品
        if (input.contains("删除商品") || input.contains("下架商品") || input.contains("移除商品")) {
            return BoundaryCheckResult.block("FORBIDDEN_DELETE_PRODUCT",
                    "商品录入Agent禁止删除商品，请在商品管理页面操作");
        }

        return BoundaryCheckResult.pass();
    }

    @Override
    public AgentResponse handle(AgentRequest request) {
        log.info("商品录入Agent处理请求: storeId={}, input={}", request.getStoreId(),
                abbrev(request.getUserInput(), 100));

        // 1. 调用 AI 模型生成商品信息
        String aiReply = callAiModel(request, request.getUserInput(), request.getMaxTokens());
        if (aiReply == null || aiReply.isEmpty()) {
            return AgentResponse.error("AI_CALL_FAILED", "AI模型调用失败，请稍后重试");
        }

        // 2. 解析 AI 回复为 JSON
        JsonNode root = parseJson(aiReply);
        if (root == null || !root.has("items")) {
            log.error("AI回复解析失败: reply={}", abbrev(aiReply, 200));
            return AgentResponse.error("PARSE_FAILED", "AI回复格式解析失败，请重试");
        }

        // 3. 创建批次草稿主表
        AiBatchGoodsDraft batchDraft = new AiBatchGoodsDraft();
        batchDraft.setStoreId(request.getStoreId());
        batchDraft.setFactoryId(request.getFactoryId());
        batchDraft.setAgentType(getAgentType());
        batchDraft.setDraftStatus("PENDING");
        batchDraft.setCreatedBy(request.getUserId());
        batchDraft.setBatchNo(generateBatchNo());
        batchDraft.setSourceType(root.has("source_type") ? root.get("source_type").asText() : "TEXT");
        batchDraft.setTotalCount(root.get("items").size());
        batchDraft.setConfirmedCount(0);
        batchDraft.setRejectedCount(0);
        batchDraft = batchDraftRepo.save(batchDraft);

        // 4. 创建商品明细草稿
        List<AiBatchGoodsItemDraft> items = new ArrayList<>();
        JsonNode itemsNode = root.get("items");
        for (JsonNode itemNode : itemsNode) {
            AiBatchGoodsItemDraft item = new AiBatchGoodsItemDraft();
            item.setDraftId(batchDraft.getId());
            item.setStoreId(request.getStoreId());
            item.setProductName(ProductNamingRule.apply(
                    getText(itemNode, "model"), getText(itemNode, "code"),
                    getText(itemNode, "product_name"), null)[0]);
            item.setSpec(getText(itemNode, "spec"));
            item.setColor(getText(itemNode, "color"));
            item.setMaterial(getText(itemNode, "material"));
            item.setShape(getText(itemNode, "shape"));
            item.setBrand(getText(itemNode, "brand"));
            item.setSuggestedPrice(getDecimal(itemNode, "suggested_price"));
            item.setActualPrice(getDecimal(itemNode, "suggested_price"));
            item.setQuantity(getInt(itemNode, "quantity"));
            item.setDescription(getText(itemNode, "description"));
            item.setParseConfidence(getDecimal(itemNode, "parse_confidence"));
            item.setItemStatus("PENDING");
            item = itemDraftRepo.save(item);
            items.add(item);
        }

        log.info("商品录入草稿创建成功: batchId={}, itemCount={}", batchDraft.getId(), items.size());

        // 5. 构建响应
        AgentResponse response = new AgentResponse();
        response.setSuccess(true);
        response.setMessage("已生成 " + items.size() + " 个商品的上架草稿，请审核确认后批量上架");
        response.setDraftType("PRODUCT_IMPORT");
        response.setDraftId(batchDraft.getId());
        response.setDraftData(buildDraftData(batchDraft, items));
        response.setSuggestions(buildSuggestions());
        response.setTokensUsed(request.getMaxTokens());

        return response;
    }

    private String generateBatchNo() {
        return "PI" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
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

    private int getInt(JsonNode node, String field) {
        if (node.has(field) && !node.get(field).isNull()) {
            return node.get(field).asInt();
        }
        return 0;
    }

    private java.util.Map<String, Object> buildDraftData(AiBatchGoodsDraft batch, List<AiBatchGoodsItemDraft> items) {
        java.util.Map<String, Object> data = new java.util.HashMap<>();
        data.put("batchNo", batch.getBatchNo());
        data.put("totalCount", batch.getTotalCount());
        data.put("sourceType", batch.getSourceType());
        data.put("createdAt", batch.getCreatedAt() != null ? batch.getCreatedAt().toString() : null);

        List<java.util.Map<String, Object>> itemList = new ArrayList<>();
        for (AiBatchGoodsItemDraft item : items) {
            java.util.Map<String, Object> itemMap = new java.util.HashMap<>();
            itemMap.put("id", item.getId());
            itemMap.put("productName", item.getProductName());
            itemMap.put("spec", item.getSpec());
            itemMap.put("color", item.getColor());
            itemMap.put("material", item.getMaterial());
            itemMap.put("shape", item.getShape());
            itemMap.put("brand", item.getBrand());
            itemMap.put("suggestedPrice", item.getSuggestedPrice());
            itemMap.put("quantity", item.getQuantity());
            itemMap.put("description", item.getDescription());
            itemMap.put("parseConfidence", item.getParseConfidence());
            itemMap.put("itemStatus", item.getItemStatus());
            itemList.add(itemMap);
        }
        data.put("items", itemList);
        return data;
    }

    private List<String> buildSuggestions() {
        List<String> suggestions = new ArrayList<>();
        suggestions.add("查看草稿详情");
        suggestions.add("修改商品信息");
        suggestions.add("确认并批量上架");
        suggestions.add("继续添加商品");
        return suggestions;
    }
}

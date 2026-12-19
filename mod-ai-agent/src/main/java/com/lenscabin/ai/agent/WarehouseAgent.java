package com.lenscabin.ai.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.lenscabin.ai.core.*;
import com.lenscabin.ai.entity.AiWarehouseInoutDraft;
import com.lenscabin.ai.repository.AiWarehouseInoutDraftRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 仓管Agent
 * <p>
 * 功能：支持入库、出库、调拨、盘点四种业务场景。
 * 接收送货单/盘点表/调拨单的文字描述或图片，AI识别商品明细，
 * 生成仓库业务草稿，PC后台人工审核确认后生效。
 * </p>
 * <p>
 * 边界：禁止直接修改库存、禁止直接生成正式出入库单、禁止删除库存记录。
 * 只生成草稿，PC后台人工审核确认后生效。
 * </p>
 */
@Component
public class WarehouseAgent extends BaseAgentPlugin {

    private static final Logger log = LoggerFactory.getLogger(WarehouseAgent.class);

    @Autowired
    private AiWarehouseInoutDraftRepository warehouseDraftRepo;

    @Override
    public String getAgentType() {
        return "WAREHOUSE";
    }

    @Override
    public String getAgentName() {
        return "仓管Agent";
    }

    @Override
    public String getDescription() {
        return "支持入库、出库、调拨、盘点，AI识别商品明细，生成仓库业务草稿";
    }

    @Override
    public String getDraftTableName() {
        return "ai_warehouse_inout_draft";
    }

    @Override
    public List<String> getAllowedCapabilities() {
        List<String> caps = new ArrayList<>();
        caps.add("识别送货单，生成入库草稿");
        caps.add("识别订单，生成出库草稿");
        caps.add("生成仓库间调拨草稿");
        caps.add("识别盘点表，生成盘点差异草稿");
        caps.add("智能识别商品名称/规格/数量/单价");
        caps.add("自动计算总数量和总金额");
        caps.add("盘点时自动计算盘盈盘亏和差异率");
        caps.add("仓管确认后生成正式业务单");
        return caps;
    }

    @Override
    public List<String> getForbiddenCapabilities() {
        List<String> caps = new ArrayList<>();
        caps.add("禁止直接修改库存数量");
        caps.add("禁止直接生成正式出入库单");
        caps.add("禁止删除任何库存记录");
        caps.add("禁止跳过审核流程直接生效");
        caps.add("禁止修改商品基础信息（名称/规格/单价）");
        return caps;
    }

    @Override
    public String getSystemPrompt() {
        return """
            你是眼镜门店的仓管专家，负责根据用户提供的送货单、盘点表、调拨单或文字描述，识别商品明细并生成仓库业务草稿。

            【支持的业务类型】
            1. INBOUND - 入库：供应商送货，商品入库
            2. OUTBOUND - 出库：订单发货，商品出库
            3. TRANSFER - 调拨：仓库间商品调拨
            4. STOCKTAKE - 盘点：库存盘点，记录盘盈盘亏

            【识别字段】
            - 商品名称、规格、数量、单价、金额
            - 入库：供应商名称、仓库名称
            - 出库：关联订单号、仓库名称
            - 调拨：调出仓库、调入仓库
            - 盘点：仓库名称、账面数量、实盘数量、盘盈盘亏

            【输出格式】
            必须严格输出JSON格式，不要输出其他文字：
            {
              "biz_type": "INBOUND或OUTBOUND或TRANSFER或STOCKTAKE",
              "warehouse_name": "仓库名称",
              "supplier_name": "供应商名称（入库时）",
              "related_order_no": "关联订单号（出库时）",
              "from_warehouse_name": "调出仓库（调拨时）",
              "to_warehouse_name": "调入仓库（调拨时）",
              "items": [
                {
                  "product_name": "商品名称",
                  "spec": "规格",
                  "quantity": 数量(数字),
                  "unit_price": 单价(数字),
                  "amount": 金额(数字),
                  "book_quantity": 账面数量(盘点时,数字),
                  "actual_quantity": 实盘数量(盘点时,数字),
                  "diff_quantity": 差异数量(盘点时,正数盘盈负数盘亏,数字)
                }
              ],
              "remark": "备注"
            }

            【重要规则】
            1. 只生成草稿，不要说"已入库"或"已出库"
            2. 金额 = 数量 × 单价，如果用户未提供单价，金额为0
            3. 盘点时：差异数量 = 实盘数量 - 账面数量，正数为盘盈，负数为盘亏
            4. 如果信息不足，根据业务类型合理推断，并在备注中说明"AI推断"
            5. 必须输出合法JSON，不要有注释或多余文字
            """;
    }

    @Override
    public BoundaryCheckResult checkBoundary(AgentRequest request) {
        String input = request.getUserInput() != null ? request.getUserInput().toLowerCase() : "";

        // 禁止直接修改库存
        if (input.contains("直接修改库存") || input.contains("直接改库存") || input.contains("马上改库存")) {
            return BoundaryCheckResult.block("FORBIDDEN_DIRECT_STOCK_CHANGE",
                    "仓管Agent禁止直接修改库存，必须生成草稿后由人工审核确认");
        }

        // 禁止直接生成正式单
        if (input.contains("直接生成入库单") || input.contains("直接生成出库单") || input.contains("立即生效")) {
            return BoundaryCheckResult.block("FORBIDDEN_DIRECT_FORMAL_ORDER",
                    "仓管Agent禁止直接生成正式业务单，必须生成草稿后由人工审核确认");
        }

        // 禁止删除库存记录
        if (input.contains("删除库存") || input.contains("删除出入库记录") || input.contains("删除盘点记录")) {
            return BoundaryCheckResult.block("FORBIDDEN_DELETE_STOCK_RECORD",
                    "仓管Agent禁止删除库存记录，请在仓库管理页面操作");
        }

        return BoundaryCheckResult.pass();
    }

    @Override
    public AgentResponse handle(AgentRequest request) {
        log.info("仓管Agent处理请求: storeId={}, input={}", request.getStoreId(),
                abbrev(request.getUserInput(), 100));

        // 1. 调用 AI 模型生成业务信息
        String aiReply = callAiModel(request, request.getUserInput(), request.getMaxTokens());
        if (aiReply == null || aiReply.isEmpty()) {
            return AgentResponse.error("AI_CALL_FAILED", "AI模型调用失败，请稍后重试");
        }

        // 2. 解析 AI 回复为 JSON
        JsonNode root = parseJson(aiReply);
        if (root == null || !root.has("biz_type") || !root.has("items")) {
            log.error("AI回复解析失败: reply={}", abbrev(aiReply, 200));
            return AgentResponse.error("PARSE_FAILED", "AI回复格式解析失败，请重试");
        }

        // 3. 创建仓库业务草稿
        AiWarehouseInoutDraft draft = new AiWarehouseInoutDraft();
        draft.setStoreId(request.getStoreId());
        draft.setFactoryId(request.getFactoryId());
        draft.setAgentType(getAgentType());
        draft.setDraftStatus("PENDING");
        draft.setCreatedBy(request.getUserId());
        draft.setBizType(getText(root, "biz_type"));
        draft.setBizNo(generateBizNo(draft.getBizType()));
        draft.setWarehouseName(getText(root, "warehouse_name"));
        draft.setSupplierName(getText(root, "supplier_name"));
        draft.setRelatedOrderNo(getText(root, "related_order_no"));
        draft.setRemark(getText(root, "remark"));

        // 4. 处理商品明细，计算总数量和总金额
        JsonNode itemsNode = root.get("items");
        int totalQty = 0;
        BigDecimal totalAmount = BigDecimal.ZERO;
        int profitQty = 0;
        int lossQty = 0;
        BigDecimal profitAmount = BigDecimal.ZERO;
        BigDecimal lossAmount = BigDecimal.ZERO;

        List<Map<String, Object>> itemList = new ArrayList<>();
        for (JsonNode itemNode : itemsNode) {
            Map<String, Object> itemMap = new HashMap<>();
            itemMap.put("productName", getText(itemNode, "product_name"));
            itemMap.put("spec", getText(itemNode, "spec"));
            int qty = getInt(itemNode, "quantity");
            BigDecimal unitPrice = getDecimal(itemNode, "unit_price");
            BigDecimal amount = getDecimal(itemNode, "amount");
            if (amount.compareTo(BigDecimal.ZERO) == 0 && qty > 0) {
                amount = unitPrice.multiply(new BigDecimal(qty));
            }
            itemMap.put("quantity", qty);
            itemMap.put("unitPrice", unitPrice);
            itemMap.put("amount", amount);

            totalQty += qty;
            totalAmount = totalAmount.add(amount);

            // 盘点时处理盘盈盘亏
            if ("STOCKTAKE".equals(draft.getBizType())) {
                int bookQty = getInt(itemNode, "book_quantity");
                int actualQty = getInt(itemNode, "actual_quantity");
                int diffQty = getInt(itemNode, "diff_quantity");
                if (diffQty == 0 && actualQty != 0) {
                    diffQty = actualQty - bookQty;
                }
                itemMap.put("bookQuantity", bookQty);
                itemMap.put("actualQuantity", actualQty);
                itemMap.put("diffQuantity", diffQty);

                if (diffQty > 0) {
                    profitQty += diffQty;
                    profitAmount = profitAmount.add(unitPrice.multiply(new BigDecimal(diffQty)));
                } else if (diffQty < 0) {
                    lossQty += Math.abs(diffQty);
                    lossAmount = lossAmount.add(unitPrice.multiply(new BigDecimal(Math.abs(diffQty))));
                }
            }

            itemList.add(itemMap);
        }

        draft.setItems(toJson(itemList));
        draft.setTotalQuantity(totalQty);
        draft.setTotalAmount(totalAmount);

        if ("STOCKTAKE".equals(draft.getBizType())) {
            draft.setProfitQuantity(profitQty);
            draft.setLossQuantity(lossQty);
            draft.setProfitAmount(profitAmount);
            draft.setLossAmount(lossAmount);
            if (totalQty > 0) {
                BigDecimal diffRate = new BigDecimal(profitQty + lossQty)
                        .multiply(new BigDecimal(100))
                        .divide(new BigDecimal(totalQty), 2, BigDecimal.ROUND_HALF_UP);
                draft.setDiffRate(diffRate);
            }
        }

        draft = warehouseDraftRepo.save(draft);
        log.info("仓管草稿创建成功: draftId={}, bizType={}, itemCount={}",
                draft.getId(), draft.getBizType(), itemList.size());

        // 5. 构建响应
        AgentResponse response = new AgentResponse();
        response.setSuccess(true);
        response.setMessage("已生成" + getBizTypeName(draft.getBizType()) + "草稿，共 " + itemList.size() + " 个商品，请审核确认后生效");
        response.setDraftType("WAREHOUSE");
        response.setDraftId(draft.getId());
        response.setDraftData(buildDraftData(draft, itemList));
        response.setSuggestions(buildSuggestions(draft.getBizType()));
        response.setTokensUsed(request.getMaxTokens());

        return response;
    }

    private String generateBizNo(String bizType) {
        String prefix = "WH";
        if ("INBOUND".equals(bizType)) prefix = "IN";
        else if ("OUTBOUND".equals(bizType)) prefix = "OUT";
        else if ("TRANSFER".equals(bizType)) prefix = "TF";
        else if ("STOCKTAKE".equals(bizType)) prefix = "ST";
        return prefix + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
    }

    private String getBizTypeName(String bizType) {
        switch (bizType) {
            case "INBOUND": return "入库";
            case "OUTBOUND": return "出库";
            case "TRANSFER": return "调拨";
            case "STOCKTAKE": return "盘点";
            default: return "仓库业务";
        }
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

    private String toJson(Object obj) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(obj);
        } catch (Exception e) {
            return "[]";
        }
    }

    private Map<String, Object> buildDraftData(AiWarehouseInoutDraft draft, List<Map<String, Object>> items) {
        Map<String, Object> data = new HashMap<>();
        data.put("bizNo", draft.getBizNo());
        data.put("bizType", draft.getBizType());
        data.put("bizTypeName", getBizTypeName(draft.getBizType()));
        data.put("warehouseName", draft.getWarehouseName());
        data.put("supplierName", draft.getSupplierName());
        data.put("relatedOrderNo", draft.getRelatedOrderNo());
        data.put("totalQuantity", draft.getTotalQuantity());
        data.put("totalAmount", draft.getTotalAmount());
        data.put("remark", draft.getRemark());
        data.put("createdAt", draft.getCreatedAt() != null ? draft.getCreatedAt().toString() : null);

        if ("STOCKTAKE".equals(draft.getBizType())) {
            data.put("profitQuantity", draft.getProfitQuantity());
            data.put("lossQuantity", draft.getLossQuantity());
            data.put("profitAmount", draft.getProfitAmount());
            data.put("lossAmount", draft.getLossAmount());
            data.put("diffRate", draft.getDiffRate());
        }

        data.put("items", items);
        return data;
    }

    private List<String> buildSuggestions(String bizType) {
        List<String> suggestions = new ArrayList<>();
        suggestions.add("查看草稿详情");
        suggestions.add("修改商品明细");
        suggestions.add("确认并生效");
        if ("STOCKTAKE".equals(bizType)) {
            suggestions.add("查看盘点差异");
        }
        return suggestions;
    }
}

package com.lenscabin.ai.service;

import com.lenscabin.ai.entity.*;
import com.lenscabin.ai.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 草稿统一查询服务
 * <p>
 * 统一查询各类型草稿，提供列表、详情、审核功能。
 * </p>
 */
@Service
public class DraftService {

    /** 开单辅助草稿（ai_sales_agent_order_draft）—— SALES_ORDER 走审核时需要它 */
    @Autowired(required = false)
    private AiSalesAgentOrderDraftRepository salesOrderDraftRepo;

    private static final Logger log = LoggerFactory.getLogger(DraftService.class);
    private static final DateTimeFormatter DT_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired(required = false)
    private AiBatchGoodsDraftRepository batchGoodsDraftRepo;

    @Autowired(required = false)
    private AiBatchGoodsItemDraftRepository batchGoodsItemRepo;

    @Autowired(required = false)
    private AiWarehouseInoutDraftRepository warehouseDraftRepo;

    @Autowired(required = false)
    private AiRefundCompensateDraftRepository refundDraftRepo;

    @Autowired(required = false)
    private AiBugTaskRepository bugTaskRepo;

    /**
     * 查询门店所有草稿列表（合并各类型）
     */
    public List<Map<String, Object>> getDraftList(Long storeId, String status) {
        List<Map<String, Object>> allDrafts = new ArrayList<>();

        // 1. 商品上架草稿
        if (batchGoodsDraftRepo != null) {
            List<AiBatchGoodsDraft> list = status != null
                    ? batchGoodsDraftRepo.findByStoreIdAndDraftStatusOrderByCreatedAtDesc(storeId, status)
                    : batchGoodsDraftRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            for (AiBatchGoodsDraft draft : list) {
                Map<String, Object> item = new HashMap<>();
                item.put("id", draft.getId());
                item.put("draftType", "PRODUCT_IMPORT");
                item.put("draftTypeName", "商品上架");
                item.put("title", "商品批量上架 #" + draft.getBatchNo());
                item.put("summary", "共 " + draft.getTotalCount() + " 个商品");
                item.put("status", draft.getDraftStatus());
                item.put("statusName", formatStatus(draft.getDraftStatus()));
                item.put("createdAt", draft.getCreatedAt() != null ? draft.getCreatedAt().format(DT_FORMAT) : "");
                item.put("createdBy", draft.getCreatedBy());
                allDrafts.add(item);
            }
        }

        // 2. 仓库业务草稿
        if (warehouseDraftRepo != null) {
            List<AiWarehouseInoutDraft> list = status != null
                    ? warehouseDraftRepo.findByStoreIdAndDraftStatusOrderByCreatedAtDesc(storeId, status)
                    : warehouseDraftRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            for (AiWarehouseInoutDraft draft : list) {
                Map<String, Object> item = new HashMap<>();
                item.put("id", draft.getId());
                item.put("draftType", "WAREHOUSE");
                item.put("draftTypeName", "仓库业务");
                item.put("title", formatBizType(draft.getBizType()) + " #" + draft.getBizNo());
                item.put("summary", draft.getWarehouseName() + " - 共 " + draft.getTotalQuantity() + " 件");
                item.put("status", draft.getDraftStatus());
                item.put("statusName", formatStatus(draft.getDraftStatus()));
                item.put("createdAt", draft.getCreatedAt() != null ? draft.getCreatedAt().format(DT_FORMAT) : "");
                item.put("createdBy", draft.getCreatedBy());
                allDrafts.add(item);
            }
        }

        // 3. 退款赔付草稿
        if (refundDraftRepo != null) {
            List<AiRefundCompensateDraft> list = status != null
                    ? refundDraftRepo.findByStoreIdAndDraftStatusOrderByCreatedAtDesc(storeId, status)
                    : refundDraftRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            for (AiRefundCompensateDraft draft : list) {
                Map<String, Object> item = new HashMap<>();
                item.put("id", draft.getId());
                item.put("draftType", "REFUND_COMPENSATE");
                item.put("draftTypeName", "退款赔付");
                item.put("title", formatRefundType(draft.getRefundType()) + "申请 #" + draft.getId());
                item.put("summary", draft.getCustomerName() + " - 金额 ¥" + draft.getAmount());
                item.put("status", draft.getDraftStatus());
                item.put("statusName", formatStatus(draft.getDraftStatus()));
                item.put("createdAt", draft.getCreatedAt() != null ? draft.getCreatedAt().format(DT_FORMAT) : "");
                item.put("createdBy", draft.getCreatedBy());
                allDrafts.add(item);
            }
        }

        // 4. Bug工单
        if (bugTaskRepo != null) {
            List<AiBugTask> list = bugTaskRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
            if (status != null) {
                list = list.stream().filter(t -> status.equals(t.getDraftStatus())).collect(Collectors.toList());
            }
            for (AiBugTask task : list) {
                Map<String, Object> item = new HashMap<>();
                item.put("id", task.getId());
                item.put("draftType", "BUG_TASK");
                item.put("draftTypeName", "Bug工单");
                item.put("title", task.getTitle());
                item.put("summary", task.getBugType() + " - 优先级:" + formatPriority(task.getPriority()));
                item.put("status", task.getFixStatus());
                item.put("statusName", formatFixStatus(task.getFixStatus()));
                item.put("createdAt", task.getCreatedAt() != null ? task.getCreatedAt().format(DT_FORMAT) : "");
                item.put("createdBy", task.getCreatedBy());
                allDrafts.add(item);
            }
        }

        // 按创建时间倒序排序
        allDrafts.sort((a, b) -> {
            String timeA = (String) a.get("createdAt");
            String timeB = (String) b.get("createdAt");
            return timeB.compareTo(timeA);
        });

        return allDrafts;
    }

    /**
     * 预开单草稿列表（2026-12-21 工作台闭环新增）。
     *
     * <p>开单辅助 Agent 的产出落在 ai_sales_agent_order_draft，不在 getDraftList 的四类草稿里
     * （草稿箱页只处理商品/仓库/退款/Bug 四类）。工作台「待你处理」需要把店长该看的草稿一次列全，
     * 所以单独给出这张表的查询；真正转正式单仍走开单页（店员端确认 + 生成付款码），这里只读提示。
     */
    public List<Map<String, Object>> getSalesOrderDrafts(Long storeId, String status) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (salesOrderDraftRepo == null || storeId == null) return out;
        List<AiSalesAgentOrderDraft> list = status != null
                ? salesOrderDraftRepo.findByStoreIdAndDraftStatusOrderByIdDesc(storeId, status)
                : salesOrderDraftRepo.findByStoreIdOrderByIdDesc(storeId);
        for (AiSalesAgentOrderDraft draft : list) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", draft.getId());
            item.put("draftType", "SALES_ORDER");
            item.put("draftTypeName", "预开单");
            String who = draft.getCustomerName() == null || draft.getCustomerName().trim().isEmpty()
                    ? "散客" : draft.getCustomerName().trim();
            item.put("title", "预开单草稿 #" + draft.getId() + " · " + who);
            item.put("summary", "合计 ¥" + (draft.getTotalAmount() == null ? "0" : draft.getTotalAmount())
                    + " · 确认后生成付款码");
            item.put("status", draft.getDraftStatus());
            item.put("statusName", formatOrderStatus(draft.getDraftStatus()));
            item.put("createdAt", draft.getCreatedAt() != null ? draft.getCreatedAt().format(DT_FORMAT) : "");
            item.put("createdBy", draft.getCreatedBy());
            out.add(item);
        }
        return out;
    }

    /**
     * 查询草稿详情
     */
    public Map<String, Object> getDraftDetail(String draftType, Long draftId) {
        Map<String, Object> result = new HashMap<>();

        switch (draftType) {
            case "PRODUCT_IMPORT":
                if (batchGoodsDraftRepo != null) {
                    AiBatchGoodsDraft draft = batchGoodsDraftRepo.findById(draftId).orElse(null);
                    if (draft != null) {
                        result.put("draft", draft);
                        List<AiBatchGoodsItemDraft> items = batchGoodsItemRepo.findByDraftIdOrderByIdAsc(draftId);
                        result.put("items", items);
                    }
                }
                break;
            case "WAREHOUSE":
                if (warehouseDraftRepo != null) {
                    AiWarehouseInoutDraft draft = warehouseDraftRepo.findById(draftId).orElse(null);
                    result.put("draft", draft);
                }
                break;
            case "REFUND_COMPENSATE":
                if (refundDraftRepo != null) {
                    AiRefundCompensateDraft draft = refundDraftRepo.findById(draftId).orElse(null);
                    result.put("draft", draft);
                }
                break;
            case "BUG_TASK":
                if (bugTaskRepo != null) {
                    AiBugTask task = bugTaskRepo.findById(draftId).orElse(null);
                    result.put("draft", task);
                }
                break;
        }

        return result;
    }

    /**
     * 审核草稿（通过/驳回）
     */
    public boolean auditDraft(String draftType, Long draftId, String action, String remark, Long adminId) {
        try {
            String newStatus = "APPROVE".equals(action) ? "APPROVED" : "REJECTED";

            switch (draftType) {
                case "PRODUCT_IMPORT":
                    if (batchGoodsDraftRepo != null) {
                        AiBatchGoodsDraft draft = batchGoodsDraftRepo.findById(draftId).orElse(null);
                        if (draft != null) {
                            draft.setDraftStatus(newStatus);
                            draft.setAuditAdminId(adminId);
                            draft.setAuditRemark(remark);
                            draft.setAuditTime(java.time.LocalDateTime.now());
                            batchGoodsDraftRepo.save(draft);
                            return true;
                        }
                    }
                    break;
                case "WAREHOUSE":
                    if (warehouseDraftRepo != null) {
                        AiWarehouseInoutDraft draft = warehouseDraftRepo.findById(draftId).orElse(null);
                        if (draft != null) {
                            draft.setDraftStatus(newStatus);
                            draft.setAuditAdminId(adminId);
                            draft.setAuditRemark(remark);
                            draft.setAuditTime(java.time.LocalDateTime.now());
                            warehouseDraftRepo.save(draft);
                            return true;
                        }
                    }
                    break;
                case "REFUND_COMPENSATE":
                    if (refundDraftRepo != null) {
                        AiRefundCompensateDraft draft = refundDraftRepo.findById(draftId).orElse(null);
                        if (draft != null) {
                            draft.setDraftStatus(newStatus);
                            draft.setAuditAdminId(adminId);
                            draft.setAuditRemark(remark);
                            draft.setAuditTime(java.time.LocalDateTime.now());
                            refundDraftRepo.save(draft);
                            return true;
                        }
                    }
                    break;
                case "SALES_ORDER":
                    // 开单草稿：状态语义与其他草稿不同——
                    // APPROVED=已确认待支付（不是"审核通过就完事"，还要去付款）
                    if (salesOrderDraftRepo != null) {
                        AiSalesAgentOrderDraft draft = salesOrderDraftRepo.findById(draftId).orElse(null);
                        if (draft != null) {
                            draft.setDraftStatus("APPROVE".equals(action) ? "CONFIRMED" : "REJECTED");
                            draft.setAuditAdminId(adminId);
                            draft.setAuditRemark(remark);
                            draft.setAuditTime(java.time.LocalDateTime.now());
                            salesOrderDraftRepo.save(draft);
                            return true;
                        }
                    }
                    break;
                case "BUG_TASK":
                    if (bugTaskRepo != null) {
                        AiBugTask task = bugTaskRepo.findById(draftId).orElse(null);
                        if (task != null) {
                            task.setFixStatus("APPROVE".equals(action) ? "PROCESSING" : "CLOSED");
                            bugTaskRepo.save(task);
                            return true;
                        }
                    }
                    break;
            }
        } catch (Exception e) {
            log.error("审核草稿失败: draftType={}, draftId={}", draftType, draftId, e);
        }
        return false;
    }

    // ========== 格式化方法 ==========

    private String formatStatus(String status) {
        if (status == null) return "未知";
        switch (status) {
            case "PENDING": return "待审核";
            case "APPROVED": return "已通过";
            case "REJECTED": return "已驳回";
            case "APPLIED": return "已生效";
            default: return status;
        }
    }

    private String formatBizType(String bizType) {
        if (bizType == null) return "仓库业务";
        switch (bizType) {
            case "INBOUND": return "入库";
            case "OUTBOUND": return "出库";
            case "TRANSFER": return "调拨";
            case "STOCKTAKE": return "盘点";
            default: return bizType;
        }
    }

    private String formatRefundType(String type) {
        if (type == null) return "退款赔付";
        switch (type) {
            case "REFUND": return "退款";
            case "COMPENSATE": return "赔付";
            case "COMPENSATION": return "补偿";
            default: return type;
        }
    }

    private String formatPriority(String priority) {
        if (priority == null) return "低";
        switch (priority) {
            case "URGENT": return "紧急";
            case "HIGH": return "高";
            case "MEDIUM": return "中";
            default: return "低";
        }
    }

    private String formatFixStatus(String status) {
        if (status == null) return "待处理";
        switch (status) {
            case "PENDING": return "待处理";
            case "PROCESSING": return "处理中";
            case "FIXED": return "已修复";
            case "VERIFIED": return "已验证";
            case "CLOSED": return "已关闭";
            default: return status;
        }
    }

    /** 预开单草稿状态：CONFIRMED 不等于 APPLIED —— 确认后还要收款才算完 */
    private String formatOrderStatus(String status) {
        if (status == null) return "未知";
        switch (status) {
            case "PENDING": return "待确认";
            case "CONFIRMED": return "已确认待支付";
            case "PAID": return "已支付";
            case "REJECTED": return "已驳回";
            case "CANCELLED": return "已取消";
            default: return status;
        }
    }
}

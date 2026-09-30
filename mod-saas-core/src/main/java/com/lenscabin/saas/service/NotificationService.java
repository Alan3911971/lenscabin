package com.lenscabin.saas.service;

import com.lenscabin.common.entity.NotificationTemplate;
import com.lenscabin.common.entity.StoreNotify;
import com.lenscabin.common.repository.NotificationTemplateRepository;
import com.lenscabin.common.repository.StoreNotifyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreRepair;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 门店通知中心服务 (PH1-21): 统一入口 notify() 模板渲染 + 写表,
 * 已读模型: 广播(userId=null)任意店员可已读即对已; 定向(userId非空)严格按人。
 */
@Service
public class NotificationService {

    private final NotificationTemplateRepository tplRepo;
    private final StoreNotifyRepository notifyRepo;

    public NotificationService(NotificationTemplateRepository tplRepo,
                               StoreNotifyRepository notifyRepo) {
        this.tplRepo = tplRepo;
        this.notifyRepo = notifyRepo;
    }

    /**
     * 统一入口: 按模板编码渲染并写入站内信。
     * @param storeId 门店ID
     * @param userId  指定接收店员; null=门店全员可见(广播)
     * @param tplCode 模板编码, 如 PICKUP_ARRIVED
     * @param vars    {var} 占位变量
     * @param refType 关联单据类型 spectacle_order/repair_order/return_order
     * @param refId   关联单据ID
     */
    @Transactional
    public StoreNotify notify(Long storeId, Long userId, String tplCode,
                              Map<String, Object> vars, String refType, Long refId) {
        Optional<NotificationTemplate> tplOpt = tplRepo.findByCode(tplCode);
        StoreNotify n = new StoreNotify();
        n.setStoreId(storeId);
        n.setUserId(userId);
        n.setRefType(refType);
        n.setRefId(refId);
        n.setChannel("INBOX");
        n.setSendStatus("SENT");
        n.setReadFlag(0);
        if (tplOpt.isPresent() && Integer.valueOf(1).equals(tplOpt.get().getEnabled())) {
            NotificationTemplate t = tplOpt.get();
            n.setType(t.getType());
            n.setTitle(render(t.getTitleTpl(), vars));
            n.setContent(render(t.getContentTpl(), vars));
        } else {
            // 模板缺失/停用 → 降级为原始信息, 不阻断业务
            n.setType("SYSTEM");
            n.setTitle(tplCode);
            n.setContent(vars == null ? "" : vars.toString());
        }
        return notifyRepo.save(n);
    }

    /** 模板渲染: 替换 {var} 占位 */
    public String render(String tpl, Map<String, Object> vars) {
        if (tpl == null) return "";
        if (vars == null || vars.isEmpty()) return tpl;
        String out = tpl;
        for (Map.Entry<String, Object> e : vars.entrySet()) {
            Object v = e.getValue();
            out = out.replace("{" + e.getKey() + "}", v == null ? "" : v.toString());
        }
        return out;
    }

    /** 单条已读: 广播任意店员可已读; 定向仅本人可已读 */
    @Transactional
    public boolean markRead(Long storeId, Long notifyId, Long userId) {
        return notifyRepo.findById(notifyId).map(n -> {
            if (!storeId.equals(n.getStoreId())) return false;
            if (n.getUserId() != null && (userId == null || !n.getUserId().equals(userId))) return false;
            if (Integer.valueOf(1).equals(n.getReadFlag())) return false; // 幂等
            n.setReadFlag(1);
            n.setReadAt(LocalDateTime.now());
            notifyRepo.save(n);
            return true;
        }).orElse(false);
    }

    /** 全部已读: 广播 + 定向本人, 返回处理条数 */
    @Transactional
    public int markAllRead(Long storeId, Long userId) {
        int cnt = 0;
        for (StoreNotify n : notifyRepo.findByStoreIdAndUserIdIsNullAndReadFlag(storeId, 0)) {
            n.setReadFlag(1);
            n.setReadAt(LocalDateTime.now());
            notifyRepo.save(n);
            cnt++;
        }
        if (userId != null) {
            for (StoreNotify n : notifyRepo.findByStoreIdAndUserIdAndReadFlag(storeId, userId, 0)) {
                n.setReadFlag(1);
                n.setReadAt(LocalDateTime.now());
                notifyRepo.save(n);
                cnt++;
            }
        }
        return cnt;
    }

    /** 未读数: 广播未读 + 定向本人未读 */
    public long unreadCount(Long storeId, Long userId) {
        long cnt = notifyRepo.countByStoreIdAndUserIdIsNullAndReadFlag(storeId, 0);
        if (userId != null) {
            cnt += notifyRepo.countByStoreIdAndUserIdAndReadFlag(storeId, userId, 0);
        }
        return cnt;
    }

    // ===== 触发点便利方法 (供各业务模块接入) =====

    /** 取镜到货: PICKUP_ARRIVED (PH1-16/PH1-20 取镜确认到货时调用) */
    public void sendPickupArrived(SpectacleOrder o) {
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("orderNo", o.getOrderNo());
        vars.put("pickupCode", o.getPickupCode() != null ? o.getPickupCode() : "到店生成");
        notify(o.getStoreId(), null, "PICKUP_ARRIVED", vars, "spectacle_order", o.getId());
    }

    /** 维修完成: REPAIR_DONE (StoreServiceController.repairStatus → COMPLETED 时调用) */
    public void sendRepairDone(Long storeId, StoreRepair r) {
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("customerName", r.getCustomerName());
        vars.put("repairType", r.getRepairType());
        notify(storeId, null, "REPAIR_DONE", vars, "repair_order", r.getId());
    }

    /** 退换审核结果: RETURN_RESULT (PH1-20 StoreReturnController 审核时调用) */
    public void sendReturnResult(Long storeId, String refundNo, boolean approved, String reason) {
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("refundNo", refundNo);
        vars.put("result", approved ? "通过" : "驳回");
        vars.put("reason", reason == null || reason.isBlank() ? "" : "原因: " + reason);
        notify(storeId, null, "RETURN_RESULT", vars, "return_order", null);
    }

    /** 退款AI初审完成 → 推送审核任务给绑定成员: REFUND_REVIEW (LC-REFUND 完整版) */
    public void sendRefundReview(Long storeId, Long reviewerId, String customerName,
                                 String orderNo, String conclusion, Long refundId) {
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("customerName", customerName == null || customerName.isBlank() ? "顾客" : customerName);
        vars.put("orderNo", orderNo == null || orderNo.isBlank() ? "-" : orderNo);
        vars.put("conclusion", conclusion == null ? "" : conclusion);
        notify(storeId, reviewerId, "REFUND_REVIEW", vars, "refund", refundId);
    }

    /** 日结 LOCKED: SETTLEMENT_DONE (PH1-10 日结锁定后调用) */
    public void sendSettlementDone(Long storeId, String staffName, String date, BigDecimal diff) {
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("staffName", staffName);
        vars.put("date", date);
        vars.put("difference", diff == null ? "0.00" : diff.toPlainString());
        notify(storeId, null, "SETTLEMENT_DONE", vars, "settlement", null);
    }

    /** 低库存预警: STOCK_LOW (库存变化后 ≤3 时调用) */
    public void sendStockLow(Long storeId, String skuName, int quantity) {
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("skuName", skuName);
        vars.put("quantity", quantity);
        notify(storeId, null, "STOCK_LOW", vars, "store_inventory", null);
    }
}

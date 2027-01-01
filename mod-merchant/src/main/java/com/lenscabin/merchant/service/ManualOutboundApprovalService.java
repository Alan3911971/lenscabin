package com.lenscabin.merchant.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.OutboundOrder;
import com.lenscabin.common.entity.StoreFrameInventory;
import com.lenscabin.common.entity.StoreInventoryLog;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.OutboundOrderRepository;
import com.lenscabin.common.repository.StoreFrameInventoryRepository;
import com.lenscabin.common.repository.StoreInventoryLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 手动出库单审批（2027-01-01，LC-MANUAL-OUTBOUND-APPROVAL-0101，规矩 294）。
 *
 * <p><b>业务背景</b>：商家后台 / App 手动登记的出库单（加工领用、报损、盘亏、调拨、销售出库）
 * 落库时状态为 {@code PENDING}，此前全仓库没有任何一处把它推进到 {@code APPROVED}，
 * 既不扣 {@code lc_store_frame_inventory} 也不写 {@code lc_store_inventory_log}，
 * 形成永远无法闭环的死单。本服务是<b>手动出库单唯一审批扣库存写路径</b>。</p>
 *
 * <p><b>与订单自动出库互斥</b>（{@link AutoOutboundService}）：
 * <ol>
 *   <li>单据层：手动单若带 {@code related_order_no}，审批前检查该单号是否已有其它有效出库单
 *       （含自动出库单），有则拒绝审批，避免同单重复扣减；自动出库单本身直接 APPROVED，不进本服务；</li>
 *   <li>明细层：同店同关联单号已扣过 {@code OUTBOUND} 流水且 remark 含该单号的商品自动跳过；</li>
 *   <li>原子闸门：{@code UPDATE ... WHERE id=? AND status='PENDING'} 影响 0 行即拒绝，
 *       防双击与并发重复审批；整方法事务包裹，任一扣减异常全部回滚。</li>
 * </ol>
 *
 * <p><b>库存口径</b>：与自动出库一致——库存不足照扣为负并如实写流水，账实差由门店盘点纠正。</p>
 */
@Service
public class ManualOutboundApprovalService {

    private static final Logger log = LoggerFactory.getLogger(ManualOutboundApprovalService.class);

    private final OutboundOrderRepository outboundRepo;
    private final StoreFrameInventoryRepository frameInvRepo;
    private final StoreInventoryLogRepository invLogRepo;
    private final MerchantProductRepository productRepo;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public ManualOutboundApprovalService(OutboundOrderRepository outboundRepo,
                                         StoreFrameInventoryRepository frameInvRepo,
                                         StoreInventoryLogRepository invLogRepo,
                                         MerchantProductRepository productRepo,
                                         JdbcTemplate jdbc,
                                         ObjectMapper objectMapper) {
        this.outboundRepo = outboundRepo;
        this.frameInvRepo = frameInvRepo;
        this.invLogRepo = invLogRepo;
        this.productRepo = productRepo;
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    /** 审批结果：ok=false 时 message 为给用户看的拒绝原因。 */
    public static final class Result {
        private final boolean ok;
        private final String message;
        private final int qty;

        private Result(boolean ok, String message, int qty) {
            this.ok = ok;
            this.message = message;
            this.qty = qty;
        }

        public static Result ok(int qty) {
            return new Result(true, qty <= 0
                    ? "已审核出库，无可扣商品明细"
                    : "已审核出库，扣减 " + qty + " 件并写入库存流水", qty);
        }

        public static Result fail(String message) {
            return new Result(false, message, 0);
        }

        public boolean isOk() { return ok; }
        public String getMessage() { return message; }
        public int getQty() { return qty; }
    }

    /**
     * 审核通过并扣减库存；事务包裹，异常回滚且不吞。
     */
    @Transactional(rollbackFor = Exception.class)
    public Result approve(Long id, String operator) {
        if (id == null) return Result.fail("出库单不存在");
        OutboundOrder oo = outboundRepo.findById(id).orElse(null);
        if (oo == null) return Result.fail("出库单不存在");
        if (!"PENDING".equals(oo.getStatus())) {
            return Result.fail("出库单 " + oo.getOrderNo() + " 当前状态不是待审核，未重复出库");
        }
        String who = operator == null || operator.isBlank() ? "系统" : operator.trim();
        String related = oo.getRelatedOrderNo() == null ? "" : oo.getRelatedOrderNo().trim();
        if ("-".equals(related)) related = "";

        // ① 单据层互斥：关联单号已有其它有效出库单（例如订单自动出库）时拒绝
        if (!related.isEmpty()) {
            for (OutboundOrder other : outboundRepo.findByRelatedOrderNo(related)) {
                if (other == null || other.getId() == null || other.getId().equals(oo.getId())) continue;
                String st = other.getStatus();
                if (!"REJECTED".equals(st) && !"CANCELLED".equals(st)) {
                    return Result.fail("关联订单 " + related + " 已有出库单 "
                            + other.getOrderNo() + "，请勿重复审核出库");
                }
            }
        }

        // ② 原子闸门：仅 PENDING→APPROVED，防双击与并发
        int changed = jdbc.update(
                "UPDATE lc_outbound_order SET status='APPROVED', approved_by=?, approved_at=NOW(), updated_at=NOW() "
                        + "WHERE id=? AND status='PENDING'", who, id);
        if (changed <= 0) return Result.fail("出库单已由他人处理，未重复出库");

        // ③ 明细层去重：同店同关联单号已扣过的商品不重复扣
        Set<Long> already = new HashSet<>();
        if (!related.isEmpty()) {
            try {
                List<Long> done = invLogRepo.findOutboundProductIdsByStoreAndOrderNo(oo.getStoreId(), related);
                if (done != null) already.addAll(done);
            } catch (Exception e) {
                log.warn("[手动出库审批] 查询已扣明细失败 orderNo={} related={}", oo.getOrderNo(), related, e);
            }
        }

        Map<Long, Integer> qtyByProduct;
        try {
            qtyByProduct = parseItems(oo.getItemsJson(), already);
        } catch (Exception e) {
            throw new IllegalStateException("解析出库明细失败：" + e.getMessage(), e);
        }
        if (qtyByProduct.isEmpty()) {
            log.info("[手动出库审批] 无可扣明细，仅状态流转 orderNo={} related={}", oo.getOrderNo(), related);
            return Result.ok(0);
        }

        String remark = "手动出库单审批·" + oo.getOrderNo()
                + (related.isEmpty() ? "" : "·关联订单号 " + related);
        int totalQty = 0;
        for (Map.Entry<Long, Integer> e : qtyByProduct.entrySet()) {
            Long productId = e.getKey();
            int qty = e.getValue();
            if (qty <= 0) continue;
            String pname = "商品#" + productId;
            try {
                MerchantProduct p = productRepo.findById(productId).orElse(null);
                if (p != null && p.getName() != null && !p.getName().isBlank()) pname = p.getName();
            } catch (Exception pe) {
                log.warn("[手动出库审批] 读取商品资料失败 productId={}", productId, pe);
            }
            StoreFrameInventory inv = frameInvRepo.findByStoreIdAndFrameId(oo.getStoreId(), productId).orElse(null);
            int before = inv == null || inv.getQuantity() == null ? 0 : inv.getQuantity();
            int after = before - qty;
            if (inv == null) {
                inv = new StoreFrameInventory();
                inv.setStoreId(oo.getStoreId());
                inv.setFrameId(productId);
                inv.setFrameName(pname);
            }
            inv.setQuantity(after);
            frameInvRepo.save(inv);

            StoreInventoryLog lg = new StoreInventoryLog();
            lg.setStoreId(oo.getStoreId());
            lg.setFrameId(productId);
            lg.setFrameName(pname);
            lg.setOperationType("OUTBOUND");
            lg.setQuantity(-qty);
            lg.setBeforeQuantity(before);
            lg.setAfterQuantity(after);
            lg.setOperator(who);
            lg.setRemark(remark);
            invLogRepo.save(lg);
            totalQty += qty;
        }
        log.info("[手动出库审批] 成功 orderNo={} related={} items={} qty={}",
                oo.getOrderNo(), related, qtyByProduct.size(), totalQty);
        return Result.ok(totalQty);
    }

    /** 驳回待审核出库单：仅状态流转，不碰库存。 */
    public Result reject(Long id, String operator) {
        if (id == null) return Result.fail("出库单不存在");
        String who = operator == null || operator.isBlank() ? "系统" : operator.trim();
        int changed = jdbc.update(
                "UPDATE lc_outbound_order SET status='REJECTED', approved_by=?, approved_at=NOW(), updated_at=NOW() "
                        + "WHERE id=? AND status='PENDING'", who, id);
        if (changed <= 0) return Result.fail("出库单不存在或不是待审核状态");
        return Result.ok(0);
    }

    /** 解析 itemsJson，兼容 PC 建单（productId/qty/name）与 App 建单（id/qty/name）。 */
    private Map<Long, Integer> parseItems(String itemsJson, Set<Long> already) throws Exception {
        Map<Long, Integer> map = new LinkedHashMap<>();
        if (itemsJson == null || itemsJson.isBlank()) return map;
        List<Map<String, Object>> raw = objectMapper.readValue(itemsJson,
                objectMapper.getTypeFactory().constructCollectionType(List.class, Map.class));
        if (raw == null) return map;
        for (Map<String, Object> r : raw) {
            if (r == null) continue;
            Object idObj = r.get("productId") != null ? r.get("productId") : r.get("id");
            Object qtyObj = r.get("qty") != null ? r.get("qty") : r.get("quantity");
            if (idObj == null || qtyObj == null) continue;
            Long pid;
            int qty;
            try {
                pid = Long.valueOf(idObj.toString());
                qty = Integer.parseInt(qtyObj.toString());
            } catch (NumberFormatException e) {
                continue;
            }
            if (pid <= 0 || qty <= 0 || already.contains(pid)) continue;
            map.merge(pid, qty, Integer::sum);
        }
        return map;
    }
}

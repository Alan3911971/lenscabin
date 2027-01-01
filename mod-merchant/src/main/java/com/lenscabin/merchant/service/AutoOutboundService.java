package com.lenscabin.merchant.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.OrderItem;
import com.lenscabin.common.entity.OutboundOrder;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreFrameInventory;
import com.lenscabin.common.entity.StoreInventoryLog;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.OrderItemRepository;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.OutboundOrderRepository;
import com.lenscabin.common.repository.StoreFrameInventoryRepository;
import com.lenscabin.common.repository.StoreInventoryLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 订单自动出库（2027-01-01，LC-AUTO-OUTBOUND-0101，规矩 293）。
 *
 * <p><b>业务口径</b>（用户确认）：发货成功自动出库、手动开单成功自动出库、提货成功自动出库；
 * 按订单号幂等，一张单只出一次库，明细只取订单明细里已关联的真实商品 ID
 * （{@code lc_order_item.frame_id / lens_id} → {@code lc_merchant_product.id}），
 * 纯文字镜架/镜片没有商品 ID 的不臆造、不扣库存。</p>
 *
 * <p><b>两层幂等闸门</b>：
 * <ol>
 *   <li>单据层：{@code lc_outbound_order.related_order_no = 配镜单号} 且状态非
 *       REJECTED/CANCELLED 时，整单跳过（生产另有唯一索引 uk_lc_oo_related_order_no 兜底）；</li>
 *   <li>明细层：AI 开单的自定义商品在开单时已先扣过仓（流水 remark 含订单号），
 *       发货/提货兜底时按 {@code lc_store_inventory_log} 同店同单号 OUTBOUND 流水
 *       排除已扣商品，避免二次扣减。</li>
 * </ol>
 *
 * <p><b>异常隔离</b>：出库是库存账目动作，绝不阻塞开单/发货/提货；库存不足照扣为负
 * 并如实记流水（与 {@code MerchantAppAiController.outboundStoreStock} 同口径，
 * 货已给顾客，账实差由门店盘点纠正），其它异常只记 warn。</p>
 */
@Service
public class AutoOutboundService {

    private static final Logger log = LoggerFactory.getLogger(AutoOutboundService.class);

    private final OrderItemRepository itemRepo;
    private final OrderRepository siteOrderRepo;
    private final OutboundOrderRepository outboundRepo;
    private final StoreFrameInventoryRepository frameInvRepo;
    private final StoreInventoryLogRepository invLogRepo;
    private final MerchantProductRepository productRepo;
    private final ObjectMapper objectMapper;

    public AutoOutboundService(OrderItemRepository itemRepo,
                               OrderRepository siteOrderRepo,
                               OutboundOrderRepository outboundRepo,
                               StoreFrameInventoryRepository frameInvRepo,
                               StoreInventoryLogRepository invLogRepo,
                               MerchantProductRepository productRepo,
                               ObjectMapper objectMapper) {
        this.itemRepo = itemRepo;
        this.siteOrderRepo = siteOrderRepo;
        this.outboundRepo = outboundRepo;
        this.frameInvRepo = frameInvRepo;
        this.invLogRepo = invLogRepo;
        this.productRepo = productRepo;
        this.objectMapper = objectMapper;
    }

    /**
     * 按订单自动出库；返回 true 表示本次真实产生了出库单与库存扣减。
     *
     * @param order    配镜订单
     * @param trigger  触发动作：手动开单 / 发货成功 / 提货成功
     * @param operator 操作员，可空（空则写"系统"）
     */
    public boolean outbound(SpectacleOrder order, String trigger, String operator) {
        if (order == null || order.getId() == null || order.getOrderNo() == null
                || order.getOrderNo().isBlank() || order.getStoreId() == null) {
            return false;
        }
        String orderNo = order.getOrderNo().trim();
        Long storeId = order.getStoreId();
        String act = trigger == null || trigger.isBlank() ? "自动出库" : trigger;
        String who = operator == null || operator.isBlank() ? "系统" : operator.trim();
        try {
            // ① 单据层幂等：同订单号已有有效出库单即跳过
            for (OutboundOrder old : outboundRepo.findByRelatedOrderNo(orderNo)) {
                if (old == null) continue;
                String st = old.getStatus();
                if (!"REJECTED".equals(st) && !"CANCELLED".equals(st)) {
                    return false;
                }
            }

            // ② 明细层去重：同店同单号已扣过的商品（AI 自定义商品先扣场景）不再扣
            Set<Long> already = new HashSet<>();
            try {
                List<Long> doneIds = invLogRepo.findOutboundProductIdsByStoreAndOrderNo(storeId, orderNo);
                if (doneIds != null) already.addAll(doneIds);
            } catch (Exception e) {
                log.warn("[自动出库] 查询已出库明细失败 orderNo={}", orderNo, e);
            }

            // ③ 汇总真实商品 ID → 数量
            Map<Long, Integer> qtyByProduct = collectRealProductQty(order, already);
            if (qtyByProduct.isEmpty()) return false;

            List<Map<String, Object>> outItems = new ArrayList<>();
            int totalQty = 0;
            BigDecimal totalAmount = BigDecimal.ZERO;

            for (Map.Entry<Long, Integer> e : qtyByProduct.entrySet()) {
                Long productId = e.getKey();
                int qty = e.getValue();
                if (qty <= 0) continue;
                String pname = "商品" + productId;
                BigDecimal unitCost = BigDecimal.ZERO;
                try {
                    java.util.Optional<com.lenscabin.common.entity.MerchantProduct> opt = productRepo.findById(productId);
                    if (opt.isPresent()) {
                        com.lenscabin.common.entity.MerchantProduct p = opt.get();
                        if (p.getName() != null && !p.getName().isBlank()) pname = p.getName();
                        unitCost = p.getCostPrice() != null ? p.getCostPrice()
                                : (p.getSupplyPrice() != null ? p.getSupplyPrice() : BigDecimal.ZERO);
                    }
                } catch (Exception pe) {
                    log.warn("[自动出库] 读取商品资料失败 productId={}", productId, pe);
                }

                StoreFrameInventory inv = frameInvRepo.findByStoreIdAndFrameId(storeId, productId).orElse(null);
                int before = inv == null || inv.getQuantity() == null ? 0 : inv.getQuantity();
                int after = before - qty;
                if (inv == null) {
                    inv = new StoreFrameInventory();
                    inv.setStoreId(storeId);
                    inv.setFrameId(productId);
                    inv.setFrameName(pname);
                }
                inv.setQuantity(after);
                frameInvRepo.save(inv);

                String remark = "自动出库·" + act + "·订单号 " + orderNo;
                StoreInventoryLog lg = new StoreInventoryLog();
                lg.setStoreId(storeId);
                lg.setFrameId(productId);
                lg.setFrameName(pname);
                lg.setOperationType("OUTBOUND");
                lg.setQuantity(-qty);
                lg.setBeforeQuantity(before);
                lg.setAfterQuantity(after);
                lg.setOperator(who);
                lg.setRemark(remark);
                invLogRepo.save(lg);

                Map<String, Object> row = new LinkedHashMap<>();
                row.put("productId", productId);
                row.put("name", pname);
                row.put("qty", qty);
                row.put("unitPrice", unitCost);
                outItems.add(row);
                totalQty += qty;
                totalAmount = totalAmount.add(unitCost.multiply(BigDecimal.valueOf(qty)));
            }
            if (outItems.isEmpty()) return false;

            OutboundOrder oo = new OutboundOrder();
            oo.setOrderNo("CK" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                    + String.format("%04d", ThreadLocalRandom.current().nextInt(10000)));
            oo.setStoreId(storeId);
            oo.setOrderId(order.getId());
            oo.setRelatedOrderNo(orderNo);
            oo.setOutboundType("SALE");
            oo.setStatus("APPROVED");
            oo.setTotalQty(totalQty);
            oo.setTotalAmount(totalAmount);
            oo.setItemsJson(objectMapper.writeValueAsString(outItems));
            oo.setRemark("自动出库·" + act + "·订单号 " + orderNo);
            oo.setCreatedBy(who);
            oo.setApprovedBy(who);
            oo.setApprovedAt(LocalDateTime.now());
            oo.setCreatedAt(LocalDateTime.now());
            outboundRepo.save(oo);

            log.info("[自动出库] 成功 orderNo={} trigger={} items={} qty={}", orderNo, act, outItems.size(), totalQty);
            return true;
        } catch (Exception ex) {
            // 绝不阻塞开单 / 发货 / 提货主流程
            log.warn("[自动出库] 失败但不阻塞主流程 orderNo={} trigger={}", orderNo, act, ex);
            return false;
        }
    }

    /**
     * 明细外键兼容两条既有链路（与 MerchantAppReadController.itemsOf 同口径）：
     * 手动开单（App）挂 lc_spectacle_order.id，后台手动开单与 AI 开单挂同号 lc_order.id。
     *
     * <p><b>同号异表 ID 冲突防护（2027-01-01，坑 2027-01-01-15）</b>：生产实测 73 条
     * {@code lc_spectacle_order.id = lc_order.id} 但单号不同。因此先取同号
     * {@code lc_order.id} 的明细；回退 {@code lc_spectacle_order.id} 前必须确认该数字 ID
     * 未被另一张不同单号的 {@code lc_order} 占用，否则宁可不扣也不误扣别的单据明细。</p>
     */
    private List<OrderItem> itemsOf(SpectacleOrder o) {
        Order site = null;
        if (o.getOrderNo() != null && !o.getOrderNo().isBlank()) {
            site = siteOrderRepo.findByOrderNo(o.getOrderNo()).orElse(null);
        }
        // ① 同号前台订单明细优先（后台手动开单 / AI 开单口径）
        if (site != null && site.getId() != null) {
            List<OrderItem> siteRows = itemRepo.findByOrderId(site.getId());
            if (siteRows != null && !siteRows.isEmpty()) return siteRows;
        }
        // ② 回退 lc_spectacle_order.id：若被不同单号的 lc_order 占用则跳过，防张冠李戴
        if (o.getId() != null) {
            Order collision = siteOrderRepo.findById(o.getId()).orElse(null);
            if (collision != null && collision.getOrderNo() != null
                    && o.getOrderNo() != null && !collision.getOrderNo().equals(o.getOrderNo())) {
                log.warn("[自动出库] 跳过同号异表ID冲突 orderNo={} spectacleId={} occupiedBy={}",
                        o.getOrderNo(), o.getId(), collision.getOrderNo());
                return Collections.emptyList();
            }
            List<OrderItem> rows = itemRepo.findByOrderId(o.getId());
            if (rows != null && !rows.isEmpty()) return rows;
        }
        return Collections.emptyList();
    }

    private Map<Long, Integer> collectRealProductQty(SpectacleOrder o, Set<Long> already) {
        Map<Long, Integer> map = new LinkedHashMap<>();
        for (OrderItem it : itemsOf(o)) {
            if (it == null) continue;
            int qty = it.getQuantity() == null || it.getQuantity() <= 0 ? 1 : it.getQuantity();
            Long fid = it.getFrameId();
            Long lid = it.getLensId();
            if (fid != null) addReal(map, fid, qty, already);
            if (lid != null && !lid.equals(fid)) addReal(map, lid, qty, already);
        }
        return map;
    }

    private void addReal(Map<Long, Integer> map, Long productId, int qty, Set<Long> already) {
        if (productId == null || already.contains(productId)) return;
        try {
            if (!productRepo.existsById(productId)) return;
        } catch (Exception e) {
            return;
        }
        map.merge(productId, qty, Integer::sum);
    }
}

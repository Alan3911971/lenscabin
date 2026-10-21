package com.lenscabin.merchant.service;

import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * 订单写操作服务（2026-10-21 新建，P0 订单域重构第一期）
 *
 * <p><b>为什么抽出来</b>：订单的「改状态/发货/改验光信息/删除/批量推进」写逻辑原来直接写在
 * {@code MerchantOrderController} 里，Controller 直接操作 {@code SpectacleOrderRepository}。
 * 抽成 service 后：① 写逻辑 + 事务边界统一收敛；② 别的入口（App / 未来的其他模块）复用同一套
 * 状态流转规则，避免「状态时间戳」逻辑在多处漂移。
 *
 * <p><b>逻辑完全照抄原 Controller</b>（一个字符都没改），仅把 {@code orderRepo.save/delete}
 * 与状态时间戳规则集中到这里，Controller 只保留参数绑定 + 视图/重定向返回。
 *
 * <p>状态时间戳规则（原 updateOrderStatus / batchUpdateStatus 中重复的部分，此处合一）：
 * <ul>
 *   <li>PRODUCING：若 submittedAt 为空则记为当前时间</li>
 *   <li>SHIPPED：若 submittedAt 为空则记为当前时间</li>
 *   <li>ARRIVED：记为 arrivedAt 当前时间</li>
 *   <li>PICKED_UP：记为 pickedUpAt 当前时间</li>
 * </ul>
 */
@Service
public class OrderService {

    private final SpectacleOrderRepository orderRepo;

    public OrderService(SpectacleOrderRepository orderRepo) {
        this.orderRepo = orderRepo;
    }

    /**
     * 更新单个订单状态（含状态时间戳自动回填）。
     * 返回 true=找到并更新，false=订单不存在。
     */
    @Transactional
    public boolean updateStatus(Long id, String status) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o == null) {
            return false;
        }
        o.setStatus(status);
        applyStatusTimestamp(o, status);
        orderRepo.save(o);
        return true;
    }

    /**
     * 发货：填写快递公司 + 快递单号，状态置 SHIPPED。
     * shipRemark 参数保留（原代码接收但未使用，保持一致）。
     * 返回 true=成功，false=订单不存在。
     */
    @Transactional
    public boolean ship(Long id, String expressCompany, String expressNo, String shipRemark) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o == null) {
            return false;
        }
        o.setExpressCompany(expressCompany);
        o.setExpressNo(expressNo);
        o.setStatus("SHIPPED");
        if (o.getArrivedAt() == null) {
            o.setArrivedAt(LocalDateTime.now());
        }
        orderRepo.save(o);
        return true;
    }

    /**
     * 更新订单验光信息（镜片规格、品牌、左右眼验光数据）。
     * 返回 true=成功，false=订单不存在。
     */
    @Transactional
    public boolean updateInfo(Long id,
                              BigDecimal leftSph, BigDecimal leftCyl, Integer leftAxis, BigDecimal leftPd,
                              BigDecimal rightSph, BigDecimal rightCyl, Integer rightAxis, BigDecimal rightPd,
                              String lensSpecs, String lensBrand) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o == null) {
            return false;
        }
        if (leftSph != null) o.setLeftSph(leftSph);
        if (leftCyl != null) o.setLeftCyl(leftCyl);
        if (leftAxis != null) o.setLeftAxis(leftAxis);
        if (leftPd != null) o.setLeftPd(leftPd);
        if (rightSph != null) o.setRightSph(rightSph);
        if (rightCyl != null) o.setRightCyl(rightCyl);
        if (rightAxis != null) o.setRightAxis(rightAxis);
        if (rightPd != null) o.setRightPd(rightPd);
        if (lensSpecs != null) o.setLensSpecs(lensSpecs);
        if (lensBrand != null) o.setLensBrand(lensBrand);
        orderRepo.save(o);
        return true;
    }

    /**
     * 批量更新订单状态（生产看板选中多单统一推进）。
     * 返回实际更新的订单数。
     */
    @Transactional
    public int batchUpdateStatus(List<Long> orderIds, String status) {
        int count = 0;
        for (Long id : orderIds) {
            SpectacleOrder o = orderRepo.findById(id).orElse(null);
            if (o != null) {
                o.setStatus(status);
                applyStatusTimestamp(o, status);
                orderRepo.save(o);
                count++;
            }
        }
        return count;
    }

    /**
     * 删除订单（只能删除未收费的订单）。
     * 返回结果码：DELETED=已删除，NOT_FOUND=不存在，PAID=已收费不可删。
     */
    @Transactional
    public String deleteOrder(Long id) {
        Optional<SpectacleOrder> opt = orderRepo.findById(id);
        if (opt.isEmpty()) {
            return "NOT_FOUND";
        }
        SpectacleOrder order = opt.get();
        String status = order.getStatus();
        if ("PAID".equals(status) || "PENDING_PROCESS".equals(status) ||
            "PROCESSING".equals(status) || "PENDING_DELIVERY".equals(status) ||
            "COMPLETED".equals(status)) {
            return "PAID";
        }
        orderRepo.delete(order);
        return "DELETED";
    }

    /** 状态时间戳回填（原 updateOrderStatus / batchUpdateStatus 重复逻辑合一） */
    private void applyStatusTimestamp(SpectacleOrder o, String status) {
        if ("PRODUCING".equals(status) && o.getSubmittedAt() == null) {
            o.setSubmittedAt(LocalDateTime.now());
        } else if ("SHIPPED".equals(status) && o.getSubmittedAt() == null) {
            o.setSubmittedAt(LocalDateTime.now());
        } else if ("ARRIVED".equals(status)) {
            o.setArrivedAt(LocalDateTime.now());
        } else if ("PICKED_UP".equals(status)) {
            o.setPickedUpAt(LocalDateTime.now());
        }
    }
}

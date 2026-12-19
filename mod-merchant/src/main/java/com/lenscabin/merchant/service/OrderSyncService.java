package com.lenscabin.merchant.service;

import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.OrderItem;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.OrderItemRepository;
import com.lenscabin.common.repository.OrderRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 订单双向同步服务
 * 后台手动下单 → 同步到前台 lc_order，使顾客在"我的订单"中可见，类型标记为线下
 */
@Service
public class OrderSyncService {

    private final OrderRepository orderRepo;
    private final OrderItemRepository orderItemRepo;

    public OrderSyncService(OrderRepository orderRepo, OrderItemRepository orderItemRepo) {
        this.orderRepo = orderRepo;
        this.orderItemRepo = orderItemRepo;
    }

    /**
     * 将后台订单同步到前台订单表
     * @param so 后台订单（已保存）
     * @param items 商品明细列表（可选，包含id/name/image/qty/price）
     */
    public void syncToSiteOrder(SpectacleOrder so, List<Map<String, Object>> items) {
        try {
            // 检查是否已同步
            if (orderRepo.findByOrderNo(so.getOrderNo()).isPresent()) {
                System.out.println("[OrderSync] 订单已存在，跳过同步: " + so.getOrderNo());
                return;
            }

            Order siteOrder = new Order();
            siteOrder.setOrderNo(so.getOrderNo());
            siteOrder.setSiteId(so.getStoreId() != null ? so.getStoreId() : 1L);
            siteOrder.setUserId(so.getMemberId() != null ? so.getMemberId() : 0L);
            siteOrder.setPhone(so.getConsumerPhone());
            siteOrder.setTotalAmount(so.getTotalAmount() != null ? so.getTotalAmount() : BigDecimal.ZERO);
            siteOrder.setStatus(so.getStatus());
            siteOrder.setShippingAddress(so.getReceiverAddress() != null ? so.getReceiverAddress() : so.getShippingAddress());
            siteOrder.setFulfillmentType("offline");
            siteOrder.setProcessingStatus(so.getProcessingStatus() != null ? so.getProcessingStatus() : "PENDING");
            siteOrder.setPayTime(so.getPayTime());
            siteOrder.setCreatedAt(so.getCreatedAt() != null ? so.getCreatedAt() : LocalDateTime.now());
            siteOrder.setUpdatedAt(LocalDateTime.now());

            // 验光信息
            if (so.getRightSph() != null) siteOrder.setRSph(so.getRightSph().toString());
            if (so.getRightCyl() != null) siteOrder.setRCyl(so.getRightCyl().toString());
            if (so.getRightAxis() != null) siteOrder.setRAxis(so.getRightAxis().toString());
            if (so.getLeftSph() != null) siteOrder.setLSph(so.getLeftSph().toString());
            if (so.getLeftCyl() != null) siteOrder.setLCyl(so.getLeftCyl().toString());
            if (so.getLeftAxis() != null) siteOrder.setLAxis(so.getLeftAxis().toString());
            if (so.getLeftPd() != null) siteOrder.setPd(so.getLeftPd().toString());

            Order saved = orderRepo.save(siteOrder);

            // 同步明细
            if (items != null && !items.isEmpty()) {
                for (Map<String, Object> item : items) {
                    try {
                        OrderItem oi = new OrderItem();
                        oi.setOrderId(saved.getId());
                        oi.setItemType("FRAME");
                        if (item.get("id") != null) oi.setFrameId(Long.valueOf(item.get("id").toString()));
                        oi.setFrameName(item.get("name") != null ? item.get("name").toString() : "眼镜");
                        oi.setFrameImage(item.get("image") != null ? item.get("image").toString() : null);
                        int qty = item.get("qty") != null ? Integer.parseInt(item.get("qty").toString()) : 1;
                        oi.setQuantity(qty);
                        BigDecimal price = item.get("price") != null ? new BigDecimal(item.get("price").toString()) : BigDecimal.ZERO;
                        oi.setPrice(price);
                        oi.setSubtotal(price.multiply(BigDecimal.valueOf(qty)));
                        orderItemRepo.save(oi);
                    } catch (Exception e) {
                        System.out.println("[OrderSync] 明细同步失败: " + e.getMessage());
                    }
                }
            } else if (so.getFrameName() != null && !so.getFrameName().isEmpty()) {
                // 没有明细列表时，用镜框信息创建一条
                OrderItem oi = new OrderItem();
                oi.setOrderId(saved.getId());
                oi.setItemType("FRAME");
                oi.setFrameId(so.getFrameId());
                oi.setFrameName(so.getFrameName());
                oi.setQuantity(1);
                oi.setPrice(so.getFramePrice() != null ? so.getFramePrice() : BigDecimal.ZERO);
                oi.setSubtotal(so.getFramePrice() != null ? so.getFramePrice() : BigDecimal.ZERO);
                orderItemRepo.save(oi);
            }

            System.out.println("[OrderSync] 后台订单同步到前台成功: " + so.getOrderNo());
        } catch (Exception e) {
            System.out.println("[OrderSync] 同步失败: " + e.getMessage());
            e.printStackTrace();
        }
    }
}

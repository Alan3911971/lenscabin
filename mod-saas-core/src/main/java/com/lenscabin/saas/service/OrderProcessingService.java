package com.lenscabin.saas.service;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.*;
@Service
public class OrderProcessingService {
    private final SpectacleOrderRepository orderRepo;
    private final StoreFrameInventoryRepository invRepo;
    private final StoreStockService stockService;
    public OrderProcessingService(SpectacleOrderRepository orderRepo, StoreFrameInventoryRepository invRepo,
                                  StoreStockService stockService){
        this.orderRepo=orderRepo; this.invRepo=invRepo; this.stockService=stockService;
    }

    /** 支付完成后自动流转到待加工 */
    @Transactional
    public void onPaymentSuccess(Long orderId, String processMode){
        SpectacleOrder o=orderRepo.findById(orderId).orElseThrow();
        o.setStatus("PAID");
        o.setProcessMode(processMode!=null?processMode:"STORE_MADE");
        o.setPayTime(LocalDateTime.now());
        orderRepo.save(o);
    }

    /** 门店自制：领料 → 加工占用库存 */
    @Transactional
    public void startProcessing(Long orderId){
        SpectacleOrder o=orderRepo.findById(orderId).orElseThrow();
        if(!"PAID".equals(o.getStatus())) throw new IllegalStateException("order not paid");
        o.setStatus("PROCESSING");
        orderRepo.save(o);
        // 扣减门店镜框库存(领料)
        if(o.getFrameId()!=null){
            invRepo.findByStoreIdAndFrameId(o.getStoreId(), o.getFrameId()).ifPresent(inv->{
                inv.setQuantity(Math.max(0, inv.getQuantity()-1));
                invRepo.save(inv);
            });
        }
    }

    /** 门店加工完成 → 待履约 */
    @Transactional
    public void completeProcessing(Long orderId){
        SpectacleOrder o=orderRepo.findById(orderId).orElseThrow();
        if(!"PROCESSING".equals(o.getStatus())) throw new IllegalStateException("not processing");
        o.setStatus("PENDING_DELIVERY");
        orderRepo.save(o);
    }

    /** 选择履约方式 */
    @Transactional
    public void setDeliveryMode(Long orderId, String mode, String expressCompany, String expressNo,
                                 String receiverName, String receiverPhone, String receiverAddress){
        SpectacleOrder o=orderRepo.findById(orderId).orElseThrow();
        o.setDeliveryMode(mode);
        if("EXPRESS".equals(mode)){
            o.setExpressCompany(expressCompany);
            o.setExpressNo(expressNo);
            o.setReceiverName(receiverName);
            o.setReceiverPhone(receiverPhone);
            o.setReceiverAddress(receiverAddress);
        }
        orderRepo.save(o);
    }

    /** 完成订单(自提确认或快递签收) */
    @Transactional
    public void completeOrder(Long orderId){
        SpectacleOrder o=orderRepo.findById(orderId).orElseThrow();
        o.setStatus("COMPLETED");
        orderRepo.save(o);
        // 发货/交付时自动扣减镜架+镜片库存 (PH1-12)
        stockService.deductForOrder(o);
    }

    /** 批量报单到商家 ERP(门店→商家后台) */
    public List<SpectacleOrder> getOrdersForFactory(Long storeId){
        return orderRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "PAID");
    }

    /** 统计各状态订单数 */
    public Map<String,Long> getStatusCounts(Long storeId){
        Map<String,Long> m=new HashMap<>();
        for(String s: Arrays.asList("PAID","PENDING_PROCESS","PROCESSING","PENDING_DELIVERY","COMPLETED","REFUNDED")){
            m.put(s, orderRepo.countByStoreIdAndStatus(storeId, s));
        }
        return m;
    }
}
package com.lenscabin.saas.service;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal; import java.math.RoundingMode;
import java.time.LocalDateTime; import java.util.*;
@Service
public class FinanceService {
    private final SpectacleOrderRepository orderRepo; private final CommissionRepository commissionRepo;
    private final SettlementRepository settlementRepo; private final WithdrawalRepository withdrawalRepo;
    private final StoreStaffRepository staffRepo;
    public FinanceService(SpectacleOrderRepository orderRepo, CommissionRepository commissionRepo,
                          SettlementRepository settlementRepo, WithdrawalRepository withdrawalRepo,
                          StoreStaffRepository staffRepo){
        this.orderRepo=orderRepo;this.commissionRepo=commissionRepo;
        this.settlementRepo=settlementRepo;this.withdrawalRepo=withdrawalRepo;this.staffRepo=staffRepo;
    }
    public Map<String,Object> getFinanceOverview(Long storeId){
        Map<String,Object> m=new HashMap<>();
        List<SpectacleOrder> orders=orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        Set<String> voidStatus=mkSet("CANCELLED","REFUNDED");
        Set<String> paidStatus=mkSet("PAID","PENDING_PROCESS","PROCESSING","PENDING_DELIVERY","SHIPPED","ARRIVED","PICKED_UP","COMPLETED");
        BigDecimal revenue=orders.stream().filter(o->!voidStatus.contains(o.getStatus()))
                .map(o->o.getTotalAmount()!=null?o.getTotalAmount():BigDecimal.ZERO).reduce(BigDecimal.ZERO,BigDecimal::add);
        BigDecimal paidRevenue=orders.stream().filter(o->paidStatus.contains(o.getStatus()))
                .map(o->o.getActualPayAmount()!=null?o.getActualPayAmount():(o.getTotalAmount()!=null?o.getTotalAmount():BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO,BigDecimal::add);
        m.put("totalRevenue",revenue); m.put("paidRevenue",paidRevenue); m.put("totalOrders",orders.size());
        m.put("pendingSettlements",settlementRepo.findByStoreIdOrderByCreatedAtDesc(storeId).stream().filter(s->"PENDING".equals(s.getStatus())).count());
        m.put("pendingWithdrawals",withdrawalRepo.findByStoreIdOrderByCreatedAtDesc(storeId).stream().filter(w->"PENDING".equals(w.getStatus())).count());
        return m;
    }
    private static Set<String> mkSet(String... v){ Set<String> s=new HashSet<>(); Collections.addAll(s,v); return s; }
    @Transactional
    public void calculateCommission(Long storeId, String period){
        List<SpectacleOrder> orders=orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        Map<Long,BigDecimal> guideSales=new HashMap<>();
        for(SpectacleOrder o:orders){
            if(o.getGuideId()!=null&&(o.getPayTime()!=null)){
                guideSales.merge(o.getGuideId(),o.getActualPayAmount()!=null?o.getActualPayAmount():BigDecimal.ZERO,BigDecimal::add);
            }
        }
        for(Map.Entry<Long,BigDecimal> e:guideSales.entrySet()){
            Commission c=new Commission();c.setStoreId(storeId);c.setGuideId(e.getKey());
            c.setOrderAmount(e.getValue());c.setCommissionRate(BigDecimal.valueOf(0.05));
            c.setCommissionAmount(e.getValue().multiply(BigDecimal.valueOf(0.05)).setScale(2,RoundingMode.HALF_UP));
            c.setPeriod(period);commissionRepo.save(c);
        }
    }
    @Transactional
    public void approveWithdrawal(Long withdrawalId){
        withdrawalRepo.findById(withdrawalId).ifPresent(w->{w.setStatus("APPROVED");withdrawalRepo.save(w);});
    }
}
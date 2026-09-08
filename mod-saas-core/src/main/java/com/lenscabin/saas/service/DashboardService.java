package com.lenscabin.saas.service;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;
@Service
public class DashboardService {
    private final FactoryRepository factoryRepo; private final StoreRepository storeRepo;
    private final SpectacleOrderRepository orderRepo; private final StoreMemberRepository memberRepo;
    private final ProductRepository productRepo; private final StorePromotionRepository promoRepo;
    private final QuotaConsumptionRepository quotaRepo; private final TryonRecordRepository tryonRepo;
    public DashboardService(FactoryRepository factoryRepo, StoreRepository storeRepo,
                            SpectacleOrderRepository orderRepo, StoreMemberRepository memberRepo,
                            ProductRepository productRepo, StorePromotionRepository promoRepo,
                            QuotaConsumptionRepository quotaRepo, TryonRecordRepository tryonRepo){
        this.factoryRepo=factoryRepo;this.storeRepo=storeRepo;this.orderRepo=orderRepo;
        this.memberRepo=memberRepo;this.productRepo=productRepo;this.promoRepo=promoRepo;
        this.quotaRepo=quotaRepo;this.tryonRepo=tryonRepo;
    }
    public Map<String,Object> getOverview(){
        Map<String,Object> m=new HashMap<>();
        m.put("totalFactories",factoryRepo.count());
        m.put("totalStores",storeRepo.count());
        m.put("totalOrders",orderRepo.count());
        BigDecimal totalRevenue=BigDecimal.ZERO;
        for(SpectacleOrder o:orderRepo.findAll()){
            if(o.getTotalAmount()!=null)totalRevenue=totalRevenue.add(o.getTotalAmount());
        }
        m.put("totalRevenue",totalRevenue);
        m.put("totalMembers",memberRepo.count());
        m.put("totalProducts",productRepo.count());
        m.put("totalTryons",tryonRepo.count());
        BigDecimal avgOrder=BigDecimal.ZERO;
        if(orderRepo.count()>0)avgOrder=totalRevenue.divide(BigDecimal.valueOf(orderRepo.count()),2,RoundingMode.HALF_UP);
        m.put("avgOrderValue",avgOrder);
        // 月度订单趋势(近6月)
        List<Map<String,Object>> monthData=new ArrayList<>();
        LocalDateTime now=LocalDateTime.now();
        for(int i=5;i>=0;i--){
            LocalDateTime start=now.minusMonths(i).withDayOfMonth(1).withHour(0).withMinute(0);
            LocalDateTime end=start.plusMonths(1);
            long count=orderRepo.findAll().stream()
                .filter(o->o.getCreatedAt()!=null&&!o.getCreatedAt().isBefore(start)&&o.getCreatedAt().isBefore(end))
                .count();
            Map<String,Object> md=new HashMap<>();
            md.put("month",start.getMonthValue()+"月");
            md.put("count",count);
            monthData.add(md);
        }
        m.put("monthTrend",monthData);
        return m;
    }
}
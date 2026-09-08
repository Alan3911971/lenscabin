package com.lenscabin.saas.service;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
@Service
public class OrderStatisticsService {
    private final SpectacleOrderRepository orderRepo;
    public OrderStatisticsService(SpectacleOrderRepository orderRepo){this.orderRepo=orderRepo;}
    
    public Map<String,Object> getStatistics(Long storeId){
        Map<String,Object> m=new HashMap<>();
        List<SpectacleOrder> all=orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        m.put("totalOrders",all.size());
        BigDecimal totalRevenue=all.stream().map(o->o.getTotalAmount()!=null?o.getTotalAmount():BigDecimal.ZERO).reduce(BigDecimal.ZERO,BigDecimal::add);
        m.put("totalRevenue",totalRevenue);
        m.put("avgOrderValue",all.isEmpty()?BigDecimal.ZERO:totalRevenue.divide(BigDecimal.valueOf(all.size()),2,RoundingMode.HALF_UP));
        // 按类型统计
        Map<String,Long> byType=new HashMap<>();
        byType.put("GOODS",all.stream().filter(o->"GOODS".equals(o.getOrderType())||o.getOrderType()==null).count());
        byType.put("GROUP_BUY",all.stream().filter(o->"GROUP_BUY".equals(o.getOrderType())).count());
        byType.put("FLASH_SALE",all.stream().filter(o->"FLASH_SALE".equals(o.getOrderType())).count());
        byType.put("FISSION",all.stream().filter(o->"FISSION".equals(o.getOrderType())).count());
        m.put("byType",byType);
        // 按渠道统计
        Map<String,Long> byChannel=new HashMap<>();
        byChannel.put("STORE",all.stream().filter(o->"STORE".equals(o.getChannelType())||o.getChannelType()==null).count());
        byChannel.put("ONLINE",all.stream().filter(o->"ONLINE".equals(o.getChannelType())).count());
        byChannel.put("THIRD_PARTY",all.stream().filter(o->"THIRD_PARTY".equals(o.getChannelType())).count());
        m.put("byChannel",byChannel);
        // 按来源统计
        Map<String,Long> bySource=new HashMap<>();
        bySource.put("TRYON_CONVERT",all.stream().filter(o->"TRYON_CONVERT".equals(o.getOrderSource())).count());
        bySource.put("WALK_IN",all.stream().filter(o->"WALK_IN".equals(o.getOrderSource())||o.getOrderSource()==null).count());
        bySource.put("ONLINE",all.stream().filter(o->"ONLINE".equals(o.getOrderSource())).count());
        m.put("bySource",bySource);
        return m;
    }
}
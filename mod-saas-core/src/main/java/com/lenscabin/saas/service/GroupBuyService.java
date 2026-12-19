package com.lenscabin.saas.service;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
@Service
public class GroupBuyService {
    private final GroupBuyRepository groupRepo; private final GroupBuyOrderRepository orderRepo;
    public GroupBuyService(GroupBuyRepository groupRepo, GroupBuyOrderRepository orderRepo){this.groupRepo=groupRepo;this.orderRepo=orderRepo;}
    @Transactional
    public GroupBuyOrder joinGroup(Long groupBuyId, Long orderId, Long memberId, Long storeId, String existingGroupId){
        GroupBuy gb=groupRepo.findById(groupBuyId).orElse(null);
        if(gb==null||!"ACTIVE".equals(gb.getStatus())) throw new IllegalArgumentException("inactive");
        String groupId=existingGroupId!=null?existingGroupId:UUID.randomUUID().toString().substring(0,8);
        List<GroupBuyOrder> members=orderRepo.findByGroupId(groupId);
        if(members.size()>=gb.getGroupSize()) throw new IllegalArgumentException("group full");
        GroupBuyOrder o=new GroupBuyOrder(); o.setGroupBuyId(groupBuyId); o.setOrderId(orderId); o.setMemberId(memberId);
        o.setStoreId(storeId); o.setGroupId(groupId); o.setLeader(members.isEmpty());
        orderRepo.save(o);
        if(members.size()+1>=gb.getGroupSize()){
            gb.setFormedGroups(gb.getFormedGroups()+1); groupRepo.save(gb);
            for(GroupBuyOrder m:members){m.setStatus("FULL");orderRepo.save(m);}
            o.setStatus("FULL"); orderRepo.save(o);
        }
        return o;
    }
}
package com.lenscabin.common.repository;
import com.lenscabin.common.entity.GroupBuyOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface GroupBuyOrderRepository extends JpaRepository<GroupBuyOrder, Long> {
    List<GroupBuyOrder> findByGroupBuyId(Long groupBuyId);
    List<GroupBuyOrder> findByGroupId(String groupId);
}
package com.lenscabin.common.repository;
import com.lenscabin.common.entity.GroupBuyInstance;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface GroupBuyInstanceRepository extends JpaRepository<GroupBuyInstance, Long> {
    List<GroupBuyInstance> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<GroupBuyInstance> findByGroupBuyIdOrderByCreatedAtDesc(Long groupBuyId);
}

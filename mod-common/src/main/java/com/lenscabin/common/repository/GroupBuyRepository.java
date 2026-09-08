package com.lenscabin.common.repository;
import com.lenscabin.common.entity.GroupBuy;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface GroupBuyRepository extends JpaRepository<GroupBuy, Long> {
    List<GroupBuy> findByStoreIdOrderByCreatedAtDesc(Long storeId);
}
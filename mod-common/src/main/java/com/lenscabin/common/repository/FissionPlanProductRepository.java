package com.lenscabin.common.repository;
import com.lenscabin.common.entity.FissionPlanProduct;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface FissionPlanProductRepository extends JpaRepository<FissionPlanProduct, Long> {
    List<FissionPlanProduct> findByPlanIdOrderBySortOrder(Long planId);
    void deleteByPlanId(Long planId);
}

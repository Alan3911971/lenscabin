package com.lenscabin.common.repository;
import com.lenscabin.common.entity.FirstOrderDiscount;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
public interface FirstOrderDiscountRepository extends JpaRepository<FirstOrderDiscount, Long> {
    Optional<FirstOrderDiscount> findFirstByStoreId(Long storeId);
}

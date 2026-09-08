package com.lenscabin.common.repository;
import com.lenscabin.common.entity.FlashSale;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface FlashSaleRepository extends JpaRepository<FlashSale, Long> {
    List<FlashSale> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<FlashSale> findByStoreIdAndStatus(Long storeId, String status);
}
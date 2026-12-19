package com.lenscabin.common.repository;
import com.lenscabin.common.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.*;
public interface SettlementRepository extends JpaRepository<Settlement, Long> {
    List<Settlement> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<Settlement> findByStoreIdAndPeriodOrderByCreatedAtDesc(Long storeId, String period);
    List<Settlement> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
    Settlement findBySettlementNo(String settlementNo);
    @Query("SELECT s FROM Settlement s WHERE s.storeId = :storeId AND s.period = :period AND s.settlementType = :type")
    Settlement findByStoreIdAndPeriodAndType(@Param("storeId") Long storeId, @Param("period") String period, @Param("type") String type);
    @Query("SELECT COALESCE(SUM(s.totalAmount), 0) FROM Settlement s WHERE s.storeId = :storeId AND s.status = :status")
    java.math.BigDecimal sumTotalAmountByStoreIdAndStatus(@Param("storeId") Long storeId, @Param("status") String status);
    @Query("SELECT COALESCE(SUM(s.paidAmount), 0) FROM Settlement s WHERE s.storeId = :storeId AND s.status = :status")
    java.math.BigDecimal sumPaidAmountByStoreIdAndStatus(@Param("storeId") Long storeId, @Param("status") String status);
    @Query("SELECT COUNT(s) FROM Settlement s WHERE s.storeId = :storeId AND s.status = :status")
    Long countByStoreIdAndStatus(@Param("storeId") Long storeId, @Param("status") String status);
}
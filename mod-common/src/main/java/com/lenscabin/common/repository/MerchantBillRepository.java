package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MerchantBill;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface MerchantBillRepository extends JpaRepository<MerchantBill, Long> {

    List<MerchantBill> findByMerchantIdOrderByBillYearDesc(Long merchantId);

    List<MerchantBill> findByMerchantIdAndStatusOrderByBillYearDesc(Long merchantId, String status);

    Optional<MerchantBill> findByMerchantIdAndBillYearAndBillType(Long merchantId, int billYear, String billType);

    List<MerchantBill> findByStatusAndDueDateBefore(String status, LocalDate date);

    @Query("SELECT COALESCE(SUM(b.amount), 0) FROM MerchantBill b WHERE b.merchantId = :merchantId AND b.status = 'UNPAID'")
    double totalUnpaidByMerchant(@Param("merchantId") Long merchantId);

    @Query("SELECT COUNT(b) FROM MerchantBill b WHERE b.status = :status")
    long countByStatus(@Param("status") String status);
}

package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MerchantInvoice;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface MerchantInvoiceRepository extends JpaRepository<MerchantInvoice, Long> {

    List<MerchantInvoice> findByMerchantIdOrderByCreatedAtDesc(Long merchantId);

    List<MerchantInvoice> findByBillIdOrderByCreatedAtDesc(Long billId);

    Optional<MerchantInvoice> findByInvoiceNo(String invoiceNo);

    List<MerchantInvoice> findByStatusOrderByCreatedAtAsc(String status);
}

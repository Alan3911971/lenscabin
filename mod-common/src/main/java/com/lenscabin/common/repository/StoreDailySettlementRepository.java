package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreDailySettlement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface StoreDailySettlementRepository extends JpaRepository<StoreDailySettlement, Long> {

    List<StoreDailySettlement> findTop100ByStoreIdOrderByIdDesc(Long storeId);

    Optional<StoreDailySettlement> findByStoreIdAndSettleDate(Long storeId, LocalDate settleDate);

    Optional<StoreDailySettlement> findByIdAndStoreId(Long id, Long storeId);
}

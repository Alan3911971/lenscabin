package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MerchantPieceRateWage;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface MerchantPieceRateWageRepository extends JpaRepository<MerchantPieceRateWage, Long> {
    List<MerchantPieceRateWage> findByFactoryIdAndMonthOrderByWorkerNameAsc(Long factoryId, String month);
    List<MerchantPieceRateWage> findByFactoryIdOrderByMonthDesc(Long factoryId);
}

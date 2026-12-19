package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreAiBriefing;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Optional;

public interface StoreAiBriefingRepository extends JpaRepository<StoreAiBriefing, Long> {
    Optional<StoreAiBriefing> findByStoreIdAndBriefDate(Long storeId, LocalDate briefDate);
}

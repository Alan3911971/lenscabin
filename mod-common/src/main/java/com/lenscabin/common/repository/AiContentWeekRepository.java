package com.lenscabin.common.repository;

import com.lenscabin.common.entity.AiContentWeek;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.Optional;

public interface AiContentWeekRepository extends JpaRepository<AiContentWeek, Long> {
    Optional<AiContentWeek> findByStoreIdAndWeekStart(Long storeId, LocalDate weekStart);
}

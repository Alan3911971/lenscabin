package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreHandover;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface StoreHandoverRepository extends JpaRepository<StoreHandover, Long> {

    /** 最近一张有效交接单（排除被驳回的），其 shiftEnd 即下一班的开始时间 */
    Optional<StoreHandover> findFirstByStoreIdAndStatusNotOrderByShiftEndDesc(Long storeId, String status);

    Optional<StoreHandover> findFirstByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);

    List<StoreHandover> findTop100ByStoreIdOrderByIdDesc(Long storeId);

    Optional<StoreHandover> findByIdAndStoreId(Long id, Long storeId);

    long countByStoreIdAndStatusAndCreatedAtBetween(Long storeId, String status, LocalDateTime start, LocalDateTime end);
}

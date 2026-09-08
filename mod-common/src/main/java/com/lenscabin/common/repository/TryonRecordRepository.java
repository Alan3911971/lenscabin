package com.lenscabin.common.repository;

import com.lenscabin.common.entity.TryonRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Collection;

public interface TryonRecordRepository extends JpaRepository<TryonRecord, Long> {
    List<TryonRecord> findByCustomerIdOrderByCreatedAtDesc(Long customerId);
    long countByCustomerId(Long customerId);
    List<TryonRecord> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<TryonRecord> findByCustomerIdInOrderByCreatedAtDesc(Collection<Long> customerIds);
    long countByStoreId(Long storeId);
    long countByStoreIdAndCreatedAtAfter(Long storeId, LocalDateTime after);
    long countByStoreIdAndCreatedAtBetween(Long storeId, LocalDateTime start, LocalDateTime end);
    long countByStoreIdAndFaceData(Long storeId, String faceData);
    List<TryonRecord> findByDeviceSnOrderByCreatedAtDesc(String deviceSn);
    List<TryonRecord> findTop50ByOrderByCreatedAtDesc();
    List<TryonRecord> findBySnapshotUrlIsNotNullOrderByCreatedAtDesc();
}

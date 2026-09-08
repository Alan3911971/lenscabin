package com.lenscabin.common.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface PrescriptionRepository extends JpaRepository<com.lenscabin.common.entity.Prescription, Long> {
    List<com.lenscabin.common.entity.Prescription> findByMemberIdOrderByCreatedAtDesc(Long memberId);
    List<com.lenscabin.common.entity.Prescription> findByStoreIdOrderByCreatedAtDesc(Long storeId);
}

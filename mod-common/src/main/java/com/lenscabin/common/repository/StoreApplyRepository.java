package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreApply;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface StoreApplyRepository extends JpaRepository<StoreApply, Long> {

    Optional<StoreApply> findTopByPhoneOrderByCreatedAtDesc(String phone);

    Optional<StoreApply> findTopByUserIdOrderByCreatedAtDesc(Long userId);

    List<StoreApply> findAllByOrderByCreatedAtDesc();

    List<StoreApply> findByStatusOrderByCreatedAtDesc(String status);

    long countByStatus(String status);
}

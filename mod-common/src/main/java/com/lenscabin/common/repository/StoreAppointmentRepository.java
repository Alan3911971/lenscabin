package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreAppointment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface StoreAppointmentRepository extends JpaRepository<StoreAppointment, Long> {
    List<StoreAppointment> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<StoreAppointment> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
}
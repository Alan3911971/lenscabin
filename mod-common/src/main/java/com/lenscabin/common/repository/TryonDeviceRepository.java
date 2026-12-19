package com.lenscabin.common.repository;

import com.lenscabin.common.entity.TryonDevice;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface TryonDeviceRepository extends JpaRepository<TryonDevice, Long> {
    Optional<TryonDevice> findByDeviceSn(String deviceSn);
    List<TryonDevice> findByStoreIdOrderByCreatedAtDesc(Long storeId);
}

package com.lenscabin.common.repository;
import com.lenscabin.common.entity.ShippingZone;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface ShippingZoneRepository extends JpaRepository<ShippingZone, Long> {
    List<ShippingZone> findByStoreIdAndStatus(Long storeId, String status);
    List<ShippingZone> findByStoreId(Long storeId);
}
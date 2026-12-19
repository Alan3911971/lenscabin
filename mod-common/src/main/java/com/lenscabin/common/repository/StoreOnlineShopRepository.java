package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreOnlineShop;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface StoreOnlineShopRepository extends JpaRepository<StoreOnlineShop, Long> {
    Optional<StoreOnlineShop> findByStoreId(Long storeId);
    List<StoreOnlineShop> findByStoreIdOrderByCreatedAtDesc(Long storeId);
}
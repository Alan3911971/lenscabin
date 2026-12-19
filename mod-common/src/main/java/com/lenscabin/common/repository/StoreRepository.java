package com.lenscabin.common.repository;

import com.lenscabin.common.entity.Store;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface StoreRepository extends JpaRepository<Store, Long> {
    List<Store> findByFactoryId(Long factoryId);
    List<Store> findByFactoryIdOrderByStoreNameAsc(Long factoryId);
    Optional<Store> findByBindDomain(String bindDomain);
    Optional<Store> findByStoreCode(String storeCode);
}

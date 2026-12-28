package com.lenscabin.common.repository;

import com.lenscabin.common.entity.FactoryWarehouse;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FactoryWarehouseRepository extends JpaRepository<FactoryWarehouse, Long> {
    /** 一个商家有且只有一个总仓，按商家取即可 */
    Optional<FactoryWarehouse> findByFactoryId(Long factoryId);
}

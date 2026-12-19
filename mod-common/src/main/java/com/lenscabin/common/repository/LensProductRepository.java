package com.lenscabin.common.repository;

import com.lenscabin.common.entity.LensProduct;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import java.util.List;

public interface LensProductRepository extends JpaRepository<LensProduct, Long>, JpaSpecificationExecutor<LensProduct> {
    List<LensProduct> findByFactoryId(Long factoryId);
    List<LensProduct> findByFactoryIdAndStatus(Long factoryId, String status);
}

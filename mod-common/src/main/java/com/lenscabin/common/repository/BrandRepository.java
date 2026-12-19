package com.lenscabin.common.repository;

import com.lenscabin.common.entity.Brand;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface BrandRepository extends JpaRepository<Brand, Long> {
    List<Brand> findByStoreIdOrderByCreatedAtDesc(Long storeId);
}

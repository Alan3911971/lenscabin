package com.lenscabin.common.repository;

import com.lenscabin.common.entity.Product;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.List;

@Repository
public interface ProductRepository extends JpaRepository<Product, Long> {
    Page<Product> findBySiteIdAndStatus(Long siteId, String status, Pageable pageable);
    List<Product> findBySiteIdAndCategoryIdAndStatus(Long siteId, Long categoryId, String status);
    Page<Product> findBySiteIdAndCategoryIdAndStatus(Long siteId, Long categoryId, String status, Pageable pageable);

    @Query("SELECT p FROM Product p WHERE p.siteId = :siteId AND p.status = 'ACTIVE' " +
           "AND (p.name LIKE %:keyword% OR p.description LIKE %:keyword%)")
    Page<Product> searchByKeyword(@Param("siteId") Long siteId, @Param("keyword") String keyword, Pageable pageable);

    List<Product> findTop10BySiteIdAndStatusOrderBySalesCountDesc(Long siteId, String status);
}

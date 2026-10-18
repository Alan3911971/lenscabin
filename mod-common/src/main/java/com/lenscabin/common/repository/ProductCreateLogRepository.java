package com.lenscabin.common.repository;

import com.lenscabin.common.entity.ProductCreateLog;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;

/** 商品现场建档日志（2026-10-18 新增） */
public interface ProductCreateLogRepository extends JpaRepository<ProductCreateLog, Long> {

    List<ProductCreateLog> findByFactoryIdOrderByCreatedAtDesc(Long factoryId);

    List<ProductCreateLog> findByStoreIdOrderByCreatedAtDesc(Long storeId);

    long countByFactoryIdAndCreatedAtAfter(Long factoryId, LocalDateTime after);

    long countByFactoryIdAndStaffId(Long factoryId, Long staffId);

    /** 补货线索：同一商品名被反复录入（≥2 次）说明该补货了 */
    @Query("SELECT l.productName, COUNT(l) c, MAX(l.createdAt) lastAt, "
         + "MIN(l.retailPrice) minPrice, MAX(l.retailPrice) maxPrice "
         + "FROM ProductCreateLog l "
         + "WHERE l.factoryId = :factoryId AND l.createdAt >= :after "
         + "GROUP BY l.productName HAVING COUNT(l) >= 2 "
         + "ORDER BY c DESC")
    List<Object[]> findRepeatedlyCreated(@Param("factoryId") Long factoryId,
                                         @Param("after") LocalDateTime after);
}

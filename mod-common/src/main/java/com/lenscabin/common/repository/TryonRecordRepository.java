package com.lenscabin.common.repository;

import com.lenscabin.common.entity.TryonRecord;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Collection;

/**
 * <p><b>2026-11-09 加 {@link JpaSpecificationExecutor}</b>：店员端 App /tryon-records 原来是
 * 全店试戴记录拉进内存再 subList 切片（P1-3 假分页），改走数据库分页。既有方法未改动。
 */
public interface TryonRecordRepository extends JpaRepository<TryonRecord, Long>,
        JpaSpecificationExecutor<TryonRecord> {
    List<TryonRecord> findByCustomerIdOrderByCreatedAtDesc(Long customerId);
    long countByCustomerId(Long customerId);
    List<TryonRecord> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<TryonRecord> findByCustomerIdInOrderByCreatedAtDesc(Collection<Long> customerIds);
    long countByStoreId(Long storeId);
    long countByStoreIdAndCreatedAtAfter(Long storeId, LocalDateTime after);
    long countByStoreIdAndCreatedAtBetween(Long storeId, LocalDateTime start, LocalDateTime end);
    long countByStoreIdAndFaceData(Long storeId, String faceData);
    List<TryonRecord> findByDeviceSnOrderByCreatedAtDesc(String deviceSn);
    List<TryonRecord> findTop50ByOrderByCreatedAtDesc();
    List<TryonRecord> findBySnapshotUrlIsNotNullOrderByCreatedAtDesc();

    /**
     * 找门店下「还没归属导购」的试戴记录（2026-10-17 新增）。
     *
     * 背景：生产库 105 条试戴记录 guide_id **全是 NULL**，业绩算不出归属。
     * 导购开单时用它自动认领，历史上遗留的 NULL 记录也就顺带被消化掉。
     *
     * 注意 guideId IS NULL 而不是 = 0：库里没有 0 这个占位值，
     * 用 = 0 会永远查不到（这是 bit/int 列判空的常见错法）。
     */
    @Query("select t from TryonRecord t where t.storeId = :storeId and t.guideId is null order by t.createdAt desc")
    List<TryonRecord> findUnassignedByStoreId(@Param("storeId") Long storeId, Pageable pageable);

    /** 某导购名下的试戴记录（2026-10-17 新增：导购看自己的记录/算转化率） */
    @Query("select t from TryonRecord t where t.storeId = :storeId and t.guideId = :guideId order by t.createdAt desc")
    List<TryonRecord> findByStoreIdAndGuideId(@Param("storeId") Long storeId,
                                              @Param("guideId") Long guideId,
                                              Pageable pageable);

    /** 导购试戴次数（算"试戴转化"的分母；之前没有这个方法，算不出来） */
    @Query("select count(t) from TryonRecord t where t.storeId = :storeId and t.guideId = :guideId")
    long countByStoreIdAndGuideId(@Param("storeId") Long storeId, @Param("guideId") Long guideId);
}

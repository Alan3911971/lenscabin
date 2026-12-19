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

    // ===== 会员页批量聚合（2026-11-09）=====
    // 会员列表要显示「试戴次数 / 最近一次试戴时间 / 最近一次来源与设备」。
    // 原来用 findByCustomerIdInOrderByCreatedAtDesc 把整实体全量拉回内存再累加，
    // 一个门店几百个会员、每个会员几十条记录时就是上万行实体。改为库内聚合。

    /** 每个会员的试戴次数与最近一次试戴时间 */
    @Query(value = "SELECT customer_id, COUNT(*), MAX(created_at) FROM lc_tryon_record "
            + "WHERE customer_id IN (:ids) GROUP BY customer_id", nativeQuery = true)
    List<Object[]> countGroupByCustomerIds(@Param("ids") Collection<Long> ids);

    /**
     * 每个会员「最近一条试戴」的来源与设备号。
     *
     * <p>用 created_at 的最大值回连原表取那一行；同秒有多条时按 id 倒序（取后插入的那条），
     * 这样结果稳定。原实现只按 created_at 倒序、同秒顺序由数据库决定 —— 同秒属于边缘情况，
     * 但拿到的来源可能不同，这里显式定死。
     */
    @Query(value = "SELECT t.customer_id, t.source, t.device_sn FROM lc_tryon_record t "
            + "JOIN (SELECT customer_id cid, MAX(created_at) m FROM lc_tryon_record "
            + "      WHERE customer_id IN (:ids) GROUP BY customer_id) x "
            + "  ON x.cid = t.customer_id AND x.m = t.created_at "
            + "WHERE t.customer_id IN (:ids) "
            + "ORDER BY t.customer_id, t.id DESC", nativeQuery = true)
    List<Object[]> latestSourceGroupByCustomerIds(@Param("ids") Collection<Long> ids);
}

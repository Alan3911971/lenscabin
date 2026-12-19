package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreMember;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface StoreMemberRepository extends JpaRepository<StoreMember, Long>, JpaSpecificationExecutor<StoreMember> {
    List<StoreMember> findByStoreId(Long storeId);
    Optional<StoreMember> findByStoreIdAndPhone(Long storeId, String phone);
    Optional<StoreMember> findByStoreIdAndWechatOpenid(Long storeId, String wechatOpenid);
    Optional<StoreMember> findByStoreIdAndUserId(Long storeId, Long userId);
    List<StoreMember> findByStoreIdAndChannel(Long storeId, String channel);
    List<StoreMember> findByUserId(Long userId);
    // ===== PH1-21 数据报表: 客流量 =====
    long countByStoreIdAndCreatedAtBetween(Long storeId, LocalDateTime start, LocalDateTime end);
    long countByStoreIdAndLastVisitAtBetween(Long storeId, LocalDateTime start, LocalDateTime end);

    /**
     * ★ 2026-11-17（LC-MP-COUNTER-1117）：积分原子加/减。
     *
     * <p>签到 / 兑换 / 扣积分必须走数据库原子 UPDATE（把条件放进 WHERE），
     * 不许「读实体 → 改 → save」：两台设备同时签到会丢一次 +5，
     * 兑换时并发会把积分扣成负数（与 quota 扣费同一铁律：影响 0 行 = 拒绝）。</p>
     *
     * <p>delta 可为负（兑换扣减）；扣减场景调用方必须用带守卫的
     * {@code adjustPointsGuarded}，这里只做无条件的加减。</p>
     */
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query("update StoreMember m set m.points = COALESCE(m.points,0) + :delta where m.id = :id")
    int adjustPoints(@org.springframework.data.repository.query.Param("id") Long id,
                     @org.springframework.data.repository.query.Param("delta") int delta);

    /** 带余额守卫的原子扣减：points >= cost 才扣，影响 0 行 = 余额不足（调用方必须拒绝）。 */
    @org.springframework.data.jpa.repository.Modifying(clearAutomatically = true, flushAutomatically = true)
    @org.springframework.data.jpa.repository.Query("update StoreMember m set m.points = m.points - :cost where m.id = :id and m.points >= :cost")
    int adjustPointsGuarded(@org.springframework.data.repository.query.Param("id") Long id,
                            @org.springframework.data.repository.query.Param("cost") int cost);
}

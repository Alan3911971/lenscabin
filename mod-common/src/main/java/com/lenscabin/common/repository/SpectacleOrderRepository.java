package com.lenscabin.common.repository;

import com.lenscabin.common.entity.SpectacleOrder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SpectacleOrderRepository extends JpaRepository<SpectacleOrder, Long> {
    Optional<SpectacleOrder> findByOrderNo(String orderNo);

    /** 加工台队列：按门店 + 加工状态筛（2026-10-17 App 加工台用） */
    List<SpectacleOrder> findByStoreIdAndProcessingStatusOrderByCreatedAtDesc(Long storeId, String processingStatus);

    List<SpectacleOrder> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    // ===== 分页查询（导购订单列表 10 条/页，2026-10-20 用户要求）=====
    Page<SpectacleOrder> findByStoreIdOrderByCreatedAtDesc(Long storeId, Pageable pageable);
    List<SpectacleOrder> findByMemberIdOrderByCreatedAtDesc(Long memberId);
    List<SpectacleOrder> findByStoreIdAndConsumerPhoneOrderByCreatedAtDesc(Long storeId, String consumerPhone);
    Page<SpectacleOrder> findByConsumerPhoneOrderByCreatedAtDesc(String consumerPhone, Pageable pageable);
    Page<SpectacleOrder> findByMemberIdOrderByCreatedAtDesc(Long memberId, Pageable pageable);
    long countByStoreIdAndStatus(Long storeId, String status);
    Optional<SpectacleOrder> findByPickupCode(String pickupCode);
    List<SpectacleOrder> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
    List<SpectacleOrder> findByStaffId(Long staffId);
    List<SpectacleOrder> findByGuideIdOrderByCreatedAtDesc(Long guideId);
    Page<SpectacleOrder> findByGuideIdOrderByCreatedAtDesc(Long guideId, Pageable pageable);
    List<SpectacleOrder> findByStoreIdAndOrderSourceOrderByCreatedAtDesc(Long storeId, String orderSource);
    List<SpectacleOrder> findByStoreIdAndChannelTypeOrderByCreatedAtDesc(Long storeId, String channelType);
    long countByGuideIdAndStatus(Long guideId, String status);
    long countByStoreIdAndOrderSource(Long storeId, String orderSource);
    List<SpectacleOrder> findByStoreIdAndOrderTypeOrderByCreatedAtDesc(Long storeId, String orderType);
    long countByStoreIdAndOrderType(Long storeId, String orderType);
    long countByStoreIdAndChannelType(Long storeId, String channelType);
    // ===== PH1-21 数据报表 =====
    List<SpectacleOrder> findByStoreIdAndPayTimeBetween(Long storeId, LocalDateTime start, LocalDateTime end);
    List<SpectacleOrder> findByStoreIdAndCreatedAtBetween(Long storeId, LocalDateTime start, LocalDateTime end);
    long countByStoreIdAndOrderSourceAndCreatedAtBetween(Long storeId, String orderSource, LocalDateTime start, LocalDateTime end);
}

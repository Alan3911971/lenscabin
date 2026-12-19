package com.lenscabin.common.repository;

import com.lenscabin.common.entity.SpectacleOrder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * <p><b>2026-11-09 加 {@link JpaSpecificationExecutor}</b>：店员端 App 的 /orders、/processing
 * 原来是「全店订单拉进内存 → stream 过滤 → subList 切片」，属于假分页（P1-3）。
 * 数据量一上来就是整表扫描 + 全量序列化，改成 Specification + Pageable 走数据库分页。
 * 纯增量接口，既有方法一个没动。
 */
public interface SpectacleOrderRepository extends JpaRepository<SpectacleOrder, Long>,
        JpaSpecificationExecutor<SpectacleOrder> {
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
    /**
     * 2026-11-11：C 端订单列表改为只认登录态后，历史订单存在两种身份字段
     * （生产 88 单中 30 单 member_id 为空、15 单 consumer_phone 为空），单查一路必然漏单；
     * 用服务端从用户表取到的绑定手机号做 OR 查询，绝不采信请求参数里的 phone。
     */
    Page<SpectacleOrder> findByMemberIdOrConsumerPhoneOrderByCreatedAtDesc(
            Long memberId, String consumerPhone, Pageable pageable);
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

    /**
     * 月度收入结构聚合（2026-11-09 新增，App 财务概览「收入结构」用）。
     * 一条 JPQL 取回 (订单数, 镜架, 镜片, 加工费, 总额)：
     * <ul>
     *   <li>状态口径与 PC 工作台「今日营收」一致（status IN PAID/COMPLETED/SHIPPED），
     *       不另起一套 —— 两处数字对不上比对没有更糟。</li>
     *   <li>期间按 createdAt 落在本月起（payTime 生产上除 6 笔测试单外全是 NULL，不可用）。</li>
     *   <li>frame/lens/fee 都是可空字段，逐项 coalesce；总额与三项之差归「其他」——
     *       生产上差额来自盲盒单/测试单（组件为 NULL 但有总额），不硬塞进三类。</li>
     * </ul>
     */
    @Query("select count(o), coalesce(sum(coalesce(o.framePrice, 0)), 0), "
            + "coalesce(sum(coalesce(o.lensPrice, 0)), 0), "
            + "coalesce(sum(coalesce(o.processingFee, 0)), 0), "
            + "coalesce(sum(o.totalAmount), 0) "
            + "from SpectacleOrder o where o.storeId = :storeId and o.createdAt >= :since "
            + "and o.status in ('PAID', 'COMPLETED', 'SHIPPED')")
    List<Object[]> aggregateRevenueStructure(@Param("storeId") Long storeId,
                                             @Param("since") LocalDateTime since);

    /**
     * 外发加工厂看自己名下的单（2026-12-01 新增，加工厂端作业台用）。
     * 按送厂时间倒序：工厂最关心「刚进来的」和「压着的」。
     */
    List<SpectacleOrder> findByProcFactoryIdOrderByCreatedAtDesc(Long procFactoryId);

    /**
     * 某厂某月加工完成的单（2026-12-01，月结用）。
     * 按 processingEndAt 落月：这张单是哪个月做完的，就算哪个月的加工费。
     */
    @Query("select o from SpectacleOrder o where o.procFactoryId = :fid "
            + "and o.processingEndAt >= :from and o.processingEndAt < :to")
    List<SpectacleOrder> findDoneInMonth(@Param("fid") Long fid,
                                         @Param("from") java.time.LocalDateTime from,
                                         @Param("to") java.time.LocalDateTime to);
}

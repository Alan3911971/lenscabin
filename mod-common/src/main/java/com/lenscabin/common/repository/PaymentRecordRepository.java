package com.lenscabin.common.repository;

import com.lenscabin.common.entity.PaymentRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface PaymentRecordRepository extends JpaRepository<PaymentRecord, Long> {
    Optional<PaymentRecord> findByOutTradeNo(String outTradeNo);
    List<PaymentRecord> findByOrderIdOrderByCreatedAtDesc(Long orderId);
    List<PaymentRecord> findBySiteIdOrderByCreatedAtDesc(Long siteId);
    List<PaymentRecord> findByStatusOrderByCreatedAtDesc(String status);

    /**
     * 分页版（2026-11-09 新增）：门店管理页的「消费流水」原来用
     * {@code findBySiteIdOrderByCreatedAtDesc} 把全部门店的支付记录读进内存再 subList 切页。
     * 支付记录只会越积越多，改成数据库分页只取当前页 10 条。
     * 排序由调用方通过 {@link Pageable} 指定（createdAt desc, id desc）。
     */
    Page<PaymentRecord> findBySiteId(Long siteId, Pageable pageable);

    /** 同上，带支付状态筛选（门店页的「已收款/待支付/已退款/已关闭」下拉） */
    Page<PaymentRecord> findBySiteIdAndStatus(Long siteId, String status, Pageable pageable);

    /**
     * 批量版（2026-11-09 新增）：订单列表页要按每笔订单的支付流水算「收款状态」，
     * 原来是逐单查一次（一页 10 行 = 10 次查询）。改成一次 IN 查询后在内存分组。
     */
    List<PaymentRecord> findByOrderIdInOrderByCreatedAtDesc(java.util.Collection<Long> orderIds);

    /**
     * 多站点分页（2026-11-09 新增，店员 App 收款流水用）。
     *
     * <p>门店与站点是 1:N：{@code lc_site.store_id} 指向门店，一个门店可以有多个站点
     * （生产上 id=1 绑 store 1，id=2/3 的 store_id=0）。PC 端「消费流水」直接拿 storeId
     * 当 siteId 用，在当前数据下是对的（1=1），但门店多站点那天就会漏。
     * 这里按「本店全部站点」一次性 IN 查，不依赖那个巧合。
     */
    Page<PaymentRecord> findBySiteIdIn(java.util.Collection<Long> siteIds, Pageable pageable);

    /** 同上，带支付状态筛选（App 收款流水按 PAID / CREATED / REFUNDED 过滤） */
    Page<PaymentRecord> findBySiteIdInAndStatus(java.util.Collection<Long> siteIds, String status,
                                                Pageable pageable);

    /** 状态计数（收款合计/待支付笔数用，只 count 不收数据，比把全表读进内存便宜） */
    long countBySiteIdInAndStatus(java.util.Collection<Long> siteIds, String status);

    /** 全量计数（不分状态）：App 顶部「共 N 笔」用它，不拿合计去反推 */
    long countBySiteIdIn(java.util.Collection<Long> siteIds);

    /**
     * 状态金额合计。**没有记录时返回 0 而不是 null**（coalesce），
     * 调用方据此显示「¥0.00」而不是「—」——「一笔都没有」和「金额未知」是两件事。
     */
    @org.springframework.data.jpa.repository.Query(
            "select coalesce(sum(p.amount), 0) from PaymentRecord p "
                    + "where p.siteId in :siteIds and p.status = :status")
    java.math.BigDecimal sumAmountBySiteIdInAndStatus(
            @org.springframework.data.repository.query.Param("siteIds") java.util.Collection<Long> siteIds,
            @org.springframework.data.repository.query.Param("status") String status);

    /**
     * 日期起收款聚合（2026-11-09 新增，App 财务概览「今日实收」用）：
     * 按平台 × 状态一次分组取回 (platform, status, count, sum)。
     *
     * <p>「今日」按 {@code COALESCE(paidAt, createdAt)} 判定：PAID 记录以 paidAt 为准
     * （昨天发起、今天付成功的钱算今天）；CREATED / REFUNDED 没有 paidAt 时退回 createdAt。
     * 平台维度（微信/支付宝/现金/刷卡）只在这张表有 —— 订单表的 paymentMethod 大量为 NULL，
     * 按渠道拆今日实收只能走这里。
     */
    @org.springframework.data.jpa.repository.Query(
            "select p.platform, p.status, count(p), sum(p.amount) from PaymentRecord p "
                    + "where p.siteId in :siteIds and coalesce(p.paidAt, p.createdAt) >= :since "
                    + "group by p.platform, p.status")
    java.util.List<Object[]> aggregateSinceByPlatform(
            @org.springframework.data.repository.query.Param("siteIds") java.util.Collection<Long> siteIds,
            @org.springframework.data.repository.query.Param("since") java.time.LocalDateTime since);

    /**
     * 已收款按平台聚合（2026-11-09 新增，App 财务对账屏「按收款方式对」用）：
     * 全时段 PAID 的 (platform, count, sum)。对账屏是累计口径（与 PC /merchant/reconciliation
     * 同源），不是今日 —— 「按收法分桶看系统侧记了多少」本来就该看全量。
     */
    @org.springframework.data.jpa.repository.Query(
            "select p.platform, count(p), sum(p.amount) from PaymentRecord p "
                    + "where p.siteId in :siteIds and p.status = 'PAID' group by p.platform")
    java.util.List<Object[]> aggregatePaidByPlatform(
            @org.springframework.data.repository.query.Param("siteIds") java.util.Collection<Long> siteIds);
}

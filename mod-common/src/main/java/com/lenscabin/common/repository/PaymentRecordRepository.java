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
}

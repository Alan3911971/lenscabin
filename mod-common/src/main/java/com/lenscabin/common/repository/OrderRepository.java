package com.lenscabin.common.repository;

import com.lenscabin.common.entity.Order;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.Optional;

@Repository
public interface OrderRepository extends JpaRepository<Order, Long> {
    Page<Order> findBySiteIdAndUserIdOrderByCreatedAtDesc(Long siteId, Long userId, Pageable pageable);
    Page<Order> findBySiteIdAndPhoneOrderByCreatedAtDesc(Long siteId, String phone, Pageable pageable);
    Page<Order> findBySiteIdOrderByCreatedAtDesc(Long siteId, Pageable pageable);
    java.util.Optional<Order> findByOrderNo(String orderNo);
    /** 首单判定：该用户已支付（非待支付/已取消）订单数，0 表示首单 */
    long countByUserIdAndStatusIn(Long userId, java.util.Collection<String> statuses);
    /** 首单判定（PC站/游客下单用）：按手机号统计已支付订单数，0 表示首单 */
    long countByPhoneAndStatusIn(String phone, java.util.Collection<String> statuses);
    /** 知遇会员「到店消费」：该会员已支付/已发货/已完成订单明细，用于金额求和 */
    java.util.List<Order> findByUserIdAndStatusIn(Long userId, java.util.Collection<String> statuses);
}

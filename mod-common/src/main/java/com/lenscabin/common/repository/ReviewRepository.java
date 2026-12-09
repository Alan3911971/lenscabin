package com.lenscabin.common.repository;

import com.lenscabin.common.entity.Review;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Collection;
import java.util.List;

public interface ReviewRepository extends JpaRepository<Review, Long> {
    List<Review> findByProductIdAndStatusOrderByCreatedAtDesc(Long productId, String status);

    /**
     * 按商品取「可见」评价（多状态）。
     *
     * <p>2026-11-23 新增：C 端提交写 {@code APPROVED}（后台可见），而历史数据/实体默认值是
     * {@code SHOW}，两种值长期混用。查询侧必须同时兼容，否则换了写入口径就会把老评价全部吞掉。</p>
     */
    List<Review> findByProductIdAndStatusInOrderByCreatedAtDesc(Long productId, Collection<String> statuses);

    List<Review> findByUserIdOrderByCreatedAtDesc(Long userId);

    /**
     * 按「顾客 + 商品」取评价（用于订单维度防重复提交）。
     *
     * <p>2026-11-23（QA 回归 M6）新增：{@code lc_review} 没有 order_no 列（生产 ddl-auto=validate，
     * 不能加列），因此「订单已评价」只能用 (userId, productId) 这一对业务键近似 —— 同一顾客
     * 对同一商品只留一条评价，既挡住同一订单重复提交，也避免刷评。</p>
     */
    List<Review> findByUserIdAndProductIdOrderByCreatedAtDesc(Long userId, Long productId);

    long countByProductIdAndStatus(Long productId, String status);
    List<Review> findAllByOrderByCreatedAtDesc();
    List<Review> findBySiteIdAndStatusOrderByCreatedAtDesc(Long siteId, String status);
    List<Review> findBySiteIdOrderByCreatedAtDesc(Long siteId);
}

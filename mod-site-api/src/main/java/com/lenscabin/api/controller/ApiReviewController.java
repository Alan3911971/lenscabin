package com.lenscabin.api.controller;

import com.lenscabin.common.entity.Review;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.ReviewRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.view.RedirectView;

import java.time.LocalDateTime;
import java.util.*;

/**
 * C 端顾客评价接口。
 *
 * 2026-11-03 改造（数据大屏「好评率 / 评论分布」的真源）：
 *  - 原 /submit 只写 productId+userId，缺 siteId（lc_review.site_id NOT NULL），
 *    实际插不进库 —— 这是 lc_review 长期 0 行的直接原因；
 *  - 新增按订单号提交（顾客扫取镜单二维码 → /review/{orderNo}），
 *    siteId / productId / userId 全部由订单反查，顾客无需登录；
 *  - 24h 内同顾客同商品防重复提交。
 */
@RestController
public class ApiReviewController {

    private final ReviewRepository reviewRepo;
    private final SpectacleOrderRepository orderRepo;

    public ApiReviewController(ReviewRepository reviewRepo, SpectacleOrderRepository orderRepo) {
        this.reviewRepo = reviewRepo;
        this.orderRepo = orderRepo;
    }

    @GetMapping("/api/v1/reviews")
    public ResponseEntity<Map<String, Object>> list(@RequestParam Long productId) {
        Map<String, Object> r = new HashMap<>();
        r.put("success", true);
        r.put("reviews", reviewRepo.findByProductIdAndStatusOrderByCreatedAtDesc(productId, "APPROVED"));
        return ResponseEntity.ok(r);
    }

    /** 兼容旧调用：补上 siteId，避免 NOT NULL 约束导致整条插入失败 */
    @PostMapping("/api/v1/reviews/submit")
    public ResponseEntity<Map<String, Object>> submit(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new HashMap<>();
        try {
            Review review = new Review();
            review.setProductId(num(body.get("productId"), 0L));
            review.setUserId(num(body.get("userId"), 0L));
            review.setSiteId(num(body.get("siteId"), 0L));
            review.setContent(str(body.get("content")));
            review.setRating((int) Math.max(1, Math.min(5, num(body.get("rating"), 5L))));
            if (body.containsKey("images")) review.setImages(str(body.get("images")));
            review.setStatus("APPROVED");
            review.setCreatedAt(LocalDateTime.now());
            reviewRepo.save(review);
            r.put("success", true);
            r.put("reviewId", review.getId());
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "评价提交失败：" + e.getMessage());
        }
        return ResponseEntity.ok(r);
    }

    /** 评价页需要的订单摘要（姓名脱敏，只给该评价页展示） */
    @GetMapping("/api/v1/reviews/order/{orderNo}")
    public ResponseEntity<Map<String, Object>> orderInfo(@PathVariable String orderNo) {
        Map<String, Object> r = new LinkedHashMap<>();
        Optional<SpectacleOrder> opt = orderRepo.findByOrderNo(orderNo);
        if (opt.isEmpty()) {
            r.put("success", false);
            r.put("message", "订单不存在");
            return ResponseEntity.ok(r);
        }
        SpectacleOrder o = opt.get();
        r.put("success", true);
        r.put("orderNo", o.getOrderNo());
        r.put("goods", joinGoods(o));
        r.put("amount", o.getTotalAmount());
        r.put("consumer", maskName(o.getConsumerName()));
        r.put("rated", alreadyRated(o));
        return ResponseEntity.ok(r);
    }

    /** 按订单号提交评价（顾客扫码入口，无需登录） */
    @PostMapping("/api/v1/reviews/submit-by-order")
    public ResponseEntity<Map<String, Object>> submitByOrder(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        String orderNo = str(body.get("orderNo"));
        Optional<SpectacleOrder> opt = orderRepo.findByOrderNo(orderNo);
        if (opt.isEmpty()) {
            r.put("success", false);
            r.put("message", "订单不存在，请核对取镜单上的单号");
            return ResponseEntity.ok(r);
        }
        SpectacleOrder o = opt.get();
        int rating = (int) Math.max(1, Math.min(5, num(body.get("rating"), 5L)));
        String content = str(body.get("content"));
        if (content != null && content.length() > 500) content = content.substring(0, 500);

        if (alreadyRated(o)) {
            r.put("success", false);
            r.put("message", "该订单已评价过，感谢反馈");
            return ResponseEntity.ok(r);
        }

        try {
            Review review = new Review();
            review.setSiteId(o.getStoreId() == null ? 0L : o.getStoreId());
            review.setProductId(o.getFrameId() == null ? 0L : o.getFrameId());
            review.setUserId(o.getMemberId() == null ? 0L : o.getMemberId());
            review.setUserNickname(maskName(o.getConsumerName()));
            review.setRating(rating);
            review.setContent(content == null || content.isEmpty() ? defaultText(rating) : content);
            review.setStatus("APPROVED");
            review.setHasPrescriptionService("YES".equals(o.getHasPrescriptionService()));
            review.setCreatedAt(LocalDateTime.now());
            reviewRepo.save(review);
            r.put("success", true);
            r.put("reviewId", review.getId());
            r.put("message", "评价已提交，感谢您的反馈");
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "评价提交失败：" + e.getMessage());
        }
        return ResponseEntity.ok(r);
    }

    /** 取镜单二维码指向这里：/review/{orderNo} → 静态评价页 */
    @GetMapping("/review/{orderNo}")
    public RedirectView reviewPage(@PathVariable String orderNo) {
        RedirectView v = new RedirectView("/review.html?order=" + orderNo);
        v.setExposeModelAttributes(false);
        return v;
    }

    private boolean alreadyRated(SpectacleOrder o) {
        Long uid = o.getMemberId() == null ? 0L : o.getMemberId();
        Long pid = o.getFrameId() == null ? 0L : o.getFrameId();
        LocalDateTime since = LocalDateTime.now().minusHours(24);
        return reviewRepo.findByUserIdOrderByCreatedAtDesc(uid).stream()
                .anyMatch(rv -> pid.equals(rv.getProductId())
                        && rv.getCreatedAt() != null && rv.getCreatedAt().isAfter(since));
    }

    private String joinGoods(SpectacleOrder o) {
        StringBuilder sb = new StringBuilder();
        if (o.getFrameName() != null && !o.getFrameName().isEmpty()) sb.append(o.getFrameName());
        if (o.getLensName() != null && !o.getLensName().isEmpty()) {
            if (sb.length() > 0) sb.append(" + ");
            sb.append(o.getLensName());
        }
        return sb.length() == 0 ? "配镜服务" : sb.toString();
    }

    private String defaultText(int rating) {
        if (rating >= 5) return "非常满意，下次还会再来";
        if (rating == 4) return "整体满意";
        if (rating == 3) return "一般";
        return "体验有待改善";
    }

    private String maskName(String name) {
        if (name == null || name.isEmpty()) return "顾客";
        if (name.length() == 1) return name;
        return name.substring(0, 1) + "**";
    }

    private String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private long num(Object o, long dft) {
        if (o == null) return dft;
        try {
            return (long) Double.parseDouble(String.valueOf(o));
        } catch (Exception e) {
            return dft;
        }
    }
}

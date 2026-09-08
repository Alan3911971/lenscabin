package com.lenscabin.site.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.saas.filter.TenantFilter;
import com.lenscabin.saas.service.UserSession;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 种草广场 Controller
 *
 * 消费者社交 feed：展示试戴、评价、门店内容的聚合流，
 * 支持点赞、评论等社交互动。
 */
@Controller
@RequestMapping("/social")
public class SocialFeedController {

    private final ReviewRepository reviewRepo;
    private final TryonRecordRepository tryonRepo;
    private final StoreContentRepository contentRepo;
    private final SocialLikeRepository likeRepo;
    private final SocialCommentRepository commentRepo;
    private final CustomerProfileRepository customerRepo;

    public SocialFeedController(ReviewRepository reviewRepo,
                                TryonRecordRepository tryonRepo,
                                StoreContentRepository contentRepo,
                                SocialLikeRepository likeRepo,
                                SocialCommentRepository commentRepo,
                                CustomerProfileRepository customerRepo) {
        this.reviewRepo = reviewRepo;
        this.tryonRepo = tryonRepo;
        this.contentRepo = contentRepo;
        this.likeRepo = likeRepo;
        this.commentRepo = commentRepo;
        this.customerRepo = customerRepo;
    }

    /**
     * 种草广场首页 — 聚合社交 feed
     */
    @GetMapping
    public String index(@RequestParam(defaultValue = "all") String type,
                        HttpSession session, Model model) {
        Long siteId = TenantFilter.getCurrentSiteId();
        UserSession user = AuthController.getCurrentUser(session);
        Long userId = user != null ? user.getUserId() : null;

        List<SocialFeedItem> feed = new ArrayList<>();

        // 按类型加载 feed
        if ("all".equals(type) || "review".equals(type)) {
            feed.addAll(loadReviews(siteId, userId));
        }
        if ("all".equals(type) || "tryon".equals(type)) {
            feed.addAll(loadTryons(siteId, userId));
        }
        if ("all".equals(type) || "article".equals(type)) {
            feed.addAll(loadContents(siteId, userId));
        }

        // 按时间倒序排列
        feed.sort((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()));

        model.addAttribute("feed", feed);
        model.addAttribute("type", type);
        model.addAttribute("currentUser", userId);
        model.addAttribute("pageTitle", "种草广场");
        return "site/social";
    }

    // ====== Feed 加载 ======

    private List<SocialFeedItem> loadReviews(Long siteId, Long currentUserId) {
        List<Review> reviews = reviewRepo.findBySiteIdAndStatusOrderByCreatedAtDesc(siteId, "SHOW");
        return reviews.stream().map(r -> {
            SocialFeedItem item = new SocialFeedItem();
            item.setId(r.getId());
            item.setItemType("REVIEW");
            item.setUserId(r.getUserId());
            item.setUserNickname(r.getUserNickname() != null ? r.getUserNickname() : "匿名用户");
            item.setTitle(r.getRating() + "星评价");
            item.setContent(r.getContent());
            item.setImageUrls(r.getImages() != null ? List.of(r.getImages().split(",")) : List.of());
            item.setCreatedAt(r.getCreatedAt());
            item.setRating(r.getRating());
            item.setProductId(r.getProductId());
            item.setLikeCount(likeRepo.countByTargetTypeAndTargetId("REVIEW", r.getId()));
            item.setCommentCount(commentRepo.countByTargetTypeAndTargetId("REVIEW", r.getId()));
            if (currentUserId != null) {
                item.setLiked(likeRepo.existsByUserIdAndTargetTypeAndTargetId(currentUserId, "REVIEW", r.getId()));
            }
            return item;
        }).collect(Collectors.toList());
    }

    private List<SocialFeedItem> loadTryons(Long siteId, Long currentUserId) {
        List<TryonRecord> tryons = tryonRepo.findTop50ByOrderByCreatedAtDesc();
        return tryons.stream().filter(t -> t.getSnapshotUrl() != null).map(t -> {
            SocialFeedItem item = new SocialFeedItem();
            item.setId(t.getId());
            item.setItemType("TRYON");
            item.setUserId(t.getCustomerId());
            item.setUserNickname("试戴用户");
            item.setTitle("试戴: " + (t.getFrameName() != null ? t.getFrameName() : "眼镜"));
            item.setImageUrls(t.getSnapshotUrl() != null
                    ? List.of(t.getSnapshotUrl().split(",")) : List.of());
            item.setCreatedAt(t.getCreatedAt());
            item.setLikeCount(likeRepo.countByTargetTypeAndTargetId("TRYON", t.getId()));
            item.setCommentCount(commentRepo.countByTargetTypeAndTargetId("TRYON", t.getId()));
            if (currentUserId != null) {
                item.setLiked(likeRepo.existsByUserIdAndTargetTypeAndTargetId(currentUserId, "TRYON", t.getId()));
            }
            return item;
        }).collect(Collectors.toList());
    }

    private List<SocialFeedItem> loadContents(Long siteId, Long currentUserId) {
        List<StoreContent> contents = contentRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(siteId, "PUBLISHED");
        return contents.stream().map(c -> {
            SocialFeedItem item = new SocialFeedItem();
            item.setId(c.getId());
            item.setItemType("CONTENT");
            item.setUserId(0L);
            item.setUserNickname("门店");
            item.setTitle(c.getTitle());
            item.setContent(c.getSummary());
            item.setImageUrls(c.getCoverImage() != null ? List.of(c.getCoverImage()) : List.of());
            item.setCreatedAt(c.getCreatedAt());
            item.setLink("/store/content/" + c.getId());
            item.setLikeCount(likeRepo.countByTargetTypeAndTargetId("CONTENT", c.getId()));
            item.setCommentCount(commentRepo.countByTargetTypeAndTargetId("CONTENT", c.getId()));
            if (currentUserId != null) {
                item.setLiked(likeRepo.existsByUserIdAndTargetTypeAndTargetId(currentUserId, "CONTENT", c.getId()));
            }
            return item;
        }).collect(Collectors.toList());
    }

    // ====== 点赞 API ======

    @PostMapping("/like")
    @ResponseBody
    public Map<String, Object> toggleLike(@RequestParam String targetType,
                                          @RequestParam Long targetId,
                                          HttpSession session) {
        UserSession user = AuthController.getCurrentUser(session);
        Map<String, Object> r = new HashMap<>();
        if (user == null) {
            r.put("success", false);
            r.put("error", "请先登录");
            return r;
        }
        Long userId = user.getUserId();

        if (likeRepo.existsByUserIdAndTargetTypeAndTargetId(userId, targetType, targetId)) {
            likeRepo.deleteByUserIdAndTargetTypeAndTargetId(userId, targetType, targetId);
            r.put("liked", false);
        } else {
            SocialLike like = new SocialLike();
            like.setUserId(userId);
            like.setTargetType(targetType);
            like.setTargetId(targetId);
            likeRepo.save(like);
            r.put("liked", true);
        }
        r.put("success", true);
        r.put("count", likeRepo.countByTargetTypeAndTargetId(targetType, targetId));
        return r;
    }

    // ====== 评论 API ======

    @PostMapping("/comment")
    @ResponseBody
    public Map<String, Object> addComment(@RequestParam String targetType,
                                          @RequestParam Long targetId,
                                          @RequestParam String content,
                                          HttpSession session) {
        UserSession user = AuthController.getCurrentUser(session);
        Map<String, Object> r = new HashMap<>();
        if (user == null) {
            r.put("success", false);
            r.put("error", "请先登录");
            return r;
        }

        SocialComment comment = new SocialComment();
        comment.setUserId(user.getUserId());
        comment.setUserNickname(user.getUsername() != null ? user.getUsername() : "用户");
        comment.setTargetType(targetType);
        comment.setTargetId(targetId);
        comment.setContent(content);
        comment = commentRepo.save(comment);

        r.put("success", true);
        r.put("commentId", comment.getId());
        r.put("nickname", comment.getUserNickname());
        r.put("createdAt", comment.getCreatedAt().toString());
        r.put("count", commentRepo.countByTargetTypeAndTargetId(targetType, targetId));
        return r;
    }

    @GetMapping("/comments")
    @ResponseBody
    public Map<String, Object> getComments(@RequestParam String targetType,
                                           @RequestParam Long targetId) {
        List<SocialComment> comments = commentRepo.findByTargetTypeAndTargetIdAndStatusOrderByCreatedAtAsc(
                targetType, targetId, "SHOW");
        Map<String, Object> r = new HashMap<>();
        r.put("success", true);
        r.put("comments", comments);
        r.put("count", comments.size());
        return r;
    }

    // ====== 内部 DTO ======

    public static class SocialFeedItem {
        private Long id;
        private String itemType;
        private Long userId;
        private String userNickname;
        private String title;
        private String content;
        private List<String> imageUrls = new ArrayList<>();
        private LocalDateTime createdAt;
        private Integer rating;
        private Long productId;
        private String link;
        private long likeCount;
        private long commentCount;
        private boolean liked;

        public Long getId() { return id; }
        public void setId(Long id) { this.id = id; }
        public String getItemType() { return itemType; }
        public void setItemType(String itemType) { this.itemType = itemType; }
        public Long getUserId() { return userId; }
        public void setUserId(Long userId) { this.userId = userId; }
        public String getUserNickname() { return userNickname; }
        public void setUserNickname(String userNickname) { this.userNickname = userNickname; }
        public String getTitle() { return title; }
        public void setTitle(String title) { this.title = title; }
        public String getContent() { return content; }
        public void setContent(String content) { this.content = content; }
        public List<String> getImageUrls() { return imageUrls; }
        public void setImageUrls(List<String> imageUrls) { this.imageUrls = imageUrls; }
        public LocalDateTime getCreatedAt() { return createdAt; }
        public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
        public Integer getRating() { return rating; }
        public void setRating(Integer rating) { this.rating = rating; }
        public Long getProductId() { return productId; }
        public void setProductId(Long productId) { this.productId = productId; }
        public String getLink() { return link; }
        public void setLink(String link) { this.link = link; }
        public long getLikeCount() { return likeCount; }
        public void setLikeCount(long likeCount) { this.likeCount = likeCount; }
        public long getCommentCount() { return commentCount; }
        public void setCommentCount(long commentCount) { this.commentCount = commentCount; }
        public boolean isLiked() { return liked; }
        public void setLiked(boolean liked) { this.liked = liked; }
    }
}

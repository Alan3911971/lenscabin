package com.lenscabin.api.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.Review;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.ReviewRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.view.RedirectView;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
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
 *
 * 2026-11-23 增强（端到端验收缺陷 D7）：
 *  - submit-by-order 支持 images（JSON 数组 / 逗号分隔串 / List 三种形态），最多 3 张、总长 ≤ 500；
 *  - 状态口径统一：写入仍为 APPROVED，查询同时兼容历史 SHOW（VISIBLE_STATUSES）；
 *  - 新增 GET /api/v1/reviews/product/{productId}（列表 + 均分 + 星级分布）；
 *  - 新增 GET /api/v1/reviews/hot（热门好评，按时间倒序）；
 *  - 新增 POST /api/v1/reviews/upload（评价图片上传，落 uploads/review/yyyyMM/）。
 *  - 旧 /api/v1/reviews?productId= 行为保持不变。
 */
@RestController
public class ApiReviewController {

    private static final Logger log = LoggerFactory.getLogger(ApiReviewController.class);

    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** 可见状态：现行提交口径 APPROVED + 历史/实体默认口径 SHOW（缺一个就会丢数据） */
    private static final List<String> VISIBLE_STATUSES = List.of("APPROVED", "SHOW");

    /** 单条评价最多 3 张图（与小程序评价页 UI 一致） */
    private static final int MAX_IMAGES = 3;
    /** lc_review.images 列长度上限 */
    private static final int MAX_IMAGES_LENGTH = 500;
    /** 单次查询上限，防止商品页一次拉全量 */
    private static final int MAX_QUERY_ROWS = 50;
    /** 评价图片允许的扩展名 */
    private static final List<String> ALLOWED_IMAGE_EXT = List.of("jpg", "jpeg", "png", "webp");
    /** 评价图片大小上限 5MB */
    private static final long MAX_IMAGE_BYTES = 5L * 1024 * 1024;
    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyyMM");
    private static final DateTimeFormatter DATE_TEXT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final ReviewRepository reviewRepo;
    private final SpectacleOrderRepository orderRepo;
    /** 热门评价要展示「买了什么」，一次性批量取名用（m9，禁止 N+1） */
    private final MerchantProductRepository productRepo;

    /**
     * 评价图存储根目录。
     *
     * <p>与客服上传（CustomerServiceController）同一根目录；额外兼容启动参数
     * {@code -Dlenscabin.upload.dir=...}（生产 start_api.sh 用的就是它，
     * 且 ApiWebConfig 的 /uploads/** 静态映射也读它）。优先级：
     * {@code app.storage.upload-dir} → {@code lenscabin.upload.dir} → {@code ./uploads}。</p>
     */
    @Value("${app.storage.upload-dir:${lenscabin.upload.dir:./uploads}}")
    private String storageUploadDir;

    @Value("${app.storage.public-base-url:https://lenscabin.com/uploads}")
    private String publicBaseUrl;

    public ApiReviewController(ReviewRepository reviewRepo, SpectacleOrderRepository orderRepo,
                               MerchantProductRepository productRepo) {
        this.reviewRepo = reviewRepo;
        this.orderRepo = orderRepo;
        this.productRepo = productRepo;
    }

    /**
     * 旧接口：{@code GET /api/v1/reviews?productId=}。
     *
     * <p>2026-11-23（QA 回归 M7）：状态口径与商品页/首页统一走 {@link #VISIBLE_STATUSES}
     * （APPROVED + SHOW），否则新提交的评价在小程序旧调用路径上不可见。</p>
     */
    @GetMapping("/api/v1/reviews")
    public ResponseEntity<Map<String, Object>> list(@RequestParam Long productId) {
        Map<String, Object> r = new HashMap<>();
        r.put("success", true);
        List<Review> visible = reviewRepo.findByProductIdAndStatusInOrderByCreatedAtDesc(productId, VISIBLE_STATUSES);
        r.put("reviews", visible == null ? new ArrayList<>() : visible);
        return ResponseEntity.ok(r);
    }

    /**
     * GET /api/v1/reviews/product/{productId} — 商品评价列表 + 评分统计（小程序商品页使用）。
     *
     * <p>返回 {@code data:{reviews,total,avgRating,ratingDist}}，只吐 APPROVED / SHOW，
     * 按创建时间倒序，最多 50 条；{@code avgRating} 保留 1 位小数，
     * {@code ratingDist} 恒含 "1"~"5" 五个键（无数据时为 0，前端画柱状图不会缺柱）。</p>
     */
    @GetMapping("/api/v1/reviews/product/{productId}")
    public ResponseEntity<Map<String, Object>> productReviews(@PathVariable Long productId) {
        Map<String, Object> r = new LinkedHashMap<>();
        List<Review> all = reviewRepo.findByProductIdAndStatusInOrderByCreatedAtDesc(productId, VISIBLE_STATUSES);
        if (all == null) all = new ArrayList<>();

        // 星级分布（先铺满 5→1，保证键齐全）
        Map<String, Integer> ratingDist = new LinkedHashMap<>();
        for (int i = 5; i >= 1; i--) ratingDist.put(String.valueOf(i), 0);
        long ratingSum = 0L;
        int ratedCount = 0;
        for (Review rv : all) {
            Integer rating = rv.getRating();
            if (rating == null) continue;
            ratedCount++;
            ratingSum += rating;
            if (rating >= 1 && rating <= 5) {
                String key = String.valueOf(rating);
                ratingDist.put(key, ratingDist.get(key) + 1);
            }
        }

        List<Map<String, Object>> reviews = new ArrayList<>();
        int limit = Math.min(all.size(), MAX_QUERY_ROWS);
        for (int i = 0; i < limit; i++) {
            reviews.add(toReviewMap(all.get(i)));
        }

        BigDecimal avgRating = ratedCount == 0
                ? BigDecimal.ZERO.setScale(1, RoundingMode.HALF_UP)
                : BigDecimal.valueOf(ratingSum).divide(BigDecimal.valueOf(ratedCount), 1, RoundingMode.HALF_UP);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("reviews", reviews);
        data.put("total", all.size());
        data.put("avgRating", avgRating.doubleValue());
        data.put("ratingDist", ratingDist);
        r.put("success", true);
        r.put("data", data);
        return ResponseEntity.ok(r);
    }

    /**
     * GET /api/v1/reviews/hot?limit=6[&storeId=1] — 热门好评（有文字内容的 APPROVED/SHOW，按时间倒序）。
     *
     * <p>返回 {@code data:[{id,userNickname,rating,content,images,createdAt,productId}]}，
     * 供首页/商品页「真实评价」模块使用。{@code storeId} 传了才按 {@code site_id} 过滤。</p>
     */
    @GetMapping("/api/v1/reviews/hot")
    public ResponseEntity<Map<String, Object>> hotReviews(@RequestParam(defaultValue = "6") int limit,
                                                          @RequestParam(required = false) Long storeId) {
        Map<String, Object> r = new LinkedHashMap<>();
        int size = Math.max(1, Math.min(limit, MAX_QUERY_ROWS));
        List<Review> source = storeId == null
                ? reviewRepo.findAllByOrderByCreatedAtDesc()
                : reviewRepo.findBySiteIdOrderByCreatedAtDesc(storeId);
        List<Map<String, Object>> data = new ArrayList<>();
        if (source != null) {
            for (Review rv : source) {
                // 注意：List.of(...).contains(null) 会抛 NPE，必须先判 null 再比对状态
                String st = rv.getStatus();
                if (st == null || !VISIBLE_STATUSES.contains(st)) continue;
                // 只要「有文字」的评价：纯星级评价做成卡片没内容可展示
                if (rv.getContent() == null || rv.getContent().trim().isEmpty()) continue;
                data.add(toReviewMap(rv));
                if (data.size() >= size) break;
            }
        }
        // 2026-11-23（QA 回归 m9）：首页好评卡片要展示「买了什么」，这里一次性批量取名。
        // 只发一条 IN 查询（findAllById），绝不按条 findById —— 首页 6 卡 × N 条评价会打爆连接池。
        fillProductNames(data);
        r.put("success", true);
        r.put("data", data);
        return ResponseEntity.ok(r);
    }

    /**
     * 给评价 Map 列表批量补 {@code productName}（m9）。
     *
     * <p>取名失败（表不存在 / 商品已删除）只降级为空串，不能让首页「真实评价」模块整块挂掉。</p>
     */
    private void fillProductNames(List<Map<String, Object>> rows) {
        if (rows == null || rows.isEmpty()) return;
        Set<Long> ids = new LinkedHashSet<>();
        for (Map<String, Object> row : rows) {
            Object pid = row.get("productId");
            if (pid instanceof Long id && id > 0L) ids.add(id);
        }
        if (ids.isEmpty()) return;
        Map<Long, String> nameMap = new HashMap<>();
        try {
            for (MerchantProduct p : productRepo.findAllById(ids)) {
                if (p != null && p.getId() != null && p.getName() != null) {
                    nameMap.put(p.getId(), p.getName());
                }
            }
        } catch (Exception e) {
            log.warn("[Review] 评价商品名批量查询失败，降级为空: {}", e.getMessage());
        }
        for (Map<String, Object> row : rows) {
            Object pid = row.get("productId");
            String name = (pid instanceof Long id) ? nameMap.get(id) : null;
            row.put("productName", name == null ? "" : name);
        }
    }

    /**
     * POST /api/v1/reviews/upload（multipart {@code file}）— 评价图片上传。
     *
     * <p>落 {@code <upload-dir>/review/yyyyMM/xxx.jpg}，返回
     * {@code {success:true,data:{url:"https://lenscabin.com/uploads/review/202611/xxx.jpg"}}}。
     * 只允许 jpg/jpeg/png/webp，单文件 ≤ 5MB。</p>
     */
    @PostMapping("/api/v1/reviews/upload")
    public ResponseEntity<Map<String, Object>> upload(@RequestParam("file") MultipartFile file) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            if (file == null || file.isEmpty()) {
                r.put("success", false);
                r.put("message", "请选择要上传的图片");
                return ResponseEntity.ok(r);
            }
            if (file.getSize() > MAX_IMAGE_BYTES) {
                r.put("success", false);
                r.put("message", "图片不能超过5MB");
                return ResponseEntity.ok(r);
            }
            String ext = resolveImageExt(file);
            if (ext == null) {
                r.put("success", false);
                r.put("message", "只支持 jpg/jpeg/png/webp 格式的图片");
                return ResponseEntity.ok(r);
            }

            String month = LocalDate.now().format(MONTH_FMT);
            // 绝对路径落盘：MultipartFile.transferTo(相对路径) 在部分容器里会按临时目录解析，
            // 图片会被写到意想不到的地方（URL 却指向 uploads/），这里显式 absolute 规避。
            Path dir = Paths.get(storageUploadDir, "review", month).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            String filename = "review_" + System.currentTimeMillis() + "_" + (System.nanoTime() % 1000) + "." + ext;
            Path target = dir.resolve(filename);
            file.transferTo(target.toFile());

            String url = publicBaseUrl + "/review/" + month + "/" + filename;
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("url", url);
            r.put("success", true);
            r.put("data", data);
            log.info("[Review] 评价图片上传成功 url={} size={} path={}", url, file.getSize(), target);
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            log.error("[Review] 评价图片上传失败", e);
            r.put("success", false);
            r.put("message", "上传失败，请稍后重试");
            return ResponseEntity.ok(r);
        }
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
        // 2026-11-23（D7）：支持图片。三种形态（JSON 数组串 / 逗号分隔串 / List）统一归一化，
        // 最多 3 张、总长 ≤ 500，超限静默裁剪 —— 顾客上传体验不能因为一张超长 URL 直接失败。
        String images = normalizeImages(body.get("images"));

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
            review.setImages(images);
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

    /**
     * 该订单是否已评价（防重复提交）。
     *
     * <p>2026-11-23（QA 回归 M6）：旧实现是「同一顾客 + 同一商品 + 24h 内」——
     * 24h 之内的第二张订单会被误判成「已评价」（评不了），24h 之后同一张订单又能重复提交刷评。
     * 现在走<b>订单维度</b>：{@code lc_review} 没有 order_no 列（生产 ddl-auto=validate 不能加列），
     * 由 {@link ReviewRepository#findByUserIdAndProductIdOrderByCreatedAtDesc(Long, Long)}
     * 取 (userId, productId) 的评价，只认「评价时间 ≥ 本单下单时间」的那条 ——
     * 本单之前的旧评价是上一张订单留下的，不能拦住复购订单评价。</p>
     *
     * <p>兜底：订单缺 memberId / frameId / createdAt（历史脏数据）时退回原 24h 窗口判断，
     * 不能因为一条脏订单把评价入口彻底堵死，也不会 NPE。</p>
     */
    private boolean alreadyRated(SpectacleOrder o) {
        Long uid = o.getMemberId();
        Long pid = o.getFrameId();
        LocalDateTime orderCreatedAt = o.getCreatedAt();
        if (uid != null && uid > 0L && pid != null && pid > 0L && orderCreatedAt != null) {
            List<Review> exists = reviewRepo.findByUserIdAndProductIdOrderByCreatedAtDesc(uid, pid);
            // 评价时间不早于本单下单时间 → 视为本单已评；更早的属于上一张订单，放行
            return exists != null && exists.stream().anyMatch(rv ->
                    rv.getCreatedAt() != null && !rv.getCreatedAt().isBefore(orderCreatedAt));
        }
        Long safeUid = uid == null ? 0L : uid;
        Long safePid = pid == null ? 0L : pid;
        LocalDateTime since = LocalDateTime.now().minusHours(24);
        return reviewRepo.findByUserIdOrderByCreatedAtDesc(safeUid).stream()
                .anyMatch(rv -> safePid.equals(rv.getProductId())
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

    /**
     * Review → 前端字段（小程序评价列表/热门评价共用）。
     *
     * <p>{@code createdAt} 给 ISO-8601 字符串（iOS 端 {@code new Date()} 能解析，
     * {@code yyyy-MM-dd HH:mm} 在 iOS 上会 Invalid Date），另外附 {@code createdAtText}
     * 给需要直接展示的卡片用。</p>
     */
    private Map<String, Object> toReviewMap(Review rv) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", rv.getId());
        m.put("userNickname", rv.getUserNickname() == null || rv.getUserNickname().isEmpty()
                ? "匿名顾客" : rv.getUserNickname());
        m.put("rating", rv.getRating());
        m.put("content", rv.getContent());
        m.put("images", rv.getImages());
        m.put("imageList", splitImages(rv.getImages()));
        m.put("lensType", rv.getLensType());
        m.put("refractiveIndex", rv.getRefractiveIndex());
        m.put("merchantReply", rv.getMerchantReply());
        m.put("createdAt", rv.getCreatedAt() == null ? null : rv.getCreatedAt().toString());
        m.put("createdAtText", rv.getCreatedAt() == null ? "" : rv.getCreatedAt().format(DATE_TEXT_FMT));
        m.put("productId", rv.getProductId());
        return m;
    }

    /**
     * 把前端传来的 images 归一化成逗号分隔字符串（写 lc_review.images）。
     *
     * <p>兼容三种形态：JSON 数组字符串（{@code ["a","b"]}）、逗号分隔字符串（{@code a,b}）、List。
     * 规则：最多 {@value #MAX_IMAGES} 张、总长 ≤ {@value #MAX_IMAGES_LENGTH}，超出部分静默丢弃；
     * 单张 URL 本身超长（脏数据）也直接丢弃 —— 宁可少一张图，也不能让整条评价写入失败。</p>
     */
    private String normalizeImages(Object raw) {
        if (raw == null) return null;
        List<String> candidates = new ArrayList<>();
        if (raw instanceof Collection<?> col) {
            for (Object item : col) {
                if (item != null) candidates.add(String.valueOf(item));
            }
        } else {
            String text = String.valueOf(raw).trim();
            if (text.isEmpty() || "null".equalsIgnoreCase(text)) return null;
            if (text.startsWith("[")) {
                try {
                    JsonNode arr = MAPPER.readTree(text);
                    if (arr != null && arr.isArray()) {
                        for (JsonNode node : arr) candidates.add(node.asText(""));
                    }
                } catch (Exception pe) {
                    // JSON 解析失败 → 退回按逗号切，不能因为格式不规范丢掉顾客的图
                    for (String part : text.split(",")) candidates.add(part);
                }
            } else {
                for (String part : text.split(",")) candidates.add(part);
            }
        }

        StringBuilder sb = new StringBuilder();
        int kept = 0;
        for (String candidate : candidates) {
            if (candidate == null) continue;
            String url = candidate.trim().replace("\"", "");
            if (url.isEmpty()) continue;
            if (url.length() >= MAX_IMAGES_LENGTH) continue;
            if (kept >= MAX_IMAGES) break;
            int extra = (sb.length() == 0 ? 0 : 1) + url.length();
            if (sb.length() + extra > MAX_IMAGES_LENGTH) break;
            if (sb.length() > 0) sb.append(',');
            sb.append(url);
            kept++;
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /** images 逗号分隔串 → List（给前端直接渲染用） */
    private List<String> splitImages(String images) {
        List<String> list = new ArrayList<>();
        if (images == null || images.trim().isEmpty()) return list;
        for (String part : images.split(",")) {
            String url = part.trim();
            if (!url.isEmpty()) list.add(url);
        }
        return list;
    }

    /** 解析上传图片的扩展名；不合法返回 null（只允许 jpg/jpeg/png/webp） */
    private String resolveImageExt(MultipartFile file) {
        String original = file.getOriginalFilename();
        if (original != null) {
            int idx = original.lastIndexOf('.');
            if (idx >= 0 && idx < original.length() - 1) {
                String ext = original.substring(idx + 1).toLowerCase(Locale.ROOT);
                if (ALLOWED_IMAGE_EXT.contains(ext)) {
                    return "jpeg".equals(ext) ? "jpg" : ext;
                }
            }
        }
        String contentType = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (contentType.contains("jpeg")) return "jpg";
        if (contentType.contains("png")) return "png";
        if (contentType.contains("webp")) return "webp";
        return null;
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

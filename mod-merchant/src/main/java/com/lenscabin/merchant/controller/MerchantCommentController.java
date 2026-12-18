package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Review;
import com.lenscabin.common.repository.ReviewRepository;
import com.lenscabin.common.util.ListStats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 门店后台 — 评论管理。
 *
 * <p><b>2026-11-23 按 {@code lc_review} 重写（端到端验收缺陷 D7）</b>：</p>
 * <ul>
 *   <li>旧实现注入 {@code SocialCommentRepository} 读 {@code lc_social_comment}（本地 0 行），
 *       而模板 {@code templates/merchant/comments.html} 本来就是按 {@code lc_review} 的字段
 *       （userNickname / rating / content / images / status / lensType / refractiveIndex / createdAt）
 *       写的 —— 于是页面永远「评论总数 0」，筛选/分页属性也没传，页脚显示「第 1 / 0 页」；</li>
 *   <li>模板里 {@code /merchant/comments/reply/{id}} 的回复端点原挂在已废弃的
 *       {@code MerchantReviewController} 上，两套实现并存容易再退化，现在统一收口到本类。</li>
 * </ul>
 *
 * <p><b>为什么用 JdbcTemplate 而不是 ReviewRepository：</b>筛选条件全是动态组合
 * （状态/星级/镜片/折射率/验光/关键词/日期区间），JPA 要为此拼无数个派生方法名或写 Specification；
 * 本模块已有 JdbcTemplate 惯例（见 {@code MerchantGeoController}），且<b>刻意不新建 JPA 实体</b>，
 * 避免 {@code ddl-auto=update} 在生产反向改表。</p>
 *
 * <p><b>状态口径：</b>C 端提交写 {@code APPROVED}，实体默认值与历史数据是 {@code SHOW}，
 * 两者都表示「已展示」；隐藏统一写 {@code HIDDEN}。</p>
 *
 * <p><b>门店隔离：</b>该后台为单店/超管视角，维持原有行为不做 siteId 强制过滤
 * （不在此处引入新的鉴权体系）。</p>
 */
@Controller
@RequestMapping("/merchant/comments")
public class MerchantCommentController {

    private static final Logger log = LoggerFactory.getLogger(MerchantCommentController.class);

    /** 可见状态集合：APPROVED（现行写入）+ SHOW（历史/实体默认） */
    private static final List<String> VISIBLE_STATUSES = List.of("SHOW", "APPROVED");

    /** 列表查询：用 SELECT * + 列名探测，避免历史表缺列（如 merchant_reply）时整页 500 */
    private static final String SELECT_SQL = "SELECT * FROM lc_review";

    private static final String TABLE = "lc_review";

    private final JdbcTemplate jdbc;
    private final ReviewRepository reviewRepo;

    public MerchantCommentController(JdbcTemplate jdbc, ReviewRepository reviewRepo) {
        this.jdbc = jdbc;
        this.reviewRepo = reviewRepo;
    }

    /**
     * 评论列表（筛选 + 分页）。
     *
     * <p>必须回填的 model 属性全部是模板已引用的：reviews / total / totalComments /
     * showCount / hiddenCount / page / pages / size / currentType / pageTitle + 各筛选项。</p>
     */
    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(required = false) Integer rating,
                       @RequestParam(required = false) String lensType,
                       @RequestParam(required = false) String refractiveIndex,
                       @RequestParam(required = false) String hasPrescriptionService,
                       @RequestParam(required = false) String keyword,
                       @RequestParam(required = false) String startDate,
                       @RequestParam(required = false) String endDate,
                       @RequestParam(defaultValue = "1") int page,
                       @RequestParam(defaultValue = "10") int size,
                       Model model) {

        // ---- 参数归一化（脏参数不炸页面，退回默认值）----
        int safeSize = (size < 1 || size > 1000) ? 10 : size;
        int safePage = page < 1 ? 1 : page;
        String fStatus = blankToNull(status);
        String fLensType = blankToNull(lensType);
        String fRefractive = blankToNull(refractiveIndex);
        String fHasRx = blankToNull(hasPrescriptionService);
        String fKeyword = blankToNull(keyword);
        Integer fRating = (rating != null && rating >= 1 && rating <= 5) ? rating : null;
        LocalDateTime fStart = parseStart(startDate);
        LocalDateTime fEnd = parseEnd(endDate);

        List<Object> args = new ArrayList<>();
        String where = buildWhere(fStatus, fRating, fLensType, fRefractive, fHasRx, fKeyword, fStart, fEnd, args);

        // ---- 统计（任一 SQL 失败都不阻断页面渲染，只降级为 0）----
        long total = 0L;
        long totalComments = 0L;
        long showCount = 0L;
        long hiddenCount = 0L;
        String avgRating = "-";
        try {
            total = countBy("SELECT COUNT(*) FROM " + TABLE + where, args);
            totalComments = countBy("SELECT COUNT(*) FROM " + TABLE, List.of());
            showCount = countBy("SELECT COUNT(*) FROM " + TABLE + " WHERE status IN ('SHOW','APPROVED')", List.of());
            hiddenCount = countBy("SELECT COUNT(*) FROM " + TABLE + " WHERE status = 'HIDDEN'", List.of());
            Double avg = jdbc.queryForObject("SELECT AVG(rating) FROM " + TABLE + " WHERE rating IS NOT NULL", Double.class);
            if (avg != null && !avg.isNaN()) {
                avgRating = String.format(Locale.ROOT, "%.1f", avg);
            }
        } catch (Exception e) {
            log.warn("[MerchantComment] 评论统计查询失败，降级为 0: {}", e.getMessage());
        }

        // ---- 分页边界 ----
        int pages = (int) Math.ceil((double) total / safeSize);
        if (pages < 1) pages = 1;
        if (safePage > pages) safePage = pages;

        // ---- 当页数据 ----
        List<Map<String, Object>> reviews = new ArrayList<>();
        try {
            List<Object> pageArgs = new ArrayList<>(args);
            pageArgs.add(safeSize);
            pageArgs.add((safePage - 1) * safeSize);
            // 显式转型到 ResultSetExtractor：jdbc.query(String, Object[], RowCallbackHandler)
            // 与 jdbc.query(String, Object[], ResultSetExtractor<T>) 在本写法下重载二义，
            // javac 会报 reference to query is ambiguous（QA 回归 BLOCKER）。
            reviews = jdbc.query(
                    SELECT_SQL + where + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                    pageArgs.toArray(),
                    (ResultSetExtractor<List<Map<String, Object>>>) rs -> extractRows(rs));
        } catch (Exception e) {
            log.warn("[MerchantComment] 评论分页查询失败 orderBy=created_at desc: {}", e.getMessage());
            // 兜底：部分历史库 created_at 可能为 NULL，去掉排序再试一次
            try {
                List<Object> pageArgs = new ArrayList<>(args);
                pageArgs.add(safeSize);
                pageArgs.add((safePage - 1) * safeSize);
                reviews = jdbc.query(
                        SELECT_SQL + where + " ORDER BY id DESC LIMIT ? OFFSET ?",
                        pageArgs.toArray(),
                        (ResultSetExtractor<List<Map<String, Object>>>) rs -> extractRows(rs));
            } catch (Exception ex) {
                log.warn("[MerchantComment] 评论分页兜底查询仍失败: {}", ex.getMessage());
            }
        }

        // ---- model（模板引用的属性一个都不能少）----
        model.addAttribute("reviews", reviews);
        // 兼容旧模板变量名（历史版本用过 comments）
        model.addAttribute("comments", reviews);
        model.addAttribute("total", total);
        model.addAttribute("totalComments", totalComments);
        model.addAttribute("showCount", showCount);
        model.addAttribute("hiddenCount", hiddenCount);
        model.addAttribute("avgRating", avgRating);
        // 指标卡（2026-12-17 列表页标准块）：口径为全量评论（totalComments/showCount/hiddenCount/avgRating
        // 都是整表聚合，不随下方筛选条件变化），与筛后的当前页条数 ${total} 区分开。
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("评论总数", totalComments),
                ListStats.stat("平均评分", avgRating, "accent"),
                ListStats.stat("已展示", showCount, "ok"),
                ListStats.stat("已隐藏", hiddenCount, "warn")
        ));
        model.addAttribute("page", safePage);
        model.addAttribute("pages", pages);
        model.addAttribute("size", safeSize);
        model.addAttribute("currentType", "REVIEW");
        model.addAttribute("pageTitle", "评论管理");
        // 筛选回填
        model.addAttribute("status", fStatus == null ? "" : fStatus);
        model.addAttribute("rating", fRating);
        model.addAttribute("lensType", fLensType == null ? "" : fLensType);
        model.addAttribute("refractiveIndex", fRefractive == null ? "" : fRefractive);
        model.addAttribute("hasPrescriptionService", fHasRx == null ? "" : fHasRx);
        model.addAttribute("keyword", fKeyword == null ? "" : fKeyword);
        model.addAttribute("startDate", startDate == null ? "" : startDate);
        model.addAttribute("endDate", endDate == null ? "" : endDate);
        return "comments";
    }

    /**
     * 展示 / 隐藏切换。
     *
     * <p>APPROVED 或 SHOW → HIDDEN；其余（含 HIDDEN）→ APPROVED。
     * 走 ReviewRepository，{@code @PreUpdate} 会顺带刷新 updatedAt。</p>
     */
    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        try {
            var opt = reviewRepo.findById(id);
            if (opt.isEmpty()) {
                ra.addFlashAttribute("error", "评论不存在或已被删除");
                return "redirect:/merchant/comments";
            }
            Review review = opt.get();
            String current = review.getStatus() == null ? "" : review.getStatus().trim().toUpperCase(Locale.ROOT);
            boolean visible = VISIBLE_STATUSES.contains(current);
            review.setStatus(visible ? "HIDDEN" : "APPROVED");
            reviewRepo.save(review);
            ra.addFlashAttribute("success", visible ? "评论已隐藏" : "评论已展示");
        } catch (Exception e) {
            log.warn("[MerchantComment] 切换评论状态失败 id={}", id, e);
            ra.addFlashAttribute("error", "状态切换失败：" + e.getMessage());
        }
        return "redirect:/merchant/comments";
    }

    /**
     * 商家回复（模板 replyForm 提交 {@code reply}；同时兼容 {@code merchantReply} 字段名）。
     */
    @PostMapping("/reply/{id}")
    public String reply(@PathVariable Long id,
                        @RequestParam(value = "reply", required = false) String reply,
                        @RequestParam(value = "merchantReply", required = false) String merchantReply,
                        RedirectAttributes ra) {
        String text = blankToNull(reply) != null ? reply.trim() : blankToNull(merchantReply);
        if (text == null) {
            ra.addFlashAttribute("error", "回复内容不能为空");
            return "redirect:/merchant/comments";
        }
        if (text.length() > 500) text = text.substring(0, 500);
        try {
            var opt = reviewRepo.findById(id);
            if (opt.isEmpty()) {
                ra.addFlashAttribute("error", "评论不存在或已被删除");
                return "redirect:/merchant/comments";
            }
            Review review = opt.get();
            review.setMerchantReply(text);
            review.setMerchantReplyAt(LocalDateTime.now());
            reviewRepo.save(review);
            ra.addFlashAttribute("success", "回复已保存");
        } catch (Exception e) {
            log.warn("[MerchantComment] 保存评论回复失败 id={}", id, e);
            ra.addFlashAttribute("error", "回复保存失败：" + e.getMessage());
        }
        return "redirect:/merchant/comments";
    }

    /* ============================ 内部工具 ============================ */

    /**
     * 拼动态 WHERE（列名全部用 lc_review 的下划线列名，参数走占位符防注入）。
     *
     * <p>状态特例：模板下拉只有「已展示 / 已隐藏」，其中「已展示」必须同时命中
     * 历史 SHOW 与现行 APPROVED，否则选了「已展示」会查到 0 条。</p>
     */
    private String buildWhere(String status, Integer rating, String lensType, String refractiveIndex,
                              String hasPrescriptionService, String keyword,
                              LocalDateTime start, LocalDateTime end, List<Object> args) {
        StringBuilder sb = new StringBuilder(" WHERE 1=1");
        if (status != null) {
            if ("HIDDEN".equalsIgnoreCase(status)) {
                sb.append(" AND status = ?");
                args.add("HIDDEN");
            } else if ("SHOW".equalsIgnoreCase(status) || "APPROVED".equalsIgnoreCase(status)) {
                sb.append(" AND status IN ('SHOW','APPROVED')");
            } else {
                sb.append(" AND status = ?");
                args.add(status);
            }
        }
        if (rating != null) {
            sb.append(" AND rating = ?");
            args.add(rating);
        }
        if (lensType != null) {
            sb.append(" AND lens_type = ?");
            args.add(lensType);
        }
        if (refractiveIndex != null) {
            sb.append(" AND refractive_index = ?");
            args.add(refractiveIndex);
        }
        if (hasPrescriptionService != null) {
            boolean yes = "YES".equalsIgnoreCase(hasPrescriptionService)
                    || "1".equals(hasPrescriptionService)
                    || "true".equalsIgnoreCase(hasPrescriptionService);
            sb.append(" AND has_prescription_service = ?");
            args.add(yes ? 1 : 0);
        }
        if (keyword != null) {
            sb.append(" AND (content LIKE ? OR user_nickname LIKE ?)");
            String like = "%" + keyword + "%";
            args.add(like);
            args.add(like);
        }
        if (start != null) {
            sb.append(" AND created_at >= ?");
            args.add(Timestamp.valueOf(start));
        }
        if (end != null) {
            sb.append(" AND created_at <= ?");
            args.add(Timestamp.valueOf(end));
        }
        return sb.toString();
    }

    private long countBy(String sql, List<Object> args) {
        Long n = jdbc.queryForObject(sql, Long.class, args.toArray());
        return n == null ? 0L : n;
    }

    /**
     * 把整个 ResultSet 读成模板可用的 Map 列表。
     *
     * <p>列名集合只探测一次（每行重复探测纯属浪费），缺列时对应键取 null ——
     * 生产库的 lc_review 是历史表，merchant_reply / lens_type 这类后加列不保证每套环境都有，
     * 页面不能因为少一列就整页 500。</p>
     */
    private List<Map<String, Object>> extractRows(ResultSet rs) throws SQLException {
        List<Map<String, Object>> rows = new ArrayList<>();
        Set<String> cols = null;
        while (rs.next()) {
            if (cols == null) cols = columnNames(rs);
            rows.add(mapRow(rs, cols));
        }
        return rows;
    }

    private Set<String> columnNames(ResultSet rs) throws SQLException {
        Set<String> cols = new HashSet<>();
        java.sql.ResultSetMetaData md = rs.getMetaData();
        for (int i = 1; i <= md.getColumnCount(); i++) {
            String label = md.getColumnLabel(i);
            if (label != null) cols.add(label.toLowerCase(Locale.ROOT));
        }
        return cols;
    }

    /**
     * 单行 → Map（键名用驼峰，与模板 {@code r.userNickname / r.createdAt} 等对应）。
     *
     * <p>两处类型要点：{@code createdAt} / {@code merchantReplyAt} 必须是 {@link LocalDateTime}
     * （模板用 {@code #temporals.format} 格式化，塞 {@link Timestamp} 会直接抛模板异常）；
     * {@code images} 保留原始逗号分隔字符串（模板用 {@code #strings.arraySplit} 自己切）。</p>
     */
    private Map<String, Object> mapRow(ResultSet rs, Set<String> cols) throws SQLException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", toLong(value(rs, cols, "id")));
        m.put("siteId", toLong(value(rs, cols, "site_id")));
        m.put("productId", toLong(value(rs, cols, "product_id")));
        m.put("userId", toLong(value(rs, cols, "user_id")));
        m.put("userNickname", toText(value(rs, cols, "user_nickname")));
        m.put("rating", toInteger(value(rs, cols, "rating")));
        m.put("content", toText(value(rs, cols, "content")));
        m.put("images", toText(value(rs, cols, "images")));
        m.put("status", toText(value(rs, cols, "status")));
        m.put("lensType", toText(value(rs, cols, "lens_type")));
        m.put("refractiveIndex", toText(value(rs, cols, "refractive_index")));
        m.put("hasPrescriptionService", toBoolean(value(rs, cols, "has_prescription_service")));
        m.put("merchantReply", toText(value(rs, cols, "merchant_reply")));
        m.put("merchantReplyAt", toLocalDateTime(value(rs, cols, "merchant_reply_at")));
        m.put("createdAt", toLocalDateTime(value(rs, cols, "created_at")));
        return m;
    }

    /** 取列值；列不存在返回 null */
    private Object value(ResultSet rs, Set<String> cols, String column) throws SQLException {
        if (cols == null || !cols.contains(column)) return null;
        return rs.getObject(column);
    }

    private String toText(Object v) {
        return v == null ? null : String.valueOf(v);
    }

    private Long toLong(Object v) {
        if (v instanceof Number n) return n.longValue();
        if (v == null) return null;
        try {
            return Long.valueOf(String.valueOf(v));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Integer toInteger(Object v) {
        if (v instanceof Number n) return n.intValue();
        if (v == null) return null;
        try {
            return Integer.valueOf(String.valueOf(v).trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Boolean toBoolean(Object v) {
        if (v instanceof Boolean b) return b;
        if (v instanceof Number n) return n.intValue() != 0;
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        if ("1".equals(s) || "true".equalsIgnoreCase(s)) return Boolean.TRUE;
        if ("0".equals(s) || "false".equalsIgnoreCase(s)) return Boolean.FALSE;
        return null;
    }

    private LocalDateTime toLocalDateTime(Object v) {
        if (v instanceof LocalDateTime ldt) return ldt;
        if (v instanceof Timestamp ts) return ts.toLocalDateTime();
        if (v instanceof java.util.Date d) return LocalDateTime.ofInstant(d.toInstant(), java.time.ZoneId.systemDefault());
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) return null;
        try {
            // 兼容 "2026-11-23 10:00:00" 与 ISO "2026-11-23T10:00:00"
            String normalized = s.replace(' ', 'T');
            if (normalized.length() == 10) normalized = normalized + "T00:00:00";
            return LocalDateTime.parse(normalized);
        } catch (Exception e) {
            return null;
        }
    }

    private String blankToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    /** 开始日期 → 当天 00:00:00 */
    private LocalDateTime parseStart(String s) {
        LocalDate d = parseDate(s);
        return d == null ? null : d.atStartOfDay();
    }

    /** 结束日期 → 当天 23:59:59（闭区间，否则选同一天起止会查不到数据） */
    private LocalDateTime parseEnd(String s) {
        LocalDate d = parseDate(s);
        return d == null ? null : d.atTime(23, 59, 59);
    }

    private LocalDate parseDate(String s) {
        String t = blankToNull(s);
        if (t == null) return null;
        try {
            return LocalDate.parse(t, DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        } catch (Exception e) {
            log.debug("[MerchantComment] 日期参数非法，忽略: {}", t);
            return null;
        }
    }
}

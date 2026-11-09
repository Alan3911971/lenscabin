package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.FirstOrderDiscount;
import com.lenscabin.common.entity.MultiDiscount;
import com.lenscabin.common.repository.FirstOrderDiscountRepository;
import com.lenscabin.common.repository.MultiDiscountRepository;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App「折扣」屏接口（2026-11-09 新建，第 2 批第 12 屏）
 *
 * <p>一个屏两个页签，两张完全不同的表，<b>成熟度差得很远</b>，所以这里必须把差别讲清楚，
 * 不能让门店以为「配了就生效」：
 *
 * <ul>
 *   <li><b>多副折扣</b>（{@code lc_multi_discount}）：<b>只读</b>。全仓只有
 *       {@code MerchantBoardStatsController} 在数它的规则条数，<b>开单与结算代码从不读这张表</b>
 *       （{@code grep -rn "MultiDiscount" --include=*.java} 只有实体/仓储/后台 CRUD/大屏计数四处）。
 *       也就是说门店在这里配多少档都不会影响一笔成交。因此本接口<b>不提供写</b>——
 *       给一个改了不生效的开关，比不给更糟（门店会以为活动已经在跑）。
 *       生产实测 2026-11-09：{@code lc_multi_discount} <b>0 行</b>。前端必须呈现为空态而不是假阶梯。</li>
 *   <li><b>首单折扣</b>（{@code lc_first_order_discount}）：<b>真生效</b>，链路是
 *       {@code ApiOrderController}（线上商城）与 {@code OrderService}（门店开单）两处都读它，
 *       判定条件 = {@code enabled=1} 且（{@code endTime} 为空 或 未过期），与
 *       {@code MerchantMarketingFirstOrderController.isActive()} 逐字一致。所以提供写。</li>
 * </ul>
 *
 * <p><b>「生效中」不许写死</b>：生产 2026-11-09 实测该店 {@code enabled=1} 但
 * {@code end_time=2026-10-31 23:59}，<b>已过期 9 天</b>，{@code isActive()} 返回 false。
 * 预览稿里那句「生效中 · 截止 2026-12-31」是假数据。本接口返回三态
 * {@code ACTIVE / DISABLED / EXPIRED / UNSET} 与一句可读原因，前端只渲染服务端给的状态，
 * 不自己拼「生效中」。
 *
 * <p><b>命中量只能用真实字段算</b>：首单折扣取
 * {@code lc_spectacle_order.first_order_discount > 0} 的笔数与金额之和；
 * 多副折扣订单表里<b>没有任何字段</b>记录它，结算也没接入，所以返回 {@code null}
 * 并附 {@code reason}，前端显示「—」。绝不用 0 冒充「查过了没有」——
 * 「没数据源」和「有数据源且为 0」是两件事，混了门店会以为规则真的没被用过。
 */
@RestController
@RequestMapping("/merchant/api/app")
public class MerchantAppDiscountController {

    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    /** 与 MerchantMarketingFirstOrderController 的入参格式一致（PC 后台就是收这个格式） */
    private static final DateTimeFormatter DT_IN = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    /** 首单折扣命中口径与财务口径无关，只看订单自己的让利字段，避免把「应收」和「让利」混起来 */
    private static final String FIRST_HIT_SQL =
            "SELECT COUNT(*) AS n, IFNULL(SUM(first_order_discount), 0) AS amt"
                    + " FROM lc_spectacle_order"
                    + " WHERE store_id = ? AND first_order_discount IS NOT NULL AND first_order_discount > 0";

    private final JdbcTemplate jdbc;
    private final MultiDiscountRepository multiRepo;
    private final FirstOrderDiscountRepository firstRepo;

    public MerchantAppDiscountController(JdbcTemplate jdbc,
                                         MultiDiscountRepository multiRepo,
                                         FirstOrderDiscountRepository firstRepo) {
        this.jdbc = jdbc;
        this.multiRepo = multiRepo;
        this.firstRepo = firstRepo;
    }

    /**
     * 折扣配置总览（多副折扣阶梯 + 首单折扣配置 + 两者的真实命中量）
     * GET /merchant/api/app/discounts
     *
     * <p>一次给全，因为两个页签在同一个屏里，切页签不该再打一次请求
     * （店员现场网络是 4G，切一下就转圈很烦）。
     */
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    @GetMapping("/discounts")
    public Map<String, Object> discounts() {
        Long storeId = requireStore();

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("storeId", storeId);

        // ---------- 多副折扣：只读阶梯 ----------
        List<MultiDiscount> rows = multiRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        List<Map<String, Object>> list = new ArrayList<>();
        int active = 0;
        for (MultiDiscount d : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", d.getId());
            m.put("count", d.getCount());
            m.put("unit", d.getUnit() == null || d.getUnit().trim().isEmpty() ? "副" : d.getUnit());
            m.put("discountPercent", d.getDiscountPercent());
            m.put("percentCn", percentCn(d.getDiscountPercent()));
            m.put("status", d.getStatus());
            m.put("active", "ACTIVE".equalsIgnoreCase(d.getStatus()));
            m.put("createdAt", d.getCreatedAt() == null ? null : d.getCreatedAt().format(DT));
            list.add(m);
            if ("ACTIVE".equalsIgnoreCase(d.getStatus())) active++;
        }

        Map<String, Object> multi = new LinkedHashMap<>();
        multi.put("total", rows.size());
        multi.put("activeCount", active);
        multi.put("list", list);
        // 这两个字段是「为什么这屏只能看不能改」的依据，写进响应体而不是只写在注释里 ——
        // 以后谁给这张表接了结算，把这个 false 改掉时会看见这两行。
        multi.put("settlementWired", false);
        multi.put("settlementNote", "开单与结算代码没有读这张表，配了不会影响成交金额");
        r.put("multi", multi);

        // ---------- 首单折扣：真配置 ----------
        FirstOrderDiscount cfg = firstRepo.findFirstByStoreId(storeId).orElse(null);
        r.put("first", buildFirst(cfg, storeId));

        // ---------- 命中量 ----------
        Map<String, Object> hits = new LinkedHashMap<>();
        Map<String, Object> row = jdbc.queryForMap(FIRST_HIT_SQL, storeId);
        Object n = row.get("n");
        Object amt = row.get("amt");
        hits.put("firstOrders", n == null ? 0L : ((Number) n).longValue());
        hits.put("firstAmount", amt == null ? BigDecimal.ZERO : new BigDecimal(String.valueOf(amt)));
        // 多副折扣：订单表没有对应字段 + 结算未接入 ⇒ 无法统计。给 null 不给 0。
        hits.put("multiOrders", null);
        hits.put("multiReason", "订单表没有多副折扣字段，结算也未接入，无法统计命中订单");
        r.put("hits", hits);

        return r;
    }

    /**
     * 保存首单折扣配置
     * PUT /merchant/api/app/discounts/first-order
     *
     * <p>body: {@code {enabled, discountRate, endTime, noticeEnabled, noticeText}}
     * <ul>
     *   <li>{@code discountRate} 0.01~0.99（0.80 = 8 折）。填 80 会被拒 —— 与 PC 后台同一规则，
     *       不在这里放宽。</li>
     *   <li>{@code endTime} 形如 {@code 2026-12-31T23:59}，传空串或 null = 长期有效。</li>
     *   <li>{@code noticeText} 超 200 字截断（表字段长度），与 PC 后台一致。</li>
     * </ul>
     *
     * <p><b>先全量校验再落库</b>（类注释铁律，App 写接口统一要求）：本方法在解析与校验
     * 全部通过之后才第一次碰实体，任一处不合法直接抛 {@link IllegalArgumentException}，
     * 由全局异常处理返回错误，不会留下「改了一半」的配置。
     */
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    @PutMapping("/discounts/first-order")
    @Transactional
    public Map<String, Object> saveFirstOrder(@RequestBody Map<String, Object> body) {
        Long storeId = requireStore();

        // ---------- ① 先校验，一个字段都不碰实体 ----------
        Integer enabled = intOrNull(body.get("enabled"));
        Integer noticeEnabled = intOrNull(body.get("noticeEnabled"));
        if (enabled == null || (enabled != 0 && enabled != 1)) {
            throw new IllegalArgumentException("enabled 只能是 0 或 1");
        }
        if (noticeEnabled == null || (noticeEnabled != 0 && noticeEnabled != 1)) {
            throw new IllegalArgumentException("noticeEnabled 只能是 0 或 1");
        }

        BigDecimal rate = null;
        Object rawRate = body.get("discountRate");
        if (rawRate != null && !String.valueOf(rawRate).trim().isEmpty()) {
            try {
                rate = new BigDecimal(String.valueOf(rawRate).trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("折扣率格式不正确，请填 0.01~0.99 之间的数字（0.80 表示 8 折）");
            }
            if (rate.compareTo(BigDecimal.ZERO) <= 0 || rate.compareTo(BigDecimal.ONE) >= 0) {
                throw new IllegalArgumentException("折扣率必须在 0.01 ~ 0.99 之间（0.80 表示 8 折，填 80 会被拒）");
            }
            rate = rate.setScale(2, RoundingMode.HALF_UP);
        }

        LocalDateTime endTime = null;
        Object rawEnd = body.get("endTime");
        String endStr = rawEnd == null ? "" : String.valueOf(rawEnd).trim();
        boolean clearEnd = false;
        if (!endStr.isEmpty()) {
            // 前端两种可能：给 'yyyy-MM-ddTHH:mm'（与 PC 一致），或原样回传本接口输出的 'yyyy-MM-dd HH:mm'。
            // 第二种不接住的话，用户只改折扣率不动时间就会收到「格式不正确」，是很烦的假报错。
            try {
                endTime = LocalDateTime.parse(endStr, DT_IN);
            } catch (Exception e1) {
                try {
                    endTime = LocalDateTime.parse(endStr, DT);
                } catch (Exception e2) {
                    throw new IllegalArgumentException("到期时间格式不正确，应为 2026-12-31T23:59");
                }
            }
        } else {
            clearEnd = true;   // 留空 = 长期有效（与 PC 后台语义一致）
        }

        String noticeText = null;
        Object rawNotice = body.get("noticeText");
        if (rawNotice != null) {
            String t = String.valueOf(rawNotice).trim();
            if (t.length() > 200) t = t.substring(0, 200);
            noticeText = t.isEmpty() ? null : t;
        }

        // ---------- ② 校验全过，才开始改 ----------
        FirstOrderDiscount cfg = firstRepo.findFirstByStoreId(storeId).orElseGet(FirstOrderDiscount::new);
        cfg.setStoreId(storeId);
        cfg.setEnabled(enabled);
        cfg.setNoticeEnabled(noticeEnabled);
        if (rate != null) cfg.setDiscountRate(rate);          // 不传 = 保持原值，不清空
        if (clearEnd) cfg.setEndTime(null); else if (endTime != null) cfg.setEndTime(endTime);
        cfg.setNoticeText(noticeText);
        cfg.setUpdatedAt(LocalDateTime.now());
        firstRepo.save(cfg);

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("first", buildFirst(cfg, storeId));
        return r;
    }

    // ------------------------------------------------------------------
    // 组装
    // ------------------------------------------------------------------

    /**
     * 首单折扣配置 → 前端渲染体。含<b>真实生效状态</b>，三态 + 一句可读原因。
     *
     * <p>判定逐字对齐 {@code MerchantMarketingFirstOrderController.isActive()}：
     * {@code enabled==1 && (endTime==null || now < endTime)}。这两处只要有一处漂移，
     * 就会出现「后台说生效、App 说已过期」这种最难解释的问题，所以宁可重复两行也不抽公共类
     * （PC 那个是静态方法，跨模块引用会绕一大圈）。
     *
     * <p>公告最终文案<b>直接用实体的 {@code noticeTextWithDeadline()}</b>，不在这里重新拼
     * —— 规矩 309：同一指标单一实现。小程序、PC 官网、门店后台、App 四端拿到的必须是同一句。
     */
    private Map<String, Object> buildFirst(FirstOrderDiscount cfg, Long storeId) {
        Map<String, Object> o = new LinkedHashMap<>();
        if (cfg == null) {
            // 从没配过。不要伪造一份 0.80 —— 门店点进来看到「8 折生效中」会以为活动在跑。
            o.put("exists", false);
            o.put("enabled", 0);
            o.put("discountRate", null);
            o.put("rateCn", null);
            o.put("endTime", null);
            o.put("expired", false);
            o.put("active", false);
            o.put("stateKey", "UNSET");
            o.put("stateText", "未配置");
            o.put("reason", "本店还没配过首单折扣，新客下单不会打折");
            o.put("noticeEnabled", 0);
            o.put("noticeText", null);
            o.put("noticePreview", null);
            o.put("updatedAt", null);
            return o;
        }

        boolean enabled = cfg.getEnabled() != null && cfg.getEnabled() == 1;
        boolean expired = cfg.getEndTime() != null && !LocalDateTime.now().isBefore(cfg.getEndTime());
        boolean active = enabled && !expired;

        String stateKey;
        String stateText;
        String reason;
        if (!enabled) {
            stateKey = "DISABLED";
            stateText = "已停用";
            reason = "开关是关的，新客下单不会打折";
        } else if (expired) {
            stateKey = "EXPIRED";
            stateText = "已过期";
            // 说清「过期多久」，比只说「已过期」有用
            reason = "到期时间 " + cfg.getEndTime().format(DT) + " 已过，"
                    + daysAgo(cfg.getEndTime()) + "新客下单不再打折";
        } else {
            stateKey = "ACTIVE";
            stateText = "生效中";
            reason = cfg.getEndTime() == null
                    ? "长期有效，首单客下单自动打折"
                    : "有效期至 " + cfg.getEndTime().format(DT) + "，首单客下单自动打折";
        }

        o.put("exists", true);
        o.put("id", cfg.getId());
        o.put("enabled", cfg.getEnabled());
        o.put("discountRate", cfg.getDiscountRate());
        o.put("rateCn", percentCn(cfg.getDiscountRate()));
        o.put("endTime", cfg.getEndTime() == null ? null : cfg.getEndTime().format(DT));
        // 前端提交时用这个（yyyy-MM-ddTHH:mm），避免它自己把展示格式转回去
        o.put("endTimeInput", cfg.getEndTime() == null ? "" : cfg.getEndTime().format(DT_IN));
        o.put("expired", expired);
        o.put("active", active);
        o.put("stateKey", stateKey);
        o.put("stateText", stateText);
        o.put("reason", reason);
        o.put("noticeEnabled", cfg.getNoticeEnabled());
        o.put("noticeText", cfg.getNoticeText());
        // 不生效时不给公告最终文案：给出去前端就得自己判断要不要显示，
        // 判断一旦漏了就会出现「活动已过期、首页还挂着公告」。
        o.put("noticePreview", active ? cfg.noticeTextWithDeadline() : null);
        o.put("updatedAt", cfg.getUpdatedAt() == null ? null : cfg.getUpdatedAt().format(DT));
        return o;
    }

    /** 0.80 → "8 折"，0.85 → "8.5 折"，0.90 → "9 折"。纯展示用，不参与计算。 */
    private String percentCn(BigDecimal rate) {
        if (rate == null) return null;
        BigDecimal v = rate.multiply(BigDecimal.TEN).setScale(1, RoundingMode.HALF_UP);
        String s = v.stripTrailingZeros().toPlainString();
        return s + " 折";
    }

    /** "9 天"／"3 小时"：过期原因里带个量级，比「已过期」有用 */
    private String daysAgo(LocalDateTime t) {
        java.time.Duration d = java.time.Duration.between(t, LocalDateTime.now());
        long days = d.toDays();
        if (days >= 1) return days + " 天";
        long hours = d.toHours();
        if (hours >= 1) return hours + " 小时";
        return Math.max(1, d.toMinutes()) + " 分钟";
    }

    private Integer intOrNull(Object v) {
        if (v == null) return null;
        if (v instanceof Number) return ((Number) v).intValue();
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) return null;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private Long requireStore() {
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) throw new IllegalStateException("未登录或门店信息缺失");
        return storeId;
    }
}

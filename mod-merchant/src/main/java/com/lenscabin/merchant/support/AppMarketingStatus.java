package com.lenscabin.merchant.support;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * 店员端 App「营销类活动」状态的<b>唯一判定处</b>（2026-11-19 新建）。
 *
 * <p><b>为什么抽成包内共享工具</b>：第一批 {@code MerchantAppMarketingController}
 * （优惠券 / 秒杀 / 拼团）把这套判定写成了自己的 private 方法，第二批要接
 * 盲盒、工厂店装修、AI 营销任务、营销概览、���销活动汇总一共 9 个新端点。
 * 如果第二批再抄一遍，就出现<b>两套「进行中」口径</b> —— 同一张表在两个端点上
 * 可能一个说「进行中」、另一个说「已过期」，门店看到的数字对不上，且没人说得清
 * 哪个是对的。所以这里抽成一份，两个 Controller 共用同一实现。
 *
 * <p><b>判据本身（照第一批逐字搬过来，行为不变）</b>：
 * <ul>
 *   <li>「状态为进行中」= {@code ACTIVE} 或 {@code RUNNING}（库里真实枚举是
 *       {@code DRAFT/ACTIVE/ENDED/CANCELLED}，{@code RUNNING} 是营销中心另一套页面
 *       用过的同义词，一并兼容；{@code PAUSED} 明确不算进行中）；</li>
 *   <li>时间窗：{@code startTime} 为空视为「已开始」，{@code endTime} 为空视为「不限」，
 *       闭区间判定；</li>
 *   <li>{@code running} = 状态为进行中 <b>且</b> now 落在时间窗内。</li>
 * </ul>
 *
 * <p><b>库里状态不会因为到点就自动变</b>。所以会出现「status=ACTIVE 但 endTime 已过」：
 * 这时 {@link #statusCn} 说「已过期」、{@link #running} 给 false，并在
 * {@link #statusNote} 里点明要回 PC 后台结束活动 —— 不把「状态列写着 ACTIVE」
 * 偷换成「活动还在跑」。
 */
public final class AppMarketingStatus {

    /** 营销类端点的时间格式口径（与第一批 {@code MerchantAppMarketingController} 同一个常量） */
    public static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private AppMarketingStatus() {
    }

    /** 归一化：去空白 + 大写（用 {@link Locale#ROOT} 避免土耳其语 i 的坑） */
    public static String norm(String s) {
        return s == null ? "" : s.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * 「状态为进行中」的判据。
     *
     * <p>库里真实枚举是 {@code DRAFT/ACTIVE/ENDED/CANCELLED}（见 Coupon / FlashSale /
     * GroupBuy / BlindBox 四个实体的注释）；{@code RUNNING} 是营销中心另一套页面用过的
     * 同义词，一并兼容。{@code PAUSED} 明确不算进行中。
     */
    public static boolean isLiveStatus(String status) {
        String s = norm(status);
        return "ACTIVE".equals(s) || "RUNNING".equals(s);
    }

    /**
     * now 是否落在 [startTime, endTime] 内。
     * startTime 为空视为「已开始」，endTime 为空视为「不限」（规格要求）。
     */
    public static boolean inWindow(LocalDateTime start, LocalDateTime end, LocalDateTime now) {
        if (start != null && now.isBefore(start)) {
            return false;
        }
        return end == null || !now.isAfter(end);
    }

    /** running = 状态为进行中 且 now 在活动时间内。所有端点只允许调这一个方法。 */
    public static boolean running(String status, LocalDateTime start,
                                  LocalDateTime end, LocalDateTime now) {
        return isLiveStatus(status) && inWindow(start, end, now);
    }

    /**
     * 服务端算好的中文状态。前端只显示这个字符串，不许自己拼「进行中」。
     *
     * <p>ACTIVE/RUNNING 会再看时间：还没到开始时间 →「未开始」，已过结束时间 →「已过期」。
     * 这样「库里状态是 ACTIVE」和「活动现在真的在跑」两件事不会被混成一句。
     */
    public static String statusCn(String status, LocalDateTime start,
                                  LocalDateTime end, LocalDateTime now) {
        String s = norm(status);
        if (s.isEmpty()) {
            return "状态未设置";
        }
        if ("DRAFT".equals(s)) {
            return "草稿";
        }
        if ("ENDED".equals(s) || "FINISHED".equals(s)) {
            return "已结束";
        }
        if ("CANCELLED".equals(s) || "CANCELED".equals(s)) {
            return "已取消";
        }
        if ("PAUSED".equals(s)) {
            return "已暂停";
        }
        if (!isLiveStatus(status)) {
            return "其他(" + status.trim() + ")";
        }
        if (start != null && now.isBefore(start)) {
            return "未开始";
        }
        if (end != null && now.isAfter(end)) {
            return "已过期";
        }
        return "进行中";
    }

    /** 状态为什么是这个值：尤其解释「ACTIVE 但已过期」，免得店员以为数据错了 */
    public static String statusNote(String status, LocalDateTime start,
                                    LocalDateTime end, LocalDateTime now) {
        String s = norm(status);
        if (s.isEmpty()) {
            return "后台没有登记状态";
        }
        if ("DRAFT".equals(s)) {
            return "草稿状态，顾客领不到、也用不了";
        }
        if ("ENDED".equals(s) || "FINISHED".equals(s)) {
            return "后台已结束该活动";
        }
        if ("CANCELLED".equals(s) || "CANCELED".equals(s)) {
            return "后台已取消该活动";
        }
        if ("PAUSED".equals(s)) {
            return "后台已暂停该活动";
        }
        if (!isLiveStatus(status)) {
            return "后台状态不是已知枚举，按原值展示";
        }
        if (start != null && now.isBefore(start)) {
            return "还没到开始时间";
        }
        if (end != null && now.isAfter(end)) {
            return "已过结束时间，但后台状态仍是 " + status.trim()
                    + "；请到 PC 后台把活动改成已结束";
        }
        return "状态与活动时间都在有效期内";
    }

    /** 时间格式化；null 保持 null（前端显示「—」，不补 0 冒充「查过了没有」） */
    public static String fmt(LocalDateTime t) {
        return t == null ? null : t.format(DT);
    }
}

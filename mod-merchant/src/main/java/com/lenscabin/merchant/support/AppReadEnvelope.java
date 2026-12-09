package com.lenscabin.merchant.support;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App「只读列表端点」的<b>统一响应骨架</b>（2026-11-19 新建）。
 *
 * <p><b>为什么抽出来</b>：第一批 {@code MerchantAppMarketingController} 自己写了一份
 * {@code ok() / fail()}，第二批要接盲盒、工厂店装修、AI 营销、营销概览、营销活动汇总
 * 一共 9 个新端点。如果每个 Controller 各写一份，就会出现同一批端点里
 * 「{@code hasData} 到底看 total 还是看 list」「{@code emptyReason} 有数据时给不给
 * null」「{@code truncated} 什么时候为 true」这种细微不一致 —— 前端要按 9 种可能写判定。
 * 这里统一成一份，两个 Controller 共用。
 *
 * <p><b>骨架字段与语义（第一批逐字沿用，行为不变）</b>：
 * <ul>
 *   <li>{@code success}：恒 true（失败走 {@link #fail(String)}）；</li>
 *   <li>{@code storeId}：当前登录门店，只从 {@code MerchantAppContext} 取；</li>
 *   <li>{@code hasData}：<b>看总行数</b>（total），不是看 list 是否为空 ——
 *       列表被截断时 list 非空但 total 更大；反过来「查过了确实是 0」也是 hasData=false，
 *       两种情况前端要分开显示（空态文案 vs 截断提示），所以这两个信号不能混；</li>
 *   <li>{@code total}：符合门店条件的<b>真实总行数</b>（截断前）；</li>
 *   <li>{@code list}：最多 {@link #MAX_ROWS} 行；</li>
 *   <li>{@code generatedAt}：生成时刻，{@code yyyy-MM-dd HH:mm}；</li>
 *   <li>{@code truncated}：{@code total > list.size()}，明确告诉前端「还有更多」；</li>
 *   <li>{@code emptyReason}：<b>只在没有数据时给一句人话</b>，有数据时给 null ——
 *       免得前端把「本店还没有配置…」误贴到有数据的列表下面；</li>
 *   <li>{@code scopeNote}：本屏的数据口径说明（哪些是本店数据、哪些是平台级）。</li>
 * </ul>
 */
public final class AppReadEnvelope {

    /** 单屏最多给 200 行：门店现场 4G，一次拉全量表会把首屏拖死；超出用 truncated 明说 */
    public static final int MAX_ROWS = 200;

    /** 通用口径说明：本屏数据来自当前登录门店 */
    public static final String SCOPE_STORE =
            "只显示当前登录门店的数据；新建、编辑与结束活动仍需到 PC 商家后台，App 这一屏只读。";

    private AppReadEnvelope() {
    }

    /**
     * 统一成功骨架（标准形态：{@code hasData = total > 0}、{@code truncated = total > list.size()}）。
     *
     * @param storeId     当前门店
     * @param now         生成时刻（也用于 generatedAt）
     * @param total       符合门店条件的真实总行数（截断前）
     * @param list        实际返回的行（最多 {@link #MAX_ROWS}）
     * @param extra       端点各自的汇总字段（activeCount / runningCount 等），可为 null
     * @param emptyReason 无数据时的一句人话（total > 0 时不生效）
     * @param scopeNote   本屏口径说明；传 null 用默认的 {@link #SCOPE_STORE}
     */
    public static Map<String, Object> ok(Long storeId, LocalDateTime now, int total,
                                         List<Map<String, Object>> list,
                                         Map<String, Object> extra,
                                         String emptyReason, String scopeNote) {
        return ok(storeId, now, total > 0, total, list, extra, emptyReason, scopeNote,
                total > (list == null ? 0 : list.size()));
    }

    /**
     * 统一成功骨架（<b>口径可分别指定</b>的形态）。
     *
     * <p>为什么需要这个重载：有些端点的 {@code list} 不是「全部行的前 N 条」，
     * 而是<b>另一种视角的行</b>，这时「有没有数据」与「列表是否被截断」必须分开算，
     * 否则会出现两种都在骗人的显示：
     * <ul>
     *   <li>{@code hasData} 照 {@code total} 算、{@code list} 是空的 ⇒ 前端以为「没有数据」
     *       而渲染空态，但后台其实有 6 条活动，只是都没在运行；</li>
     *   <li>{@code truncated} 照 {@code total > list.size()} 算 ⇒ 「6 条活动里 2 条在运行」
     *       会被说成「被截断了」，而实际上只是运行中的只有 2 条。</li>
     * </ul>
     * 营销概览（B1）与营销活动汇总（C1）就是这种端点 —— 它们显式传这两个值。
     *
     * @param hasData   本屏<b>是否</b>有真实数据（与 total 是否为 0 可能不同）
     * @param total     本屏的真实数据总量（供前端显示「共 N 条」）
     * @param truncated 列表是否<b>因为超过上限</b>而被截断（不是「总数比列表多」）
     */
    public static Map<String, Object> ok(Long storeId, LocalDateTime now,
                                         boolean hasData, int total,
                                         List<Map<String, Object>> list,
                                         Map<String, Object> extra,
                                         String emptyReason, String scopeNote,
                                         boolean truncated) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("storeId", storeId);
        r.put("hasData", hasData);
        r.put("total", total);
        if (extra != null) {
            r.putAll(extra);
        }
        r.put("list", list == null ? new ArrayList<Map<String, Object>>() : list);
        r.put("generatedAt", AppMarketingStatus.fmt(now));
        r.put("truncated", truncated);
        /* 有数据时给 null，避免前端把一句「还没有配置…」误贴到有数据的列表下面 */
        r.put("emptyReason", hasData ? null : emptyReason);
        r.put("scopeNote", scopeNote == null ? SCOPE_STORE : scopeNote);
        return r;
    }

    /**
     * 统一失败骨架。
     *
     * <p>{@code list} 必须是空数组而不是 null：前端遍历 {@code list} 时不用再做 null 判断，
     * 且「读失败」不能被误渲染成「本店没有数据」—— 所以这里 {@code hasData=false}
     * 同时给一句人话 {@code message}，由前端渲染成失败态而不是空态。
     */
    public static Map<String, Object> fail(String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("hasData", false);
        r.put("list", new ArrayList<Map<String, Object>>());
        r.put("message", message == null || message.isEmpty() ? "读取失败，请稍后重试" : message);
        return r;
    }
}

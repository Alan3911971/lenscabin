package com.lenscabin.common.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 列表页「指标卡」统计构建工具（2026-12-17 像素君）。
 *
 * 背景：全站列表页统一视觉标准（Hero 页头 → 指标卡 → 规范筛选区 → 宽松表格 →
 *       「详情 + ⋯更多」操作列）后，每页都需要一组真实统计指标。
 *       本工具统一指标卡的入参格式，避免每个 Controller 手搓 Map 出现 key 拼写漂移。
 *
 * 用法：
 * <pre>
 *   model.addAttribute("stats", ListStats.of(
 *       ListStats.stat("发放总数", list.size()),
 *       ListStats.stat("已使用", used, "ok"),
 *       ListStats.stat("抵扣总额", "¥" + amount, "accent")
 *   ));
 * </pre>
 *
 * 约定：
 * - tone 取值：accent（主色强调）/ ok（成功绿）/ warn（警示橙）/ danger（危险红），空串为默认。
 * - 指标卡容器与样式由 fragments/list-standard.html 提供，数据必须来自后端真实聚合。
 */
public final class ListStats {

    private ListStats() {
    }

    /** 构造一个指标项。 */
    public static Map<String, Object> stat(String label, Object value) {
        return stat(label, value, "");
    }

    /** 构造一个带色调的指标项。tone: accent / ok / warn / danger。 */
    public static Map<String, Object> stat(String label, Object value, String tone) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("label", label);
        m.put("value", value);
        m.put("tone", tone == null ? "" : tone);
        return m;
    }

    /** 构造一个带变化量的指标项。 */
    public static Map<String, Object> stat(String label, Object value, String tone, String delta, String deltaTone) {
        Map<String, Object> m = stat(label, value, tone);
        m.put("delta", delta);
        m.put("deltaTone", deltaTone == null ? "" : deltaTone);
        return m;
    }

    /** 组装指标列表。 */
    public static List<Map<String, Object>> of(Map<String, Object>... items) {
        List<Map<String, Object>> list = new ArrayList<>();
        if (items != null) {
            for (Map<String, Object> m : items) {
                if (m != null) list.add(m);
            }
        }
        return list;
    }

    /** 安全取值为 null 时的兜底文本。 */
    public static String nz(Object v, String fallback) {
        if (v == null) return fallback;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? fallback : s;
    }
}

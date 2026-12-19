package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticApplicationContext;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.StringTemplateResolver;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.spring6.templateresolver.SpringResourceTemplateResolver;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 列表页「标准块」共享片段渲染验证（2026-12-17 像素君）。
 *
 * 验证 fragments/list-standard.html 能被真实 Thymeleaf 引擎解析并正确渲染：
 * - stats 片段：按 label/value/tone 输出指标卡，tone 映射到 is-accent / is-ok 等类
 * - rowActions 片段：输出「详情 + ⋯更多」两个按钮，且 more 按钮带 data-row-id
 *
 * 片段是全站列表页改造的基础件，解析失败会让 200+ 页面全部 500，必须有测试兜住。
 */
class MerchantListStandardFragmentTest {

    private static Path merchantTemplates() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources/templates");
            if (Files.isDirectory(c)) return c.resolve("merchant");
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到 merchant 模板目录");
    }

    /**
     * 用 SpringTemplateEngine（走 SpEL 表达式求值）。
     * 不能用原生 org.thymeleaf.TemplateEngine：它的 StandardDialect 默认走 OGNL，
     * 而本项目离线依赖里没有 ognl，会抛 NoClassDefFoundError。
     */
    private static SpringTemplateEngine engine() {
        SpringTemplateEngine e = new SpringTemplateEngine();
        StaticApplicationContext ctx = new StaticApplicationContext();
        ctx.refresh();
        // StringTemplateResolver：把整个片段文件读进来当模板，避开 classpath 资源定位差异
        StringTemplateResolver r = new StringTemplateResolver();
        r.setTemplateMode(TemplateMode.HTML);
        e.setTemplateResolver(r);
        e.setTemplateEngineMessageSource(ctx);
        return e;
    }


    /** 渲染片段文件里的指定 fragment。 */
    private static String renderFrag(String fragmentName, Context ctx) throws Exception {
        Path f = merchantTemplates().resolve("fragments/list-standard.html");
        String src = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
        StringTemplateResolver r = new StringTemplateResolver();
        r.setTemplateMode(TemplateMode.HTML);
        SpringTemplateEngine e = new SpringTemplateEngine();
        StaticApplicationContext actx = new StaticApplicationContext();
        actx.refresh();
        e.setTemplateResolver(r);
        e.setTemplateEngineMessageSource(actx);
        // 用 "片段名 :: 片段标识" 形式在同一文件里选片段
        return e.process(src, ctx);
    }


    private static int countOccurrences(String haystack, String needle) {
        int n = 0, idx = 0;
        while ((idx = haystack.indexOf(needle, idx)) >= 0) { n++; idx += needle.length(); }
        return n;
    }

    @Test
    void statsFragmentRendersMetricCards() throws Exception {
        Context ctx = new Context();
        List<Map<String, Object>> stats = new ArrayList<>();
        stats.add(Map.of("label", "发放总数", "value", 128, "tone", ""));
        stats.add(Map.of("label", "已使用", "value", 36, "tone", "ok"));
        stats.add(Map.of("label", "抵扣总额", "value", "¥1,280.00", "tone", "accent"));
        ctx.setVariable("stats", stats);

        String out = renderFrag("stats", ctx);

        assertTrue(out.contains("pv2-stats"), "应输出指标卡容器");
        assertTrue(out.contains("发放总数"), "应输出指标名");
        assertTrue(out.contains("128"), "应输出指标值");
        assertTrue(out.contains("is-ok"), "tone=ok 应映射为 is-ok 类");
        assertTrue(out.contains("is-accent"), "tone=accent 应映射为 is-accent 类");
        // tone 为空的指标不应带 is-xxx 修饰类（其它指标带的是 is-ok / is-accent）
        assertFalse(out.contains("is-warn"), "tone 为空不应产生 is-warn 类");
        assertEquals(3, countOccurrences(out, "pv2-stat-val"),
                "三个指标应输出三个指标值");
        assertEquals(3, countOccurrences(out, "pv2-stat-lbl"),
                "三个指标应输出三个指标名");
    }

    @Test
    void statsFragmentRendersNothingWhenEmpty() throws Exception {
        Context ctx = new Context();
        ctx.setVariable("stats", List.of());
        String out = renderFrag("stats", ctx);
        assertFalse(out.contains("pv2-stat-lbl"), "空指标列表不应渲染指标卡");
    }

    @Test
    void rowActionsFragmentRendersDetailAndMore() throws Exception {
        Context ctx = new Context();
        ctx.setVariable("detailUrl", "/merchant/orders/3");
        ctx.setVariable("rowId", 3L);
        // 2026-12-18：⋯按钮改走公共层 LCMore（static/merchant/list-standard.js），
        // 菜单项由页面提供 window.lcRowMoreItems(rowId, btn)。
        // 页面没提供时**不渲染 ⋯ 按钮** —— 宁可没有，也不要给一个点了没反应的按钮
        // （此前写死 onclick='openRowMoreMenu(this)'，而该函数只在 orders.html 定义过，
        //   其他页面点了⋯直接报 openRowMoreMenu is not defined）。
        ctx.setVariable("lcRowMoreItems", "function(){}");
        String out = renderFrag("rowActions", ctx);

        assertTrue(out.contains("row-actions"), "应输出操作列容器");
        assertTrue(out.contains("row-act is-primary"), "应输出详情按钮");
        assertTrue(out.contains("查看详情"), "详情按钮应有 title");
        assertTrue(out.contains("/merchant/orders/3"), "详情链接应正确");
        assertTrue(out.contains("row-act is-more"), "应输出更多按钮");
        assertTrue(out.contains("data-row-id"), "更多按钮应带 data-row-id");
        assertTrue(out.contains("LCMore.open"), "更多按钮应绑定公共层 LCMore.open");
        // 片段文件里可以保留说明性注释，但不得再有真实的 onclick 调用
        assertFalse(out.contains("onclick='openRowMoreMenu"),
                "不得再 onclick 调用只在单个页面定义的 openRowMoreMenu");
    }

    @Test
    void rowActionsHidesMoreWhenPageProvidesNoMenuItems() throws Exception {
        // 页面未提供 lcRowMoreItems → 不渲染 ⋯ 按钮（避免点了没反应）
        Context ctx = new Context();
        ctx.setVariable("detailUrl", "/merchant/orders/3");
        ctx.setVariable("rowId", 3L);
        String out = renderFrag("rowActions", ctx);
        assertFalse(out.contains("row-act is-more"),
                "页面未提供菜单项函数时不应输出更多按钮（点了会没反应）");
        assertTrue(out.contains("row-act is-primary"), "详情按钮仍应输出");
    }

    @Test
    void rowActionsHidesMoreWhenNoRowId() throws Exception {
        Context ctx = new Context();
        ctx.setVariable("detailUrl", "");
        ctx.setVariable("rowId", null);
        ctx.setVariable("lcRowMoreItems", "function(){}");
        String out = renderFrag("rowActions", ctx);
        assertFalse(out.contains("row-act is-more"), "无主键时不应输出更多按钮");
        assertFalse(out.contains("row-act is-primary"), "无详情链接时不应输出详情按钮");
    }
}

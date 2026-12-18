package com.lenscabin.admin.template;

import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticApplicationContext;
import org.thymeleaf.context.Context;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.StringTemplateResolver;
import org.thymeleaf.spring6.SpringTemplateEngine;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * admin 侧列表页「标准块」共享片段渲染验证（2026-12-17 像素君）。
 *
 * 验证 templates/admin/fragments/list-standard.html 能被真实 Thymeleaf（SpringEL）引擎解析：
 * - stats 片段：pv2-stats 指标卡
 * - statsSo 片段：store 侧 so-metrics 指标卡（tone → is-brand / is-mint / is-amber / is-danger）
 * - 入参 Map 缺 delta 时不得抛 EL1008E（SpringEL 取不存在 key 会抛异常）
 */
class AdminListStandardFragmentTest {

    private static Path adminTemplates() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources/templates");
            if (Files.isDirectory(c)) return c.resolve("admin");
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到 admin 模板目录");
    }

    private static String renderFragment(Context ctx) throws Exception {
        Path f = adminTemplates().resolve("fragments/list-standard.html");
        String src = new String(Files.readAllBytes(f), StandardCharsets.UTF_8);
        StringTemplateResolver r = new StringTemplateResolver();
        r.setTemplateMode(TemplateMode.HTML);
        SpringTemplateEngine e = new SpringTemplateEngine();
        StaticApplicationContext actx = new StaticApplicationContext();
        actx.refresh();
        e.setTemplateResolver(r);
        e.setTemplateEngineMessageSource(actx);
        return e.process(src, ctx);
    }

    private static int count(String haystack, String needle) {
        int n = 0, idx = 0;
        while ((idx = haystack.indexOf(needle, idx)) >= 0) { n++; idx += needle.length(); }
        return n;
    }

    private static List<Map<String, Object>> sampleStats() {
        List<Map<String, Object>> list = new ArrayList<>();
        Map<String, Object> a = new LinkedHashMap<>();
        a.put("label", "总数"); a.put("value", 12); a.put("tone", "accent");
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("label", "启用中"); b.put("value", 7); b.put("tone", "ok");
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("label", "异常"); c.put("value", 2); c.put("tone", "danger");
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("label", "无色调"); d.put("value", 0); d.put("tone", "");
        list.add(a); list.add(b); list.add(c); list.add(d);
        return list;
    }

    @Test
    void statsSoFragmentRendersSoMetrics() throws Exception {
        Context ctx = new Context(Locale.CHINA);
        ctx.setVariable("stats", sampleStats());
        String out = renderFragment(ctx);

        assertEquals(4, count(out, "so-metric-lbl"), "应输出 4 个指标名");
        assertEquals(4, count(out, "so-metric-val"), "应输出 4 个指标值");
        assertTrue(out.contains("is-brand"), "tone=accent 应映射到 is-brand");
        assertTrue(out.contains("is-mint"), "tone=ok 应映射到 is-mint");
        assertTrue(out.contains("is-danger"), "tone=danger 应映射到 is-danger");
        assertTrue(out.contains("总数") && out.contains("启用中"), "指标名应渲染出来");
    }

    @Test
    void statsFragmentHandlesMissingKeys() throws Exception {
        // 只给 label/value，不给 tone/delta —— SpringEL 取缺失 key 会抛 EL1008E，
        // 片段里已用 containsKey 保护，这里锁死不得再抛。
        List<Map<String, Object>> list = new ArrayList<>();
        Map<String, Object> only = new LinkedHashMap<>();
        only.put("label", "指标");
        only.put("value", 1);
        list.add(only);

        Context ctx = new Context(Locale.CHINA);
        ctx.setVariable("stats", list);
        String out = assertDoesNotThrow(() -> renderFragment(ctx));
        assertTrue(out.contains("指标"), "仅含 label/value 的指标也要能渲染");
    }

    @Test
    void emptyStatsRendersNothing() throws Exception {
        Context ctx = new Context(Locale.CHINA);
        ctx.setVariable("stats", new ArrayList<>());
        String out = renderFragment(ctx);
        assertFalse(out.contains("so-metric-lbl"), "空指标列表不应渲染指标卡");
    }
}

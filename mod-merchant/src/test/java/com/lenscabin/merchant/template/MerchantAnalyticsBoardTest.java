package com.lenscabin.merchant.template;

import com.lenscabin.merchant.controller.MerchantErpController;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 数据分析重设计回归测试（2026-12-27）。
 *
 * 旧页 4 个孤立小卡：趋势图直接调用 Thymeleaf 不存在的 #numbers.maxValue（有数据时必炸 EL1008E）、
 * 硬编码靛蓝、不良分类与库存分类吐英文码、CSV 直接吐英文状态且无 BOM；无 KPI、无空态、无经营口径。
 * 现改为 6 指标卡 + 双轨趋势 + 质量/库存/状态/物料多维分布 + 中文映射 + UTF-8 BOM CSV。
 * 纯静态断言 + 真实 Thymeleaf/SpEL 渲染：不起 Spring、不连库。
 */
class MerchantAnalyticsBoardTest {

    private String res(String path) throws Exception {
        try (InputStream in = getClass().getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "资源缺失: " + path);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private String readRepo(String rel) throws Exception {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            Path p = cur.resolve(rel);
            if (Files.isRegularFile(p)) return Files.readString(p, StandardCharsets.UTF_8);
            cur = cur.getParent();
        }
        fail("找不到仓库文件: " + rel);
        return "";
    }

    @Test
    void analyticsTemplate_hasNoMaxValueBombAndUsesChineseLabels() throws Exception {
        String tpl = res("templates/merchant/erp/analytics.html");
        assertFalse(tpl.contains("#numbers.maxValue"), "模板仍调用 Thymeleaf 不存在的 #numbers.maxValue，有数据时必抛 EL1008E");
        assertFalse(tpl.contains("#4f46e5"), "仍残留旧版硬编码靛蓝");
        assertTrue(tpl.contains("fragments/list-standard :: stats(${stats})"), "缺少全量指标卡");
        assertTrue(tpl.contains("近 12 个月生产趋势"), "缺少双轨趋势");
        assertTrue(tpl.contains("工单状态分布"), "缺少工单状态分布");
        assertTrue(tpl.contains("库存金额 Top 5"), "缺少库存金额排行");
        assertTrue(tpl.contains("质量分析"), "缺少质量分析");
        assertTrue(tpl.contains("库存价值分类"), "缺少库存价值分类");
        assertTrue(tpl.contains("经营口径说明"), "缺少口径说明");
        assertTrue(tpl.contains("/merchant/erp/analytics/export"), "缺少 CSV 导出入口");
        assertTrue(tpl.contains("还没有可分析的经营数据"), "缺少真实空态引导");
        for (String txt : new String[]{"合格率 = (检验件数 − 不良件数) ÷ 检验件数", "UTF-8 BOM", "最低库存", "取消单不计金额"}) {
            assertTrue(tpl.contains(txt), "口径说明缺少: " + txt);
        }
    }

    @Test
    void controller_aggregatesWithSameSourceOfTruth() throws Exception {
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantErpController.java");
        assertTrue(src.contains("class AnTrend"), "缺少趋势视图模型");
        assertTrue(src.contains("class AnBar"), "缺少条形分布视图模型");
        assertTrue(src.contains("setOrdersPct"), "趋势百分比未在服务端算好");
        assertTrue(src.contains("setQtyPct"), "完工百分比未在服务端算好");
        assertTrue(src.contains("(inspected - defective)"), "合格率未与质检页同源");
        assertTrue(src.contains("m.getMinStock() > 0 && m.getCurrentStock() <= m.getMinStock()"),
                "库存预警判定未与物料库存页同源");
        assertTrue(src.contains("QC_DEFECT_LABELS.getOrDefault"), "不良分类未转中文");
        assertTrue(src.contains("MATERIAL_CATEGORY_LABELS.getOrDefault"), "物料分类未转中文");
        assertTrue(src.contains("WO_STATUS_LABELS"), "工单状态未转中文");
        assertTrue(src.contains("Content-Disposition") && src.contains("production-report.csv"), "CSV 导出缺少下载响应头");
    }

    @Test
    void csvExport_hasBomAndChineseStatus() throws Exception {
        String svc = readRepo("mod-saas-core/src/main/java/com/lenscabin/saas/service/MerchantErpService.java");
        assertTrue(svc.contains("\"\\uFEFF\""), "CSV 缺少 UTF-8 BOM，Excel 打开中文会乱码");
        assertTrue(svc.contains("\"IN_PROCESS\", \"生产中\"") && svc.contains("statusLabels.getOrDefault"),
                "CSV 仍吐英文状态码");
        assertTrue(svc.contains("csvCell"), "CSV 缺少单元格转义");
    }

    /** 真实 Thymeleaf/SpEL 渲染：锁死有数据与空库两场景不出 EL1008E / 页面截断。 */
    @Test
    void analyticsPage_renderWithRealEngine() throws Exception {
        Map<String, Object> vars = baseVars();
        MerchantErpController.AnTrend t = new MerchantErpController.AnTrend("2026-12", 4, 120);
        t.setOrdersPct(100);
        t.setQtyPct(100);
        vars.put("trend", List.of(t));
        vars.put("maxOrders", 4);
        vars.put("maxQty", 120);
        vars.put("peakLabel", "2026-12");
        vars.put("peakOrders", 4);
        vars.put("rangeLabel", "2026-01 ~ 2026-12");
        vars.put("defectBars", List.of(new MerchantErpController.AnBar("划痕", "5", 100)));
        vars.put("categoryBars", List.of(new MerchantErpController.AnBar("镜框原料", "¥1200.00", 100)));
        vars.put("statusBars", List.of(new MerchantErpController.AnBar("生产中", "2", 100)));
        vars.put("topMaterials", List.of(new MerchantErpController.AnBar("钛合金镜框", "¥1200.00", 100)));
        vars.put("inspected", 150);
        vars.put("defective", 5);
        vars.put("passRate", "96.67%");
        vars.put("defectRate", "3.33%");
        vars.put("qcCount", 3);
        vars.put("invTotal", "¥1200.00");
        vars.put("lowStockCount", 1);
        vars.put("salesOrders", 2);
        vars.put("salesAmt", "¥6280.00");
        vars.put("wageAmt", "¥490.00");

        String html = render("erp/analytics", vars);
        assertTrue(html.contains("</html>"), "数据分析页渲染截断");
        assertTrue(html.contains("2026-12"), "未渲染趋势月份");
        assertTrue(html.contains("width:100%"), "未渲染趋势条百分比");
        assertTrue(html.contains("96.67%"), "未渲染合格率");
        assertTrue(html.contains("划痕"), "未渲染中文不良分类");
        assertTrue(html.contains("镜框原料"), "未渲染中文库存分类");
        assertTrue(html.contains("生产中"), "未渲染中文工单状态");
        assertTrue(html.contains("¥1200.00"), "未渲染库存价值");
        assertTrue(html.contains("¥6280.00"), "未渲染销售总额");
        assertFalse(html.contains("SCRATCH"), "页面仍吐英文不良码");
        assertFalse(html.contains("RAW_FRAME"), "页面仍吐英文物料分类码");

        // 空库：12 个月趋势仍正常出页且不抛异常
        MerchantErpController.AnTrend empty = new MerchantErpController.AnTrend("2026-12", 0, 0);
        vars.put("trend", List.of(empty));
        vars.put("maxOrders", 0);
        vars.put("maxQty", 0);
        vars.put("peakLabel", "");
        vars.put("peakOrders", 0);
        vars.put("defectBars", List.of());
        vars.put("categoryBars", List.of());
        vars.put("statusBars", List.of());
        vars.put("topMaterials", List.of());
        vars.put("inspected", 0);
        vars.put("defective", 0);
        vars.put("passRate", "—");
        vars.put("defectRate", "—");
        vars.put("qcCount", 0);
        vars.put("invTotal", "¥0.00");
        vars.put("lowStockCount", 0);
        vars.put("salesOrders", 0);
        vars.put("salesAmt", "¥0.00");
        vars.put("wageAmt", "¥0.00");
        String emptyHtml = render("erp/analytics", vars);
        assertTrue(emptyHtml.contains("</html>"), "空数据页面渲染截断");
        assertTrue(emptyHtml.contains("还没有可分析的经营数据"), "空数据未渲染真实空态");
    }

    private Map<String, Object> baseVars() {
        Map<String, Object> vars = new HashMap<>();
        vars.put("pageTitle", "数据分析");
        vars.put("stats", com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("工单总数", 4),
                com.lenscabin.common.util.ListStats.stat("已完工单", 1, "ok"),
                com.lenscabin.common.util.ListStats.stat("完工总件数", 120, "accent"),
                com.lenscabin.common.util.ListStats.stat("质检合格率", "96.67%", "ok"),
                com.lenscabin.common.util.ListStats.stat("库存总值", "¥1200.00", "accent"),
                com.lenscabin.common.util.ListStats.stat("销售总额", "¥6280.00", "accent")));
        return vars;
    }

    private static Path templatesDir() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources/templates");
            if (Files.isDirectory(c)) return c;
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到 merchant 模板目录");
    }

    private static String render(String template, Map<String, Object> vars) {
        org.thymeleaf.spring6.SpringTemplateEngine e = new org.thymeleaf.spring6.SpringTemplateEngine();
        org.springframework.context.support.StaticApplicationContext actx =
                new org.springframework.context.support.StaticApplicationContext();
        actx.refresh();
        org.thymeleaf.templateresolver.FileTemplateResolver r = new org.thymeleaf.templateresolver.FileTemplateResolver();
        r.setPrefix(templatesDir().resolve("merchant").toString() + java.io.File.separator);
        r.setSuffix(".html");
        r.setCharacterEncoding(StandardCharsets.UTF_8.name());
        r.setCacheable(false);
        e.setTemplateResolver(r);
        e.setTemplateEngineMessageSource(actx);
        org.springframework.mock.web.MockHttpServletRequest req = new org.springframework.mock.web.MockHttpServletRequest();
        req.setContextPath("");
        org.springframework.mock.web.MockHttpServletResponse resp = new org.springframework.mock.web.MockHttpServletResponse();
        org.thymeleaf.web.IWebExchange exchange = org.thymeleaf.web.servlet.JakartaServletWebApplication
                .buildApplication(new org.springframework.mock.web.MockServletContext()).buildExchange(req, resp);
        return e.process(template, new org.thymeleaf.context.WebContext(
                exchange, java.util.Locale.SIMPLIFIED_CHINESE, vars));
    }
}

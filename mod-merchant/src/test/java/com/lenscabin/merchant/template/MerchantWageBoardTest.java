package com.lenscabin.merchant.template;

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
 * 计件工资重设计回归测试（2026-12-27）。
 *
 * 业务口径：工序单价此前无任何设置入口（永远 0 元，工资恒为 0）；
 *          旧 calculateMonthlyWages 是「重置为 DRAFT + 追加新记录」，重复计算工资翻倍；
 *          month 为 null 会 NPE；页面是 6 列表格 + 只读占位，无状态流转。
 *          现改为「按 (工人,工序) upsert」+ 报工时写单价 + DRAFT→CONFIRMED→PAID 状态流转。
 * 纯静态断言 + 真实 Thymeleaf/SpEL 渲染：不起 Spring、不连库。
 */
class MerchantWageBoardTest {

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
    void wageList_hasLanesGroupsFiltersRankAndEmptyGuide() throws Exception {
        String tpl = res("templates/merchant/erp/wages.html");
        assertTrue(tpl.contains("fragments/list-standard :: stats(${stats})"), "工资页缺少全量指标卡片段");
        assertTrue(tpl.contains("工资状态流转"), "缺少状态流转泳道");
        assertTrue(tpl.contains("计件台账"), "缺少按工人汇总的计件台账");
        assertTrue(tpl.contains("工人计件排行"), "缺少工人排行");
        assertTrue(tpl.contains("工序金额分布"), "缺少工序金额分布");
        assertTrue(tpl.contains("口径说明"), "缺少口径说明");
        assertTrue(tpl.contains("去工单报工"), "空态缺少真实引导入口");
        assertTrue(tpl.contains("重复点「自动计算」是原地更新，不会翻倍"), "口径说明未写清幂等性");
        assertTrue(tpl.contains("/merchant/erp/wages/status"), "缺少状态流转端点");
        assertTrue(tpl.contains("name=\"target\" value=\"CONFIRMED\""), "缺少确认操作");
        assertTrue(tpl.contains("name=\"target\" value=\"PAID\""), "缺少发放操作");
        assertTrue(tpl.contains("name=\"month\""), "缺少月份筛选");
        assertTrue(tpl.contains("name=\"worker\""), "缺少工人筛选");
        assertTrue(tpl.contains("name=\"status\""), "缺少状态筛选");
        assertTrue(tpl.contains("自动计算"), "缺少自动计算入口");
        // 中文状态，不得再把英文码直接吐到页面
        assertFalse(tpl.contains(">${r.status}<"), "页面仍直接渲染英文状态码");
    }

    @Test
    void reportForm_capturesUnitPrice() throws Exception {
        String detail = res("templates/merchant/erp/work-order-detail.html");
        assertTrue(detail.contains("name=\"unitPrice\""), "报工表单缺少计件单价输入");
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantErpController.java");
        assertTrue(src.contains("@RequestParam(required = false) String unitPrice"), "报工端点未接收单价");
        assertTrue(src.contains("erpService.reportProcess(processId, qty, worker, price)"), "单价未透传到 Service");
        String svc = readRepo("mod-saas-core/src/main/java/com/lenscabin/saas/service/MerchantErpService.java");
        assertTrue(svc.contains("p.setUnitPrice(unitPrice.setScale(2"), "报工未把单价写入工序");
    }

    /** 重复计算不翻倍 + month 空值不 NPE（静态源码断言 + 真实静态调用）。 */
    @Test
    void service_calculationIsIdempotentAndMonthSafe() throws Exception {
        String svc = readRepo("mod-saas-core/src/main/java/com/lenscabin/saas/service/MerchantErpService.java");
        assertTrue(svc.contains("wage = existing.get(key)"), "计算未按 (工人,工序) 复用已有记录");
        assertTrue(svc.contains("upsert"), "计算未实现 upsert 语义");
        assertFalse(svc.contains("forEach(w -> { w.setStatus(\"DRAFT\"); wageRepo.save(w); })"),
                "仍在重置旧记录为 DRAFT 并追加，重复计算会翻倍");
        assertFalse(svc.contains("month.equals(p.getCompletedAt()"),
                "仍直接用未归一的 month 比较，null 会 NPE");
        assertTrue(svc.contains("normalizeMonth(month)"), "计算未做月份归一");

        assertEquals("202612", com.lenscabin.saas.service.MerchantErpService.normalizeMonth("2026-12"));
        assertEquals("202612", com.lenscabin.saas.service.MerchantErpService.normalizeMonth("202612"));
        assertEquals("202612", com.lenscabin.saas.service.MerchantErpService.normalizeMonth("2026/12"));
        assertNull(com.lenscabin.saas.service.MerchantErpService.normalizeMonth("bad-month"));
        String current = com.lenscabin.saas.service.MerchantErpService.normalizeMonth(null);
        assertNotNull(current, "month 为 null 不能抛 NPE，应取当前月");
        assertTrue(current.matches("\\d{6}"), "当前月格式应为 yyyyMM");
    }

    @Test
    void controller_hasStatusFlowAndViewModels() throws Exception {
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantErpController.java");
        assertTrue(src.contains("@PostMapping(\"/wages/status\")"), "缺少状态流转端点");
        assertTrue(src.contains("已发放的工资不能退回"), "已发放状态缺少保护");
        assertFalse(src.contains("\"」已\" + label"), "状态提示文案「已」重复，会显示「已已确认」");
        assertTrue(src.contains("class WageRow"), "缺少工资行视图模型");
        assertTrue(src.contains("class WageGroup"), "缺少按工人分组视图模型");
        assertTrue(src.contains("class WageWorker"), "缺少工人排行视图模型");
        assertTrue(src.contains("class WageBucket"), "缺少工序分布视图模型");
        assertTrue(src.contains("model.addAttribute(\"groups\", groups)"), "未向模板提供分组台账");
        assertTrue(src.contains("getStatusLabel()"), "缺少工资状态中文标签视图模型");
        assertTrue(src.contains("MerchantErpService.normalizeMonth(month)"), "控制器未做月份归一");
    }

    /** 真实 Thymeleaf/SpEL 渲染：锁死不出现 EL1008E / 语法错误 / 页面截断。 */
    @Test
    void wagePage_renderWithRealEngine() throws Exception {
        com.lenscabin.common.entity.MerchantPieceRateWage w = new com.lenscabin.common.entity.MerchantPieceRateWage();
        w.setId(7L);
        w.setFactoryId(1L);
        w.setWorkerName("张师傅");
        w.setMonth("202612");
        w.setProcessType("CUTTING");
        w.setProcessName("开料");
        w.setTotalQty(120);
        w.setUnitPrice(new BigDecimal("1.50"));
        w.setTotalWage(new BigDecimal("180.00"));
        w.setStatus("CONFIRMED");

        com.lenscabin.merchant.controller.MerchantErpController.WageRow row =
                new com.lenscabin.merchant.controller.MerchantErpController.WageRow(
                        w, "已确认", "brand");
        com.lenscabin.merchant.controller.MerchantErpController.WageGroup group =
                new com.lenscabin.merchant.controller.MerchantErpController.WageGroup(
                        "张师傅", new BigDecimal("180.00"), 120, List.of(row));

        Map<String, Object> vars = baseVars();
        vars.put("rows", List.of(row));
        vars.put("wages", List.of(row));
        vars.put("groups", List.of(group));
        vars.put("workerRanks", List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.WageWorker(
                        "张师傅", new BigDecimal("180.00"), 120, 1, new BigDecimal("1.50"))));
        vars.put("processBuckets", List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.WageBucket("开料", new BigDecimal("180.00"), 100)));
        vars.put("monthWage", "¥180.00");
        vars.put("monthQty", 120);
        vars.put("workerCount", 1);

        String html = render("erp/wages", vars);
        assertTrue(html.contains("</html>"), "工资页渲染截断");
        assertTrue(html.contains("张师傅"), "未渲染工人名");
        assertTrue(html.contains("开料"), "未渲染工序名");
        assertTrue(html.contains("¥180.00"), "未渲染计件金额");
        assertTrue(html.contains("¥1.50"), "未渲染计件单价");
        assertTrue(html.contains("已确认"), "未渲染中文状态");
        assertTrue(html.contains("发放"), "未渲染发放操作");
        assertTrue(html.contains("2026年12月"), "未渲染月份中文标签");
        assertTrue(html.contains("/merchant/erp/wages/status"), "未渲染状态流转端点");
        assertFalse(html.contains(">CONFIRMED<"), "页面仍吐英文状态码");

        // 空态：正常出页，不抛模板异常
        vars.put("rows", List.of());
        vars.put("wages", List.of());
        vars.put("groups", List.of());
        vars.put("workerRanks", List.of());
        vars.put("processBuckets", List.of());
        vars.put("monthWage", "¥0.00");
        vars.put("monthQty", 0);
        vars.put("workerCount", 0);
        String emptyHtml = render("erp/wages", vars);
        assertTrue(emptyHtml.contains("</html>"), "空数据页面渲染截断");
        assertTrue(emptyHtml.contains("去工单报工"), "空数据未渲染真实引导");
        assertTrue(emptyHtml.contains("还没有计件工资"), "空数据未渲染空态标题");
    }

    private Map<String, Object> baseVars() {
        Map<String, Object> vars = new HashMap<>();
        vars.put("pageTitle", "计件工资");
        vars.put("stats", com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("工资记录总数", 1),
                com.lenscabin.common.util.ListStats.stat("待确认", 0, "warn"),
                com.lenscabin.common.util.ListStats.stat("已确认", 1, "accent"),
                com.lenscabin.common.util.ListStats.stat("已发放", 0, "ok"),
                com.lenscabin.common.util.ListStats.stat("工资总额", "¥180.00", "accent")));
        vars.put("month", "202612");
        vars.put("monthInput", "2026-12");
        vars.put("monthLabel", "2026年12月");
        vars.put("worker", "");
        vars.put("status", "");
        vars.put("draftAmt", "¥0.00");
        vars.put("confirmedAmt", "¥180.00");
        vars.put("paidAmt", "¥0.00");
        vars.put("monthDraftCount", 0L);
        vars.put("monthConfirmedCount", 1L);
        vars.put("monthPaidCount", 0L);
        vars.put("maxProcessAmount", new BigDecimal("180.00"));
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

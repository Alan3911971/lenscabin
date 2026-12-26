package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 车间看板重设计回归测试（2026-12-27）。
 *
 * 业务口径：看板主体是「工序泳道」——每道工序一列，卡片为该工位在制工单；
 *          工位负载 / 近 7 日产出 / 不良分类 / 交期异常 / 库存预警 全部来自真实聚合；
 *          刷新改局部 fetch 替换，不再整页 reload。
 * 纯静态断言 + 真实 Thymeleaf/SpEL 渲染：不起 Spring、不连库。
 */
class MerchantKanbanBoardTest {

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
    void kanban_hasLanesLoadsOutputAndAlerts() throws Exception {
        String tpl = res("templates/merchant/erp/kanban.html");
        assertTrue(tpl.contains("工序泳道"), "缺少工序泳道主体");
        assertTrue(tpl.contains("工位负载"), "缺少工位负载");
        assertTrue(tpl.contains("近 7 日产出"), "缺少近 7 日产出");
        assertTrue(tpl.contains("不良分类"), "缺少不良分类");
        assertTrue(tpl.contains("需要关注"), "缺少交期异常提醒");
        assertTrue(tpl.contains("库存预警"), "缺少库存预警条");
        assertTrue(tpl.contains("车间还没有工单"), "缺少真实空态引导");
        assertTrue(tpl.contains("fragments/list-standard :: stats(${stats})")
                || tpl.contains("kb-kpi-row"), "缺少 KPI 条");
        assertTrue(tpl.contains("本工位暂无在制工单"), "缺少工位空态");
        assertTrue(tpl.contains("kbToggleFull"), "缺少全屏按钮");
    }

    @Test
    void kanban_usesPartialRefreshNotFullReload() throws Exception {
        String tpl = res("templates/merchant/erp/kanban.html");
        assertFalse(tpl.contains("location.reload()"), "看板仍是整页刷新，会闪白并丢失滚动位置");
        assertTrue(tpl.contains("kbRefresh"), "缺少局部刷新函数");
        assertTrue(tpl.contains("kbLanes"), "局部刷新未定位到泳道容器");
        assertTrue(tpl.contains("setInterval(kbRefresh, 30000)"), "缺少 30 秒自动刷新");
    }

    @Test
    void kanban_dropsHardcodedIsolatedDarkPalette() throws Exception {
        String tpl = res("templates/merchant/erp/kanban.html");
        // 旧版把深色写死在行内样式里，与全站青绿 v3 大屏体系脱节
        assertFalse(tpl.contains("#0f172a;color:#fff"), "仍残留旧版硬编码深色行内样式");
        assertFalse(tpl.contains("background:#1e293b"), "仍残留旧版硬编码深色卡片");
        assertFalse(tpl.contains("background:#451a1a"), "仍残留旧版硬编码深色告警条");
        assertTrue(tpl.contains("--kb-accent: #0e7a6b"), "未使用青绿 v3 令牌");
    }

    @Test
    void controller_aggregatesRealWorkshopData() throws Exception {
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantErpController.java");
        assertTrue(src.contains("class KanbanLane"), "缺少工序泳道视图模型");
        assertTrue(src.contains("class KanbanCard"), "缺少看板卡片视图模型");
        assertTrue(src.contains("class KanbanLoad"), "缺少工位负载视图模型");
        assertTrue(src.contains("class KanbanOutput"), "缺少产出视图模型");
        assertTrue(src.contains("findByWorkOrderIdInOrderByWorkOrderIdAscProcessSeqAsc"), "工序未批量取，存在 N+1");
        assertTrue(src.contains("model.addAttribute(\"lanes\", lanes)"), "未向模板提供工序泳道");
        assertTrue(src.contains("model.addAttribute(\"loads\", loads)"), "未向模板提供工位负载");
        assertTrue(src.contains("model.addAttribute(\"outputs\", outputs)"), "未向模板提供产出趋势");
        assertTrue(src.contains("model.addAttribute(\"lowStock\", lowStock)"), "未向模板提供库存预警");
        assertTrue(src.contains("m.getMinStock() > 0 && m.getCurrentStock() <= m.getMinStock()"),
                "库存预警口径未与物料库存页对齐");
    }

    /** 真实 Thymeleaf/SpEL 渲染：锁死看板页不出现 EL1008E / 语法错误 / 页面截断。 */
    @Test
    void kanban_rendersWithRealEngine() throws Exception {
        java.time.LocalDate today = java.time.LocalDate.now();
        com.lenscabin.common.entity.MerchantWorkOrder wo = new com.lenscabin.common.entity.MerchantWorkOrder();
        wo.setId(1L);
        wo.setFactoryId(1L);
        wo.setWorkOrderNo("WO2026122700001");
        wo.setProductName("钛合金半框镜架");
        wo.setTotalQty(20);
        wo.setCompletedQty(8);
        wo.setDefectiveQty(1);
        wo.setStatus("IN_PROCESS");
        wo.setPriority("URGENT");
        wo.setScheduledDate(today.minusDays(1));
        wo.setCreatedAt(java.time.LocalDateTime.now());

        com.lenscabin.common.entity.MerchantWorkOrderProcess p = new com.lenscabin.common.entity.MerchantWorkOrderProcess();
        p.setId(5L);
        p.setWorkOrderId(1L);
        p.setProcessSeq(2);
        p.setProcessType("POLISHING");
        p.setProcessName("抛光");
        p.setStatus("IN_PROCESS");
        p.setAssignedWorker("王师傅");
        p.setReportedQty(8);
        p.setCreatedAt(java.time.LocalDateTime.now());

        com.lenscabin.merchant.controller.MerchantErpController.KanbanCard card =
                new com.lenscabin.merchant.controller.MerchantErpController.KanbanCard(
                        5L, "WO2026122700001", "钛合金半框镜架", 20, 8, 1, "IN_PROCESS", "王师傅", 2,
                        "RUNNING", "URGENT", today.minusDays(1));

        java.util.Map<String, Object> vars = new java.util.HashMap<>();
        vars.put("pageTitle", "车间看板");
        vars.put("stats", com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("工单总数", 1),
                com.lenscabin.common.util.ListStats.stat("在制工单", 1, "warn"),
                com.lenscabin.common.util.ListStats.stat("生产中", 1, "accent"),
                com.lenscabin.common.util.ListStats.stat("已完成", 0, "ok"),
                com.lenscabin.common.util.ListStats.stat("待排产", 0, "warn"),
                com.lenscabin.common.util.ListStats.stat("不良品", 1, "danger")));
        vars.put("lanes", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.KanbanLane(
                        "抛光", "001", java.util.List.of(card), 3)));
        vars.put("loads", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.KanbanLoad("抛光", 1, 2, 3)));
        vars.put("maxLoad", 3L);
        vars.put("defects", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.KanbanDefect("SCRATCH", 4)));
        vars.put("maxDefect", 4);
        vars.put("outputs", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.KanbanOutput(today, 12),
                new com.lenscabin.merchant.controller.MerchantErpController.KanbanOutput(today.minusDays(1), 8)));
        vars.put("maxOutput", 12);
        vars.put("alerts", java.util.List.of(wo));
        vars.put("lowStock", java.util.List.of());
        vars.put("qcTotal", 20);
        vars.put("qcDefect", 1);
        vars.put("qcPass", 5);
        vars.put("qcRate", "95.0%");
        vars.put("wageTotal", "¥1,280.00");
        vars.put("monthWage", "¥640.00");
        vars.put("curMonth", "202612");
        vars.put("today", today);
        vars.put("totalOrders", 1);
        vars.put("activeCount", 1);
        vars.put("cancelledCount", 0);
        vars.put("denom", 1);

        String html = render("erp/kanban", vars);
        assertTrue(html.contains("</html>"), "看板页面渲染截断");
        assertTrue(html.contains("工序泳道"), "看板未渲染工序泳道");
        assertTrue(html.contains("抛光"), "看板未渲染工序名");
        assertTrue(html.contains("WO2026122700001"), "看板未渲染真实工单号");
        assertTrue(html.contains("钛合金半框镜架"), "看板未渲染产品名");
        assertTrue(html.contains("王师傅"), "看板未渲染工人");
        assertTrue(html.contains("工位负载"), "看板未渲染工位负载");
        assertTrue(html.contains("SCRATCH"), "看板未渲染不良分类");
        assertTrue(html.contains("¥1,280.00"), "看板未渲染累计工资");
        assertTrue(html.contains("逾期"), "逾期提醒未渲染");

        // 空态：泳道、负载、产出、不良全部为空时也须正常出页
        vars.put("lanes", java.util.List.of());
        vars.put("loads", java.util.List.of());
        vars.put("outputs", java.util.List.of());
        vars.put("defects", java.util.List.of());
        vars.put("alerts", java.util.List.of());
        vars.put("lowStock", java.util.List.of());
        vars.put("totalOrders", 0);
        vars.put("activeCount", 0);
        vars.put("maxLoad", 0L);
        vars.put("maxOutput", 0);
        vars.put("maxDefect", 0);
        String emptyHtml = render("erp/kanban", vars);
        assertTrue(emptyHtml.contains("车间还没有工单"), "空数据未渲染看板空态");
        assertTrue(emptyHtml.contains("</html>"), "空数据页面渲染截断");
    }

    private static java.nio.file.Path templatesDir() {
        java.nio.file.Path cur = java.nio.file.Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            java.nio.file.Path c = cur.resolve("src/main/resources/templates");
            if (java.nio.file.Files.isDirectory(c)) return c;
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到 merchant 模板目录");
    }

    private static String render(String template, java.util.Map<String, Object> vars) {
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

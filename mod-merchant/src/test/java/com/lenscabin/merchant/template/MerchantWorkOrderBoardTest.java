package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 工单管理重设计回归测试（2026-12-26）。
 *
 * 业务口径：工单列表按「指标卡 + 五阶段流水线 + 在制工单队列 + 工序负荷/交期异常/来源分布」
 *          呈现；批量下达/完工/关闭与单条下达走同一受控端点，按 factoryId 校验归属；
 *          详情页按工序逐条报工；新建表单字段不重复提交。
 * 纯静态断言：不起 Spring、不连库。
 */
class MerchantWorkOrderBoardTest {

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
            if (Files.isRegularFile(p)) {
                return Files.readString(p, StandardCharsets.UTF_8);
            }
            cur = cur.getParent();
        }
        fail("找不到仓库文件: " + rel);
        return "";
    }

    @Test
    void workOrderList_hasPipelineQueueAndSideDistributions() throws Exception {
        String tpl = res("templates/merchant/erp/work-orders.html");
        assertTrue(tpl.contains("fragments/list-standard :: stats(${stats})"), "工单列表缺少全量指标卡片段");
        assertTrue(tpl.contains("工单流水线"), "缺少五阶段流水线");
        for (String stage : new String[]{"待排产", "已下达", "生产中", "已完成", "已关闭"}) {
            assertTrue(tpl.contains(stage), "工单流水线缺少阶段: " + stage);
        }
        assertTrue(tpl.contains("在制工单队列"), "缺少在制工单队列");
        assertTrue(tpl.contains("工序负荷分布"), "缺少工序负荷分布");
        assertTrue(tpl.contains("交期与质量异常"), "缺少交期与质量异常提醒");
        assertTrue(tpl.contains("工单来源"), "缺少工单来源分布");
        assertTrue(tpl.contains("wo-proc-track"), "队列缺少工序进度可视化");
        assertTrue(tpl.contains("woBatchForm"), "缺少批量操作表单");
        assertTrue(tpl.contains("woBatch('RELEASED')"), "缺少批量下达");
        assertTrue(tpl.contains("woBatch('COMPLETED')"), "缺少批量完工");
        assertTrue(tpl.contains("woBatch('CLOSED')"), "缺少批量关闭");
        assertTrue(tpl.contains("还没有生产工单"), "缺少真实空态引导");
    }

    @Test
    void controller_aggregatesRealDataAndScopesFactory() throws Exception {
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantErpController.java");
        assertTrue(src.contains("@PostMapping(\"/work-orders/batch-status\")"), "缺少工单批量状态接口");
        assertTrue(src.contains("fId.equals(wo.getFactoryId())"), "批量状态接口未校验工厂归属");
        assertTrue(src.contains("findByWorkOrderIdInOrderByWorkOrderIdAscProcessSeqAsc"), "未批量聚合工序，存在 N+1 风险");
        assertTrue(src.contains("model.addAttribute(\"today\", today)"), "未向模板提供逾期判断基准日");
        assertTrue(src.contains("model.addAttribute(\"progressMap\", progressMap)"), "未向模板提供逐单工序进度");
        assertTrue(src.contains("model.addAttribute(\"stages\", stages)"), "未向模板提供五阶段流水线");
        String repo = readRepo("mod-common/src/main/java/com/lenscabin/common/repository/MerchantWorkOrderProcessRepository.java");
        assertTrue(repo.contains("findByWorkOrderIdInOrderByWorkOrderIdAscProcessSeqAsc"), "Repository 缺少批量工序查询");
    }

    @Test
    void workOrderDetail_hasProcessReporting() throws Exception {
        String tpl = res("templates/merchant/erp/work-order-detail.html");
        assertTrue(tpl.contains("/merchant/erp/work-orders/process/report"), "详情页缺少真实报工端点");
        assertTrue(tpl.contains("name=\"processId\""), "报工表单缺少工序 ID");
        assertTrue(tpl.contains("name=\"qty\""), "报工表单缺少数量");
        assertTrue(tpl.contains("name=\"worker\""), "报工表单缺少工人");
        assertTrue(tpl.contains("质检记录"), "详情页缺少质检记录");
    }

    @Test
    void createForm_hasNoDuplicateNotesField() throws Exception {
        String tpl = res("templates/merchant/erp/work-order-form.html");
        int count = 0;
        int idx = 0;
        while ((idx = tpl.indexOf("name=\"notes\"", idx)) != -1) {
            count++;
            idx += 1;
        }
        assertEquals(1, count, "新建工单表单的 notes 字段重复提交");
        assertTrue(tpl.contains("<span class=\"sx-n\">1</span>"), "表单缺少首个 sx 分区序号");
        assertTrue(tpl.contains("SPECTACLE_ORDER"), "来源下拉缺少配镜单选项");
    }

    /** 真实 Thymeleaf/SpEL 渲染：锁死三页不出现 EL1008E / 语法错误 / 页面截断。 */
    @Test
    void workOrderPages_renderWithRealEngine() throws Exception {
        java.time.LocalDate today = java.time.LocalDate.now();
        com.lenscabin.common.entity.MerchantWorkOrder wo = new com.lenscabin.common.entity.MerchantWorkOrder();
        wo.setId(1L);
        wo.setFactoryId(1L);
        wo.setWorkOrderNo("WO2026122600001");
        wo.setProductName("钛架半框");
        wo.setTotalQty(10);
        wo.setCompletedQty(4);
        wo.setDefectiveQty(1);
        wo.setStatus("IN_PROCESS");
        wo.setPriority("URGENT");
        wo.setScheduledDate(today.minusDays(1));
        wo.setSourceType("SPECTACLE_ORDER");
        wo.setSourceNo("LC20261226001");
        wo.setCustomerName("张女士");
        wo.setCurrentProcessSeq(3);
        wo.setCreatedAt(java.time.LocalDateTime.now());

        String[][] names = {{"STAMPING", "冲压"}, {"POLISHING", "抛光"}, {"PLATING", "电镀"},
                {"PAINTING", "喷漆"}, {"ASSEMBLY", "组装"}, {"EDGING", "磨边"}};
        java.util.List<com.lenscabin.common.entity.MerchantWorkOrderProcess> procs = new java.util.ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            com.lenscabin.common.entity.MerchantWorkOrderProcess p = new com.lenscabin.common.entity.MerchantWorkOrderProcess();
            p.setId((long) (i + 1));
            p.setWorkOrderId(1L);
            p.setProcessSeq(i + 1);
            p.setProcessType(names[i][0]);
            p.setProcessName(names[i][1]);
            p.setStatus(i < 3 ? "COMPLETED" : "PENDING");
            p.setReportedQty(i < 3 ? 10 : 0);
            p.setApprovedQty(i < 3 ? 9 : 0);
            p.setDefectiveQty(i < 3 ? 1 : 0);
            p.setAssignedWorker("王师傅");
            p.setUnitPrice(java.math.BigDecimal.valueOf(1.5));
            procs.add(p);
        }
        com.lenscabin.common.entity.MerchantQualityInspection qc = new com.lenscabin.common.entity.MerchantQualityInspection();
        qc.setInspectionNo("QC202612260001");
        qc.setInspectionType("FINAL");
        qc.setTotalQty(10);
        qc.setDefectiveQty(1);
        qc.setDefectiveRate(java.math.BigDecimal.valueOf(10.00));
        qc.setResult("PASS");

        java.util.Map<String, Object> vars = new java.util.HashMap<>();
        vars.put("pageTitle", "工单管理");
        vars.put("stats", com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("工单总数", 1),
                com.lenscabin.common.util.ListStats.stat("待排产", 0, "warn"),
                com.lenscabin.common.util.ListStats.stat("生产中", 1, "accent"),
                com.lenscabin.common.util.ListStats.stat("已完成", 0, "ok"),
                com.lenscabin.common.util.ListStats.stat("紧急工单", 1, "danger")));
        vars.put("orders", java.util.List.of(wo));
        vars.put("progressMap", java.util.Map.of(1L,
                new com.lenscabin.merchant.controller.MerchantErpController.WoProgress(3, 6, "喷漆")));
        vars.put("stages", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.WoStage("PENDING", "待排产", 0),
                new com.lenscabin.merchant.controller.MerchantErpController.WoStage("RELEASED", "已下达", 0),
                new com.lenscabin.merchant.controller.MerchantErpController.WoStage("IN_PROCESS", "生产中", 1),
                new com.lenscabin.merchant.controller.MerchantErpController.WoStage("COMPLETED", "已完成", 0),
                new com.lenscabin.merchant.controller.MerchantErpController.WoStage("CLOSED", "已关闭", 0)));
        vars.put("loads", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.WoLoad("喷漆", 1, 0)));
        vars.put("alerts", java.util.List.of(wo));
        vars.put("sources", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.WoSource("SPECTACLE_ORDER", 1)));
        vars.put("denom", 1);
        vars.put("totalOrders", 1);
        vars.put("activeCount", 1);
        vars.put("cancelledCount", 0);
        vars.put("overdueCount", 1);
        vars.put("today", today);
        vars.put("status", "ACTIVE");
        vars.put("priority", "");
        vars.put("q", "");

        String listHtml = render("erp/work-orders", vars);
        assertTrue(listHtml.contains("</html>"), "工单列表页面渲染截断");
        assertTrue(listHtml.contains("WO2026122600001"), "工单列表未渲染真实工单号");
        assertTrue(listHtml.contains("工单流水线") && listHtml.contains("工序负荷分布"), "工单看板区块缺失");
        assertTrue(listHtml.contains("逾期"), "逾期提醒未渲染");

        vars.put("pageTitle", "工单详情");
        vars.put("order", wo);
        vars.put("processes", procs);
        vars.put("inspections", java.util.List.of(qc));
        String detailHtml = render("erp/work-order-detail", vars);
        assertTrue(detailHtml.contains("</html>"), "工单详情页面渲染截断");
        assertTrue(detailHtml.contains("/merchant/erp/work-orders/process/report"), "详情页未渲染报工表单");
        assertTrue(detailHtml.contains("QC202612260001"), "详情页未渲染质检记录");

        vars.put("pageTitle", "新建工单");
        vars.put("boms", java.util.List.of());
        vars.put("recipes", new java.util.LinkedHashMap<String, String>());
        String formHtml = render("erp/work-order-form", vars);
        assertTrue(formHtml.contains("</html>"), "新建工单页面渲染截断");
        assertTrue(formHtml.contains("woCreateForm"), "新建工单表单未渲染");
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

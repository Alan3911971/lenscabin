package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 品质管控重设计回归测试（2026-12-27）。
 *
 * 业务口径：质检按三阶段（首检/巡检/成品检）呈现，不良分类追根因，检验员看绩效，工单质量排名；
 *          **合格率口径 = 合格件数 ÷ 检验件数**（旧实现误用「合格单数 ÷ 检验件数」，单位错配）；
 *          列表与详情全部显示中文标签，不暴露英文枚举码。
 * 纯静态断言 + 真实 Thymeleaf/SpEL 渲染：不起 Spring、不连库。
 */
class MerchantQcBoardTest {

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
    void qcList_hasStageFlowParetoInspectorAndRanking() throws Exception {
        String tpl = res("templates/merchant/erp/qc.html");
        assertTrue(tpl.contains("fragments/list-standard :: stats(${stats})"), "质检列表缺少全量指标卡片段");
        assertTrue(tpl.contains("质检三阶段"), "缺少质检三阶段流水线");
        for (String stage : new String[]{"首检", "巡检", "成品检"}) {
            assertTrue(tpl.contains(stage), "三阶段缺少: " + stage);
        }
        assertTrue(tpl.contains("不良分类"), "缺少不良分类分布");
        assertTrue(tpl.contains("检验员绩效"), "缺少检验员绩效");
        assertTrue(tpl.contains("工单质量排名"), "缺少工单质量排名");
        assertTrue(tpl.contains("还没有质检记录"), "缺少真实空态引导");
        assertTrue(tpl.contains("/merchant/erp/qc/create"), "缺少真实保存端点");
        assertTrue(tpl.contains("/merchant/erp/qc/{id}"), "缺少质检详情入口");
    }

    @Test
    void qcForm_capturesAllEntityFields() throws Exception {
        String tpl = res("templates/merchant/erp/qc.html");
        for (String field : new String[]{"workOrderId", "inspectionType", "totalQty", "defectiveQty",
                "defectCategory", "result", "inspector", "materialBatchNo", "defectDescription", "remark"}) {
            assertTrue(tpl.contains("name=\"" + field + "\""), "新建质检表单缺少字段: " + field);
        }
    }

    @Test
    void qcDetail_hasFullRecordAndSiblingChain() throws Exception {
        String tpl = res("templates/merchant/erp/qc-detail.html");
        assertTrue(tpl.contains("质检记录明细"), "缺少质检记录明细");
        assertTrue(tpl.contains("同工单质检记录"), "缺少同工单质检链路");
        assertTrue(tpl.contains("判定说明"), "缺少判定说明");
        assertTrue(tpl.contains("质检记录不存在或不属于本厂"), "不存在的质检单缺少 200 安全空态");
        assertTrue(tpl.contains("原料批次号"), "明细缺少原料批次号");
        assertTrue(tpl.contains("不良描述"), "明细缺少不良描述");
    }

    @Test
    void passRate_usesQtyNotRecordCount() throws Exception {
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantErpController.java");
        // 单位错配回归：合格率必须是「合格件数 ÷ 检验件数」
        assertFalse(src.contains("qcPass * 100.0 / qcTotal"), "合格率仍用「合格单数 ÷ 检验件数」，单位错配");
        assertTrue(src.contains("int goodQty = Math.max(0, totalQty - defectiveQty);"),
                "缺少合格件数推导");
        assertTrue(src.contains("goodQty * 100.0 / totalQty"), "合格率未按合格件数计算");
        assertTrue(src.contains("Math.max(0, qcTotal - qcDefect) * 100.0 / qcTotal"),
                "看板侧合格率仍未修正单位错配");
    }

    @Test
    void controller_validatesQcInputAndScopesFactory() throws Exception {
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantErpController.java");
        assertTrue(src.contains("fId.equals(wo.getFactoryId())"), "新建质检未校验工单工厂归属");
        assertTrue(src.contains("qc.getDefectiveQty() > qc.getTotalQty()"), "未校验不良数不得超过检验数");
        assertTrue(src.contains("qc.getTotalQty() <= 0"), "未校验检验数必须大于 0");
        assertTrue(src.contains("class QcStage"), "缺少三阶段视图模型");
        assertTrue(src.contains("class QcDefect"), "缺少不良分类视图模型");
        assertTrue(src.contains("class QcInspector"), "缺少检验员绩效视图模型");
        assertTrue(src.contains("class QcOrderRank"), "缺少工单质量排名视图模型");
        assertTrue(src.contains("class QcRow"), "缺少质检记录行视图模型");
        assertTrue(src.contains("model.addAttribute(\"rows\", rows)"), "未向模板提供质检记录行");
        assertTrue(src.contains("QC_TYPE_LABELS"), "缺少质检类型中文映射");
        assertTrue(src.contains("QC_DEFECT_LABELS"), "缺少不良分类中文映射");
        assertTrue(src.contains("QC_RESULT_LABELS"), "缺少质检结论中文映射");
    }

    /** 真实 Thymeleaf/SpEL 渲染：锁死两页不出现 EL1008E / 语法错误 / 页面截断。 */
    @Test
    void qcPages_renderWithRealEngine() throws Exception {
        com.lenscabin.common.entity.MerchantQualityInspection qc =
                new com.lenscabin.common.entity.MerchantQualityInspection();
        qc.setId(11L);
        qc.setFactoryId(1L);
        qc.setInspectionNo("QC202612270001");
        qc.setWorkOrderId(7L);
        qc.setInspectionType("FINAL");
        qc.setInspector("张质检");
        qc.setTotalQty(100);
        qc.setDefectiveQty(3);
        qc.setDefectiveRate(new java.math.BigDecimal("3.00"));
        qc.setDefectCategory("SCRATCH");
        qc.setDefectDescription("左镜腿表面划痕 3 处");
        qc.setResult("FAIL");
        qc.setMaterialBatchNo("B20261227");
        qc.setRemark("返工处理");
        qc.setInspectionDate(java.time.LocalDateTime.now());
        qc.setCreatedAt(java.time.LocalDateTime.now());

        com.lenscabin.merchant.controller.MerchantErpController.QcRow row =
                new com.lenscabin.merchant.controller.MerchantErpController.QcRow(
                        qc, "WO2026122700007", "钛合金半框镜架", "成品检", "不合格", "划痕");

        java.util.Map<String, Object> vars = new java.util.HashMap<>();
        vars.put("pageTitle", "品质管控");
        vars.put("stats", com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("质检单数", 1),
                com.lenscabin.common.util.ListStats.stat("检验件数", "100 件", "accent"),
                com.lenscabin.common.util.ListStats.stat("不良件数", "3 件", "danger"),
                com.lenscabin.common.util.ListStats.stat("合格率", "97.0%", "ok"),
                com.lenscabin.common.util.ListStats.stat("不良率", "3.00%", "warn"),
                com.lenscabin.common.util.ListStats.stat("待处理结论", 1, "danger")));
        vars.put("rows", java.util.List.of(row));
        vars.put("inspections", java.util.List.of(row));
        vars.put("orders", java.util.List.of());
        vars.put("stages", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.QcStage("FIRST", "首检", 100, 1, "1.0%"),
                new com.lenscabin.merchant.controller.MerchantErpController.QcStage("PATROL", "巡检", 0, 0, "0%"),
                new com.lenscabin.merchant.controller.MerchantErpController.QcStage("FINAL", "成品检", 100, 2, "2.0%")));
        vars.put("defects", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.QcDefect("划痕", 3)));
        vars.put("maxDefect", 3);
        vars.put("inspectors", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.QcInspector("张质检", 100, 3, 1, "97.0%")));
        vars.put("orderRanks", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.QcOrderRank(
                        7L, "WO2026122700007", "钛合金半框镜架", 100, 3, "3.0%")));
        vars.put("typeLabels", java.util.Map.of("FIRST", "首检", "PATROL", "巡检", "FINAL", "成品检"));
        vars.put("defectLabels", java.util.Map.of("SCRATCH", "划痕"));
        vars.put("resultLabels", java.util.Map.of("PASS", "合格", "FAIL", "不合格", "REWORK", "返工"));
        vars.put("totalQty", 100);
        vars.put("defectiveQty", 3);
        vars.put("passRate", "97.0%");
        vars.put("defectRate", "3.00%");
        vars.put("workOrderId", null);
        vars.put("type", "");
        vars.put("result", "");
        vars.put("category", "");
        vars.put("q", "");

        String listHtml = render("erp/qc", vars);
        assertTrue(listHtml.contains("</html>"), "质检列表页面渲染截断");
        assertTrue(listHtml.contains("QC202612270001"), "质检列表未渲染质检单号");
        assertTrue(listHtml.contains("WO2026122700007"), "质检列表未渲染工单号（应为工单号而非数字 ID）");
        assertTrue(listHtml.contains("成品检"), "质检列表未渲染中文类型");
        assertTrue(listHtml.contains("划痕"), "质检列表未渲染中文不良分类");
        assertTrue(listHtml.contains("不合格"), "质检列表未渲染中文结论");
        assertTrue(listHtml.contains("3.00%"), "质检列表未渲染带 % 的不良率");
        assertTrue(listHtml.contains("张质检"), "质检列表未渲染检验员");
        assertFalse(listHtml.contains(">FINAL<"), "质检列表暴露了英文枚举码");
        assertFalse(listHtml.contains(">PASS<"), "质检列表暴露了英文结论码");

        vars.put("pageTitle", "质检详情");
        vars.put("qc", qc);
        vars.put("order", null);
        vars.put("orderNo", "WO2026122700007");
        vars.put("productName", "钛合金半框镜架");
        vars.put("typeLabel", "成品检");
        vars.put("resultLabel", "不合格");
        vars.put("defectLabel", "划痕");
        vars.put("rate", "3.00%");
        vars.put("siblings", java.util.List.of(row));
        String detailHtml = render("erp/qc-detail", vars);
        assertTrue(detailHtml.contains("</html>"), "质检详情页面渲染截断");
        assertTrue(detailHtml.contains("左镜腿表面划痕 3 处"), "详情页未渲染不良描述");
        assertTrue(detailHtml.contains("B20261227"), "详情页未渲染批次号");
        assertTrue(detailHtml.contains("返工处理"), "详情页未渲染备注");
        assertTrue(detailHtml.contains("3.00%"), "详情页未渲染不良率");

        // 空态与不存在的质检单：均须正常出页，不抛模板异常
        vars.put("rows", java.util.List.of());
        vars.put("inspections", java.util.List.of());
        vars.put("stages", java.util.List.of());
        vars.put("defects", java.util.List.of());
        vars.put("inspectors", java.util.List.of());
        vars.put("orderRanks", java.util.List.of());
        vars.put("totalQty", 0);
        vars.put("defectiveQty", 0);
        String emptyHtml = render("erp/qc", vars);
        assertTrue(emptyHtml.contains("还没有质检记录"), "空数据未渲染质检空态");
        assertTrue(emptyHtml.contains("</html>"), "空数据页面渲染截断");

        vars.put("qc", null);
        vars.put("siblings", java.util.List.of());
        String missingHtml = render("erp/qc-detail", vars);
        assertTrue(missingHtml.contains("质检记录不存在或不属于本厂"), "不存在质检单未渲染安全空态");
        assertTrue(missingHtml.contains("</html>"), "不存在质检单页面渲染截断");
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

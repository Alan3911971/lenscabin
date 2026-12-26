package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * BOM 配方重设计回归测试（2026-12-27）。
 *
 * 业务口径：BOM 是「同一配方编号下的多行成分」，故按配方组呈现；
 *          保存时自动从物料档案带出 materialName / unit；
 *          工序流程 processFlow 真正启用（保存、渲染、建工单按流程生成工序）；
 *          删除按配方编号整体删除并校验工厂归属。
 * 纯静态断言 + 真实 Thymeleaf/SpEL 渲染：不起 Spring、不连库。
 */
class MerchantBomBoardTest {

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
    void bomList_hasGroupOverviewAndFlowPicker() throws Exception {
        String tpl = res("templates/merchant/erp/bom.html");
        assertTrue(tpl.contains("fragments/list-standard :: stats(${stats})"), "BOM 列表缺少全量指标卡片段");
        assertTrue(tpl.contains("配方总览"), "缺少配方总览");
        assertTrue(tpl.contains("成分分类分布"), "缺少成分分类分布");
        assertTrue(tpl.contains("缺料配方"), "缺少缺料配方");
        assertTrue(tpl.contains("还没有配方"), "缺少真实空态引导");
        assertTrue(tpl.contains("bomAddLine"), "新建配方缺少多行成分添加");
        assertTrue(tpl.contains("bomToggleGroup"), "配方组缺少展开成分明细");
        assertTrue(tpl.contains("bomProcessFlow"), "工序流程选择器缺少隐藏字段");
        assertTrue(tpl.contains("/merchant/erp/bom/save"), "缺少真实保存端点");
        assertTrue(tpl.contains("processOptions"), "工序流程选择器未接后端选项");
        assertTrue(tpl.contains("单套成本") || tpl.contains("小计"), "缺少成本口径展示");
    }

    @Test
    void bomDetail_hasCostFlowAndShortageCheck() throws Exception {
        String tpl = res("templates/merchant/erp/bom-detail.html");
        assertTrue(tpl.contains("配方成分明细"), "缺少成分明细");
        assertTrue(tpl.contains("工序流程"), "缺少工序流程");
        assertTrue(tpl.contains("备料检查"), "缺少备料检查");
        assertTrue(tpl.contains("配方不存在或不属于本厂"), "不存在的配方缺少 200 安全空态");
        assertTrue(tpl.contains("单套成本"), "缺少单套成本");
        assertTrue(tpl.contains("bod-flow"), "工序流程缺少步骤条");
    }

    @Test
    void controller_groupsRecipesAndScopesFactory() throws Exception {
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantErpController.java");
        assertTrue(src.contains("class BomGroup"), "缺少配方组视图模型");
        assertTrue(src.contains("class BomLine"), "缺少成分行视图模型");
        assertTrue(src.contains("b.setMaterialName(m.getMaterialName())"), "保存时未自动带出物料名");
        assertTrue(src.contains("b.setUnit(m.getUnit())"), "保存时未自动带出单位");
        assertTrue(src.contains("b.setProcessFlow("), "工序流程未写入");
        assertTrue(src.contains("@PostMapping(\"/bom/delete/{code}\")"), "删除端点未按配方编号整体删除");
        assertTrue(src.contains("erpService.deleteBom("), "删除未走受控 service 方法");
        assertTrue(src.contains("model.addAttribute(\"groups\""), "未向模板提供配方组");
        assertTrue(src.contains("model.addAttribute(\"shortageCount\""), "未向模板提供缺料配方数");
    }

    @Test
    void workOrderUsesBomProcessFlow() throws Exception {
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantErpController.java");
        assertTrue(src.contains("erpService.createWorkOrder(wo, flow)"), "建工单未按配方工序流程生成工序");
        assertTrue(src.contains("parseProcessFlow("), "工序流程未解析");
        String svc = readRepo("mod-saas-core/src/main/java/com/lenscabin/saas/service/MerchantErpService.java");
        assertTrue(svc.contains("createWorkOrder(MerchantWorkOrder wo, List<String> processCodes)"),
                "Service 未支持按工序流程创建工单");
        assertTrue(svc.contains("initProcesses(wo, processCodes)"), "Service 未按流程初始化工序");
        assertTrue(svc.contains("public void deleteBom(Long id)"), "Service 缺少受控删除方法");
        String form = res("templates/merchant/erp/work-order-form.html");
        assertTrue(form.contains("name=\"bomCode\""), "新建工单表单的 BOM 参考未真正提交配方编号");
        assertTrue(form.contains("${recipes}"), "新建工单的配方下拉未按编号去重（同一配方会重复出现）");
        assertTrue(src.contains("recipeMap.putIfAbsent"), "配方下拉未按 bomCode 去重");
    }

    /** 真实 Thymeleaf/SpEL 渲染：锁死两页不出现 EL1008E / 语法错误 / 页面截断。 */
    @Test
    void bomPages_renderWithRealEngine() throws Exception {
        com.lenscabin.common.entity.MerchantMaterial frame = new com.lenscabin.common.entity.MerchantMaterial();
        frame.setId(1L);
        frame.setFactoryId(1L);
        frame.setMaterialCode("MAT000001");
        frame.setMaterialName("钛合金镜架");
        frame.setCategory("RAW_FRAME");
        frame.setUnit("副");
        frame.setCurrentStock(3);
        frame.setMinStock(10);
        frame.setPurchasePrice(java.math.BigDecimal.valueOf(38.50));

        com.lenscabin.common.entity.MerchantMaterial lens = new com.lenscabin.common.entity.MerchantMaterial();
        lens.setId(2L);
        lens.setFactoryId(1L);
        lens.setMaterialCode("MAT000002");
        lens.setMaterialName("树脂镜片");
        lens.setCategory("LENS_BLANK");
        lens.setUnit("片");
        lens.setCurrentStock(100);
        lens.setMinStock(20);
        lens.setPurchasePrice(java.math.BigDecimal.valueOf(12.00));

        com.lenscabin.common.entity.MerchantBomItem b1 = new com.lenscabin.common.entity.MerchantBomItem();
        b1.setId(10L);
        b1.setFactoryId(1L);
        b1.setBomCode("FR-TI-01");
        b1.setProductName("钛合金半框镜架");
        b1.setMaterialId(1L);
        b1.setMaterialName("钛合金镜架");
        b1.setQuantity(1);
        b1.setUnit("副");
        b1.setProcessFlow("STAMPING,POLISHING,ASSEMBLY");
        b1.setStatus("ACTIVE");

        com.lenscabin.common.entity.MerchantBomItem b2 = new com.lenscabin.common.entity.MerchantBomItem();
        b2.setId(11L);
        b2.setFactoryId(1L);
        b2.setBomCode("FR-TI-01");
        b2.setProductName("钛合金半框镜架");
        b2.setMaterialId(2L);
        b2.setMaterialName("树脂镜片");
        b2.setQuantity(2);
        b2.setUnit("片");
        b2.setStatus("ACTIVE");

        java.util.Map<Long, com.lenscabin.common.entity.MerchantMaterial> matById = new java.util.HashMap<>();
        matById.put(1L, frame);
        matById.put(2L, lens);

        java.util.List<com.lenscabin.merchant.controller.MerchantErpController.BomLine> lines =
                java.util.Arrays.asList(
                        new com.lenscabin.merchant.controller.MerchantErpController.BomLine(
                                b1, frame, 1, java.math.BigDecimal.valueOf(38.50), 3, "镜框原料", true, "副"),
                        new com.lenscabin.merchant.controller.MerchantErpController.BomLine(
                                b2, lens, 2, java.math.BigDecimal.valueOf(12.00), 100, "镜片毛坯", false, "片"));

        java.util.List<com.lenscabin.merchant.controller.MerchantErpController.BomGroup> groups =
                java.util.List.of(new com.lenscabin.merchant.controller.MerchantErpController.BomGroup(
                        b1, lines, 3, java.math.BigDecimal.valueOf(62.50),
                        java.util.List.of("冲压", "抛光", "组装"), true));

        java.util.Map<String, Object> vars = new java.util.HashMap<>();
        vars.put("pageTitle", "BOM配方");
        vars.put("stats", com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("配方数", 1),
                com.lenscabin.common.util.ListStats.stat("配方成分行", 2, "accent"),
                com.lenscabin.common.util.ListStats.stat("单套成本", "¥62.50", "ok"),
                com.lenscabin.common.util.ListStats.stat("缺料配方", 1, "danger")));
        vars.put("groups", groups);
        vars.put("boms", java.util.Arrays.asList(b1, b2));
        vars.put("materials", java.util.Arrays.asList(frame, lens));
        vars.put("matById", matById);
        vars.put("categoryBuckets", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.MiBucket("镜框原料", 1, 1),
                new com.lenscabin.merchant.controller.MerchantErpController.MiBucket("镜片毛坯", 1, 2)));
        vars.put("maxCatStock", 2L);
        vars.put("processOptions", new String[][]{
                {"STAMPING", "冲压"}, {"POLISHING", "抛光"}, {"PLATING", "电镀"}});
        vars.put("q", "");
        vars.put("totalGroups", 1);
        vars.put("totalLines", 2);
        vars.put("shortageCount", 1);
        vars.put("withFlowCount", 1);
        vars.put("totalCost", "¥62.50");

        String listHtml = render("erp/bom", vars);
        assertTrue(listHtml.contains("</html>"), "BOM 列表页面渲染截断");
        assertTrue(listHtml.contains("FR-TI-01"), "BOM 列表未渲染配方编号");
        assertTrue(listHtml.contains("钛合金半框镜架"), "BOM 列表未渲染产品名");
        assertTrue(listHtml.contains("钛合金镜架"), "BOM 列表未渲染成分物料名");
        assertTrue(listHtml.contains("镜框原料"), "BOM 列表未渲染中文分类");
        assertTrue(listHtml.contains("缺料"), "缺料标记未渲染");
        assertTrue(listHtml.contains("冲压"), "工序流程未渲染");
        assertTrue(listHtml.contains("已选"), "工序选择器状态未初始化");

        vars.put("pageTitle", "配方详情");
        vars.put("head", b1);
        vars.put("lines", lines);
        vars.put("flow", java.util.List.of("冲压", "抛光", "组装"));
        vars.put("qtyTotal", 3L);
        vars.put("cost", "¥62.50");
        vars.put("shortage", true);
        String detailHtml = render("erp/bom-detail", vars);
        assertTrue(detailHtml.contains("</html>"), "BOM 详情页面渲染截断");
        assertTrue(detailHtml.contains("FR-TI-01"), "详情页未渲染配方编号");
        assertTrue(detailHtml.contains("钛合金镜架"), "详情页未渲染成分物料名");
        assertTrue(detailHtml.contains("¥62.50"), "详情页未渲染单套成本");
        assertTrue(detailHtml.contains("备料不足"), "详情页未渲染缺料状态");

        // 空态与不存在配方：均须正常出页，不抛模板异常
        vars.put("groups", java.util.List.of());
        vars.put("boms", java.util.List.of());
        vars.put("materials", java.util.List.of());
        vars.put("categoryBuckets", java.util.List.of());
        vars.put("maxCatStock", 0L);
        vars.put("totalGroups", 0);
        vars.put("totalLines", 0);
        vars.put("shortageCount", 0);
        String emptyHtml = render("erp/bom", vars);
        assertTrue(emptyHtml.contains("还没有配方"), "空数据未渲染配方空态");
        assertTrue(emptyHtml.contains("</html>"), "空数据页面渲染截断");

        vars.put("head", null);
        vars.put("lines", java.util.List.of());
        vars.put("flow", java.util.List.of());
        vars.put("qtyTotal", 0L);
        vars.put("cost", "¥0.00");
        vars.put("shortage", false);
        String missingHtml = render("erp/bom-detail", vars);
        assertTrue(missingHtml.contains("配方不存在或不属于本厂"), "不存在配方未渲染安全空态");
        assertTrue(missingHtml.contains("</html>"), "不存在配方页面渲染截断");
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

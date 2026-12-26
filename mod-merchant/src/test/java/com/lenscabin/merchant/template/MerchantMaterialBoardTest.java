package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 物料库存重设计回归测试（2026-12-26）。
 *
 * 业务口径：物料清单按「指标卡 + 五档库存健康 + 扫码快速出入库 + 清单 + 分类/预警/库位/流水分布」
 *          呈现；入库/出库走恢复后的真实端点并按 factoryId 校验归属；
 *          低库存口径为 minStock>0 且 currentStock<=minStock（旧实现只查库存 0，会漏报）。
 * 纯静态断言 + 真实 Thymeleaf/SpEL 渲染：不起 Spring、不连库。
 */
class MerchantMaterialBoardTest {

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
    void materialList_hasHealthFlowQueueAndSideDistributions() throws Exception {
        String tpl = res("templates/merchant/erp/materials.html");
        assertTrue(tpl.contains("fragments/list-standard :: stats(${stats})"), "物料列表缺少全量指标卡片段");
        assertTrue(tpl.contains("库存健康分档"), "缺少五档库存健康分布");
        for (String stage : new String[]{"充足", "偏低", "告急", "零库存", "未设预警"}) {
            assertTrue(tpl.contains(stage), "健康分档缺少: " + stage);
        }
        assertTrue(tpl.contains("扫码快速出入库"), "缺少扫码快速操作");
        assertTrue(tpl.contains("物料清单"), "缺少物料清单");
        assertTrue(tpl.contains("分类库存分布"), "缺少分类库存分布");
        assertTrue(tpl.contains("低库存待补货"), "缺少低库存待补货");
        assertTrue(tpl.contains("库位分布"), "缺少库位分布");
        assertTrue(tpl.contains("近期出入库"), "缺少近期出入库流水");
        assertTrue(tpl.contains("还没有物料档案"), "缺少真实空态引导");
        assertTrue(tpl.contains("mi-stock-track"), "清单缺少库存水位条");
        assertTrue(tpl.contains("/merchant/erp/materials/tx"), "缺少真实出入库端点");
        assertTrue(tpl.contains("miCreateForm"), "缺少完整新建物料档案表单");
        assertTrue(tpl.contains("inventory-chat"), "AI 库存助手真实入口被移除");
    }

    @Test
    void rowButtons_useRealIdInsteadOfLiteralExpression() throws Exception {
        String tpl = res("templates/merchant/erp/materials.html");
        assertFalse(tpl.contains("tx('${m.id}'"), "行内按钮仍使用 Thymeleaf 不解析的字面量 ${m.id}");
        assertTrue(tpl.contains("th:attr=\"data-id=${r.material.id},data-name=${r.material.materialName}"),
                "行内按钮未用 th:attr 输出真实物料 ID");
        assertTrue(tpl.contains("miOpenTx(this.getAttribute('data-id')"), "行内按钮未绑定真实操作面板");
        assertFalse(tpl.contains("stockPct.get(m.id)"), "模板仍在用 map 查找，线上会触发 EL1011E 渲染截断");
        assertFalse(tpl.contains("healthMap.get(m.id)"), "模板仍在用 healthMap 查找，应走行视图模型");
    }

    @Test
    void controller_aggregatesRealDataAndScopesFactory() throws Exception {
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantErpController.java");
        assertTrue(src.contains("@PostMapping(\"/materials/tx\")"), "缺少恢复后的出入库写入端点");
        assertTrue(src.contains("fId.equals(m.getFactoryId())"), "出入库端点未校验工厂归属");
        assertTrue(src.contains("fId.equals(existing.getFactoryId())"), "档案更新未校验工厂归属");
        assertTrue(src.contains("private static String materialHealth"), "缺少库存健康分档计算");
        assertTrue(src.contains("m.getMinStock() > 0 && m.getCurrentStock() <= m.getMinStock()"),
                "低库存口径未修正，会漏报低于预警值但大于 0 的物料");
        assertTrue(src.contains("model.addAttribute(\"rows\", rows)"), "未向模板提供预计算的行视图模型");
        assertTrue(src.contains("public static class MiRow"), "缺少行视图模型，模板将退化为 SpEL map 查找");
        assertTrue(src.contains("model.addAttribute(\"categoryBuckets\", categoryBuckets)"), "未向模板提供分类分布");
        assertTrue(src.contains("model.addAttribute(\"recentTx\""), "未向模板提供近期流水");
        assertTrue(src.contains("existing.setSupplier(m.getSupplier())"), "档案更新缺少供应商字段");
        assertTrue(src.contains("existing.setBatchNo(m.getBatchNo())"), "档案更新缺少批次号字段");
    }

    @Test
    void materialDetail_hasQuickTxFullArchiveAndFlowEmptyState() throws Exception {
        String tpl = res("templates/merchant/erp/material-detail.html");
        assertTrue(tpl.contains("/merchant/erp/materials/tx"), "详情页缺少真实出入库端点");
        assertTrue(tpl.contains("name=\"quantity\""), "快捷出入库缺少数量");
        assertTrue(tpl.contains("快捷出入库"), "缺少快捷出入库区块");
        assertTrue(tpl.contains("物料档案"), "缺少完整档案编辑");
        assertTrue(tpl.contains("name=\"supplier\""), "档案表单缺少供应商");
        assertTrue(tpl.contains("name=\"batchNo\""), "档案表单缺少批次号");
        assertTrue(tpl.contains("name=\"status\""), "档案表单缺少启用状态");
        assertTrue(tpl.contains("库存流水"), "缺少库存流水");
        assertTrue(tpl.contains("还没有库存流水"), "流水缺少空态");
        assertTrue(tpl.contains("物料不存在或不属于本厂"), "不存在的物料缺少 200 空态而非报错");
    }

    /** 真实 Thymeleaf/SpEL 渲染：锁死两页不出现 EL1008E / 语法错误 / 页面截断。 */
    @Test
    void materialPages_renderWithRealEngine() throws Exception {
        com.lenscabin.common.entity.MerchantMaterial m = new com.lenscabin.common.entity.MerchantMaterial();
        m.setId(7L);
        m.setFactoryId(1L);
        m.setMaterialCode("MAT000007");
        m.setMaterialName("钛合金半框镜架");
        m.setCategory("RAW_FRAME");
        m.setSpec("52-18-140 枪色");
        m.setUnit("副");
        m.setPurchasePrice(java.math.BigDecimal.valueOf(38.50));
        m.setSupplier("温州镜架厂");
        m.setBarcode("6900000000007");
        m.setBatchNo("B20261226");
        m.setCurrentStock(3);
        m.setMinStock(10);
        m.setLocation("A-01");
        m.setStatus("ACTIVE");
        m.setCreatedAt(java.time.LocalDateTime.now());
        m.setUpdatedAt(java.time.LocalDateTime.now());

        com.lenscabin.common.entity.MerchantMaterialTransaction tx =
                new com.lenscabin.common.entity.MerchantMaterialTransaction();
        tx.setId(1L);
        tx.setFactoryId(1L);
        tx.setMaterialId(7L);
        tx.setMaterialName("钛合金半框镜架");
        tx.setType("INBOUND");
        tx.setQuantity(5);
        tx.setBeforeQuantity(0);
        tx.setAfterQuantity(5);
        tx.setOperator("管理员");
        tx.setRemark("采购到货");
        tx.setCreatedAt(java.time.LocalDateTime.now());

        java.util.Map<String, Object> vars = new java.util.HashMap<>();
        vars.put("pageTitle", "物料库存");
        vars.put("stats", com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("物料总数", 1),
                com.lenscabin.common.util.ListStats.stat("库存总量", "3 件", "accent"),
                com.lenscabin.common.util.ListStats.stat("库存金额", "¥115.50", "ok"),
                com.lenscabin.common.util.ListStats.stat("低库存预警", 1, "danger"),
                com.lenscabin.common.util.ListStats.stat("库位数", 1, "accent")));
        vars.put("materials", java.util.List.of(m));
        vars.put("rows", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.MiRow(m, 15, "CRITICAL", "告急", "镜框原料")));
        vars.put("healthMap", java.util.Map.of(7L, "CRITICAL"));
        vars.put("stockPct", java.util.Map.of(7L, 15));
        vars.put("stages", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.MiStage("OK", "充足", 0, 0),
                new com.lenscabin.merchant.controller.MerchantErpController.MiStage("LOW", "偏低", 0, 0),
                new com.lenscabin.merchant.controller.MerchantErpController.MiStage("CRITICAL", "告急", 1, 3),
                new com.lenscabin.merchant.controller.MerchantErpController.MiStage("EMPTY", "零库存", 0, 0),
                new com.lenscabin.merchant.controller.MerchantErpController.MiStage("NO_MIN", "未设预警", 0, 0)));
        vars.put("denom", 1);
        vars.put("totalMaterials", 1);
        vars.put("totalStock", 3L);
        vars.put("lowStockCount", 1L);
        vars.put("categoryBuckets", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.MiBucket("镜框原料", 1, 3)));
        vars.put("locationBuckets", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.MiBucket("A-01", 1, 3)));
        vars.put("alerts", java.util.List.of(m));
        vars.put("recentTx", java.util.List.of(tx));
        vars.put("catLabels", java.util.Map.of("RAW_FRAME", "镜框原料"));
        vars.put("category", "");
        vars.put("health", "");
        vars.put("q", "");

        String listHtml = render("erp/materials", vars);
        assertTrue(listHtml.contains("</html>"), "物料列表页面渲染截断");
        assertTrue(listHtml.contains("钛合金半框镜架"), "物料列表未渲染真实物料名");
        assertTrue(listHtml.contains("镜框原料"), "物料列表未渲染中文分类");
        assertTrue(listHtml.contains("库存健康分档") && listHtml.contains("低库存待补货"), "物料看板区块缺失");
        assertTrue(listHtml.contains("data-id=\"7\""), "行内出入库按钮未渲染真实物料 ID");
        assertTrue(listHtml.contains("width:15%"), "库存水位条未渲染真实百分比");
        assertFalse(listHtml.contains("还没有物料档案"), "有物料时不应渲染空态");

        vars.put("pageTitle", "物料详情");
        vars.put("m", m);
        vars.put("health", "CRITICAL");
        vars.put("healthLabel", "告急");
        vars.put("gap", 7);
        vars.put("inventoryValue", "¥115.50");
        vars.put("categoryLabel", "镜框原料");
        vars.put("txs", java.util.List.of(tx));
        String detailHtml = render("erp/material-detail", vars);
        assertTrue(detailHtml.contains("</html>"), "物料详情页面渲染截断");
        assertTrue(detailHtml.contains("温州镜架厂"), "详情页未渲染供应商");
        assertTrue(detailHtml.contains("采购到货"), "详情页未渲染流水备注");
        assertTrue(detailHtml.contains("/merchant/erp/materials/tx"), "详情页未渲染快捷出入库表单");

        // 空态与不存在物料：均须正常出页，不抛模板异常
        vars.put("materials", java.util.List.of());
        vars.put("rows", java.util.List.of());
        vars.put("alerts", java.util.List.of());
        vars.put("recentTx", java.util.List.of());
        vars.put("categoryBuckets", java.util.List.of());
        vars.put("locationBuckets", java.util.List.of());
        vars.put("healthMap", java.util.Map.of());
        vars.put("stockPct", java.util.Map.of());
        vars.put("totalMaterials", 0);
        vars.put("totalStock", 0L);
        String emptyHtml = render("erp/materials", vars);
        assertTrue(emptyHtml.contains("还没有物料档案"), "空数据未渲染物料空态");
        assertTrue(emptyHtml.contains("没有低于预警值的物料"), "空数据未渲染预警空态");

        vars.put("m", null);
        vars.put("txs", java.util.List.of());
        String missingHtml = render("erp/material-detail", vars);
        assertTrue(missingHtml.contains("物料不存在或不属于本厂"), "不存在物料未渲染安全空态");
        assertTrue(missingHtml.contains("</html>"), "不存在物料页面渲染截断");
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

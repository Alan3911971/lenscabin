package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 客户档案重设计回归测试（2026-12-27）。
 *
 * 业务口径：客户累计订单数与交易额从销售单按客户名**真实归集**（实体上的
 *          totalOrders/totalAmount 此前无任何维护逻辑，永远是 0，属死字段）；
 *          详情页只列该客户的订单（旧版列的是全厂订单，语义错误）；详情页校验工厂归属；
 *          列表显示真实分层与中文账期。
 * 纯静态断言 + 真实 Thymeleaf/SpEL 渲染：不起 Spring、不连库。
 */
class MerchantCustomerBoardTest {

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
    void customerList_hasTierPeriodRankAndRealAggregation() throws Exception {
        String tpl = res("templates/merchant/erp/customers.html");
        assertTrue(tpl.contains("fragments/list-standard :: stats(${stats})"), "客户列表缺少全量指标卡片段");
        assertTrue(tpl.contains("客户清单"), "缺少客户清单");
        assertTrue(tpl.contains("结算账期分布"), "缺少账期分布");
        assertTrue(tpl.contains("客户交易排行"), "缺少客户交易排行");
        assertTrue(tpl.contains("口径说明"), "缺少口径说明");
        assertTrue(tpl.contains("还没有客户档案"), "缺少真实空态引导");
        assertTrue(tpl.contains("/merchant/erp/customers/save"), "缺少真实保存端点");
        assertTrue(tpl.contains("/merchant/erp/customers/{id}"), "缺少客户详情入口");
        for (String tier : new String[]{"核心客户", "活跃客户", "潜在客户"}) {
            assertTrue(tpl.contains(tier), "客户分层缺少: " + tier);
        }
    }

    @Test
    void customerForm_capturesAllEntityFields() throws Exception {
        String tpl = res("templates/merchant/erp/customers.html");
        for (String field : new String[]{"customerName", "contactPerson", "phone",
                "settlementPeriod", "address", "remark"}) {
            assertTrue(tpl.contains("name=\"" + field + "\""), "新建客户表单缺少字段: " + field);
        }
    }

    @Test
    void customerDetail_scopedToOwnOrdersNotAllFactory() throws Exception {
        String tpl = res("templates/merchant/erp/customer-detail.html");
        assertTrue(tpl.contains("该客户订单"), "详情页缺少该客户订单区块");
        assertTrue(tpl.contains("客户档案"), "详情页缺少档案编辑");
        assertTrue(tpl.contains("订单状态分布"), "详情页缺少订单状态分布");
        assertTrue(tpl.contains("客户不存在或不属于本厂"), "不存在的客户缺少 200 安全空态");
        assertTrue(tpl.contains("name=\"status\""), "档案表单缺少状态开关");
        // 回归：旧版详情页列的是全厂订单，且顶部注释自称「全厂销售订单」
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantErpController.java");
        assertTrue(src.contains("c.getCustomerName().equals(nvl(so.getCustomerName()))"),
                "详情页未按客户名过滤订单，仍是全厂订单");
    }

    @Test
    void controller_aggregatesFromSalesOrdersAndScopesFactory() throws Exception {
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantErpController.java");
        assertTrue(src.contains("orderAgg"), "未从销售单按客户名归集订单");
        assertTrue(src.contains("amountAgg"), "未从销售单归集交易额");
        assertTrue(src.contains("class CusRow"), "缺少客户行视图模型");
        assertTrue(src.contains("class CusRank"), "缺少客户排行视图模型");
        assertTrue(src.contains("model.addAttribute(\"rows\", rows)"), "未向模板提供客户行");
        assertTrue(src.contains("fId.equals(found.getFactoryId())"), "客户详情未校验工厂归属");
        assertTrue(src.contains("fId.equals(existing.getFactoryId())"), "客户更新未校验工厂归属");
        assertTrue(src.contains("客户「\" + c.getCustomerName().trim() + \"」已存在"), "未防止同名客户重复建档");
        assertTrue(src.contains("SETTLEMENT_LABELS"), "缺少结算账期中文映射");
    }

    /** 真实 Thymeleaf/SpEL 渲染：锁死两页不出现 EL1008E / 语法错误 / 页面截断。 */
    @Test
    void customerPages_renderWithRealEngine() throws Exception {
        com.lenscabin.common.entity.MerchantCustomer c = new com.lenscabin.common.entity.MerchantCustomer();
        c.setId(3L);
        c.setFactoryId(1L);
        c.setCustomerName("南京新街口旗舰店");
        c.setContactPerson("王店长");
        c.setPhone("13800000000");
        c.setAddress("南京市秦淮区新街口 88 号");
        c.setSettlementPeriod("月结30天");
        c.setStatus("ACTIVE");
        c.setRemark("长期合作");
        c.setCreatedAt(java.time.LocalDateTime.now());
        c.setUpdatedAt(java.time.LocalDateTime.now());

        com.lenscabin.merchant.controller.MerchantErpController.CusRow row =
                new com.lenscabin.merchant.controller.MerchantErpController.CusRow(
                        c, 12, 1, new BigDecimal("36800.00"), new BigDecimal("3345.45"),
                        "月结 30 天", "CORE", "核心客户", "合作中");

        com.lenscabin.common.entity.MerchantSalesOrder so = new com.lenscabin.common.entity.MerchantSalesOrder();
        so.setId(1L);
        so.setFactoryId(1L);
        so.setOrderNo("SO2026122700001");
        so.setCustomerName("南京新街口旗舰店");
        so.setProductName("钛合金半框镜架");
        so.setQuantity(10);
        so.setTotalAmount(new BigDecimal("3880.00"));
        so.setStatus("COMPLETED");
        so.setSettlementPeriod("月结30天");
        so.setCreatedAt(java.time.LocalDateTime.now());

        java.util.Map<String, Object> vars = new java.util.HashMap<>();
        vars.put("pageTitle", "客户档案");
        vars.put("stats", com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("客户总数", 1),
                com.lenscabin.common.util.ListStats.stat("合作中", 1, "ok"),
                com.lenscabin.common.util.ListStats.stat("已停用", 0, "warn"),
                com.lenscabin.common.util.ListStats.stat("真实订单", 12, "accent"),
                com.lenscabin.common.util.ListStats.stat("交易总额", "¥36800.00", "accent"),
                com.lenscabin.common.util.ListStats.stat("零交易客户", 0, "danger")));
        vars.put("rows", java.util.List.of(row));
        vars.put("customers", java.util.List.of(row));
        vars.put("periodBuckets", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.CusBucket("月结 30 天", 1)));
        vars.put("ranks", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.CusRank(3L, "南京新街口旗舰店", 12, new BigDecimal("36800.00"))));
        vars.put("status", "");
        vars.put("settlement", "");
        vars.put("q", "");
        vars.put("totalOrders", 12);
        vars.put("totalAmount", "¥36800.00");
        vars.put("noOrderCount", 0L);
        vars.put("avgAmount", "¥3066.67");

        String listHtml = render("erp/customers", vars);
        assertTrue(listHtml.contains("</html>"), "客户列表页面渲染截断");
        assertTrue(listHtml.contains("南京新街口旗舰店"), "客户列表未渲染客户名");
        assertTrue(listHtml.contains("王店长"), "客户列表未渲染联系人");
        assertTrue(listHtml.contains("核心客户"), "客户列表未渲染分层");
        assertTrue(listHtml.contains("月结 30 天"), "客户列表未渲染账期中文");
        assertTrue(listHtml.contains("¥36800.00"), "客户列表未渲染真实累计交易额");
        assertTrue(listHtml.contains("12"), "客户列表未渲染真实订单数");
        assertTrue(listHtml.contains("¥3345.45"), "客户列表未渲染客单价");
        assertTrue(listHtml.contains("/merchant/erp/customers/3"), "客户列表未渲染详情链接");

        vars.put("pageTitle", "客户详情");
        vars.put("c", c);
        vars.put("orders", java.util.List.of(so));
        vars.put("orderCount", 12);
        vars.put("orderAmount", "¥36800.00");
        vars.put("orderAvg", "¥3345.45");
        vars.put("cancelledCount", 1);
        vars.put("completedCount", 5);
        vars.put("settlementLabel", "月结 30 天");
        vars.put("statusLabel", "合作中");
        vars.put("orderStatusBuckets", java.util.List.of(
                new com.lenscabin.merchant.controller.MerchantErpController.CusBucket("已完成", 5)));
        String detailHtml = render("erp/customer-detail", vars);
        assertTrue(detailHtml.contains("</html>"), "客户详情页面渲染截断");
        assertTrue(detailHtml.contains("SO2026122700001"), "详情页未渲染该客户订单号");
        assertTrue(detailHtml.contains("¥3880.00"), "详情页未渲染订单金额");
        assertTrue(detailHtml.contains("已完成"), "详情页未渲染中文订单状态");
        assertTrue(detailHtml.contains("长期合作"), "详情页未渲染备注");

        // 空态与不存在的客户：均须正常出页，不抛模板异常
        vars.put("rows", java.util.List.of());
        vars.put("customers", java.util.List.of());
        vars.put("periodBuckets", java.util.List.of());
        vars.put("ranks", java.util.List.of());
        vars.put("totalOrders", 0);
        vars.put("totalAmount", "¥0.00");
        vars.put("noOrderCount", 0L);
        String emptyHtml = render("erp/customers", vars);
        assertTrue(emptyHtml.contains("还没有客户档案"), "空数据未渲染客户空态");
        assertTrue(emptyHtml.contains("</html>"), "空数据页面渲染截断");

        vars.put("c", null);
        vars.put("orders", java.util.List.of());
        vars.put("orderStatusBuckets", java.util.List.of());
        String missingHtml = render("erp/customer-detail", vars);
        assertTrue(missingHtml.contains("客户不存在或不属于本厂"), "不存在客户未渲染安全空态");
        assertTrue(missingHtml.contains("</html>"), "不存在客户页面渲染截断");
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

package com.lenscabin.merchant.template;

import com.lenscabin.merchant.controller.MerchantErpController;
import org.junit.jupiter.api.Test;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * AI助手重设计回归测试（2026-12-27）。
 *
 * 旧页「AI智能分析」全是只读静态卡：质检分析按质检单条数而非不良件数统计主因、
 * 生产摘要只查库存≤0（与补货建议口径打架）、不良分类吐英文码、报价用 innerHTML 渲染、
 * 后端已存在的库存对话引擎 /agent/inventory-chat 的「确认」分支为死代码且页面无入口。
 * 现统一口径 + 接入对话式库存助手 + 结构化报价 + 中文标签 + 安全渲染。
 */
class MerchantAiAgentBoardTest {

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
    void agentTemplate_hasChatAndSafeRendering() throws Exception {
        String tpl = res("templates/merchant/erp/agent.html");
        assertTrue(tpl.contains("<title>AI助手</title>"), "页面标题与菜单不一致");
        assertFalse(tpl.contains("#8b5cf6"), "仍残留旧版硬编码紫色");
        assertTrue(tpl.contains("fragments/list-standard :: stats(${stats})"), "缺少全量指标卡");
        assertTrue(tpl.contains("库存对话助手"), "缺少对话式库存助手");
        assertTrue(tpl.contains("/merchant/erp/agent/inventory-chat"), "对话助手未接真实端点");
        assertTrue(tpl.contains("/merchant/erp/agent/price-suggest"), "报价参考未接真实端点");
        assertTrue(tpl.contains("textContent"), "对话/报价渲染未使用 textContent，存在 XSS 风险");
        assertFalse(tpl.contains("innerHTML"), "页面仍使用 innerHTML 渲染服务端文本");
        assertTrue(tpl.contains("quality['topDefect']"), "Map 字段应按下标读取，避免 key 缺失时 SpEL 抛 EL1008E");
        assertTrue(tpl.contains("生产排程建议"), "缺少排程建议");
        assertTrue(tpl.contains("库存补货建议"), "缺少补货建议");
        assertTrue(tpl.contains("质检分析"), "缺少质检分析");
        assertTrue(tpl.contains("历史报价参考"), "缺少报价参考");
        assertTrue(tpl.contains("能力说明与口径"), "缺少口径说明");
    }

    @Test
    void service_unifiesQualityAndStockAlertDefinitions() throws Exception {
        String svc = readRepo("mod-saas-core/src/main/java/com/lenscabin/saas/service/ErpAiAgentService.java");
        assertTrue(svc.contains("defectQtyByCode"), "质检主因未按不良件数汇总，仍按记录条数");
        assertTrue(svc.contains("DEFECT_LABELS"), "缺少不良分类中文映射");
        assertTrue(svc.contains("analysis.put(\"topDefect\", topDefect)"), "空库时 topDefect key 缺失会触发模板 EL1008E");
        assertTrue(svc.contains("PRIORITY_LABELS"), "缺少工单优先级中文映射");
        assertFalse(svc.contains("Collectors.counting()"), "质检主因仍用记录条数统计");
        assertTrue(svc.contains("m.getMinStock() > 0 && m.getCurrentStock() <= m.getMinStock()"),
                "低库存判定未与物料库存页/补货建议同源");
        assertFalse(svc.contains("findByFactoryIdAndCurrentStockLessThanEqualAndMinStockGreaterThan"),
                "仍残留只查库存≤0 的旧预警口径");
        assertTrue(svc.contains("keyword.isEmpty() ? List.of()"), "空关键词匹配全部物料的 bug 未修复");
        assertTrue(svc.contains("请先输入产品名称"), "报价查询缺少空输入保护");
        assertTrue(svc.contains("matches.size() == 1 && qty > 0"), "一句话含物料与数量时未直达确认");
        assertTrue(svc.contains("\"修改\".equals(msg)"), "确认卡片缺少「修改」分支");
    }

    @Test
    void controller_confirmBranchIsReachableAndTitlesAligned() throws Exception {
        String src = readRepo("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantErpController.java");
        assertTrue(src.contains("model.addAttribute(\"pageTitle\", \"AI助手\")"), "页面标题未与菜单对齐");
        assertTrue(src.contains("model.addAttribute(\"qualityBars\", barsOfCount(defectCats))"), "质检分类未转中文条形模型");
        // 回归：旧代码 `message.equals("确认") && result.get("ready")` 恒为 false，确认分支是死代码
        assertTrue(src.contains("boolean isConfirm = \"确认\".equals(message.trim())"), "未重写确认判定");
        assertTrue(src.contains("if (isConfirm)"), "确认分支仍不可达");
        assertFalse(src.contains("\"确认\".equals(message.trim()) && Boolean.TRUE.equals(result.get(\"ready\"))"),
                "确认分支仍依赖 step 3 恒为 false 的 ready");
        assertFalse(src.contains("https://www.readclub.com"), "残留垃圾注释");
    }

    /** 真实调用对话引擎：一句话直达确认、空关键词不误匹配、盘点全部直达确认。 */
    @Test
    void inventoryChat_oneLineReachConfirmAndNoEmptyKeywordMatch() {
        com.lenscabin.common.entity.MerchantMaterial m = new com.lenscabin.common.entity.MerchantMaterial();
        m.setId(11L);
        m.setMaterialName("钛合金镜框");
        m.setCurrentStock(5);
        m.setMinStock(20);
        com.lenscabin.common.repository.MerchantMaterialRepository matRepo =
                org.mockito.Mockito.mock(com.lenscabin.common.repository.MerchantMaterialRepository.class);
        org.mockito.Mockito.when(matRepo.findByFactoryIdOrderByCategoryAsc(1L)).thenReturn(List.of(m));
        org.mockito.Mockito.when(matRepo.findById(11L)).thenReturn(java.util.Optional.of(m));
        com.lenscabin.saas.service.ErpAiAgentService svc =
                new com.lenscabin.saas.service.ErpAiAgentService(
                        org.mockito.Mockito.mock(com.lenscabin.common.repository.MerchantWorkOrderRepository.class),
                        matRepo,
                        org.mockito.Mockito.mock(com.lenscabin.common.repository.MerchantQualityInspectionRepository.class),
                        org.mockito.Mockito.mock(com.lenscabin.common.repository.MerchantSalesOrderRepository.class),
                        org.mockito.Mockito.mock(com.lenscabin.common.repository.MerchantWorkOrderProcessRepository.class));

        Map<String, Object> session = new LinkedHashMap<>();
        Map<String, Object> r = svc.processInventoryChat(1L, "入库 50 副钛合金镜框", session);
        assertEquals(Boolean.TRUE, r.get("ready"), "一句话入库应直达待确认");
        assertEquals(3, session.get("step"));
        assertEquals(Integer.valueOf(50), session.get("qty"));
        assertEquals(11L, session.get("materialId"));
        assertTrue(String.valueOf(r.get("reply")).contains("当前库存: 5 → 操作后: 55"));

        // 纯数字在 step 1 不能匹配全部物料
        Map<String, Object> s2 = new LinkedHashMap<>();
        s2.put("step", 1);
        s2.put("operation", "INBOUND");
        Map<String, Object> r2 = svc.processInventoryChat(1L, "123", s2);
        assertEquals(Boolean.FALSE, r2.get("ready"));
        assertTrue(String.valueOf(r2.get("reply")).contains("未找到物料"));

        // 盘点全部直达确认
        Map<String, Object> s3 = new LinkedHashMap<>();
        Map<String, Object> r3 = svc.processInventoryChat(1L, "盘点全部", s3);
        assertEquals(Boolean.TRUE, r3.get("ready"));
        assertEquals(-1L, s3.get("materialId"));

        // 确认卡片状态下「重新开始」必须能重置（旧实现被 step 3 提前拦截）
        Map<String, Object> s4 = new LinkedHashMap<>();
        s4.put("step", 3);
        s4.put("operation", "INBOUND");
        s4.put("materialId", 11L);
        s4.put("materialName", "钛合金镜框");
        s4.put("qty", 10);
        Map<String, Object> r4 = svc.processInventoryChat(1L, "重新开始", s4);
        assertEquals(Boolean.FALSE, r4.get("ready"));
        assertTrue(s4.isEmpty(), "重新开始未清空会话");
        assertTrue(String.valueOf(r4.get("reply")).contains("您好！"));
    }

    /** 真实 Thymeleaf/SpEL 渲染：锁死有数据与空库两场景。 */
    @Test
    void agentPage_renderWithRealEngine() throws Exception {
        Map<String, Object> vars = baseVars();
        Map<String, Object> schedule = new LinkedHashMap<>();
        schedule.put("workOrderId", 6L);
        schedule.put("workOrderNo", "WO2026122701002");
        schedule.put("productName", "验收计件镜架");
        schedule.put("qty", 100);
        schedule.put("priority", "紧急");
        schedule.put("urgency", "紧急");
        schedule.put("suggestion", "【紧急】建议立即排产");
        Map<String, Object> replenish = new LinkedHashMap<>();
        replenish.put("materialName", "钛合金镜框");
        replenish.put("currentStock", 5);
        replenish.put("minStock", 20);
        replenish.put("suggestQty", 55);
        replenish.put("suggestion", "建议补货 55 副（当前 5/20）");
        Map<String, Object> quality = new LinkedHashMap<>();
        quality.put("totalInspected", 150);
        quality.put("totalDefective", 5);
        quality.put("defectRate", "3.33%");
        quality.put("inspectionCount", 3);
        quality.put("topDefect", "划痕");
        quality.put("advice", "建议检查抛光工序和物料搬运流程，划痕不良偏高");

        vars.put("summary", "当前共 4 个工单。待排产 1 个。低库存物料 1 种：钛合金镜框。");
        vars.put("schedule", List.of(schedule));
        vars.put("replenish", List.of(replenish));
        vars.put("quality", quality);
        vars.put("qualityBars", List.of(new MerchantErpController.AnBar("划痕", "5", 100)));

        String html = render("erp/agent", vars);
        assertTrue(html.contains("</html>"), "AI助手页面渲染截断");
        assertTrue(html.contains("WO2026122701002"), "未渲染排程工单号");
        assertTrue(html.contains("/merchant/erp/work-orders/6"), "未渲染工单详情跳转");
        assertTrue(html.contains("钛合金镜框"), "未渲染补货物料");
        assertTrue(html.contains("划痕"), "未渲染中文不良分类");
        assertTrue(html.contains("建议检查抛光工序"), "未渲染中文质检建议");
        assertTrue(html.contains("3.33%"), "未渲染不良率");
        assertFalse(html.contains(">SCRATCH<"), "页面仍吐英文不良码");
        assertFalse(html.contains(">URGENT<"), "页面仍吐英文优先级");

        // 空库：正常出页，不抛模板异常
        vars.put("summary", "暂无工单数据，先建工单并报工、录质检与物料后即可生成生产摘要。");
        vars.put("schedule", List.of());
        vars.put("replenish", List.of());
        vars.put("qualityBars", List.of());
        quality.put("totalInspected", 0);
        quality.put("totalDefective", 0);
        quality.put("defectRate", "—");
        quality.put("inspectionCount", 0);
        quality.remove("topDefect");   // 模拟旧实现空库时缺 key，下标访问必须仍正常渲染
        quality.remove("advice");
        String emptyHtml = render("erp/agent", vars);
        assertTrue(emptyHtml.contains("</html>"), "空数据页面渲染截断");
        assertTrue(emptyHtml.contains("暂无待排产工单"), "空数据未渲染排程空态");
        assertTrue(emptyHtml.contains("库存充足，暂无补货建议"), "空数据未渲染补货空态");
    }

    private Map<String, Object> baseVars() {
        Map<String, Object> vars = new HashMap<>();
        vars.put("pageTitle", "AI助手");
        vars.put("stats", com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("待排产工单", 1, "warn"),
                com.lenscabin.common.util.ListStats.stat("补货建议", 1, "danger"),
                com.lenscabin.common.util.ListStats.stat("检验件数", 150, "accent"),
                com.lenscabin.common.util.ListStats.stat("不良件数", 5, "warn"),
                com.lenscabin.common.util.ListStats.stat("不良率", "3.33%", "accent"),
                com.lenscabin.common.util.ListStats.stat("质检单数", 3, "ok")));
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

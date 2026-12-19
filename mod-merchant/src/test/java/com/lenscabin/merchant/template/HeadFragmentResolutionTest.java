package com.lenscabin.merchant.template;

import com.lenscabin.common.util.ListStats;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.thymeleaf.context.IContext;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.web.IWebExchange;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.FileTemplateResolver;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 真实渲染级回归：layout 的 head 片段在「无私有样式」页面上也必须能正常解析。
 *
 * 2026-12-18 线上事故：layout 拆出 head(title) / styledHead(title, extraStyle) 后，
 * 普通页面（head(~{::title})）全部渲染失败（响应已提交 → 表现为 200 但页面截断）：
 *   TemplateInputException: Error resolving fragment: "${extraStyle}"
 * 原因：
 *   ① th:replace 的优先级(100) 高于 th:if(300) —— 同一元素上写 th:if + th:replace，
 *      th:replace 先执行，extraStyle 为 null 时直接抛异常；
 *   ② 片段名 head 与 styledHead / baseHead 前缀冲突。
 * 本测试用真实 Spring 引擎（SpEL）渲染页面，锁死这类问题。
 */
class HeadFragmentResolutionTest {

    private static Path templatesDir() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources/templates");
            if (Files.isDirectory(c)) return c;
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到 merchant 模板目录");
    }

    private static SpringTemplateEngine engine() {
        SpringTemplateEngine e = new SpringTemplateEngine();
        StaticApplicationContext actx = new StaticApplicationContext();
        actx.refresh();
        FileTemplateResolver r = new FileTemplateResolver();
        r.setPrefix(templatesDir().resolve("merchant").toString() + File.separator);
        r.setSuffix(".html");
        r.setCharacterEncoding(StandardCharsets.UTF_8.name());
        r.setCacheable(false);
        e.setTemplateResolver(r);
        e.setTemplateEngineMessageSource(actx);
        return e;
    }

    /** 页面里有 @{/...} 链接表达式，必须用 WebContext（否则 link base 报错）。 */
    private static IContext webContext(Map<String, Object> vars) {
        MockHttpServletRequest req = new MockHttpServletRequest();
        req.setContextPath("");
        MockHttpServletResponse resp = new MockHttpServletResponse();
        JakartaServletWebApplication app =
                JakartaServletWebApplication.buildApplication(new MockServletContext());
        IWebExchange exchange = app.buildExchange(req, resp);
        return new WebContext(exchange, Locale.SIMPLIFIED_CHINESE, vars);
    }

    @Test
    void plainHeadPageRendersWithoutException() {
        Map<String, Object> vars = new HashMap<>();
        vars.put("stats", ListStats.of(
                ListStats.stat("发放总数", 3),
                ListStats.stat("未使用", 1, "accent")));
        vars.put("pageTitle", "优惠券发放记录");
        String html = engine().process("marketing/coupon-records", webContext(vars));
        assertNotNull(html);
        assertTrue(html.contains("<body"), "页面必须完整渲染到 body（截断=渲染中途抛异常）");
        assertTrue(html.contains("</html>"), "页面必须完整渲染到 </html>");
        assertTrue(html.contains("pv2-stats"), "指标卡片段必须渲染出来");
        assertTrue(html.contains("发放总数"), "指标卡数值必须渲染出来");
    }

    @Test
    void pageWithPrivateStyleStillRendersStyleAfterCommonCss() throws Exception {
        Path tpl = templatesDir().resolve("merchant/orders.html");
        String src = new String(Files.readAllBytes(tpl), StandardCharsets.UTF_8);
        if (!src.contains("styledHead")) {
            return; // 未使用 styledHead 的页面跳过
        }
        Map<String, Object> vars = new HashMap<>();
        vars.put("pageTitle", "订单管理");
        vars.put("orders", new java.util.ArrayList<>());
        vars.put("stats", ListStats.of(ListStats.stat("订单总数", 0)));
        String html = engine().process("orders", webContext(vars));
        assertTrue(html.contains("</html>"), "带私有样式页面必须完整渲染");
        // 私有样式必须出现，且排在公共 list-standard.css 之后
        int common = html.indexOf("list-standard.css");
        int priv = html.indexOf(".order-table");
        assertTrue(common > 0, "公共 list-standard.css 必须存在");
        assertTrue(priv > common, "页面私有样式必须排在公共样式之后");
    }
}

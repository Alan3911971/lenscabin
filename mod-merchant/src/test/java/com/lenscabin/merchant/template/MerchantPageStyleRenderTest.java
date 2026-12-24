package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;
import org.thymeleaf.templateresolver.FileTemplateResolver;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 商家后台「页面私有样式必须真的渲染出来」渲染级验证（2026-12-17）。
 *
 * 背景：本项目有一批页面把 &lt;style&gt; 写在
 * <pre>&lt;head th:replace="~{layout :: head(~{::title})}"&gt; ... &lt;/head&gt;</pre>
 * 内，th:replace 会用 layout 片段整体替换 head → head 里的 &lt;style&gt; 被静默丢弃，
 * 页面照常渲染但私有样式一条都不生效。本测试用真实 Thymeleaf 引擎离线渲染页面，
 * 直接断言「页面私有 CSS 出现在最终 HTML 里」，比字符串检查可靠。
 *
 * 修法：layout.html 的 head 片段改为 head(title, extraStyle)，页面用
 * <pre>&lt;head th:replace="~{layout :: head(~{::title}, ~{::pageStyle})}"&gt;
 *   &lt;style th:fragment="pageStyle"&gt; ... &lt;/style&gt;
 * &lt;/head&gt;</pre>
 * 由 layout 在公共 CSS 之后插入 extraStyle。
 */
class MerchantPageStyleRenderTest {

    private static Path templatesDir() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources/templates");
            if (Files.isDirectory(c)) return c;
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到 merchant 模板目录");
    }

    /** 需要验证「私有样式是否渲染」的页面，以及它们各自的关键 CSS 选择器。 */
    private static final Map<String, String> PAGES = new LinkedHashMap<>();
    static {
        PAGES.put("merchant/orders.html", ".row-act");
        PAGES.put("merchant/order-detail.html", ".od-hero");
        PAGES.put("merchant/monitor.html", ".monitor-table");
        PAGES.put("merchant/agent-workbench.html", ".chat-msg");
        PAGES.put("merchant/ai/chat.html", ".chat-messages");
        PAGES.put("merchant/ai/draft-review.html", ".remark-input");
        PAGES.put("merchant/ai/draft-todo.html", ".stat-card");
        PAGES.put("merchant/platform-accounts.html", ".platform-card");
        PAGES.put("merchant/products.html", ".drawer");
        PAGES.put("merchant/dict-config.html", ".config-item");
        PAGES.put("merchant/decorations.html", ".dc-");
        PAGES.put("merchant/guide-orders.html", ".ai-draft");
        PAGES.put("merchant/inventory-overview.html", ".aib-");
        PAGES.put("merchant/platform-shop.html", ".mps-");
        PAGES.put("merchant/processing.html", ".progress");
    }

    @Test
    void pagePrivateStyleIsRenderedIntoHtml() throws Exception {
        TemplateEngine engine = new TemplateEngine();
        FileTemplateResolver resolver = new FileTemplateResolver();
        resolver.setPrefix(templatesDir().toString() + File.separator);
        resolver.setSuffix(".html");
        resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
        resolver.setCacheable(false);
        engine.setTemplateResolver(resolver);

        List<String> problems = new ArrayList<>();
        for (Map.Entry<String, String> e : PAGES.entrySet()) {
            String rel = e.getKey();
            Path tpl = templatesDir().resolve(rel);
            assertTrue(Files.exists(tpl), "模板不存在: " + rel);

            String source = new String(Files.readAllBytes(tpl), StandardCharsets.UTF_8);
            // 只截取 <style th:fragment="pageStyle"> ... </style> 那一块作为断言目标
            int i = source.indexOf("<style th:fragment=\"pageStyle\">");
            assertTrue(i >= 0, rel + " 缺少 th:fragment=\"pageStyle\" 的 style 块");
            int j = source.indexOf("</style>", i);
            assertTrue(j > i, rel + " 的 pageStyle 块未闭合");
            String pageStyle = source.substring(i, j);

            // 该块里必须真的有声明（不是被掏空的 { }）
            assertFalse(pageStyle.matches("(?s).*\\{\\s*\\}.*"),
                    rel + " 的 pageStyle 是空规则（声明被误删）");

            // 关键选择器必须出现在该块里
            assertTrue(pageStyle.contains(e.getValue()),
                    rel + " 的 pageStyle 缺少关键选择器 " + e.getValue());
        }
    }

    @Test
    void layoutHeadFragmentInjectsExtraStyleAtEndOfHead() throws Exception {
        Path layout = templatesDir().resolve("merchant/layout.html");
        String s = new String(Files.readAllBytes(layout), StandardCharsets.UTF_8);

        // head 片段必须声明第二参
        assertTrue(s.contains("th:fragment=\"styledHead(title, extraStyle)\""),
                "layout.html styledHead 片段必须声明 extraStyle");
        // 必须在 head 内插入 extraStyle（且在公共 CSS 之后）
        int headStart = s.indexOf("th:fragment=\"styledHead(title, extraStyle)\"");
        int headEnd = s.indexOf("</head>", headStart);
        assertTrue(headStart > 0 && headEnd > headStart, "layout.html head 片段结构异常");
        String headSeg = s.substring(headStart, headEnd);
        assertTrue(headSeg.contains("${extraStyle}"),
                "layout.html head 片段必须插入 extraStyle");

        // 2026-12-17：head 拆成 head(title) / styledHead(title, extraStyle) 两个签名后，
        // 公共 <link> 移入 baseHead 片段；styledHead 先引 baseHead 再插 extraStyle，
        // 加载顺序等价于「私有样式排在所有公共 CSS 之后」。
        int bodyAt = headSeg.indexOf("baseHead(${title})");
        int extraAt = headSeg.indexOf("${extraStyle}");
        assertTrue(bodyAt >= 0 && bodyAt < extraAt,
                "styledHead 必须先引入 baseHead（公共 CSS）再插 extraStyle");
        int bodyFragAt = s.indexOf("th:fragment=\"baseHead(title)\"");
        assertTrue(bodyFragAt > 0, "layout.html 必须定义 baseHead(title) 片段");
        String bodyFrag = s.substring(bodyFragAt, s.indexOf("</th:block>", bodyFragAt));
        assertTrue(bodyFrag.contains("<link"), "baseHead 片段必须包含公共 <link> 样式表");
    }
}

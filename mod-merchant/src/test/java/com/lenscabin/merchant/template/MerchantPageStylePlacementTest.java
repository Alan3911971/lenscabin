package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 商家后台「页面私有样式必须放在 body 内」回归测试（2026-12-17）。
 *
 * 背景（坑 #XXX）：页面写成
 * <pre>
 *   &lt;head th:replace="~{layout :: head(~{::title})}"&gt;
 *     &lt;title&gt;...&lt;/title&gt;
 *     &lt;style&gt; ... 页面私有 CSS ... &lt;/style&gt;      ← 这里
 *   &lt;/head&gt;
 * </pre>
 * 时，<b>th:replace 会用 layout 片段整体替换 head 元素，head 内的 &lt;style&gt; 会被静默丢弃</b>。
 * 后果：页面 HTML 里没有这些规则 → 私有样式全部不生效，但页面照常渲染、无任何报错，
 *      很容易误判成「改了没效果 / CSS 没写对」。
 *      实测踩中 8 个页面（orders / order-detail / monitor / products / processing /
 *      dict-config / platform-accounts / agent-workbench）。
 *
 * 正确写法：head 仍可用 th:replace 拿公共 CSS 层（MerchantListConsistencyTest 要求），
 *          但页面私有 &lt;style&gt; 必须放到 &lt;body&gt; 之后（HTML5 允许 style 在 body 内）。
 *
 * 本测试锁死：任何 merchant 模板的 &lt;style&gt; 都不允许出现在 th:replace 的 head 内。
 */
class MerchantPageStylePlacementTest {

    private static Path srcDir() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources");
            if (Files.isDirectory(c)) return c.resolve("templates").resolve("merchant");
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到 merchant 模板目录");
    }

    /** 去掉 HTML 注释，避免注释里的示例文字被当成真实标签。 */
    private static String stripComments(String html) {
        return html.replaceAll("(?s)<!--.*?-->", "");
    }

    private static String rel(Path p) {
        return srcDir().relativize(p).toString().replace('\\', '/');
    }

    private static List<Path> allTemplates() throws Exception {
        List<Path> out = new ArrayList<>();
        Path root = srcDir();
        try (java.util.stream.Stream<Path> s = Files.walk(root)) {
            s.filter(p -> p.toString().endsWith(".html")).forEach(out::add);
        }
        Collections.sort(out);
        return out;
    }

    @Test
    void noStyleInsideReplaceableHead() throws Exception {
        List<String> problems = new ArrayList<>();
        for (Path p : allTemplates()) {
            String raw = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            String s = stripComments(raw);
            if (!s.contains("<style")) continue;

            Matcher headM = Pattern.compile("(?s)<head\\b[^>]*>(.*?)</head>").matcher(s);
            if (!headM.find()) continue;
            String headOpen = headM.group(0).substring(0, headM.group(0).indexOf('>') + 1);
            String headInner = headM.group(1);

            // head 元素被 th:replace / th:insert 整体替换时，head 内的 <style> 会丢失
            boolean replaced = headOpen.contains("th:replace") || headOpen.contains("th:insert");
            if (!replaced) continue;

            // 允许 th:fragment="pageStyle" 的样式块（它由 layout 片段取出插入，不会丢）
            String innerWithoutPageStyle = headInner
                    .replaceAll("(?s)<style\\b[^>]*th:fragment=\"pageStyle\"[^>]*>.*?</style>", "");
            if (innerWithoutPageStyle.contains("<style")) {
                problems.add(srcDir().relativize(p).toString().replace('\\', '/')
                        + " -> <style> 写在被 th:replace 的 <head> 内且未标 th:fragment=\"pageStyle\"，会被整体丢弃");
            }
        }
        assertTrue(problems.isEmpty(),
                "页面私有样式被静默丢弃（th:replace 吞掉 head 内的 <style>）:\n" + String.join("\n", problems));
    }

    /**
     * ② 页面私有 &lt;style&gt; 若放在 head 内，必须用 th:fragment="pageStyle" 通过
     *    layout head 片段传入，才能既被渲染、又排在公共 CSS 之后。
     *    若本来就在 &lt;body&gt; 内（不被 th:replace 吞掉），也算安全 —— 只是加载顺序靠后，
     *    页面私有选择器需自行提高特异性。
     */
    @Test
    void pageStyleIsEitherFragmentedOrOutsideHead() throws Exception {
        List<String> problems = new ArrayList<>();
        for (Path p : allTemplates()) {
            String raw = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            String s = stripComments(raw);
            if (!s.contains("<style")) continue;

            Matcher headM = Pattern.compile("(?s)<head\\b[^>]*>(.*?)</head>").matcher(s);
            if (!headM.find()) continue;
            String headOpen = headM.group(0).substring(0, headM.group(0).indexOf('>') + 1);
            boolean replaced = headOpen.contains("th:replace") || headOpen.contains("th:insert");
            if (!replaced) continue;

            String headInner = headM.group(1);
            // head 内除 pageStyle 片段外，不允许再有 <style>
            String innerWithoutPageStyle = headInner
                    .replaceAll("(?s)<style\\b[^>]*th:fragment=\"pageStyle\"[^>]*>.*?</style>", "");
            if (innerWithoutPageStyle.contains("<style")) continue; // 交给 ① 去报错

            // head 内有 pageStyle 片段时，必须真的把它传给 layout
            boolean hasFragment = headInner.contains("th:fragment=\"pageStyle\"");
            if (hasFragment && !headOpen.contains("~{::pageStyle}")) {
                problems.add(srcDir().relativize(p).toString().replace('\\', '/')
                        + " -> head 内标了 th:fragment=\"pageStyle\"，但没有通过 head(~{::title}, ~{::pageStyle}) 传给 layout");
            }
        }
        assertTrue(problems.isEmpty(),
                "pageStyle 片段必须通过 layout head 片段的第二参数传入:\n" + String.join("\n", problems));
    }

    /**
     * ③ layout head 片段必须声明并插入 extraStyle，否则页面传了也白传。
     */
    @Test
    void layoutHeadFragmentSupportsExtraStyle() throws Exception {
        Path layout = srcDir().resolve("layout.html");
        assertTrue(Files.exists(layout), "layout.html 不存在");
        String s = stripComments(new String(Files.readAllBytes(layout), StandardCharsets.UTF_8));
        assertTrue(s.contains("th:fragment=\"styledHead(title, extraStyle)\""),
                "layout.html 的 styledHead 片段必须声明 extraStyle 参数");
        assertTrue(s.contains("${extraStyle}"),
                "layout.html 的 head 片段必须插入 extraStyle");
    }

    /**
     * ④ 页面私有 style 块里不允许出现「空规则」（{ } 之间没有声明）。
     *    曾经的清理脚本误删多行 CSS 的声明行，把 .obtn { ... } 掏成 .obtn { }，
     *    页面照常渲染但所有样式静默失效 —— 这类问题必须有测试兜住。
     */
    @Test
    void noEmptyCssRuleInPageStyle() throws Exception {
        List<String> problems = new ArrayList<>();
        for (Path p : allTemplates()) {
            String s = stripComments(new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
            int i = s.indexOf("<style th:fragment=\"pageStyle\">");
            if (i < 0) continue;
            int j = s.indexOf("</style>", i);
            if (j < 0) continue;
            String css = s.substring(i, j);

            Matcher empty = Pattern.compile("\\{[\\s]*\\}").matcher(css);
            int n = 0;
            while (empty.find()) n++;
            if (n > 0) {
                problems.add(rel(p) + " -> pageStyle 里有 " + n + " 条空规则（声明被误删，样式会静默失效）");
            }
            // 花括号必须配平
            int open = (int) css.chars().filter(c -> c == '{').count();
            int close = (int) css.chars().filter(c -> c == '}').count();
            if (open != close) {
                problems.add(rel(p) + " -> pageStyle 花括号不配平 (" + open + " vs " + close + ")");
            }
        }
        assertTrue(problems.isEmpty(),
                "页面私有样式块存在空规则或括号不配平:\n" + String.join("\n", problems));
    }

    /**
     * ⑤ head 片段签名必须与调用方实参数量匹配。
     *    Thymeleaf 不允许省略片段参数：片段声明 head(title, extraStyle) 时，
     *    仍用 head(~{::title}) 单参调用的页面会抛 "declares 2 parameters, but fragment
     *    selection specifies 1 parameters" → 整页 500。
     *    因此必须拆成 head(title) 与 styledHead(title, extraStyle) 两个签名。
     */
    @Test
    void headFragmentSignatureMatchesCallSites() throws Exception {
        Path layout = srcDir().resolve("layout.html");
        String lay = new String(Files.readAllBytes(layout), StandardCharsets.UTF_8);
        assertTrue(lay.contains("th:fragment=\"head(title)\""), "layout 必须有单参 head(title) 片段");
        assertTrue(lay.contains("th:fragment=\"styledHead(title, extraStyle)\""),
                "layout 必须有双参 styledHead(title, extraStyle) 片段");

        List<String> problems = new ArrayList<>();
        for (Path p : allTemplates()) {
            String s = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            // 双参调用必须走 styledHead，不能再用 head(...)
            Matcher m = Pattern.compile("layout :: head\\(([^)]*)\\)").matcher(s);
            while (m.find()) {
                if (m.group(1).contains(",")) {
                    problems.add(rel(p) + " -> 双参调用仍用 head(...)，应改为 styledHead(...)");
                }
            }
        }
        assertTrue(problems.isEmpty(), "head 片段调用签名不匹配:\n" + String.join("\n", problems));
    }
}

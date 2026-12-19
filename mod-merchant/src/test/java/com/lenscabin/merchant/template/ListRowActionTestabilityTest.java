package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 列表页操作列「不可点的假按钮」回归（2026-12-18 像素君）。
 *
 * 背景：2026-12-17 把「详情 + ⋯更多」操作列铺到全站后，发现约 54 个 merchant 页面
 * 没有详情页，却复用了 .row-act.is-primary 渲染成「👁详情」深绿底主按钮：
 *   - 视觉上像能点，实际是 &lt;span&gt;，点了什么也不会发生
 *   - 用户反馈「按钮没有按前面做的来」，根因就是这一类占位
 *
 * 本测试锁死：凡是渲染成 .row-act.is-primary / .so-act.is-primary 的元素，
 * 必须是带 href 的 &lt;a&gt;；没有详情页的行必须用 .row-readonly / .so-readonly 只读标识。
 */
class ListRowActionTestabilityTest {

    /** 定位仓库根（同时含 mod-merchant 与 mod-admin 两个模块的模板）。 */
    private static Path repoRoot() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            if (Files.isDirectory(cur.resolve("mod-merchant/src/main/resources/templates/merchant"))
                && Files.isDirectory(cur.resolve("mod-admin/src/main/resources/templates/admin"))) {
                return cur;
            }
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到仓库根（含 mod-merchant / mod-admin 模板）");
    }

    private static Path templatesDir(String module) {
        Path c = repoRoot().resolve("mod-" + module + "/src/main/resources/templates").resolve(module);
        if (!Files.isDirectory(c)) throw new IllegalStateException("找不到 " + module + " 模板目录");
        return c;
    }

    /** <tag class="xx-act is-primary" ...> —— 无论是 a 还是 span 都要抓出来。 */
    private static Pattern primaryPattern(String cls) {
        return Pattern.compile("<(span|a)\\b[^>]*class=\"" + cls + "-act is-primary\"[^>]*>");
    }

    private void assertNoDeadPrimary(Path root, String cls, String readonlyCls) throws Exception {
        List<String> problems = new ArrayList<>();
        try (var stream = Files.walk(root)) {
            for (Path p : stream.filter(x -> x.toString().endsWith(".html")).toList()) {
                String s = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                Matcher m = primaryPattern(cls).matcher(s);
                while (m.find()) {
                    String tag = m.group(1);
                    String tagText = m.group(0);
                    boolean isLink = "a".equals(tag) && tagText.contains("href=");
                    if (!isLink) {
                        problems.add(root.relativize(p).toString().replace('\\', '/')
                                + "  → " + tagText.replaceAll("\\s+", " "));
                    }
                }
            }
        }
        assertTrue(problems.isEmpty(),
                "以下页面的「详情」是不可点的假按钮（应改用 ." + readonlyCls + " 只读标识）：\n  "
                        + String.join("\n  ", problems));
    }

    @Test
    void merchantDetailButtonMustBeRealLink() throws Exception {
        assertNoDeadPrimary(templatesDir("merchant"), "row", "row-readonly");
    }

    @Test
    void adminDetailButtonMustBeRealLink() throws Exception {
        assertNoDeadPrimary(templatesDir("admin"), "so", "so-readonly");
    }

    /** 只读标识样式必须在公共 CSS 里定义，否则会退化成无样式的裸文字。 */
    @Test
    void readonlyMarkerStyleIsDefinedInSharedCss() throws Exception {
        Path root = repoRoot();
        Path cssM = root.resolve("mod-merchant/src/main/resources/static/merchant/list-standard.css");
        Path cssA = root.resolve("mod-admin/src/main/resources/static/admin/list-standard.css");
        assertTrue(Files.exists(cssM), "找不到 merchant list-standard.css");
        assertTrue(Files.exists(cssA), "找不到 admin list-standard.css");
        String sm = new String(Files.readAllBytes(cssM), StandardCharsets.UTF_8);
        String sa = new String(Files.readAllBytes(cssA), StandardCharsets.UTF_8);
        assertTrue(sm.contains(".row-readonly"), "merchant 公共 CSS 必须定义 .row-readonly");
        assertTrue(sa.contains(".so-readonly"), "admin 公共 CSS 必须定义 .so-readonly");
    }

    /** 不允许再出现 alert('...开发中') 这种占位按钮。 */
    @Test
    void noAlertPlaceholderButtons() throws Exception {
        for (String mod : new String[]{"merchant", "admin"}) {
            Path root = templatesDir(mod);
            try (var stream = Files.walk(root)) {
                for (Path p : stream.filter(x -> x.toString().endsWith(".html")).toList()) {
                    String s = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                    assertFalse(s.contains("开发中')"),
                            root.relativize(p) + " 仍含 alert('...开发中') 占位按钮");
                }
            }
        }
    }
}

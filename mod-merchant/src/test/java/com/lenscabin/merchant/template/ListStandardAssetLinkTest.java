package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 列表页标准块 · 公共静态资源引用完整性（2026-12-18 像素君）。
 *
 * 背景：admin 有 46 页、merchant 有 9 页是**手写 &lt;head&gt;**（不走 layout 片段），
 * 但它们用了 .so-act / .row-act / .so-readonly 等标准类名，却没引 list-standard.css
 * → 按钮完全没有样式（看着像没改造过）。
 * 这类问题门禁查不出来（CSS 文件在仓库里、模板里也有类名），只能靠断言锁死。
 *
 * 规则：凡使用标准操作列类名的页面，必须能取到 list-standard.css 与 list-standard.js。
 * - 走 layout 片段的页面由 layout 统一引入，不在本测试范围
 * - 共享片段文件本身不渲染页面，排除
 */
class ListStandardAssetLinkTest {

    private static Path repoRoot() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            if (Files.isDirectory(cur.resolve("mod-merchant/src/main/resources/templates/merchant"))
                && Files.isDirectory(cur.resolve("mod-admin/src/main/resources/templates/admin"))) {
                return cur;
            }
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到仓库根");
    }

    private static final Pattern LAYOUT_HEAD = Pattern.compile("layout\\s*::\\s*(head|styledHead|baseHead)\\(");

    private void assertAssetsLinked(String module, String prefix) throws Exception {
        Path root = repoRoot().resolve("mod-" + module + "/src/main/resources/templates").resolve(module);
        List<String> problems = new ArrayList<>();
        try (var stream = Files.walk(root)) {
            for (Path p : stream.filter(x -> x.toString().endsWith(".html")).toList()) {
                String rel = root.relativize(p).toString().replace('\\', '/');
                if (rel.contains("fragments/")) continue;   // 共享片段不独立渲染
                String s = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                boolean usesStd = s.contains(prefix + "-act") || s.contains(prefix + "-readonly");
                if (!usesStd) continue;
                if (LAYOUT_HEAD.matcher(s).find()) continue;  // 走 layout 的自动引入
                if (!s.contains("list-standard.css")) {
                    problems.add(rel + " → 缺 list-standard.css");
                }
                if (!s.contains("list-standard.js")) {
                    problems.add(rel + " → 缺 list-standard.js");
                }
            }
        }
        assertTrue(problems.isEmpty(),
                module + " 侧以下页面用了标准操作列类名却没引公共静态资源（按钮会没样式）：\n  "
                        + String.join("\n  ", problems));
    }

    @Test
    void merchantPagesLinkStandardAssets() throws Exception {
        assertAssetsLinked("merchant", "row");
    }

    @Test
    void adminPagesLinkStandardAssets() throws Exception {
        assertAssetsLinked("admin", "so");
    }
}

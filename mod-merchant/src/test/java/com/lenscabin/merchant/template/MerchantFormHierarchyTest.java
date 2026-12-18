package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 商家后台新建/修改页「信息层级」回归测试（2026-12-14）。
 *
 * 背景：商家后台的入库/出库/盘点/镜架/镜片/店员/商品/调拨/总仓出库/生产工单
 *      等新建修改页此前是裸 Bootstrap，分区标题是纯文字，用户看不出「按什么顺序填」。
 *
 * 本测试锁死三件事：
 * ① 新建/修改页必须有 sx 分区序号，且首个序号是 1；
 * ② form-v2-hierarchy.css 必须存在并含全部规范类；
 * ③ **栅格塌陷回归** —— v2-ops-console.css 曾用
 *      `.merchant-content .row:has(> [class*="col-"] > .card)` 把含 .card 的
 *      表单栅格也改成 display:grid，导致 Bootstrap 栅格整体塌掉、字段被挤成等分网格。
 *      该规则已收窄为 `.row:not(form.row)`，本测试防止它被改回去。
 */
class MerchantFormHierarchyTest {

    /** 已完成信息层级改造的新建/修改页。 */
    private static final String[] FORM_PAGES = {
            "inbound-create.html",
            "outbound-create.html",
            "stocktake-form.html",
            "frame-form.html",
            "lens-form.html",
            "staff-form.html",
            "product-form.html",
            "transfer-create.html",
            "warehouse-outbound-create.html",
            "erp/work-order-form.html",
    };

    private static Path srcDir(String module) {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources");
            if (Files.isDirectory(c)) {
                return c.resolve("templates").resolve(module);
            }
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到模块源码目录: " + module);
    }

    private static Path staticDir(String module) {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources");
            if (Files.isDirectory(c)) {
                return c.resolve("static").resolve(module);
            }
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到模块静态目录: " + module);
    }

    private static String readTemplate(String rel) throws Exception {
        Path p = srcDir("merchant").resolve(rel);
        assertTrue(Files.exists(p), "模板不存在: " + rel);
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    @Test
    void formPages_haveSequentialSxSections() throws Exception {
        List<String> problems = new ArrayList<>();
        for (String rel : FORM_PAGES) {
            String s = readTemplate(rel);
            Matcher m = Pattern.compile("<span class=\"sx-n\">([^<]*)</span>").matcher(s);
            List<String> nums = new ArrayList<>();
            while (m.find()) {
                nums.add(m.group(1));
            }
            if (nums.isEmpty()) {
                problems.add(rel + " -> 没有 sx 分区序号");
                continue;
            }
            if (!nums.get(0).equals("1")) {
                problems.add(rel + " -> 首个序号不是 1: " + nums.get(0));
            }
            for (String n : nums) {
                if (!n.matches("\\d+(\\.\\d+)?")) {
                    problems.add(rel + " -> 序号格式异常: " + n);
                    break;
                }
            }
        }
        assertTrue(problems.isEmpty(), "表单页分区序号异常:\n" + String.join("\n", problems));
    }

    @Test
    void hierarchyCss_existsWithSpecClasses() throws Exception {
        Path css = staticDir("merchant").resolve("form-v2-hierarchy.css");
        assertTrue(Files.exists(css), "form-v2-hierarchy.css 不存在: " + css);
        String s = new String(Files.readAllBytes(css), StandardCharsets.UTF_8);
        for (String cls : new String[]{".sx-n", ".sx-t", ".sx-d", ".sx-line",
                ".sx-group", ".sx-group-hd", ".sx-foot", ".sx-sum", ".sx-grid", ".is-flow"}) {
            assertTrue(s.contains(cls), "form-v2-hierarchy.css 缺规范类: " + cls);
        }
        // 商家后台是「昼/夜统一浅色」设计，不应有夜间映射
        assertFalse(s.contains("html[data-theme=\"dark\"] .sx"),
                "商家后台无夜间模式，色相层不应含夜间选择器");
    }

    @Test
    void layout_loadsHierarchyCss() throws Exception {
        String s = readTemplate("layout.html");
        assertTrue(s.contains("form-v2-hierarchy.css"), "layout.html 未加载 form-v2-hierarchy.css");
    }

    /**
     * 栅格塌陷回归：v2-ops-console.css 里凡是「把 .row 改成 grid」的选择器，
     * 都必须排除 form.row —— 否则含 .card 的表单栅格会整体塌成等分网格。
     */
    @Test
    void gridRowRule_mustNotTargetFormRows() throws Exception {
        Path css = staticDir("merchant").resolve("v2-ops-console.css");
        assertTrue(Files.exists(css), "v2-ops-console.css 不存在");
        String s = new String(Files.readAllBytes(css), StandardCharsets.UTF_8);

        // 找出所有 display:grid 且选择器含 .row 的规则块
        List<String> bad = new ArrayList<>();
        String gridRuleRegex = "([^{}]+)" + Pattern.quote("{") + "([^{}]*display\\s*:\\s*grid[^{}]*)" + Pattern.quote("}");
        Matcher ruleMatcher = Pattern.compile(gridRuleRegex, Pattern.DOTALL).matcher(s);
        for (Matcher m = ruleMatcher; m.find(); ) {
            String sel = String.join(" ", m.group(1).split("\s+"));
            if (!sel.contains(".row")) {
                continue;
            }
            if (sel.contains("comment") || sel.contains("/*")) {
                continue;
            }
            if (!sel.contains(":not(form.row)") && !sel.contains("form.row")) {
                bad.add(sel);
            }
        }
        assertTrue(bad.isEmpty(),
                "以下规则会把表单栅格(.row)改成 grid，导致 Bootstrap 栅格塌陷:\n"
                        + String.join("\n", bad));
    }
}

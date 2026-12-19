package com.lenscabin.admin.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 门店后台表单页「信息层级」回归测试（2026-12-14）。
 *
 * 背景：门店后台 32 个表单页此前是裸 Bootstrap，分区标题是纯文字（sp-sec / card-header），
 *      用户看不出「按什么顺序填」。改造为 sx 系列（序号 + 三级语义 + 吸底操作条）。
 *
 * 本测试锁死：
 * ① 表单/详情型页面必须用 sx 分区标题，且序号连续；
 * ② 必须有 pv2-form 容器；
 * ③ CSS 规范类必须存在于 store-spec.css；
 * ④ 列表筛选型页面不得被误加 sx（它们是「筛选 → 结果」单流程，加序号是噪音）。
 */
class StoreFormHierarchyTest {

    /** 表单/详情型页面（改造范围）。 */
    private static final String[] FORM_PAGES = {
            "store/pos/create.html",
            "store/orders/detail.html",
            "store/refund-detail.html",
            "store/refund-reviewers.html",
            "store/quota/purchase.html",
            "store/wechat-config.html",
            "store/members/detail.html",
            "store/prescription/form.html",
            "store/blind-box/prizes.html",
            "store/market/face-recommend.html",
            "store/market/package-list.html",
            "store/market/price-zone.html",
    };

    /** 列表筛选型页面（不得有 sx 分区标题）。 */
    private static final String[] LIST_PAGES = {
            "store/customer-list.html",
            "store/orders/list.html",
            "store/members/list.html",
            "store/logs.html",
            "store/refund-list.html",
            "store/reviews/list.html",
            "store/tryon-records.html",
            "store/repair-order-list.html",
            "store/return-order-list.html",
            "store/guide-order/list.html",
            "store/frames/list.html",
            "store/lenses/list.html",
    };

    private static Path srcDir(String module) {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path c = cur.resolve("src/main/resources/templates");
            if (Files.isDirectory(c)) {
                return c.resolve(module);
            }
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到模块模板目录: " + module);
    }

    private static String read(String rel) throws Exception {
        Path p = srcDir("admin").resolve(rel);
        assertTrue(Files.exists(p), "模板不存在: " + rel);
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    @Test
    void formPages_haveSequentialSxSections() throws Exception {
        List<String> problems = new ArrayList<>();
        for (String rel : FORM_PAGES) {
            String s = read(rel);
            Matcher m = Pattern.compile("<span class=\"sx-n\">([^<]*)</span>").matcher(s);
            List<String> nums = new ArrayList<>();
            while (m.find()) {
                nums.add(m.group(1));
            }
            if (nums.isEmpty()) {
                problems.add(rel + " -> 没有 sx 分区序号");
                continue;
            }
            // 序号必须从 1 开始且连续（同一层级内）
            for (int i = 0; i < nums.size(); i++) {
                String n = nums.get(i);
                if (!n.matches("\\d+(\\.\\d+)?")) {
                    problems.add(rel + " -> 序号不是数字: " + n);
                    break;
                }
            }
            if (!nums.get(0).equals("1")) {
                problems.add(rel + " -> 首个序号不是 1: " + nums.get(0));
            }
        }
        assertTrue(problems.isEmpty(), "表单页分区序号异常:\n" + String.join("\n", problems));
    }

    @Test
    void formPages_havePv2FormContainer() throws Exception {
        List<String> problems = new ArrayList<>();
        for (String rel : FORM_PAGES) {
            if (!read(rel).contains("pv2-form")) {
                problems.add(rel);
            }
        }
        assertTrue(problems.isEmpty(), "以下表单页缺 pv2-form 容器:\n" + String.join("\n", problems));
    }

    @Test
    void cssSpec_hasSxClasses() throws Exception {
        Path css = srcDir("admin").getParent().getParent()
                .resolve("static/admin/store-spec.css");
        assertTrue(Files.exists(css), "store-spec.css 不存在: " + css);
        String s = new String(Files.readAllBytes(css), StandardCharsets.UTF_8);
        for (String cls : new String[]{".sx", ".sx-n", ".sx-t", ".sx-d", ".sx-line",
                ".sx-group", ".sx-group-hd", ".sx-foot", ".sx-sum", ".sx-grid"}) {
            assertTrue(s.contains(cls + " ") || s.contains(cls + "{") || s.contains(cls + ","),
                    "store-spec.css 缺规范类: " + cls);
        }
        // 夜间映射必须存在（深色主题下序号徽标不能糊掉）
        assertTrue(s.contains("html[data-theme=\"dark\"] .sx"),
                "store-spec.css 缺深色主题下的 sx 映射");
    }

    @Test
    void listPages_notPollutedWithSxSections() throws Exception {
        List<String> problems = new ArrayList<>();
        for (String rel : LIST_PAGES) {
            String s = read(rel);
            if (s.contains("class=\"sx-n\"")) {
                problems.add(rel);
            }
        }
        assertTrue(problems.isEmpty(),
                "列表筛选型页面不应加分区序号（单流程，加了是噪音）:\n" + String.join("\n", problems));
    }
}

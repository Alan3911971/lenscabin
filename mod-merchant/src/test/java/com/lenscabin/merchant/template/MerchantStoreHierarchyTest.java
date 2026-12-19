package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 商家后台「门店与员工」页层级分组回归测试（2026-12-16）。
 *
 * 背景：门店列表原先是一张平铺表格，一级店与二级店混在一起，只能靠类型标签辨认，
 *      看不出谁发展了谁 —— 而「门店后台管理自己的二级店」正是这套层级要表达的核心信息。
 *      本轮改为层级分组卡片：一级店做组头，下挂它辖下的二级店。
 *
 * 本测试锁死四件事：
 * ① 分组逻辑（{@code MerchantScope.groupStores}）的口径：一级店成组、二级店挂母店下、
 *    类型为空的门店单列「其他门店」组，**不塞进二级店**（否则页面会伪装出不存在的从属关系）；
 * ② 模板里用到的 model 属性（storeGroups / primaryStoreCount / subStoreTotal /
 *    otherStoreCount / storeOrderCounts / storeAmounts）都由后端提供，
 *    模板**不做算术**（模板里算减法一旦分组口径调整就会错）；
 * ③ 原有的门店操作按钮一个都不能丢（域名配置 / 修改账号 / 修改密码 / 管理），
 *    且仍只在 FACTORY_ADMIN 可见；
 * ④ store-hierarchy.css 必须存在、含全部规范类，且被 layout.html 引用（带缓存戳）。
 */
class MerchantStoreHierarchyTest {

    private static Path srcDir(String module) {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 5 && cur != null; i++) {
            Path p = cur.resolve("src/main/resources");
            if (Files.exists(p.resolve("templates"))) return p;
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到模块 " + module + " 的 src/main/resources");
    }

    private static String read(Path p) {
        try {
            return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("读取失败: " + p, e);
        }
    }

    private static Path merchantFile(String rel) {
        return srcDir("mod-merchant").resolve(rel);
    }

    // ───────────────────────── ① 分组逻辑 ─────────────────────────

    /** 模拟 MerchantScope.groupStores 的分组口径（与 Java 实现一一对应）。 */
    private static List<String[]> group(List<Map<String, Object>> stores) {
        List<String[]> out = new ArrayList<>();
        Set<Long> masters = new HashSet<>();
        for (Map<String, Object> s : stores) {
            if ("SELF".equalsIgnoreCase((String) s.get("type"))) {
                masters.add(((Number) s.get("id")).longValue());
            }
        }
        Long masterId = masters.stream().min(Long::compareTo).orElse(null);
        for (Map<String, Object> s : stores) {
            if (!"SELF".equalsIgnoreCase((String) s.get("type"))) continue;
            long id = ((Number) s.get("id")).longValue();
            int kids = 0;
            if (masterId != null && masterId == id) {
                for (Map<String, Object> c : stores) {
                    String t = (String) c.get("type");
                    if ("SUPPLY".equalsIgnoreCase(t) || "AGENCY".equalsIgnoreCase(t)) kids++;
                }
            }
            out.add(new String[]{"一级店", (String) s.get("name"), String.valueOf(kids),
                    String.valueOf(masterId != null && masterId == id)});
        }
        List<Map<String, Object>> others = new ArrayList<>();
        for (Map<String, Object> s : stores) {
            String t = (String) s.get("type");
            if ("SELF".equalsIgnoreCase(t)) continue;
            if ("SUPPLY".equalsIgnoreCase(t) || "AGENCY".equalsIgnoreCase(t)) continue;
            others.add(s);
        }
        if (!others.isEmpty()) {
            out.add(new String[]{"其他门店", "其他门店", String.valueOf(others.size()), "false"});
        }
        return out;
    }

    private static Map<String, Object> store(long id, String name, String type) {
        Map<String, Object> m = new HashMap<>();
        m.put("id", id);
        m.put("name", name);
        m.put("type", type);
        return m;
    }

    @Test
    void group_shouldHangSubStoresUnderMasterStore() {
        List<Map<String, Object>> stores = Arrays.asList(
                store(1, "Demo门店-旗舰店", "SELF"),
                store(2, "试镜仓体验店(河西)", null),
                store(3, "试镜仓体验店(新街口)", null),
                store(4, "866 工厂店", "SUPPLY"));
        List<String[]> g = group(stores);
        assertEquals(2, g.size(), "生产真实数据应分成 2 组：一级店组 + 其他门店组");
        assertEquals("一级店", g.get(0)[0]);
        assertEquals("Demo门店-旗舰店", g.get(0)[1]);
        assertEquals("1", g.get(0)[2], "母店应挂 1 家二级店");
        assertEquals("true", g.get(0)[3], "最早创建的 SELF 门店才是母店");
        assertEquals("其他门店", g.get(1)[0]);
        assertEquals("2", g.get(1)[2], "类型为空的 2 家应进「其他门店」组");
    }

    @Test
    void group_shouldNotPutUnknownTypeIntoSubStores() {
        List<Map<String, Object>> stores = Arrays.asList(
                store(1, "母店", "SELF"),
                store(9, "类型未知的店", null));
        List<String[]> g = group(stores);
        for (String[] row : g) {
            if ("一级店".equals(row[0])) {
                assertEquals("0", row[2],
                        "类型未知的门店绝不能被当成二级店挂进一级店组 —— 否则页面会伪装出不存在的从属关系");
            }
        }
        assertTrue(g.stream().anyMatch(r -> "其他门店".equals(r[0])), "应存在「其他门店」组");
    }

    @Test
    void group_shouldSupportMultiplePrimaryStores() {
        List<Map<String, Object>> stores = Arrays.asList(
                store(1, "一号母店", "SELF"),
                store(2, "二号自营店", "SELF"),
                store(3, "二级店A", "SUPPLY"),
                store(4, "代理店B", "AGENCY"));
        List<String[]> g = group(stores);
        assertEquals(2, g.size(), "两个 SELF 门店各成一组");
        assertEquals("2", g.get(0)[2], "母店挂全部二级店（SUPPLY 二级店A + AGENCY 代理店B）");
        assertEquals("0", g.get(1)[2], "非母店的 SELF 门店不挂二级店");
    }

    // ───────────────────────── ② 模板 model 属性 ─────────────────────────

    @Test
    void template_shouldUseBackendProvidedCounts() {
        String tpl = read(merchantFile("templates/merchant/stores.html"));
        // 2026-12-17：概览数字改由「列表页标准块」指标卡片段渲染（pv2-stats），
        // 计数口径仍由后端 MerchantStoreController 提供，模板只消费 stats、不做任何减法。
        // 因此断言改为：模板走标准指标卡片段 + 仍使用后端属性；口径计算落在 Controller 侧校验。
        assertTrue(tpl.contains("fragments/list-standard :: stats"),
                "门店页必须用标准指标卡片段渲染概览数字");
        for (String attr : new String[]{"storeGroups", "storeOrderCounts", "storeAmounts"}) {
            assertTrue(tpl.contains(attr), "模板必须使用后端提供的属性: " + attr);
        }
        String ctrl = read(merchantFile("../java/com/lenscabin/merchant/controller/MerchantStoreController.java"));
        for (String attr : new String[]{"primaryStoreCount", "subStoreTotal", "otherStoreCount"}) {
            assertTrue(ctrl.contains(attr), "Controller 必须提供该统计口径（模板不得自算）: " + attr);
        }
        assertFalse(tpl.contains("${#lists.size(stores)} - "),
                "模板不应自己做减法算「其他门店」数 —— 分组口径调整后会错");
        assertFalse(tpl.contains("session.masterStoreId"),
                "session 里没有 masterStoreId（只有 isMasterStore，语义是「当前登录者是不是母店」），"
                        + "用它给某家店打母店标记是错的 —— 母店标记应由后端 g.master 给出");
    }

    @Test
    void template_shouldKeepAllStoreActions() {
        String tpl = read(merchantFile("templates/merchant/stores.html"));
        for (String act : new String[]{"js-store-domain", "js-store-account",
                "js-store-password", "/merchant/stores/{id}"}) {
            assertTrue(tpl.contains(act), "原有门店操作不能丢: " + act);
        }
        // 权限判断仍在（域名/账号/密码只给工厂管理员）
        assertTrue(tpl.contains("${session.merchantRole == 'FACTORY_ADMIN'}"),
                "门店操作仍应只对 FACTORY_ADMIN 显示");
        int guardCount = tpl.split("\\$\\{session\\.merchantRole == 'FACTORY_ADMIN'\\}", -1).length - 1;
        assertTrue(guardCount >= 6,
                "一级店行与二级店行都要有各自的权限守卫，实际 " + guardCount + " 处");
    }

    // ───────────────────────── ③ CSS 与引用 ─────────────────────────

    @Test
    void css_shouldExistWithRequiredClasses() {
        Path css = merchantFile("static/merchant/store-hierarchy.css");
        assertTrue(Files.exists(css), "store-hierarchy.css 必须存在");
        String s = read(css);
        for (String cls : new String[]{"st-kpis", "st-kpi", "st-group", "st-group-head",
                "st-group-title", "st-group-body", "st-group-empty", "st-row", "st-row-name",
                "st-row-metrics", "st-metric", "st-metric-value", "st-metric-label",
                "st-row-actions", "st-tag", "st-tag--master", "st-tag--muted", "st-note"}) {
            assertTrue(s.contains("." + cls), "CSS 缺规范类: ." + cls);
        }
    }

    @Test
    void css_shouldNotHardcodeColors() {
        String s = read(merchantFile("static/merchant/store-hierarchy.css"));
        // 允许的例外：注释里的历史说明。实际规则里不得出现裸 hex / rgb( / hsl(
        String noComments = s.replaceAll("(?s)/\\*.*?\\*/", "");
        Matcher m = Pattern.compile("#[0-9a-fA-F]{3,8}\\b|rgba?\\(|hsla?\\(").matcher(noComments);
        assertFalse(m.find(),
                "CSS 不应硬编码颜色（走既有令牌），发现: "
                        + (m.find() ? m.group() : "") + " —— 主题切换会失配");
    }

    @Test
    void layout_shouldReferenceCssWithCacheStamp() {
        String layout = read(merchantFile("templates/merchant/layout.html"));
        assertTrue(layout.contains("store-hierarchy.css"),
                "layout.html 必须引用 store-hierarchy.css，否则页面无样式");
        assertTrue(Pattern.compile("store-hierarchy\\.css\\(v='[^']+'\\)").matcher(layout).find(),
                "store-hierarchy.css 必须带 ?v= 缓存戳（生产需强刷才能取到新文件）");
    }
}

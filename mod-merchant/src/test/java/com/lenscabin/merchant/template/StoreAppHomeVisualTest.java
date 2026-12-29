package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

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
 * 店员端 App 工作台首页 v4 契约回归（2026-12-29，LC-APP-HOME-V4-1229）。
 *
 * 背景：店员端 App 是静态站（生产 /www/wwwroot/lenscabin.com/storeapp/），不走 Thymeleaf，
 * 门禁 3d 只查 _app_v2/split 目录，查不到 _app_v2/_live（线上镜像）。首页必须有独立契约测试。
 *
 * v4 是从零重做的首页：废弃旧 .grp/.ledger/.radar/.quick/.sheet-head/.scan-fab 骨架与
 * home-v3.css 覆盖层，新增 home-v4.css（全新 h4- 类名空间）+ page-home-v4.js /
 * page-brief-v4.js / page-home-mkt-v4.js。所有经营数字初始为「— / …」，只由真实接口回填。
 *
 * 以下断言锁死五类契约：
 *   A. 作用域隔离：不得污染 #s-home 以外的 40+ 屏与 12 个页面；
 *   B. 令牌与对比度：所有前景/背景配对满足 WCAG AA；
 *   C. 触控目标与焦点可见；
 *   D. 版本戳与静态引用可达（WebView 缓存坑）；
 *   E. 信息架构、零假值、真实营销接口与旧骨架清零。
 *
 * 纯静态 + 数值断言：不起 Spring、不连库。
 */
class StoreAppHomeVisualTest {

    private static final String CSS = "_app_v2/_live/home-v4.css";
    private static final String HTML = "_app_v2/_live/home.html";
    private static final String JS_HOME = "_app_v2/_live_js/page-home-v4.js";
    private static final String JS_BRIEF = "_app_v2/_live_js/page-brief-v4.js";
    private static final String JS_MKT = "_app_v2/_live_js/page-home-mkt-v4.js";
    private static final String JS_VIZ = "_app_v2/_live_js/page-home-viz.js";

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

    private static String stripComments(String css) {
        return css.replaceAll("(?s)/\\*.*?\\*/", "");
    }

    private static String stripHtmlComments(String html) {
        return html.replaceAll("(?s)<!--.*?-->", "");
    }

    private static String homeSegment(String html) {
        int home = html.indexOf("id=\"s-home\"");
        int next = html.indexOf("id=\"s-tryon\"");
        assertTrue(home > 0 && next > home, "未定位到 s-home 屏");
        return html.substring(home, next);
    }

    private static String token(String css, String name) {
        Matcher m = Pattern.compile("--" + Pattern.quote(name) + "\\s*:\\s*([^;]+);").matcher(css);
        assertTrue(m.find(), "缺少令牌 --" + name);
        return m.group(1).trim().toLowerCase();
    }

    private static double luminance(String hex) {
        String h = hex.trim().toLowerCase();
        if (h.startsWith("#")) h = h.substring(1);
        if (h.length() == 3) h = "" + h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) + h.charAt(2) + h.charAt(2);
        assertEquals(6, h.length(), "非法色值: " + hex);
        double[] c = new double[3];
        for (int i = 0; i < 3; i++) {
            double v = Integer.parseInt(h.substring(i * 2, i * 2 + 2), 16) / 255.0;
            c[i] = v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
        }
        return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
    }

    private static double contrast(String fg, String bg) {
        double l1 = luminance(fg), l2 = luminance(bg);
        double hi = Math.max(l1, l2), lo = Math.min(l1, l2);
        return (hi + 0.05) / (lo + 0.05);
    }

    // ── A. 作用域隔离 ────────────────────────────────────────────────────

    @Test
    void homeVisualLayer_isScopedToHomeScreenOnly() throws Exception {
        String css = stripComments(readRepo(CSS));
        List<String> leaking = new ArrayList<>();
        Matcher m = Pattern.compile("([^{}]+)\\{").matcher(css);
        while (m.find()) {
            String selectorBlock = m.group(1).trim();
            if (selectorBlock.isEmpty() || selectorBlock.startsWith("@")) continue;
            for (String part : selectorBlock.split(",")) {
                String sel = part.trim();
                if (sel.isEmpty()) continue;
                if (!sel.startsWith("#s-home")) leaking.add(sel);
            }
        }
        assertTrue(leaking.isEmpty(), "首页视觉层出现越界选择器，会污染其它屏/页面: " + leaking);
        assertTrue(css.contains("#s-home{") || css.contains("#s-home {"), "首页令牌应挂载在 #s-home 作用域");
        assertFalse(Pattern.compile("(?m)^\\s*:root\\s*\\{").matcher(css).find(), "首页令牌不得写入全局 :root");
    }

    @Test
    void homeVisualLayer_doesNotTouchSharedStylesheets() throws Exception {
        String html = readRepo(HTML);
        assertTrue(html.contains("home-v4.css"), "home.html 未引入 home-v4.css");
        assertTrue(html.contains("app-split.css"), "home.html 丢失 app-split.css 引用");
        assertTrue(html.contains("skin-ybg.css"), "home.html 丢失 skin-ybg.css 引用");
        int a = html.indexOf("app-split.css");
        int b = html.indexOf("skin-ybg.css");
        int c = html.indexOf("home-v4.css");
        assertTrue(a > 0 && b > a && c > b, "home-v4.css 必须最后加载才能使用全新 h4- 类名空间覆盖共享层");
    }

    // ── B. 令牌与对比度（WCAG AA） ───────────────────────────────────────

    @Test
    void homeVisualTokens_satisfyWcagAaContrast() throws Exception {
        String css = readRepo(CSS);
        String ink = token(css, "h4-ink");
        String ink2 = token(css, "h4-ink-2");
        String ink3 = token(css, "h4-ink-3");
        String brand = token(css, "h4-brand");
        String brandDeep = token(css, "h4-brand-deep");
        String amber = token(css, "h4-amber");
        String danger = token(css, "h4-danger");
        String blue = token(css, "h4-blue");
        String card = token(css, "h4-card");
        String amberSoft = token(css, "h4-amber-soft");
        String dangerSoft = token(css, "h4-danger-soft");
        String blueSoft = token(css, "h4-blue-soft");
        String mintSoft = token(css, "h4-mint-soft");

        assertTrue(contrast(ink, card) >= 4.5, "正文 ink 对比度不足");
        assertTrue(contrast(ink2, card) >= 4.5, "次级 ink-2 对比度不足");
        assertTrue(contrast(brand, card) >= 4.5, "品牌色 on 白卡对比度不足");
        assertTrue(contrast(brandDeep, card) >= 4.5, "品牌深色 on 白卡对比度不足");
        assertTrue(contrast(amber, amberSoft) >= 4.5, "琥珀 on 琥珀底对比度不足");
        assertTrue(contrast(amber, card) >= 4.5, "琥珀 on 白卡对比度不足");
        assertTrue(contrast(danger, dangerSoft) >= 4.5, "红 on 红底对比度不足");
        assertTrue(contrast(danger, card) >= 4.5, "红 on 白卡对比度不足");
        assertTrue(contrast(blue, blueSoft) >= 4.5, "蓝 on 蓝底对比度不足");
        assertTrue(contrast(blue, card) >= 4.5, "蓝 on 白卡对比度不足");
        assertTrue(contrast(brandDeep, mintSoft) >= 4.5, "薄荷徽章对比度不足");
        assertTrue(contrast(ink3, card) >= 3.0, "三级灰 on 白卡对比度不足");
        assertTrue(contrast("#ffffff", brandDeep) >= 4.5, "Hero 白字 on 深青对比度不足");
        assertTrue(contrast("#a5ebd8", brandDeep) >= 4.5, "Hero 简报眉标对比度不足");
        assertTrue(contrast("#b8f3e3", brandDeep) >= 4.5, "Hero 简报链接色对比度不足");
    }

    @Test
    void homeVisualLayer_keepsBodyTextOnReadableTokens() throws Exception {
        String css = stripComments(readRepo(CSS));
        // 小号正文（说明文字、次级描述）不得用三级灰 —— 它只有 ~3.8:1
        String rowSmall = css.split("#s-home \\.h4-row small\\{")[1].split("\\}")[0];
        assertTrue(rowSmall.contains("var(--h4-ink-2)"), "列表说明文字未升到 ink-2");
        assertFalse(rowSmall.contains("var(--h4-ink-3)"), "列表说明文字不得用 ink-3");
        String actSmall = css.split("#s-home \\.h4-act small\\{")[1].split("\\}")[0];
        assertTrue(actSmall.contains("var(--h4-ink-2)"), "快捷动作说明文字未升到 ink-2");
    }

    // ── C. 触控目标与焦点可见 ─────────────────────────────────────────────

    @Test
    void homeVisualLayer_meetsTouchTargetAndFocusVisibility() throws Exception {
        String css = readRepo(CSS);
        assertTrue(css.contains("min-height:60px"), "待办胶囊触控区未达标（需 ≥44px）");
        assertTrue(css.contains("min-height:66px"), "快捷动作卡触控区未达标");
        assertTrue(css.contains("min-height:44px"), "扫一扫胶囊触控区未达标");
        assertTrue(css.contains("min-height:36px"), "身份按钮触控区未达标");
        assertTrue(css.contains(":focus-visible"), "缺少 :focus-visible 焦点样式");
        assertTrue(css.contains("outline:2px solid var(--h4-brand)"), "焦点描边不符合设计令牌");
        assertTrue(css.contains("prefers-reduced-motion"), "缺少 prefers-reduced-motion 降级");
    }

    // ── D. 版本戳与静态引用可达 ───────────────────────────────────────────

    @Test
    void homePage_pinsVersionedAssetStamp() throws Exception {
        String html = readRepo(HTML);
        Matcher m = Pattern.compile("home-v4\\.css\\?v=([A-Za-z0-9]+)").matcher(html);
        assertTrue(m.find(), "home-v4.css 未带 ?v= 版本戳，WebView 会继续用缓存里的旧样式");
        assertTrue(m.group(1).matches("\\d+[A-Za-z0-9]*"), "版本戳格式异常: " + m.group(1));
        assertTrue(html.contains("page-home-v4.js?v="), "page-home-v4.js 未带版本戳");
        assertTrue(html.contains("page-brief-v4.js?v="), "page-brief-v4.js 未带版本戳");
        assertTrue(html.contains("page-home-mkt-v4.js?v="), "page-home-mkt-v4.js 未带版本戳");
    }

    @Test
    void homePage_allLocalStylesheetsExist() throws Exception {
        String html = readRepo(HTML);
        Matcher m = Pattern.compile("(?:href|src)=\"([^\"]+\\.(?:css|js)(?:\\?[^\"]*)?)\"").matcher(html);
        int checked = 0;
        while (m.find()) {
            String raw = m.group(1);
            String ref = raw.split("[?#]")[0];
            if (ref.startsWith("http://") || ref.startsWith("https://") || ref.startsWith("//")) continue;
            Path p = Paths.get("_app_v2/_live").resolve(ref).normalize();
            if (!Files.isRegularFile(p)) p = Paths.get("_app_v2/_live_js").resolve(ref).normalize();
            assertTrue(Files.isRegularFile(p), "home.html 引用的静态文件不存在: " + raw);
            checked++;
        }
        assertTrue(checked >= 3, "home.html 静态引用数量异常: " + checked);
    }

    // ── E. 信息架构 v4 / 零假值 / 真实接口 ────────────────────────────────

    @Test
    void homePage_followsV4HeroArchitecture() throws Exception {
        String seg = homeSegment(stripHtmlComments(readRepo(HTML)));
        int hero = seg.indexOf("class=\"h4-hero\"");
        int brief = seg.indexOf("id=\"aiBrief\"");
        int pills = seg.indexOf("class=\"h4-pills\"");
        int board = seg.indexOf("class=\"h4-board\"");
        int actions = seg.indexOf("class=\"h4-actions\"");
        assertTrue(hero > 0 && brief > hero && pills > brief && board > pills && actions > board,
                "首页应按 Hero(含简报) → 待办胶囊 → 今日经营主卡 → 快捷动作 排列");
        assertTrue(seg.contains("id=\"homeViz\"") && seg.contains("id=\"vizSum\"")
                && seg.contains("id=\"vizStack\"") && seg.contains("id=\"vizLegend\""),
                "经营主卡应内含订单来源渠道条，并保留 page-home-viz.js 所需 id");
    }

    @Test
    void homePage_hasNoLegacySkeletonOrHardcodedDemoValues() throws Exception {
        String seg = homeSegment(stripHtmlComments(readRepo(HTML)));
        for (String legacy : new String[]{"class=\"grp\"", "class=\"ledger", "class=\"radar\"",
                "class=\"quick", "class=\"sheet-head\"", "class=\"scan-fab\"", "class=\"vizcard\"",
                "class=\"mksec\"", "class=\"mkline\""}) {
            assertFalse(seg.contains(legacy), "首页仍残留 v3 及更早的旧骨架: " + legacy);
        }
        for (String fake : new String[]{"8,420", "765", "11月5日", "周四", "23:18",
                "依视路", "学生配镜套餐", "满 800 减 100", "1.60 非球面", "待我审批", "内容与到店"}) {
            assertFalse(seg.contains(fake), "首页仍残留写死的演示数据/日期: " + fake);
        }
        // 所有经营数字与待办计数初始必须是「—」或「…」，不能是 0 以外的具体数字
        assertTrue(seg.contains("id=\"h4MainV\">—<"), "经营主数字初始应为空态");
        for (int i = 0; i < 4; i++) {
            assertTrue(seg.contains("id=\"h4P" + i + "\">…<"), "待办胶囊初始应为加载态");
        }
    }

    @Test
    void homeMarketingSection_bindsRealApiAndHidesOnFailure() throws Exception {
        String html = readRepo(HTML);
        assertTrue(html.contains("page-home-mkt-v4.js"), "home.html 未引入营销数据脚本");
        assertTrue(html.contains("id=\"mkGrp\" style=\"display:none\""), "营销段初始应隐藏");
        assertTrue(html.contains("id=\"mkSec\" style=\"display:none\""), "营销列表初始应隐藏");

        String js = readRepo(JS_MKT);
        assertTrue(js.contains("marketingActivities"), "营销段未接真实接口");
        assertTrue(js.contains("if (!r || !r.success) return;"), "接口失败时必须直接返回（整段不渲染）");
        assertTrue(js.contains("catch(function ()"), "接口异常必须被吞掉且不渲染");
        assertTrue(js.contains("本店还没有营销活动"), "缺真实空态文案");
        assertFalse(stripComments(js).contains("依视路"), "营销脚本不得出现写死的演示数据");
    }

    @Test
    void homeV4Scripts_bindRealApisAndUseSafeDom() throws Exception {
        String homeJs = readRepo(JS_HOME);
        for (String api : new String[]{"AppApi.my()", "AppApi.boardStats()", "AppApi.todo()",
                "AppApi.inventoryOrders(", "AppApi.fissionWithdraws("}) {
            assertTrue(homeJs.contains(api), "首页 v4 脚本缺少真实接口绑定: " + api);
        }
        String homeCode = stripComments(homeJs);
        assertTrue(homeCode.contains("textContent"), "服务端文本必须用 textContent 写入");
        assertFalse(homeCode.contains("var DEMO ="), "旧的演示段隐藏机制不应复活");
        assertFalse(homeCode.contains("innerHTML"), "首页 v4 脚本不应使用 innerHTML 拼装内容");

        String briefJs = stripComments(readRepo(JS_BRIEF));
        assertTrue(briefJs.contains("/merchant/api/app/ai/briefing"), "AI 简报未接真实接口");
        assertTrue(briefJs.contains("textContent"), "简报文本必须用 textContent 写入");
        assertFalse(briefJs.contains("innerHTML"), "简报脚本不应使用 innerHTML");
    }

    @Test
    void homeVizScript_retiredLegacyHierarchyPatches() throws Exception {
        String viz = readRepo(JS_VIZ);
        assertTrue(viz.contains("chartChannel"), "渠道分布未接真实接口");
        assertFalse(viz.contains("querySelectorAll('.grp')"), "历史 .grp 标题重排补丁应已退役");
        assertFalse(viz.contains("mergeCard"), "历史合并卡补丁应已退役");
        assertFalse(viz.contains("tdrawer"), "历史抽屉补丁应已退役");
    }
}

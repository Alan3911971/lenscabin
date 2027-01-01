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
 * 店员端 App 工作台首页 v5「浅色工具台 · 动作优先」契约回归（2026-12-29，LC-APP-HOME-V5-1229）。
 *
 * v5 是一次风格与信息架构的双重反转：推翻 v3/v4 的深墨绿 Hero、玻璃简报与数据主卡，
 * 改为白底细线 + 青绿点缀的工具台，首屏绝对主角是高频动作（开单/建档/试戴/会员/盘点/核销），
 * 提示条、待办速览、经营速览依次退后。全新 h5- 类名空间，作用域仅 #s-home。
 *
 * 以下断言锁死五类契约：
 *   A. 作用域隔离与共享层未动；
 *   B. 令牌与对比度 WCAG AA；
 *   C. 触控目标与焦点可见；
 *   D. 版本戳与静态引用可达（WebView 缓存坑）；
 *   E. 动作优先结构、零假值、真实接口与旧骨架清零。
 *
 * 纯静态 + 数值断言：不起 Spring、不连库。
 */
class StoreAppHomeVisualTest {

    private static final String CSS = "_app_v2/_live/home-v5.css";
    private static final String HTML = "_app_v2/_live/home.html";
    private static final String JS_HOME = "_app_v2/_live_js/page-home-v5.js";
    private static final String JS_BRIEF = "_app_v2/_live_js/page-brief-v5.js";
    private static final String JS_MKT = "_app_v2/_live_js/page-home-mkt-v5.js";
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
        assertTrue(html.contains("home-v5.css"), "home.html 未引入 home-v5.css");
        assertTrue(html.contains("app-split.css"), "home.html 丢失 app-split.css 引用");
        assertTrue(html.contains("skin-ybg.css"), "home.html 丢失 skin-ybg.css 引用");
        int a = html.indexOf("app-split.css");
        int b = html.indexOf("skin-ybg.css");
        int c = html.indexOf("home-v5.css");
        assertTrue(a > 0 && b > a && c > b, "home-v5.css 必须最后加载才能使用全新 h5- 类名空间");
    }

    // ── B. 令牌与对比度（WCAG AA） ───────────────────────────────────────

    @Test
    void homeVisualTokens_satisfyWcagAaContrast() throws Exception {
        String css = readRepo(CSS);
        String ink = token(css, "h5-ink");
        String ink2 = token(css, "h5-ink-2");
        String ink3 = token(css, "h5-ink-3");
        String brand = token(css, "h5-brand");
        String brandDeep = token(css, "h5-brand-deep");
        String brandSoft = token(css, "h5-brand-soft");
        String amber = token(css, "h5-amber");
        String amberSoft = token(css, "h5-amber-soft");
        String blue = token(css, "h5-blue");
        String blueSoft = token(css, "h5-blue-soft");
        String violet = token(css, "h5-violet");
        String violetSoft = token(css, "h5-violet-soft");
        String steel = token(css, "h5-steel");
        String steelSoft = token(css, "h5-steel-soft");
        String card = token(css, "h5-card");

        assertTrue(contrast(ink, card) >= 4.5, "正文 ink 对比度不足");
        assertTrue(contrast(ink2, card) >= 4.5, "次级 ink-2 对比度不足");
        assertTrue(contrast(brand, card) >= 4.5, "品牌色 on 白卡对比度不足");
        assertTrue(contrast(brandDeep, card) >= 4.5, "品牌深色 on 白卡对比度不足");
        assertTrue(contrast(brandDeep, brandSoft) >= 4.5, "薄荷徽章对比度不足");
        assertTrue(contrast(amber, amberSoft) >= 4.5, "琥珀徽章对比度不足");
        assertTrue(contrast(blue, blueSoft) >= 4.5, "蓝徽章对比度不足");
        assertTrue(contrast(violet, violetSoft) >= 4.5, "紫徽章对比度不足");
        assertTrue(contrast(steel, steelSoft) >= 4.5, "钢灰徽章对比度不足");
        assertTrue(contrast(ink3, card) >= 3.0, "三级灰 on 白卡对比度不足");
        assertTrue(contrast("#ffffff", brand) >= 4.5, "主 CTA 白字 on 品牌底对比度不足");
    }

    @Test
    void homeVisualLayer_keepsBodyTextOnReadableTokens() throws Exception {
        String css = stripComments(readRepo(CSS));
        String tileSmall = css.split("#s-home \\.h5-tile small\\{")[1].split("\\}")[0];
        assertTrue(tileSmall.contains("var(--h5-ink-2)"), "动作卡说明文字未升到 ink-2");
        assertFalse(tileSmall.contains("var(--h5-ink-3)"), "动作卡说明文字不得用 ink-3");
        String rowSmall = css.split("#s-home \\.h5-row small\\{")[1].split("\\}")[0];
        assertTrue(rowSmall.contains("var(--h5-ink-2)"), "列表说明文字未升到 ink-2");
        assertFalse(rowSmall.contains("var(--h5-ink-3)"), "列表说明文字不得用 ink-3");
    }

    // ── C. 触控目标与焦点可见 ─────────────────────────────────────────────

    @Test
    void homeVisualLayer_meetsTouchTargetAndFocusVisibility() throws Exception {
        String css = readRepo(CSS);
        assertTrue(css.contains("min-height:72px"), "3×2 金刚区动作格触控区未达标（须 ≥44px）");
        assertTrue(css.contains("min-height:44px"), "待办胶囊/悬浮钮触控区未达标");
        assertTrue(css.contains("min-height:36px"), "身份按钮触控区未达标");
        assertTrue(css.contains(":focus-visible"), "缺少 :focus-visible 焦点样式");
        assertTrue(css.contains("outline:2px solid var(--h5-brand)"), "焦点描边不符合设计令牌");
        assertTrue(css.contains("prefers-reduced-motion"), "缺少 prefers-reduced-motion 降级");
    }

    @Test
    void homePage_actionsUseThreeByTwoKingKongGrid() throws Exception {
        String css = stripComments(readRepo(CSS));
        int actionsStart = css.indexOf("#s-home .h5-tiles{");
        int actionsEnd = css.indexOf("#s-home .h5-more{");
        assertTrue(actionsStart > 0 && actionsEnd > actionsStart, "未定位到动作区样式段");
        String actionsCss = css.substring(actionsStart, actionsEnd);
        assertTrue(actionsCss.contains("grid-template-columns:repeat(3,minmax(0,1fr))"),
                "动作区未采用 3×2 金刚区网格");
        assertTrue(actionsCss.contains("#s-home .h5-tile:nth-child(3n){ border-right:0; }")
                && actionsCss.contains("#s-home .h5-tile:nth-child(n+4){ border-bottom:0; }"),
                "金刚区整块卡片必须去掉外缘分隔线");
        assertFalse(actionsCss.contains("content:\"›\""), "金刚区仍残留右箭头");
        assertFalse(actionsCss.contains("min-height:84px"), "开单仍单独占满宽大按钮");
        assertFalse(Pattern.compile("#s-home \\.h5-lead(?![a-z-])").matcher(css).find(),
                "动作区仍残留独占行 .h5-lead 规则");
        String seg = homeSegment(stripHtmlComments(readRepo(HTML)));
        int a = seg.indexOf("class=\"h5-tiles\"");
        int c = seg.indexOf("class=\"h5-more\"");
        assertTrue(a > 0 && c > a, "3×2 动作区结构缺失");
        assertFalse(seg.contains("class=\"h5-leads\""), "动作区不得再分出独占行容器");
        String tilePart = seg.substring(a, c);
        assertEquals(6, tilePart.split("<button class=\"h5-tile", -1).length - 1, "金刚区应为 6 个动作格");
        assertEquals(6, tilePart.split("class=\"h5-ico\"", -1).length - 1, "每格应有 1 个线性图标容器");
        assertEquals(6, tilePart.split("<svg viewBox=", -1).length - 1, "每格应有 1 个内联 SVG 线性图标");
        assertEquals(0, tilePart.split("<small>", -1).length - 1, "金刚区纯图标短名，不得带说明文字");
        Matcher lm = Pattern.compile("<b>([^<]+)</b>").matcher(tilePart);
        List<String> labels = new ArrayList<>();
        while (lm.find()) labels.add(lm.group(1));
        assertEquals(List.of("开单", "会员", "试戴", "建档", "核销", "盘点"), labels,
                "金刚区顺序应为高频优先：第一行 开单·会员·试戴，第二行 建档·核销·盘点");
        assertTrue(actionsCss.contains("#s-home .h5-tile .h5-ico{") && actionsCss.contains("display:inline-flex"),
                "图标容器必须显示，不得 display:none");
        assertTrue(actionsCss.contains("background:transparent"), "金刚区图标不得带彩色底框");
        assertTrue(actionsCss.contains("stroke:currentColor"), "线性图标须继承品牌色");
        assertFalse(tilePart.contains("primary"), "动作卡不得复用 button.primary，会被 skin-ybg.css 染成深绿");
    }

    @Test
    void homePage_barUsesCompactSingleRowHeader() throws Exception {
        String css = readRepo(CSS);
        Matcher m = Pattern.compile("#s-home \\.h5-fab\\{[\\s\\S]*?z-index:(\\d+)").matcher(css);
        assertTrue(m.find(), "扫一扫入口缺少 z-index 声明");
        int z = Integer.parseInt(m.group(1));
        assertTrue(z >= 999, "扫一扫入口层级未置顶（全站最高 .memask=96），当前 z-index=" + z);
        String barCss = css.split("#s-home \\.h5-bar\\{", 2)[1].split("\\}", 2)[0];
        assertTrue(barCss.contains("min-height:56px"), "顶栏须回到 56px 单行紧凑高度");
        String barRCss = css.split("#s-home \\.h5-bar-r\\{", 2)[1].split("\\}", 2)[0];
        assertTrue(barRCss.contains("flex-direction:row"), "顶栏右侧须为横向容器，店员名与扫一扫同一行");
        assertFalse(barRCss.contains("flex-direction:column"), "顶栏右侧不得再竖排双胶囊");
        String meCss = css.split("#s-home \\.h5-me\\{", 2)[1].split("\\}", 2)[0];
        assertTrue(meCss.contains("background:transparent") && meCss.contains("border:0"),
                "店员身份须去掉灰底胶囊与边框，仅保留头像+姓名");
        String fabCss = css.split("#s-home \\.h5-fab\\{", 2)[1].split("\\}", 2)[0];
        assertTrue(fabCss.contains("width:34px; height:34px") && fabCss.contains("border-radius:50%"),
                "扫一扫须收成 34px 圆形图标钮");
        assertFalse(fabCss.contains("align-self:stretch"), "扫一扫不得再与店员名等宽拉伸");
        String html = readRepo(HTML);
        int bar = html.indexOf("class=\"h5-bar\"");
        int col = html.indexOf("class=\"h5-bar-r\"");
        int me = html.indexOf("class=\"h5-me\" data-go=\"me\"");
        int fab = html.indexOf("class=\"h5-fab\" data-go=\"scanx\"");
        assertTrue(bar > 0 && col > bar && me > col && fab > me,
                "顶栏内顺序须为店员名在前、扫一扫在右");
        String fabTag = html.substring(fab, html.indexOf("</button>", fab));
        assertTrue(fabTag.contains("aria-label=\"扫一扫 顾客核销码\""), "圆形扫一扫须保留可访问名称");
        assertFalse(fabTag.contains("</span>扫一扫"), "圆形扫一扫不得再带文字标签");
        assertFalse(readRepo(JS_HOME).contains("p.storeCode ?"), "顶栏店员身份不得再拼入门店编号");
    }

    // ── D. 版本戳与静态引用可达 ───────────────────────────────────────────

    @Test
    void homePage_pinsVersionedAssetStamp() throws Exception {
        String html = readRepo(HTML);
        Matcher m = Pattern.compile("home-v5\\.css\\?v=([A-Za-z0-9]+)").matcher(html);
        assertTrue(m.find(), "home-v5.css 未带 ?v= 版本戳，WebView 会继续用缓存里的旧样式");
        assertTrue(m.group(1).matches("\\d+[A-Za-z0-9]*"), "版本戳格式异常: " + m.group(1));
        assertTrue(html.contains("page-home-v5.js?v="), "page-home-v5.js 未带版本戳");
        assertTrue(html.contains("page-brief-v5.js?v="), "page-brief-v5.js 未带版本戳");
        assertTrue(html.contains("page-home-mkt-v5.js?v="), "page-home-mkt-v5.js 未带版本戳");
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

    // ── E. 动作优先架构 / 零假值 / 真实接口 ────────────────────────────────

    @Test
    void homePage_followsV5ActionFirstArchitecture() throws Exception {
        String seg = homeSegment(stripHtmlComments(readRepo(HTML)));
        int bar = seg.indexOf("class=\"h5-bar\"");
        int tiles = seg.indexOf("class=\"h5-tiles\"");
        int tip = seg.indexOf("class=\"h5-tip\"");
        int pills = seg.indexOf("class=\"h5-pills\"");
        int stat = seg.indexOf("class=\"h5-stat\"");
        assertTrue(bar > 0 && tiles > bar && tip > tiles && pills > tip && stat > pills,
                "首页应按 顶栏 → 统一动作网格 → 提示条 → 待办速览 → 经营速览 排列（动作必须在数据之前）");
        assertTrue(seg.contains("data-go=\"order\"") && seg.contains("id=\"btnIntake\""),
                "首屏主操作必须含开单与拍照建档");
        assertTrue(seg.contains("id=\"homeViz\"") && seg.contains("id=\"vizSum\"")
                && seg.contains("id=\"vizStack\"") && seg.contains("id=\"vizLegend\""),
                "经营速览应内含订单来源渠道条并保留 page-home-viz.js 所需 id");
        // 共享层 app-split.css 对 #aiBrief 有 10+ 条 !important 深绿背景/白字规则，
        // 浅色工具台的提示条必须避开该 id，否则会被强制染成深绿块。
        assertFalse(seg.contains("id=\"aiBrief\""), "提示条不得复用 #aiBrief，会被共享层 !important 染成深绿");
    }

    @Test
    void homePage_hasNoLegacySkeletonOrHardcodedDemoValues() throws Exception {
        String seg = homeSegment(stripHtmlComments(readRepo(HTML)));
        for (String legacy : new String[]{"class=\"grp\"", "class=\"ledger", "class=\"radar\"",
                "class=\"quick", "class=\"sheet-head\"", "class=\"scan-fab\"", "class=\"vizcard\"",
                "class=\"mksec\"", "class=\"mkline\"", "class=\"h4-hero\"", "class=\"h4-pills\""}) {
            assertFalse(seg.contains(legacy), "首页仍残留旧骨架: " + legacy);
        }
        for (String fake : new String[]{"8,420", "765", "11月5日", "周四", "23:18",
                "依视路", "学生配镜套餐", "满 800 减 100", "1.60 非球面", "待我审批", "内容与到店"}) {
            assertFalse(seg.contains(fake), "首页仍残留写死的演示数据/日期: " + fake);
        }
        assertTrue(seg.contains("id=\"h5MainV\">—<"), "经营主数字初始应为空态");
        for (int i = 0; i < 4; i++) {
            assertTrue(seg.contains("id=\"h5P" + i + "\">…<"), "待办胶囊初始应为加载态");
        }
    }

    @Test
    void homeMarketingSection_bindsRealApiAndHidesOnFailure() throws Exception {
        String html = readRepo(HTML);
        assertTrue(html.contains("page-home-mkt-v5.js"), "home.html 未引入营销数据脚本");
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
    void homeV5Scripts_bindRealApisAndUseSafeDom() throws Exception {
        String homeJs = readRepo(JS_HOME);
        for (String api : new String[]{"AppApi.my()", "AppApi.boardStats()", "AppApi.todo()",
                "AppApi.inventoryOrders(", "AppApi.fissionWithdraws("}) {
            assertTrue(homeJs.contains(api), "首页 v5 脚本缺少真实接口绑定: " + api);
        }
        String homeCode = stripComments(homeJs);
        assertTrue(homeCode.contains("textContent"), "服务端文本必须用 textContent 写入");
        assertFalse(homeCode.contains("var DEMO ="), "旧的演示段隐藏机制不应复活");
        assertFalse(homeCode.contains("innerHTML"), "首页 v5 脚本不应使用 innerHTML 拼装内容");

        String briefJs = stripComments(readRepo(JS_BRIEF));
        assertTrue(briefJs.contains("/merchant/api/app/ai/briefing"), "今日提示未接真实接口");
        assertTrue(briefJs.contains("textContent"), "提示文本必须用 textContent 写入");
        assertFalse(briefJs.contains("innerHTML"), "提示脚本不应使用 innerHTML");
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

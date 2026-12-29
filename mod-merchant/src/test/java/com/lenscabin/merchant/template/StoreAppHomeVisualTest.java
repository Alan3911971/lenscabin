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
 * 店员端 App 工作台首页视觉契约回归（2026-12-29，LC-APP-HOME-V3-1229）。
 *
 * 背景：店员端 App 是静态站（生产 /www/wwwroot/lenscabin.com/storeapp/），不走 Thymeleaf，
 * 门禁 3d 只查 _app_v2/split 目录的静态引用可达性，查不到 _app_v2/_live（线上镜像）。
 * 首页此前没有 CSS 版本化契约，任何人改 _app_v2/_live/home.html 的样式都不会被任何测试拦住。
 *
 * 本轮落地：新增首页专用视觉层 _app_v2/_live/home-v3.css（作用域仅 #s-home），
 * 沿用品牌青绿阶并重做卡片质感、数字字阶、图标色相、留白节奏与可及性。
 *
 * 以下断言锁死四类契约：
 *   A. 作用域隔离：不得污染 #s-home 以外的 40+ 屏与 12 个页面；
 *   B. 令牌与对比度：所有前景/背景配对满足 WCAG AA；
 *   C. 触控目标与焦点可见；
 *   D. 版本戳与静态引用可达（WebView 缓存坑）。
 *
 * 纯静态 + 数值断言：不起 Spring、不连库。
 */
class StoreAppHomeVisualTest {

    private static final String CSS = "_app_v2/_live/home-v3.css";
    private static final String HTML = "_app_v2/_live/home.html";
    private static final String JS_HOME = "_app_v2/_live_js/page-home.js";
    private static final String JS_MKT = "_app_v2/_live_js/page-home-mkt.js";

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

    /** 剥离 HTML 注释，避免注释里对旧数据的说明文字造成假阳性。 */
    private static String stripHtmlComments(String html) {
        return html.replaceAll("(?s)<!--.*?-->", "");
    }

    /** 读取 #s-home 作用域内的自定义属性。 */
    private static String token(String css, String name) {
        Matcher m = Pattern.compile("--" + Pattern.quote(name) + "\\s*:\\s*([^;]+);").matcher(css);
        assertTrue(m.find(), "缺少令牌 --" + name);
        return m.group(1).trim().toLowerCase();
    }

    /** WCAG 相对亮度。 */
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

    /** WCAG 对比度。 */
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
                if (!sel.startsWith("#s-home")
                        && !sel.startsWith(":root")
                        && !sel.startsWith("html body #s-home")) {
                    leaking.add(sel);
                }
            }
        }
        assertTrue(leaking.isEmpty(),
                "首页视觉层出现越界选择器，会污染其它屏/页面: " + leaking);

        // 令牌必须挂在 #s-home 上，而不是全局 :root，否则会改写全站变量
        assertTrue(css.contains("#s-home{") || css.contains("#s-home {"),
                "首页令牌应挂载在 #s-home 作用域");
        assertFalse(Pattern.compile("(?m)^\\s*:root\\s*\\{").matcher(css).find(),
                "首页令牌不得写入全局 :root");
    }

    @Test
    void homeVisualLayer_doesNotTouchSharedStylesheets() throws Exception {
        // 共享层是 12 个页面共用的，改动会波及全站；首页视觉必须独立成文件
        String html = readRepo(HTML);
        assertTrue(html.contains("home-v3.css"),
                "home.html 未引入 home-v3.css");
        assertTrue(html.contains("app-split.css"),
                "home.html 丢失 app-split.css 引用");
        assertTrue(html.contains("skin-ybg.css"),
                "home.html 丢失 skin-ybg.css 引用");

        // home-v3.css 必须是最后加载的，才能覆盖前两层
        int a = html.indexOf("app-split.css");
        int b = html.indexOf("skin-ybg.css");
        int c = html.indexOf("home-v3.css");
        assertTrue(a > 0 && b > a && c > b,
                "home-v3.css 必须最后加载才能覆盖共享层，实际顺序异常");
    }

    // ── B. 令牌与对比度（WCAG AA） ───────────────────────────────────────

    @Test
    void homeVisualTokens_satisfyWcagAaContrast() throws Exception {
        String css = readRepo(CSS);

        String ink = token(css, "h3-ink");
        String ink2 = token(css, "h3-ink-2");
        String ink3 = token(css, "h3-ink-3");
        String brand = token(css, "h3-brand");
        String brandDeep = token(css, "h3-brand-deep");
        String amber = token(css, "h3-amber");
        String danger = token(css, "h3-danger");
        String blue = token(css, "h3-blue");
        String card = token(css, "h3-card");
        String amberSoft = token(css, "h3-amber-soft");
        String dangerSoft = token(css, "h3-danger-soft");
        String blueSoft = token(css, "h3-blue-soft");
        String mintSoft = token(css, "h3-mint-soft");

        // 正文与小字：≥ 4.5:1
        assertTrue(contrast(ink, card) >= 4.5, "正文 ink 对比度不足: " + contrast(ink, card));
        assertTrue(contrast(ink2, card) >= 4.5, "次级 ink-2 对比度不足: " + contrast(ink2, card));
        assertTrue(contrast(brand, card) >= 4.5, "品牌色 on 白卡对比度不足: " + contrast(brand, card));
        assertTrue(contrast(brandDeep, card) >= 4.5, "品牌深色 on 白卡对比度不足");
        assertTrue(contrast(amber, amberSoft) >= 4.5, "琥珀 on 琥珀底对比度不足: " + contrast(amber, amberSoft));
        assertTrue(contrast(amber, card) >= 4.5, "琥珀 on 白卡对比度不足: " + contrast(amber, card));
        assertTrue(contrast(danger, dangerSoft) >= 4.5, "红 on 红底对比度不足: " + contrast(danger, dangerSoft));
        assertTrue(contrast(danger, card) >= 4.5, "红 on 白卡对比度不足");
        assertTrue(contrast(blue, blueSoft) >= 4.5, "蓝 on 蓝底对比度不足: " + contrast(blue, blueSoft));
        assertTrue(contrast(blue, card) >= 4.5, "蓝 on 白卡对比度不足: " + contrast(blue, card));
        assertTrue(contrast(brandDeep, mintSoft) >= 4.5, "薄荷徽章对比度不足: " + contrast(brandDeep, mintSoft));

        // 装饰/次要标签（非正文小字）：≥ 3:1
        assertTrue(contrast(ink3, card) >= 3.0, "三级灰 on 白卡对比度不足: " + contrast(ink3, card));

        // 深色焦点卡上的白字与链接色
        assertTrue(contrast("#ffffff", brandDeep) >= 4.5, "简报白字 on 深青对比度不足");
        assertTrue(contrast("#8fe6d2", brandDeep) >= 4.5, "简报链接色 on 深青对比度不足");
    }

    @Test
    void homeVisualLayer_keepsBodyTextOnReadableTokens() throws Exception {
        String css = stripComments(readRepo(CSS));

        // 小号正文（说明文字、次级描述）不得用三级灰 —— 它只有 3.64:1。
        // LC-APP-HOME-IA-1229：旧 .mkline 演示行已删除，改为 .mkrow（真实活动行），
        // 断言随结构一起迁移，不能继续钉死已不存在的类名。
        String mktSmall = css.split("#s-home \\.mkrow \\.tx small\\{")[1].split("\\}")[0];
        assertFalse(mktSmall.contains("var(--h3-ink-3)"),
                "营销行说明文字用三级灰，小字需 ≥4.5:1");
        assertTrue(mktSmall.contains("var(--h3-ink-2)"),
                "营销行说明文字未升到 ink-2");

        assertFalse(css.contains(".entry .tx small{ font-size:10.8px !important; color:var(--h3-ink-3)"),
                "待办说明文字用三级灰，小字需 ≥4.5:1");
        assertTrue(css.contains(".entry .tx small{ font-size:10.8px !important; color:var(--h3-ink-2)"),
                "待办说明文字未升到 ink-2");
    }

    // ── C. 触控目标与焦点可见 ─────────────────────────────────────────────

    @Test
    void homeVisualLayer_meetsTouchTargetAndFocusVisibility() throws Exception {
        String css = readRepo(CSS);

        // 常用/营销宫格：可点区 ≥ 44px 高
        assertTrue(css.contains("min-height:64px"), "常用宫格按钮触控区未达标（需 ≥44px）");
        // 扫一扫悬浮球
        assertTrue(css.contains("width:52px !important; height:52px"), "扫一扫悬浮球触控区未达标");
        // 分组标题右侧动作
        assertTrue(css.contains("min-height:32px"), "分组标题动作触控区未设置");
        // 焦点可见
        assertTrue(css.contains(":focus-visible"), "缺少 :focus-visible 焦点样式");
        assertTrue(css.contains("outline:2px solid var(--h3-brand)"), "焦点描边不符合设计令牌");
        // 动效降级
        assertTrue(css.contains("prefers-reduced-motion"), "缺少 prefers-reduced-motion 降级");
    }

    // ── D. 版本戳与静态引用可达 ───────────────────────────────────────────

    @Test
    void homePage_pinsVersionedAssetStamp() throws Exception {
        String html = readRepo(HTML);
        Matcher m = Pattern.compile("home-v3\\.css\\?v=([A-Za-z0-9]+)").matcher(html);
        assertTrue(m.find(), "home-v3.css 未带 ?v= 版本戳，WebView 会继续用缓存里的旧样式");
        assertTrue(m.group(1).matches("\\d+[A-Za-z0-9]*"),
                "版本戳格式异常: " + m.group(1));
    }

    @Test
    void homePage_allLocalStylesheetsExist() throws Exception {
        String html = readRepo(HTML);
        Matcher m = Pattern.compile("(?:href|src)=\"([^\"]+\\.(?:css|js)(?:\\?[^\"]*)?)\"")
                .matcher(html);
        int checked = 0;
        while (m.find()) {
            String raw = m.group(1);
            String ref = raw.split("[?#]")[0];
            if (ref.startsWith("http://") || ref.startsWith("https://") || ref.startsWith("//")) continue;
            // 生产静态层的 css/js 都在 storeapp 根目录：本地 _live/ 放 css+html，
            // js 在 _live_js/（与线上一一对应，见 LC-APP-HOME-IA-1229 补齐的 27 个文件）。
            Path p = Paths.get("_app_v2/_live").resolve(ref).normalize();
            if (!Files.isRegularFile(p)) {
                p = Paths.get("_app_v2/_live_js").resolve(ref).normalize();
            }
            assertTrue(Files.isRegularFile(p), "home.html 引用的静态文件不存在: " + raw);
            checked++;
        }
        assertTrue(checked >= 3, "home.html 静态引用数量异常: " + checked);
    }

    // ── E. 信息架构（LC-APP-HOME-IA-1229） ─────────────────────────────────

    @Test
    void homePage_followsThreeStageInformationArchitecture() throws Exception {
        String html = stripHtmlComments(readRepo(HTML));
        int home = html.indexOf("id=\"s-home\"");
        int next = html.indexOf("id=\"s-tryon\"");
        assertTrue(home > 0 && next > home, "未定位到 s-home 屏");
        String seg = html.substring(home, next);

        int todo = seg.indexOf("<b>今日必办</b>");
        int biz = seg.indexOf("<b>经营概览</b>");
        int mkt = seg.indexOf("<b>营销活动</b>");
        int quick = seg.indexOf("<b>快捷动作</b>");
        assertTrue(todo > 0 && biz > 0 && mkt > 0 && quick > 0,
                "首页应含四段：今日必办 / 经营概览 / 营销活动 / 快捷动作");

        // 顺序：必办 → 经营概览 → 营销 → 快捷动作（营销是策略，快捷动作是日常，放在最后）
        assertTrue(todo < biz, "今日必办应在经营概览之前");
        assertTrue(biz < mkt, "经营概览应在营销活动之前");
        assertTrue(mkt < quick, "营销活动应在快捷动作之前");

        // 「订单从哪来」并入经营概览卡，不再是独立分组标题
        assertFalse(seg.contains("<b>订单从哪来</b>"), "订单来源应并入经营概览卡，不应再是独立分组");
        assertTrue(seg.contains("id=\"homeViz\"") && seg.contains("class=\"viz-hd\""),
                "经营概览卡应内含订单来源小标题");
        // 计数徽标 id 必须保留（page-home-viz.js 按 id 写入）
        assertTrue(seg.contains("id=\"vizSum\""), "缺 vizSum，渠道计数无法回填");
    }

    @Test
    void homePage_hasNoHardcodedDemoMarketingData() throws Exception {
        String html = stripHtmlComments(readRepo(HTML));

        // 写死的演示营销数据（原 4 行）必须彻底消失
        for (String fake : new String[]{"依视路", "学生配镜套餐", "满 800 减 100", "1.60 非球面"}) {
            assertFalse(html.contains(fake), "首页仍残留写死的演示营销数据: " + fake);
        }
        // 旧演示段（无接口）整段删除
        assertFalse(html.contains("待我审批"), "「待我审批」无接口，应整段删除而不是摆假数据");
        assertFalse(html.contains("内容与到店"), "「内容与到店」无接口，应整段删除而不是摆假数据");
        assertFalse(html.contains("class=\"quick q5\""), "营销宫格（指向未接入屏）应删除");
        assertFalse(html.contains("class=\"mkline\""), "旧 .mkline 演示行容器应删除");
    }

    @Test
    void homeMarketingSection_bindsRealApiAndHidesOnFailure() throws Exception {
        String html = readRepo(HTML);
        assertTrue(html.contains("page-home-mkt.js"), "home.html 未引入营销数据脚本");
        assertTrue(html.contains("id=\"mkGrp\"") && html.contains("id=\"mkSec\""),
                "缺营销段容器");
        assertTrue(html.contains("id=\"mkGrp\" style=\"display:none\""),
                "营销段初始应隐藏，只有拿到真实数据才显示");

        String js = readRepo(JS_MKT);
        assertTrue(js.contains("marketingActivities"), "营销段未接真实接口");
        // 接口失败/无权限 → 整段不渲染，绝不显示假内容
        assertTrue(js.contains("if (!r || !r.success) return;"),
                "接口失败时必须直接返回（整段不渲染）");
        assertTrue(js.contains("catch(function ()"),
                "接口异常必须被吞掉且不渲染");
        // 无活动时的诚实空态
        assertTrue(js.contains("本店还没有营销活动"), "缺真实空态文案");
        // 剥离注释后再判：脚本头部注释会写「原演示数据（依视路 ¥169 …）」用于说明来历，
        // 那是说明文字不是数据，不能算残留。
        String jsCode = stripComments(js);
        assertFalse(jsCode.contains("依视路") || jsCode.contains("169"),
                "营销脚本里不得再出现写死的演示数据");
    }

    @Test
    void homePage_doesNotRelyOnDisplayImportantHidingMechanism() throws Exception {
        // 回归防护：page-home.js 原靠「按分组标题文字命中 + 内联 display:none」隐藏演示段。
        // 样式表的 display:!important 会盖掉内联样式，导致该段假数据漏出（上一轮真实事故）。
        // 现已改为「营销段由 JS 动态渲染、其余演示段从 HTML 删除」，故首页视觉层不得再对
        // 区块容器写 display:!important。
        // ★ 必须先剥注释：注释里会写「不写 display:!important」这类说明文字，
        //   而且注释里带 } 会让按 "}" 截取的朴素写法提前截断、误判为「块内有 display」。
        String css = stripComments(readRepo(CSS));
        String quickBlock = css.split("#s-home \\.quick\\{")[1].split("\\}")[0];
        assertFalse(quickBlock.contains("display:"),
                ".quick 不得写 display:!important —— 会盖掉 JS 的内联 display:none");
        String ledgerBlock = css.split("#s-home \\.ledger\\.kpi4\\{")[1].split("\\}")[0];
        assertFalse(ledgerBlock.contains("display:"),
                ".ledger.kpi4 不得写 display:!important —— 同上");

        // 旧隐藏机制已退役，源码里不得再有 DEMO 名单
        String homeJs = readRepo(JS_HOME);
        assertFalse(homeJs.contains("var DEMO ="),
                "旧的「按标题文字隐藏演示段」机制已退役，不应复活（它依赖标题一个字都不能改）");
        // 分组标题改名后，口径标记仍要能找到
        assertTrue(homeJs.contains("经营概览") && homeJs.contains("经营雷达"),
                "radarEm 应同时认新旧标题，避免改标题后静默失效");
    }

    @Test
    void homeTodoSection_insertedAfterQuickGridNotAtPageEnd() throws Exception {
        String js = readRepo(JS_HOME);
        // 营销段改为动态渲染后，已无「隐藏节点」可当锚点；
        // 若仍按旧锚点插入，今日待办会被甩到页面最末（营销段之后）。
        assertTrue(js.contains(".quick.q6"),
                "今日待办应插在「快捷动作」宫格之后，不能依赖已不存在的隐藏节点");
        assertTrue(js.contains("scroll.insertBefore(node, anchor)"),
                "insertTodo 的插入逻辑被移除，待办将无处安放");
    }
}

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
 * 店员端 App 底部中间 AI 按钮入口屏（#s-aipick）v6「极简对话优先」契约回归
 * （2026-12-30，LC-APP-AIPICK-V6-1230）。
 *
 * v5 的问题（用户反馈）：布局顺序乱、功能组织不清、视觉风格不对、开单不好用。
 * v6 只留一个主角——对话：首屏 = 一句话输入（拍照开单与发送都在框内）+ 4 个轻量快捷语，
 * 其余全部退成一行「当前岗位」入口，12 个 Agent 收进底部抽屉按真实能力分组。
 *
 * ★ 智能开单不设任何前置步骤：拍照或一句话直接出草稿，镜架由 AI 从照片/口述里读。
 *   只有「AI 试戴选好框 → 点智能开单」这条路径会把试戴镜框作为可选上下文带进来。
 *
 * 纯静态 + 数值断言：不起 Spring、不连库。
 */
class StoreAppAiPickVisualTest {

    private static final String CSS = "_app_v2/_live/ai-v6.css";
    private static final String HOME_CSS = "_app_v2/_live/home-v5.css";
    private static final String HTML = "_app_v2/_live/ai.html";
    private static final String JS_AI = "_app_v2/_live_js/page-ai.js";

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

    private static String aipickSegment(String html) {
        int a = html.indexOf("id=\"s-aipick\"");
        int b = html.indexOf("id=\"s-chat\"");
        assertTrue(a > 0 && b > a, "未定位到 s-aipick 屏");
        return html.substring(a, b);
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

    // ── A. 作用域与加载顺序 ──────────────────────────────────────────────

    @Test
    void aiVisualLayer_isScopedToAipickScreenOnly() throws Exception {
        String css = stripComments(readRepo(CSS));
        List<String> leaking = new ArrayList<>();
        Matcher m = Pattern.compile("([^{}]+)\\{").matcher(css);
        while (m.find()) {
            String selectorBlock = m.group(1).trim();
            if (selectorBlock.isEmpty() || selectorBlock.startsWith("@")) continue;
            for (String part : selectorBlock.split(",")) {
                String sel = part.trim();
                if (sel.isEmpty()) continue;
                /* 会话页顶部「试戴带过来的镜架」条同样限定在 #s-chat 内，与入口页共用本视觉层 */
                boolean chatFrameBar = sel.startsWith("#s-chat .ai6-chat-frame");
                if (!sel.startsWith("#s-aipick") && !chatFrameBar) leaking.add(sel);
            }
        }
        assertTrue(leaking.isEmpty(), "AI 入口页视觉层出现越界选择器: " + leaking);
        assertTrue(css.contains("#s-aipick{"), "令牌应挂载在 #s-aipick 作用域");
        assertFalse(Pattern.compile("(?m)^\\s*:root\\s*\\{").matcher(css).find(), "令牌不得写入全局 :root");
    }

    @Test
    void aiVisualLayer_loadsLastAfterSharedStylesheets() throws Exception {
        String html = readRepo(HTML);
        assertTrue(html.contains("ai-v6.css"), "ai.html 未引入 ai-v6.css");
        assertTrue(html.contains("app-split.css"), "ai.html 丢失 app-split.css");
        assertTrue(html.contains("skin-ybg.css"), "ai.html 丢失 skin-ybg.css");
        int a = html.indexOf("app-split.css");
        int b = html.indexOf("skin-ybg.css");
        int c = html.indexOf("ai-v6.css");
        assertTrue(a > 0 && b > a && c > b, "ai-v6.css 必须最后加载才能覆盖共享层 !important 规则");
        assertFalse(html.contains("ai-v5.css"), "不应再引用已废弃的 v5 视觉层");
    }

    @Test
    void aiVisualLayer_sharesHomeV5DesignLanguage() throws Exception {
        String ai = readRepo(CSS);
        String home = readRepo(HOME_CSS);
        for (String t : new String[]{"brand", "brand-deep", "brand-soft", "ink", "ink-2",
                "canvas", "card", "line", "r-lg"}) {
            assertEquals(token(home, "h5-" + t), token(ai, "ai6-" + t),
                    "AI 入口页与工作台首页应共用同一套设计令牌: " + t);
        }
    }

    // ── B. 令牌对比度（WCAG AA） ─────────────────────────────────────────

    @Test
    void aiVisualTokens_satisfyWcagAaContrast() throws Exception {
        String css = readRepo(CSS);
        String ink = token(css, "ai6-ink");
        String ink2 = token(css, "ai6-ink-2");
        String ink3 = token(css, "ai6-ink-3");
        String brand = token(css, "ai6-brand");
        String brandDeep = token(css, "ai6-brand-deep");
        String brandSoft = token(css, "ai6-brand-soft");
        String card = token(css, "ai6-card");
        String canvas = token(css, "ai6-canvas");
        String blue = token(css, "ai6-blue");
        String blueSoft = token(css, "ai6-blue-soft");
        String amber = token(css, "ai6-amber");
        String amberSoft = token(css, "ai6-amber-soft");

        String[][] pairs = {
                {ink, card}, {ink2, card}, {ink3, card},
                {ink, canvas}, {ink2, canvas}, {ink3, canvas},
                {"#ffffff", brand}, {brandDeep, brandSoft},
                {brandDeep, card}, {blue, blueSoft}, {amber, amberSoft}
        };
        for (String[] p : pairs) {
            assertTrue(contrast(p[0], p[1]) >= 4.5,
                    "对比度不足 AA 4.5: " + p[0] + " on " + p[1] + " = " + contrast(p[0], p[1]));
        }
    }

    @Test
    void aiTouchTargets_andFocusVisible() throws Exception {
        String css = stripComments(readRepo(CSS));
        for (String sel : new String[]{"#s-aipick .ai6-send", "#s-aipick .ai6-tool",
                "#s-aipick .ai6-chip", "#s-aipick .ai6-entry", "#s-aipick .ai6-row"}) {
            Matcher m = Pattern.compile(Pattern.quote(sel) + "\\s*\\{([^}]*)\\}").matcher(css);
            assertTrue(m.find(), "缺少可及性规则: " + sel);
            String body = m.group(1);
            assertTrue(body.contains("min-height:44px") || body.contains("height:44px")
                    || body.contains("min-height:56px"),
                    "触控目标小于 44px: " + sel);
        }
        assertTrue(css.contains("#s-aipick :focus-visible"), "缺少键盘焦点可见样式");
        assertTrue(css.contains("prefers-reduced-motion"), "缺少减弱动效适配");
    }

    // ── C. 版本戳与静态引用 ──────────────────────────────────────────────

    @Test
    void aiVersionStamp_andStaticRefs_reachable() throws Exception {
        String html = readRepo(HTML);
        assertTrue(html.contains("ai-v6.css?v="), "ai-v6.css 必须带版本戳防 WebView 缓存");
        assertTrue(html.contains("page-ai.js?v="), "page-ai.js 必须带版本戳");
        assertTrue(Files.isRegularFile(Paths.get(System.getProperty("user.dir"), CSS))
                || Files.isRegularFile(Paths.get("Y:/", CSS)), "ai-v6.css 本地不存在");
    }

    // ── D. 信息架构、旧骨架清零、能力口径真实 ────────────────────────────

    @Test
    void aipickStructure_isConversationFirst() throws Exception {
        String seg = stripHtmlComments(aipickSegment(readRepo(HTML)));
        int hero = seg.indexOf("class=\"ai6-hero\"");
        int entries = seg.indexOf("class=\"ai6-entries\"");
        int cap = seg.indexOf("id=\"ai6Cap\"");
        assertTrue(hero > 0 && entries > hero && cap > entries,
                "信息架构顺序必须为：对话输入 → 换岗位入口 → 能力口径");
        assertTrue(seg.contains("id=\"ai6Ask\"") && seg.contains("id=\"ai6Send\""), "缺真实输入与发送控件");
        assertTrue(seg.contains("id=\"ai6Cam\""), "缺拍照开单主入口");
        assertTrue(seg.contains("id=\"ai6Cap\""), "缺由 JS 实时计算的能力口径容器");
        assertTrue(seg.contains("id=\"ai6PostBtn\"") && seg.contains("id=\"ai6PostSheet\""),
                "换岗位入口与抽屉必须成对存在");
    }

    @Test
    void aipickDropsLegacySkeletonAndPollution() throws Exception {
        String seg = stripHtmlComments(aipickSegment(readRepo(HTML)));
        for (String legacy : new String[]{"class=\"ask\"", "class=\"agrid\"", "class=\"ag ",
                "class=\"grp\"", "class=\"st\"", "class=\"badge seal\"", "ai5-"}) {
            assertFalse(seg.contains(legacy), "仍残留旧骨架或共享层污染点: " + legacy);
        }
        for (String fake : new String[]{"可对话 7", "可查询 4", "需授权 1", "先选一个 Agent"}) {
            assertFalse(seg.contains(fake), "仍残留写死口径或假拦截提示: " + fake);
        }
    }

    @Test
    void aipickKeepsAllTwelveAgents() throws Exception {
        String seg = stripHtmlComments(aipickSegment(readRepo(HTML)));
        Matcher m = Pattern.compile("data-agent=\"([A-Z]+)\"").matcher(seg);
        List<String> agents = new ArrayList<>();
        while (m.find()) agents.add(m.group(1));
        assertEquals(12, agents.size(), "全部 12 个 Agent 必须保留且可达");
        String[] expected = {"ORDER", "CHIEF", "CONCIERGE", "MARKETING", "OPERATIONS",
                "GOODS", "DATA", "SERVICE", "CONTENT", "GEO", "WECHAT", "TECH"};
        for (String code : expected) {
            assertTrue(agents.contains(code), "缺少 Agent: " + code);
        }
        assertEquals(12, agents.stream().distinct().count(), "Agent 编码不得重复");
    }

    @Test
    void aipickShortcuts_haveRealRoutesPromptsAndKindBadges() throws Exception {
        String seg = stripHtmlComments(aipickSegment(readRepo(HTML)));
        Matcher m = Pattern.compile("class=\"ai6-chip\"[^>]*").matcher(seg);
        int n = 0;
        while (m.find()) {
            String tag = m.group();
            assertTrue(tag.contains("data-route=\"") && tag.contains("data-prompt=\""),
                    "快捷语必须带真实路由与短语: " + tag);
            n++;
        }
        assertEquals(4, n, "首屏应有 4 个可执行快捷语");
        assertEquals(12, seg.split("class=\"ai6-kind\"", -1).length - 1,
                "12 个 Agent 均应留有能力标签容器");
    }

    /** ★ 智能开单不得有任何前置步骤：入口页不出现选镜架区块。 */
    @Test
    void orderFlow_hasNoMandatoryFramePickingStep() throws Exception {
        String seg = stripHtmlComments(aipickSegment(readRepo(HTML)));
        for (String banned : new String[]{"ai6FrameSheet", "ai6FrameList", "ai6FrameBtn",
                "先选镜架", "开单第 1 步"}) {
            assertFalse(seg.contains(banned), "智能开单不应强制选镜架，仍残留: " + banned);
        }
        String js = readRepo(JS_AI);
        assertFalse(js.contains("先选一款镜架"), "拍照开单仍被选镜架拦截");
        assertFalse(js.contains("S.pendingCam"), "仍残留选镜架后再开拍的流程状态");
        assertTrue(js.contains("goChat('', 'ORDER');\n        pickFile('cam');"),
                "拍照开单应直接进会话并开相机，无前置步骤");
    }

    // ── E. 绑定逻辑 ──────────────────────────────────────────────────────

    @Test
    void wirePick_computesCapabilityFromCatalogAndRoutesShortcuts() throws Exception {
        String js = readRepo(JS_AI);
        assertTrue(js.contains("Object.keys(APP_AGENTS)"), "能力口径未从 APP_AGENTS 实时计算");
        assertTrue(js.contains("chatN") && js.contains("readonlyN"), "未区分可对话与只读能力");
        assertTrue(js.contains("routeByText"), "输入框缺关键词路由");
        assertTrue(js.contains("querySelectorAll('.ai6-chip[data-route]')"), "快捷语未绑定新 DOM");
        assertTrue(js.contains("querySelectorAll('[data-agent]')"), "Agent 行未绑定新 DOM");
        assertFalse(js.contains("querySelectorAll('.ag[data-agent]')"), "仍绑定旧 .ag 骨架");
        assertFalse(js.contains("querySelectorAll('.ask .chips span')"), "仍绑定旧 .ask 快捷语");
        assertTrue(js.contains("S.pendingMsg"), "入口屏带过去的话必须有可靠直投链路");
        assertTrue(js.contains("goChat") && js.contains("goReadonly"), "能力分流链路被破坏");
        assertFalse(js.contains("先选一个 Agent"), "仍存在旧假拦截提示");
    }

    /** 试戴镜框是可选上下文：从 sessionStorage 读，且可在会话页取消。 */
    @Test
    void tryonFrame_isOptionalContextOnly() throws Exception {
        String js = readRepo(JS_AI);
        assertTrue(js.contains("lc_tryon_order_frame"), "未读取试戴带过来的镜框上下文");
        assertTrue(js.contains("readTryonFrame()"), "启动时未调用试戴上下文读取");
        assertTrue(js.contains("ai6ChatFrameClear"), "会话页缺少「不用这款」取消入口");
        assertTrue(js.contains("S.selectedFrame = null"), "取消后未清空已选镜架");
    }
}

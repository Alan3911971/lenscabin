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

        // 小号正文（说明文字、次级描述）不得用三级灰 —— 它只有 3.64:1
        assertFalse(css.contains(".mkline .tt small{ font-size:10.5px !important; color:var(--h3-ink-3)"),
                "营销行说明文字用三级灰，小字需 ≥4.5:1");
        assertFalse(css.contains(".entry .tx small{ font-size:10.8px !important; color:var(--h3-ink-3)"),
                "待办说明文字用三级灰，小字需 ≥4.5:1");

        assertTrue(css.contains(".mkline .tt small{ font-size:10.5px !important; color:var(--h3-ink-2)"),
                "营销行说明文字未升到 ink-2");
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
        Matcher m = Pattern.compile("href=\"([^\"]+\\.(?:css|js)(?:\\?[^\"]*)?)\"").matcher(html);
        int checked = 0;
        while (m.find()) {
            String raw = m.group(1);
            String ref = raw.split("[?#]")[0];
            if (ref.startsWith("http://") || ref.startsWith("https://") || ref.startsWith("//")) continue;
            Path p = Paths.get("_app_v2/_live").resolve(ref).normalize();
            assertTrue(Files.isRegularFile(p), "home.html 引用的静态文件不存在: " + raw);
            checked++;
        }
        assertTrue(checked >= 3, "home.html 静态引用数量异常: " + checked);
    }
}

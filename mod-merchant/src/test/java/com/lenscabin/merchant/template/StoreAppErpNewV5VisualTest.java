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
 * 店员端 App 手动建单页 v5 浅色工具台与入库流程契约回归（2027-01-01，LC-APP-ERPNEW-V5-0101）。
 *
 * 纯静态断言：不起 Spring、不连库。锁定五类契约：
 *   A. 作用域仅 #s-erpnew，不污染同文件内 #s-goods / #s-erp 等其它屏；
 *   B. 入库/出库/盘点三页签共用 v5 皮肤，JS 契约 ID 与 data-* 全部保留；
 *   C. WCAG AA 对比度与触控目标；
 *   D. 版本戳与静态引用可达、服务端 message 原文回显规则不动；
 *   E. 入库流程文案与后端真链路一致（建单 → 进销存确认上架，无「在电脑端」过时口径）。
 */
class StoreAppErpNewV5VisualTest {

    private static final String HTML = "_app_v2/_live/goods.html";
    private static final String CSS = "_app_v2/_live/erpnew-v5.css";
    private static final String NEW_JS = "_app_v2/_live_js/page-erpnew.js";
    private static final String ERP_JS = "_app_v2/_live_js/page-erp.js";
    private static final String CORE_JS = "_app_v2/_live_js/app-core.js";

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
        return (Math.max(l1, l2) + 0.05) / (Math.min(l1, l2) + 0.05);
    }

    @Test
    void erpnewVisualLayer_isScopedToErpnewScreenOnly() throws Exception {
        String css = stripComments(readRepo(CSS));
        List<String> leaking = new ArrayList<>();
        Matcher m = Pattern.compile("([^{}]+)\\{").matcher(css);
        while (m.find()) {
            String sel = m.group(1).trim();
            if (sel.isEmpty() || sel.startsWith("@")) continue;
            for (String part : sel.split(",")) {
                String s = part.trim();
                if (s.isEmpty()) continue;
                if (!s.contains("#s-erpnew")) leaking.add(s);
            }
        }
        assertTrue(leaking.isEmpty(), "建单页视觉层出现越界选择器: " + leaking);
        assertFalse(Pattern.compile("(?m)^\\s*:root\\s*\\{").matcher(css).find(), "令牌不得写入全局 :root");
    }

    @Test
    void erpnewPage_loadsAfterSharedAndGoodsSkin() throws Exception {
        String html = readRepo(HTML);
        int a = html.indexOf("app-split.css");
        int b = html.indexOf("skin-ybg.css");
        int c = html.indexOf("goods-v5.css");
        int d = html.indexOf("erpnew-v5.css");
        assertTrue(a > 0 && b > a && c > b && d > c,
                "erpnew-v5.css 必须在共享层与商品层之后加载，才能覆盖 !important 补丁");
        assertTrue(html.contains("id=\"tabbar\""), "底部导航不得改动");
    }

    @Test
    void erpnewVisualTokens_satisfyWcagAaContrast() throws Exception {
        String css = readRepo(CSS);
        String ink = token(css, "e5-ink");
        String ink2 = token(css, "e5-ink-2");
        String brand = token(css, "e5-brand");
        String brandDeep = token(css, "e5-brand-deep");
        String brandSoft = token(css, "e5-brand-soft");
        String amber = token(css, "e5-amber");
        String amberSoft = token(css, "e5-amber-soft");
        String card = token(css, "e5-card");
        assertTrue(contrast(ink, card) >= 4.5, "正文 ink 对比度不足");
        assertTrue(contrast(ink2, card) >= 4.5, "次级 ink-2 对比度不足");
        assertTrue(contrast(brandDeep, brandSoft) >= 4.5, "品牌徽章对比度不足");
        assertTrue(contrast("#ffffff", brand) >= 4.5, "主按钮/选中页签白字 on 品牌底对比度不足");
        assertTrue(contrast(amber, amberSoft) >= 4.5, "重复行警示对比度不足");
    }

    @Test
    void erpnewPage_preservesJsContractsAndRealApis() throws Exception {
        String html = readRepo(HTML);
        for (String id : new String[]{"s-erpnew", "newTitle", "newAi", "newTab", "newBody", "newNote"}) {
            assertTrue(html.contains("id=\"" + id + "\""), "丢失 JS 契约 ID: " + id);
        }
        assertEquals(3, html.substring(html.indexOf("id=\"newTab\""), html.indexOf("id=\"newBody\""))
                .split("data-newdoc=", -1).length - 1, "建单页签须为入库/出库/盘点三页签");
        String js = readRepo(NEW_JS);
        for (String hook : new String[]{"data-newdoc", "data-newact", "data-nf", "data-nq", "data-np",
                "data-ndel", "AppErpDoc.submit", "msgOf(r,", "S.result = { ok: false, text: text }"}) {
            assertTrue(js.contains(hook), "建单脚本丢失交互契约: " + hook);
        }
        String core = readRepo(CORE_JS);
        assertTrue(core.contains("/merchant/api/app/inventory/inbound"), "入库创建未走真接口");
        assertTrue(core.contains("/merchant/api/app/inventory/inbound/${id}/confirm"), "确认上架未走真接口");
        assertTrue(js.contains("AppApi.createInbound(body)"), "AppErpDoc.submit 未分派入库真接口");
    }

    @Test
    void erpnewPage_pinsVersionedAssetStampAndFilesExist() throws Exception {
        String html = readRepo(HTML);
        Matcher m = Pattern.compile("erpnew-v5\\.css\\?v=([A-Za-z0-9]+)").matcher(html);
        assertTrue(m.find(), "erpnew-v5.css 未带 ?v= 版本戳，WebView 会用缓存旧样式");
        String stamp = m.group(1);
        assertTrue(stamp.matches("\\d+[A-Za-z0-9]*"), "版本戳格式异常: " + stamp);
        assertTrue(html.contains("page-erpnew.js?v=" + stamp), "page-erpnew.js 版本戳未同步");
        assertTrue(html.contains("page-erp.js?v=" + stamp), "page-erp.js 版本戳未同步");
        Matcher refs = Pattern.compile("(?:href|src)=\"([^\"]+\\.(?:css|js)(?:\\?[^\"]*)?)\"").matcher(html);
        int checked = 0;
        while (refs.find()) {
            String ref = refs.group(1).split("[?#]")[0];
            Path p = Paths.get("_app_v2/_live").resolve(ref).normalize();
            if (!Files.isRegularFile(p)) p = Paths.get("_app_v2/_live_js").resolve(ref).normalize();
            assertTrue(Files.isRegularFile(p), "goods.html 引用的静态文件不存在: " + ref);
            checked++;
        }
        assertTrue(checked >= 6, "goods.html 静态引用数量异常: " + checked);
    }

    @Test
    void erpnewPage_usesUnifiedV5ToolbenchLayout() throws Exception {
        String css = stripComments(readRepo(CSS));
        assertTrue(css.contains("#s-erpnew .topbar{") && css.contains("min-height:56px"),
                "顶栏未回到 56px 单行白卡");
        assertTrue(css.contains("#s-erpnew .segbar{") && css.contains("repeat(3,minmax(0,1fr))"),
                "三页签未采用整块白卡三等分");
        assertTrue(css.contains("#s-erpnew [data-nf],") && css.contains("height:40px !important"),
                "表单输入未统一为 40px 高");
        assertTrue(css.contains("#s-erpnew [data-newact=\"submit\"]{") && css.contains("height:46px !important"),
                "主提交按钮未强化为 46px 满宽品牌实底");
        assertTrue(css.contains("#s-erpnew .grp::before{ display:none !important; }"),
                "共享 .grp 竖条未清除");
        assertFalse(css.contains("#s-goods"), "建单页皮肤不得命中商品页选择器");
    }

    @Test
    void erpnewFlow_usesStaffLanguageAndAppSideConfirm() throws Exception {
        String newJs = readRepo(NEW_JS);
        String erpJs = readRepo(ERP_JS);
        assertTrue(newJs.contains("提交后到「进销存 → 待确认入库」点「确认上架」，库存才会增加"),
                "入库下一步说明未指向 App 内确认上架");
        assertTrue(newJs.contains("function patchNote()") && newJs.contains("patchNote();"),
                "下一步说明未按当前页签动态更新");
        assertFalse(newJs.contains("确认上架在电脑端"), "仍残留「确认上架在电脑端」过时文案");
        int noteAt = newJs.indexOf("function patchNote()");
        int noteEnd = newJs.indexOf("/* ---------- 渲染小件", noteAt);
        assertTrue(noteAt > 0 && noteEnd > noteAt, "找不到 patchNote 店员可见说明段");
        String note = newJs.substring(noteAt, noteEnd);
        assertFalse(note.contains("GET /merchant/api/app/products"), "店员可见说明不得暴露接口路径与技术术语");
        assertFalse(note.contains("PENDING"), "店员可见说明不得暴露状态码");
        assertTrue(erpJs.contains("确认上架") && erpJs.contains("AppApi.confirmInbound(id)"),
                "进销存列表缺少确认上架落地动作");
        assertFalse(erpJs.contains("入库单在电脑端 ERP 建"), "进销存空态仍指向电脑端建单");
        assertFalse(erpJs.contains("App 只读，不提供写按钮"), "进销存仍残留只读过时文案");
    }
}

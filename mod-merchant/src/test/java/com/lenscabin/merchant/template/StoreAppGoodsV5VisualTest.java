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
 * 店员端 App「商品」页 v5 浅色工具台契约回归（2027-01-01，LC-APP-GOODS-V5-0101）。
 *
 * 纯静态断言：不起 Spring、不连库。锁定五类契约：
 *   A. 作用域仅 #s-goods，不污染同文件内 #s-scan / #s-erp 等其它屏；
 *   B. 所有 JS 契约 ID 与 data-* 属性保留，真实接口与上架/下架口径不动；
 *   C. WCAG AA 对比度与触控目标；
 *   D. 版本戳与静态引用可达；
 *   E. 顶栏 / 概览 / 搜索 / 品类 / 清单 / 折叠说明的视觉结构。
 */
class StoreAppGoodsV5VisualTest {

    private static final String HTML = "_app_v2/_live/goods.html";
    private static final String CSS = "_app_v2/_live/goods-v5.css";
    private static final String JS = "_app_v2/_live_js/page-goods.js";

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
    void goodsVisualLayer_isScopedToGoodsScreenOnly() throws Exception {
        String css = stripComments(readRepo(CSS));
        List<String> leaking = new ArrayList<>();
        Matcher m = Pattern.compile("([^{}]+)\\{").matcher(css);
        while (m.find()) {
            String sel = m.group(1).trim();
            if (sel.isEmpty() || sel.startsWith("@")) continue;
            for (String part : sel.split(",")) {
                String s = part.trim();
                if (s.isEmpty()) continue;
                if (!s.contains("#s-goods")) leaking.add(s);
            }
        }
        assertTrue(leaking.isEmpty(), "商品视觉层出现越界选择器，会污染盘点/进销存屏: " + leaking);
        assertFalse(Pattern.compile("(?m)^\\s*:root\\s*\\{").matcher(css).find(), "令牌不得写入全局 :root");
    }

    @Test
    void goodsPage_keepsSharedStylesheetsAndRetiresInlinePatch() throws Exception {
        String html = readRepo(HTML);
        int a = html.indexOf("app-split.css");
        int b = html.indexOf("skin-ybg.css");
        int c = html.indexOf("goods-v5.css");
        assertTrue(a > 0 && b > a && c > b, "goods-v5.css 必须最后加载才能覆盖共享层 !important 补丁");
        assertFalse(html.contains("id=\"v55-goods\""), "旧内联 #gdScope 补丁应退役，由 goods-v5.css 统一承接");
        assertTrue(html.contains("id=\"tabbar\""), "底部导航不得改动");
    }

    @Test
    void goodsVisualTokens_satisfyWcagAaContrast() throws Exception {
        String css = readRepo(CSS);
        String ink = token(css, "g5-ink");
        String ink2 = token(css, "g5-ink-2");
        String brand = token(css, "g5-brand");
        String brandDeep = token(css, "g5-brand-deep");
        String brandSoft = token(css, "g5-brand-soft");
        String seal = token(css, "g5-seal");
        String sealSoft = token(css, "g5-seal-soft");
        String amber = token(css, "g5-amber");
        String amberSoft = token(css, "g5-amber-soft");
        String card = token(css, "g5-card");
        assertTrue(contrast(ink, card) >= 4.5, "正文 ink 对比度不足");
        assertTrue(contrast(ink2, card) >= 4.5, "次级 ink-2 对比度不足");
        assertTrue(contrast(brandDeep, brandSoft) >= 4.5, "品牌徽章对比度不足");
        assertTrue(contrast("#ffffff", brand) >= 4.5, "选中品类白字 on 品牌底对比度不足");
        assertTrue(contrast(seal, sealSoft) >= 4.5, "零库存警示对比度不足");
        assertTrue(contrast(amber, amberSoft) >= 4.5, "厂家级口径提示对比度不足");
    }

    @Test
    void goodsPage_preservesAllJsContractsAndRealApi() throws Exception {
        String html = readRepo(HTML);
        for (String id : new String[]{"gdTitle", "gdTop", "gdLedger", "gdKw", "gdList", "gdCnt", "gdNote"}) {
            assertTrue(html.contains("id=\"" + id + "\""), "丢失 JS 契约 ID: " + id);
        }
        assertTrue(html.contains("id=\"s-goods\""), "缺少商品屏容器 #s-goods");
        String js = readRepo(JS);
        assertTrue(js.contains("AppApi.productShelfList()"), "商品清单未走真实上架列表接口");
        assertTrue(js.contains("AppApi.productShelf("), "上架/下架未走真实接口");
        for (String hook : new String[]{"data-gd=\"", "data-gdshelf=\"", "data-gdshelfact=\"", "data-gdclose",
                "gdScope", "gdCat", "gdMask", "row('商城状态'", "row('库存'"}) {
            assertTrue(js.contains(hook), "商品脚本丢失交互契约: " + hook);
        }
    }

    @Test
    void goodsPage_pinsVersionedAssetStampAndFilesExist() throws Exception {
        String html = readRepo(HTML);
        Matcher m = Pattern.compile("goods-v5\\.css\\?v=([A-Za-z0-9]+)").matcher(html);
        assertTrue(m.find(), "goods-v5.css 未带 ?v= 版本戳，WebView 会用缓存旧样式");
        assertTrue(m.group(1).matches("\\d+[A-Za-z0-9]*"), "版本戳格式异常: " + m.group(1));
        assertTrue(html.contains("page-goods.js?v=" + m.group(1)), "page-goods.js 版本戳未同步");
        assertTrue(html.contains("page-goods-add.js?v=" + m.group(1)), "page-goods-add.js 版本戳未同步");
        Matcher refs = Pattern.compile("(?:href|src)=\"([^\"]+\\.(?:css|js)(?:\\?[^\"]*)?)\"").matcher(html);
        int checked = 0;
        while (refs.find()) {
            String ref = refs.group(1).split("[?#]")[0];
            Path p = Paths.get("_app_v2/_live").resolve(ref).normalize();
            if (!Files.isRegularFile(p)) p = Paths.get("_app_v2/_live_js").resolve(ref).normalize();
            assertTrue(Files.isRegularFile(p), "goods.html 引用的静态文件不存在: " + ref);
            checked++;
        }
        assertTrue(checked >= 5, "goods.html 静态引用数量异常: " + checked);
    }

    @Test
    void goodsPage_usesCompactToolbenchLayout() throws Exception {
        String css = stripComments(readRepo(CSS));
        assertTrue(css.contains("#s-goods .topbar{") && css.contains("min-height:56px"),
                "顶栏未回到 56px 单行");
        assertTrue(css.contains("#s-goods .ledger{") && css.contains("grid-template-columns:repeat(3,minmax(0,1fr))"),
                "库存概览未采用三列白卡");
        assertTrue(css.contains("#s-goods .ledger .n,\n#s-goods .ledger .l{ padding:0 !important; }"),
                "概览内部 .n/.l 未清零共享 .ledger div 内边距，数字与标签会虚开");
        assertTrue(css.contains("#s-goods .ledger > div{\n  min-height:64px !important"),
                "概览卡未收紧到 64px 均衡高度");
        assertTrue(css.contains("#s-goods .fbar{") && css.contains("height:40px"),
                "搜索框未收紧为 40px 白卡");
        assertTrue(css.contains("#s-goods .gcats button.on{") && css.contains("color:#ffffff"),
                "品类选中态未使用品牌实底白字");
        assertTrue(css.contains("html body #s-goods #gdList .entry{")
                && css.contains("border-bottom:1px solid var(--g5-line-2)"),
                "商品清单未改为整块白卡 + 内部细分隔线");
        assertTrue(css.contains("width:30px !important; height:30px !important"),
                "品类图标未从 44px 收紧到 30px");
        assertTrue(css.contains("#gdList .entry .rt b[style*=\"--seal\"]"),
                "零库存警示样式未保留");
        assertTrue(css.contains("#s-goods #gdNote{") && css.contains("max-height:3.1em"),
                "技术口径说明未默认折叠");
        assertTrue(css.contains(":focus-visible") && css.contains("prefers-reduced-motion"),
                "缺少焦点可见性与动效降级");
    }

    @Test
    void goodsPage_addsInventoryOpsAndNewProductSheet() throws Exception {
        String html = readRepo(HTML);
        String css = stripComments(readRepo(CSS));
        String js = readRepo(JS);
        String addJs = readRepo("_app_v2/_live_js/page-goods-add.js");

        int ledger = html.indexOf("id=\"gdLedger\"");
        int ops = html.indexOf("class=\"g5-ops\"");
        int kw = html.indexOf("id=\"gdKw\"");
        assertTrue(ledger > 0 && ops > ledger && kw > ops,
                "入库/出库/盘点/进销存四键须位于概览卡下方、搜索框上方");

        for (String doc : new String[]{"in", "out"}) {
            assertTrue(html.contains("class=\"g5-op\" type=\"button\" data-go=\"erpnew\" data-doc=\"" + doc + "\""),
                    "库存作业按钮缺少真实建单屏跳转 data-doc=" + doc);
        }
        assertTrue(html.contains("class=\"g5-op\" type=\"button\" data-go=\"scan\""),
                "盘点按钮须直达扫码盘点 s-scan");
        assertTrue(html.contains("class=\"g5-op\" type=\"button\" data-go=\"erp\""),
                "须提供进销存总览入口 s-erp");
        int opsEnd = html.indexOf("class=\"fbar\"", ops);
        String opsPart = html.substring(ops, opsEnd);
        assertEquals(4, opsPart.split("class=\"g5-op\"", -1).length - 1, "库存作业行应为四键");
        assertEquals(List.of("<span>入库</span>", "<span>出库</span>", "<span>盘点</span>", "<span>进销存</span>"),
                java.util.regex.Pattern.compile("<span>([^<]+)</span>")
                        .matcher(opsPart).results().map(m -> "<span>" + m.group(1) + "</span>")
                        .collect(java.util.stream.Collectors.toList()),
                "库存作业四键顺序应为 入库/出库/盘点/进销存");
        assertTrue(css.contains("#s-goods .g5-ops{") && css.contains("grid-template-columns:repeat(4,minmax(0,1fr))"),
                "库存作业四键未采用整块白卡四等分");

        int grp = html.indexOf("class=\"grp\"");
        int cnt = html.indexOf("id=\"gdCnt\"");
        int add = html.indexOf("id=\"gdAddBtn\"");
        assertTrue(grp > 0 && cnt > grp && add > cnt,
                "「新增商品」须位于「商品 N 个」同一行右侧");
        assertTrue(html.contains("＋ 新增商品"), "新增商品按钮文案缺失");

        assertTrue(html.contains("id=\"gdAddMask\"") && html.contains("id=\"gdAddName\"")
                && html.contains("id=\"gdAddPrice\"") && html.contains("id=\"gdAddPhoto\"")
                && html.contains("id=\"gdAddSubmit\""), "新增商品抽屉表单结构缺失");
        assertTrue(addJs.contains("AppApi.aiUploadImage(file)"), "标签照未走真实上传接口");
        assertTrue(addJs.contains("AppApi.quickCreateProduct(body)"), "新增商品未走 quick-create 真接口");
        assertTrue(addJs.contains("new CustomEvent('goods:reload')"), "建档成功后未广播刷新商品列表");
        assertTrue(js.contains("addEventListener('goods:reload'"), "page-goods.js 未监听建档刷新广播");
        assertTrue(css.contains("#s-goods .g5-sheet-mask[hidden]{ display:none !important; }"),
                "抽屉隐藏态未锁死，会遮挡整个商品页");
    }
}

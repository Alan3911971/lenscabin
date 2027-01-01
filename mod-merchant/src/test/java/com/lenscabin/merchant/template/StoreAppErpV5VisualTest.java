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
 * 店员端 App 进销存 / 单据文本解析 v5 浅色工具台契约回归（2027-01-02，LC-APP-ERP-V5-0102）。
 *
 * 纯静态断言：不起 Spring、不连库。锁定五类契约：
 *   A. 作用域仅 #s-erp / #s-aierp，不污染 #s-goods / #s-erpnew；
 *   B. 与商品页/建单页 v5 同一套令牌与 56px 顶栏、白卡细分隔线页签、46px 主动作；
 *   C. WCAG AA 对比度；
 *   D. 全部 JS 契约 ID、data-* 钩子与真接口调用保留，服务端 message 原文回显不动；
 *   E. 店员可见说明无接口路径、表名与状态码，且保留真实业务边界。
 */
class StoreAppErpV5VisualTest {

    private static final String HTML = "_app_v2/_live/goods.html";
    private static final String CSS = "_app_v2/_live/erp-v5.css";
    private static final String ERP_JS = "_app_v2/_live_js/page-erp.js";
    private static final String AIERP_JS = "_app_v2/_live_js/page-aierp.js";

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

    /** 剥 JS 块注释与行注释，避免源码注释触发「店员可见文案」禁词断言（坑 2027-01-02-01）。 */
    private static String stripJsComments(String js) {
        return js.replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?m)^\\s*//.*$", "");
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
    void erpV5VisualLayer_isScopedToErpAndAierpOnly() throws Exception {
        String css = stripComments(readRepo(CSS));
        List<String> leaking = new ArrayList<>();
        Matcher m = Pattern.compile("([^{}]+)\\{").matcher(css);
        while (m.find()) {
            String sel = m.group(1).trim();
            if (sel.isEmpty() || sel.startsWith("@")) continue;
            for (String part : sel.split(",")) {
                String s = part.trim();
                if (s.isEmpty()) continue;
                if (!s.contains("#s-erp") && !s.contains("#s-aierp")) leaking.add(s);
            }
        }
        assertTrue(leaking.isEmpty(), "进销存/文本解析皮肤出现越界选择器: " + leaking);
        assertFalse(Pattern.compile("(?m)^\\s*:root\\s*\\{").matcher(css).find(), "令牌不得写入全局 :root");
        assertFalse(css.contains("#s-goods"), "皮肤不得命中商品页");
        assertFalse(css.contains("#s-erpnew"), "皮肤不得命中新建建单页");
    }

    @Test
    void erpV5Page_loadsAfterAllEarlierSkins() throws Exception {
        String html = readRepo(HTML);
        int a = html.indexOf("app-split.css");
        int b = html.indexOf("skin-ybg.css");
        int c = html.indexOf("goods-v5.css");
        int d = html.indexOf("erpnew-v5.css");
        int e = html.indexOf("erp-v5.css");
        assertTrue(a > 0 && b > a && c > b && d > c && e > d,
                "erp-v5.css 必须在共享层、商品层与建单层之后加载，才能覆盖 !important 补丁");
        assertTrue(html.contains("id=\"tabbar\""), "底部导航不得改动");
    }

    @Test
    void erpV5Tokens_satisfyWcagAaContrast() throws Exception {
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
        assertTrue(contrast(amber, amberSoft) >= 4.5, "待确认警示对比度不足");
    }

    @Test
    void erpV5Page_usesUnifiedToolbenchLayout() throws Exception {
        String css = stripComments(readRepo(CSS));
        assertTrue(css.contains("#s-erp .topbar,") && css.contains("min-height:56px"),
                "进销存顶栏未回到 56px 单行白卡");
        assertTrue(css.contains("#s-erp .segbar{ grid-template-columns:repeat(4,minmax(0,1fr))"),
                "进销存四页签未采用整块白卡四等分");
        assertTrue(css.contains("#s-aierp .segbar{ grid-template-columns:repeat(3,minmax(0,1fr))"),
                "文本解析三页签未采用整块白卡三等分");
        assertTrue(css.contains("#s-erp .grp::before,") && css.contains("display:none !important"),
                "共享 .grp 蓝色竖条未清除");
        assertTrue(css.contains("#s-erp [data-inbconf],") && css.contains("height:46px !important"),
                "确认入库主动作未强化为 46px 满宽品牌实底");
        assertTrue(css.contains("#s-aierp [data-aipact=\"confirm\"]") && css.contains("height:40px !important"),
                "文本解析表单未统一为 40px 高");
    }

    @Test
    void erpV5Page_preservesJsContractsAndRealApis() throws Exception {
        String html = readRepo(HTML);
        for (String id : new String[]{"s-erp", "erCnt", "erTab", "erPane", "erNote",
                "s-aierp", "aipDoc", "aipTab", "aipBody", "aipNote"}) {
            assertTrue(html.contains("id=\"" + id + "\""), "丢失 JS 契约 ID: " + id);
        }
        assertEquals(3, html.substring(html.indexOf("id=\"aipTab\""), html.indexOf("id=\"aipBody\""))
                .split("data-aipdoc=", -1).length - 1, "文本解析页签须为入库/出库/盘点三页签");
        String erpJs = readRepo(ERP_JS);
        for (String hook : new String[]{"data-ert", "data-eract", "data-inbconf", "data-pdconf",
                "AppApi.confirmInbound(id)", "AppApi.completeStocktake(id, {})"}) {
            assertTrue(erpJs.contains(hook), "进销存脚本丢失交互契约: " + hook);
        }
        String aipJs = readRepo(AIERP_JS);
        for (String hook : new String[]{"id=\"aipText\"", "data-aipdoc", "data-aif", "data-aipact", "data-aidel",
                "data-aiq", "data-aipick", "AppApi.parseInventoryDoc(docType(), text)",
                "window.AppErpDoc.submit", "S.result = { ok: false, text: textMsg }"}) {
            assertTrue(aipJs.contains(hook), "文本解析脚本丢失交互契约: " + hook);
        }
    }

    @Test
    void erpV5Page_pinsVersionedAssetStampAndFilesExist() throws Exception {
        String html = readRepo(HTML);
        Matcher m = Pattern.compile("erp-v5\\.css\\?v=([A-Za-z0-9]+)").matcher(html);
        assertTrue(m.find(), "erp-v5.css 未带 ?v= 版本戳，WebView 会用缓存旧样式");
        String stamp = m.group(1);
        assertTrue(stamp.matches("\\d+[A-Za-z0-9]*"), "版本戳格式异常: " + stamp);
        for (String asset : new String[]{"erpnew-v5.css", "page-erpnew.js", "page-erp.js", "page-aierp.js"}) {
            assertTrue(html.contains(asset + "?v=" + stamp), asset + " 版本戳未同步: " + stamp);
        }
        Matcher refs = Pattern.compile("(?:href|src)=\"([^\"]+\\.(?:css|js)(?:\\?[^\"]*)?)\"").matcher(html);
        int checked = 0;
        while (refs.find()) {
            String ref = refs.group(1).split("[?#]")[0];
            Path p = Paths.get("_app_v2/_live").resolve(ref).normalize();
            if (!Files.isRegularFile(p)) p = Paths.get("_app_v2/_live_js").resolve(ref).normalize();
            assertTrue(Files.isRegularFile(p), "goods.html 引用的静态文件不存在: " + ref);
            checked++;
        }
        assertTrue(checked >= 7, "goods.html 静态引用数量异常: " + checked);
    }

    @Test
    void erpV5Page_usesStaffLanguageWithoutTechnicalLeak() throws Exception {
        String erpJs = readRepo(ERP_JS);
        String aipJs = readRepo(AIERP_JS);
        String erpNote = erpJs.substring(erpJs.indexOf("note.innerHTML ="),
                erpJs.indexOf("state.patched = true;"));
        String aipNote = aipJs.substring(aipJs.indexOf("note.innerHTML ="),
                aipJs.indexOf("S.patched = true;"));
        for (String note : new String[]{erpNote, aipNote}) {
            for (String bad : new String[]{"lc_inbound_order", "lc_outbound_order", "lc_stocktake",
                    "lc_merchant_product", "/merchant/api/app/", "PENDING", "DRAFT", "matched=false", "<code>"}) {
                assertFalse(note.contains(bad), "店员可见说明不得暴露技术词: " + bad);
            }
        }
        assertTrue(erpNote.contains("确认入库") && erpNote.contains("出库确认在电脑端做"),
                "进销存说明须保留确认入库与出库边界");
        assertTrue(aipNote.contains("文本解析，非 OCR / 非大模型"),
                "文本解析说明须如实标注能力边界");
        assertTrue(aipNote.contains("端上识别未接入"), "文本解析说明须保留端上识别边界");
    }

    @Test
    void erpV5Page_renderedStringsAvoidStatusCodesAndStaleOutboundNote() throws Exception {
        String erpJs = stripJsComments(readRepo(ERP_JS));
        String erpnewJs = stripJsComments(readRepo("_app_v2/_live_js/page-erpnew.js"));
        for (String bad : new String[]{"抽盘（RANDOM）", "全盘（FULL）", "只建 DRAFT"}) {
            assertFalse(erpnewJs.contains(bad), "盘点建单页店员可见文案不得暴露枚举/状态码: " + bad);
        }
        assertTrue(erpnewJs.contains("提交后只是盘点草稿，不改账面数"), "盘点草稿提示须改为店员语言");
        assertFalse(erpJs.contains("目前只在电脑端建"), "出库空态仍写「只在电脑端建」，与 App 新建出库单矛盾");
        assertTrue(erpJs.contains("出库要关联真实单据；确认在电脑端做"),
                "出库空态须如实区分建单与确认边界");
    }
}

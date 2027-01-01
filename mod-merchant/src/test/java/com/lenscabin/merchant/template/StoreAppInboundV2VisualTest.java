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
 * 店员端 App 入库双视图 + 带图选品契约（2027-01-01，LC-APP-INBOUND-V2-0101）。
 *
 * 锁定三件事：
 *   A. 新建入库页自身带「入库单 / 新建入库单」双视图，提交后自动落列表，单据不丢；
 *   B. 列表支持「确认上架」真接口，Closes 闭环在 App 内完成；
 *   C. 选品由 36px 小下拉改为带商品主图的卡片列表，后端 /products 下发 image，缺图文字角标兜底。
 */
class StoreAppInboundV2VisualTest {

    private static final String HTML = "_app_v2/_live/goods.html";
    private static final String CSS = "_app_v2/_live/erpnew-v5.css";
    private static final String NEW_JS = "_app_v2/_live_js/page-erpnew.js";
    private static final String READ_CTRL =
            "mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppReadController.java";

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

    @Test
    void inboundPage_hasDualViewBarAndKeepsAllLegacyContracts() throws Exception {
        String html = readRepo(HTML);
        int a = html.indexOf("id=\"newViewBar\"");
        int b = html.indexOf("id=\"newTab\"");
        int c = html.indexOf("id=\"newBody\"");
        assertTrue(a > 0 && b > a && c > b, "双视图页签须在单据类型页签之前、内容容器之前");
        String bar = html.substring(a, b);
        assertTrue(bar.contains("data-e5view=\"list\"") && bar.contains("data-e5view=\"form\""),
                "入库双视图缺少「入库单 / 新建入库单」两项");
        assertTrue(bar.contains("class=\"on\""), "双视图须有默认选中态");
        for (String id : new String[]{"s-erpnew", "newTitle", "newAi", "newTab", "newBody", "newNote"}) {
            assertTrue(html.contains("id=\"" + id + "\""), "丢失旧 JS 契约 ID: " + id);
        }
        assertEquals(3, html.substring(b, c).split("data-newdoc=", -1).length - 1,
                "单据类型三页签不得改动");
    }

    @Test
    void inboundPage_submitFallsIntoOrderListWithRealConfirmApi() throws Exception {
        String js = readRepo(NEW_JS);
        assertTrue(js.contains("S.view = 'list';") && js.contains("loadOrders();"),
                "入库提交成功后须自动落到入库单列表");
        assertTrue(js.contains("AppApi.inventoryOrders('IN', 30)"), "入库单列表未走真实单据接口");
        assertTrue(js.contains("AppApi.confirmInbound(id)"), "入库单列表缺少 App 内确认上架真接口");
        assertTrue(js.contains("data-e5conf=") && js.contains("data-e5filter=") && js.contains("data-e5new"),
                "入库单列表缺少确认上架/筛选/新建入口");
        assertTrue(js.contains("data-e5view=\"list\">查看入库单 ›"), "成功提示须指向本页入库单列表");
        assertTrue(js.contains("e5-list-mode") && js.contains("e5-other-doc"),
                "双视图与出库/盘点页签缺少模式切换");
    }

    @Test
    void inboundPick_usesImageCardsWithTextFallbackAndBackendField() throws Exception {
        String js = readRepo(NEW_JS);
        String css = stripComments(readRepo(CSS));
        String ctrl = readRepo(READ_CTRL);
        assertTrue(ctrl.contains("m.put(\"image\", p.getMainImage());"),
                "/products 未下发商品主图 image 字段");
        assertTrue(js.contains("image: p.image || p.mainImage || ''"), "选品未消费接口主图字段");
        assertTrue(js.contains("data-e5pick=") && js.contains("e5-pickcard") && js.contains("e5-pickimg"),
                "选品未改为带图卡片");
        assertTrue(js.contains("onerror=\"this.remove()\""), "破图未回退到首字角标");
        assertTrue(js.contains("id=\"newPickKw\""), "选品缺少搜索过滤");
        assertFalse(js.contains("<select id=\"newPick\""), "仍残留 36px 小下拉选品");
        assertTrue(css.contains("#s-erpnew #newPick{") && css.contains("grid-template-columns:repeat(2,minmax(0,1fr))"),
                "选品卡片未采用两列网格");
        assertFalse(css.contains("#s-goods"), "入库视觉层不得命中商品页");
    }

    @Test
    void inboundV2Css_staysScopedToErpnewScreen() throws Exception {
        String css = stripComments(readRepo(CSS));
        List<String> leaking = new ArrayList<>();
        Matcher m = Pattern.compile("([^{}]+)\\{").matcher(css);
        while (m.find()) {
            String sel = m.group(1).trim();
            if (sel.isEmpty() || sel.startsWith("@")) continue;
            for (String part : sel.split(",")) {
                String s = part.trim();
                if (!s.isEmpty() && !s.contains("#s-erpnew")) leaking.add(s);
            }
        }
        assertTrue(leaking.isEmpty(), "新增入库样式越界: " + leaking);
        assertTrue(css.contains("#s-erpnew .e5-pickimg img{") && css.contains("position:absolute !important"),
                "商品图未覆盖首字角标");
    }

    @Test
    void inboundV2_pinsVersionedAssetStamp() throws Exception {
        String html = readRepo(HTML);
        Matcher m = Pattern.compile("erpnew-v5\\.css\\?v=([A-Za-z0-9]+)").matcher(html);
        assertTrue(m.find(), "erpnew-v5.css 未带版本戳");
        String stamp = m.group(1);
        assertTrue(html.contains("page-erpnew.js?v=" + stamp), "page-erpnew.js 版本戳未同步");
        assertTrue(html.contains("page-erp.js?v=" + stamp), "page-erp.js 版本戳未同步");
    }
}

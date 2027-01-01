package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 店员端 App 出库双视图契约（2027-01-01，LC-APP-OUTBOUND-V2-0101）。
 *
 * 与入库 v4 对称：
 *   A. #s-erpnew 出库页签也提供「出库单 / 新建出库单」双视图，提交后自动落本页只读出库单列表；
 *   B. 出库单列表顶部常驻「去进销存看出库单 ›」，本页不提供确认/上架动作；
 *   C. 出库确认仍只在电脑端做，App 端不伪造 confirmOutbound 接口；关联单据号原文来自后端回显。
 */
class StoreAppOutboundV2VisualTest {

    private static final String HTML = "_app_v2/_live/goods.html";
    private static final String CSS = "_app_v2/_live/erpnew-v5.css";
    private static final String NEW_JS = "_app_v2/_live_js/page-erpnew.js";
    private static final String ERP_JS = "_app_v2/_live_js/page-erp.js";
    private static final String WRITE_CTRL =
            "mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppWriteController.java";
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

    @Test
    void outboundPage_hasDualViewAndReadOnlyOrderList() throws Exception {
        String js = readRepo(NEW_JS);
        String css = readRepo(CSS);
        assertTrue(js.contains("var isDual = isIn || S.tab === 'out';"),
                "出库页签未纳入双视图");
        assertTrue(js.contains("var listMode = isDual && S.view === 'list';"),
                "出库未接入单据列表模式");
        assertTrue(js.contains("scr.classList.toggle('e5-other-doc', !isDual);"),
                "出库页签不应再隐藏双视图条");
        assertTrue(js.contains("var label = isIn ? '入库单' : '出库单';"),
                "双视图标题与按钮文案未按出库页签切换");
        assertTrue(js.contains("data-go=\"erp\" data-ertab=\"' + (isIn ? 'in' : 'out') + '\""),
                "出库单列表缺少进销存出库页签入口");
        assertTrue(js.contains("去进销存看出库单 ›"), "出库只读列表入口文案缺失");
        assertTrue(js.contains("关联单据 ") && js.contains("已出库"),
                "出库单卡片未区分关联单据与已出库状态");
        assertTrue(js.contains("if (S.tab === 'in' || S.tab === 'out') {"),
                "出库提交成功后未自动落到出库单列表");
        assertTrue(css.contains("#s-erpnew.e5-other-doc .e5-viewbar{ display:none !important; }"),
                "盘点页签仍应隐藏双视图条");
        assertFalse(js.contains("confirmOutbound") || js.contains("data-e5conf="),
                "出库只读页不得出现确认出库动作");
    }

    @Test
    void outboundPage_keepsServerMessageAndNoFakeConfirm() throws Exception {
        String js = readRepo(NEW_JS);
        String erpJs = readRepo(ERP_JS);
        String writeCtrl = readRepo(WRITE_CTRL);
        String readCtrl = readRepo(READ_CTRL);
        assertTrue(js.contains("AppApi.inventoryOrders(doc(), 30)"),
                "单据列表应按当前页签 IN/OUT 请求真实接口");
        assertTrue(js.contains("出库需关联真实订单或报损单"),
                "出库绑单据口径缺失");
        assertTrue(js.contains("出库确认在电脑端做"),
                "出库列表与表单未说明确认动作在电脑端");
        assertTrue(js.contains("S.orders = null;") && js.contains("S.ordersPendOnly = false;"),
                "切页签时必须清空单据缓存，避免 IN/OUT 串单");
        assertTrue(readCtrl.contains("} else if (\"OUT\".equals(t)) {"),
                "后端仍须提供 GET /inventory/orders?type=OUT");
        assertTrue(writeCtrl.contains("r.put(\"message\", \"出库单已创建\");"),
                "后端出库建单提示应保持原文回显");
        assertFalse(writeCtrl.contains("/inventory/outbound/{id}/confirm"),
                "App 端未实现确认出库接口，不得伪造");
        assertFalse(erpJs.contains("确认出库"),
                "进销存出库页签仍是只读，不得出现假的确认出库按钮");
    }

    @Test
    void outboundV2_pinsVersionedAssetStamp() throws Exception {
        String html = readRepo(HTML);
        assertTrue(html.contains("erpnew-v5.css?v=20270101outboundv5"), "样式版本戳未更新");
        assertTrue(html.contains("page-erpnew.js?v=20270101outboundv5"), "脚本版本戳未更新");
        assertTrue(html.contains("page-erp.js?v=20270101outboundv5"), "进销存脚本版本戳未同步");
        assertTrue(html.contains("page-aierp.js?v=20270101outboundv5"), "文本解析脚本版本戳未同步");
    }
}

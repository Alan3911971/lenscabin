package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 2026-12-26：二级店分成并入商家数据大屏「财务结算」tab 的回归断言。
 *
 * 口径（与「经营分析 / 门店业绩排行并入大屏」一致）：
 * ① 大屏内嵌 store-share :: content 面板，保留原取数与操作，不维护两套页面；
 * ② 商家管理员固定快捷区不再保留「二级店分成」独立入口；
 * ③ 老链接 /merchant/store-share 302 到大屏 ?tab=finance&focus=share，深链能定位并高亮面板。
 *
 * 纯静态断言：不起 Spring、不连库。
 */
class MerchantStoreShareBoardMergeTest {

    private static String read(String resource) throws Exception {
        java.net.URL u = MerchantStoreShareBoardMergeTest.class.getClassLoader().getResource(resource);
        assertNotNull(u, "classpath 里找不到 " + resource);
        try (java.io.InputStream in = u.openStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @Test
    void boardEmbedsStoreShareContent() throws Exception {
        String board = read("templates/merchant/merchant-board-fullscreen.html");
        assertTrue(board.contains("id=\"storeSharePanel\""), "大屏缺少二级店分成面板 storeSharePanel");
        assertTrue(board.contains("th:insert=\"~{store-share :: content}\""),
                "大屏必须复用 store-share :: content，避免两套取数与操作");
        assertTrue(board.contains("focus=share"), "大屏缺少 focus=share 深链处理");
        assertTrue(board.contains("function openStoreShare"), "大屏缺少 openStoreShare 定位函数");
        assertTrue(board.contains("fs-share-embed"), "大屏缺少内嵌分成面板的样式桥接");

        String share = read("templates/merchant/store-share.html");
        assertTrue(share.contains("th:fragment=\"content\""),
                "store-share.html 必须提供 content fragment 供大屏复用");
    }

    @Test
    void factoryAdminQuickArea_hasNoStandaloneShareEntry() throws Exception {
        String layout = read("templates/merchant/layout.html");
        int q = layout.indexOf("data-section=\"quick\"");
        int b = layout.indexOf("data-section=\"biz\"");
        assertTrue(q > 0 && b > q, "layout.html 固定快捷区定位失败");
        String quick = layout.substring(q, b);
        assertFalse(quick.contains("th:href=\"@{/merchant/store-share}\""),
                "商家管理员固定快捷区不应再保留「二级店分成」独立入口，应并入商家数据大屏");
    }
}

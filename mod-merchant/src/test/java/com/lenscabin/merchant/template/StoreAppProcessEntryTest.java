package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 试镜舱店员端 App「加工台入口」契约（2027-01-02，规矩 301 / 坑 2027-01-02-07 后续收口）。
 *
 * 新首页 home.html 属于 v5 工作台导航壳，加工台 processing.html（拍备料照 / 派单送厂）
 * 属于旧待办壳；两壳并存导致真机 App 从首页找不到加工台。本契约锁定最小增量入口：
 * 首页「待办速览 → 待加工」与今日待办清单的待加工行直达 processing.html，
 * 单据页加工段卡片补「去加工」按钮，均带订单 id 且早于卡片详情点击判断。
 */
class StoreAppProcessEntryTest {

    private static Path repoRoot() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            if (Files.isRegularFile(cur.resolve("_app_v2/_live/home.html"))) return cur;
            cur = cur.getParent();
        }
        fail("找不到仓库根目录");
        return null;
    }

    private static String read(String rel) throws Exception {
        return Files.readString(repoRoot().resolve(rel), StandardCharsets.UTF_8);
    }

    @Test
    void homeProcessPillOpensProcessingDirectly() throws Exception {
        String home = read("_app_v2/_live/home.html");
        assertTrue(home.contains("<button class=\"h5-pill\" data-open=\"processing\"><b id=\"h5P0\">"),
                "首页待加工胶囊须直开加工台");
        assertFalse(home.contains("data-go=\"orders\" data-seg=\"process\""),
                "待加工胶囊不得再跳单据页，避免真机找不到加工台");
        assertTrue(home.contains("home-v5.css?v=20270102procentry"), "首页 CSS 戳须同步");
        assertTrue(home.contains("page-home-v5.js?v=20270102procentry"), "首页 JS 戳须同步");
    }

    @Test
    void homeJsHandlesProcessingOpenAndTodoRows() throws Exception {
        String js = read("_app_v2/_live_js/page-home-v5.js");
        assertTrue(js.contains("closest('[data-open=\"processing\"]')"), "首页须监听直达加工台入口");
        assertTrue(js.contains("var url = 'processing.html' + (id ? '?id=' + encodeURIComponent(id) : '');"),
                "跳转须带订单 id 且可降级无 id");
        assertTrue(js.contains("if (window.AppGo) AppGo(url);"), "须用 AppGo 破 WebView 缓存");
        assertTrue(js.contains("rows.push(k === 'pendingProcess' ? toProc(b, o) : b);"),
                "今日待办清单的待加工行也须直达加工台");
    }

    @Test
    void ordersProcessCardHasGoProcessButton() throws Exception {
        String js = read("_app_v2/_live_js/page-orders.js");
        assertTrue(js.contains("data-proc-open=\"' + o.id + '\">去加工</button>"),
                "加工段卡片须有「去加工」按钮并带订单 id");
        assertTrue(js.contains("closest('[data-proc-open]')"), "单据页须监听「去加工」");
        assertTrue(js.contains("var pu = 'processing.html' + (pid ? '?id=' + encodeURIComponent(pid) : '');"),
                "「去加工」须直达 processing.html");
        int openIdx = js.indexOf("closest('[data-proc-open]')");
        int cardIdx = js.indexOf("var card = e.target.closest ? e.target.closest('[data-oid]')");
        assertTrue(openIdx > 0 && cardIdx > openIdx,
                "「去加工」判断必须早于卡片 data-oid 详情判断，否则会被卡片吞掉");
        String orders = read("_app_v2/_live/orders.html");
        assertTrue(orders.contains("page-orders.js?v=20270102procentry"), "单据页 JS 戳须同步");
    }

    @Test
    void processingPageStillCarriesPrepPhotoAction() throws Exception {
        String html = read("_app_v2/_live/processing.html");
        assertTrue(html.contains("onclick=\"prepPhoto("), "加工台「拍备料照」入口不得被入口改动破坏");
        assertTrue(html.contains("new URLSearchParams(location.search).get('id')"), "加工台须兼容带 id 跳转");
    }
}

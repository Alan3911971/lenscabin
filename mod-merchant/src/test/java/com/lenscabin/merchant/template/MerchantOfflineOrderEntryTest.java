package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 线下订单可见性与开单入口契约（LC-MCH-OFFLINE-ENTRY-1230）。
 *
 * <p>2026-12-02 曾按「顾客直接在小程序下单」隐藏后台开单入口，但店员端 App 智能开单 /
 * 线下到店收款仍是主链路，导致「单能开、页面找不到、开完单还被压到最后一页」。
 * 2026-12-30 恢复入口并把订单管理改为最新在前，本测试锁定这三条口径：
 * <ol>
 *   <li>订单列表按 createdAt DESC 排序（次级 id DESC），不许退回主键升序；</li>
 *   <li>订单页「新增订单」指向 /merchant/guide-orders，且支持 WALK_IN 线下到店筛选；</li>
 *   <li>侧边栏「导购开单」与会员行「开单」按钮处于生效区，不被 Thymeleaf 注释掉。</li>
 * </ol>
 *
 * 纯静态断言：不起 Spring、不连库。
 */
class MerchantOfflineOrderEntryTest {

    private static String read(String rel) {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            Path p = cur.resolve(rel);
            if (Files.isRegularFile(p)) {
                try {
                    return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                } catch (Exception e) {
                    throw new RuntimeException("读取失败：" + rel, e);
                }
            }
            cur = cur.getParent();
        }
        throw new RuntimeException("找不到仓库文件：" + rel);
    }

    /** 订单列表必须最新在前；旧的主键升序会把当天新单沉到最后一页。 */
    @Test
    void orderList_sortedNewestFirst() {
        String src = read("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantOrderController.java");
        assertTrue(src.contains("Sort.by(Sort.Direction.DESC, \"createdAt\")"),
                "订单列表缺少按下单时间倒序");
        assertTrue(src.contains("Sort.by(Sort.Direction.DESC, \"id\")"),
                "订单列表缺少 id 次级排序键");
        assertFalse(src.contains("Sort.by(Sort.Direction.ASC, \"id\")"),
                "订单列表不应退回主键升序");
    }

    /** 订单页必须能进线下开单，且能按线下到店筛来源。 */
    @Test
    void ordersPage_hasOfflineEntryAndWalkInFilter() {
        String html = read("mod-merchant/src/main/resources/templates/merchant/orders.html");
        assertTrue(html.contains("th:href=\"@{/merchant/guide-orders}\""),
                "订单页缺少「新增订单」入口");
        assertTrue(html.contains(">新增订单</a>"), "订单页「新增订单」按钮文案缺失");
        assertTrue(html.contains("<option value=\"WALK_IN\""), "订单来源缺少「线下到店」筛选项");
        assertTrue(html.contains("o.orderSource == 'WALK_IN'"), "订单来源列缺少线下到店徽章");
    }

    /** 侧边栏「线下开单」必须在「会员数据」下且唯一，不能落在 Thymeleaf 注释块里。 */
    @Test
    void sidebar_guideOrderMenuActive() {
        String html = read("mod-merchant/src/main/resources/templates/merchant/layout.html");
        String link = "th:href=\"@{/merchant/guide-orders}\"";
        int pos = html.indexOf(link);
        assertTrue(pos > 0, "侧边栏缺少线下开单菜单");
        assertEquals(pos, html.lastIndexOf(link), "线下开单菜单应唯一，不能同时挂在两处");
        assertTrue(html.contains(">线下开单</span>"), "菜单文案应为「线下开单」");
        int memberPos = html.indexOf(">会员数据</span>");
        int marketingPos = html.indexOf("<div class=\"menu-sub-header\">营销活动</div>");
        assertTrue(memberPos > 0 && memberPos < pos && pos < marketingPos,
                "线下开单应紧随「会员数据」，归在客户增长组内");
        int commentStart = html.lastIndexOf("<!--/*", pos);
        int commentEnd = commentStart < 0 ? -1 : html.indexOf("*/-->", commentStart);
        assertTrue(commentStart < 0 || (commentEnd > 0 && commentEnd < pos),
                "线下开单菜单被 Thymeleaf 注释掉了，用户看不到入口");
    }

    /** 会员行的「开单」按钮必须恢复，开单从人出发。 */
    @Test
    void customersRow_orderButtonActive() {
        String html = read("mod-merchant/src/main/resources/templates/merchant/customers.html");
        int pos = html.indexOf("'#orderModal' + row.memberId");
        assertTrue(pos > 0, "会员行缺少开单按钮");
        int commentStart = html.lastIndexOf("<!--/*", pos);
        int commentEnd = commentStart < 0 ? -1 : html.indexOf("*/-->", commentStart);
        assertTrue(commentStart < 0 || (commentEnd > 0 && commentEnd < pos),
                "会员行开单按钮被 Thymeleaf 注释掉了");
    }
}

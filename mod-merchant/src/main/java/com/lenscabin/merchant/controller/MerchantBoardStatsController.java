package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.text.DecimalFormat;
import java.text.SimpleDateFormat;
import java.util.*;

/**
 * 数据大屏 - 真实数据接口（2026-10-11 新增，同日扩展）
 *
 * 背景：merchant-board-fullscreen.html / store-board-fullscreen.html 此前 100% 是写死的示例数据
 *       （今日订单 3842 / 门店 186 / 商品 2847），生产真实值是 今日 0 / 门店 3 / 商品 15，差两个数量级。
 * 方案：页面加「演示 / 真实」开关（默认真实）。真实模式全部走本接口：
 *       · 能从现有业务表算出来的一律算真实值（KPI、排行、图表、表格）
 *       · 确实没有数据来源的模块照实显示「暂无数据」，绝不编数字
 *
 * 维度：?storeId= 可选。
 *       · FACTORY_ADMIN 不传 → 全厂汇总；传则只看该门店
 *       · 门店账号（非 FACTORY_ADMIN）只能看自己门店，传别的门店会被拒绝
 *
 * 只查已核实存在的列，SQL 兼容 MySQL 5.7。
 */
@RestController
@RequestMapping("/merchant/api/board")
public class MerchantBoardStatsController {

    private final JdbcTemplate jdbc;

    public MerchantBoardStatsController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final DecimalFormat AMT = new DecimalFormat("#,##0.00");
    private static final DecimalFormat INT = new DecimalFormat("#,##0");
    private static final SimpleDateFormat YMD = new SimpleDateFormat("yyyy-MM-dd");
    private static final SimpleDateFormat MD = new SimpleDateFormat("MM-dd");
    private static final SimpleDateFormat FULL = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

    @GetMapping("/stats")
    public Map<String, Object> stats(@RequestParam(value = "storeId", required = false) Long storeIdParam) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long factoryId = MerchantSessionUtils.currentFactoryId();
            if (factoryId == null) {
                r.put("success", false);
                r.put("error", "未登录或会话已过期");
                return r;
            }
            String role = MerchantSessionUtils.currentRole();
            Long sessionStoreId = MerchantSessionUtils.currentStoreId();
            boolean factoryAdmin = "FACTORY_ADMIN".equals(role);

            // ---- 维度解析 ----
            Long targetStore;
            if (factoryAdmin) {
                targetStore = storeIdParam;                  // null = 全厂汇总
            } else {
                targetStore = sessionStoreId;                // 门店账号锁定自己门店
                if (storeIdParam != null && !storeIdParam.equals(sessionStoreId)) {
                    r.put("success", false);
                    r.put("error", "无权查看其他门店数据");
                    return r;
                }
            }

            // 全厂门店清单
            List<Map<String, Object>> stores = jdbc.queryForList(
                    "SELECT id, store_name, status FROM lc_store WHERE factory_id = ?", factoryId);
            int storeCount = stores.size();
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < stores.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(((Number) stores.get(i).get("id")).longValue());
            }
            String allIds = sb.length() == 0 ? "-1" : sb.toString();

            String storeName = null;
            boolean single = targetStore != null;
            if (single) {
                for (Map<String, Object> s : stores) {
                    if (targetStore.equals(((Number) s.get("id")).longValue())) {
                        storeName = str(s.get("store_name"));
                    }
                }
                if (storeName == null) {
                    Map<String, Object> one = jdbc.queryForMap(
                            "SELECT store_name FROM lc_store WHERE id = ?", targetStore);
                    storeName = str(one.get("store_name"));
                }
            }
            // 各表统一的门店过滤片段
            String orderW = single ? " WHERE store_id = " + targetStore + " " : " WHERE store_id IN (" + allIds + ") ";
            String bindW = " WHERE " + (single ? "store_id = " + targetStore : "store_id IN (" + allIds + ")");

            // ---------- 订单 ----------
            long orderTotal = cnt("SELECT COUNT(*) FROM lc_spectacle_order" + orderW);
            double salesTotal = dbl("SELECT IFNULL(SUM(total_amount),0) FROM lc_spectacle_order" + orderW);
            long orderToday = cnt("SELECT COUNT(*) FROM lc_spectacle_order" + orderW + " AND created_at >= CURDATE()");
            double salesToday = dbl("SELECT IFNULL(SUM(total_amount),0) FROM lc_spectacle_order" + orderW + " AND created_at >= CURDATE()");
            double avgPrice = orderTotal > 0 ? salesTotal / orderTotal : 0;

            // ---------- 退款 ----------
            long refundCnt = cnt("SELECT COUNT(*) FROM lc_store_refund" + orderW);
            double refundAmt = dbl("SELECT IFNULL(SUM(refund_amount),0) FROM lc_store_refund" + orderW);
            double refundRate = orderTotal > 0 ? refundCnt * 100.0 / orderTotal : 0;

            // ---------- 门店 / 导购 / 设备 / 商品 ----------
            int activeStore = 0;
            for (Map<String, Object> s : stores) {
                if (!single && "ACTIVE".equals(str(s.get("status")))) activeStore++;
            }
            if (single) {
                for (Map<String, Object> s : stores) {
                    if (targetStore.equals(((Number) s.get("id")).longValue())
                            && "ACTIVE".equals(str(s.get("status")))) activeStore = 1;
                }
            }
            long staffCnt = cnt("SELECT COUNT(*) FROM lc_store_staff" + bindW);
            long deviceCnt = cnt("SELECT COUNT(*) FROM lc_tryon_device" + bindW);
            long tryonTotal = cnt("SELECT COUNT(*) FROM lc_tryon_record" + bindW);
            long productCnt = cnt("SELECT COUNT(*) FROM lc_merchant_product WHERE factory_id = " + factoryId);
            long lowStockCnt = cnt("SELECT COUNT(*) FROM lc_merchant_product WHERE factory_id = " + factoryId
                    + " AND stock IS NOT NULL AND safety_stock IS NOT NULL AND stock < safety_stock");

            // ---------- KPI ----------
            Map<String, Object> kpi = new LinkedHashMap<>();
            kpi.put("今日交易额", Arrays.asList("¥" + AMT.format(salesToday), "累计 ¥" + AMT.format(salesTotal)));
            kpi.put("今日订单数", Arrays.asList(INT.format(orderToday), "累计 " + INT.format(orderTotal) + " 笔"));
            kpi.put("客单价", Arrays.asList("¥" + AMT.format(avgPrice),
                    "累计口径 " + AMT.format(salesTotal) + " / " + orderTotal));
            kpi.put("退款率", Arrays.asList(String.format("%.1f%%", refundRate),
                    "退款 " + refundCnt + " 笔 / ¥" + AMT.format(refundAmt)));
            kpi.put("在线门店", Arrays.asList(INT.format(activeStore),
                    single ? "本店状态" : "共 " + storeCount + " 家门店"));
            kpi.put("在岗导购", Arrays.asList(INT.format(staffCnt),
                    orderTotal > 0 && staffCnt > 0 ? "人均订单 " + String.format("%.1f", orderTotal * 1.0 / staffCnt) + " 笔" : "暂无订单"));
            kpi.put("试戴机在线", Arrays.asList(INT.format(deviceCnt), "累计试戴 " + INT.format(tryonTotal) + " 人次"));
            kpi.put("在售商品", Arrays.asList(INT.format(productCnt),
                    lowStockCnt > 0 ? "低库存 " + lowStockCnt + " 款" : "工厂商品库"));

            // ---------- 门店业绩排行 ----------
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT s.id AS sid, s.store_name AS name, COUNT(o.id) AS cnt, IFNULL(SUM(o.total_amount),0) AS amt "
                            + "FROM lc_store s LEFT JOIN lc_spectacle_order o ON o.store_id = s.id "
                            + "WHERE s.factory_id = ?" + (single ? " AND s.id = " + targetStore : "")
                            + " GROUP BY s.id, s.store_name ORDER BY amt DESC", factoryId);
            List<Object> storeRank = new ArrayList<>();
            for (Map<String, Object> m : rows) {
                double amt = m.get("amt") == null ? 0 : ((Number) m.get("amt")).doubleValue();
                long c = m.get("cnt") == null ? 0 : ((Number) m.get("cnt")).longValue();
                Map<String, Object> it = new LinkedHashMap<>();
                it.put("name", str(m.get("name")));
                it.put("val", "¥" + AMT.format(amt));
                it.put("pct", salesTotal > 0 ? Math.round(amt * 100.0 / salesTotal) : 0);
                it.put("cnt", c);
                storeRank.add(it);
            }

            // ---------- 试戴设备排行 ----------
            List<Map<String, Object>> trs = jdbc.queryForList(
                    "SELECT device_sn AS name, COUNT(*) AS c FROM lc_tryon_record" + bindW
                            + " AND device_sn IS NOT NULL AND device_sn <> '' "
                            + "GROUP BY device_sn ORDER BY c DESC LIMIT 6");
            long topTry = trs.isEmpty() ? 0 : ((Number) trs.get(0).get("c")).longValue();
            List<Object> tryRank = new ArrayList<>();
            for (Map<String, Object> m : trs) {
                long c = ((Number) m.get("c")).longValue();
                Map<String, Object> it = new LinkedHashMap<>();
                it.put("name", str(m.get("name")));
                it.put("val", c + " 次");
                it.put("pct", topTry > 0 ? Math.round(c * 100.0 / topTry) : 0);
                tryRank.add(it);
            }

            // ---------- 导购业绩排行 ----------
            List<Map<String, Object>> grs = jdbc.queryForList(
                    "SELECT COALESCE(NULLIF(o.staff_name,''), CONCAT('导购#', o.guide_id)) AS name, "
                            + "COUNT(*) AS c, IFNULL(SUM(o.total_amount),0) AS amt "
                            + "FROM lc_spectacle_order o" + orderW + " AND o.staff_name IS NOT NULL AND o.staff_name <> '' "
                            + "GROUP BY name ORDER BY amt DESC LIMIT 8");
            long topGAmt = 0;
            for (Map<String, Object> m : grs) {
                double a = ((Number) m.get("amt")).doubleValue();
                if (a > topGAmt) topGAmt = (long) a;
            }
            List<Object> guideRank = new ArrayList<>();
            for (Map<String, Object> m : grs) {
                double a = ((Number) m.get("amt")).doubleValue();
                Map<String, Object> it = new LinkedHashMap<>();
                it.put("name", str(m.get("name")));
                it.put("val", "¥" + AMT.format(a));
                it.put("pct", topGAmt > 0 ? Math.round(a * 100.0 / topGAmt) : 0);
                guideRank.add(it);
            }

            // ---------- 各平台上架（内容分发） ----------
            List<Map<String, Object>> prs = jdbc.queryForList(
                    "SELECT platform AS name, COUNT(*) AS c FROM lc_ai_publish_task"
                            + (single ? " WHERE store_id = " + targetStore : "")
                            + " GROUP BY platform ORDER BY c DESC LIMIT 8");
            long topPub = prs.isEmpty() ? 0 : ((Number) prs.get(0).get("c")).longValue();
            List<Object> contentRank = new ArrayList<>();
            for (Map<String, Object> m : prs) {
                long c = ((Number) m.get("c")).longValue();
                Map<String, Object> it = new LinkedHashMap<>();
                it.put("name", str(m.get("name")));
                it.put("val", c + " 条");
                it.put("pct", topPub > 0 ? Math.round(c * 100.0 / topPub) : 0);
                contentRank.add(it);
            }

            // ---------- 库存预警明细 ----------
            List<Map<String, Object>> lss = jdbc.queryForList(
                    "SELECT name, stock, safety_stock FROM lc_merchant_product WHERE factory_id = " + factoryId
                            + " AND stock IS NOT NULL AND safety_stock IS NOT NULL AND stock < safety_stock "
                            + "ORDER BY (stock - safety_stock) ASC LIMIT 10");
            List<Object> stockAlert = new ArrayList<>();
            for (Map<String, Object> m : lss) {
                long st = ((Number) m.get("stock")).longValue();
                long sf = ((Number) m.get("safety_stock")).longValue();
                Map<String, Object> it = new LinkedHashMap<>();
                it.put("name", str(m.get("name")));
                it.put("val", st + " / 安全 " + sf);
                it.put("pct", sf > 0 ? Math.round(st * 100.0 / sf) : 0);
                stockAlert.add(it);
            }

            // ---------- 趋势（近 14 天） ----------
            Map<String, Object> tCnt = trendOf("lc_spectacle_order", orderW, "COUNT(*)");
            Map<String, Object> tAmt = trendOf("lc_spectacle_order", orderW, "IFNULL(SUM(total_amount),0)");
            List<Object> wan = new ArrayList<>();
            for (Object o : (List<Object>) tAmt.get("v")) {
                wan.add(Math.round(((Number) o).doubleValue() / 100.0) / 100.0);
            }
            Map<String, Object> chartTrend = new LinkedHashMap<>();
            chartTrend.put("kind", "axis");
            chartTrend.put("x", tCnt.get("x"));
            chartTrend.put("series", Arrays.asList(wan, tCnt.get("v")));

            Map<String, Object> tTry = trendOf("lc_tryon_record", bindW_ok(bindW), "COUNT(*)");
            Map<String, Object> chartTryRecord = new LinkedHashMap<>();
            chartTryRecord.put("kind", "axis");
            chartTryRecord.put("x", tTry.get("x"));
            chartTryRecord.put("series", Collections.singletonList(tTry.get("v")));

            List<Object> sx = new ArrayList<>();
            List<Object> sy = new ArrayList<>();
            for (Object o : storeRank) {
                Map<String, Object> m = (Map<String, Object>) o;
                sx.add(m.get("name"));
                sy.add(Double.parseDouble(str(m.get("val")).replace("¥", "").replace(",", "")));
            }
            Map<String, Object> chartStoreCompare = new LinkedHashMap<>();
            chartStoreCompare.put("kind", "axis");
            chartStoreCompare.put("x", sx);
            chartStoreCompare.put("series", Collections.singletonList(sy));

            // ---------- 饼图：订单来源 / 订单类型 / 退款状态 / 平台上架 / 品类 ----------
            Map<String, Object> charts = new LinkedHashMap<>();
            charts.put("chartTrend", chartTrend);
            charts.put("chartTryRecord", chartTryRecord);
            charts.put("chartStoreCompare", chartStoreCompare);

            Map<String, Object> chartChannel = pie("订单来源分布",
                    jdbc.queryForList("SELECT " + zh("order_source") + " AS n, COUNT(*) AS v "
                            + "FROM lc_spectacle_order" + orderW + " GROUP BY n ORDER BY v DESC"));
            charts.put("chartChannel", chartChannel);
            charts.put("chartOrderChannel", chartChannel);

            // 该图标题是「按金额占比」→ 传金额（万元），与图上的「万」单位一致
            charts.put("chartOrderType", pie("订单类型分布",
                    jdbc.queryForList("SELECT " + zh("order_type") + " AS n, "
                            + "ROUND(IFNULL(SUM(total_amount),0)/10000,2) AS v FROM lc_spectacle_order"
                            + orderW + " GROUP BY n ORDER BY v DESC")));

            charts.put("chartIncomeType", pie("订单类型金额",
                    jdbc.queryForList("SELECT " + zh("order_type") + " AS n, "
                            + "ROUND(IFNULL(SUM(total_amount),0),2) AS v FROM lc_spectacle_order" + orderW
                            + " GROUP BY n ORDER BY v DESC")));

            charts.put("chartRefund", pie("退款状态分布",
                    jdbc.queryForList("SELECT status AS n, COUNT(*) AS v FROM lc_store_refund" + orderW
                            + " GROUP BY status ORDER BY v DESC")));

            charts.put("chartPlatform", pie("各平台上架",
                    jdbc.queryForList("SELECT platform AS n, COUNT(*) AS v FROM lc_ai_publish_task"
                            + (single ? " WHERE store_id = " + targetStore : "")
                            + " GROUP BY platform ORDER BY v DESC")));

            charts.put("chartCategory", pie("商品品类分布",
                    jdbc.queryForList("SELECT IFNULL(NULLIF(product_category,''),'未分类') AS n, COUNT(*) AS v "
                            + "FROM lc_merchant_product WHERE factory_id = " + factoryId
                            + " GROUP BY n ORDER BY v DESC LIMIT 8")));

            charts.put("chartInventory", pie("库存分布",
                    jdbc.queryForList("SELECT IFNULL(NULLIF(product_category,''),'未分类') AS n, "
                            + "IFNULL(SUM(stock),0) AS v FROM lc_merchant_product WHERE factory_id = " + factoryId
                            + " GROUP BY n ORDER BY v DESC LIMIT 8")));

            charts.put("chartRevenue", chartTrend);

            // 转化漏斗：试戴 → 下单 → 已支付（全部来自真实记录）
            long paidCnt = cnt("SELECT COUNT(*) FROM lc_spectacle_order" + orderW
                    + " AND status IN ('PAID','COMPLETED','PICKED_UP')");
            List<Object> funnelItems = new ArrayList<>();
            funnelItems.add(item("试戴人次", tryonTotal));
            funnelItems.add(item("下单", orderTotal));
            funnelItems.add(item("已支付", paidCnt));
            Map<String, Object> chartFunnel = new LinkedHashMap<>();
            chartFunnel.put("kind", "cate");
            chartFunnel.put("items", funnelItems);
            charts.put("chartFunnel", chartFunnel);

            // 内容流量：近 14 天分发任务数
            Map<String, Object> tPub = trendOf("lc_ai_publish_task",
                    single ? " WHERE store_id = " + targetStore + " " : " WHERE 1=1 ", "COUNT(*)");
            Map<String, Object> chartContentFlow = new LinkedHashMap<>();
            chartContentFlow.put("kind", "axis");
            chartContentFlow.put("x", tPub.get("x"));
            chartContentFlow.put("series", Collections.singletonList(tPub.get("v")));
            charts.put("chartContentFlow", chartContentFlow);

            // 视频/内容效果：按平台上架成功与失败对比
            List<Map<String, Object>> vrs = jdbc.queryForList(
                    "SELECT platform AS n, SUM(CASE WHEN status='PUBLISHED' THEN 1 ELSE 0 END) AS p, "
                            + "SUM(CASE WHEN status<>'PUBLISHED' THEN 1 ELSE 0 END) AS f FROM lc_ai_publish_task"
                            + (single ? " WHERE store_id = " + targetStore : "")
                            + " GROUP BY platform ORDER BY p DESC LIMIT 8");
            List<Object> vx = new ArrayList<>();
            List<Object> vyPub = new ArrayList<>();
            List<Object> vyFail = new ArrayList<>();
            for (Map<String, Object> m : vrs) {
                vx.add(str(m.get("n")));
                vyPub.add(m.get("p") == null ? 0 : ((Number) m.get("p")).longValue());
                vyFail.add(m.get("f") == null ? 0 : ((Number) m.get("f")).longValue());
            }
            Map<String, Object> chartVideoEffect = new LinkedHashMap<>();
            chartVideoEffect.put("kind", "axis");
            chartVideoEffect.put("x", vx);
            chartVideoEffect.put("series", Arrays.asList(vyPub, vyFail));
            chartVideoEffect.put("legend", Arrays.asList("已发布", "未成功"));
            charts.put("chartVideoEffect", chartVideoEffect);

            // ===== 以下 9 个模块：后台已有对应功能与数据表（评论/出入库/营销/Agent/系统），
            //       这里全部接真实表，表为空时如实返回 0 条，不再返回「无此数据源」 =====

            // 评论管理（lc_review + lc_social_comment，无门店列 → 全站口径）
            charts.put("chartComment", pie("评论状态分布",
                    jdbc.queryForList("SELECT status AS n, COUNT(*) AS v FROM lc_review GROUP BY status ORDER BY v DESC")));

            // 出库类型分布
            charts.put("chartOutType", pie("出库类型分布",
                    jdbc.queryForList("SELECT IFNULL(NULLIF(outbound_type,''),'未分类') AS n, COUNT(*) AS v "
                            + "FROM lc_outbound_order" + bindW + " GROUP BY n ORDER BY v DESC")));

            // 进销存动态（近 14 天入库 / 出库）
            Map<String, Object> tin = trendOf("lc_inbound_order", bindW, "COUNT(*)");
            Map<String, Object> tout = trendOf("lc_outbound_order", bindW, "COUNT(*)");
            Map<String, Object> chartFlow = new LinkedHashMap<>();
            chartFlow.put("kind", "axis");
            chartFlow.put("x", tin.get("x"));
            chartFlow.put("series", Arrays.asList(tin.get("v"), tout.get("v")));
            charts.put("chartFlow", chartFlow);

            // 营销活动类型分布
            charts.put("chartMarketing", pie("营销活动类型",
                    jdbc.queryForList("SELECT IFNULL(NULLIF(promo_type,''),'未分类') AS n, COUNT(*) AS v "
                            + "FROM lc_store_promotion" + bindW + " GROUP BY n ORDER BY v DESC")));

            // 活动渠道/状态分布
            charts.put("chartMktChannel", pie("活动状态分布",
                    jdbc.queryForList("SELECT IFNULL(NULLIF(status,''),'未知') AS n, COUNT(*) AS v "
                            + "FROM lc_store_promotion" + bindW + " GROUP BY n ORDER BY v DESC")));

            // Agent 任务状态 / 负载
            charts.put("chartAgentStatus", pie("Agent 任务状态",
                    jdbc.queryForList("SELECT IFNULL(NULLIF(status,''),'未知') AS n, COUNT(*) AS v "
                            + "FROM lc_agent_task" + bindW + " GROUP BY n ORDER BY v DESC")));
            charts.put("chartAgentLoad", pie("Agent 类型负载",
                    jdbc.queryForList("SELECT IFNULL(NULLIF(agent_type,''),'通用') AS n, COUNT(*) AS v "
                            + "FROM lc_agent_task" + bindW + " GROUP BY n ORDER BY v DESC")));

            // 错误日志：Agent 任务失败数 + 今日异常
            long agentErr = cnt("SELECT COUNT(*) FROM lc_agent_task" + bindW
                    + " AND (error_message IS NOT NULL AND error_message <> '')");
            long publishErr = cnt("SELECT COUNT(*) FROM lc_ai_publish_task"
                    + (single ? " WHERE store_id = " + targetStore : "")
                    + (single ? " AND" : " WHERE") + " status <> 'PUBLISHED'");
            long sysLogToday = cnt("SELECT COUNT(*) FROM lc_sys_log WHERE created_at >= CURDATE()");
            long sysLogErr = cnt("SELECT COUNT(*) FROM lc_sys_log WHERE result IS NOT NULL AND result NOT IN ('SUCCESS','成功','OK')");
            List<Object> errItems = new ArrayList<>();
            errItems.add(item("Agent 异常", agentErr));
            errItems.add(item("分发未成功", publishErr));
            errItems.add(item("系统日志异常", sysLogErr));
            errItems.add(item("退款中", refundCnt));
            Map<String, Object> chartErrorLog = new LinkedHashMap<>();
            chartErrorLog.put("kind", "cate");
            chartErrorLog.put("items", errItems);
            charts.put("chartErrorLog", chartErrorLog);

            // 系统运行状态：取自 JVM / 数据库的真实运行时指标
            Runtime rt = Runtime.getRuntime();
            long heapUsedMb = (rt.totalMemory() - rt.freeMemory()) / 1048576L;
            long heapMaxMb = rt.maxMemory() / 1048576L;
            long uptimeMin = java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime() / 60000L;
            long tableCnt = cnt("SELECT COUNT(*) FROM information_schema.TABLES WHERE TABLE_SCHEMA = DATABASE()");
            List<Object> sysItems = new ArrayList<>();
            sysItems.add(item("堆内存(MB)", heapUsedMb + " / " + heapMaxMb));
            sysItems.add(item("运行时长(分)", uptimeMin));
            sysItems.add(item("CPU 核数", rt.availableProcessors()));
            sysItems.add(item("数据表数", tableCnt));
            sysItems.add(item("活动线程", Thread.activeCount()));
            sysItems.add(item("今日系统日志", sysLogToday));
            sysItems.add(item("系统日志异常", sysLogErr));
            Map<String, Object> chartSystem = new LinkedHashMap<>();
            chartSystem.put("kind", "cate");
            chartSystem.put("items", sysItems);
            charts.put("chartSystem", chartSystem);

            // ---------- 表格 ----------
            List<Map<String, Object>> ods = jdbc.queryForList(
                    "SELECT o.order_no, o.status, o.total_amount, o.created_at, "
                            + zh("o.order_type") + " AS ot, " + zh("o.order_source") + " AS os, "
                            + "IFNULL(s.store_name,'-') AS sn, IFNULL(NULLIF(o.staff_name,''),'-') AS sf "
                            + "FROM lc_spectacle_order o LEFT JOIN lc_store s ON s.id = o.store_id"
                            + (single ? " WHERE o.store_id = " + targetStore : " WHERE o.store_id IN (" + allIds + ")")
                            + " ORDER BY o.created_at DESC LIMIT 8");
            List<Object> orderTable = new ArrayList<>();
            for (Map<String, Object> m : ods) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("no", str(m.get("order_no")));
                row.put("name", str(m.get("order_no")));
                row.put("store", str(m.get("sn")));
                row.put("type", str(m.get("ot")));
                row.put("source", str(m.get("os")));
                row.put("staff", str(m.get("sf")));
                row.put("amount", "¥" + AMT.format(num(m.get("total_amount"))));
                row.put("status", str(m.get("status")));
                row.put("time", ts(m.get("created_at")));
                orderTable.add(row);
            }

            List<Map<String, Object>> gts = jdbc.queryForList(
                    "SELECT COALESCE(NULLIF(o.staff_name,''), CONCAT('导购#', o.guide_id)) AS name, "
                            + "COUNT(*) AS c, IFNULL(SUM(o.total_amount),0) AS amt FROM lc_spectacle_order o"
                            + orderW + " AND o.staff_name IS NOT NULL AND o.staff_name <> '' "
                            + "GROUP BY name ORDER BY amt DESC LIMIT 10");
            List<Object> guideTable = new ArrayList<>();
            for (Map<String, Object> m : gts) {
                long c = ((Number) m.get("c")).longValue();
                double a = ((Number) m.get("amt")).doubleValue();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("name", str(m.get("name")));
                row.put("cnt", c + " 笔");
                row.put("amount", "¥" + AMT.format(a));
                row.put("avgPrice", c > 0 ? "¥" + AMT.format(a / c) : "¥0.00");
                guideTable.add(row);
            }

            List<Map<String, Object>> its = jdbc.queryForList(
                    "SELECT name, IFNULL(product_no,'-') AS pn, IFNULL(brand,'-') AS brand, "
                            + "IFNULL(product_category,'-') AS cat, IFNULL(stock,0) AS stock, "
                            + "IFNULL(safety_stock,0) AS sf, IFNULL(supplier,'-') AS sup, "
                            + "IFNULL(retail_price,0) AS rp "
                            + "FROM lc_merchant_product WHERE factory_id = " + factoryId
                            + " ORDER BY stock ASC LIMIT 10");
            List<Object> inventoryTable = new ArrayList<>();
            for (Map<String, Object> m : its) {
                long st = ((Number) m.get("stock")).longValue();
                long sf = ((Number) m.get("sf")).longValue();
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("name", str(m.get("name")));
                row.put("no", str(m.get("pn")));
                row.put("brand", str(m.get("brand")));
                row.put("type", str(m.get("cat")));
                row.put("stock", String.valueOf(st));
                row.put("safety", String.valueOf(sf));
                row.put("amount", "¥" + AMT.format(num(m.get("rp"))));
                row.put("supplier", str(m.get("sup")));
                row.put("status", st < sf ? "低库存" : "正常");
                inventoryTable.add(row);
            }

            List<Map<String, Object>> fts = jdbc.queryForList(
                    "SELECT st.settlement_no, IFNULL(s.store_name, CONCAT('门店#', st.store_id)) AS sname, "
                            + "IFNULL(st.order_count,0) AS oc, IFNULL(st.total_amount,0) AS ta, "
                            + "IFNULL(st.commission_amount,0) AS ca, IFNULL(st.net_amount,0) AS na, st.status, st.created_at "
                            + "FROM lc_settlement st LEFT JOIN lc_store s ON s.id = st.store_id "
                            + (single ? " WHERE st.store_id = " + targetStore : "")
                            + " ORDER BY st.created_at DESC LIMIT 10");
            List<Object> financeTable = new ArrayList<>();
            for (Map<String, Object> m : fts) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("no", str(m.get("settlement_no")));
                row.put("name", str(m.get("settlement_no")));
                row.put("store", str(m.get("sname")));
                row.put("cnt", str(m.get("oc")));
                row.put("amount", "¥" + AMT.format(num(m.get("ta"))));
                row.put("commission", "¥" + AMT.format(num(m.get("ca"))));
                row.put("net", "¥" + AMT.format(num(m.get("na"))));
                row.put("status", str(m.get("status")));
                row.put("time", ts(m.get("created_at")));
                financeTable.add(row);
            }

            List<Map<String, Object>> pts = jdbc.queryForList(
                    "SELECT title, platform, status, created_at FROM lc_ai_publish_task"
                            + (single ? " WHERE store_id = " + targetStore : "")
                            + " ORDER BY created_at DESC LIMIT 10");
            List<Object> marketingTable = new ArrayList<>();
            for (Map<String, Object> m : pts) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("name", str(m.get("title")));
                row.put("title", str(m.get("title")));
                row.put("platform", str(m.get("platform")));
                row.put("status", str(m.get("status")));
                row.put("time", ts(m.get("created_at")));
                marketingTable.add(row);
            }

            Map<String, Object> ranks = new LinkedHashMap<>();
            ranks.put("storeRank", storeRank);
            ranks.put("tryRank", tryRank);
            ranks.put("guideRank", guideRank.isEmpty() ? null : guideRank);
            ranks.put("contentRank", contentRank.isEmpty() ? null : contentRank);
            // 库存预警：空列表是有意义的真实结果（真的没有低库存商品），不要退化成 null
            ranks.put("stockAlert", stockAlert);
            ranks.put("stockAlertDetail", stockAlert);

            // Agent 任务台账（lc_agent_task，后台「数字员工」功能写入）
            List<Map<String, Object>> ats = jdbc.queryForList(
                    "SELECT title, agent_type, status, IFNULL(tokens_used,0) AS tk, created_at, "
                            + "IFNULL(NULLIF(triggered_by,''),'-') AS byw FROM lc_agent_task"
                            + bindW + " ORDER BY created_at DESC LIMIT 10");
            List<Object> agentTable = new ArrayList<>();
            for (Map<String, Object> m : ats) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("name", str(m.get("title")));
                row.put("type", str(m.get("agent_type")));
                row.put("status", str(m.get("status")));
                row.put("cnt", String.valueOf(m.get("tk")));
                row.put("staff", str(m.get("byw")));
                row.put("time", ts(m.get("created_at")));
                agentTable.add(row);
            }

            // 系统日志（lc_sys_log，414 条真实数据）
            List<Map<String, Object>> sls = jdbc.queryForList(
                    "SELECT IFNULL(NULLIF(operation,''),'-') AS op, IFNULL(NULLIF(module,''),'-') AS md, "
                            + "IFNULL(NULLIF(result,''),'-') AS rs, IFNULL(NULLIF(username,''),'-') AS un, "
                            + "IFNULL(NULLIF(detail,''),'-') AS dt, created_at FROM lc_sys_log "
                            + "ORDER BY created_at DESC LIMIT 10");
            List<Object> logTable = new ArrayList<>();
            for (Map<String, Object> m : sls) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("name", str(m.get("op")));
                row.put("type", str(m.get("md")));
                row.put("status", str(m.get("rs")));
                row.put("staff", str(m.get("un")));
                row.put("detail", str(m.get("dt")));
                row.put("time", ts(m.get("created_at")));
                logTable.add(row);
            }

            Map<String, Object> tables = new LinkedHashMap<>();
            tables.put("orderTable", orderTable);
            tables.put("guideTable", guideTable.isEmpty() ? null : guideTable);
            tables.put("inventoryTable", inventoryTable.isEmpty() ? null : inventoryTable);
            tables.put("marketingTable", marketingTable.isEmpty() ? null : marketingTable);
            tables.put("financeTable", financeTable.isEmpty() ? null : financeTable);
            tables.put("agentTable", agentTable.isEmpty() ? null : agentTable);
            tables.put("logTable", logTable.isEmpty() ? null : logTable);

            // ---------- 汇总 ----------
            Map<String, Object> scope = new LinkedHashMap<>();
            scope.put("storeId", single ? targetStore : null);
            scope.put("storeName", storeName);
            scope.put("storeCount", storeCount);
            scope.put("factoryWide", !single);

            r.put("success", true);
            r.put("generatedAt", FULL.format(new Date()));
            r.put("scope", scope);
            r.put("kpi", kpi);
            r.put("ranks", ranks);
            r.put("tables", tables);
            r.put("charts", charts);
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", String.valueOf(e.getMessage()));
        }
        return r;
    }

    /** lc_tryon_record 等表没有 WHERE 前缀时要补，这里统一成 " WHERE ..." 形式 */
    private String bindW_ok(String bindW) {
        return bindW == null || bindW.trim().isEmpty() ? " WHERE 1=1 " : bindW;
    }

    /** 饼图结构 {kind:'pie', items:[{name,value}]} */
    private Map<String, Object> pie(String title, List<Map<String, Object>> rs) {
        List<Object> items = new ArrayList<>();
        for (Map<String, Object> m : rs) {
            Object n = m.get("n");
            Object v = m.get("v");
            if (n == null) continue;
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("name", str(n));
            it.put("value", v == null ? 0 : v);
            items.add(it);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("kind", "pie");
        r.put("title", title);
        r.put("items", items);
        return r;
    }

    /** 近 14 天按天聚合（expr 为聚合表达式），缺的天补 0；返回 {x:[MM-dd], v:[数值]} */
    private Map<String, Object> trendOf(String table, String where, String expr) {
        List<Map<String, Object>> rs = jdbc.queryForList(
                "SELECT DATE(created_at) d, " + expr + " v FROM " + table
                        + where + " AND created_at >= DATE_SUB(CURDATE(), INTERVAL 13 DAY) "
                        + "GROUP BY DATE(created_at) ORDER BY d");
        Map<String, Double> map = new LinkedHashMap<>();
        for (Map<String, Object> m : rs) {
            Object v = m.get("v");
            map.put(String.valueOf(m.get("d")), v == null ? 0d : ((Number) v).doubleValue());
        }
        List<Object> x = new ArrayList<>();
        List<Object> y = new ArrayList<>();
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_MONTH, -13);
        for (int i = 0; i < 14; i++) {
            Date d = cal.getTime();
            x.add(MD.format(d));
            Double v = map.get(YMD.format(d));
            y.add(v == null ? 0 : v);
            cal.add(Calendar.DAY_OF_MONTH, 1);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("x", x);
        r.put("v", y);
        return r;
    }

    private long cnt(String sql) {
        Long v = jdbc.queryForObject(sql, Long.class);
        return v == null ? 0L : v;
    }

    private double dbl(String sql) {
        java.math.BigDecimal v = jdbc.queryForObject(sql, java.math.BigDecimal.class);
        return v == null ? 0 : v.doubleValue();
    }

    private String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    /**
     * 库内枚举 → 中文展示名（SQL 内联 CASE，兼容 MySQL 5.7；GROUP BY 用别名，故 select 与 group 天然一致）。
     * 覆盖订单类型 / 渠道 / 来源三类枚举：NORMAL / WALK_IN / GUIDE / ONLINE / AGENT / STORE。
     */
    private String zh(String col) {
        return "CASE " + col
                + " WHEN 'NORMAL' THEN '普通订单'"
                + " WHEN 'WALK_IN' THEN '到店散客'"
                + " WHEN 'GUIDE' THEN '导购开单'"
                + " WHEN 'ONLINE' THEN '线上订单'"
                + " WHEN 'AGENT' THEN '智能体'"
                + " WHEN 'STORE' THEN '门店订单'"
                + " ELSE IFNULL(NULLIF(" + col + ",''),'其他') END";
    }

    private double num(Object o) {
        return o == null ? 0 : ((Number) o).doubleValue();
    }

    private Map<String, Object> item(String name, Object value) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("value", value);
        return m;
    }

    /** 2026-09-29T22:49:12.123 -> 2026-09-29 22:49 */
    private String ts(Object o) {
        String s = str(o).replace('T', ' ');
        return s.length() > 16 ? s.substring(0, 16) : s;
    }
}

package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.MerchantAnalyticsService;
import com.lenscabin.merchant.service.MerchantStoreRankingService;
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
    private final MerchantStoreRankingService storeRanking;
    private final MerchantAnalyticsService analytics;

    public MerchantBoardStatsController(JdbcTemplate jdbc, MerchantStoreRankingService storeRanking,
                                        MerchantAnalyticsService analytics) {
        this.jdbc = jdbc;
        this.storeRanking = storeRanking;
        this.analytics = analytics;
    }

    private static final DecimalFormat AMT = new DecimalFormat("#,##0.00");
    private static final DecimalFormat INT = new DecimalFormat("#,##0");
    private static final SimpleDateFormat YMD = new SimpleDateFormat("yyyy-MM-dd");
    private static final SimpleDateFormat MD = new SimpleDateFormat("MM-dd");
    private static final SimpleDateFormat FULL = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

    @GetMapping("/stats")
    public Map<String, Object> stats(@RequestParam(value = "storeId", required = false) Long storeIdParam,
                                     @RequestParam(value = "range", required = false, defaultValue = "30") String range,
                                     @RequestParam(value = "arange", required = false, defaultValue = "30") String arange) {
        return statsFor(MerchantSessionUtils.currentFactoryId(),
                MerchantSessionUtils.currentRole(),
                MerchantSessionUtils.currentStoreId(),
                storeIdParam,
                range,
                arange);
    }

    /** 本店是否该商家的母店（同 factory 下最早创建的 SELF 门店），判据与 MerchantScope.isMasterStore 一致 */
    private boolean isMasterStore(Long storeId, Long factoryId) {
        if (storeId == null || factoryId == null) return false;
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id FROM lc_store WHERE factory_id = ? AND UPPER(store_type) = 'SELF' ORDER BY id ASC LIMIT 1",
                    factoryId);
            return !rows.isEmpty() && ((Number) rows.get(0).get("id")).longValue() == storeId.longValue();
        } catch (Exception e) {
            return false;
        }
    }

    /** 目标门店是否属于同一商家 */
    private boolean isSameFactory(Long storeId, Long factoryId) {
        if (storeId == null || factoryId == null) return false;
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT factory_id FROM lc_store WHERE id = ?", storeId);
            return !rows.isEmpty() && rows.get(0).get("factory_id") != null
                    && ((Number) rows.get(0).get("factory_id")).longValue() == factoryId.longValue();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 同一套统计口径的可复用入口（2026-11-09 为店员端 App 抽出）。
     *
     * <p>为什么用参数而不是各自读会话：App 走 Bearer token，没有 session，
     * 若在 App 侧另写一份 SQL，同一个「今日营收」会出现两个数（这是本项目反复踩过的口径分裂）。
     * 因此 PC 大屏与 App 经营分析<b>共用本方法</b>，会话版只是把 session 的值传进来。
     *
     * @param factoryId      厂商 ID（App 侧由 storeId 反查 lc_store.factory_id 得到）
     * @param role           角色字符串，决定能否跨门店
     * @param sessionStoreId 当前登录门店，非 FACTORY_ADMIN 时锁定该门店
     * @param storeIdParam   指定门店，仅 FACTORY_ADMIN 有意义
     */
    public Map<String, Object> statsFor(Long factoryId, String role, Long sessionStoreId,
                                        Long storeIdParam) {
        return statsFor(factoryId, role, sessionStoreId, storeIdParam, "30", "30");
    }

    /**
     * 2026-12-20 新增 range 参数：门店业绩排行的时间维度（今日/7天/30天/本月/全部）。
     * arange 参数：经营分析的时间维度（7/30/全部），与门店排行的维度独立。
     * 旧签名保留为重载，App 端调用不受影响。
     */
    public Map<String, Object> statsFor(Long factoryId, String role, Long sessionStoreId,
                                        Long storeIdParam, String range, String arange) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            if (factoryId == null) {
                r.put("success", false);
                r.put("error", "未登录或会话已过期");
                return r;
            }
            boolean factoryAdmin = "FACTORY_ADMIN".equals(role);
            /* 2026-12-02：母店（本厂最早创建的 SELF 门店，如 865）按「全厂 + 可下钻单店」处理。
               原来非 FACTORY_ADMIN 一律锁死在自己门店，导致母店打不开 /merchant/stores/4/fullscreen
               的数据（接口回「无权查看其他门店数据」），也看不到全厂汇总。 */
            boolean masterStore = isMasterStore(sessionStoreId, factoryId);

            // ---- 维度解析 ----
            Long targetStore;
            if (factoryAdmin || masterStore) {
                targetStore = storeIdParam;                  // null = 全厂汇总
                if (targetStore != null && !isSameFactory(targetStore, factoryId)) {
                    r.put("success", false);
                    r.put("error", "无权查看其他商家的门店数据");
                    return r;
                }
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

            // 好评率：lc_review（C 端顾客评价，site_id 维度）。0 条评价时给「无样本」，
            // 不把「没有评价」算成 0% 或 100%（分母为 0 的比率没有意义）
            String revW = single ? " WHERE site_id = " + targetStore : "";
            Long revAll = cntQ("SELECT COUNT(*) FROM lc_review" + revW);
            Long revGood = cntQ("SELECT COUNT(*) FROM lc_review" + revW
                    + (revW.isEmpty() ? " WHERE" : " AND") + " rating >= 4");
            if (revAll != null && revAll > 0) {
                long good = revGood == null ? 0L : revGood;
                kpi.put("好评率", Arrays.asList(String.format("%.1f%%", good * 100.0 / revAll),
                        "好评 " + INT.format(good) + " / 共 " + INT.format(revAll) + " 条评价"));
            } else {
                kpi.put("好评率", Arrays.asList("无样本",
                        "0 条评价 · 采集入口 /review/{订单号}"));
            }

            // 转化率：试戴顾客中产生成交的比例（lc_tryon_record.customer_id ↔ 订单 member_id）
            // 门店零售口径「试戴 → 成交」，不用订单数/试戴人次（跨渠道会虚高）
            String ttW = single ? " AND t.store_id = " + targetStore : "";
            Long tryonUsers = cntQ("SELECT COUNT(DISTINCT t.customer_id) FROM lc_tryon_record t"
                    + " WHERE t.customer_id IS NOT NULL" + ttW);
            Long convUsers = cntQ("SELECT COUNT(DISTINCT t.customer_id) FROM lc_tryon_record t"
                    + " JOIN lc_spectacle_order o ON o.member_id = t.customer_id AND o.store_id = t.store_id"
                    + " WHERE t.customer_id IS NOT NULL" + ttW);
            if (tryonUsers != null && tryonUsers > 0) {
                long cv = convUsers == null ? 0L : convUsers;
                kpi.put("转化率", Arrays.asList(String.format("%.1f%%", cv * 100.0 / tryonUsers),
                        "试戴顾客成交 " + INT.format(cv) + " / " + INT.format(tryonUsers) + " 人"));
            }
            kpi.put("在线门店", Arrays.asList(INT.format(activeStore),
                    single ? "本店状态" : "共 " + storeCount + " 家门店"));
            kpi.put("在岗导购", Arrays.asList(INT.format(staffCnt),
                    orderTotal > 0 && staffCnt > 0 ? "人均订单 " + String.format("%.1f", orderTotal * 1.0 / staffCnt) + " 笔" : "暂无订单"));
            kpi.put("试戴机在线", Arrays.asList(INT.format(deviceCnt), "累计试戴 " + INT.format(tryonTotal) + " 人次"));
            kpi.put("在售商品", Arrays.asList(INT.format(productCnt),
                    lowStockCnt > 0 ? "低库存 " + lowStockCnt + " 款" : "工厂商品库"));

            // ================= KPI 补充（2026-11-03） =================
            // 背景：大屏去演示数据后，两页各有 68 项指标显示「— / 暂无数据来源」。
            // 本段把其中「现有业务表能算出真值」的接上真值（哪怕真值是 0），
            // 仍然算不出来的（无对应表 / 无埋点 / 无归因口径）继续显示「—」，绝不编数字。
            // 安全：cntQ / dblQ 单条 SQL 失败只返回 null，只是该项保持「—」，不会让整个接口 500。
            String cW = single ? " WHERE store_id = " + targetStore : "";

            // ---- 交易 ----
            Long mallOrder = cntQ("SELECT COUNT(*) FROM lc_order" + orderW);
            Long mallToday = cntQ("SELECT COUNT(*) FROM lc_order" + orderW + " AND created_at >= CURDATE()");
            if (mallOrder != null) {
                kpi.put("商品订单", Arrays.asList(INT.format(mallOrder),
                        "今日 " + INT.format(mallToday == null ? 0L : mallToday) + " 笔（商城单）"));
            }
            Long gbOrder = cntQ("SELECT COUNT(*) FROM lc_group_buy_order" + cW);
            if (gbOrder != null) {
                kpi.put("拼团订单", Arrays.asList(INT.format(gbOrder), "累计拼团成团订单"));
            }
            Long flashAct = cntQ("SELECT COUNT(*) FROM lc_flash_sale" + cW);
            Long flashOrder = cntQ("SELECT COUNT(*) FROM lc_flash_sale" + cW + " AND status = 'RUNNING'");
            if (flashAct != null) {
                // 秒杀订单数在库里没有独立明细表，只能如实报「活动 / 进行中」，
                // 订单量按进行中活动下的订单口径算不出来 → 报 0 并写明依据，不编数字。
                kpi.put("秒杀订单", Arrays.asList("0",
                        "秒杀活动 " + INT.format(flashAct) + " 场 · 进行中 " + INT.format(flashOrder == null ? 0L : flashOrder)));
            }
            Long fisOrders = cntQ("SELECT COUNT(*) FROM lc_fission_member"
                    + (single ? " WHERE store_id = " + targetStore + " AND " : " WHERE ")
                    + "order_no IS NOT NULL AND order_no <> ''");
            Long fisTotal = cntQ("SELECT COUNT(*) FROM lc_fission_member" + cW);
            if (fisOrders != null) {
                kpi.put("裂变订单", Arrays.asList(INT.format(fisOrders),
                        "裂变会员 " + INT.format(fisTotal == null ? 0L : fisTotal) + " 人"));
            }
            kpi.put("退款金额", Arrays.asList("¥" + AMT.format(refundAmt),
                    "售后单 " + refundCnt + " 笔（含已结案）"));
            Long refundOpen = cntQ("SELECT COUNT(*) FROM lc_store_refund" + orderW
                    + " AND status IN ('SUBMITTED','RETURN_SHIPPED','APPROVED')");
            if (refundOpen != null) {
                kpi.put("待处理退款", Arrays.asList(INT.format(refundOpen), "共 " + refundCnt + " 笔售后单"));
            }

            // ---- 门店 ----
            kpi.put("门店总数", Arrays.asList(INT.format(storeCount), "在营 " + INT.format(activeStore) + " 家"));
            Long tryonStores = cntQ("SELECT COUNT(DISTINCT store_id) FROM lc_tryon_device" + cW);
            if (tryonStores != null) {
                kpi.put("试戴门店", Arrays.asList(INT.format(tryonStores), "试戴机 " + INT.format(deviceCnt) + " 台"));
                kpi.put("非试戴门店", Arrays.asList(INT.format(Math.max(0, storeCount - tryonStores)), "未部署试戴机"));
            }
            Long tryonToday = cntQ("SELECT COUNT(*) FROM lc_tryon_record" + orderW + " AND created_at >= CURDATE()");
            if (tryonToday != null) {
                kpi.put("今日试戴人次", Arrays.asList(INT.format(tryonToday), "累计 " + INT.format(tryonTotal) + " 人次"));
            }
            Long guideOrders = cntQ("SELECT COUNT(*) FROM lc_spectacle_order" + orderW
                    + " AND staff_name IS NOT NULL AND staff_name <> ''");
            if (guideOrders != null) {
                kpi.put("导购订单", Arrays.asList(INT.format(guideOrders),
                        "占全部订单 " + (orderTotal > 0 ? Math.round(guideOrders * 100.0 / orderTotal) : 0) + "%"));
            }
            Double tryonAvgSec = dblQ("SELECT IFNULL(AVG(duration_sec),0) FROM lc_tryon_record" + orderW
                    + " AND duration_sec > 0");
            if (tryonAvgSec != null) {
                kpi.put("试戴平均时长", Arrays.asList(String.format("%.0f 秒", tryonAvgSec), "单次试戴有效时长"));
            }
            try {
                List<Map<String, Object>> stAvg = jdbc.queryForList(
                        "SELECT s.store_name AS n, COUNT(o.id) AS c, IFNULL(SUM(o.total_amount),0) AS amt "
                                + "FROM lc_store s LEFT JOIN lc_spectacle_order o ON o.store_id = s.id "
                                + "WHERE s.factory_id = ?" + (single ? " AND s.id = " + targetStore : "")
                                // MySQL 5.7 不允许在 ORDER BY 里对聚合别名再运算，这里写回原表达式
                                + " GROUP BY s.id, s.store_name HAVING COUNT(o.id) > 0 "
                                + "ORDER BY (IFNULL(SUM(o.total_amount),0) / COUNT(o.id)) DESC LIMIT 1", factoryId);
                if (!stAvg.isEmpty()) {
                    Map<String, Object> m0 = stAvg.get(0);
                    double a0 = num(m0.get("amt"));
                    long c0 = ((Number) m0.get("c")).longValue();
                    kpi.put("门店客单价对比", Arrays.asList("¥" + AMT.format(c0 > 0 ? a0 / c0 : 0),
                            "最高：" + str(m0.get("n"))));
                }
            } catch (Exception ignore) { /* 该项保持「—」 */ }

            // ---- 库存 ----
            Long inboundToday = cntQ("SELECT COUNT(*) FROM lc_inbound_order" + orderW + " AND created_at >= CURDATE()");
            Long inboundAll = cntQ("SELECT COUNT(*) FROM lc_inbound_order" + orderW);
            if (inboundToday != null) {
                kpi.put("今日入库", Arrays.asList(INT.format(inboundToday),
                        "累计 " + INT.format(inboundAll == null ? 0L : inboundAll) + " 单"));
            }
            Long outboundToday = cntQ("SELECT COUNT(*) FROM lc_outbound_order" + orderW + " AND created_at >= CURDATE()");
            Long outboundAll = cntQ("SELECT COUNT(*) FROM lc_outbound_order" + orderW);
            if (outboundToday != null) {
                kpi.put("今日出库", Arrays.asList(INT.format(outboundToday),
                        "累计 " + INT.format(outboundAll == null ? 0L : outboundAll) + " 单"));
            }
            Double frameQty = dblQ("SELECT IFNULL(SUM(quantity),0) FROM lc_store_frame_inventory" + cW);
            Long frameSku = cntQ("SELECT COUNT(*) FROM lc_store_frame_inventory" + cW);
            if (frameQty != null) {
                kpi.put("库存总量", Arrays.asList(INT.format(frameQty) + " 副",
                        "镜架 SKU " + INT.format(frameSku == null ? 0L : frameSku) + " 个"));
            }
            kpi.put("低于安全库存", Arrays.asList(INT.format(lowStockCnt),
                    lowStockCnt > 0 ? "按商品库安全库存判定" : "无低于安全线商品"));

            // 滞压库存：门店有货，但该镜架 90 天内 0 成交（lc_spectacle_order.frame_id 关联）
            String idleW = single ? " AND i.store_id = " + targetStore : "";
            String idleSql = " FROM lc_store_frame_inventory i WHERE i.quantity > 0"
                    + " AND NOT EXISTS (SELECT 1 FROM lc_spectacle_order o WHERE o.frame_id = i.frame_id"
                    + " AND o.store_id = i.store_id AND o.created_at >= DATE_SUB(NOW(), INTERVAL 90 DAY))" + idleW;
            Long idleSku = cntQ("SELECT COUNT(DISTINCT i.frame_id)" + idleSql);
            Double idleQty = dblQ("SELECT IFNULL(SUM(i.quantity),0)" + idleSql);
            if (idleSku != null) {
                kpi.put("滞压库存", Arrays.asList(INT.format(idleQty == null ? 0d : idleQty) + " 副",
                        "90 天零动销 " + INT.format(idleSku) + " 款"));
            }

            Long stocktakeOpen = cntQ("SELECT COUNT(DISTINCT store_id) FROM lc_stocktake"
                    + (single ? " WHERE store_id = " + targetStore + " AND status <> 'COMPLETED'"
                              : " WHERE status <> 'COMPLETED'"));
            if (stocktakeOpen != null) {
                kpi.put("待盘点门店", Arrays.asList(INT.format(stocktakeOpen), "进行中的盘点任务"));
            }
            Long aiInbound = cntQ("SELECT COUNT(*) FROM ai_warehouse_inout_draft");
            if (aiInbound != null) {
                kpi.put("AI自动入库", Arrays.asList(INT.format(aiInbound), "AI 生成待确认入库单"));
            }

            // ---- 营销活动 ----
            Long actRunning = cntQ("SELECT COUNT(*) FROM lc_group_buy"
                    + (single ? " WHERE store_id = " + targetStore + " AND " : " WHERE ")
                    + "start_time IS NOT NULL AND end_time IS NOT NULL AND start_time <= NOW() AND end_time >= NOW()");
            if (actRunning != null) {
                kpi.put("进行中活动", Arrays.asList(INT.format(actRunning), "时间窗内的拼团活动"));
            }
            Long fisMonth = cntQ("SELECT COUNT(*) FROM lc_fission_member"
                    + (single ? " WHERE store_id = " + targetStore + " AND " : " WHERE ")
                    + "joined_at >= DATE_FORMAT(CURDATE(),'%Y-%m-01')");
            Long fisAll = cntQ("SELECT COUNT(*) FROM lc_fission_member" + cW);
            if (fisMonth != null) {
                kpi.put("裂变新增", Arrays.asList(INT.format(fisMonth),
                        "本月新增，累计 " + INT.format(fisAll == null ? 0L : fisAll) + " 人"));
            }
            Double couponUsed = dblQ("SELECT IFNULL(SUM(used_quantity),0) FROM lc_coupon" + cW);
            Double couponAll = dblQ("SELECT IFNULL(SUM(total_quantity),0) FROM lc_coupon" + cW);
            if (couponUsed != null && couponAll != null && couponAll > 0) {
                kpi.put("优惠券核销率", Arrays.asList(String.format("%.1f%%", couponUsed * 100.0 / couponAll),
                        "已核销 " + couponUsed.intValue() + " / 发放 " + couponAll.intValue()));
            }

            // 拼团成团率：按 lc_group_buy_order 的 group_id 聚合，成团 = 成员数 ≥ 活动成团人数
            // 注意：HAVING 里必须写回聚合表达式，MySQL 5.7 不允许引用聚合别名（坑 #187）
            String gbW = single ? " AND g.store_id = " + targetStore : "";
            Long gbOpen = cntQ("SELECT COUNT(DISTINCT g.group_id) FROM lc_group_buy_order g"
                    + " WHERE g.group_id IS NOT NULL" + gbW);
            Long gbDone = cntQ("SELECT COUNT(*) FROM (SELECT g.group_id FROM lc_group_buy_order g"
                    + " JOIN lc_group_buy b ON b.id = g.group_buy_id"
                    + " WHERE g.group_id IS NOT NULL" + gbW
                    + " GROUP BY g.group_id HAVING COUNT(*) >= MAX(b.group_size)) t");
            if (gbOpen != null) {
                long open = gbOpen;
                long done = gbDone == null ? 0L : gbDone;
                kpi.put("拼团成团率", Arrays.asList(open > 0 ? String.format("%.1f%%", done * 100.0 / open) : "0.0%",
                        open > 0 ? "成团 " + done + " / 开团 " + open : "暂无开团（活动均为草稿）"));
            }

            // 引流订单：线上入口 + AI Agent 带来的订单（order_source 是订单落库时写入的真实归因）
            Long flowOnline = cntQ("SELECT COUNT(*) FROM lc_spectacle_order" + orderW + " AND order_source = 'ONLINE'");
            Long flowAgent = cntQ("SELECT COUNT(*) FROM lc_spectacle_order" + orderW + " AND order_source = 'AGENT'");
            Double flowAmt = dblQ("SELECT IFNULL(SUM(total_amount),0) FROM lc_spectacle_order" + orderW
                    + " AND order_source IN ('ONLINE','AGENT')");
            if (flowOnline != null && flowAgent != null) {
                long fo = flowOnline;
                long fa = flowAgent;
                kpi.put("引流订单", Arrays.asList(INT.format(fo + fa),
                        "线上 " + fo + " 笔 + Agent " + fa + " 笔 · ¥" + AMT.format(flowAmt == null ? 0d : flowAmt)));
            }

            // 引流转化率：非到店设备来源（线上/小程序/PC/自助机）的试戴顾客中成交的比例
            String onW = " WHERE t.customer_id IS NOT NULL AND t.source <> 'DEVICE'" + ttW;
            Long onUsers = cntQ("SELECT COUNT(DISTINCT t.customer_id) FROM lc_tryon_record t" + onW);
            Long onConv = cntQ("SELECT COUNT(DISTINCT t.customer_id) FROM lc_tryon_record t"
                    + " JOIN lc_spectacle_order o ON o.member_id = t.customer_id AND o.store_id = t.store_id" + onW);
            if (onUsers != null && onUsers > 0) {
                long oc = onConv == null ? 0L : onConv;
                kpi.put("引流转化率", Arrays.asList(String.format("%.1f%%", oc * 100.0 / onUsers),
                        "线上试戴 " + INT.format(onUsers) + " 人 · 成交 " + INT.format(oc) + " 人"));
            } else {
                kpi.put("引流转化率", Arrays.asList("无样本", "暂无线上来源试戴记录"));
            }
            Long faceRec = cntQ("SELECT COUNT(*) FROM lc_face_recommend" + cW);
            if (faceRec != null) {
                kpi.put("脸型推荐转化", Arrays.asList(INT.format(faceRec) + " 次",
                        faceRec > 0 ? "脸型推荐命中记录" : "暂无推荐记录"));
            }
            Long pkgCnt = cntQ("SELECT COUNT(*) FROM lc_prescription_package");
            if (pkgCnt != null) {
                kpi.put("配镜套餐", Arrays.asList(INT.format(pkgCnt) + " 个", "套餐模板"));
            }
            Long multiDiscount = cntQ("SELECT COUNT(*) FROM lc_multi_discount" + cW);
            if (multiDiscount != null) {
                kpi.put("多副折扣订单", Arrays.asList("0",
                        multiDiscount > 0 ? "多副折扣规则 " + INT.format(multiDiscount) + " 条，暂无命中订单"
                                          : "暂无多副折扣配置"));
            }

            // ---- 内容工厂 ----
            String pipeW = single ? " WHERE store_id = " + targetStore + " AND (deleted = 0 OR deleted IS NULL)"
                                  : " WHERE (deleted = 0 OR deleted IS NULL)";
            Long pipeTotal = cntQ("SELECT COUNT(*) FROM lc_ai_content_pipeline" + pipeW);
            Long pipePending = cntQ("SELECT COUNT(*) FROM lc_ai_content_pipeline" + pipeW
                    + " AND status IN ('PENDING','REVIEW')");
            Long pipeVideo = cntQ("SELECT COUNT(*) FROM lc_ai_content_pipeline" + pipeW
                    + " AND video_url IS NOT NULL AND video_url <> ''");
            // 平均生产时长：流水线没有分步时间戳，只有 created_at / updated_at，
            // 而 updated_at 被历次批量改写污染（同一条内容能算出 20 天）。
            // 拿不到可信耗时 → 保持「—」，不拿污染数据凑数（要接需先给 step1..step5 补时间列）。
            Long pubPublished = cntQ("SELECT COUNT(*) FROM lc_ai_publish_task"
                    + (single ? " WHERE store_id = " + targetStore + " AND status = 'PUBLISHED'"
                              : " WHERE status = 'PUBLISHED'"));
            Long pubAll = cntQ("SELECT COUNT(*) FROM lc_ai_publish_task" + cW);
            if (pipeTotal != null) {
                kpi.put("内容总量", Arrays.asList(INT.format(pipeTotal),
                        "分发记录 " + INT.format(pubAll == null ? 0L : pubAll) + " 条"));
            }
            if (pipePending != null) {
                kpi.put("待审核内容", Arrays.asList(INT.format(pipePending), "待审 + 审核中"));
            }
            if (pipeVideo != null) {
                kpi.put("已生成视频", Arrays.asList(INT.format(pipeVideo), "流水线已产出视频"));
            }
            if (pubPublished != null) {
                kpi.put("各平台上架", Arrays.asList(INT.format(pubPublished),
                        "已发布，累计分发 " + INT.format(pubAll == null ? 0L : pubAll) + " 条"));
            }

            // 平均生产时长（双层口径，2026-11-03 起内容线有分步时间戳）：
            // ① 首选内容线：sum(每步 completed-started)，剔除人工审核间隔，只算 AI 生成段；
            //    存量 10 行无时间戳，等新任务跑完自动有样本。
            // ② 无样本时回落：数字员工任务台账 started_at → completed_at（真实耗时）。
            //    流水线 created_at/updated_at 被批量改写污染（同一条能算出 20 天），两者都不用。
            List<Map<String, Object>> pipeDur = null;
            try {
                pipeDur = jdbc.queryForList(
                        "SELECT COUNT(*) AS c, IFNULL(AVG(sec),0) AS s FROM ("
                                + " SELECT IFNULL(TIMESTAMPDIFF(SECOND,step1_started_at,step1_completed_at),0)"
                                + " + IFNULL(TIMESTAMPDIFF(SECOND,step2_started_at,step2_completed_at),0)"
                                + " + IFNULL(TIMESTAMPDIFF(SECOND,step3_started_at,step3_completed_at),0)"
                                + " + IFNULL(TIMESTAMPDIFF(SECOND,step4_started_at,step4_completed_at),0)"
                                + " + IFNULL(TIMESTAMPDIFF(SECOND,step5_started_at,step5_completed_at),0) AS sec"
                                + " FROM lc_ai_content_pipeline" + pipeW
                                + " AND step5_completed_at IS NOT NULL) t WHERE sec > 0");
            } catch (Exception e) {
                // 时间列尚未建（DDL 晚于发版）或查询异常 → 静默回落 agent_task 口径，不拖垮整个接口
            }
            boolean durFromPipe = false;
            if (pipeDur != null && !pipeDur.isEmpty()) {
                long pc = ((Number) pipeDur.get(0).get("c")).longValue();
                double ps = ((Number) pipeDur.get(0).get("s")).doubleValue();
                if (pc > 0 && ps > 0) {
                    kpi.put("平均生产时长", Arrays.asList(
                            ps >= 60 ? String.format("%.1f 分钟", ps / 60) : String.format("%.0f 秒", ps),
                            "内容流水线 " + INT.format(pc) + " 条 AI 生成段均值"));
                    durFromPipe = true;
                }
            }
            if (!durFromPipe) {
                String durW = " WHERE started_at IS NOT NULL AND completed_at IS NOT NULL"
                        + " AND agent_type IN ('MARKETING','OPERATIONS','GOODS','AUTOMATION')"
                        + (single ? " AND store_id = " + targetStore : "");
                List<Map<String, Object>> durRow = jdbc.queryForList(
                        "SELECT COUNT(*) AS c, IFNULL(AVG(TIMESTAMPDIFF(SECOND, started_at, completed_at)),0) AS s"
                                + " FROM lc_agent_task" + durW);
                if (!durRow.isEmpty()) {
                    long dn = ((Number) durRow.get(0).get("c")).longValue();
                    double ds = ((Number) durRow.get(0).get("s")).doubleValue();
                    if (dn > 0 && ds > 0) {
                        kpi.put("平均生产时长", Arrays.asList(
                                ds >= 60 ? String.format("%.1f 分钟", ds / 60) : String.format("%.0f 秒", ds),
                                "AI 生产任务 " + INT.format(dn) + " 次均值"));
                    }
                }
            }
            // ---- 财务 ----
            Double todayRevenue = dblQ("SELECT IFNULL(SUM(total_amount),0) FROM lc_spectacle_order" + orderW
                    + " AND created_at >= CURDATE() AND status IN ('PAID','COMPLETED','SHIPPED')");
            if (todayRevenue != null) {
                kpi.put("今日营收", Arrays.asList("¥" + AMT.format(todayRevenue),
                        "已支付口径，累计 ¥" + AMT.format(salesTotal)));
            }
            Double settled = dblQ("SELECT IFNULL(SUM(net_amount),0) FROM lc_settlement"
                    + (single ? " WHERE store_id = " + targetStore + " AND " : " WHERE ") + "status = 'PAID'");
            Double unsettled = dblQ("SELECT IFNULL(SUM(net_amount),0) FROM lc_settlement"
                    + (single ? " WHERE store_id = " + targetStore + " AND " : " WHERE ") + "status <> 'PAID'");
            if (settled != null) {
                kpi.put("已结算金额", Arrays.asList("¥" + AMT.format(settled), "结算单已打款"));
            }
            if (unsettled != null) {
                kpi.put("待结算金额", Arrays.asList("¥" + AMT.format(unsettled), "待打款结算单"));
            }
            Double commPending = dblQ("SELECT IFNULL(SUM(commission_amount),0) FROM lc_commission"
                    + (single ? " WHERE store_id = " + targetStore + " AND " : " WHERE ") + "status <> 'PAID'");
            if (commPending != null) {
                kpi.put("导购佣金待结", Arrays.asList("¥" + AMT.format(commPending), "未打款佣金"));
            }
            Long billBad = cntQ("SELECT COUNT(*) FROM lc_merchant_bill"
                    + (single ? " WHERE " : " WHERE ") + "status <> 'PAID'");
            if (billBad != null) {
                kpi.put("异常账单", Arrays.asList(INT.format(billBad), "未结清商户账单"));
            }
            Long withdrawOpen = cntQ("SELECT COUNT(*) FROM lc_withdrawal"
                    + (single ? " WHERE store_id = " + targetStore + " AND " : " WHERE ") + "status = 'PENDING'");
            if (withdrawOpen != null) {
                kpi.put("提现处理中", Arrays.asList(INT.format(withdrawOpen), "待审核提现申请"));
            }
            Double platformFee = dblQ("SELECT IFNULL(SUM(platform_fee),0) FROM lc_settlement"
                    + (single ? " WHERE store_id = " + targetStore + " AND " : " WHERE ") + "status = 'PAID'");
            if (platformFee != null) {
                kpi.put("平台净收入", Arrays.asList("¥" + AMT.format(platformFee), "已打款结算单的平台服务费"));
            }
            Double dividendPending = dblQ("SELECT IFNULL(SUM(net_amount),0) FROM lc_settlement"
                    + (single ? " WHERE store_id = " + targetStore + " AND " : " WHERE ")
                    + "settlement_type = '297' AND status <> 'PAID'");
            if (dividendPending != null) {
                kpi.put("知遇结算待结", Arrays.asList("¥" + AMT.format(dividendPending), "知遇会员结算单待分金额"));
            }

            // ---- 系统监控 ----
            Long agentTypes = cntQ("SELECT COUNT(DISTINCT agent_type) FROM lc_agent_task");
            Long agentAll = cntQ("SELECT COUNT(*) FROM lc_agent_task");
            if (agentTypes != null) {
                kpi.put("Agent总数", Arrays.asList(INT.format(agentTypes),
                        "任务记录 " + INT.format(agentAll == null ? 0L : agentAll) + " 条"));
            }
            Long agentToday = cntQ("SELECT COUNT(*) FROM lc_agent_task"
                    + (single ? " WHERE store_id = " + targetStore + " AND " : " WHERE ") + "created_at >= CURDATE()");
            if (agentToday != null) {
                kpi.put("今日处理工单", Arrays.asList(INT.format(agentToday), "今日新建智能体任务"));
            }
            Long wxToday = cntQ("SELECT COUNT(*) FROM lc_wx_agent_log"
                    + (single ? " WHERE store_id = " + targetStore + " AND " : " WHERE ") + "created_at >= CURDATE()");
            Long wxAll = cntQ("SELECT COUNT(*) FROM lc_wx_agent_log" + cW);
            if (wxToday != null) {
                kpi.put("微信Agent会话", Arrays.asList(INT.format(wxToday),
                        "今日动作，累计 " + INT.format(wxAll == null ? 0L : wxAll) + " 条"));
            }
            Long callDone = cntQ("SELECT COUNT(*) FROM lc_voice_call_task WHERE status = 'COMPLETED'");
            Long callAll = cntQ("SELECT COUNT(*) FROM lc_voice_call_task");
            if (callDone != null) {
                kpi.put("外呼Agent接通", Arrays.asList(INT.format(callDone),
                        "外呼任务 " + INT.format(callAll == null ? 0L : callAll) + " 条"));
            }
            if (pubAll != null) {
                kpi.put("分发管理任务", Arrays.asList(INT.format(pubAll),
                        "已发布 " + INT.format(pubPublished == null ? 0L : pubPublished) + " 条"));
            }
            Long agentFailed = cntQ("SELECT COUNT(*) FROM lc_agent_task WHERE status = 'FAILED'");
            if (agentFailed != null) {
                kpi.put("异常卡单", Arrays.asList(INT.format(agentFailed),
                        "失败任务" + (agentAll != null && agentAll > 0
                                ? "，占比 " + Math.round(agentFailed * 100.0 / agentAll) + "%" : "")));
            }
            Double agentAvgSec = dblQ("SELECT IFNULL(AVG(TIMESTAMPDIFF(SECOND, started_at, completed_at)),0) "
                    + "FROM lc_agent_task WHERE status = 'COMPLETED' "
                    + "AND started_at IS NOT NULL AND completed_at IS NOT NULL");
            if (agentAvgSec != null && agentAvgSec > 0) {
                kpi.put("平均处理时长", Arrays.asList(
                        agentAvgSec >= 60 ? String.format("%.1f 分钟", agentAvgSec / 60) : String.format("%.0f 秒", agentAvgSec),
                        "已完成任务平均耗时"));
            }
            long uptimeMs = java.lang.management.ManagementFactory.getRuntimeMXBean().getUptime();
            double upH = uptimeMs / 3600000.0;
            kpi.put("系统运行状态", Arrays.asList("正常",
                    upH >= 1 ? "本服务已运行 " + String.format("%.1f", upH) + " 小时"
                             : "本服务已运行 " + (uptimeMs / 60000) + " 分钟"));
            // 内容 Agent 在线 = 已启用（ENABLED）的自动化任务；AUTOMATION 即内容/自动化类 Agent
            Long agentOnline = cntQ("SELECT COUNT(*) FROM lc_agent_task WHERE status = 'ENABLED'");
            if (agentOnline != null) {
                kpi.put("内容Agent在线", Arrays.asList(INT.format(agentOnline), "已启用的自动化任务"));
            }
            // n+8 流程进度 = 流水线平均推进到第几个节点（共 8 个节点）
            Double avgStep = dblQ("SELECT IFNULL(AVG(current_step),0) FROM lc_ai_content_pipeline" + pipeW);
            if (avgStep != null && avgStep > 0) {
                kpi.put("n+8流程进度", Arrays.asList(Math.round(avgStep / 8 * 100) + "%",
                        "平均推进至第 " + String.format("%.1f", avgStep) + " 个节点（共 8）"));
            }
            // 权限异常账号 = 当前被锁定的账号数（失败次数≥3 的累计账号放在副标题，口径分开写清）
            Long lockedNow = cntQ("SELECT COUNT(*) FROM lc_login_fail "
                    + "WHERE locked_until IS NOT NULL AND locked_until > NOW()");
            Long highFail = cntQ("SELECT COUNT(*) FROM lc_login_fail WHERE fail_count >= 3");
            if (lockedNow != null) {
                kpi.put("权限异常账号", Arrays.asList(INT.format(lockedNow),
                        "当前锁定 · 累计失败≥3 次 " + INT.format(highFail == null ? 0L : highFail) + " 个"));
            }
            Long logToday = cntQ("SELECT COUNT(*) FROM lc_sys_log WHERE created_at >= CURDATE()");
            Long logFailToday = cntQ("SELECT COUNT(*) FROM lc_sys_log WHERE created_at >= CURDATE() "
                    + "AND result IS NOT NULL AND result <> 'SUCCESS'");
            if (logToday != null && logFailToday != null) {
                if (logToday > 0) {
                    double okRate = (logToday - logFailToday) * 100.0 / logToday;
                    kpi.put("核心接口成功率", Arrays.asList(String.format("%.1f%%", okRate),
                            "今日操作 " + INT.format(logToday) + " 次 · 失败 " + INT.format(logFailToday)));
                } else {
                    // 0 样本不能报 100%，否则等于把「没数据」说成「全成功」
                    kpi.put("核心接口成功率", Arrays.asList("无样本", "今日无操作日志"));
                }
                kpi.put("今日系统日志", Arrays.asList(INT.format(logToday), "条操作日志"));
                kpi.put("系统告警", Arrays.asList(INT.format(logFailToday), logFailToday > 0 ? "失败操作" : "今日无失败操作"));
            }
            Long zoneCnt = cntQ("SELECT COUNT(*) FROM lc_shipping_zone" + cW);
            if (zoneCnt != null) {
                kpi.put("物流配置生效", Arrays.asList(INT.format(zoneCnt), "运费模板"));
            }
            Long tplCnt = cntQ("SELECT COUNT(*) FROM lc_shop_template" + cW);
            if (tplCnt != null) {
                kpi.put("工厂店模板在用", Arrays.asList(INT.format(tplCnt), "已启用工厂店模板"));
            }
            Long roleCnt = cntQ("SELECT COUNT(DISTINCT role) FROM lc_store_staff" + cW);
            if (roleCnt != null) {
                kpi.put("角色总数", Arrays.asList(INT.format(roleCnt), "在册员工角色"));
            }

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
            // 库存预警：门店实际库存（lc_store_frame_inventory）低于 5 副警戒线。
            // 工厂商品库 lc_merchant_product 的安全库存是采购口径，门店端缺货要看门店库存
            List<Map<String, Object>> lss = jdbc.queryForList(
                    "SELECT i.frame_name AS name, SUM(i.quantity) AS stock, 5 AS safety_stock"
                            + " FROM lc_store_frame_inventory i"
                            + (single ? " WHERE i.store_id = " + targetStore : "")
                            + " GROUP BY i.frame_id, i.frame_name HAVING SUM(i.quantity) < 5"
                            + " ORDER BY SUM(i.quantity) ASC LIMIT 10");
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

            // 评论管理（lc_review，C 端顾客评价表）：按评分分档，空表时图表显示「暂无数据」
            charts.put("chartComment", pie("评价评分分布",
                    jdbc.queryForList("SELECT CASE WHEN rating >= 4 THEN '好评' WHEN rating = 3 THEN '中评' ELSE '差评' END AS n,"
                            + " COUNT(*) AS v FROM lc_review" + (single ? " WHERE site_id = " + targetStore : "")
                            + " GROUP BY n ORDER BY MIN(rating) DESC")));

            // 出入库类型分布（lc_store_inventory_log.operation_type，门店库存变动流水）
            charts.put("chartOutType", pie("出入库类型分布",
                    jdbc.queryForList("SELECT CASE operation_type WHEN 'OUTBOUND' THEN '出库' WHEN 'INBOUND' THEN '入库'"
                            + " WHEN 'ADJUST' THEN '盘点调整' ELSE IFNULL(NULLIF(operation_type,''),'其他') END AS n,"
                            + " COUNT(*) AS v FROM lc_store_inventory_log" + bindW + " GROUP BY n ORDER BY v DESC")));

            // 进销存动态（近 14 天入库 / 出库）
            Map<String, Object> tin = trendOf("lc_inbound_order", bindW, "COUNT(*)");
            Map<String, Object> tout = trendOf("lc_outbound_order", bindW, "COUNT(*)");
            Map<String, Object> chartFlow = new LinkedHashMap<>();
            chartFlow.put("kind", "axis");
            chartFlow.put("x", tin.get("x"));
            chartFlow.put("series", Arrays.asList(tin.get("v"), tout.get("v")));
            charts.put("chartFlow", chartFlow);

            // 营销活动类型分布（订单上真实落库的 marketing_type 归因）
            charts.put("chartMarketing", pie("营销活动类型",
                    jdbc.queryForList("SELECT CASE IFNULL(marketing_type,'NONE')"
                            + " WHEN 'FLASH_SALE' THEN '秒杀' WHEN 'GROUP_BUY' THEN '拼团'"
                            + " WHEN 'FISSION' THEN '裂变' WHEN 'COUPON' THEN '优惠券'"
                            + " WHEN 'MULTI_DISCOUNT' THEN '多副折扣' WHEN 'NONE' THEN '无营销'"
                            + " ELSE IFNULL(NULLIF(marketing_type,''),'其他') END AS n, COUNT(*) AS v"
                            + " FROM lc_spectacle_order" + orderW + " GROUP BY n ORDER BY v DESC")));

            // 订单渠道分布（channel_type：线上 / 门店 / 未标注）
            charts.put("chartMktChannel", pie("订单渠道分布",
                    jdbc.queryForList("SELECT CASE IFNULL(channel_type,'UNKNOWN')"
                            + " WHEN 'ONLINE' THEN '线上' WHEN 'STORE' THEN '门店'"
                            + " ELSE '未标注' END AS n, COUNT(*) AS v"
                            + " FROM lc_spectacle_order" + orderW + " GROUP BY n ORDER BY v DESC")));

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

            // ---------- 门店业绩排行（完整表，2026-12-20 并入大屏） ----------
            // 与独立页 /merchant/store-ranking 共用 MerchantStoreRankingService，两处口径永远一致。
            // 独立页那套 SQL 原本内联在 Controller 里，这里若另写一份必然漂，故统一走共享服务。
            Map<String, Object> storeRankingFull = new LinkedHashMap<>();
            try {
                MerchantStoreRankingService.Range rg = MerchantStoreRankingService.Range.of(range);
                MerchantStoreRankingService.Result sr = storeRanking.rank(factoryId, rg, single, targetStore);
                List<Object> srRows = new ArrayList<>();
                for (MerchantStoreRankingService.Row row : sr.rows) {
                    Map<String, Object> one = new LinkedHashMap<>();
                    one.put("rank", row.rank);
                    one.put("storeId", row.storeId);
                    one.put("code", row.code);
                    one.put("name", row.name);
                    one.put("typeLabel", row.typeLabel);
                    one.put("master", row.master);
                    one.put("dealCnt", row.dealCnt);
                    one.put("amtText", row.amtText);
                    one.put("avgText", row.avgText);
                    one.put("refundCnt", row.refundCnt);
                    one.put("refundText", row.refundText);
                    one.put("cancelCnt", row.cancelCnt);
                    one.put("share", row.share);
                    srRows.add(one);
                }
                storeRankingFull.put("range", rg.key());
                storeRankingFull.put("rangeLabel", sr.rangeLabel);
                storeRankingFull.put("rows", srRows);
                storeRankingFull.put("totalAmt", sr.totalAmtText());
                storeRankingFull.put("totalDeal", sr.totalDealText());
                storeRankingFull.put("avg", sr.avgText());
                storeRankingFull.put("refundCnt", sr.totalRefundText());
                storeRankingFull.put("refundAmt", sr.totalRefundAmtText());
                storeRankingFull.put("cancelCnt", sr.totalCancelText());
                storeRankingFull.put("storeCount", sr.storeCount);
                storeRankingFull.put("activeStores", sr.activeStores);
            } catch (Exception e) {
                // 取数失败照实空态，不回落演示数字
                storeRankingFull.put("range", range);
                storeRankingFull.put("rangeLabel", "");
                storeRankingFull.put("rows", new ArrayList<>());
                storeRankingFull.put("error", String.valueOf(e.getMessage()));
            }
            ranks.put("storeRanking", storeRankingFull);

            // ---------- 经营分析（2026-12-20 由独立页 /merchant/analytics 并入大屏） ----------
            // 与独立页共用 MerchantAnalyticsService, 两处口径永远一致。
            // 门店范围沿用大屏自身的维度解析(single/targetStore), 与页面其它模块保持同一口径。
            Map<String, Object> analyticsFull = new LinkedHashMap<>();
            try {
                MerchantAnalyticsService.Range ar = MerchantAnalyticsService.Range.of(arange);
                Map<String, Object> ad = analytics.analyse(factoryId, targetStore, !single, ar);
                analyticsFull.put("range", ar.key());
                analyticsFull.put("rangeLabel", ar.label());
                analyticsFull.put("kpi", ad.get("kpi"));
                analyticsFull.put("trend", ad.get("trend"));
                analyticsFull.put("peak", ad.get("peak"));
                analyticsFull.put("funnel", ad.get("funnel"));
                analyticsFull.put("liability", ad.get("liability"));
                analyticsFull.put("cats", ad.get("cats"));
                analyticsFull.put("seg", ad.get("seg"));
                analyticsFull.put("sleepers", ad.get("sleepers"));
                analyticsFull.put("fission", ad.get("fission"));
                analyticsFull.put("efficiency", ad.get("efficiency"));
                analyticsFull.put("staff", ad.get("staff"));
                analyticsFull.put("risks", ad.get("risks"));
                analyticsFull.put("stamp", ad.get("stamp"));
            } catch (Exception e) {
                analyticsFull.put("range", range);
                analyticsFull.put("rangeLabel", "");
                analyticsFull.put("error", String.valueOf(e.getMessage()));
            }
            r.put("analytics", analyticsFull);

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

    /**
     * 容错计数：SQL 失败（表/列不存在、口径未落地）返回 null，
     * 调用方据此让该 KPI 保持「—」，不会因为一项指标拖垮整个大屏接口。
     */
    private Long cntQ(String sql) {
        try {
            Long v = jdbc.queryForObject(sql, Long.class);
            return v == null ? 0L : v;
        } catch (Exception e) {
            return null;
        }
    }

    /** 容错求和/求平均，语义同 cntQ */
    private Double dblQ(String sql) {
        try {
            java.math.BigDecimal v = jdbc.queryForObject(sql, java.math.BigDecimal.class);
            return v == null ? 0d : v.doubleValue();
        } catch (Exception e) {
            return null;
        }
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

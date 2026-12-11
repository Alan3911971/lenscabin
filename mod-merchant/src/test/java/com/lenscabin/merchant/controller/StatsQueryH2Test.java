package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.SpectacleOrder;
import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 后台订单页/加工台「统计下沉」的等价性验证（2026-11-09）。
 *
 * <p>为什么要这个测试：这两处原来是把整张订单表读进内存再算「今日单量/成交额」和
 * 「加工工时/人员排名」，改成 SQL 聚合后，**算错了不会报错，只会让页面上的数字静默偏小**。
 * 后台页面在本地跑不起来（要登录态 + 生产库），所以这里用 H2 直接起一份真实实体映射，
 * 调**生产代码里的同一份方法**（orderPeriodStats / processingStats），
 * 用手算的期望值逐项比对。
 *
 * <p>断言口径刻意与旧实现一致：
 * <ul>
 *   <li>统计基于「当前筛选结果」，不是全店；</li>
 *   <li>工时是「每行先截断到分钟再求和」，不是总和再除；</li>
 *   <li>金额只累加 actual_pay_amount 非空的行。</li>
 * </ul>
 */
class StatsQueryH2Test {

    private static SessionFactory sessionFactory;

    @BeforeAll
    static void bootHibernate() {
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.connection.driver_class", "org.h2.Driver")
                .applySetting("hibernate.connection.url", "jdbc:h2:mem:stats;MODE=MySQL;DB_CLOSE_DELAY=-1")
                .applySetting("hibernate.connection.username", "sa")
                .applySetting("hibernate.connection.password", "")
                .applySetting("hibernate.dialect", "org.hibernate.dialect.H2Dialect")
                .applySetting("hibernate.hbm2ddl.auto", "create-drop")
                .applySetting("hibernate.show_sql", "false")
                .build();
        MetadataSources sources = new MetadataSources(registry);
        sources.addAnnotatedClass(SpectacleOrder.class);
        sessionFactory = sources.buildMetadata().buildSessionFactory();
    }

    @AfterAll
    static void shutdown() {
        if (sessionFactory != null) sessionFactory.close();
    }

    /** 造数据：门店 1 四单（覆盖今日/本周外/上月/已发货），门店 2 一单用于验证门店隔离 */
    private void seed(Session s) {
        // 两个用例共用同一个内存库，先清表避免数据叠加（order_no 唯一键也会撞）
        s.createMutationQuery("delete from SpectacleOrder").executeUpdate();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime lastMonth = LocalDate.now().minusMonths(1).withDayOfMonth(5).atTime(10, 0);
        // 2026-12-12 00:14 实测：原来用 now.minusHours(1) 造「今日单」，跨零点跑就落到昨天，
        // 「今日单量 expected 1 but was 0」。改为显式落在今天 01:00（查询口径是 [今日0点, 明日0点)，
        // 任何运行时刻都稳定命中，且不依赖运行时间）。
        LocalDateTime todayTs = LocalDate.now().atStartOfDay().plusHours(1);

        s.persist(order("A-1", 1L, todayTs, "PAID", "PENDING", "100.00", null, null, null));
        s.persist(order("A-2", 1L, now.minusDays(3), "PAID", "PROCESSING", "200.00",
                now.minusDays(3).minusMinutes(90), now.minusDays(3), "李四"));
        s.persist(order("A-3", 1L, lastMonth, "PAID", "READY", "300.00",
                lastMonth, lastMonth.plusMinutes(30), "张三"));
        s.persist(order("A-4", 1L, lastMonth.plusDays(1), "PAID", "SHIPPED", "400.00",
                lastMonth.plusDays(1), lastMonth.plusDays(1).plusMinutes(45), null));
        // 门店 2：绝不能被门店 1 的条件命中
        s.persist(order("B-1", 2L, todayTs, "PAID", "PENDING", "50.00", null, null, null));
    }

    private SpectacleOrder order(String no, Long storeId, LocalDateTime createdAt, String status,
                                 String processingStatus, String amount,
                                 LocalDateTime startAt, LocalDateTime endAt, String processor) {
        SpectacleOrder o = new SpectacleOrder();
        o.setOrderNo(no);
        o.setStoreId(storeId);
        o.setCreatedAt(createdAt);
        o.setStatus(status);
        o.setProcessingStatus(processingStatus);
        o.setActualPayAmount(new BigDecimal(amount));
        o.setProcessingStartAt(startAt);
        o.setProcessingEndAt(endAt);
        o.setProcessorName(processor);
        return o;
    }

    @Test
    void orderPeriodStatsMatchesHandComputedNumbers() {
        try (Session s = sessionFactory.openSession()) {
            s.beginTransaction();
            seed(s);
            s.getTransaction().commit();

            LocalDateTime todayStart = LocalDate.now().atStartOfDay();
            LocalDateTime weekStart = todayStart.minusDays(todayStart.getDayOfWeek().getValue() - 1);
            LocalDateTime monthStart = todayStart.withDayOfMonth(1);

            var spec = MerchantOrderController.orderSpec(Set.of(1L), null, null, null, null,
                    null, null, null, null, null, null, null);
            Object[] r = MerchantOrderController.orderPeriodStats(s, spec, todayStart, weekStart, monthStart);

            // 今日：A-1 一单 100
            assertEquals(1L, ((Number) r[0]).longValue(), "今日单量");
            assertEquals(0, new BigDecimal("100.00").compareTo((BigDecimal) r[1]), "今日成交额");
            // 本周：A-2 在「3 天前」，是否落在本周取决于今天是周几
            boolean a2InWeek = LocalDate.now().minusDays(3).compareTo(
                    LocalDate.now().minusDays(LocalDate.now().getDayOfWeek().getValue() - 1)) >= 0;
            assertEquals(a2InWeek ? 2L : 1L, ((Number) r[2]).longValue(), "本周单量");
            assertEquals(0, new BigDecimal(a2InWeek ? "300.00" : "100.00").compareTo((BigDecimal) r[3]), "本周成交额");

            // 本月：A-1 必在；A-2 若跨月则不在
            boolean a2InMonth = LocalDate.now().minusDays(3).getMonthValue() == LocalDate.now().getMonthValue();
            assertEquals(a2InMonth ? 2L : 1L, ((Number) r[4]).longValue(), "本月单量");
            assertEquals(0, new BigDecimal(a2InMonth ? "300.00" : "100.00").compareTo((BigDecimal) r[5]), "本月成交额");
            // 上月两单（A-3 300 + A-4 400）无论如何都不能计入本月
            assertTrue(((BigDecimal) r[5]).compareTo(new BigDecimal("400.00")) <= 0, "上月订单不得计入本月成交额");
        }
    }

    @Test
    void processingStatsMatchesHandComputedNumbers() {
        try (Session s = sessionFactory.openSession()) {
            s.beginTransaction();
            seed(s);
            s.getTransaction().commit();

            var spec = MerchantProcessingController.processingSpec(Set.of(1L), null, null, null, null, null);
            MerchantProcessingController.ProcessingStats stats =
                    MerchantProcessingController.processingStats(s, spec);

            assertEquals(Long.valueOf(1), stats.statusCounts.get("PENDING"), "待加工");
            assertEquals(Long.valueOf(1), stats.statusCounts.get("PROCESSING"), "加工中");
            assertEquals(Long.valueOf(1), stats.statusCounts.get("READY"), "质检/待取货");
            assertEquals(Long.valueOf(1), stats.statusCounts.get("SHIPPED"), "已发货仍在统计里（旧口径如此）");
            assertNull(stats.statusCounts.get("QC"), "没有质检单");

            // 90 + 30 + 45 = 165 分钟，3 单
            assertEquals(3L, stats.completedCount, "完成加工单数");
            assertEquals(165L, stats.totalMinutes, "总工时（每行截断到分钟后求和）");

            Map<String, Long> byProcessor = stats.minutesMap;
            assertEquals(Long.valueOf(90), byProcessor.get("李四"), "李四工时");
            assertEquals(Long.valueOf(30), byProcessor.get("张三"), "张三工时");
            assertEquals(Long.valueOf(45), byProcessor.get("未分配"), "未填加工师归到未分配");
        }
    }
}

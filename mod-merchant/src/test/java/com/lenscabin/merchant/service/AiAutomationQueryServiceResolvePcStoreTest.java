package com.lenscabin.merchant.service;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * resolvePcStore 权威规则回归锁（2026-11-13-05 同族收口）。
 *
 * <p>锁的是「身份看角色，不看 id 撞号」这条铁律的五件事：
 * 门店角色拿到真实门店原样返回；查不到/缺归属必须抛 IllegalStateException
 * （绝不静默回落默认店）；厂商管理员完全忽略 session 假 storeId（它实为 factoryId），
 * 只认其商家下 id 最小的一家店；商家下没有门店同样拒绝。
 *
 * <p>纯 Mockito 单测，不起 Spring 上下文：只 mock JdbcTemplate 的两条 SQL
 * （COUNT 校验 / 厂商第一家店），调度器 provider 不参与本方法，传 null 即可。
 */
class AiAutomationQueryServiceResolvePcStoreTest {

    /** 与实现中完全一致的 SQL 字面量，改 SQL 会先红这里，防止两处规则悄悄漂移 */
    private static final String COUNT_SQL = "SELECT COUNT(*) FROM lc_store WHERE id=?";
    private static final String FACTORY_FIRST_SQL =
            "SELECT id FROM lc_store WHERE factory_id=? ORDER BY id LIMIT 1";

    @SuppressWarnings("unchecked")
    private AiAutomationQueryService newService(JdbcTemplate jdbc) {
        return new AiAutomationQueryService(jdbc,
                (ObjectProvider<AgentTaskScheduler>) Mockito.mock(ObjectProvider.class));
    }

    @Test
    void 门店角色_存在storeId_原样返回() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Mockito.when(jdbc.queryForObject(eq(COUNT_SQL), eq(Integer.class), eq(5L))).thenReturn(1);
        Long r = newService(jdbc).resolvePcStore(5L, 9L, "MANAGER");
        assertEquals(5L, r);
    }

    @Test
    void 门店角色_storeId不存在_抛IllegalStateException() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Mockito.when(jdbc.queryForObject(eq(COUNT_SQL), eq(Integer.class), eq(12345L))).thenReturn(0);
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> newService(jdbc).resolvePcStore(12345L, 9L, "MANAGER"));
        assertEquals("会话门店不存在（12345），拒绝查询", e.getMessage());
    }

    @Test
    void 厂商管理员_忽略session假storeId_取商家下第一家店() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        /* session storeId 传 1L（未绑域名时 factoryId=1L，与 lc_store.id 撞号概率最高的那个值），
           厂商 9 下第一家店是 3 —— 若实现误信 session 值就会返回 1，测试即红 */
        Mockito.when(jdbc.queryForList(eq(FACTORY_FIRST_SQL), eq(Long.class), eq(9L)))
                .thenReturn(List.of(3L));
        Long r = newService(jdbc).resolvePcStore(1L, 9L, "FACTORY_ADMIN");
        assertEquals(3L, r);
    }

    @Test
    void 厂商管理员_商家下没有门店_抛IllegalStateException() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        Mockito.when(jdbc.queryForList(eq(FACTORY_FIRST_SQL), eq(Long.class), eq(9L)))
                .thenReturn(List.of());
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> newService(jdbc).resolvePcStore(1L, 9L, "FACTORY_ADMIN"));
        assertEquals("该商家下没有门店，拒绝查询", e.getMessage());
    }

    @Test
    void 全空入参_不查库直接抛IllegalStateException() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> newService(jdbc).resolvePcStore(null, null, null));
        assertEquals("会话缺少门店归属，拒绝查询", e.getMessage());
        /* 缺归属必须在任何 SQL 之前拒绝：查库了就是回落逻辑复活 */
        verifyNoInteractions(jdbc);
    }
}

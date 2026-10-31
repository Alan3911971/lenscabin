package com.lenscabin.merchant.service;

import com.lenscabin.merchant.service.PipelineAutoHealService.Plan;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 自动补全的熔断逻辑回归锁。
 *
 * <p>锁的是「有界自主」这四件事：次数上限、冷却、跳过冷却但仍受上限约束、
 * 以及计数能从 last_error 里正确恢复（重启不丢）。
 */
class PipelineAutoHealServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 10, 31, 21, 0);

    @Test
    void 从没修过就允许第一次() {
        Plan p = PipelineAutoHealService.plan(null, NOW);
        assertTrue(p.go);
        assertEquals(1, p.attemptNo);
    }

    @Test
    void lastError里没有修复记录也算没修过() {
        Plan p = PipelineAutoHealService.plan("AI调用失败: timeout", NOW);
        assertTrue(p.go);
        assertEquals(1, p.attemptNo);
        assertEquals(0, PipelineAutoHealService.attemptsOf("AI调用失败: timeout"));
    }

    @Test
    void 跑满次数就停止并转人工() {
        String err = "[AH#2 " + fmt(NOW.minusMinutes(30)) + "] 补全失败";
        Plan p = PipelineAutoHealService.plan(err, NOW);
        assertFalse(p.go);
        assertNotNull(p.reason);
        assertTrue(p.reason.contains("转人工"), p.reason);
    }

    @Test
    void 冷却期内不重复触发() {
        String err = "[AH#1 " + fmt(NOW.minusMinutes(3)) + "] 补全成功";
        Plan p = PipelineAutoHealService.plan(err, NOW);
        assertFalse(p.go);
        assertTrue(p.reason.contains("冷却"), p.reason);
    }

    @Test
    void 过冷却且未到上限则允许第二次() {
        String err = "[AH#1 " + fmt(NOW.minusMinutes(30)) + "] 第1次补全失败";
        Plan p = PipelineAutoHealService.plan(err, NOW);
        assertTrue(p.go);
        assertEquals(2, p.attemptNo);
    }

    @Test
    void 计数取最后一条记录而不是第一条() {
        String err = "[AH#1 " + fmt(NOW.minusMinutes(50)) + "] 第1次失败; "
                   + "[AH#2 " + fmt(NOW.minusMinutes(40)) + "] 第2次失败";
        assertEquals(2, PipelineAutoHealService.attemptsOf(err));
        assertFalse(PipelineAutoHealService.plan(err, NOW).go);
    }

    @Test
    void 人工点立即修复跳过冷却但仍受上限约束() {
        String inCooldown = "[AH#1 " + fmt(NOW.minusMinutes(1)) + "] 第1次失败";
        Plan forced = PipelineAutoHealService.forcedPlan(inCooldown);
        assertTrue(forced.go, "人点了就该立刻跑，不受冷却限制");
        assertEquals(2, forced.attemptNo);

        String exhausted = "[AH#2 " + fmt(NOW.minusMinutes(1)) + "] 第2次失败";
        Plan denied = PipelineAutoHealService.forcedPlan(exhausted);
        assertFalse(denied.go, "次数上限不能因为人点了就放松");
        assertTrue(denied.reason.contains("上限"), denied.reason);
    }

    @Test
    void 冷却边界值不出错() {
        // 正好差一分钟到冷却：仍应在冷却内
        String err = "[AH#1 " + fmt(NOW.minusMinutes(PipelineAutoHealService.COOLDOWN_MINUTES - 1)) + "] x";
        assertFalse(PipelineAutoHealService.plan(err, NOW).go);
        // 正好到冷却：放行
        String ok = "[AH#1 " + fmt(NOW.minusMinutes(PipelineAutoHealService.COOLDOWN_MINUTES)) + "] x";
        assertTrue(PipelineAutoHealService.plan(ok, NOW).go);
    }

    @Test
    void 时间格式坏掉时按未冷却处理() {
        String bad = "[AH#1 2026/10/31 21:00] x";
        assertEquals(1, PipelineAutoHealService.attemptsOf(bad));
        assertTrue(PipelineAutoHealService.plan(bad, NOW).go, "解析不出时间不应永久卡住修复");
    }

    private static String fmt(LocalDateTime t) {
        return t.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
    }

    @Test
    void 脚本第4次不再最大化() {
        // 正文已达上限，但脚本一次都没补过 —— 两者必须各算各的，否则正文把脚本的机会吃掉
        PipelineAutoHealService.Plan p = PipelineAutoHealService.forcedScriptPlan(
                "[AH#2 2026-10-31 21:35] 第2次补全成功，正文有效字符 681");
        assertTrue(p.go, p.reason);
        assertEquals(1, p.attemptNo);
    }

    @Test
    void 读取脚本次数() {
        assertEquals(0, PipelineAutoHealService.scriptAttemptsOf(""));
        assertEquals(1, PipelineAutoHealService.scriptAttemptsOf("[AH#S4-#1 2026-10-31 23:00] ok"));
        assertEquals(2, PipelineAutoHealService.scriptAttemptsOf(
                "[AH#S4-#1 2026-10-31 22:00] a [AH#S4-#2 2026-10-31 23:00] b"));
    }
}

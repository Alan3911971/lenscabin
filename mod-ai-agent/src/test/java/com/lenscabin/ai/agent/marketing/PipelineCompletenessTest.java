package com.lenscabin.ai.agent.marketing;

import com.lenscabin.ai.agent.marketing.PipelineCompleteness.Verdict;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 产物判定口径的回归锁。
 *
 * <p>这里的每一条都对应一个已经踩过或差点踩错的坑，删改阈值时如果这些断言红了，
 * 说明你正在把「没跑到」和「不合格」重新搅到一起。
 */
class PipelineCompletenessTest {

    private static final String REAL_BODY =
            "# 戴了8小时防蓝光眼镜，打工人真实反馈来了！\n\n"
            + "作为一名每天对着电脑超过10小时的卑微打工人，我的眼睛真的会谢。\n\n"
            + "直到换了这副防蓝光眼镜——\n\n"
            + "**✨ 上手第一感受：轻到忘记摘**\n\n"
            + "镜架才15克，鼻托是软硅胶的，戴一整天耳朵根也不会疼。镜片的底色很浅，\n"
            + "不会把屏幕颜色染黄，修图的时候色差几乎看不出来。\n\n"
            + "**💻 8小时实测：酸胀感明显减轻**\n\n"
            + "以前下午三点眼睛就开始发干，现在到下班还能保持清爽，\n"
            + "眨眼次数都少了 —— 这是干眼最直接的指标。\n\n"
            + "**🔍 防蓝光到底有没有用**\n\n"
            + "它过滤的是415-455nm波段的有害蓝光，保留有益蓝光，\n"
            + "所以不会像几块钱的染色片那样让画面发暗发黄。\n";

    @Test
    void 还没跑到第3步的任务不算残缺() {
        assertEquals(Verdict.NOT_REACHED, PipelineCompleteness.judge(1, "PENDING", ""));
        assertEquals(Verdict.NOT_REACHED, PipelineCompleteness.judge(2, "PENDING", null));
        assertEquals(Verdict.NOT_REACHED, PipelineCompleteness.judge(0, "", ""));
        assertFalse(PipelineCompleteness.broken(Verdict.NOT_REACHED));
        assertFalse(PipelineCompleteness.usable(Verdict.NOT_REACHED));
    }

    @Test
    void 游标到了第3步却没有产物才是真空() {
        assertEquals(Verdict.EMPTY, PipelineCompleteness.judge(3, "PENDING", "   \n\n  "));
        assertEquals(Verdict.EMPTY, PipelineCompleteness.judge(6, "APPROVED", ""));   // 生产 id=12 的形态
        assertTrue(PipelineCompleteness.broken(Verdict.EMPTY));
    }

    @Test
    void 只要第3步被处理过就不再算未到达() {
        // 状态不再是 PENDING，说明它确实被执行/审核过 —— 此时空=残缺，而不是「还没轮到」
        assertEquals(Verdict.EMPTY, PipelineCompleteness.judge(2, "FAILED", ""));
        assertEquals(Verdict.EMPTY, PipelineCompleteness.judge(1, "REVIEW", ""));
    }

    @Test
    void 上一步产物写错列留下的残渣判STUB() {
        // 生产实测：id=12 的 step3_output 是 "\n\n**选题1"，7 个字符
        assertEquals(Verdict.STUB, PipelineCompleteness.judge(6, "AUTO_APPROVED", "\n\n**选题1"));
        assertEquals(Verdict.STUB, PipelineCompleteness.judge(6, "APPROVED", "待生成"));
        assertTrue(PipelineCompleteness.broken(Verdict.STUB));
    }

    @Test
    void 生成了但过短判SHORT() {
        assertEquals(Verdict.SHORT, PipelineCompleteness.judge(6, "APPROVED", buildBody(30)));
        assertEquals(Verdict.SHORT, PipelineCompleteness.judge(6, "REVIEW", buildBody(79)));
        assertTrue(PipelineCompleteness.broken(Verdict.SHORT));
    }

    @Test
    void 达到最低内容量才是可用() {
        assertEquals(Verdict.OK, PipelineCompleteness.judge(6, "APPROVED", buildBody(80)));
        assertTrue(PipelineCompleteness.usable(Verdict.OK));
        assertFalse(PipelineCompleteness.broken(Verdict.OK));
    }

    @Test
    void 真实生产样本判定为OK() {
        // id=18：生产里最短的一条可用正文，实测有效字符 114，必须判 OK 而不是 SHORT
        int n = PipelineCompleteness.effectiveChars(REAL_BODY);
        assertTrue(n >= PipelineCompleteness.MIN_OK_CHARS,
                "样本有效字符 " + n + " 应不低于 OK 线 " + PipelineCompleteness.MIN_OK_CHARS);
        assertEquals(Verdict.OK, PipelineCompleteness.judge(6, "APPROVED", REAL_BODY));
    }

    @Test
    void 有效字符数要剔掉markdown装饰符() {
        assertEquals(0, PipelineCompleteness.effectiveChars("# **`>|- 　\n\n"));
        assertEquals(0, PipelineCompleteness.effectiveChars(null));
        assertEquals(0, PipelineCompleteness.effectiveChars(""));
        assertEquals(4, PipelineCompleteness.effectiveChars("正文内容"));
        // 同一个词带不带 ** 应该是一个内容量
        assertEquals(PipelineCompleteness.effectiveChars("真实反馈"),
                PipelineCompleteness.effectiveChars("**真实反馈**"));
    }

    @Test
    void null入参不炸() {
        assertEquals(Verdict.NOT_REACHED, PipelineCompleteness.judge(null, null, null));
        assertEquals(Verdict.EMPTY, PipelineCompleteness.judge(null, "APPROVED", null));
    }

    @Test
    void 每种判定都要有给人看的说法() {
        for (Verdict v : Verdict.values()) {
            String s = PipelineCompleteness.describe(v);
            assertTrue(s != null && !s.isEmpty(), v + " 缺少说明文案");
        }
        assertTrue(PipelineCompleteness.describe(Verdict.EMPTY).contains("为空"));
        assertTrue(PipelineCompleteness.describe(Verdict.NOT_REACHED).contains("尚未执行"));
    }

    /** 造一段有 n 个有效字符的正文 */
    private static String buildBody(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append('字');
        return sb.toString();
    }

    // ── 第 4 步（视频脚本）：生产 id=22 的形态 ────────────────────────────
    // 以前只判第 3 步，等于默认「只要正文过了这条流水线就是好的」。
    // id=22 用九天证明这个假设不成立。

    @Test
    void 视频脚本只有一行残标题算残渣而不是正常() {
        // id=22 的 step4_output 原文就是这个（含尾部制表符），而 step4_status 是 APPROVED，
        // 于是流水线拿着一句残标题去生成视频，卡在 VIDEO_GENERATING 九天没人发现。
        Verdict v = PipelineCompleteness.judgeStep(6, "APPROVED", "### ?45+看远\t", 4);
        assertEquals(Verdict.STUB, v);
        assertTrue(PipelineCompleteness.broken(v));
        assertFalse(PipelineCompleteness.usable(v));
    }

    @Test
    void 视频脚本写完整了才算可用() {
        String okScript = "# 60秒短视频脚本\n\n"
                + "| 镜号 | 时长 | 画面描述 | 台词 |\n|:---:|:---:|---|---|\n"
                + "| 1 | 0-8秒 | 特写：上班族揉眼睛 | 盯了一天屏幕，眼睛真的会谢 |\n"
                + "| 2 | 8-20秒 | 拿出眼镜戴上 | 换了这副之后完全不同 |\n"
                + "| 3 | 20-40秒 | 展示镜架细节 | 15克，戴一天也不压鼻梁 |\n"
                + "| 4 | 40-60秒 | 对着镜头笑 | 需要的姐妹可以来店里试试 |\n";
        assertEquals(Verdict.OK, PipelineCompleteness.judgeStep(6, "APPROVED", okScript, 4));
    }

    @Test
    void 还没跑到第4步的不算残缺() {
        assertEquals(Verdict.NOT_REACHED, PipelineCompleteness.judgeStep(1, "PENDING", "", 4));
        assertEquals(Verdict.NOT_REACHED, PipelineCompleteness.judgeStep(3, "PENDING", null, 4));
        assertFalse(PipelineCompleteness.broken(Verdict.NOT_REACHED));
    }

    @Test
    void 措辞随步骤变化而不是永远说正文() {
        assertEquals("视频脚本", PipelineCompleteness.stepName(4));
        assertEquals("正文", PipelineCompleteness.stepName(3));
        String d4 = PipelineCompleteness.describe(Verdict.STUB, 4);
        assertTrue(d4.contains("视频脚本"), d4);
        assertFalse(d4.contains("正文"), d4);
        assertTrue(PipelineCompleteness.describe(Verdict.STUB, 3).contains("正文"));
    }

    @Test
    void 超出支持范围的步骤直接报错而不是默认为合格() {
        assertThrows(IllegalArgumentException.class,
                () -> PipelineCompleteness.judgeStep(6, "APPROVED", "", 6));
        assertThrows(IllegalArgumentException.class,
                () -> PipelineCompleteness.judgeStep(6, "APPROVED", "", 1));
    }

}

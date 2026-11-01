package com.lenscabin.ai.agent.marketing;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 视频失败原因落库的回归锁。
 *
 * <p>坑 #170 的另一半：401 只写在日志里，界面上就只剩一个 "FAILED"，
 * 人得自己去抓包才知道是 key 失效、查询端点写错，还是内容本身不合格。
 * 判据：库里那条 last_error 必须能直接回答「为什么失败」。
 */
class ContentPipelineFailureNoteTest {

    private static final int COL = 500;

    @Test
    void 空历史时直接就是这条原因() {
        assertEquals("[VG] 视频生成失败：查询失败: HTTP 401",
                ContentPipelineService.appendTag(null, "[VG] 视频生成失败：查询失败: HTTP 401"));
    }

    @Test
    void 旧记录不被覆盖_新的追加在后面() {
        String merged = ContentPipelineService.appendTag("[AH#1] 补全成功", "[VG] 提交失败：HTTP 401");
        assertEquals("[AH#1] 补全成功 [VG] 提交失败：HTTP 401", merged);
    }

    @Test
    void 超长时保留最近的_不是保留最早的() {
        String old = "[OLD] " + "x".repeat(480);
        String merged = ContentPipelineService.appendTag(old, "[VG] 401");
        assertTrue(merged.length() <= COL, "超过列宽会被截断: " + merged.length());
        // 被顶掉的应该是旧内容，最新这条必须在
        assertTrue(merged.endsWith("[VG] 401"), "最新原因被旧内容挤出去了: " + merged);
    }

    @Test
    void 原因里必须带来源标记_否则分不清是提交还是轮询() {
        String submit = ContentPipelineService.appendTag(null, "[VG] 视频提交失败：HTTP 401 ...");
        String poll = ContentPipelineService.appendTag(null, "[VG] 视频生成失败：HTTP 401 ...");
        assertTrue(submit.contains("视频提交失败"), submit);
        assertTrue(poll.contains("视频生成失败"), poll);
        assertTrue(submit.contains("401") && poll.contains("401"),
                "HTTP 状态码丢了，看记录还是不知道该去查 key 还是查内容");
    }

    @Test
    void 空原因不产生垃圾记录() {
        assertEquals("[AH] 保持原样", ContentPipelineService.appendTag("[AH] 保持原样", "   "));
    }
}

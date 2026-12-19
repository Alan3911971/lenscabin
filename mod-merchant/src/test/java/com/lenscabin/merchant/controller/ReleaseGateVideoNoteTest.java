package com.lenscabin.merchant.controller;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 放行台上「视频出片失败」这条记录的取词口径。
 *
 * <p>坑 #170 的下游：失败原因必须能直接回答「为什么失败」。
 * 整段 last_error 里还叠着自动愈合的补全记录，一把全贴出来的话，
 * 人得先读完「第 1 次补全成功，正文有效字符 681」才能看到真正的 401。
 */
class ReleaseGateVideoNoteTest {

    private Map<String, Object> row(String lastError) {
        Map<String, Object> m = new HashMap<>();
        m.put("last_error", lastError);
        return m;
    }

    @Test
    void 只取最后一条视频记录_不把补全历史一起贴出来() {
        String merged = "[AH#1 2026-10-31 21:35] 第1次补全成功，正文有效字符 681 "
                + "[VG] 视频生成失败：查询失败: HTTP 401";
        String s = MerchantReleaseGateController.lastVideoError(merged);
        assertEquals("[VG] 视频生成失败：查询失败: HTTP 401", s);
    }

    @Test
    void 有两条视频记录时取最近那条() {
        String s = MerchantReleaseGateController.lastVideoError(
                "[VG] 视频提交失败：HTTP 500 [VG] 视频生成失败：查询失败: HTTP 401");
        assertEquals("[VG] 视频生成失败：查询失败: HTTP 401", s);
    }

    @Test
    void 没有视频记录时不硬凑内容() {
        assertEquals("",
                MerchantReleaseGateController.lastVideoError("[AH#1] 第1次补全成功，正文有效字符 681"));
    }

    @Test
    void 空值不炸() {
        assertEquals("", MerchantReleaseGateController.lastVideoError(null));
        assertEquals("", MerchantReleaseGateController.lastVideoError(""));
    }

    @Test
    void 从行里取出来的原因能直接说清是401还是内容问题() {
        String v = MerchantReleaseGateController.lastVideoError(
                MerchantReleaseGateController.lastErrOf(row(
                        "[AH#1] 补全成功 [VG] 视频生成失败：查询失败: HTTP 401")));
        assertTrue(v.contains("HTTP 401"), "HTTP 状态码丢了，看记录还是不知道该去查 key 还是查内容: " + v);
        assertTrue(v.contains("[VG]"), "来源标记丢了，分不清是提交阶段还是轮询阶段: " + v);
    }

    @Test
    void 剥壳后只剩原因_不把同一句话说三遍() {
        assertEquals("查询失败: HTTP 401",
                MerchantReleaseGateController.videoFailReason(
                        "[AH#1] 补全成功 [VG] 视频生成失败：查询失败: HTTP 401"));
    }

    @Test
    void 提交阶段的原因同样能剥出来() {
        assertEquals("提交异常: HTTP 403 ...",
                MerchantReleaseGateController.videoFailReason("[VG] 视频提交失败：提交异常: HTTP 403 ..."));
    }

    @Test
    void 没有视频记录时剥壳不出东西() {
        assertEquals("", MerchantReleaseGateController.videoFailReason("[AH#1] 补全成功，正文有效字符 681"));
        assertEquals("", MerchantReleaseGateController.videoFailReason(null));
    }

    @Test
    void 剥壳结果里不能残留标记和事件名() {
        String r = MerchantReleaseGateController.videoFailReason(
                "[VG] 视频生成失败：查询失败: HTTP 401");
        assertTrue(!r.contains("[VG]") && !r.contains("视频生成失败") && !r.contains("："),
                "剥壳没剥干净，外面那行已经写过「出片失败」了: " + r);
    }
}

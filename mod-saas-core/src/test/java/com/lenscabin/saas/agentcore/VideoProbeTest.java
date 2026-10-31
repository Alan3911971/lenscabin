package com.lenscabin.saas.agentcore;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * VideoProbe 纯解析层单测。不连数据库、不调 Python —— 判解析正确只需要字符串。
 *
 * <p>核心要锁死的一条：**探测失败必须落成「未检测」，不是「不合格」**。
 * 放行台原来的毛病就是把没能力检测当成没字幕（规矩 256）。
 */
class VideoProbeTest {

    private static final String OK_WITH_SUB =
            "[{\"path\":\"/v/a.mp4\",\"ok\":true,\"durationSec\":10.04,\"width\":720,"
                    + "\"height\":1280,\"hasAudio\":true,\"subtitle\":true,"
                    + "\"words\":[\"戴\",\"眼镜\"],\"reason\":null}]";

    private static final String OK_NO_SUB_NO_AUDIO =
            "[{\"path\":\"/v/b.mp4\",\"ok\":true,\"durationSec\":10.04,\"width\":1088,"
                    + "\"height\":1920,\"hasAudio\":false,\"subtitle\":false,"
                    + "\"words\":[],\"reason\":\"8 帧采样中仅 0 帧检出可信文字（阈值 3 帧）\"}]";

    private static final String FAILED =
            "[{\"path\":\"/v/c.mp4\",\"ok\":false,\"durationSec\":0,\"width\":0,"
                    + "\"height\":0,\"hasAudio\":null,\"subtitle\":null,"
                    + "\"words\":[],\"reason\":\"tesseract 未安装\"}]";

    @Test
    @DisplayName("正常输出：有字幕有音轨应解析为真")
    void parsesNormalResult() {
        VideoProbe.Result r = VideoProbe.parse(OK_WITH_SUB);
        assertNotNull(r, "应当解析出结果");
        assertTrue(r.detected, "ok=true 就是检测成功过");
        assertTrue(r.hasSubtitle, "subtitle=true");
        assertTrue(r.hasAudio, "hasAudio=true");
        assertEquals(10.04, r.durationSec, 0.01);
        assertEquals(720, r.width);
        assertEquals(1280, r.height);
    }

    @Test
    @DisplayName("检测到「无字幕无音轨」时要如实返回 false，且仍算检测成功")
    void parsesNegativeButDetected() {
        VideoProbe.Result r = VideoProbe.parse(OK_NO_SUB_NO_AUDIO);
        assertNotNull(r);
        assertTrue(r.detected, "跑了检测，哪怕结论是\"没有\"，也算检测成功");
        assertFalse(r.hasSubtitle);
        assertFalse(r.hasAudio);
        assertNotNull(r.note, "判定理由要能显示给人看");
    }

    @Test
    @DisplayName("★探测失败 = 未检测，绝不等于「无字幕」")
    void failureMeansUnknownNotNoSubtitle() {
        VideoProbe.Result r = VideoProbe.parse(FAILED);
        assertNotNull(r);
        assertFalse(r.detected, "ok=false ⇒ 未检测");
        assertFalse(r.hasSubtitle, "未检测时 hasSubtitle 不应被当成可信结论");
        // 调用方据此不扣分，而不是据此扣「无字幕」的分
        assertEquals("tesseract 未安装", r.note);
    }

    @Test
    @DisplayName("完全不成形的输入返回 null；勉强成形但缺字段的降级为「未检测」")
    void garbageIsNeverTreatedAsValid() {
        assertNull(VideoProbe.parse(""), "空串 ⇒ 直接 null");
        assertNull(VideoProbe.parse("not json at all"), "非 JSON ⇒ null");

        // 缺 durationSec：宁可降级成「未检测」也不要拿半个结论去评分。
        // 这里返回 Result 而非 null 是刻意的 —— 调用方不必到处判空。
        VideoProbe.Result partial = VideoProbe.parse("{\"ok\":true}");
        assertNotNull(partial, "勉强成形时兜成一个 Result");
        assertFalse(partial.detected, "关键字段缺失 ⇒ 不许当成检测成功");
    }

    @Test
    @DisplayName("ok=true 但没有时长 ⇒ 视为未检测（时长取不到说明没真打开）")
    void missingDurationIsUnknown() {
        String s = "[{\"ok\":true,\"durationSec\":null,\"subtitle\":false,\"hasAudio\":null}]";
        VideoProbe.Result r = VideoProbe.parse(s);
        assertNotNull(r);
        assertFalse(r.detected, "没有时长的\"成功\"是不完整的，不能拿去评分");
    }

    @Test
    @DisplayName("hasAudio 缺失不算失败：音轨不是放行的决定性依据")
    void missingAudioIsStillDetected() {
        String s = "[{\"ok\":true,\"durationSec\":30.0,\"subtitle\":true,\"hasAudio\":null}]";
        VideoProbe.Result r = VideoProbe.parse(s);
        assertNotNull(r);
        assertTrue(r.detected);
        assertTrue(r.hasSubtitle);
        assertFalse(r.hasAudio, "hasAudio 缺失按保守的 false 处理，但不降级为未检测");
    }

    @Test
    @DisplayName("转义与中文要能正确还原")
    void unescapesChinese() {
        String s = "[{\"ok\":true,\"durationSec\":12.5,\"subtitle\":false,\"hasAudio\":false,"
                + "\"reason\":\"文件不存在: /opt/x/中文 视频.mp4\"}]";
        VideoProbe.Result r = VideoProbe.parse(s);
        assertNotNull(r);
        assertEquals("文件不存在: /opt/x/中文 视频.mp4", r.note);
        assertEquals(12.5, r.durationSec, 0.01);
    }

    @Test
    @DisplayName("空路径 / 不存在的文件走未检测，而不是抛异常")
    void handlesBadInputGracefully() {
        VideoProbe vp = new VideoProbe("/nonexistent/script.py", "python3",
                System.getProperty("java.io.tmpdir") + "/lc_probe_test", 1000L);
        VideoProbe.Result r1 = vp.probe("");
        assertFalse(r1.detected, "空路径");
        VideoProbe.Result r2 = vp.probe(null);
        assertFalse(r2.detected, "null 路径");
        assertNotNull(r2.note, "必须带说明，页面上才不是一片空白");
    }
}

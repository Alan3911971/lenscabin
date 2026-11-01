package com.lenscabin.ai.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 视频「提交 URL → 查询 URL」翻译的回归锁。
 *
 * <p>坑 #170：智云网关只给 POST /v1/videos/generations 放行，
 * 对 GET /v1/videos/generations/{taskId} 一律 401。
 * 而代码原先直接用「创建 URL + /{taskId}」去查，于是
 * 提交成功、视频在服务端也真的生成好了，平台却永远读不回结果，
 * 只能卡在 VIDEO_GENERATING 直到被自动愈合按超时判死。
 * 期间面板上写的是「API Key 已失效」，方向直接错了：换多少把 key 都还是 401。
 *
 * <p>这些断言红了，说明查询端点又指回创建端点了。
 */
class VideoGenerationServiceTest {

    private static final String ZHIYUN_CREATE = "https://aigw.telecomjs.com/v1/videos/generations";
    private static final String ZHIYUN_QUERY = "https://aigw.telecomjs.com/api/v3/contents/generations/tasks";
    private static final String TASK_ID = "AmNg6HehBKHtsTttdqlwqqymWP3aDxKqG5OTwuhKfmBDKXLzHfeG9XtWqMK2q0rgizM";

    @Test
    void 智云创建URL要翻译成方舟查询端点() {
        assertEquals(ZHIYUN_QUERY, VideoGenerationService.translateToQueryUrl(ZHIYUN_CREATE));
    }

    @Test
    void 查询端点绝不能还是创建端点_否则永远401() {
        String q = VideoGenerationService.translateToQueryUrl(ZHIYUN_CREATE);
        // 旧行为就是这一句：apiUrl + "/" + taskId
        String old = ZHIYUN_CREATE + "/" + TASK_ID;
        String now = q + "/" + TASK_ID;
        assertFalse(now.equals(old), "查询 URL 又退回成创建 URL 了，401 会原样复发");
        assertTrue(now.contains("/api/v3/contents/generations/tasks/"),
                "查询 URL 没指向方舟原生端点: " + now);
        assertFalse(now.contains("/v1/videos/generations/"),
                "查询 URL 里还留着被网关 401 的 /v1/videos/generations 前缀: " + now);
    }

    @Test
    void 尾部斜杠不能拼出双斜杠() {
        assertEquals(ZHIYUN_QUERY,
                VideoGenerationService.translateToQueryUrl(ZHIYUN_CREATE + "///"));
        String url = VideoGenerationService.translateToQueryUrl(ZHIYUN_CREATE + "/") + "/" + TASK_ID;
        // 只看协议之后的部分：「https://」自己就带一对双斜杠，整串 contains("//") 必为真
        String path = url.substring(url.indexOf("://") + 3);
        assertFalse(path.contains("//"), "路径里出现了双斜杠: " + url);
    }

    @Test
    void 本身就是方舟查询端点时不该再改() {
        String ark = "https://ark.cn-beijing.volces.com/api/v3/contents/generations/tasks";
        assertEquals(ark, VideoGenerationService.translateToQueryUrl(ark));
    }

    @Test
    void 认不出的URL原样返回_不做猜测() {
        String unknown = "https://example.com/openai/v1/videos";
        assertEquals(unknown, VideoGenerationService.translateToQueryUrl(unknown),
                "认不出就别猜，猜错的后果和 401 一样：查不到又不报错");
    }

    @Test
    void 拼上任务号后是完整可用的查询URL() {
        String url = VideoGenerationService.translateToQueryUrl(ZHIYUN_CREATE) + "/" + TASK_ID;
        assertEquals("https://aigw.telecomjs.com/api/v3/contents/generations/tasks/" + TASK_ID, url);
        assertTrue(url.startsWith("https://"), url);
    }
}

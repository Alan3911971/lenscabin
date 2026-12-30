package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 智能开单「先选镜架 → 拍照参数 → 按人拆多张草稿」前端契约（LC-APP-ORDER-FRAME-1230）。
 *
 * 纯静态断言：不起 Spring、不连库。检查入口页选镜架 DOM、真实商品库接口、
 * 镜架锁定与多草稿展示、点击确认按草稿卡 id 定位、镜架单价展示与金额待确认。
 */
class StoreAppOrderFrameFlowTest {

    private static String read(String rel) {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            Path p = cur.resolve(rel);
            if (Files.isRegularFile(p)) {
                try {
                    return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                } catch (Exception e) {
                    throw new RuntimeException("读取失败：" + rel, e);
                }
            }
            cur = cur.getParent();
        }
        throw new RuntimeException("找不到仓库文件：" + rel);
    }

    @Test
    void pickScreen_hasFrameSelectionStep() {
        String html = read("_app_v2/_live/ai.html");
        int aipick = html.indexOf("id=\"s-aipick\"");
        int chat = html.indexOf("id=\"s-chat\"");
        assertTrue(aipick > 0 && chat > aipick);
        String seg = html.substring(aipick, chat);
        assertTrue(seg.contains("id=\"ai5FrameBox\""), "入口页缺少选镜架区块");
        assertTrue(seg.contains("id=\"ai5FrameList\"") && seg.contains("id=\"ai5FrameKw\""),
                "选镜架区块应有搜索框与列表");
        assertTrue(seg.contains("id=\"ai5FrameGo\""), "缺少「选好，去拍照开单」入口");
        assertTrue(seg.indexOf("id=\"ai5FrameBox\"") < seg.indexOf("data-agent=\"ORDER\""),
                "选镜架步骤必须排在智能开单主 CTA 之前");
    }

    @Test
    void chatScreen_hasLockedFrameBar() {
        String html = read("_app_v2/_live/ai.html");
        int chat = html.indexOf("id=\"s-chat\"");
        String seg = html.substring(chat);
        assertTrue(seg.contains("id=\"ai5ChatFrame\""), "会话页缺少已选镜架条");
        assertTrue(seg.contains("id=\"ai5ChatFrameName\"") && seg.contains("id=\"ai5ChatFrameChange\""),
                "已选镜架条应显示名称并支持更换");
    }

    @Test
    void frameCss_isScopedAndReadable() {
        String css = read("_app_v2/_live/ai-v5.css");
        assertTrue(css.contains("#s-aipick .ai5-frame{"), "选镜架卡片样式缺失");
        assertTrue(css.contains("#s-aipick .ai5-frame-opt"), "镜架选项样式缺失");
        assertTrue(css.contains("#s-chat .ai5-chat-frame{"), "会话页镜架条样式缺失");
        assertTrue(css.contains("min-height:44px"), "镜架选项应满足 44px 触控目标");
    }

    @Test
    void apiAndScript_supportFrameLockAndMultiDrafts() {
        String core = read("_app_v2/_live_js/app-core.js");
        String app = read("_app_v2/_live_js/app.js");
        assertTrue(core.contains("aiRecognize: function (file, selectedFrame)"));
        assertTrue(core.contains("body.selectedFrame = selectedFrame"), "识别请求必须带已选镜架");
        assertTrue(app.contains("body.selectedFrame = selectedFrame"), "旧版 app.js 也需同步");

        String js = read("_app_v2/_live_js/page-ai.js");
        assertTrue(js.contains("selectedFrame: null"), "脚本缺少 selectedFrame 状态");
        assertTrue(js.contains("AppApi.products('', 200)"), "选镜架未接本店商品库真实接口");
        assertTrue(js.contains("AppApi.aiRecognize(f, S.selectedFrame)"), "拍照时未带入已选镜架");
        assertTrue(js.contains("r.drafts && r.drafts.length"), "未处理多张草稿返回");
        assertTrue(js.contains("for (var di = 0; di < ds.length; di++) showDraft(ds[di])"),
                "多张草稿必须逐张渲染");
        assertTrue(js.contains("S.drafts[cid]"), "确认按钮必须按所在草稿卡 id 定位，不能只用全局 S.draft");
        assertTrue(js.contains("row('镜架单价'"), "草稿卡应展示镜架单价（84÷2=42）");
        assertTrue(js.contains("Number(pay) <= 0"), "实收为 0/空必须标为待导购确认");
        assertFalse(js.contains("data-stale"), "多草稿模式下不应再隐藏旧卡按钮");
    }

    @Test
    void backend_supportsMultiDraftAndSharedFrameSplit() {
        String agent = read("mod-ai-agent/src/main/java/com/lenscabin/ai/agent/OrderAssistAgent.java");
        String ctrl = read("mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantAppAiController.java");
        String resp = read("mod-ai-agent/src/main/java/com/lenscabin/ai/core/AgentResponse.java");
        assertTrue(agent.contains("drafts 数组"), "提示词缺少多人拆单规则");
        assertTrue(agent.contains("84÷2=42"), "提示词缺少镜架共价均摊规则");
        assertTrue(agent.contains("R-300") && agent.contains("L-200-100x5"), "提示词缺少手写简写规则");
        assertTrue(agent.contains("156"), "提示词应明确 156 是型号非金额");
        assertTrue(agent.contains("selectedFrameOf(request)"), "Agent 未读取已选镜架上下文");
        assertTrue(agent.contains("frame_id, frame_name, frame_price"), "落库需写镜架 id/名称/单价");
        assertTrue(resp.contains("private List<Long> draftIds"), "AgentResponse 需回传全部草稿 id");
        assertTrue(ctrl.contains("body.get(\"selectedFrame\")"), "识别接口未接收已选镜架");
        assertTrue(ctrl.contains("r.put(\"drafts\", drafts)"), "识别接口未返回多张草稿");
    }
}

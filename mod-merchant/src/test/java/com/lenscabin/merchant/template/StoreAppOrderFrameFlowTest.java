package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 智能开单「拍照 / 一句话 → 按人拆多张草稿」前端契约（LC-APP-ORDER-FRAME-1230 → 2026-12-30 简化）。
 *
 * ★ 2026-12-30 用户纠正：智能开单不设任何前置步骤。上一版强制「先选镜架再拍照」，
 *   正常开单被搞复杂了。现在：拍照或一句话直接出草稿，镜架由 AI 从照片/口述里读；
 *   只有「AI 试戴选好框 → 点智能开单」这条路径会把试戴镜框作为可选上下文带进来。
 *
 * 纯静态断言：不起 Spring、不连库。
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

    /** 入口页不得再出现任何选镜架区块：开单就是拍照 / 一句话。 */
    @Test
    void pickScreen_hasNoFrameSelectionStep() {
        String html = read("_app_v2/_live/ai.html");
        int aipick = html.indexOf("id=\"s-aipick\"");
        int chat = html.indexOf("id=\"s-chat\"");
        assertTrue(aipick > 0 && chat > aipick);
        String seg = html.substring(aipick, chat);
        for (String banned : new String[]{"ai6FrameSheet", "ai6FrameList", "ai6FrameKw",
                "ai6FrameGo", "ai6FrameBtn", "先选镜架", "开单第 1 步"}) {
            assertFalse(seg.contains(banned), "智能开单不应强制选镜架，仍残留: " + banned);
        }
        assertTrue(seg.contains("id=\"ai6Cam\""), "缺拍照开单主入口");
    }

    /** 会话页的镜架条只在试戴带过来时出现，且可以取消。 */
    @Test
    void chatScreen_hasOptionalTryonFrameBar() {
        String html = read("_app_v2/_live/ai.html");
        int chat = html.indexOf("id=\"s-chat\"");
        String seg = html.substring(chat);
        assertTrue(seg.contains("id=\"ai6ChatFrame\""), "会话页缺少试戴镜架条");
        assertTrue(seg.contains("id=\"ai6ChatFrameName\"") && seg.contains("id=\"ai6ChatFrameClear\""),
                "试戴镜架条应显示名称并支持取消");
    }

    @Test
    void frameCss_isScopedAndReadable() {
        String css = read("_app_v2/_live/ai-v6.css");
        assertTrue(css.contains("#s-chat .ai6-chat-frame{"), "会话页镜架条样式缺失");
        assertFalse(css.contains("#s-aipick .ai6-frame-opt"), "入口页选镜架样式应已移除");
        assertTrue(css.contains("min-height:44px"), "可点击目标应满足 44px 触控目标");
    }

    @Test
    void apiAndScript_supportFrameContextAndMultiDrafts() {
        String core = read("_app_v2/_live_js/app-core.js");
        String app = read("_app_v2/_live_js/app.js");
        assertTrue(core.contains("aiRecognize: function (file, selectedFrame)"));
        assertTrue(core.contains("body.selectedFrame = selectedFrame"), "识别请求必须能带可选镜架上下文");
        assertTrue(app.contains("body.selectedFrame = selectedFrame"), "旧版 app.js 也需同步");

        String js = read("_app_v2/_live_js/page-ai.js");
        assertTrue(js.contains("selectedFrame: null"), "脚本缺少 selectedFrame 状态");
        assertTrue(js.contains("lc_tryon_order_frame"), "未读取试戴带过来的镜框上下文");
        assertTrue(js.contains("AppApi.aiRecognize(f, S.selectedFrame)"), "拍照时未带入可选镜架上下文");
        assertTrue(js.contains("r.drafts && r.drafts.length"), "未处理多张草稿返回");
        assertTrue(js.contains("for (var di = 0; di < ds.length; di++) showDraft(ds[di])"),
                "多张草稿必须逐张渲染");
        assertTrue(js.contains("S.drafts[cid]"), "确认按钮必须按所在草稿卡 id 定位，不能只用全局 S.draft");
        assertTrue(js.contains("row('镜架单价'"), "草稿卡应展示镜架单价（84÷2=42）");
        assertTrue(js.contains("Number(pay) <= 0"), "实收为 0/空必须标为待导购确认");
        assertFalse(js.contains("data-stale"), "多草稿模式下不应再隐藏旧卡按钮");
        assertFalse(js.contains("先选一款镜架"), "拍照开单不得被选镜架拦截");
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
        assertTrue(agent.contains("selectedFrameOf(request)"), "Agent 未读取可选镜架上下文");
        assertTrue(agent.contains("frame_id, frame_name, frame_price"), "落库需写镜架 id/名称/单价");
        assertTrue(resp.contains("private List<Long> draftIds"), "AgentResponse 需回传全部草稿 id");
        assertTrue(ctrl.contains("body.get(\"selectedFrame\")"), "识别接口未接收可选镜架上下文");
        assertTrue(ctrl.contains("r.put(\"drafts\", drafts)"), "识别接口未返回多张草稿");
    }
}

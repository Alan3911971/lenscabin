package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 店员端 App 智能开单页（#s-chat）v6「统一极简对话」契约回归
 * （2026-12-30，LC-APP-CHAT-V6-1230）。
 *
 * 旧版四项问题（用户全选确认）：空壳历史草稿占首屏、大片空白、草稿卡太密红字刺眼、
 * 风格与 v6 入口页割裂。v6 增量层限定 #s-chat、独立 ai6c- 类名空间，
 * 保留全部既有 DOM id、data-draft-* 钩子与业务函数。
 */
class StoreAppChatV6VisualTest {

    private static final String HTML = "_app_v2/_live/ai.html";
    private static final String CSS = "_app_v2/_live/ai-chat-v6.css";
    private static final String JS = "_app_v2/_live_js/page-ai.js";

    private String readRepo(String rel) throws Exception {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            Path p = cur.resolve(rel);
            if (Files.isRegularFile(p)) return Files.readString(p, StandardCharsets.UTF_8);
            cur = cur.getParent();
        }
        fail("找不到仓库文件: " + rel);
        return "";
    }

    @Test
    void htmlHasV6EmptyStateAndStyleLink() throws Exception {
        String html = readRepo(HTML);
        assertTrue(html.contains("ai-chat-v6.css?v=20261231chatdock"), "未引入智能开单页 v6 样式");
        int a = html.indexOf("id=\"s-chat\"");
        assertTrue(a > 0, "未定位 #s-chat");
        String seg = html.substring(a, Math.min(html.length(), a + 1800));
        assertTrue(seg.contains("class=\"topbar ai6-bar\""), "顶栏未接入 v6 浅色栏");
        assertTrue(seg.contains("换岗位 ›"), "顶栏未与入口页口径统一");
        assertTrue(seg.contains("id=\"ai6cEmpty\""), "缺少上方收口块");
        assertTrue(seg.contains("id=\"ai6cDock\""), "缺少底部动作区");
        assertTrue(seg.contains("id=\"ai6cCamBtn\""), "缺少拍照开单主按钮");
        assertTrue(seg.contains("拍照开单"), "主按钮文案缺失");
    }

    @Test
    void dockSitsAboveComposerAndHidesOnConversation() throws Exception {
        String html = readRepo(HTML);
        int a = html.indexOf("id=\"s-chat\"");
        int body = html.indexOf("id=\"aiBody\"", a);
        int dock = html.indexOf("id=\"ai6cDock\"", a);
        int composer = html.indexOf("id=\"aiIn\"", a);
        assertTrue(body > 0 && dock > body && composer > dock,
                "底部动作区必须位于消息流之后、输入区之前");
        int empty = html.indexOf("id=\"ai6cEmpty\"", a);
        assertTrue(empty > body && empty < dock,
                "上方收口块必须位于消息流内，且在底部动作区之前");
        String css = readRepo(CSS).replaceAll("(?s)/\\*.*?\\*/", "");
        assertTrue(css.contains("#s-chat .ai6c-dock"), "缺少底部动作区样式");
        assertTrue(css.contains("#s-chat .ai6c-cam-tx b"), "缺少主按钮主副文案样式");
        assertTrue(css.contains("border-top: 0 !important"), "输入区旧横线未去掉");
        String js = readRepo(JS);
        assertTrue(js.contains("var dock = el('ai6cDock');"), "发消息时未隐藏底部动作区");
        assertTrue(js.contains("var dockBack = el('ai6cDock');"), "切换岗位返回时未恢复底部动作区");
    }

    @Test
    void cssScopedToChatAndDefinesTokens() throws Exception {
        String css = readRepo(CSS).replaceAll("(?s)/\\*.*?\\*/", "");
        assertTrue(css.contains("#s-chat {"), "缺少 #s-chat 令牌块");
        for (String tk : new String[]{"--ai6-brand:", "--ai6-ink:", "--ai6-canvas:", "--ai6-amber-soft:", "--ai6-sh:"}) {
            assertTrue(css.contains(tk), "缺少令牌 " + tk);
        }
        assertTrue(css.contains("#s-chat .ai6c-empty"), "缺少空态样式");
        assertTrue(css.contains("#s-chat .ai6c-grid"), "缺少草稿摘要卡两列布局");
        assertTrue(css.contains("#s-chat .ai6c-acts [data-draft-ok]:disabled"), "缺少禁用态样式");
        assertFalse(css.contains("#s-aipick"), "作用域污染到入口页");
        assertFalse(css.contains(".extract-miss"), "不应再使用旧版红字缺项样式");
    }

    @Test
    void jsFiltersEmptyDraftAndKeepsHooks() throws Exception {
        String js = readRepo(JS);
        assertTrue(js.contains("function isUsefulDraft(d)"), "缺少空壳草稿过滤");
        assertTrue(js.contains("24 * 3600 * 1000"), "缺少近 24h 草稿窗口");
        assertTrue(js.contains("var empty = el('ai6cEmpty');"), "发消息时未隐藏空态");
        assertTrue(js.contains("var camBtn = el('ai6cCamBtn');"), "空态主按钮未绑定");
        assertTrue(js.contains("pickFile('file')"), "空态主按钮未复用拍照上传链路");
        assertTrue(js.contains("data-draft-card="), "丢失草稿卡钩子");
        assertTrue(js.contains("data-draft-ok="), "丢失确认开单钩子");
        assertTrue(js.contains("data-draft-fix="), "丢失改一下钩子");
        assertTrue(js.contains("ai6c-miss"), "缺失字段未改为中性灰");
        assertFalse(js.contains("还有一张没开单的草稿"), "旧版自动拉历史草稿提示仍存在");
    }
}

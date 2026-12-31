package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 店员端 App 智能开单页（#s-chat）v6.2「单据处理台」契约回归
 * （2026-12-31，LC-APP-CHAT-V6-1231）。
 *
 * 核心口径：智能开单是「拍单据 → 出草稿 → 确认开单」任务台，不是空白聊天窗口。
 * 主操作台 #ai6cDock 常驻贴底，空态 / 对话 / 失败态都不隐藏；
 * 失败消息用 ai6c-err 状态条承接并给明确出口。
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
    void htmlHasV62TaskDeskAndStyleLink() throws Exception {
        String html = readRepo(HTML);
        assertTrue(html.contains("ai-chat-v6.css?v=20261231chatstudio"), "未引入智能开单页 v6.2 样式");
        int a = html.indexOf("id=\"s-chat\"");
        assertTrue(a > 0, "未定位 #s-chat");
        String seg = html.substring(a, Math.min(html.length(), a + 2200));
        assertTrue(seg.contains("class=\"topbar ai6-bar\""), "顶栏未接入 v6 浅色栏");
        assertTrue(seg.contains("换岗位 ›"), "顶栏未与入口页口径统一");
        assertTrue(seg.contains("id=\"ai6cEmpty\""), "缺少上方口径块");
        assertTrue(seg.contains("id=\"ai6cDock\""), "缺少常驻开单操作台");
        assertTrue(seg.contains("class=\"ai6c-panel\""), "缺少操作台卡片");
        assertTrue(seg.contains("id=\"ai6cCamBtn\""), "缺少拍照开单主按钮");
        assertTrue(seg.contains("id=\"ai6cTextBtn\""), "缺少一句话开单入口");
        assertTrue(seg.contains("拍照开单"), "主按钮文案缺失");
    }

    @Test
    void dockSitsAboveComposerAndStaysVisible() throws Exception {
        String html = readRepo(HTML);
        int a = html.indexOf("id=\"s-chat\"");
        int body = html.indexOf("id=\"aiBody\"", a);
        int dock = html.indexOf("id=\"ai6cDock\"", a);
        int composer = html.indexOf("id=\"aiIn\"", a);
        assertTrue(body > 0 && dock > a && dock < body && composer > body,
                "开单操作台必须置顶常驻于消息流之前、输入区之上");
        int empty = html.indexOf("id=\"ai6cEmpty\"", a);
        assertTrue(empty > body && empty < composer,
                "上方口径块必须位于消息流内");
        String css = readRepo(CSS).replaceAll("(?s)/\\*.*?\\*/", "");
        assertTrue(css.contains("#s-chat .ai6c-dock"), "缺少常驻操作台样式");
        assertTrue(css.contains("#s-chat .ai6c-panel"), "缺少操作台卡片样式");
        assertTrue(css.contains("#s-chat .ai6c-cam-tx b"), "缺少主按钮文案样式");
        assertTrue(css.contains("#s-chat .ai6c-text"), "缺少一句话开单入口样式");
        assertTrue(css.contains("padding-bottom:14px !important"), "旧版 92px 底部空洞未去掉");
        assertFalse(css.contains("#s-chat .ai-in"), "底部输入区与麦克风/加号/发送按钮必须保持共享原样，不得覆盖");
        String js = readRepo(JS);
        assertTrue(js.contains("var dock = el('ai6cDock');"), "发消息时未处理操作台");
        assertTrue(js.contains("var dockBack = el('ai6cDock');"), "切换岗位返回时未恢复操作台");
        assertFalse(js.contains("if (dock) dock.style.display = 'none';"),
                "操作台不得在对话或失败态隐藏，否则整页只剩一条报错 + 大片空白");
        assertTrue(js.contains("ai6c-err"), "失败消息未套用状态条样式");
    }

    @Test
    void cssScopedToChatAndDefinesTokens() throws Exception {
        String css = readRepo(CSS).replaceAll("(?s)/\\*.*?\\*/", "");
        assertTrue(css.contains("#s-chat {"), "缺少 #s-chat 令牌块");
        for (String tk : new String[]{"--ai6-brand:", "--ai6-ink:", "--ai6-canvas:", "--ai6-amber-soft:", "--ai6-sh:"}) {
            assertTrue(css.contains(tk), "缺少令牌 " + tk);
        }
        assertTrue(css.contains("#s-chat .ai6c-empty"), "缺少空态样式");
        assertTrue(css.contains("#s-chat .msg.ai.ai6c-err"), "缺少失败状态条样式");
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
        assertTrue(js.contains("var camBtn = el('ai6cCamBtn');"), "主按钮未绑定");
        assertTrue(js.contains("var textBtn = el('ai6cTextBtn');"), "一句话入口未绑定");
        assertTrue(js.contains("pickFile('file')"), "主按钮未复用拍照上传链路");
        assertTrue(js.contains("data-draft-card="), "丢失草稿卡钩子");
        assertTrue(js.contains("data-draft-ok="), "丢失确认开单钩子");
        assertTrue(js.contains("data-draft-fix="), "丢失改一下钩子");
        assertTrue(js.contains("ai6c-miss"), "缺失字段未改为中性灰");
        assertFalse(js.contains("还有一张没开单的草稿"), "旧版自动拉历史草稿提示仍存在");
    }
}

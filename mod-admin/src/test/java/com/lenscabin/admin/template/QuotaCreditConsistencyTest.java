package com.lenscabin.admin.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 额度口径统一回归测试（2026-12-15）。
 *
 * 背景：系统里 AI 试戴扣旧「次数」表、其余 AI 动作扣「积分」表，两套池并行，
 *      导致后台界面分裂：采购记录的「新增采购」仍按次、额度管理页只讲次数/Token。
 *      本次把后台的额度入口统一到 AI 积分口径：
 *      · 采购记录页 → 「积分充值」视图（新增充值走积分账户），旧采购单据降为只读历史视图；
 *      · 额度管理页 → 主视图为门店 AI 积分，旧次数/Token 批发池降为「历史额度（已停用）」；
 *      · 开店申请入口 → 归入门店后台侧栏。
 *
 * 本测试锁死：
 * ① 采购记录页不再提供按次/Token 的新增入口，只提供积分充值；
 * ② 额度管理页主视图是积分，且旧额度区明确标注「已停用」；
 * ③ 三个额度页面都必须用 sp-* 规范体系，不得回退到自造卡片；
 * ④ 开店申请入口同时存在于 SaaS 层与门店后台侧栏；
 * ⑤ 标签结构平衡（防止模板写坏导致布局塌陷）。
 */
class QuotaCreditConsistencyTest {

    private static final Path BASE = Paths.get("src", "main");
    private static final String TPL_PURCHASES = "resources/templates/admin/quota-purchases.html";
    private static final String TPL_TRYON = "resources/templates/admin/quota-tryon.html";
    private static final String TPL_LAYOUT = "resources/templates/admin/layout.html";
    private static final String CTRL = "java/com/lenscabin/admin/controller/SaasQuotaController.java";
    /** 仓储在 mod-common 模块，需要跨模块定位 */
    private static final String REPO_SUFFIX = "common/repository/AiCreditLogRepository.java";

    /** 从 user.dir 向上探测到含 src/main 的模块根（兼容仓库根 / 模块根两种启动目录）。 */
    private static Path moduleRoot() {
        Path cur = Paths.get(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            if (Files.isDirectory(cur.resolve("src/main"))) return cur;
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到模块根目录");
    }

    private String read(String rel) throws Exception {
        Path p = moduleRoot().resolve("src/main").resolve(rel);
        assertTrue(Files.exists(p), "文件不存在：" + p.toAbsolutePath());
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    // ── ① 采购记录页：新增充值必须是积分 ──────────────────────────────
    @Test
    void purchases_topupUsesCreditOnly() throws Exception {
        String html = read(TPL_PURCHASES);
        assertTrue(html.contains("@{/admin/quota/recharge/credit}"),
                "新增充值必须提交到积分接口 /admin/quota/recharge/credit");
        assertTrue(html.contains("name=\"credits\""), "新增充值必须有积分数字段 credits");
        assertTrue(html.contains("name=\"storeId\""), "新增充值必须有门店字段 storeId");
        // 旧的按次/Token 新增入口必须移除
        assertFalse(html.contains("name=\"tryonAmount\""), "不应再有试戴次数字段");
        assertFalse(html.contains("name=\"modelAmount\""), "不应再有 Token 字段");
        assertFalse(html.contains("name=\"quotaType\""), "不应再有额度类型切换");
        assertFalse(html.contains("@{/admin/quota/purchases/create}"), "不应再提交到旧批发池采购接口");
        assertFalse(html.contains("AI试戴（按次）"), "不应再出现「按次」术语");
    }

    @Test
    void purchases_legacyViewIsReadOnly() throws Exception {
        String html = read(TPL_PURCHASES);
        assertTrue(html.contains("历史采购"), "必须保留历史采购视图入口（供旧单据对账）");
        assertTrue(html.contains("仅供历史对账查看"), "历史采购视图必须明确标注只读留档");
        assertTrue(html.contains("creditTopups"), "必须提供积分充值流水视图");
    }

    // ── ② 额度管理页：主视图是积分 ──────────────────────────────────
    @Test
    void tryonPage_mainViewIsCredit() throws Exception {
        String html = read(TPL_TRYON);
        // 2026-12-17：概览指标改用「列表页标准块」指标卡片段渲染（statsSo），
        // 指标名与数值由 Controller 的 stats 注入，页面不再直写 cBalance/cConsumed。
        assertTrue(html.contains("list-standard :: statsSo"),
                "额度管理页必须用列表页标准指标卡片段渲染概览指标");
        String ctrl = read(CTRL);
        assertTrue(ctrl.contains("积分总余额"), "额度管理页主视图必须是积分余额");
        assertTrue(html.contains("creditRows"), "必须提供门店积分明细（creditRows）");
        assertTrue(ctrl.contains("cBalance") && ctrl.contains("cConsumed"), "必须提供积分汇总指标");
        assertTrue(html.contains("历史额度（已停用）"), "旧次数/Token 批发池必须降级并标注已停用");
        assertTrue(html.contains("积分消耗规则"), "必须说明积分消耗规则");
    }

    @Test
    void tryonPage_noLegacyNewEntry() throws Exception {
        String html = read(TPL_TRYON);
        // 主视图下不得再出现「立即采购」「采购额度」等引导去旧批发池的入口
        assertFalse(html.contains("立即采购"), "不应再引导去旧采购入口");
        assertFalse(html.contains("采购额度</a>"), "不应再有采购额度按钮");
    }

    // ── ③ 三个额度页面统一用 sp-* 规范体系 ───────────────────────────
    @Test
    void allQuotaPages_useStoreSpecSystem() throws Exception {
        for (String rel : new String[]{TPL_PURCHASES, TPL_TRYON,
                "resources/templates/admin/quota-recharge.html"}) {
            String html = read(rel);
            assertTrue(html.contains("sp-pagehead"), rel + " 须用 sp-pagehead");
            // 2026-12-17：概览指标卡允许用「列表页标准块」指标卡片段（statsSo）替代裸 sp-kpi
            assertTrue(html.contains("sp-kpi") || html.contains("list-standard :: statsSo"),
                    rel + " 须用 sp-kpi 或标准指标卡片段（statsSo）");
            assertFalse(html.contains("data-card"), rel + " 不应再有自造 data-card");
            assertFalse(html.contains("stat-card"), rel + " 不应再有自造 stat-card");
            assertFalse(html.contains("page-toolbar"), rel + " 不应再有自造 page-toolbar");
        }
    }

    // ── ④ 开店申请入口归位门店后台 ──────────────────────────────────
    @Test
    void storeApply_inSidebarForBothPlatformAndStore() throws Exception {
        String layout = read(TPL_LAYOUT);
        int total = countOccurrences(layout, "/admin/store/apply");
        assertTrue(total >= 2,
                "开店申请入口必须同时存在于 SaaS 层与门店后台侧栏，实测出现 " + total + " 次");

        // 门店后台块 = 门店角色 th:block 起始处，其后才是门店分组
        int storeBlock = layout.indexOf("role == 'GUIDE'");
        assertTrue(storeBlock > 0, "未找到门店后台侧栏块");
        String storeSection = layout.substring(storeBlock);
        assertTrue(storeSection.contains("/admin/store/apply"),
                "开店申请入口必须出现在门店后台侧栏块内");
        // 且必须在某个 menu-group 分组里（不是游离的裸链接）
        int applyIdx = storeSection.indexOf("/admin/store/apply");
        int groupIdx = storeSection.lastIndexOf("menu-group", applyIdx);
        assertTrue(groupIdx > 0 && applyIdx > groupIdx,
                "开店申请入口必须落在门店后台的某个 menu-group 分组内");
    }

    /**
     * 2026-12-15：开店申请在 SaaS 层从「商家与门店」组里独立出来。
     * 那个组装的是平台级商家/工厂资源，开店申请是门店级开通流程，混在一起语义不对。
     */
    @Test
    void storeApply_notInsideMerchantsGroup() throws Exception {
        String layout = read(TPL_LAYOUT);
        int g = layout.indexOf("data-group=\"merchants\"");
        assertTrue(g > 0, "未找到「商家与门店」分组");
        int gEnd = layout.indexOf("</div>", layout.indexOf("data-group=\"merchants\""));
        // 该分组的 menu-body 范围
        int bodyStart = layout.indexOf("menu-body", g);
        int bodyEnd = layout.indexOf("</div>", bodyStart);
        String body = layout.substring(bodyStart, bodyEnd);
        assertFalse(body.contains("/admin/store/apply"),
                "开店申请不得再放在 SaaS 层「商家与门店」分组内");
        // SaaS 层改为独立分组
        assertTrue(layout.contains("data-group=\"saas-apply\""),
                "SaaS 层必须有独立的 saas-apply 分组承载开店申请");
    }

    @Test
    void saasApplyGroup_hasHueInBothThemes() throws Exception {
        String css = read("resources/static/admin/saas-menu-v2.css");
        assertTrue(css.contains("data-group=\"saas-apply\""),
                "saas-apply 分组必须在 CSS 里有色相定义");
        int light = css.indexOf("html:not([data-theme=\"dark\"])");
        int dark = css.indexOf("html[data-theme=\"dark\"])");
        int lightHit = css.indexOf("data-group=\"saas-apply\"", light);
        int darkHit = css.indexOf("data-group=\"saas-apply\"", dark);
        assertTrue(lightHit > light, "缺少亮色模式色相定义");
        assertTrue(darkHit > dark, "缺少暗色模式色相定义");
    }

    // ── ⑤ 标签结构平衡 ─────────────────────────────────────────────
    @Test
    void quotaPages_haveBalancedTags() throws Exception {
        for (String rel : new String[]{TPL_PURCHASES, TPL_TRYON,
                "resources/templates/admin/quota-recharge.html"}) {
            String html = read(rel);
            for (String tag : new String[]{"div", "form", "table", "tbody", "thead", "tr", "select", "script", "style"}) {
                int open = countTagOpen(html, tag);
                int close = countOccurrences(html, "</" + tag + ">");
                assertEquals(open, close, rel + " 的 <" + tag + "> 开闭不平衡：" + open + " / " + close);
            }
        }
    }

    // ── 后端：积分流水查询与接口 ─────────────────────────────────────
    @Test
    void controller_exposesCreditTopups() throws Exception {
        String java = read(CTRL);
        assertTrue(java.contains("creditTopupRows"), "必须提供积分入账流水查询");
        assertTrue(java.contains("findTop300ByRefTypeInOrderByIdDesc"), "必须按类型查全平台入账流水");
        assertTrue(java.contains("creditPrice"), "必须给页面传积分参考单价");
        // 数量列不得再统一取 modelAmount（TRYON 会显示 0）
        assertFalse(java.contains("+ \"次\") : (p.getModelAmount()"),
                "采购数量列必须按类型分别取 tryonAmount / modelAmount");
        assertTrue(java.contains("p.getTryonAmount() + \" 次\""),
                "TRYON 类型数量必须取 tryonAmount 并标「次」");
    }

    @Test
    void repository_hasCreditTopupQuery() throws Exception {
        String repo = readRepo();
        assertTrue(repo.contains("findTop300ByRefTypeInOrderByIdDesc"),
                "仓储必须提供按 refType 查入账流水的方法");
    }

    /** 仓储在 mod-common：从仓库根按后缀定位。 */
    private String readRepo() throws Exception {
        Path cur = moduleRoot();
        for (int i = 0; i < 4 && cur != null; i++) {
            Path p = cur.resolve("src/main/java/com/lenscabin/" + REPO_SUFFIX);
            if (Files.exists(p)) {
                return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            }
            // 若当前是 mod-admin 模块根，向上找仓库根再看 mod-common
            Path mod = cur.resolve("mod-common/src/main/java/com/lenscabin/" + REPO_SUFFIX);
            if (Files.exists(mod)) {
                return new String(Files.readAllBytes(mod), StandardCharsets.UTF_8);
            }
            cur = cur.getParent();
        }
        throw new IllegalStateException("找不到 AiCreditLogRepository：" + REPO_SUFFIX);
    }

    // ── 工具 ─────────────────────────────────────────────────────────
    private static int countOccurrences(String text, String needle) {
        int n = 0, i = 0;
        while ((i = text.indexOf(needle, i)) >= 0) { n++; i += needle.length(); }
        return n;
    }

    private static int countTagOpen(String html, String tag) {
        Matcher m = Pattern.compile("<" + tag + "[\\s>]").matcher(html);
        int n = 0;
        while (m.find()) n++;
        return n;
    }
}

package com.lenscabin.admin.template;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 手动充值「改充 AI 积分」回归测试（2026-12-15）。
 *
 * 背景：手动充值页此前充的是旧「AI试戴次数 / 模型Token」额度池
 *      （lc_store_quota_*，建表注释已标注「不再扣减」），而门店/员工实际消耗的是
 *      AI 积分（lc_store_ai_credit）。两者单位不一致：页面显示「次数」，员工侧显示「积分」。
 *      本改造把手动充值统一为充 AI 积分。
 *
 * 本测试锁死：
 * ① 手动充值模板提交到积分接口，表单字段为 credits/storeId；
 * ② 模板不再出现旧的「次数/Token」充值字段与额度类型切换；
 * ③ 后端新增 rechargeCredit 端点，走 AiCreditService.topup，写入积分账户；
 * ④ 旧的 createPurchase 入口仍保留（采购记录弹窗仍用旧批发池，历史单据可查）。
 */
class RechargeCreditTest {

    private static final String TPL = "resources/templates/admin/quota-recharge.html";
    private static final String CTRL = "java/com/lenscabin/admin/controller/SaasQuotaController.java";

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

    @Test
    void template_postsToCreditEndpoint() throws Exception {
        String html = read(TPL);
        assertTrue(html.contains("@{/admin/quota/recharge/credit}"),
                "手动充值表单必须提交到积分充值接口 /admin/quota/recharge/credit");
        assertTrue(html.contains("name=\"credits\""), "表单必须有积分输字段 credits");
        assertTrue(html.contains("name=\"storeId\""), "表单必须有门店字段 storeId");
    }

    @Test
    void template_hasNoLegacyQuotaFields() throws Exception {
        String html = read(TPL);
        assertFalse(html.contains("name=\"tryonAmount\""), "不应再出现旧的试戴次数字段");
        assertFalse(html.contains("name=\"modelAmount\""), "不应再出现旧的 Token 字段");
        assertFalse(html.contains("name=\"quotaType\""), "不应再出现旧的额度类型切换");
        assertFalse(html.contains("AI试戴（按次）"), "不应再展示旧的「按次」术语");
        assertTrue(html.contains("积分"), "页面应以「积分」为单位");
    }

    @Test
    void template_usesStoreSpecLayoutSystem() throws Exception {
        String html = read(TPL);
        // 布局必须走 store-spec.css 的 sp-* 体系，而不是自造的 data-card / stat-card
        assertTrue(html.contains("sp-pagehead"), "页头须用 sp-pagehead");
        assertTrue(html.contains("sp-kpi-grid"), "KPI 区须用 sp-kpi-grid");
        assertTrue(html.contains("sp-kpi"), "KPI 卡须用 sp-kpi");
        assertTrue(html.contains("class=\"sx\""), "表单分区须用 sx 序号体系");
        assertFalse(html.contains("data-card"), "不应再有自造的 data-card 卡片体系");
        assertFalse(html.contains("stat-card"), "不应再有自造的 stat-card 卡片体系");
        assertFalse(html.contains("page-toolbar"), "不应再有自造的 page-toolbar（与 sp-pagehead 重复）");
        // 响应式：不得用行内 style 覆盖栅格列数，否则窄屏断点失效
        assertFalse(html.matches("(?s).*style=\"[^\"]*grid-template-columns[^\"]*\".*"),
                "不得用行内 style 覆盖栅格列数（会破坏窄屏断点）");
    }

    @Test
    void controller_rechargeCreditWritesAiCredit() throws Exception {
        String java = read(CTRL);
        assertTrue(java.contains("@PostMapping(\"/recharge/credit\")"), "必须存在积分充值端点");
        int idx = java.indexOf("rechargeCredit(");
        assertTrue(idx >= 0, "必须存在 rechargeCredit 方法");
        String tail = java.substring(idx, Math.min(java.length(), idx + 1600));
        assertTrue(tail.contains("aiCreditService.topup("),
                "积分充值必须走 AiCreditService.topup（统一账本 + 流水）");
        assertFalse(tail.contains("quotaLedger.creditStore"),
                "积分充值不得再写旧次数/Token 额度池");
        assertFalse(tail.contains("quotaLedger.creditFactory"),
                "积分充值不得再写商家批发池");
    }

    @Test
    void controller_injectsCreditService() throws Exception {
        String java = read(CTRL);
        assertTrue(java.contains("AiCreditService aiCreditService"), "Controller 必须注入 AiCreditService");
        assertTrue(java.contains("StoreAiCreditRepository storeAiCreditRepo"), "Controller 必须注入积分账户仓储");
    }

    @Test
    void legacyPurchaseEntryStillExists() throws Exception {
        String java = read(CTRL);
        assertTrue(java.contains("@PostMapping(\"/purchases/create\")"),
                "采购记录弹窗仍使用旧入口，须保留 createPurchase，历史单据可查");
    }
}

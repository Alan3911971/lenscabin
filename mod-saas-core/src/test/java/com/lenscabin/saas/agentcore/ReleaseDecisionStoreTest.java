package com.lenscabin.saas.agentcore;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 签字前置校验的评测集（T2/T3）。
 *
 * <p>为什么单独测这个：签字是整条链路上**唯一改状态**的动作，它写下的每一行都会被当作
 * 「人已经看过并同意」的证据。校验松一格，就等于系统替人签了字 —— 出了问题没人能追溯。
 * 所以这里把「什么情况下不许签字」逐条固化成断言，而不靠点页面发现。
 *
 * <p>覆盖三类：
 * <ul>
 *   <li>正常：内容放行、视频放行、发货勾满放行、驳回带理由</li>
 *   <li>边界：驳回理由只有 1 个字 / 勾了 3 项 / 勾了自己编的字段名 / 放行缺分数</li>
 *   <li>对抗：拿 video 的 id 冒充 content、大小写混写、空 id、未知产线</li>
 * </ul>
 */
class ReleaseDecisionStoreTest {

    private static final List<String> ALL4 = Arrays.asList("商品", "规格", "数量", "收件人");

    // ───────────── 正常路径：必须放行 ─────────────

    @Test
    @DisplayName("内容放行：带分数等级即通过")
    void contentReleaseOk() {
        assertNull(ReleaseDecisionStore.validate("content", "content:12", "RELEASE",
                null, Collections.emptyList(), 45, "YELLOW"));
    }

    @Test
    @DisplayName("视频放行：不需要勾任何字段")
    void videoReleaseOk() {
        assertNull(ReleaseDecisionStore.validate("video", "video:35", "RELEASE",
                null, null, 35, "yellow"));
    }

    @Test
    @DisplayName("发货放行：四项勾满才通过")
    void shipmentReleaseOk() {
        assertNull(ReleaseDecisionStore.validate("shipment", "shipment:98", "RELEASE",
                null, ALL4, 80, "RED"));
    }

    @Test
    @DisplayName("驳回：有理由即通过，且不要求分数")
    void rejectOk() {
        assertNull(ReleaseDecisionStore.validate("shipment", "shipment:98", "REJECT",
                "数量对不上，实物 2 只单据 3 只", Collections.emptyList(), null, null));
    }

    @Test
    @DisplayName("大小写与空格：reLease / release 都接受")
    void caseInsensitive() {
        assertNull(ReleaseDecisionStore.validate(" Content ", " content:7 ", "reLease",
                null, null, 10, "GREEN"));
    }

    // ───────────── 边界：必须拒绝 ─────────────

    @Test
    @DisplayName("驳回理由只有 1 个字：拒绝")
    void rejectTooShort() {
        String msg = ReleaseDecisionStore.validate("content", "content:1", "REJECT",
                "错", null, null, null);
        assertNotNull(msg);
        assertTrue(msg.contains("驳回必须写理由"), msg);
    }

    @Test
    @DisplayName("驳回理由全是空格：拒绝")
    void rejectBlank() {
        String msg = ReleaseDecisionStore.validate("content", "content:1", "REJECT",
                "    ", null, null, null);
        assertNotNull(msg);
    }

    @Test
    @DisplayName("发货只勾了 3 项：拒绝并指名缺哪项")
    void shipmentMissingOne() {
        String msg = ReleaseDecisionStore.validate("shipment", "shipment:5", "RELEASE",
                null, Arrays.asList("商品", "规格", "数量"), 80, "RED");
        assertNotNull(msg);
        assertTrue(msg.contains("收件人"), msg);
    }

    @Test
    @DisplayName("发货勾了自编字段名：拒绝（防止凑数绕过）")
    void shipmentFakeField() {
        List<String> f = new ArrayList<>(ALL4);
        f.add("我看过了");
        String msg = ReleaseDecisionStore.validate("shipment", "shipment:5", "RELEASE",
                null, f, 80, "RED");
        assertNotNull(msg);
        assertTrue(msg.contains("无效项"), msg);
    }

    @Test
    @DisplayName("发货放行没有分数：拒绝（不许拿 null 充证据）")
    void shipmentReleaseNoScore() {
        String msg = ReleaseDecisionStore.validate("shipment", "shipment:5", "RELEASE",
                null, ALL4, null, "RED");
        assertNotNull(msg);
        assertTrue(msg.contains("分数"), msg);
    }

    @Test
    @DisplayName("打分缺等级：拒绝")
    void releaseNoGrade() {
        assertNotNull(ReleaseDecisionStore.validate("content", "content:3", "RELEASE",
                null, null, 30, "  "));
    }

    // ───────────── 对抗：必须拒绝 ─────────────

    @Test
    @DisplayName("拿 video 的 id 冒充 content：拒绝")
    void kindIdMismatch() {
        String msg = ReleaseDecisionStore.validate("content", "video:35", "RELEASE",
                null, null, 30, "YELLOW");
        assertNotNull(msg);
        assertTrue(msg.contains("不匹配"), msg);
    }

    @Test
    @DisplayName("未知产线：拒绝")
    void unknownKind() {
        assertNotNull(ReleaseDecisionStore.validate("order", "order:1", "RELEASE",
                null, null, 1, "GREEN"));
    }

    @Test
    @DisplayName("空 id / null id：拒绝")
    void blankId() {
        assertNotNull(ReleaseDecisionStore.validate("content", "", "RELEASE", null, null, 1, "GREEN"));
        assertNotNull(ReleaseDecisionStore.validate("content", null, "RELEASE", null, null, 1, "GREEN"));
    }

    @Test
    @DisplayName("decision 乱写（APPROVE / 空）：拒绝")
    void badDecision() {
        assertNotNull(ReleaseDecisionStore.validate("content", "content:1", "APPROVE", null, null, 1, "GREEN"));
        assertNotNull(ReleaseDecisionStore.validate("content", "content:1", null, null, null, 1, "GREEN"));
    }

    @Test
    @DisplayName("发货勾选传 null：按缺项拒绝，不抛 NPE")
    void shipmentNullFields() {
        String msg = ReleaseDecisionStore.validate("shipment", "shipment:1", "RELEASE",
                null, null, 80, "RED");
        assertNotNull(msg);
    }

    @Test
    @DisplayName("四项常量不可被外部改写")
    void requiredFieldsImmutable() {
        boolean threw = false;
        try {
            ReleaseDecisionStore.SHIPMENT_REQUIRED.add("随便加一项");
        } catch (UnsupportedOperationException e) {
            threw = true;
        }
        assertEquals(true, threw, "SHIPMENT_REQUIRED 必须不可变，否则校验基准会被运行时改掉");
        assertEquals(4, ReleaseDecisionStore.SHIPMENT_REQUIRED.size());
    }

    @Test
    @DisplayName("三条产线集合固定为 content/shipment/video")
    void kindsFixed() {
        assertEquals(3, ReleaseDecisionStore.KINDS.size());
        assertTrue(ReleaseDecisionStore.KINDS.contains("content"));
        assertTrue(ReleaseDecisionStore.KINDS.contains("shipment"));
        assertTrue(ReleaseDecisionStore.KINDS.contains("video"));
    }
}

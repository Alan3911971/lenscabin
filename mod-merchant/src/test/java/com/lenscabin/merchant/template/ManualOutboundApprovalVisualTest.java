package com.lenscabin.merchant.template;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 手动出库单审批入口契约锁（2027-01-01，LC-MANUAL-OUTBOUND-APPROVAL-0101，规矩 294）。
 *
 * <p>锁住 PC 出库管理页的审核出库/驳回按钮、控制器审批端点、以及自动出库对
 * 同号异表 ID 冲突的防护，防止回归成「PENDING 死单」或误扣别的单据明细。</p>
 */
class ManualOutboundApprovalVisualTest {

    private String read(String rel) throws Exception {
        // 与 StoreAppInboundV2VisualTest 同口径：兼容单模块与 reactor 两种 surefire 工作目录
        String repoRel = "mod-merchant/src/main/" + rel;
        Path cur = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        for (int i = 0; i < 6 && cur != null; i++) {
            Path p = cur.resolve(repoRel);
            if (Files.isRegularFile(p)) return Files.readString(p, java.nio.charset.StandardCharsets.UTF_8);
            cur = cur.getParent();
        }
        fail("找不到仓库文件: " + repoRel);
        return "";
    }

    @Test
    void outboundListHasApproveAndRejectActionsForPendingOnly() throws Exception {
        String html = read("resources/templates/merchant/outbounds.html");
        assertTrue(html.contains("审核出库"), "出库列表须有审核出库按钮");
        assertTrue(html.contains("驳回"), "出库列表须有驳回按钮");
        assertTrue(html.contains("r['canApprove']"), "审核出库须仅对 PENDING 单据显示");
        assertTrue(html.contains("/approve'"), "审核出库表单须指向审批端点");
        assertTrue(html.contains("/reject'"), "驳回表单须指向驳回端点");
        assertTrue(html.contains("r['canApprove'] == true or r['canReject'] == true"),
                "只读占位须排除可审批单据");
    }

    @Test
    void controllerExposesApprovalAndRejectEndpointsWithStoreScope() throws Exception {
        String ctrl = read("java/com/lenscabin/merchant/controller/MerchantOutboundController.java");
        assertTrue(ctrl.contains("@PostMapping(\"/{id}/approve\")"), "缺少审批端点");
        assertTrue(ctrl.contains("@PostMapping(\"/{id}/reject\")"), "缺少驳回端点");
        assertTrue(ctrl.contains("approvalService.approve(id, operator)"), "审批端点未走审批服务");
        assertTrue(ctrl.contains("if (!canAccess(o))"), "审批端点缺少门店范围校验");
        assertTrue(ctrl.contains("r.put(\"canApprove\", \"PENDING\".equals(o.getStatus()))"),
                "列表行须按 PENDING 决定可审批");
    }

    @Test
    void autoOutboundGuardsSameNumericIdAcrossTwoTables() throws Exception {
        String svc = read("java/com/lenscabin/merchant/service/AutoOutboundService.java");
        assertTrue(svc.contains("siteOrderRepo.findById(o.getId())"),
                "自动出库须检查同数字 ID 是否被另一张 lc_order 占用");
        assertTrue(svc.contains("跳过同号异表ID冲突"), "须保留冲突跳过日志");
    }
}

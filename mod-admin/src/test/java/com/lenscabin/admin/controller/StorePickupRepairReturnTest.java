package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.SessionUser;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreRepairOrder;
import com.lenscabin.common.entity.StoreReturnOrder;
import com.lenscabin.common.repository.PickupReceiptRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreRepairOrderRepository;
import com.lenscabin.common.repository.StoreReturnOrderRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * PH1-20 取镜增强 + 售后维修 + 退换货 测试
 * 覆盖: 签收幂等 / 维修状态机 / 退换金额校验 / 店长审核权限
 */
@SpringBootTest
// TenantFilter 与被测业务无关，addFilters=false 让请求直达 Controller（同模块 AgentControllerTest 修法）；
// AdminAuthInterceptor 不受影响，角色白名单仍生效。
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("dev")
class StorePickupRepairReturnTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SpectacleOrderRepository orderRepo;
    @Autowired
    private PickupReceiptRepository receiptRepo;
    @Autowired
    private StoreRepairOrderRepository repairRepo;
    @Autowired
    private StoreReturnOrderRepository returnRepo;

    private MockHttpSession managerSession() {
        SessionUser u = SessionUser.of(1L, "boss", "STORE_MANAGER", 1L, 1L);
        u.setRealName("店长");
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("session_user", u);
        return session;
    }

    private MockHttpSession staffSession() {
        // AdminAuthInterceptor.STORE_STAFF_ROLES 白名单用库里真实取值 STORE_STAFF；
        // 原夹具写 "STAFF" 不在白名单（注释明确 STAFF/OPTICIAN 维持拒绝），会被 403。
        // 审核权限在 Controller 层另判断（仅 STORE_MANAGER/SAAS_ADMIN），店员无权审核仍成立。
        SessionUser u = SessionUser.of(2L, "staff", "STORE_STAFF", 1L, 1L);
        u.setRealName("店员");
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("session_user", u);
        return session;
    }

    /** 造一个本店 ARRIVED 配镜单 */
    private SpectacleOrder newArrivedOrder() {
        SpectacleOrder o = new SpectacleOrder();
        o.setOrderNo("SO-T-" + System.currentTimeMillis());
        o.setStoreId(1L);
        o.setConsumerName("张三");
        o.setConsumerPhone("13800000001");
        o.setStatus("ARRIVED");
        o.setArrivedAt(LocalDateTime.now());
        o.setTotalAmount(new BigDecimal("899"));
        o.setActualPayAmount(new BigDecimal("899"));
        return orderRepo.save(o);
    }

    // ─────────────────── 取镜增强: 电子签收 ───────────────────

    @Test
    void pickupApi_list_shouldReturnOrdersWithReceiptFlag() throws Exception {
        SpectacleOrder o = newArrivedOrder();
        mockMvc.perform(get("/admin/store/pickup/api/list").session(managerSession()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$[?(@.orderNo == '" + o.getOrderNo() + "')]").isNotEmpty())
                // list() 的 receipt 字段是布尔值 existsByOrderId，不是数组；原断言 receipt[0] 过时。
                .andExpect(jsonPath("$[?(@.orderNo == '" + o.getOrderNo() + "')].receipt").value(false));
    }

    @Test
    void pickupApi_generateCode_shouldReturnPickupCode() throws Exception {
        SpectacleOrder o = newArrivedOrder();
        mockMvc.perform(post("/admin/store/pickup/api/generate-code/" + o.getId()).session(managerSession()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.pickupCode").isString());
    }

    @Test
    void pickupApi_receipt_shouldSetOrderPickedUp_andBeIdempotent() throws Exception {
        SpectacleOrder o = newArrivedOrder();
        String body = "{\"orderId\":" + o.getId()
                + ",\"signerName\":\"张三\",\"signerRelation\":\"SELF\""
                + ",\"signatureImg\":\"/uploads/sign/sign_test.png\""
                + ",\"prescriptionCheck\":1,\"checkNotes\":\"佩戴舒适\"}";
        mockMvc.perform(post("/admin/store/pickup/api/receipt").session(managerSession())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        // 订单 → PICKED_UP
        SpectacleOrder updated = orderRepo.findById(o.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo("PICKED_UP");
        assertThat(updated.getPickedUpBy()).isEqualTo("张三");
        assertThat(updated.getPickupMethod()).isEqualTo("RECEIPT");

        // 幂等: 重复提交不产生新单据, 返回已有
        mockMvc.perform(post("/admin/store/pickup/api/receipt").session(managerSession())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("该订单已签收"));
        assertThat(receiptRepo.findByOrderId(o.getId())).isPresent();
    }

    @Test
    void pickupApi_receipt_dailian_requiresIdCardLast4() throws Exception {
        SpectacleOrder o = newArrivedOrder();
        String body = "{\"orderId\":" + o.getId()
                + ",\"signerName\":\"李四\",\"signerRelation\":\"FAMILY\""
                + ",\"signatureImg\":\"/uploads/sign/sign_test.png\"}";
        mockMvc.perform(post("/admin/store/pickup/api/receipt").session(managerSession())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error").value("代取签收必须填写证件后4位"));
    }

    @Test
    void pickupApi_uploadSign_shouldSaveFileAndReturnPath() throws Exception {
        MockMultipartFile file = new MockMultipartFile("file", "sig.png", "image/png",
                "fake-png-bytes".getBytes(StandardCharsets.UTF_8));
        mockMvc.perform(multipart("/admin/store/pickup/api/upload-sign").file(file).session(managerSession()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.signatureImg").value(org.hamcrest.Matchers.startsWith("/uploads/sign/")));
    }

    @Test
    void pickupApi_overdue_shouldReturnOnlyArrivedOrders() throws Exception {
        SpectacleOrder o = newArrivedOrder();
        o.setArrivedAt(LocalDateTime.now().minusDays(10)); // 逾期
        orderRepo.save(o);
        mockMvc.perform(get("/admin/store/pickup/api/overdue").session(managerSession()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.orderNo == '" + o.getOrderNo() + "')]").exists());
    }

    // ─────────────────── 售后维修: 状态机 ───────────────────

    @Test
    void repair_create_shouldSetWarranty_andFreeTypeForcesZeroFee() throws Exception {
        // 无单维修 + ADJUST(免费)
        mockMvc.perform(post("/admin/store/repair/create").session(staffSession())
                        .param("repairType", "ADJUST")
                        .param("consumerName", "王五")
                        .param("consumerPhone", "13800000002")
                        .param("fee", "50"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/store/repair"));

        StoreRepairOrder r = repairRepo.findAll().stream().filter(x -> "王五".equals(x.getConsumerName())).findFirst().orElseThrow();
        assertThat(r.getFee()).isEqualByComparingTo(BigDecimal.ZERO); // 免费项强制0
        assertThat(r.getStatus()).isEqualTo("RECEIVED");

        // 关联单 + 保修期外
        SpectacleOrder old = newArrivedOrder();
        old.setCreatedAt(LocalDateTime.now().minusMonths(13));
        orderRepo.save(old);
        mockMvc.perform(post("/admin/store/repair/create").session(staffSession())
                        .param("repairType", "LENS_REPLACE")
                        .param("consumerName", "赵六")
                        .param("consumerPhone", "13800000003")
                        .param("orderId", String.valueOf(old.getId()))
                        .param("fee", "120"))
                .andExpect(status().is3xxRedirection());
        StoreRepairOrder r2 = repairRepo.findAll().stream().filter(x -> "赵六".equals(x.getConsumerName())).findFirst().orElseThrow();
        assertThat(r2.getWarranty()).isZero();
        assertThat(r2.getFee()).isEqualByComparingTo(new BigDecimal("120"));
    }

    @Test
    void repair_statusTransition_shouldEnforceStateMachine() throws Exception {
        SpectacleOrder o = newArrivedOrder();
        mockMvc.perform(post("/admin/store/repair/create").session(staffSession())
                        .param("repairType", "SCREW")
                        .param("consumerName", "钱七")
                        .param("consumerPhone", "13800000004")
                        .param("orderId", String.valueOf(o.getId())))
                .andExpect(status().is3xxRedirection());
        StoreRepairOrder r = repairRepo.findAll().stream().filter(x -> "钱七".equals(x.getConsumerName())).findFirst().orElseThrow();
        assertThat(r.getWarranty()).isEqualTo(1); // 12个月内 → 保修

        // 非法跳转: RECEIVED → PICKED 应被拒
        mockMvc.perform(post("/admin/store/repair/status/" + r.getId()).session(staffSession())
                        .param("toStatus", "PICKED"))
                .andExpect(status().is3xxRedirection());
        assertThat(repairRepo.findById(r.getId()).orElseThrow().getStatus()).isEqualTo("RECEIVED");

        // 合法: RECEIVED → IN_REPAIR → DONE → PICKED
        mockMvc.perform(post("/admin/store/repair/status/" + r.getId()).session(staffSession()).param("toStatus", "IN_REPAIR"))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(post("/admin/store/repair/status/" + r.getId()).session(staffSession()).param("toStatus", "DONE"))
                .andExpect(status().is3xxRedirection());
        assertThat(repairRepo.findById(r.getId()).orElseThrow().getFinishedAt()).isNotNull();
        mockMvc.perform(post("/admin/store/repair/pickup/" + r.getId()).session(staffSession()).param("pickedBy", "钱七"))
                .andExpect(status().is3xxRedirection());
        assertThat(repairRepo.findById(r.getId()).orElseThrow().getStatus()).isEqualTo("PICKED");
    }

    // ─────────────────── 退换货: 金额校验 + 店长审核 ───────────────────

    @Test
    void return_create_shouldRejectNonPickupOrder() throws Exception {
        SpectacleOrder o = newArrivedOrder();
        o.setStatus("PAID"); // 未取镜不可退
        orderRepo.save(o);
        mockMvc.perform(post("/admin/store/return/create").session(staffSession())
                        .param("orderId", String.valueOf(o.getId()))
                        .param("returnType", "REFUND")
                        .param("reason", "QUALITY")
                        .param("refundAmount", "899"))
                .andExpect(status().is3xxRedirection());
        assertThat(returnRepo.findByStoreIdAndOrderIdOrderByCreatedAtDesc(1L, o.getId())).isEmpty();
    }

    @Test
    void return_fullFlow_managerAuditAndCashRefund() throws Exception {
        SpectacleOrder o = newArrivedOrder();
        o.setStatus("PICKED_UP");
        o.setActualPayAmount(new BigDecimal("899"));
        orderRepo.save(o);

        // 店员申请
        mockMvc.perform(post("/admin/store/return/create").session(staffSession())
                        .param("orderId", String.valueOf(o.getId()))
                        .param("returnType", "RETURN")
                        .param("reason", "QUALITY")
                        .param("refundAmount", "899")
                        .param("refundMethod", "CASH"))
                .andExpect(status().is3xxRedirection());
        StoreReturnOrder r = returnRepo.findByStoreIdAndOrderIdOrderByCreatedAtDesc(1L, o.getId()).get(0);
        assertThat(r.getStatus()).isEqualTo("PENDING");

        // 店员无权审核
        mockMvc.perform(post("/admin/store/return/audit/" + r.getId()).session(staffSession())
                        .param("action", "approve"))
                .andExpect(status().is3xxRedirection());
        assertThat(returnRepo.findById(r.getId()).orElseThrow().getStatus()).isEqualTo("PENDING");

        // 店长审核通过
        mockMvc.perform(post("/admin/store/return/audit/" + r.getId()).session(managerSession())
                        .param("action", "approve"))
                .andExpect(status().is3xxRedirection());
        assertThat(returnRepo.findById(r.getId()).orElseThrow().getStatus()).isEqualTo("APPROVED");

        // 执行现金退款 → REFUNDED + 原单全额退 → REFUNDED
        mockMvc.perform(post("/admin/store/return/refund/" + r.getId()).session(managerSession()))
                .andExpect(status().is3xxRedirection());
        assertThat(returnRepo.findById(r.getId()).orElseThrow().getStatus()).isEqualTo("REFUNDED");
        assertThat(orderRepo.findById(o.getId()).orElseThrow().getStatus()).isEqualTo("REFUNDED");
    }

    @Test
    void return_create_shouldRejectOverLimitAmount() throws Exception {
        SpectacleOrder o = newArrivedOrder();
        o.setStatus("PICKED_UP");
        o.setActualPayAmount(new BigDecimal("899"));
        orderRepo.save(o);
        mockMvc.perform(post("/admin/store/return/create").session(staffSession())
                        .param("orderId", String.valueOf(o.getId()))
                        .param("returnType", "REFUND")
                        .param("reason", "QUALITY")
                        .param("refundAmount", "1000"))
                .andExpect(status().is3xxRedirection());
        assertThat(returnRepo.findByStoreIdAndOrderIdOrderByCreatedAtDesc(1L, o.getId())).isEmpty();
    }

    @Test
    void repair_detail_shouldReturnJson() throws Exception {
        mockMvc.perform(post("/admin/store/repair/create").session(staffSession())
                        .param("repairType", "CLEAN")
                        .param("consumerName", "孙八")
                        .param("consumerPhone", "13800000005"))
                .andExpect(status().is3xxRedirection());
        StoreRepairOrder r = repairRepo.findAll().stream().filter(x -> "孙八".equals(x.getConsumerName())).findFirst().orElseThrow();
        mockMvc.perform(get("/admin/store/repair/detail/" + r.getId()).session(staffSession()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.repair.repairNo").value(r.getRepairNo()));
    }
}

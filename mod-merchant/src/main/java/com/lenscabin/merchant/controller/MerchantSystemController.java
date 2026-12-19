package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Store;
import com.lenscabin.common.entity.TryonDevice;
import com.lenscabin.common.entity.SaasConfig;
import com.lenscabin.common.repository.SaasConfigRepository;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.entity.StoreRefund;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.repository.TryonDeviceRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.PaymentRecordRepository;
import com.lenscabin.common.repository.StoreRefundRepository;
import com.lenscabin.common.util.ListStats;
import java.math.BigDecimal;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 商家后台 — 系统设置模块
 * 包含: 设备管理(AI试戴机)、字典配置、收费管理、财务对账、Agent对话工作台
 */
@Controller
@RequestMapping("/merchant")
public class MerchantSystemController {

    private final TryonDeviceRepository deviceRepo;
    private final StoreRepository storeRepo;
    private final SpectacleOrderRepository orderRepo;
    private final PaymentRecordRepository paymentRepo;
    private final SaasConfigRepository saasConfigRepo;
    private final StoreRefundRepository refundRepo;

    public MerchantSystemController(TryonDeviceRepository deviceRepo,
                                   StoreRepository storeRepo,
                                   SpectacleOrderRepository orderRepo,
                                   PaymentRecordRepository paymentRepo,
                                   StoreRefundRepository refundRepo,
                                   SaasConfigRepository saasConfigRepo) {
        this.deviceRepo = deviceRepo;
        this.storeRepo = storeRepo;
        this.orderRepo = orderRepo;
        this.paymentRepo = paymentRepo;
        this.refundRepo = refundRepo;
        this.saasConfigRepo = saasConfigRepo;
    }

    // ===== 设备管理 (AI试戴机) =====

    @GetMapping("/devices")
    public String devices(Model model) {
        /* 2026-12-02 数据隔离：原来按 factoryId 取本商家所有门店，二级店主（866）能看到母店
           和另外两家试镜仓的设备。改为与订单同一套可见门店口径：非母店只返回自己店。 */
        Set<Long> storeIds = MerchantOrderController.visibleStoreIds(storeRepo);
        List<Store> stores = storeIds.isEmpty() ? List.of()
                : storeRepo.findAllById(storeIds).stream()
                        .sorted(Comparator.comparing(s -> s.getStoreName() == null ? "" : s.getStoreName()))
                        .collect(Collectors.toList());

        List<TryonDevice> devices = deviceRepo.findAll().stream()
                .filter(d -> d.getStoreId() != null && storeIds.contains(d.getStoreId()))
                .collect(Collectors.toList());

        Map<Long, String> storeNames = new HashMap<>();
        for (Store s : stores) {
            storeNames.put(s.getId(), s.getStoreName());
        }

        model.addAttribute("devices", devices);
        model.addAttribute("stores", stores);
        model.addAttribute("storeNames", storeNames);
        model.addAttribute("pageTitle", "设备管理");
        // 指标卡（2026-12-17 列表页标准块）：口径为全量设备，不受页面筛选影响
        long online = devices.stream().filter(d -> "ONLINE".equals(d.getStatus())).count();
        long offline = devices.stream().filter(d -> "OFFLINE".equals(d.getStatus())).count();
        long maintenance = devices.stream().filter(d -> "MAINTENANCE".equals(d.getStatus())).count();
        long error = devices.stream().filter(d -> "ERROR".equals(d.getStatus())).count();
        long totalTryon = devices.stream().mapToLong(d -> d.getTotalTryonCount()).sum();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("设备总数", devices.size()),
                ListStats.stat("在线", online, "ok"),
                ListStats.stat("离线", offline),
                ListStats.stat("维护中", maintenance, "warn"),
                ListStats.stat("故障", error, "danger"),
                ListStats.stat("累计试戴", totalTryon, "accent")
        ));
        return "devices";
    }

    @PostMapping("/devices/save")
    public String saveDevice(@RequestParam(required = false) Long id,
                             @RequestParam String deviceSn,
                             @RequestParam String deviceName,
                             @RequestParam Long storeId,
                             @RequestParam(required = false) String model2,
                             @RequestParam(required = false) String location,
                             @RequestParam(required = false) String status,
                             @RequestParam(required = false) String remark) {
        TryonDevice device;
        if (remark == null) remark = "";
        /* 2026-12-02 越权防护：目标门店必须在可见范围内，否则二级店主可以把设备挂到母店/别家店 */
        if (!MerchantOrderController.visibleStoreIds(storeRepo).contains(storeId)) {
            return "redirect:/merchant/devices";
        }
        if (id != null && id > 0) {
            device = deviceRepo.findById(id).orElse(new TryonDevice());
        } else {
            device = new TryonDevice();
        }
        device.setDeviceSn(deviceSn);
        device.setDeviceName(deviceName);
        device.setStoreId(storeId);
        if (model2 != null && !model2.isEmpty()) device.setModel(model2);
        if (location != null && !location.isEmpty()) device.setLocation(location);
        device.setRemark(remark);
        if (status != null && !status.isEmpty()) {
            device.setStatus(status);
        } else {
            device.setStatus("OFFLINE");
        }
        deviceRepo.save(device);
        return "redirect:/merchant/devices";
    }

    @PostMapping("/devices/delete")
    public String deleteDevice(@RequestParam Long id) {
        // 2026-12-02：只能删可见门店下的设备
        Set<Long> storeIds = MerchantOrderController.visibleStoreIds(storeRepo);
        deviceRepo.findById(id).filter(d -> d.getStoreId() != null && storeIds.contains(d.getStoreId()))
                .ifPresent(deviceRepo::delete);
        return "redirect:/merchant/devices";
    }

    // ===== 收费管理 =====

    @GetMapping("/charges")
    public String charges(@RequestParam(required = false) String status,
                          @RequestParam(required = false) String keyword,
                          Model model) {
        /* 2026-12-02 二级分店数据隔离：收费管理只看当前账号可见门店 */
        Set<Long> storeIds = MerchantOrderController.visibleStoreIds(storeRepo);
        List<Store> stores = storeRepo.findAllById(storeIds);

        // 查本商家所有订单ID
        List<SpectacleOrder> orders = orderRepo.findAll().stream()
                .filter(o -> o.getStoreId() != null && storeIds.contains(o.getStoreId()))
                .collect(Collectors.toList());
        Map<Long, SpectacleOrder> orderMap = new HashMap<>();
        Set<Long> orderIds = new HashSet<>();
        for (SpectacleOrder o : orders) {
            orderMap.put(o.getId(), o);
            orderIds.add(o.getId());
        }

        // 查支付记录
        List<PaymentRecord> payments = paymentRepo.findAll().stream()
                .filter(p -> orderIds.contains(p.getOrderId()))
                .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .collect(Collectors.toList());

        // 全量快照（筛选之前）：指标卡口径必须是全量，不能是筛选后的当前结果
        List<PaymentRecord> allPayments = payments;

        // 状态筛选
        if (status != null && !status.isEmpty()) {
            payments = payments.stream().filter(p -> status.equals(p.getStatus())).collect(Collectors.toList());
        }
        // 关键字搜索(订单号/交易号)
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            payments = payments.stream().filter(p ->
                (p.getOutTradeNo() != null && p.getOutTradeNo().toLowerCase().contains(kw)) ||
                (p.getTransactionId() != null && p.getTransactionId().toLowerCase().contains(kw)))
                .collect(Collectors.toList());
        }

        // 构建展示行: payment + order info
        List<Map<String, Object>> rows = new ArrayList<>();
        BigDecimal totalPaid = BigDecimal.ZERO;
        for (PaymentRecord p : payments) {
            Map<String, Object> row = new HashMap<>();
            row.put("payment", p);
            SpectacleOrder order = orderMap.get(p.getOrderId());
            row.put("orderNo", order != null ? order.getOrderNo() : ("#" + p.getOrderId()));
            row.put("consumerName", order != null ? order.getConsumerName() : "-");
            row.put("consumerPhone", order != null ? order.getConsumerPhone() : "-");
            row.put("storeId", order != null ? order.getStoreId() : null);
            if ("PAID".equals(p.getStatus()) && p.getAmount() != null) {
                totalPaid = totalPaid.add(p.getAmount());
            }
            rows.add(row);
        }

        model.addAttribute("chargeRows", rows);
        model.addAttribute("totalPaid", totalPaid);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("pageTitle", "收费管理");
        // 指标卡（2026-12-17 列表页标准块）：口径为全量收款记录（allPayments），不受筛选影响
        BigDecimal allPaidAmount = BigDecimal.ZERO;
        long paidCount = 0;
        long createdCount = 0;
        long refundedCount = 0;
        for (PaymentRecord p : allPayments) {
            if ("PAID".equals(p.getStatus())) {
                paidCount++;
                if (p.getAmount() != null) allPaidAmount = allPaidAmount.add(p.getAmount());
            } else if ("CREATED".equals(p.getStatus())) {
                createdCount++;
            } else if ("REFUNDED".equals(p.getStatus())) {
                refundedCount++;
            }
        }
        long pendingRefund = refundRepo.findAll().stream()
                .filter(r -> r.getStoreId() != null && storeIds.contains(r.getStoreId()))
                .filter(r -> "SUBMITTED".equals(r.getStatus()))
                .count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("收款笔数", allPayments.size()),
                ListStats.stat("已收款总额", "¥" + allPaidAmount.setScale(2, java.math.RoundingMode.HALF_UP), "accent"),
                ListStats.stat("已支付笔数", paidCount, "ok"),
                ListStats.stat("待支付笔数", createdCount, "warn"),
                ListStats.stat("已退款笔数", refundedCount, "danger"),
                ListStats.stat("待处理退款", pendingRefund, "warn")
        ));
        return "charges";
    }

    // ===== 财务对账 =====

    @GetMapping("/reconciliation")
    public String reconciliation(Model model) {
        /* 2026-12-02 二级分店数据隔离：财务对账只看当前账号可见门店 */
        Set<Long> storeIds = MerchantOrderController.visibleStoreIds(storeRepo);
        List<Store> stores = storeRepo.findAllById(storeIds);
        Set<Long> orderIds = orderRepo.findAll().stream()
                .filter(o -> o.getStoreId() != null && storeIds.contains(o.getStoreId()))
                .map(SpectacleOrder::getId).collect(Collectors.toSet());

        // 收款统计
        List<PaymentRecord> payments = paymentRepo.findAll().stream()
                .filter(p -> orderIds.contains(p.getOrderId())).collect(Collectors.toList());
        long paidCount = payments.stream().filter(p -> "PAID".equals(p.getStatus())).count();
        BigDecimal paidTotal = payments.stream()
                .filter(p -> "PAID".equals(p.getStatus()))
                .map(PaymentRecord::getAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long refundCount = payments.stream().filter(p -> "REFUNDED".equals(p.getStatus())).count();

        // 退款统计
        List<StoreRefund> refunds = refundRepo.findAll().stream()
                .filter(r -> r.getStoreId() != null && storeIds.contains(r.getStoreId()))
                .collect(Collectors.toList());
        BigDecimal refundTotal = refunds.stream()
                .map(StoreRefund::getRefundAmount)
                .filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        model.addAttribute("paidCount", paidCount);
        model.addAttribute("paidTotal", paidTotal);
        model.addAttribute("refundCount", refundCount);
        model.addAttribute("refundTotal", refundTotal);
        model.addAttribute("netTotal", paidTotal.subtract(refundTotal));
        model.addAttribute("stores", stores);
        model.addAttribute("pageTitle", "财务对账");
        return "reconciliation";
    }

    // ===== Agent对话工作台 =====

    @GetMapping("/agent-workbench")
    public String agentWorkbench(@RequestParam(required = false) Long memberId,
                                @RequestParam(required = false) Long tryonSessionId,
                                Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<Store> stores = factoryId != null
                ? storeRepo.findByFactoryIdOrderByStoreNameAsc(factoryId)
                : List.of();
        model.addAttribute("stores", stores);
        model.addAttribute("memberId", memberId);
        model.addAttribute("tryonSessionId", tryonSessionId);
        model.addAttribute("pageTitle", "Agent对话工作台");
        return "agent-workbench";
    }

    // ===== 字典配置 =====

    @GetMapping("/dict-config")
    public String dictConfig(Model model) {
        List<SaasConfig> configs = saasConfigRepo.findAll();
        Map<String, String> configMap = new HashMap<>();
        for (SaasConfig c : configs) {
            configMap.put(c.getConfigKey(), c.getConfigValue());
        }
        model.addAttribute("configMap", configMap);
        model.addAttribute("pageTitle", "字典配置");
        return "dict-config";
    }

    @GetMapping("/dict-config/list")
    @ResponseBody
    public Map<String, Object> dictConfigList() {
        Map<String, Object> result = new HashMap<>();
        List<Map<String, Object>> list = new ArrayList<>();
        for (SaasConfig c : saasConfigRepo.findAll()) {
            Map<String, Object> m = new HashMap<>();
            m.put("id", c.getId());
            m.put("configKey", c.getConfigKey());
            m.put("configValue", c.getConfigValue());
            m.put("description", c.getDescription());
            m.put("updatedAt", c.getUpdatedAt() != null ? c.getUpdatedAt().toString() : "");
            list.add(m);
        }
        result.put("success", true);
        result.put("data", list);
        result.put("total", list.size());
        return result;
    }

    @PostMapping("/dict-config/save")
    @ResponseBody
    public Map<String, Object> dictConfigSave(@RequestParam String configKey,
                                              @RequestParam String configValue,
                                              @RequestParam(required = false) String description) {
        Map<String, Object> result = new HashMap<>();
        SaasConfig config = saasConfigRepo.findByConfigKey(configKey).orElse(new SaasConfig());
        config.setConfigKey(configKey);
        config.setConfigValue(configValue);
        if (description != null) config.setDescription(description);
        saasConfigRepo.save(config);
        result.put("success", true);
        result.put("message", "保存成功");
        return result;
    }

    // ===== 收费管理 API: 押金/多次收款/部分退款 =====

    /**
     * 创建收款记录(支持押金/多次收款)
     * POST /merchant/charges/collect
     */
    @org.springframework.web.bind.annotation.PostMapping("/charges/collect")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> collectPayment(
            @org.springframework.web.bind.annotation.RequestParam Long orderId,
            @org.springframework.web.bind.annotation.RequestParam java.math.BigDecimal amount,
            @org.springframework.web.bind.annotation.RequestParam String platform,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String description,
            @org.springframework.web.bind.annotation.RequestParam(required = false, defaultValue = "false") boolean isDeposit,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String ticketNo) {
        Map<String, Object> result = new HashMap<>();
        SpectacleOrder order = orderRepo.findById(orderId).orElse(null);
        if (order == null) {
            result.put("success", false);
            result.put("error", "订单不存在");
            return result;
        }
        PaymentRecord record = new PaymentRecord();
        record.setSiteId(order.getStoreId());
        record.setOrderId(orderId);
        record.setOutTradeNo("PAY-" + System.currentTimeMillis());
        record.setPlatform(platform);
        record.setAmount(amount);
        record.setDescription(isDeposit ? "押金" : (description != null ? description : "收款"));
        record.setStatus("PAID");
        record.setPaidAt(java.time.LocalDateTime.now());
        paymentRepo.save(record);
        result.put("success", true);
        result.put("paymentId", record.getId());
        result.put("outTradeNo", record.getOutTradeNo());
        result.put("message", isDeposit ? "押金已收取" : "收款成功");
        return result;
    }

    /**
     * 部分退款
     * POST /merchant/charges/refund
     */
    @org.springframework.web.bind.annotation.PostMapping("/charges/refund")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> refundPayment(
            @org.springframework.web.bind.annotation.RequestParam Long orderId,
            @org.springframework.web.bind.annotation.RequestParam java.math.BigDecimal refundAmount,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String reason,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String ticketNo) {
        Map<String, Object> result = new HashMap<>();
        SpectacleOrder order = orderRepo.findById(orderId).orElse(null);
        if (order == null) {
            result.put("success", false);
            result.put("error", "订单不存在");
            return result;
        }
        // 创建退款记录
        StoreRefund refund = new StoreRefund();
        refund.setStoreId(order.getStoreId());
        refund.setOrderId(orderId);
        refund.setCustomerName(order.getConsumerName());
        refund.setCustomerPhone(order.getConsumerPhone());
        refund.setRefundType("RETURN");
        refund.setReason(reason != null ? reason : "部分退款");
        refund.setRefundAmount(refundAmount);
        refund.setStatus("APPROVED");
        refund.setHandledBy(MerchantSessionUtils.currentUsername());
        refundRepo.save(refund);
        // 更新支付记录状态：优先匹配金额相等的PAID记录，其次匹配金额>=退款额的记录
        List<PaymentRecord> payments = paymentRepo.findByOrderIdOrderByCreatedAtDesc(orderId);
        PaymentRecord toRefund = null;
        for (PaymentRecord p : payments) {
            if (!"PAID".equals(p.getStatus()) || p.getAmount() == null) continue;
            if (p.getAmount().compareTo(refundAmount) == 0) { toRefund = p; break; }
            if (toRefund == null && p.getAmount().compareTo(refundAmount) >= 0) toRefund = p;
        }
        if (toRefund != null) {
            toRefund.setStatus("REFUNDED");
            paymentRepo.save(toRefund);
        }
        result.put("success", true);
        result.put("refundId", refund.getId());
        result.put("message", "退款已处理: ¥" + refundAmount);
        return result;
    }

    /**
     * 查询订单收款明细
     * GET /merchant/charges/order-payments
     */
    @org.springframework.web.bind.annotation.GetMapping("/charges/order-payments")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> orderPayments(@org.springframework.web.bind.annotation.RequestParam Long orderId) {
        Map<String, Object> result = new HashMap<>();
        // 2026-12-02：按 orderId 直接查询也必须校验归属，否则二级店主可拿别店订单号查收款/退款明细
        SpectacleOrder target = orderRepo.findById(orderId).orElse(null);
        if (target == null || target.getStoreId() == null
                || !MerchantOrderController.visibleStoreIds(storeRepo).contains(target.getStoreId())) {
            result.put("success", false);
            result.put("message", "无权查看该订单");
            return result;
        }
        List<PaymentRecord> payments = paymentRepo.findByOrderIdOrderByCreatedAtDesc(orderId);
        java.math.BigDecimal totalPaid = java.math.BigDecimal.ZERO;
        for (PaymentRecord p : payments) {
            if ("PAID".equals(p.getStatus()) && p.getAmount() != null) {
                totalPaid = totalPaid.add(p.getAmount());
            }
        }
        List<StoreRefund> refunds = refundRepo.findAll().stream()
                .filter(r -> orderId.equals(r.getOrderId()))
                .collect(java.util.stream.Collectors.toList());
        java.math.BigDecimal totalRefund = refunds.stream()
                .map(StoreRefund::getRefundAmount)
                .filter(java.util.Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        result.put("payments", payments);
        result.put("refunds", refunds);
        result.put("totalPaid", totalPaid);
        result.put("totalRefund", totalRefund);
        result.put("netPaid", totalPaid.subtract(totalRefund));
        return result;
    }

    // ===== Agent工作台 API =====

    /**
     * 创建订单草稿(Agent生成, 需人工确认)
     * POST /merchant/agent-workbench/draft
     * Body: memberId, tryonSessionId, frameName, framePrice, lensName, lensPrice
     * Returns: draftId (内存临时存储, 不写DB)
     */
    @org.springframework.web.bind.annotation.PostMapping("/agent-workbench/draft")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> createDraft(
            @org.springframework.web.bind.annotation.RequestParam(required = false) Long memberId,
            @org.springframework.web.bind.annotation.RequestParam(required = false) Long tryonSessionId,
            @org.springframework.web.bind.annotation.RequestParam String frameName,
            @org.springframework.web.bind.annotation.RequestParam java.math.BigDecimal framePrice,
            @org.springframework.web.bind.annotation.RequestParam(required = false) String lensName,
            @org.springframework.web.bind.annotation.RequestParam(required = false) java.math.BigDecimal lensPrice) {
        Map<String, Object> result = new HashMap<>();
        String draftId = "DRAFT-" + System.currentTimeMillis();
        Map<String, Object> draft = new HashMap<>();
        draft.put("draftId", draftId);
        draft.put("memberId", memberId);
        draft.put("tryonSessionId", tryonSessionId);
        draft.put("frameName", frameName);
        draft.put("framePrice", framePrice);
        java.math.BigDecimal effectiveLensPrice = lensPrice != null ? lensPrice : java.math.BigDecimal.ZERO;
        draft.put("lensName", lensName != null ? lensName : "");
        draft.put("lensPrice", effectiveLensPrice);
        draft.put("totalAmount", framePrice.add(effectiveLensPrice));
        draft.put("orderSource", "AGENT");
        draft.put("status", "DRAFT");
        draft.put("staffId", MerchantSessionUtils.currentUserId());
        draft.put("staffName", MerchantSessionUtils.currentUsername());
        draft.put("createdAt", java.time.LocalDateTime.now().toString());
        // 存入内存(生产环境应改用Redis, 这里用静态Map演示)
        AGENT_DRAFTS.put(draftId, draft);
        result.put("success", true);
        result.put("draft", draft);
        return result;
    }

    /**
     * 确认草稿 -> 生成正式订单
     * POST /merchant/agent-workbench/confirm
     * Body: draftId
     */
    @org.springframework.web.bind.annotation.PostMapping("/agent-workbench/confirm")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> confirmDraft(@org.springframework.web.bind.annotation.RequestParam String draftId) {
        Map<String, Object> result = new HashMap<>();
        Map<String, Object> draft = AGENT_DRAFTS.get(draftId);
        if (draft == null) {
            result.put("success", false);
            result.put("error", "草稿不存在或已过期");
            return result;
        }
        // 创建正式订单
        SpectacleOrder order = new SpectacleOrder();
        Long storeId = MerchantSessionUtils.currentStoreId();
        order.setStoreId(storeId);
        order.setOrderNo("AGENT-" + System.currentTimeMillis());
        order.setOrderSource("AGENT");
        order.setChannelType("STORE");
        order.setFrameName((String) draft.get("frameName"));
        order.setFramePrice((java.math.BigDecimal) draft.get("framePrice"));
        order.setLensName((String) draft.get("lensName"));
        order.setLensPrice((java.math.BigDecimal) draft.get("lensPrice"));
        order.setTotalAmount((java.math.BigDecimal) draft.get("totalAmount"));
        order.setStatus("PAID");
        order.setStaffId((Long) draft.get("staffId"));
        order.setStaffName((String) draft.get("staffName"));
        if (draft.get("tryonSessionId") != null) {
            order.setTryonRecordId((Long) draft.get("tryonSessionId"));
        }
        if (draft.get("memberId") != null) {
            order.setMemberId((Long) draft.get("memberId"));
        }
        orderRepo.save(order);
        AGENT_DRAFTS.remove(draftId);
        result.put("success", true);
        result.put("orderNo", order.getOrderNo());
        result.put("orderId", order.getId());
        result.put("message", "订单已生成，来源: Agent语音对话开单");
        return result;
    }

    /** Agent草稿内存存储(演示用, 生产环境应改用Redis) */
    private static final java.util.concurrent.ConcurrentHashMap<String, Map<String, Object>> AGENT_DRAFTS = new java.util.concurrent.ConcurrentHashMap<>();
}

package com.lenscabin.merchant.service;

import com.lenscabin.ai.core.AgentRequest;
import com.lenscabin.ai.core.AgentResponse;
import com.lenscabin.ai.core.AgentRouter;
import com.lenscabin.ai.core.ChatMessage;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.repository.StoreStaffWxBindingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 微信公众号消息 → Agent 处理
 * <p>
 * 员工个人微信关注门店公众号后，直接在微信里发消息：
 * - 发「绑定 手机号」绑定员工账号
 * - 发订单信息（镜架/镜片/实收金额）→ ORDER_ASSIST Agent 整理
 * - 信息齐全后自动创建订单并推送微信收款码
 * </p>
 */
@Service
public class MerchantWxMessageService {
    private static final Logger log = LoggerFactory.getLogger(MerchantWxMessageService.class);

    private final MerchantWxMpService wxMpService;
    private final MerchantWechatPayService wechatPayService;
    private final StoreStaffWxBindingRepository bindingRepo;
    private final StoreStaffRepository staffRepo;
    private final SpectacleOrderRepository orderRepo;
    private final AgentRouter agentRouter;
    private final RestTemplate rest = new RestTemplate();

    /** openid -> 会话历史（内存，重启清空） */
    private final ConcurrentHashMap<String, List<ChatMessage>> sessions = new ConcurrentHashMap<>();

    public MerchantWxMessageService(MerchantWxMpService wxMpService,
                                    MerchantWechatPayService wechatPayService,
                                    StoreStaffWxBindingRepository bindingRepo,
                                    StoreStaffRepository staffRepo,
                                    SpectacleOrderRepository orderRepo,
                                    AgentRouter agentRouter) {
        this.wxMpService = wxMpService;
        this.wechatPayService = wechatPayService;
        this.bindingRepo = bindingRepo;
        this.staffRepo = staffRepo;
        this.orderRepo = orderRepo;
        this.agentRouter = agentRouter;
    }

    /**
     * 处理用户文本消息（公众号回调线程调用）
     */
    public void handleText(Long storeId, String openid, String content) {
        content = content == null ? "" : content.trim();

        // 1. 绑定/解绑指令
        if (content.startsWith("绑定") || content.startsWith("解绑") || content.startsWith("取消绑定")) {
            handleBindCommand(storeId, openid, content);
            return;
        }

        // 2. 未绑定用户 → 提示绑定方式
        StoreStaffWxBinding binding = bindingRepo.findByOpenidAndWxAppidAndStatus(openid,
                wxMpService.requireConfig(storeId).getMpAppId(), "ACTIVE").orElse(null);
        if (binding == null) {
            wxMpService.sendText(storeId, openid,
                    "您好，您尚未绑定员工账号。\n请在微信里发送「绑定 手机号」（手机号为后台员工账号登记的手机号）完成绑定后，即可使用 AI 下单助手。");
            return;
        }

        // 3. 调 Agent 处理
        AgentRequest req = new AgentRequest();
        req.setAgentType("ORDER_ASSIST");
        req.setUserInput(content);
        req.setStoreId(binding.getStoreId());
        req.setUserId(binding.getStaffId());
        req.setUsername(loadStaffName(binding.getStaffId()));
        req.setUserRole("STAFF");
        req.setSource("WECHAT_MP");
        req.setSessionId("wx_" + openid);
        List<ChatMessage> history = sessions.computeIfAbsent(openid, k -> new ArrayList<>());
        req.setHistory(new ArrayList<>(history));

        AgentResponse resp = agentRouter.route(req);

        // 记录会话历史（最多保留最近 12 条）
        history.add(new ChatMessage("user", content));
        if (resp.getMessage() != null) history.add(new ChatMessage("assistant", resp.getMessage()));
        while (history.size() > 12) history.remove(0);

        // 4. 回复文本
        String reply = resp.isSuccess() && resp.getMessage() != null ? resp.getMessage()
                : (resp.getErrorMessage() != null ? "处理失败：" + resp.getErrorMessage() : "处理失败，请重试");
        wxMpService.sendText(storeId, openid, reply);

        // 5. 信息齐全自动下单 + 推送付款码
        if (resp.isSuccess() && resp.getDraftData() != null
                && isOrderComplete(resp.getDraftData())) {
            try {
                autoCreateOrderAndPushQr(storeId, openid, resp.getDraftData());
            } catch (Exception e) {
                log.error("微信自动开单失败", e);
                wxMpService.sendText(storeId, openid, "下单失败：" + e.getMessage());
            }
        }
    }

    /** 绑定/解绑指令 */
    private void handleBindCommand(Long storeId, String openid, String content) {
        try {
            String mpAppId = wxMpService.requireConfig(storeId).getMpAppId();
            if (content.startsWith("解绑") || content.startsWith("取消绑定")) {
                StoreStaffWxBinding b = bindingRepo.findByOpenidAndWxAppidAndStatus(openid, mpAppId, "ACTIVE")
                        .orElse(null);
                if (b == null) {
                    wxMpService.sendText(storeId, openid, "您当前未绑定任何员工账号。");
                    return;
                }
                b.setStatus("UNBOUND");
                b.setUnbindAt(LocalDateTime.now());
                bindingRepo.save(b);
                wxMpService.sendText(storeId, openid, "已解除绑定，如需使用请重新绑定。");
                return;
            }
            // 绑定 手机号
            String phone = content.replace("绑定", "").replace(" ", "").trim();
            StoreStaff staff = staffRepo.findByPhone(phone).orElse(null);
            if (staff == null || !storeId.equals(staff.getStoreId())) {
                wxMpService.sendText(storeId, openid, "未找到手机号 " + phone + " 对应的本店员工，请核对后重试。");
                return;
            }
            // 已绑定其他账号 → 解绑旧的
            bindingRepo.findByOpenidAndWxAppidAndStatus(openid, mpAppId, "ACTIVE")
                    .ifPresent(b -> { b.setStatus("UNBOUND"); b.setUnbindAt(LocalDateTime.now()); bindingRepo.save(b); });
            StoreStaffWxBinding nb = new StoreStaffWxBinding();
            nb.setStoreId(staff.getStoreId());
            nb.setStaffId(staff.getId());
            nb.setOpenid(openid);
            nb.setWxAppid(mpAppId);
            nb.setStatus("ACTIVE");
            nb.setBindAt(LocalDateTime.now());
            bindingRepo.save(nb);
            wxMpService.sendText(storeId, openid,
                    "绑定成功：" + (staff.getRealName() != null ? staff.getRealName() : staff.getUsername())
                            + "。\n现在可以直接发送订单信息，例如：\n顾客张三，镜架暴龙B3001，镜片依视路1.56，实收680元，右眼近视300度，散光50，瞳距62");
        } catch (Exception e) {
            log.error("绑定指令处理异常", e);
            wxMpService.sendText(storeId, openid, "绑定处理失败：" + e.getMessage());
        }
    }

    private String loadStaffName(Long staffId) {
        return staffRepo.findById(staffId)
                .map(s -> s.getRealName() != null ? s.getRealName() : s.getUsername())
                .orElse("员工");
    }

    /** 判断 Agent 草稿是否已齐（不缺失关键字段） */
    private boolean isOrderComplete(Map<String, Object> draft) {
        if (draft.get("missingInfo") instanceof List) {
            List<?> missing = (List<?>) draft.get("missingInfo");
            if (!missing.isEmpty()) return false;
        }
        return has(draft, "frameName") && has(draft, "lensName")
                && draft.get("actualAmount") != null
                && new BigDecimal(draft.get("actualAmount").toString()).compareTo(BigDecimal.ZERO) > 0;
    }

    private boolean has(Map<String, Object> draft, String key) {
        Object v = draft.get(key);
        return v != null && !v.toString().trim().isEmpty();
    }

    /** 自动创建订单 + 微信付款码 + 推送二维码图片给员工 */
    private void autoCreateOrderAndPushQr(Long storeId, String openid, Map<String, Object> draft) throws Exception {
        String customerName = str(draft.get("customerName"));
        String customerPhone = str(draft.get("customerPhone"));
        String frameName = str(draft.get("frameName"));
        String lensName = str(draft.get("lensName"));
        String notes = str(draft.get("notes"));
        BigDecimal actualAmount = new BigDecimal(draft.get("actualAmount").toString());

        SpectacleOrder order = new SpectacleOrder();
        order.setOrderNo(genOrderNo());
        order.setStoreId(storeId);
        order.setConsumerName(customerName);
        order.setConsumerPhone(customerPhone);
        order.setFrameName(frameName);
        order.setLensName(lensName);
        order.setTotalAmount(actualAmount);
        order.setActualPayAmount(actualAmount);
        order.setStatus("UNPAID");
        order.setOrderSource("AI_GUIDE");
        order.setOrderType("SPECTACLE");
        order.setNotes(notes);
        order.setOrderDate(LocalDateTime.now());

        if (draft.get("prescription") instanceof Map) {
            @SuppressWarnings("unchecked")
            Map<String, Object> rx = (Map<String, Object>) draft.get("prescription");
            if (rx.get("leftSph") != null) order.setLeftSph(new BigDecimal(rx.get("leftSph").toString()));
            if (rx.get("leftCyl") != null) order.setLeftCyl(new BigDecimal(rx.get("leftCyl").toString()));
            if (rx.get("rightSph") != null) order.setRightSph(new BigDecimal(rx.get("rightSph").toString()));
            if (rx.get("rightCyl") != null) order.setRightCyl(new BigDecimal(rx.get("rightCyl").toString()));
            if (rx.get("pd") != null) order.setRightPd(new BigDecimal(rx.get("pd").toString()));
        }
        orderRepo.save(order);

        PaymentRecord record = wechatPayService.createNativePayment(storeId, order.getId(), "sj.lenscabin.com");
        String codeUrl = record.getCodeUrl();
        String orderNo = order.getOrderNo();
        log.info("微信自动开单: storeId={}, openid={}, orderNo={}", storeId, openid, orderNo);

        // 生成二维码图片并发送
        try {
            String qrImgUrl = "https://api.qrserver.com/v1/create-qr-code/?size=300x300&data="
                    + java.net.URLEncoder.encode(codeUrl, "UTF-8");
            ResponseEntity<byte[]> img = rest.getForEntity(qrImgUrl, byte[].class);
            if (img.getBody() != null) {
                wxMpService.sendImage(storeId, openid, img.getBody(), "pay_qr.jpg");
            }
        } catch (Exception e) {
            log.warn("二维码图片发送失败，退回文本", e);
            wxMpService.sendText(storeId, openid, "收款码链接：" + codeUrl);
        }

        wxMpService.sendText(storeId, openid,
                "已为您生成订单 " + orderNo + "，金额 " + actualAmount.toPlainString() + " 元。\n"
                        + "请将上方收款码展示给顾客扫码支付，支付成功后订单自动确认。");
    }

    private String str(Object o) {
        return o == null ? null : o.toString().trim();
    }

    private static final Random RAND = new Random();

    private String genOrderNo() {
        return "WX" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%04d", RAND.nextInt(10000));
    }
}

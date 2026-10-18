package com.lenscabin.merchant.controller;

import com.lenscabin.ai.entity.AiSalesAgentOrderDraft;
import com.lenscabin.ai.repository.AiSalesAgentOrderDraftRepository;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.merchant.service.GuideOrderPricingService;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;

import java.math.BigDecimal;
import java.util.*;

/**
 * 店员端 App · AI 开单接口（2026-10-18 新建，配合 chat.html）
 *
 * <p>设计稿 chat 页的合并卡要四件事，这里各给一个接口：
 * <ol>
 *   <li>{@code GET  /ai/drafts}     拉最近草稿，填合并卡</li>
 *   <li>{@code POST /ai/recognize}  传验光单照片 → 识别 → 落草稿</li>
 *   <li>{@code POST /ai/text}       传文字/语音转写 → 理解 → 落草稿</li>
 *   <li>{@code POST /ai/confirm}    确认草稿 → 生成正式订单（order_source=AGENT）</li>
 * </ol>
 *
 * <p>三条铁律（贯穿本类）：
 * <ul>
 *   <li><b>处方看不清就是 null</b>，绝不拿相邻数字推算 —— 前端据此显示「未提供」</li>
 *   <li><b>算价一律走 {@link GuideOrderPricingService}</b>，不在 Controller 里重写算法</li>
 *   <li><b>先全量校验、再统一赋值</b>：{@code @Transactional} 里 {@code return} 是正常提交，
 *       「先改实体再校验」会半落库</li>
 * </ul>
 *
 * <p>识别/理解走的是 mod-ai-agent 内部的 OrderAssistAgent。
 * 它不是独立服务（已打进 mod-merchant.jar），所以这里注入 Repository 直接读草稿表，
 * 识别动作则复用 {@code /merchant/api/ai/chat} 那条已存在的链路。
 */
@RestController
@RequestMapping("/merchant/api/app/ai")
public class MerchantAppAiController {

    private final AiSalesAgentOrderDraftRepository draftRepo;
    private final SpectacleOrderRepository orderRepo;
    private final GuideOrderPricingService pricing;
    private final ObjectMapper objectMapper;
    private final RestTemplate restTemplate;

    /** mod-ai-agent 内部 chat 接口的 base URL（与本服务同进程时走环回） */
    @Value("${app.ai.agent-base-url:http://127.0.0.1:8090}")
    private String agentBaseUrl;

    public MerchantAppAiController(AiSalesAgentOrderDraftRepository draftRepo,
                                   SpectacleOrderRepository orderRepo,
                                   GuideOrderPricingService pricing,
                                   ObjectMapper objectMapper) {
        this.draftRepo = draftRepo;
        this.orderRepo = orderRepo;
        this.pricing = pricing;
        this.objectMapper = objectMapper;
        this.restTemplate = new RestTemplate();
    }

    // ============================================================
    // 1) 最近草稿（填合并卡）
    // ============================================================
    @GetMapping("/drafts")
    @ResponseBody
    public Map<String, Object> drafts(@RequestParam(defaultValue = "5") int limit) {
        Map<String, Object> r = new HashMap<>();
        r.put("success", true);
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) { r.put("success", false); r.put("message", "登录态缺失门店"); return r; }
            List<AiSalesAgentOrderDraft> list =
                    draftRepo.findByStoreIdOrderByIdDesc(storeId);
            List<Map<String, Object>> out = new ArrayList<>();
            for (AiSalesAgentOrderDraft d : list) {
                if (out.size() >= limit) break;
                if (!"PENDING".equals(d.getDraftStatus())) continue;
                out.add(toDraftJson(d));
            }
            r.put("list", out);
            r.put("total", out.size());
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "读草稿失败：" + e.getMessage());
        }
        return r;
    }

    // ============================================================
    // 2) 照片识别
    // ============================================================
    @PostMapping("/recognize")
    @ResponseBody
    public Map<String, Object> recognize(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new HashMap<>();
        r.put("success", true);
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            Long staffId = MerchantAppContext.currentStaffId();
            if (storeId == null) { r.put("success", false); r.put("message", "登录态缺失门店"); return r; }

            String imageUrl = str(body.get("imageUrl"));
            String imageName = str(body.get("imageName"));
            if (imageUrl.isEmpty()) {
                r.put("success", false);
                r.put("message", "没有收到图片（imageUrl 为空）");
                return r;
            }

            // 复用 mod-ai-agent 已有的 chat 链路做识别（它内部会落草稿表）
            Map<String, Object> req = new HashMap<>();
            req.put("agentType", "ORDER_ASSIST");
            req.put("message", "识别这张验光单：" + (imageName.isEmpty() ? imageUrl : imageName));
            req.put("imageUrl", imageUrl);
            Map<String, Object> agentResp = callAgentChat(req);

            // 识别完回读最新草稿（Agent 会新建一条 PENDING）
            AiSalesAgentOrderDraft latest =
                    draftRepo.findByStoreIdOrderByIdDesc(storeId).stream()
                            .filter(d -> "PENDING".equals(d.getDraftStatus()))
                            .findFirst().orElse(null);

            if (latest != null) {
                r.put("draft", toDraftJson(latest));
                r.put("summary", "已识别，草稿 #" + latest.getId()
                        + (latest.getCustomerName() != null ? " · " + latest.getCustomerName() : ""));
            } else {
                // Agent 没落草稿（可能识别失败）——如实说，不编草稿
                r.put("draft", null);
                r.put("summary", str(agentResp.get("message")));
                if (agentResp.get("message") == null) {
                    r.put("success", false);
                    r.put("message", "识别完成但没生成草稿，请手动输入或重拍一张");
                }
            }
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "识别失败：" + e.getMessage());
        }
        return r;
    }

    // ============================================================
    // 3) 文字 / 语音转写
    // ============================================================
    @PostMapping("/text")
    @ResponseBody
    public Map<String, Object> text(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new HashMap<>();
        r.put("success", true);
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) { r.put("success", false); r.put("message", "登录态缺失门店"); return r; }
            String msg = str(body.get("text"));
            if (msg.trim().isEmpty()) {
                r.put("success", false);
                r.put("message", "内容为空");
                return r;
            }
            Map<String, Object> req = new HashMap<>();
            req.put("agentType", "ORDER_ASSIST");
            req.put("message", msg);
            Map<String, Object> agentResp = callAgentChat(req);

            AiSalesAgentOrderDraft latest =
                    draftRepo.findByStoreIdOrderByIdDesc(storeId).stream()
                            .filter(d -> "PENDING".equals(d.getDraftStatus()))
                            .findFirst().orElse(null);
            if (latest != null) {
                r.put("draft", toDraftJson(latest));
                r.put("summary", "草稿 #" + latest.getId() + " 已更新");
            } else {
                r.put("draft", null);
                r.put("summary", str(agentResp.get("message")));
            }
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "处理失败：" + e.getMessage());
        }
        return r;
    }

    // ============================================================
    // 4) 确认草稿 → 生成正式订单
    // ============================================================
    @PostMapping("/confirm")
    @ResponseBody
    public Map<String, Object> confirm(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new HashMap<>();
        r.put("success", true);
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            Long staffId = MerchantAppContext.currentStaffId();
            if (storeId == null) { r.put("success", false); r.put("message", "登录态缺失门店"); return r; }

            Long draftId = body.get("draftId") == null ? null
                    : Long.valueOf(String.valueOf(body.get("draftId")));
            if (draftId == null) { r.put("success", false); r.put("message", "draftId 为空"); return r; }

            AiSalesAgentOrderDraft d = draftRepo.findById(draftId).orElse(null);
            if (d == null) { r.put("success", false); r.put("message", "草稿不存在"); return r; }

            // ---- 第一步：全量校验，一个字段都不碰实体 ----
            List<String> miss = new ArrayList<>();
            if (d.getCustomerName() == null || d.getCustomerName().trim().isEmpty()) miss.add("姓名");
            if (d.getCustomerPhone() == null || d.getCustomerPhone().trim().isEmpty()) miss.add("手机号");
            if (d.getFrameName() == null || d.getFrameName().trim().isEmpty()) miss.add("镜架");
            if (d.getLensName() == null || d.getLensName().trim().isEmpty()) miss.add("镜片");
            Map<String, Object> rx = parseRx(d.getPrescription());
            if (!hasRx(rx)) miss.add("验光处方");
            if (!storeId.equals(d.getStoreId())) miss.add("草稿不属于本店");
            if (!"PENDING".equals(d.getDraftStatus())) miss.add("草稿已处理过");

            if (!miss.isEmpty()) {
                r.put("success", false);
                r.put("message", "还缺：" + String.join(" · ", miss));
                return r;
            }

            // ---- 第二步：算价（走 service，不在 Controller 重写算法）----
            // itemsJson 结构与后台开单页一致：[{id,name,price,qty,discount,notDiscountable}]
            List<Map<String, Object>> items = new ArrayList<>();
            items.add(item(d.getFrameId(), d.getFrameName(), d.getFramePrice()));
            items.add(item(d.getLensId(), d.getLensName(), d.getLensPrice()));
            GuideOrderPricingService.Pricing pr = pricing.price(
                    toJson(items),
                    nvl(d.getProcessingFee()),
                    null,                              // AI 草稿没有整体折扣概念
                    d.getCustomerPhone(),
                    false,                             // 首单优惠由人工在手动开单页决定
                    storeId);

            // ---- 第三步：统一赋值 + 落库 ----
            SpectacleOrder o = new SpectacleOrder();
            o.setOrderNo(genOrderNo());
            o.setStoreId(storeId);
            o.setOrderSource("AGENT");          // AI 开单与手动开的（GUIDE）区分开
            o.setChannelType("STORE");
            o.setOrderType("SPECTACLE");
            o.setStatus("PENDING");              // 待支付，不是 UNPAID（后台认不出那个值）
            o.setConsumerName(d.getCustomerName());
            o.setConsumerPhone(d.getCustomerPhone());
            o.setFrameName(d.getFrameName());
            o.setFrameId(d.getFrameId());
            o.setLensName(d.getLensName());
            o.setLensId(d.getLensId());
            o.setProcessingFee(nvl(d.getProcessingFee()));
            o.setTotalAmount(pr.totalAmount);
            o.setActualPayAmount(pr.actualAmount);
            o.setDiscountAmount(pr.goodsTotal.subtract(pr.actualAmount));
            o.setOrderDate(java.time.LocalDateTime.now());
            o.setNotes("AI 草稿 #" + d.getId() + " 确认生成");
            if (staffId != null) {
                o.setStaffId(staffId);
                o.setStaffName(MerchantAppContext.currentRealName());
            }

            // 处方：可空字段一律留 null，绝不用 0 或相邻值推算
            o.setLeftSph(dec(rx.get("leftSph")));
            o.setLeftCyl(dec(rx.get("leftCyl")));
            o.setLeftAxis(axis(rx.get("leftAxis")));
            o.setLeftPd(dec(rx.get("leftPd")));
            o.setRightSph(dec(rx.get("rightSph")));
            o.setRightCyl(dec(rx.get("rightCyl")));
            o.setRightAxis(axis(rx.get("rightAxis")));
            o.setRightPd(dec(rx.get("rightPd")));

            orderRepo.save(o);

            // 草稿标记为已确认
            d.setDraftStatus("CONFIRMED");
            d.setFormalOrderId(o.getId());
            d.setUpdatedAt(java.time.LocalDateTime.now());
            draftRepo.save(d);

            r.put("orderId", o.getId());
            r.put("orderNo", o.getOrderNo());
            r.put("actualPayAmount", o.getActualPayAmount());
            r.put("message", "已生成待支付订单");
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "确认失败：" + e.getMessage());
        }
        return r;
    }

    // ============================================================
    // 内部工具
    // ============================================================
    @SuppressWarnings("unchecked")
    private Map<String, Object> callAgentChat(Map<String, Object> req) {
        try {
            HttpHeaders h = new HttpHeaders();
            h.setContentType(MediaType.APPLICATION_JSON);
            // 同进程调用，直接注入当前登录态让 Agent 认得出店员
            req.put("storeId", MerchantAppContext.currentStoreId());
            req.put("userId", MerchantAppContext.currentStaffId());
            req.put("username", MerchantAppContext.currentRealName());
            ResponseEntity<Map> resp = restTemplate.postForEntity(
                    agentBaseUrl + "/merchant/api/ai/chat", new HttpEntity<>(req, h), Map.class);
            Map<String, Object> body = resp.getBody();
            return body == null ? new HashMap<>() : (Map<String, Object>) body;
        } catch (Exception e) {
            Map<String, Object> m = new HashMap<>();
            m.put("message", "Agent 调用失败：" + e.getMessage());
            return m;
        }
    }

    private Map<String, Object> toDraftJson(AiSalesAgentOrderDraft d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("draftStatus", d.getDraftStatus());
        m.put("consumerName", d.getCustomerName());
        m.put("consumerPhone", d.getCustomerPhone());
        m.put("prescription", parseRx(d.getPrescription()));
        m.put("frameId", d.getFrameId());
        m.put("frameName", d.getFrameName());
        m.put("framePrice", d.getFramePrice());
        m.put("lensId", d.getLensId());
        m.put("lensName", d.getLensName());
        m.put("lensPrice", d.getLensPrice());
        m.put("processingFee", d.getProcessingFee());
        m.put("discountAmount", d.getDiscountAmount());
        m.put("totalAmount", d.getTotalAmount());
        m.put("actualPayAmount", d.getTotalAmount());
        m.put("createdAt", d.getCreatedAt() == null ? null : d.getCreatedAt().toString());
        return m;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> parseRx(String json) {
        if (json == null || json.trim().isEmpty()) return new LinkedHashMap<>();
        try {
            Object o = objectMapper.readValue(json, Object.class);
            return (o instanceof Map) ? (Map<String, Object>) o : new LinkedHashMap<>();
        } catch (Exception e) {
            // 解析不了就返回空 map（前端全显「未提供」），不抛给用户看堆栈
            return new LinkedHashMap<>();
        }
    }

    private boolean hasRx(Map<String, Object> rx) {
        if (rx == null || rx.isEmpty()) return false;
        return rx.get("rightSph") != null || rx.get("leftSph") != null;
    }

    private String str(Object v) { return v == null ? "" : String.valueOf(v); }

    private BigDecimal nvl(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }

    /** 单号生成：与 MerchantGuideOrderController.genOrderNo() 完全一致
     *  （GO + yyyyMMddHHmmss + 4 位随机），后台列表/搜索/对账都按这个格式。 */
    private String genOrderNo() {
        return "GO" + java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%04d", java.util.concurrent.ThreadLocalRandom.current().nextInt(10000));
    }

    /** 组装算价用的商品项（结构与后台开单页一致） */
    private Map<String, Object> item(Long id, String name, BigDecimal price) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("name", name);
        m.put("price", price == null ? BigDecimal.ZERO : price);
        m.put("qty", 1);
        m.put("discount", BigDecimal.valueOf(100));   // 单品不打折
        m.put("notDiscountable", false);
        return m;
    }

    private String toJson(Object o) {
        try { return objectMapper.writeValueAsString(o); }
        catch (Exception e) { return "[]"; }
    }

    /** 安全转 BigDecimal：空/非数字一律 null，绝不返回 0 冒充 */
    private BigDecimal dec(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) return null;
        try { return new BigDecimal(s); } catch (NumberFormatException e) { return null; }
    }

    /** 轴位：0~180 之外的值判为无效 → null（AI/OCR 常给 0 或空串） */
    private Integer axis(Object v) {
        BigDecimal d = dec(v);
        if (d == null) return null;
        int i = d.intValue();
        return (i > 0 && i <= 180) ? i : null;
    }
}

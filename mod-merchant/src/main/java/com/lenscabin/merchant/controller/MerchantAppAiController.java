package com.lenscabin.merchant.controller;

import com.lenscabin.ai.core.AgentRequest;
import com.lenscabin.ai.core.AgentResponse;
import com.lenscabin.ai.core.AgentRouter;
import com.lenscabin.ai.entity.AiSalesAgentOrderDraft;
import com.lenscabin.ai.repository.AiSalesAgentOrderDraftRepository;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.merchant.service.GuideOrderPricingService;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.merchant.service.MerchantWechatPayService;
import com.lenscabin.common.entity.PaymentRecord;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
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

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(MerchantAppAiController.class);

    private final AiSalesAgentOrderDraftRepository draftRepo;
    private final SpectacleOrderRepository orderRepo;
    /**
     * 算价服务：<b>confirm() 已不再调用它</b>。
     * <p>2026-10-22 起，AI 开单的实收金额以导购告知的 {@code draft.totalAmount} 为权威值，
     * 因为草稿的 frame_price / lens_price 从来没人写（恒为 0），走 {@code price()} 必然把
     * 实收算成 0。保留注入是为了不改构造签名影响 {@code MerchantControllerTest} 等既有装配；
     * 将来若草稿能可靠带上真实单价，再恢复"算价校验"用途。</p>
     */
    private final GuideOrderPricingService pricing;
    private final ObjectMapper objectMapper;
    /** Agent 内核（mod-ai-agent 已打进本 jar，直接进程内调用，不再走 HTTP） */
    private final AgentRouter agentRouter;
    /**
     * 微信建码服务（2026-10-22 闭环新增）：confirm() 建单后直接建付款码并回填草稿 pay_qr_code。
     * <p>原来确认后只跳「待办」，收款要走 /pay/native —— 那个接口用 HttpSession 取身份，
     * App 是 token 登录，永远 401。现在确认即出码，App 拿 codeUrl 直接给顾客扫。</p>
     */
    private final MerchantWechatPayService wechatPayService;

    /** 图片落地目录：与 mod-ai-agent 的 AiFileUploadController 共用 /opt/lenscabin/uploads/ai，
     *  这样 /merchant/ai-files/** 这条已放行的静态映射就能直接访问，Agent 也能按 URL 抓图。 */
    @org.springframework.beans.factory.annotation.Value("${ai.upload.dir:/opt/lenscabin/uploads/ai}")
    private String aiUploadDir;

    public MerchantAppAiController(AiSalesAgentOrderDraftRepository draftRepo,
                                   SpectacleOrderRepository orderRepo,
                                   GuideOrderPricingService pricing,
                                   ObjectMapper objectMapper,
                                   AgentRouter agentRouter,
                                   MerchantWechatPayService wechatPayService) {
        this.draftRepo = draftRepo;
        this.orderRepo = orderRepo;
        this.pricing = pricing;
        this.objectMapper = objectMapper;
        this.agentRouter = agentRouter;
        this.wechatPayService = wechatPayService;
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
    /**
     * App 专用图片上传（2026-10-21 新增）。
     *
     * <p><b>为什么需要它</b>：Agent 的视觉模型只接受 **http(s) 图片地址**，
     * 传 dataURL 会得到「草稿保存失败…客户：；镜架：；金额：0」。
     * 而后台那个 {@code /merchant/api/ai/upload} 是 web 会话鉴权的，App 带 token 也是 401。
     * 所以这里给 App 单独开一个：落盘到同一个 uploads/ai 目录，返回
     * {@code /merchant/ai-files/...} 这个已放行的静态路径，前端再拼成绝对地址交给识别接口。
     */
    @PostMapping("/upload")
    @ResponseBody
    public Map<String, Object> upload(@org.springframework.web.bind.annotation.RequestParam("file") MultipartFile file) {
        Map<String, Object> r = new HashMap<>();
        r.put("success", false);
        try {
            if (file == null || file.isEmpty()) { r.put("message", "文件为空"); return r; }
            String ct = file.getContentType();
            if (ct == null || !ct.startsWith("image/")) { r.put("message", "只支持图片"); return r; }
            if (file.getSize() > 20L * 1024 * 1024) { r.put("message", "图片不能超过 20MB"); return r; }

            String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            String orig = file.getOriginalFilename();
            String ext = (orig != null && orig.contains(".")) ? orig.substring(orig.lastIndexOf('.')) : ".jpg";
            String name = UUID.randomUUID().toString().replace("-", "") + ext;
            Path dir = Paths.get(aiUploadDir, "app", date);
            Files.createDirectories(dir);
            file.transferTo(dir.resolve(name).toFile());

            String url = "/merchant/ai-files/app/" + date + "/" + name;
            Map<String, Object> data = new HashMap<>();
            data.put("url", url);
            data.put("size", file.getSize());
            r.put("success", true);
            r.put("data", data);
            r.put("message", "上传成功");
        } catch (Exception e) {
            r.put("message", "上传失败：" + e.getMessage());
        }
        return r;
    }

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

            // ---- 幂等补码分支（2026-10-22 闭环）----
            // 已确认过但没拿到付款码（建码当时失败/网络抖动），允许重按"确认"补建码，
            // 不再新建订单 —— 否则一次失败 = 一张永远收不到钱的死单。
            // 已有码的直接把码再吐一遍（前端重试/顾客没扫成时也要用）。
            if ("CONFIRMED".equals(d.getDraftStatus()) && d.getFormalOrderId() != null) {
                SpectacleOrder exist = orderRepo.findById(d.getFormalOrderId()).orElse(null);
                if (exist == null) { r.put("success", false); r.put("message", "关联订单不存在，请联系管理员"); return r; }
                if ("PAID".equals(exist.getStatus())) {
                    // 兜底：若回调回写失败草稿仍停在 CONFIRMED，这里顺手补成 PAID
                    if (!"PAID".equals(d.getDraftStatus())) {
                        d.setDraftStatus("PAID");
                        d.setUpdatedAt(java.time.LocalDateTime.now());
                        draftRepo.save(d);
                    }
                    r.put("success", true); r.put("alreadyPaid", true);
                    r.put("orderId", exist.getId()); r.put("orderNo", exist.getOrderNo());
                    r.put("codeUrl", d.getPayQrCode());
                    r.put("message", "该草稿已支付完成，无需重复收款");
                    return r;
                }
                String codeUrl = ensurePayCode(d, exist, storeId, r);
                if (codeUrl != null) {
                    r.put("success", true);
                    r.put("orderId", exist.getId());
                    r.put("orderNo", exist.getOrderNo());
                    r.put("actualPayAmount", exist.getActualPayAmount());
                    r.put("codeUrl", codeUrl);
                    r.put("retried", true);
                    r.put("message", "付款码已生成，请顾客扫码支付");
                }
                return r;
            }

            // ---- 第一步：全量校验，一个字段都不碰实体 ----
            List<String> miss = new ArrayList<>();
            if (d.getCustomerName() == null || d.getCustomerName().trim().isEmpty()) miss.add("姓名");
            if (d.getCustomerPhone() == null || d.getCustomerPhone().trim().isEmpty()) miss.add("手机号");
            if (d.getFrameName() == null || d.getFrameName().trim().isEmpty()) miss.add("镜架");
            if (d.getLensName() == null || d.getLensName().trim().isEmpty()) miss.add("镜片");
            Map<String, Object> rx = parseRx(d.getPrescription());
            if (!hasRx(rx)) miss.add("验光处方");
            // 实收金额必须 > 0：原来这里不校验，草稿 totalAmount=0 也能"确认成功"，
            // 生成的订单进 /pay/native 会被拒（金额≤0），变成永远收不到钱的死单。
            // 2026-10-22 起与上面几项并列在入口拦下，让店员当场补金额。
            if (d.getTotalAmount() == null || d.getTotalAmount().compareTo(BigDecimal.ZERO) <= 0) {
                miss.add("实收金额（须大于 0）");
            }
            if (!storeId.equals(d.getStoreId())) miss.add("草稿不属于本店");
            if (!"PENDING".equals(d.getDraftStatus())) miss.add("草稿已处理过");

            if (!miss.isEmpty()) {
                r.put("success", false);
                r.put("message", "还缺：" + String.join(" · ", miss));
                return r;
            }

            // ---- 第二步：算价 ----
            // ★★★ 2026-10-22 修资损级 bug：原实现用 d.getFramePrice() 建 items，
            //     而 frame_price / lens_price 全项目无人写入、默认 BigDecimal.ZERO，
            //     于是 pricing.price() 必然算出 actualAmount = 0 + processingFee，
            //     把导购口述的实收金额（d.totalAmount）覆盖成 0。
            //     后果：库里入库 0 元，且 /pay/native 见 actualAmount<=0 拒绝建码
            //     → 该单永远收不到钱、只能作废重开。
            //     产品红线本来就是「不算价、实收由导购明确告知」，所以 authoritative
            //     一定是 d.totalAmount；pricing 只用来补 goodsTotal（原价合计）便于对账，
            //     绝不反过来覆盖实收。
            BigDecimal declaredAmount = nvl(d.getTotalAmount());     // 导购告知的实收，权威值
            BigDecimal fee = nvl(d.getProcessingFee());              // 加工费（导购告知，可为 0）

            // 原价合计：能拿到真实单价才算，拿不到（=0）就退化为"实收 - 加工费"，
            // 保证 goodsTotal 不会出现 0 这种明显失真的值。
            BigDecimal goodsTotal = BigDecimal.ZERO;
            if (d.getFramePrice() != null && d.getFramePrice().compareTo(BigDecimal.ZERO) > 0) {
                goodsTotal = goodsTotal.add(d.getFramePrice());
            }
            if (d.getLensPrice() != null && d.getLensPrice().compareTo(BigDecimal.ZERO) > 0) {
                goodsTotal = goodsTotal.add(d.getLensPrice());
            }
            if (goodsTotal.compareTo(BigDecimal.ZERO) == 0) {
                goodsTotal = declaredAmount.subtract(fee);
                if (goodsTotal.compareTo(BigDecimal.ZERO) < 0) goodsTotal = BigDecimal.ZERO;
            }
            goodsTotal = goodsTotal.add(fee);

            // 第二道防线：第一步的 miss 校验已经拦过 totalAmount<=0，这里再判一次，
            // 是为了防止将来有人调整校验顺序或新增调用路径时绕过入口检查。
            // 0 元单绝不能进支付链路（/pay/native 也会拒），否则留下"订单已建但收不到钱"的死单。
            if (declaredAmount.compareTo(BigDecimal.ZERO) <= 0) {
                r.put("success", false);
                r.put("message", "实收金额为 " + declaredAmount.stripTrailingZeros().toPlainString()
                        + " 元，无法开单。请在草稿里填写导购实际收到的金额后重新确认。");
                return r;
            }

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
            o.setProcessingFee(fee);
            // 实收 = 导购告知的金额，原样落库，不经任何折扣/算法改写
            o.setActualPayAmount(declaredAmount);
            // 原价合计（含加工费）：拿得到真实单价时用于对账，拿不到时退化为实收
            o.setTotalAmount(goodsTotal);
            // 折扣 = 原价 - 实收（导购给的相当于折扣时为正，否则为负——负数如实保留，
            // 不强行归零，否则对账时"原价与实收差多少"就查不出来了）
            o.setDiscountAmount(goodsTotal.subtract(declaredAmount));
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

            // ---- 确认即出码（2026-10-22 闭环）----
            // 此前确认后只跳"待办"，收款要再调 /pay/native —— 那接口用 HttpSession 取身份，
            // App token 登录永远 401 → 草稿 pay_qr_code 全仓库无人写入（死字段）。
            // 现在建码失败不回滚订单（钱的事宁慢勿错），返回 payFailed 让店员重按"确认"补码。
            String codeUrl = ensurePayCode(d, o, storeId, r);
            draftRepo.save(d);

            r.put("orderId", o.getId());
            r.put("orderNo", o.getOrderNo());
            r.put("actualPayAmount", o.getActualPayAmount());
            if (codeUrl != null) {
                r.put("codeUrl", codeUrl);
                r.put("message", "订单已生成，付款码已就绪，请顾客扫码支付");
            } else {
                r.put("payFailed", true);
                r.put("message", "订单已生成，但付款码生成失败——请点击「确认开单」重试补码，订单不会重复创建");
            }
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "确认失败：" + e.getMessage());
        }
        return r;
    }

    // ============================================================
    // 内部工具
    // ============================================================
    /**
     * 调 Agent 理解/识别（进程内直调）。
     *
     * <p><b>2026-10-21 修的两个真问题</b>：
     * <ol>
     *   <li><b>401</b>：原来是 RestTemplate 转发到 {@code /merchant/api/ai/chat}，
     *       而那个接口从 <b>web session</b> 取 {@code merchantUser}；App 是 token 登录、
     *       转发不带 cookie → 恒返回 401，App 里发文字永远得到「Agent 调用失败：401」。
     *       现在直接调 {@link AgentRouter#route}，门店/店员身份取自 {@code MerchantAppContext}，
     *       不需要任何 session。</li>
     *   <li><b>字段名不匹配</b>：App 这里传的是 {@code message}，而 Agent 读的是
     *       {@code userInput} —— 即使鉴权通过，消息也会是空串。这里做兼容映射。</li>
     * </ol>
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> callAgentChat(Map<String, Object> req) {
        Map<String, Object> out = new HashMap<>();
        try {
            AgentRequest ar = new AgentRequest();
            String agentType = str(req.get("agentType"));
            ar.setAgentType(agentType.isEmpty() ? "ORDER_ASSIST" : agentType);

            String input = str(req.get("userInput"));
            if (input.isEmpty()) input = str(req.get("message"));   // App 侧用的是 message
            ar.setUserInput(input);

            ar.setStoreId(MerchantAppContext.currentStoreId());
            ar.setUserId(MerchantAppContext.currentStaffId());
            ar.setUsername(MerchantAppContext.currentRealName());
            ar.setUserRole(MerchantAppContext.currentRole());
            ar.setSource("APP");
            String sessionId = str(req.get("sessionId"));
            if (!sessionId.isEmpty()) ar.setSessionId(sessionId);
            Object mt = req.get("maxTokens");
            if (mt instanceof Number) ar.setMaxTokens(((Number) mt).intValue());

            Object img = req.get("imageUrl");
            if (img != null && !String.valueOf(img).trim().isEmpty()) {
                ar.getImageUrls().add(String.valueOf(img).trim());
            }
            Object ctx = req.get("context");
            if (ctx instanceof Map) ar.getContext().putAll((Map<String, Object>) ctx);

            AgentResponse resp = agentRouter.route(ar);
            out.put("success", resp.isSuccess());
            out.put("message", resp.getMessage());
            out.put("draftType", resp.getDraftType());
            out.put("draftId", resp.getDraftId());
            out.put("draftData", resp.getDraftData());
            out.put("tokensUsed", resp.getTokensUsed());
            if (!resp.isSuccess()) {
                out.put("errorCode", resp.getErrorCode());
                out.put("errorMessage", resp.getErrorMessage());
            }
            return out;
        } catch (Exception e) {
            out.put("success", false);
            out.put("message", "Agent 调用失败：" + e.getMessage());
            return out;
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

    /**
     * 确保草稿有付款码：有就复用（绝不重复向微信下单，防同一订单多个 out_trade_no），
     * 没有就建码并回填 pay_qr_code。失败返回 null 并把原因写进 r，绝不假成功。
     *
     * <p>收款金额用导购告知的实收（草稿 totalAmount），不是订单 totalAmount——
     * 打折时原价合计 &gt; 实收，按原价下单顾客会多扫钱（2026-10-22 资损审查发现）。</p>
     *
     * @return codeUrl（成功）或 null（失败，原因已写入 r.payError）
     */
    private String ensurePayCode(AiSalesAgentOrderDraft d, SpectacleOrder o, Long storeId,
                                 Map<String, Object> r) {
        if (d.getPayQrCode() != null && !d.getPayQrCode().trim().isEmpty()) {
            return d.getPayQrCode();
        }
        try {
            PaymentRecord rec = wechatPayService.createNativePayment(
                    storeId, o.getId(), "sj.lenscabin.com",
                    o.getActualPayAmount() != null ? o.getActualPayAmount() : d.getTotalAmount());
            d.setPayQrCode(rec.getCodeUrl());
            r.put("outTradeNo", rec.getOutTradeNo());
            log.info("[AI开单闭环] 草稿#{} 订单{} 付款码已生成 outTradeNo={} amount={}",
                    d.getId(), o.getId(), rec.getOutTradeNo(), rec.getAmount());
            return rec.getCodeUrl();
        } catch (Exception pe) {
            // 建码失败不能吞：订单已建，必须让店员知道"还差付款码"，重按确认走幂等补码
            log.error("[AI开单闭环] 草稿#{} 订单{} 付款码生成失败", d.getId(), o.getId(), pe);
            r.put("payError", pe.getMessage());
            return null;
        }
    }

    /*
     * 2026-10-22 删除 item(Long,String,BigDecimal) 与 toJson(Object)。
     *
     * 它们原本是给 GuideOrderPricingService.price() 拼 itemsJson 用的。confirm() 改用
     * 导购告知的 totalAmount 作为实收权威值后，这两个方法不再有调用方。
     *
     * 之所以删而不是留：留着会让后来人误以为"算价还在走 pricing"，
     * 从而重蹈"用恒为 0 的 framePrice 建 items → 实收被算成 0"的覆辙。
     * 后台开单页（guide-orders.html / OrderService）的等价逻辑不受影响，仍在原地。
     */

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

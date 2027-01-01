package com.lenscabin.merchant.controller;

import com.lenscabin.ai.core.AgentRequest;
import com.lenscabin.ai.core.AgentResponse;
import com.lenscabin.ai.core.AgentRouter;
import com.lenscabin.ai.entity.AiSalesAgentOrderDraft;
import com.lenscabin.ai.repository.AiSalesAgentOrderDraftRepository;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.entity.OrderItem;
import com.lenscabin.common.repository.OrderItemRepository;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.entity.PrescriptionPackage;
import com.lenscabin.common.repository.PrescriptionPackageRepository;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.util.MemberNames;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.entity.MemberWallet;
import com.lenscabin.common.repository.MemberWalletRepository;
import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.repository.CouponRepository;
import com.lenscabin.common.entity.CouponRecord;
import com.lenscabin.common.repository.CouponRecordRepository;
import com.lenscabin.common.entity.WalletTransaction;
import com.lenscabin.common.repository.WalletTransactionRepository;
import com.lenscabin.saas.service.MemberWalletService;
import com.lenscabin.saas.agentcore.MediaProcessor;
import com.lenscabin.merchant.service.GuideOrderPricingService;
import com.lenscabin.merchant.service.MerchantAppContext;
import com.lenscabin.merchant.support.AppErrorText;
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
import java.time.LocalDateTime;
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
 *   <li><b>验光处置单看不清就是 null</b>，绝不拿相邻数字推算 —— 前端据此显示「未提供」</li>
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

    /** 商品资料（2026-10-22 新增）：confirm 时按草稿名称匹配商家商品库，跟手动开单一样挂真实商品。
     *  用字段注入（不动构造签名，避免影响既有测试装配）；只在本类商品匹配路径使用。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private MerchantProductRepository productRepo;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private OrderItemRepository orderItemRepo;
    /** 前台订单 lc_order：明细行 lc_order_item.order_id 指的是<b>它</b>的 id，不是 lc_spectacle_order.id。 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private OrderRepository siteOrderRepo;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private StoreRepository storeRepo;

    /* ===== 2026-10-22 拍照按编码开单（套餐优先/券/余额/整单确认）新增注入 =====
     * 一律字段注入 + required=false：不动构造签名（MerchantControllerTest 等既有装配依赖它），
     * 单测里这些仓库为 null 时相关分支自动跳过（查不到会员/套餐就不显示，不报错）。 */
    /** 配镜套餐 lc_prescription_package：识别商品正好凑成套餐时优先按套餐计价 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private PrescriptionPackageRepository packageRepo;
    /** 门店会员 lc_store_member：按手机号找会员，券和余额都挂在她身上 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private StoreMemberRepository memberRepo;
    /** 会员钱包 lc_member_wallet：余额展示（cash+bonus-frozen）；原子扣款 deductIfEnough 已存在，下期做余额支付 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private MemberWalletRepository walletRepo;
    /** 券模板 lc_coupon：核验券是否在有效期/是否发完 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CouponRepository couponRepo;
    /** 会员领券记录 lc_coupon_record：AVAILABLE 的才是能用的 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private CouponRecordRepository couponRecordRepo;
    /** 钱包流水 lc_wallet_transaction：出码前回查该单已扣余额（重入补码不重复扣款） */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private WalletTransactionRepository walletTxRepo;
    /**
     * 余额支付服务（2026-10-22 新增）：内部 deductIfEnough 原子 UPDATE，扣不动返回 false。
     * <p>与手动开单 {@code OrderService.createGuideOrder} 用的是同一个服务、同一套口径，
     * 不再自己写一套扣款 SQL —— 余额只有一条扣款入口，对账才不会有第二种口径。</p>
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private MemberWalletService walletService;

    /* ===== 2026-12-30 自定义商品闭环（LC-PROD-KIND-1230）=====
     * AI 开单遇到商品库没有的货 → 自动建档（待补全）→ 自动入门店仓 → 开单后自动出库。
     * 一律字段注入 + required=false，不动构造签名（既有测试装配依赖它）。 */
    /** 门店仓 lc_store_frame_inventory：自定义商品入库 +qty、开单后出库 -qty */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.lenscabin.common.repository.StoreFrameInventoryRepository frameInvRepo;
    /** 库存流水 lc_store_inventory_log：每一笔出入库都留痕，账目可回溯 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.lenscabin.common.repository.StoreInventoryLogRepository invLogRepo;
    /** 按订单号幂等的自动出库服务（2027-01-01 LC-AUTO-OUTBOUND-0101）：AI 开单与手动开单同属开单成功触发点 */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.lenscabin.merchant.service.AutoOutboundService autoOutboundService;

    /** 图片落地目录：与 mod-ai-agent 的 AiFileUploadController 共用 /opt/lenscabin/uploads/ai，
     *  这样 /merchant/ai-files/** 这条已放行的静态映射就能直接访问，Agent 也能按 URL 抓图。 */
    @org.springframework.beans.factory.annotation.Value("${ai.upload.dir:/opt/lenscabin/uploads/ai}")
    private String aiUploadDir;

    /* ===== 2026-11-03 视频/语音开单（2026-11-04 从生产包取回，此前 git 丢失） =====
     * 现场开单有两种比拍照更常见的输入：一段拍验光单/镜架的短视频，或直接口述。
     * 两者都靠 /opt/lenscabin/tools/app_media.py（cv2 抽帧 + 云端 ASR）实现，
     * Java 侧只做「起进程 + 超时兜底 + 结果转成草稿」。 */
    /** 抽帧/转写脚本路径，生产实际文件为 /opt/lenscabin/tools/app_media.py */
    @org.springframework.beans.factory.annotation.Value("${ai.media.script:/opt/lenscabin/tools/app_media.py}")
    private String mediaScript;

    /**
     * 对外访问基址。模型侧只接受 http(s) 地址，而 /ai/upload 返回的是
     * {@code /merchant/ai-files/...} 相对路径——必须在这里补全成绝对地址，
     * 否则网关直接 400「Only base64, http or https URLs are supported」（坑 #197）。
     */
    @org.springframework.beans.factory.annotation.Value("${app.public.base:https://lenscabin.com}")
    private String publicBase;

    /** MediaProcessor 无状态，双检锁懒加载一次即可；它本身不做连接池，重建成本也低。 */
    private volatile MediaProcessor mediaProcessor;

    private MediaProcessor media() {
        MediaProcessor m = mediaProcessor;
        if (m == null) {
            synchronized (this) {
                m = mediaProcessor;
                if (m == null) {
                    // 抽帧 45s、转写 150s：门店网络上传 30s 录音 + 云端 ASR 常要 20~40s
                    m = new MediaProcessor(mediaScript, "python3", 45_000L, 150_000L);
                    mediaProcessor = m;
                }
            }
        }
        return m;
    }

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
            /* 2026-11-04 从生产 jar 取回（规矩 283）：生产侧 upload 支持 图片/视频/语音 三类，
             * 视频单独 80MB 上限并落 videos/app，语音 20MB 落 audio/app，返回体带 kind 供 App 区分渲染。
             * 仓库侧曾退化成「只支持图片 20MB」，照那个版本发版会把 App 的录像/录音开单打断。 */
            String ct = file.getContentType() == null ? "" : file.getContentType();
            String kind;
            long limitMb;
            String subDir;
            if (ct.startsWith("image/")) {
                kind = "image"; limitMb = 20L; subDir = "app";
            } else if (ct.startsWith("video/")) {
                kind = "video"; limitMb = 80L; subDir = "videos/app";
            } else if (ct.startsWith("audio/") || ct.equals("application/octet-stream")) {
                kind = "audio"; limitMb = 20L; subDir = "audio/app";
            } else if (ct.equals("application/pdf") || ct.contains("pdf")) {
                /* 2026-11-24：进销存「商品上架」要能吃品牌样册 PDF / 报价单 Excel，
                   由 BaseAgentPlugin 抽文本后再交给识别 Agent（不进多模态）。 */
                kind = "doc"; limitMb = 200L; subDir = "docs/app";
            } else if (ct.contains("spreadsheet") || ct.contains("excel") || ct.contains("csv")
                    || ct.contains("sheet")) {
                kind = "doc"; limitMb = 20L; subDir = "docs/app";
            } else {
                r.put("message", "不支持的文件类型：" + ct + "（支持图片 / 视频 / 语音 / PDF / Excel）");
                return r;
            }
            if (file.getSize() > limitMb * 1024L * 1024L) {
                /* 2026-11-24：原来 doc 超限也报「图片不能超过 20MB」，画册 PDF 上传失败时完全看不出原因 */
                String tip = switch (kind) {
                    case "video" -> "视频不能超过 80MB，请拍短一点";
                    case "audio" -> "语音不能超过 20MB";
                    case "doc" -> "PDF/Excel 不能超过 200MB，画册太大可以先导出前几页";
                    default -> "图片不能超过 20MB";
                };
                r.put("message", tip);
                return r;
            }

            String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            String orig = file.getOriginalFilename();
            String ext = (orig != null && orig.contains(".")) ? orig.substring(orig.lastIndexOf('.')).toLowerCase() : "";
            if (ext.isEmpty() || ext.length() > 6) {
                // 微信/安卓上传经常不带扩展名或带异常名字，按 kind 兜底，否则模型侧拿不到可识别的后缀
                if (kind.equals("video")) {
                    ext = ".mp4";
                } else if (kind.equals("audio")) {
                    ext = ".m4a";
                } else {
                    ext = ".jpg";
                }
            }
            // 安卓 WebView 上传 PDF/Excel 时常把类型报成 application/octet-stream（上面按 audio 接了），
            // 这里按真实后缀纠正回 doc，否则商品上架收不到样册文本。
            if (kind.equals("audio")
                    && (ext.equals(".pdf") || ext.equals(".xlsx") || ext.equals(".xls") || ext.equals(".csv"))) {
                kind = "doc";
                subDir = "docs/app";
            }
            String name = UUID.randomUUID().toString().replace("-", "") + ext;
            Path dir = Paths.get(aiUploadDir, subDir, date);
            Files.createDirectories(dir);
            file.transferTo(dir.resolve(name).toFile());

            String url = "/merchant/ai-files/" + subDir + "/" + date + "/" + name;
            Map<String, Object> data = new HashMap<>();
            data.put("url", url);
            data.put("size", file.getSize());
            data.put("kind", kind);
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
            /* 2026-11-03 新增（11-04 取回）：
             * ① imageUrls 数组 —— 多张验光单/验光处置单同一次识别，不必来回切页面；
             * ② videoUrl        —— 现场录的视频先抽帧，再把帧当图片交给模型。 */
            String videoUrl = str(body.get("videoUrl"));

            List<String> imageUrls = new ArrayList<>();
            Object multi = body.get("imageUrls");
            if (multi instanceof List) {
                for (Object o : (List<?>) multi) {
                    String u = str(o);
                    if (!u.isEmpty()) imageUrls.add(u);
                }
            }
            if (!imageUrl.isEmpty() && !imageUrls.contains(imageUrl)) {
                imageUrls.add(0, imageUrl);
            }
            // 相对路径必须补全：/ai/upload 返回的是 /merchant/ai-files/...，模型抓不到（坑 #197）
            for (int i = 0; i < imageUrls.size(); i++) {
                String u = imageUrls.get(i);
                if (u.startsWith("/")) imageUrls.set(i, publicBase + u);
            }

            List<String> frameUrls = new ArrayList<>();
            String message;
            if (!videoUrl.isEmpty()) {
                String abs = localPathOfAiUrl(videoUrl);
                if (abs == null) {
                    r.put("success", false);
                    r.put("message", "视频地址不合法：" + videoUrl);
                    return r;
                }
                String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
                String base = abs.substring(abs.lastIndexOf('/') + 1);
                int dot = base.lastIndexOf('.');
                if (dot > 0) base = base.substring(0, dot);

                Path outDir = Paths.get(aiUploadDir, "frames/app", date, base);
                MediaProcessor.FramesResult fr = media().extractFrames(abs, outDir.toString(), 4);
                if (!fr.ok) {
                    r.put("success", false);
                    r.put("message", "视频抽帧失败：" + fr.error);
                    return r;
                }
                for (String p : fr.frames) {
                    // 帧落在 aiUploadDir 下，对外地址走 /merchant/ai-files/**（已放行的静态映射）
                    String rel = Paths.get(aiUploadDir).relativize(Paths.get(p))
                            .toString().replace('\\', '/');
                    frameUrls.add(publicBase + "/merchant/ai-files/" + rel);
                }
                imageUrls.addAll(frameUrls);
                message = "这是一段开单现场视频，我按时间均匀抽了 " + frameUrls.size()
                        + " 帧（视频时长约 " + Math.round(fr.duration)
                        + " 秒）。请逐帧读取其中的验光单/验光处置单手写内容与镜架镜片信息，汇总成一张开单草稿。";
                log.info("视频识别：video={} 帧数={} 时长={}s", videoUrl, frameUrls.size(), fr.duration);
            } else {
                if (imageUrls.isEmpty()) {
                    r.put("success", false);
                    r.put("message", "没有收到图片（imageUrl 为空）");
                    return r;
                }
                message = "识别这张验光单：" + (imageName.isEmpty() ? imageUrls.get(0) : imageName);
            }

            // 入口页「先选镜架」：把导购已选定的镜架（id/name/price）锁进上下文，
            // Agent 侧强制写入每张草稿；一张销货单多位顾客时按人拆成多张草稿，镜架都带同一款。
            Object sel = body.get("selectedFrame");
            Map<String, Object> selectedFrame = null;
            if (sel instanceof Map) {
                Map<String, Object> m = (Map<String, Object>) sel;
                String fn = str(m.get("name"));
                if (fn.isEmpty()) fn = str(m.get("frameName"));
                if (!fn.isEmpty()) {
                    selectedFrame = new HashMap<>();
                    selectedFrame.put("name", fn);
                    if (m.get("id") != null) selectedFrame.put("id", m.get("id"));
                    else if (m.get("frameId") != null) selectedFrame.put("id", m.get("frameId"));
                    if (m.get("price") != null) selectedFrame.put("price", m.get("price"));
                    else if (m.get("framePrice") != null) selectedFrame.put("price", m.get("framePrice"));
                }
            }

            // 复用 mod-ai-agent 已有的 chat 链路做识别（它内部会落草稿表）
            Map<String, Object> req = new HashMap<>();
            req.put("agentType", "ORDER_ASSIST");
            req.put("message", message);
            req.put("imageUrls", imageUrls);
            if (!imageUrls.isEmpty()) req.put("imageUrl", imageUrls.get(0));
            if (selectedFrame != null) {
                Map<String, Object> ctx = new HashMap<>();
                ctx.put("selectedFrame", selectedFrame);
                req.put("context", ctx);
            }
            Map<String, Object> agentResp = callAgentChat(req);

            // 抽帧成功但识别失败时，把帧地址带回去——前台可据此判断「是拍糊了还是模型没读懂」
            if (!frameUrls.isEmpty()) r.put("frames", frameUrls);

            // 坑 #196 修复（2026-11-03）：先看 agent 调用成没成功，再只认【本次返回的 draftId】。
            // 修复前：只要库里存在任意 PENDING 草稿就回读最新一条当「已识别」——
            // AI_CALL_FAILED / 模型返回非 JSON / 落库失败全被旧草稿伪装成成功（实测复现）。
            if (!Boolean.TRUE.equals(agentResp.get("success"))) {
                String em = str(agentResp.get("errorMessage"));
                r.put("success", false);
                r.put("message", "识别失败：" + (em.isEmpty() ? str(agentResp.get("message")) : em));
                return r;
            }
            // 坑 #196 同口径：只认本次 agentResp 返回的 draftIds / draftId，绝不回读「最新 PENDING」顶数。
            List<Map<String, Object>> drafts = new ArrayList<>();
            Object dids = agentResp.get("draftIds");
            if (!(dids instanceof List)) {
                Object dd = agentResp.get("draftData");
                if (dd instanceof Map) dids = ((Map<String, Object>) dd).get("draftIds");
            }
            if (dids instanceof List) {
                for (Object o : (List<?>) dids) {
                    if (o == null) continue;
                    try {
                        AiSalesAgentOrderDraft one = draftRepo.findById(Long.valueOf(String.valueOf(o))).orElse(null);
                        if (one != null) drafts.add(toDraftJson(one));
                    } catch (NumberFormatException ignore) { /* 非数字 id 跳过 */ }
                }
            }
            if (drafts.isEmpty()) {
                AiSalesAgentOrderDraft latest = draftByIdOf(agentResp);
                if (latest != null) drafts.add(toDraftJson(latest));
            }

            if (!drafts.isEmpty()) {
                r.put("draft", drafts.get(0));
                r.put("drafts", drafts);
                StringBuilder sb = new StringBuilder();
                sb.append(drafts.size() > 1 ? "已按人拆成 " + drafts.size() + " 张草稿：" : "已识别，草稿 #");
                for (int i = 0; i < drafts.size(); i++) {
                    if (i > 0) sb.append("、");
                    if (drafts.size() > 1) sb.append("#");
                    sb.append(drafts.get(i).get("id"));
                    String cn = nz(String.valueOf(drafts.get(i).get("consumerName")));
                    if (!cn.isEmpty()) sb.append(" · ").append(cn);
                }
                r.put("summary", sb.toString());
            } else {
                // agent 成功但本次没落新草稿（如模型只回了文本）——如实转述，不拿旧草稿顶数
                r.put("draft", null);
                r.put("drafts", new ArrayList<>());
                String sum = str(agentResp.get("message"));
                r.put("summary", sum.isEmpty() ? "识别完成但没生成草稿，请手动输入或重拍一张" : sum);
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
            // 与 /audio 共用同一段落草稿逻辑（2026-11-03 抽出，11-04 从生产包取回）
            r.putAll(draftFromText(msg));
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "处理失败：" + AppErrorText.safe(e, "智能开单-文本", "请稍后重试"));
        }
        return r;
    }

    /**
     * 语音开单（2026-11-03 新增，11-04 从生产包取回，此前 git 丢失）。
     *
     * <p>现场最常见的场景是店员一边量一边说「王女士 13912345678，右眼 350 度散光 100，
     * 左眼 325 散光 75」，比打字快得多。链路：录音落地 → app_media.py 转写 → 与 /text 同一条理解链。
     *
     * <p>三处刻意的取舍：
     * <ul>
     *   <li><b>20MB 上限</b>：60 秒内的 m4a 通常 &lt; 2MB，超过 20MB 基本是误传了长录音，
     *       早点拒绝比跑 150 秒超时体验好；</li>
     *   <li><b>转写失败要回显 transcript 之前的错误原因</b>，不能让前台只看到「处理失败」；</li>
     *   <li><b>音频按 app/日期 分目录落盘并保留</b>：出问题时要能复查「当时到底说了什么」，
     *       这是唯一能复现的凭证。</li>
     * </ul>
     */
    @PostMapping("/audio")
    @ResponseBody
    public Map<String, Object> audio(@RequestParam("file") MultipartFile file) {
        Map<String, Object> r = new HashMap<>();
        r.put("success", false);
        long t0 = System.currentTimeMillis();
        try {
            Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) { r.put("message", "登录态缺失门店"); return r; }
            if (file == null || file.isEmpty()) { r.put("message", "语音文件为空"); return r; }
            if (file.getSize() > 20L * 1024 * 1024) { r.put("message", "语音不能超过 20MB"); return r; }

            String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            String orig = file.getOriginalFilename();
            String ext = (orig != null && orig.contains("."))
                    ? orig.substring(orig.lastIndexOf('.')).toLowerCase() : ".m4a";
            if (ext.length() > 6) ext = ".m4a";
            String name = UUID.randomUUID().toString().replace("-", "") + ext;

            Path dir = Paths.get(aiUploadDir, "audio/app", date);
            Files.createDirectories(dir);
            Path saved = dir.resolve(name);
            file.transferTo(saved.toFile());

            MediaProcessor.AsrResult asr = media().transcribe(saved.toString());
            if (!asr.ok) {
                r.put("message", "语音转写失败：" + asr.error);
                return r;
            }
            r.put("transcript", asr.text);
            r.put("asrMs", asr.costMs);
            r.put("audioSeconds", Math.round(asr.duration));

            Map<String, Object> inner = draftFromText(asr.text);
            r.putAll(inner);
            r.put("elapsedMs", System.currentTimeMillis() - t0);
            log.info("语音开单：门店={} 音频={}s 转写={}ms 文本长度={}",
                    storeId, Math.round(asr.duration), asr.costMs, asr.text.length());
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "语音处理失败：" + AppErrorText.safe(e, "智能开单-语音", "请稍后重试"));
        }
        return r;
    }

    /**
     * 把一段自然语言交给开单助手并回读本次生成的草稿。
     *
     * <p>坑 #196 口径（2026-11-03）：失败如实报错；只回读【本次 agentResp.draftId】的草稿。
     * 修复前回读「最新 PENDING」，旧草稿会把理解失败伪装成成功（/recognize 同病同修）。
     */
    private Map<String, Object> draftFromText(String msg) {
        Map<String, Object> r = new HashMap<>();
        Map<String, Object> req = new HashMap<>();
        req.put("agentType", "ORDER_ASSIST");
        req.put("message", msg);
        Map<String, Object> agentResp = callAgentChat(req);

        if (!Boolean.TRUE.equals(agentResp.get("success"))) {
            String em = str(agentResp.get("errorMessage"));
            r.put("success", false);
            r.put("message", "理解失败：" + (em.isEmpty() ? str(agentResp.get("message")) : em));
            return r;
        }
        AiSalesAgentOrderDraft latest = draftByIdOf(agentResp);
        r.put("success", true);
        if (latest != null && isEmptyDraft(latest)) {
            /* 2026-11-15 真机实测：店员说了一句没有可解析要素的话，Agent 仍建了一条全空草稿
               （生产草稿 #18：姓名/手机/处方/镜架/镜片全 null、金额 0），App 把它渲染成
               一整屏「识别结果 · 全是未提供 · 还缺 5 项」，店员以为系统坏了。
               全空草稿没有任何价值，删掉并直接告诉店员该怎么说。 */
            try {
                draftRepo.delete(latest);
            } catch (Exception ignore) {
                // 删不掉不影响本次回复（草稿列表另有 PENDING 过滤）
            }
            r.put("draft", null);
            r.put("emptyDraft", true);
            r.put("summary", "没听清具体信息。请直接说：客户姓名 + 手机号 + 左右眼度数，"
                    + "例如「张女士 13800000001 右眼 350 散光 100，左眼 325」。");
            return r;
        }
        if (latest != null) {
            r.put("draft", toDraftJson(latest));
            r.put("summary", "草稿 #" + latest.getId() + " 已更新");
        } else {
            r.put("draft", null);
            r.put("summary", str(agentResp.get("message")));
        }
        return r;
    }

    /**
     * 「全空草稿」判定：姓名/手机/处方/镜架/镜片全无、金额为 0。
     *
     * <p>只认「全空」—— 店员只说了一个姓名也该出卡（那是真实的部分识别），
     * 这里拦的是「一个要素都没解析出来」的壳草稿。
     */
    private static boolean isEmptyDraft(AiSalesAgentOrderDraft d) {
        if (d == null) return true;
        if (notBlank(d.getCustomerName()) || notBlank(d.getCustomerPhone())) return false;
        if (notBlank(d.getFrameName()) || notBlank(d.getLensName())) return false;
        String rx = d.getPrescription();
        if (rx != null) {
            String t = rx.replace(" ", "");
            boolean noLeft = t.contains("\"leftSph\":null");
            boolean noRight = t.contains("\"rightSph\":null");
            if (!noLeft || !noRight) return false;
        }
        return d.getTotalAmount() == null || d.getTotalAmount().signum() == 0;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.trim().isEmpty();
    }

    // ============================================================
    // 4) 确认草稿 → 生成正式订单
    // ============================================================
    @PostMapping("/confirm")
    @ResponseBody
    // 2026-10-22：券核销 + 余额扣款接入后，本方法必须是一个事务 ——
    // 「建单 / 核销券 / 扣余额 / 置 PAID」要么全成、要么全不成。注意方法体把异常全 catch 了，
    // 所以失败路径必须显式 markRollback()（见 fail() 与各失败分支），否则事务会照常提交。
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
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
                BigDecimal remaining = remainingPayable(exist);
                if (remaining.signum() == 0) {
                    // 券 + 余额已把实收全额抵扣，但订单还停在 PENDING（老版本建的/中断在中间）：
                    // 顺手把状态补成 PAID，别让顾客的钱收齐了单子还挂"待支付"。
                    exist.setStatus("PAID");
                    if (exist.getPayTime() == null) exist.setPayTime(java.time.LocalDateTime.now());
                    orderRepo.save(exist);
                    r.put("success", true); r.put("alreadyPaid", true);
                    r.put("orderId", exist.getId()); r.put("orderNo", exist.getOrderNo());
                    r.put("payableAmount", BigDecimal.ZERO);
                    r.put("message", "券与余额已全额抵扣，本单已收款，无需扫码");
                    return r;
                }
                String codeUrl = ensurePayCode(d, exist, storeId, r, remaining);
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

            // ---- 解析整单确认参数（2026-10-22 两段式：预检 → 整单确认）----
            // 导购在待确认单上选的取镜方式/地址/支付方式/套餐，以及顺手补的顾客信息。
            // 只取值、不写实体 —— 本类铁律「先全量校验、再统一赋值」，校验不过就 return，
            // 绝不让半成品状态落进草稿表。
            boolean finalConfirm = Boolean.parseBoolean(String.valueOf(body.get("finalConfirm")));
            String pickupMethod = str(body.get("pickupMethod"));
            String shippingAddress = str(body.get("shippingAddress"));
            String paymentMethod = str(body.get("paymentMethod"));
            Long packageIdSel = body.get("packageId") == null ? null
                    : Long.valueOf(String.valueOf(body.get("packageId")));
            // 券/余额（2026-10-22 接入）：couponRecordId 是<b>领券记录</b> id，不是券模板 id；
            // balanceAmount = 本单打算用会员余额抵扣多少钱，空/0 表示不用余额。
            Long couponRecordId = parseIdOrNull(body.get("couponRecordId"));
            BigDecimal balanceDeduct = parseMoney(body.get("balanceAmount"));
            String ovName = str(body.get("customerName"));
            String ovPhone = str(body.get("customerPhone"));
            BigDecimal ovAmount = body.get("totalAmount") == null ? null
                    : new BigDecimal(String.valueOf(body.get("totalAmount")));

            // ---- 统一预检：商品/套餐/券/余额/缺项一次算全（两段共用同一方法）----
            // 导购在预览层看到的内容与最终建单的内容必然一致 —— 不会出现
            // 「预览说套餐价 450、建单却按 486」这种前后不一致。
            Map<String, Object> pc = precheck(d, storeId, ovName, ovPhone, ovAmount,
                    pickupMethod, shippingAddress, packageIdSel);
            @SuppressWarnings("unchecked")
            List<String> miss = (List<String>) pc.get("missing");

            if (!finalConfirm) {
                // ===== 第一段 · 预检：只出待确认单，永不建单 =====
                // 缺项回传导购（用户 2026-10-22 要求「缺什么都需要发给开单导购确认」）；
                // 不缺项也给完整预览（商品/套餐/可用券/余额/取镜方式），导购整单核对后才进第二段。
                r.put("success", false);
                r.put("needConfirm", true);
                r.put("missing", miss);
                r.put("items", pc.get("items"));
                r.put("unmatchedCodes", pc.get("unmatchedCodes"));
                r.put("package", pc.get("package"));
                r.put("packageCandidates", pc.get("packageCandidates"));
                r.put("member", pc.get("member"));
                r.put("coupons", pc.get("coupons"));
                r.put("balance", pc.get("balance"));
                r.put("goodsTotal", pc.get("goodsTotal"));
                r.put("declaredAmount", pc.get("declaredAmount"));
                r.put("pickupMethod", pc.get("pickupMethod"));
                r.put("customerName", pc.get("customerName"));
                r.put("customerPhone", pc.get("customerPhone"));
                r.put("message", miss.isEmpty()
                        ? "请核对整单信息（商品/套餐/取镜方式/金额）后确认开单"
                        : "还缺：" + String.join(" · ", miss));
                return r;
            }

            // ===== 第二段 · 整单确认：缺项未清不许建单 =====
            if (!miss.isEmpty()) {
                r.put("success", false);
                r.put("message", "还缺：" + String.join(" · ", miss) + "，补齐后才能开单");
                return r;
            }
            // 实收必须 > 0：0 元单进支付链路会被拒，变成永远收不到钱的死单。
            // 预检里已拦（miss），这里再判一次是防将来越权路径绕过入口检查。
            BigDecimal declaredAmount = (BigDecimal) pc.get("declaredAmount");
            if (declaredAmount.compareTo(BigDecimal.ZERO) <= 0) {
                r.put("success", false);
                r.put("message", "实收金额须大于 0，无法开单");
                return r;
            }
            BigDecimal fee = (BigDecimal) pc.get("fee");
            BigDecimal goodsTotal = (BigDecimal) pc.get("goodsTotal");
            String pmFinal = (String) pc.get("pickupMethod");
            String addrFinal = (String) pc.get("shippingAddress");
            String custName = (String) pc.get("customerName");
            String custPhone = (String) pc.get("customerPhone");

            // ===== 券与余额 · 只读校验（2026-10-22 接入，此前只展示不核销）=====
            // 先把所有能拒的都拒掉，再动任何表 —— 本类铁律「先全量校验、再统一赋值」。
            // 关键取舍：<b>实收金额（declaredAmount）不因券/余额而改变</b>。
            // 券与余额是「这单怎么付」的构成，不是「这单卖多少钱」；改了实收就等于
            // 系统替导购改价，违背「实收 = 导购告知」的红线。待收余额 = 实收 − 券 − 余额。
            StoreMember payMember = null;
            if (memberRepo != null && !custPhone.isEmpty()) {
                payMember = memberRepo.findByStoreIdAndPhone(storeId, custPhone).orElse(null);
            }
            CouponRecord useCoupon = null;
            BigDecimal couponDeductAmt = BigDecimal.ZERO;
            if (couponRecordId != null) {
                if (couponRecordRepo == null || couponRepo == null) {
                    return fail(r, "券服务暂不可用，请稍后重试或线下处理");
                }
                useCoupon = couponRecordRepo.findById(couponRecordId).orElse(null);
                if (useCoupon == null) return fail(r, "券不存在，请刷新待确认单后重试");
                if (!"AVAILABLE".equals(useCoupon.getStatus())) {
                    return fail(r, "该券已被使用或已失效（状态 " + useCoupon.getStatus() + "），不能再核销");
                }
                // 券必须属于「本店 × 本单这位会员」：券记录 id 是自增的，只校验 id 会核销到别人的券
                if (payMember == null || !storeId.equals(useCoupon.getStoreId())
                        || !payMember.getId().equals(useCoupon.getMemberId())) {
                    return fail(r, "该券不属于本店这位会员，不能核销");
                }
                Coupon tpl = couponRepo.findById(useCoupon.getCouponId()).orElse(null);
                if (tpl == null || !"ACTIVE".equals(tpl.getStatus())) {
                    return fail(r, "券已停用，不能核销");
                }
                LocalDateTime nowT = LocalDateTime.now();
                if (tpl.getStartTime() != null && nowT.isBefore(tpl.getStartTime())) {
                    return fail(r, "券未到生效时间，不能核销");
                }
                if (tpl.getEndTime() != null && nowT.isAfter(tpl.getEndTime())) {
                    return fail(r, "券已过期，不能核销");
                }
                if (tpl.getThresholdAmount() != null && declaredAmount.compareTo(tpl.getThresholdAmount()) < 0) {
                    return fail(r, "未满足券门槛（满 " + tpl.getThresholdAmount() + " 元可用，本单实收 "
                            + declaredAmount + " 元）");
                }
                BigDecimal cpnAmt = couponDeduct(tpl, declaredAmount);
                if (cpnAmt == null) {
                    return fail(r, "该券类型（" + tpl.getCouponType() + "）不支持系统自动抵扣，"
                            + "请线下抵扣后按折后实收重新提交");
                }
                couponDeductAmt = cpnAmt;
            }
            if (balanceDeduct.signum() < 0) return fail(r, "余额抵扣金额不能为负");
            if (balanceDeduct.signum() > 0) {
                if (walletService == null || payMember == null) {
                    return fail(r, "查不到本店会员，不能用会员余额抵扣");
                }
                balanceDeduct = balanceDeduct.setScale(2, java.math.RoundingMode.HALF_UP);
                BigDecimal payableAfterCoupon = declaredAmount.subtract(couponDeductAmt);
                if (balanceDeduct.compareTo(payableAfterCoupon) > 0) {
                    return fail(r, "余额抵扣 " + balanceDeduct + " 元超过本单应收 " + payableAfterCoupon + " 元");
                }
                BigDecimal avail = BigDecimal.ZERO;
                if (walletRepo != null) {
                    MemberWallet w = walletRepo.findByMemberId(payMember.getId()).orElse(null);
                    if (w != null) {
                        avail = nvl(w.getCashBalance()).add(nvl(w.getBonusBalance()))
                                .subtract(nvl(w.getFrozenBalance())).max(BigDecimal.ZERO);
                    }
                }
                if (avail.compareTo(balanceDeduct) < 0) {
                    return fail(r, "会员余额不足（可用 " + avail + " 元，需 " + balanceDeduct + " 元），本单未创建");
                }
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> items = (List<Map<String, Object>>) pc.get("items");
            Map<String, Object> pkg = (Map<String, Object>) pc.get("package");
            Map<String, Object> rx = parseRx(d.getPrescription());

            // ===== 2026-12-30 自定义商品闭环（LC-PROD-KIND-1230）=====
            // AI 开单遇到商品库没有的货 → 自动建档进商品列表（标记待补全、禁止上架）
            // → 自动入门店仓 → 订单落库后自动出库，形成闭环。
            // 建档失败不阻塞开单：用户 2026-12-30 明确「手动开单和智能开单不受限制」，
            // 绝不能因为建档写库失败就把一笔真实成交拒掉。失败原因回给前端并记 warn。
            String orderNoForArchive = genOrderNo();
            List<Map<String, Object>> archived = archiveCustomProducts(
                    items, (Long) pc.get("factoryId"), storeId, orderNoForArchive);

            // ---- 算价与商品匹配已上移至 precheck()（2026-10-22 两段式改造）----
            // 原「第二步」整块（declaredAmount/fee、matchProduct 名称匹配、goodsTotal、
            // 第二道防线）全部迁入 precheck()，两段 confirm 共用，保证预览即所得。
            // 红线不变：实收 = 导购告知（draft.totalAmount，可被 body 覆盖值改写），
            // 商品资料价只进 total_amount 与明细，绝不反过来改实收。


            // ---- 第三步：统一赋值 + 落库（校验全过才动实体）----
            // 主商品列（frame_id/lens_id）保持手动开单位语义：镜架类进 frame 列、镜片类进 lens 列。
            // 多商品时各取第一个；套餐命中也照写（明细行才是完整商品构成）。
            Map<String, Object> frameItem = null, lensItem = null;
            for (Map<String, Object> it : items) {
                if ("FRAME".equals(it.get("type")) && frameItem == null) frameItem = it;
                if ("LENS".equals(it.get("type")) && lensItem == null) lensItem = it;
            }
            SpectacleOrder o = new SpectacleOrder();
            // 复用建档时生成的单号：自定义商品的 source_order_no 必须与正式订单同号，否则回溯不到是哪张单带进来的
            o.setOrderNo(orderNoForArchive);
            o.setStoreId(storeId);
            o.setOrderSource("AGENT");          // AI 开单与手动开的（GUIDE）区分开
            o.setChannelType("STORE");
            o.setOrderType("SPECTACLE");
            o.setStatus("PENDING");              // 待支付，不是 UNPAID（后台认不出那个值）
            o.setConsumerName(custName);
            o.setConsumerPhone(custPhone);
            o.setFrameName(frameItem != null ? (String) frameItem.get("name") : d.getFrameName());
            o.setFrameId(frameItem != null ? (Long) frameItem.get("productId") : d.getFrameId());
            // 商品单价（原价口径）：仅供明细行展示与对账，绝不参与实收计算。
            // 手动开单 createGuideOrder 同样是「明细价 = 原价、实收 = 折后+加工费」，
            // 二者本就不相等（差额即 o.discountAmount），此处与之一致。
            o.setFramePrice(frameItem != null ? (BigDecimal) frameItem.get("price") : nvl(d.getFramePrice()));
            o.setLensName(lensItem != null ? (String) lensItem.get("name") : d.getLensName());
            o.setLensId(lensItem != null ? (Long) lensItem.get("productId") : d.getLensId());
            o.setLensPrice(lensItem != null ? (BigDecimal) lensItem.get("price") : nvl(d.getLensPrice()));
            o.setProcessingFee(fee);
            // 实收 = 导购告知的金额，原样落库，不经任何折扣/算法改写
            o.setActualPayAmount(declaredAmount);
            // 原价合计（含加工费）：套餐命中 = 套餐价；否则 = 各商品零售价×数量之和。
            // 与手动开单同款语义：原价是"吊牌价"，实收是导购给的，差额即折扣。
            o.setTotalAmount(goodsTotal);
            // 折扣 = 原价 - 实收（导购给的相当于折扣时为正，否则为负——负数如实保留，
            // 不强行归零，否则对账时"原价与实收差多少"就查不出来了）
            o.setDiscountAmount(goodsTotal.subtract(declaredAmount));
            o.setOrderDate(java.time.LocalDateTime.now());
            // 取镜方式 + 收货地址（2026-10-22 拍照开单新增）：代发货/快递的地址已由
            // 预检 + 本处两道校验保证非空，这里直接落库。
            o.setPickupMethod(pmFinal);
            o.setShippingAddress(addrFinal.isEmpty() ? null : addrFinal);
            // 把 AI 原文摘录（含镜架共价均摊、运费分摊、单副金额构成）一并写入正式订单备注，
            // 便于在订单管理/明细里对照销货单核对金额，而不是只看到一行商品零售价。
            String draftReason = str(d.getRecommendReason());
            int exStart = draftReason.indexOf("原文摘录：");
            int exEnd = draftReason.indexOf("待复核/缺项：");
            String excerpt = (exStart >= 0 && exEnd > exStart)
                    ? draftReason.substring(exStart, exEnd).trim() : "";
            o.setNotes("AI 草稿 #" + d.getId() + " 确认生成"
                    + (pkg != null ? "（套餐：" + pkg.get("name") + "，套餐价 " + pkg.get("price") + " 元）" : "")
                    + (excerpt.isEmpty() ? "" : "；" + excerpt));
            if (staffId != null) {
                o.setStaffId(staffId);
                o.setStaffName(MerchantAppContext.currentRealName());
            }

            // 验光处置单：可空字段一律留 null，绝不用 0 或相邻值推算
            o.setLeftSph(dec(rx.get("leftSph")));
            o.setLeftCyl(dec(rx.get("leftCyl")));
            o.setLeftAxis(axis(rx.get("leftAxis")));
            // 瞳距：提示词模板输出单值 "pd"（双眼同瞳距，验光单只写 PD 时也填 pd），
            // 单眼 PD(R)/PD(L) 才给 leftPd/rightPd。落库「分眼优先、单值兜底」，
            // 单值时左右眼同值；否则草稿里的 PD 会在确认开单时静默丢失，配镜无瞳距无法加工。
            o.setLeftPd(leftPd(rx));
            o.setRightSph(dec(rx.get("rightSph")));
            o.setRightCyl(dec(rx.get("rightCyl")));
            o.setRightAxis(axis(rx.get("rightAxis")));
            o.setRightPd(rightPd(rx));

            // 第三道代发货/快递地址校验（建单前最后一关）：
            // 第一道在预检缺项清单（导购预览时就看到）、第二段在整单确认门禁（miss 非空即拒），
            // 这里是最后一关 —— 宁可炸掉返回错误，也绝不让无地址的代发货单落库。
            if (("AGENT_DELIVERY".equals(pmFinal) || "EXPRESS".equals(pmFinal)) && addrFinal.isEmpty()) {
                r.put("success", false);
                r.put("message", ("AGENT_DELIVERY".equals(pmFinal) ? "代发货" : "快递") + "必须填写收货地址，否则不许出单");
                return r;
            }

            orderRepo.save(o);

            // ---- 券核销 + 余额扣款（2026-10-22 接入）----
            // 顺序：先落订单拿到 id，再核销/扣款 —— 两者的账本都要记 orderId。
            // 任何一步失败都拒绝整单并置 rollback-only（订单虽已 save，但同事务回滚）。
            if (useCoupon != null) {
                int n = couponRecordRepo.redeem(useCoupon.getId(), payMember.getId(), storeId,
                        o.getId(), couponDeductAmt);
                if (n == 0) {
                    // 影响 0 行 = 券刚被别人核销 / 已过期，绝不继续出单
                    markRollback();
                    return fail(r, "券刚被其他设备核销或已失效，本单未创建，请刷新后重试");
                }
                // 模板已用数 +1：券「是否发完」靠它判断，不增会让限量券被超额核销。
                // 失败只告警不回滚 —— 券记录已核销，账在记录表上，模板计数是可重建的统计值。
                try {
                    couponRepo.incUsed(useCoupon.getCouponId());
                } catch (Exception ce) {
                    log.warn("[AI开单] 券模板已用数递增失败 couponId={}", useCoupon.getCouponId(), ce);
                }
            }
            if (balanceDeduct.signum() > 0) {
                boolean paidByWallet;
                try {
                    paidByWallet = walletService.pay(payMember.getId(), storeId, balanceDeduct, o.getId());
                } catch (Exception we) {
                    markRollback();
                    return fail(r, "余额扣款失败：" + we.getMessage() + "，本单未创建");
                }
                if (!paidByWallet) {
                    // 余额不足或被并发扣走：不静默转现金、不挂成待支付，直接拒单
                    markRollback();
                    return fail(r, "会员余额不足或已被其他设备扣走，本单未收成、未扣款");
                }
            }
            BigDecimal remainingPay = declaredAmount.subtract(couponDeductAmt).subtract(balanceDeduct);
            if (remainingPay.signum() < 0) remainingPay = BigDecimal.ZERO;
            boolean fullyDeducted = remainingPay.signum() == 0;
            if (fullyDeducted) {
                // 券 + 余额已把应收全额抵掉：钱已收齐，不该再出付款码，也不能留待支付死单
                o.setStatus("PAID");
                o.setPayTime(LocalDateTime.now());
                o.setPaymentMethod(payComposition(couponDeductAmt, balanceDeduct));
                orderRepo.save(o);
            }

            // ---- 同步前台订单 lc_order + 商品明细行 lc_order_item（跟手动开单 syncSiteOrder 一模一样）----
            // ★ 为什么必须双写：lc_order_item.order_id 指的是<b>前台订单 lc_order.id</b>，
            //   不是 lc_spectacle_order.id。两表各有独立自增序列，id 数值经常"看起来对得上"
            //   （生产 68 行明细：62 命中 lc_order、58 也巧合命中 lc_spectacle_order）——
            //   按错表挂会张冠李戴，越往后偏差越大。
            //   手动开单 createGuideOrder 一直是「先建同号 lc_order，再用其 id 挂明细」，
            //   AI 开单此前只写 lc_spectacle_order，前台/明细全缺，本轮补齐到同构。
            //   失败只记 warn 不阻断：钱的主链路（SpectacleOrder）已经落库，收款码照常出。
            Long siteOrderId = null;
            if (siteOrderRepo != null) {
                try {
                    Order so = new Order();
                    so.setOrderNo(o.getOrderNo());                  // 与配镜单同号，便于对账/回查
                    so.setSiteId(storeId);
                    so.setUserId(0L);
                    so.setPhone(o.getConsumerPhone());
                    so.setReceiverName(o.getConsumerName());
                    so.setShippingAddress(o.getShippingAddress());
                    so.setTotalAmount(nvl(o.getTotalAmount()));
                    so.setDiscountAmount(nvl(o.getDiscountAmount()));
                    // 状态跟随配镜单：券+余额全额抵扣时配镜单已置 PAID，
                    // 前台单若还硬写 PENDING，会出现「配镜单已收款、前台待支付」两套账。
                    so.setStatus(o.getStatus() != null ? o.getStatus() : "PENDING");
                    // 配送类型按取镜方式映射（手动开单 syncSiteOrder 恒写 offline 是既有行为，
                    // 不改它；AI 单按真实方式写，与 lc_order 表里 delivery/self_pickup 的既有口径一致）
                    so.setFulfillmentType("STORE_PICKUP".equals(pmFinal) ? "self_pickup" : "delivery");
                    so.setProcessingStatus(o.getProcessingStatus() != null ? o.getProcessingStatus() : "PENDING");
                    so.setPayTime(o.getPayTime());
                    so.setCreatedAt(java.time.LocalDateTime.now());
                    so.setUpdatedAt(java.time.LocalDateTime.now());
                    // 验光处置单：与 syncSiteOrder 同口径，只做 toString，空值不填
                    if (o.getRightSph() != null) so.setRSph(o.getRightSph().toString());
                    if (o.getRightCyl() != null) so.setRCyl(o.getRightCyl().toString());
                    if (o.getRightAxis() != null) so.setRAxis(o.getRightAxis().toString());
                    if (o.getLeftSph() != null) so.setLSph(o.getLeftSph().toString());
                    if (o.getLeftCyl() != null) so.setLCyl(o.getLeftCyl().toString());
                    if (o.getLeftAxis() != null) so.setLAxis(o.getLeftAxis().toString());
                    if (o.getLeftPd() != null) so.setPd(o.getLeftPd().toString());
                    siteOrderId = siteOrderRepo.save(so).getId();
                } catch (Exception se) {
                    log.warn("[AI开单] 同步前台订单失败（不影响开单）orderNo={}", o.getOrderNo(), se);
                }
            }
            r.put("orderNo", o.getOrderNo());
            r.put("siteOrderId", siteOrderId);

            // 明细行：挂 lc_order.id（不是配镜单 id）；逐商品一行（2026-10-22 起支持多商品），
            // 带商品 ID/数量/单价/小计/规格/材质/是否打折 —— 与手动开单结构一致，
            // 后台订单详情/对账能看到完整商品构成。
            // 2026-12-30 起自定义商品（productId 为 null）也写明细行：名称与单价照写，
            // 商品 id 留 null —— 事后可按名称对账补档，不再因为「库里没这款」整单开不出来。
            if (orderItemRepo != null && siteOrderId != null) {
                try {
                    for (Map<String, Object> it : items) {
                        OrderItem oi = new OrderItem();
                        oi.setOrderId(siteOrderId);
                        String type = (String) it.get("type");
                        Long pid = (Long) it.get("productId");
                        String pname = (String) it.get("name");
                        int qty = (Integer) it.get("qty");
                        BigDecimal price = (BigDecimal) it.get("price");
                        if ("LENS".equals(type)) {
                            oi.setItemType("LENS");
                            oi.setLensId(pid);
                            oi.setLensName(pname);
                        } else {
                            oi.setItemType("FRAME");
                            oi.setFrameId(pid);
                            oi.setFrameName(pname);
                            oi.setFrameImage((String) it.get("image"));
                        }
                        oi.setQuantity(qty);
                        oi.setPrice(price);
                        oi.setSubtotal(price.multiply(BigDecimal.valueOf(qty)));
                        oi.setMaterial((String) it.get("material"));
                        oi.setSpec((String) it.get("spec"));
                        oi.setColor((String) it.get("color"));   // 商品库无颜色字段，恒 null，不猜
                        oi.setIsDiscountable((Boolean) it.get("discountable"));
                        orderItemRepo.save(oi);
                    }
                } catch (Exception ie) {
                    // 明细行写失败不影响开单主流程（钱的事宁慢勿错，明细只是展示/对账）
                    log.warn("[AI开单] 订单#{} 商品明细行写入失败（不影响开单）", o.getId(), ie);
                }
            }

            // ===== 2026-12-30 自定义商品闭环 · 出库（LC-PROD-KIND-1230）=====
            // 建档时已自动入库 +qty；订单落库后按明细逐件出库 -qty，闭环完成。
            // 出库失败不阻塞开单：货已经给顾客了，账目差额由门店盘点纠正，只记 warn。
            if (!archived.isEmpty()) {
                String outOperator = MerchantAppContext.currentRealName();
                if (outOperator == null || outOperator.isEmpty()) outOperator = "AI开单";
                for (Map<String, Object> a : archived) {
                    try {
                        int q = 1;
                        for (Map<String, Object> it : items) {
                            if (a.get("productId") != null && a.get("productId").equals(it.get("productId"))) {
                                q = it.get("qty") instanceof Integer ? (Integer) it.get("qty") : 1;
                                break;
                            }
                        }
                        outboundStoreStock(storeId, (Long) a.get("productId"), (String) a.get("name"), q,
                                outOperator, "AI开单自动出库，订单号 " + o.getOrderNo());
                    } catch (Exception oe) {
                        log.warn("[AI开单] 自定义商品出库失败 productId={} orderNo={}",
                                a.get("productId"), o.getOrderNo(), oe);
                    }
                }
                // 回给前端：这些商品信息待补全，补全前不能上架商城
                r.put("archivedProducts", archived);
            }

            // ===== 2027-01-01 订单自动出库（LC-AUTO-OUTBOUND-0101）=====
            // AI 确认开单与手动开单同属「开单成功」触发点，统一走 AutoOutboundService：
            // 单据层按订单号幂等，明细层会自动排除上方 archived 自定义商品已扣的流水，
            // 不会二次扣减；异常只记 warn，绝不阻塞草稿回写与付款码返回。
            if (autoOutboundService != null) {
                try {
                    autoOutboundService.outbound(o, "AI开单", MerchantAppContext.currentRealName());
                } catch (Exception ae) {
                    log.warn("[AI开单] 自动出库失败但不阻塞开单 orderNo={}", o.getOrderNo(), ae);
                }
            }

            // ---- 草稿回写：整单确认留痕（2026-10-22）----
            // confirmed_by/confirmed_at 必须落库 —— 「整单确认」不能只靠前端弹窗，
            // 事后要能查清是谁在什么时候确认了这单。
            if (!ovName.isEmpty()) d.setCustomerName(ovName);
            if (!ovPhone.isEmpty()) d.setCustomerPhone(ovPhone);
            if (ovAmount != null) d.setTotalAmount(ovAmount);
            d.setDraftStatus("CONFIRMED");
            d.setFormalOrderId(o.getId());
            d.setPickupMethod(pmFinal);
            d.setShippingAddress(addrFinal.isEmpty() ? null : addrFinal);
            d.setPaymentMethod(paymentMethod.isEmpty() ? "WECHAT" : paymentMethod);
            d.setPackageId(pkg != null ? (Long) pkg.get("id") : null);
            d.setConfirmedBy(staffId);
            d.setConfirmedAt(java.time.LocalDateTime.now());
            d.setItemsJson(serializeItems(items));
            d.setUpdatedAt(java.time.LocalDateTime.now());

            // ---- 确认即出码（2026-10-22 闭环）----
            // 此前确认后只跳"待办"，收款要再调 /pay/native —— 那接口用 HttpSession 取身份，
            // App token 登录永远 401 → 草稿 pay_qr_code 全仓库无人写入（死字段）。
            // 现在建码失败不回滚订单（钱的事宁慢勿错），返回 payFailed 让店员重按"确认"补码。
            String codeUrl = null;
            if (!fullyDeducted) {
                // 出码金额 = 实收 − 券抵扣 − 余额抵扣（剩余应付），绝不能按实收全额出码 ——
                // 否则顾客扫码会把已经用券/余额抵过的钱再付一遍（多收）。
                codeUrl = ensurePayCode(d, o, storeId, r, remainingPay);
            }
            draftRepo.save(d);

            r.put("orderId", o.getId());
            r.put("actualPayAmount", o.getActualPayAmount());   // 实收总额（券/余额抵扣前的应收）
            r.put("couponDeduct", couponDeductAmt);             // 本单券抵扣
            r.put("balanceDeduct", balanceDeduct);              // 本单余额抵扣
            r.put("payableAmount", remainingPay);               // 还需扫码支付的金额
            r.put("orderStatus", o.getStatus());
            r.put("goodsTotal", goodsTotal);
            r.put("itemCount", items.size());
            if (pkg != null) r.put("package", pkg);
            if (fullyDeducted) {
                r.put("paidByDeduction", true);
                r.put("message", "券与余额已全额抵扣实收 " + declaredAmount + " 元，本单已收款，无需扫码");
            } else if (codeUrl != null) {
                r.put("codeUrl", codeUrl);
                r.put("message", "订单已生成，还需扫码支付 " + remainingPay + " 元"
                        + (couponDeductAmt.signum() > 0 ? "（券已抵 " + couponDeductAmt + " 元）" : "")
                        + (balanceDeduct.signum() > 0 ? "（余额已抵 " + balanceDeduct + " 元）" : ""));
            } else {
                r.put("payFailed", true);
                r.put("message", "订单已生成，但付款码生成失败——请点击「确认开单」重试补码，订单不会重复创建");
            }
        } catch (Exception e) {
            // 异常被吞成 success=false 时，Spring 不会自动回滚 —— 显式标记
            markRollback();
            log.error("[AI开单] 确认失败 draft={}", body.get("draftId"), e);
            r.put("success", false);
            r.put("message", "确认失败：" + e.getMessage());
        }
        return r;
    }

    // ============================================================
    // 拍照按编码开单 · 统一预检（2026-10-22 两段式确认的核心）
    // ============================================================
    /**
     * 把「待确认单」需要的全部信息一次算齐：商品（按编码/名称）、套餐优先、可用券、余额、缺项。
     *
     * <p><b>为什么两段 confirm 共用它</b>：导购在预览层看到的内容必须与最终建单的内容一致，
     * 否则会出现「预览说套餐价 450、建单却按 486」——预览即所得，同一方法同一结果。</p>
     *
     * <p><b>只读 + 纯计算，不写任何表</b>。导购补的信息（姓名/手机/实收）以参数传入，
     * 由调用方在全部校验通过后才赋值回草稿 —— 本类铁律「先全量校验、再统一赋值」。</p>
     *
     * <p><b>宁缺勿错</b>：编码查不到商品 → 进 unmatchedCodes 告知导购，不猜、不阻塞开单；
     * 名称匹配多个命中 → 不猜；套餐多个候选 → 要导购显式选。</p>
     */
    private Map<String, Object> precheck(AiSalesAgentOrderDraft d, Long storeId,
                                         String ovName, String ovPhone, BigDecimal ovAmount,
                                         String pickupMethod, String shippingAddress,
                                         Long packageIdSel) {
        Map<String, Object> out = new LinkedHashMap<>();
        List<String> miss = new ArrayList<>();

        // ---- 覆盖值优先（导购在待确认单上补的），取不到才用草稿原值 ----
        String custName = ovName.isEmpty() ? str(d.getCustomerName()) : ovName;
        String custPhone = ovPhone.isEmpty() ? str(d.getCustomerPhone()) : ovPhone;
        BigDecimal declared = ovAmount != null ? ovAmount : nvl(d.getTotalAmount());
        BigDecimal fee = nvl(d.getProcessingFee());
        String pm = pickupMethod.isEmpty() ? str(d.getPickupMethod()) : pickupMethod;
        if (pm.isEmpty()) pm = "STORE_PICKUP";   // 默认到店自取：无需地址、不构成缺项
        String addr = shippingAddress.isEmpty() ? str(d.getShippingAddress()) : shippingAddress;

        // ---- 本店商家商品池（口径同手动开单 search-json：ACTIVE、排除 mall_only）----
        Long factoryId = null;
        if (storeRepo != null) {
            try {
                Store st = storeRepo.findById(storeId).orElse(null);
                if (st != null) factoryId = st.getFactoryId();
            } catch (Exception se) {
                log.warn("[AI开单] 查门店商家归属失败 storeId={}", storeId, se);
            }
        }
        List<MerchantProduct> pool = new java.util.ArrayList<>();
        if (productRepo != null && factoryId != null) {
            for (MerchantProduct p : productRepo.findByFactoryVisibleToStore(factoryId, storeId)) {
                if (p.getName() == null) continue;
                if (p.getStatus() != null && !"ACTIVE".equals(p.getStatus())) continue;
                if ("mall_only".equals(p.getGoodsScope())) continue;
                pool.add(p);
            }
        }

        // ---- items 解析：优先 items_json（拍照认的编码），旧草稿/编造编码退化为 frameName/lensName ----
        List<Map<String, Object>> items = new java.util.ArrayList<>();
        List<String> unmatched = new ArrayList<>();
        boolean hasItems = false;
        String itemsJson = d.getItemsJson();
        // 坑 2026-12-30-20：手写销货单上模型编造 LC-001 → 直接命中商品库 288 元商品，
        // 把单据上已识别正确的 42 元镜架价整行覆盖。判为编造编码时走名称/自定义商品路径。
        if (fabricatedCodeItems(itemsJson, d, pool)) {
            log.warn("[AI开单] 草稿#{} items_json 含与草稿品名不符的编造编码，忽略并按单据品名/单价重建：{}",
                    d.getId(), itemsJson);
            itemsJson = null;
        }
        if (itemsJson != null && !itemsJson.trim().isEmpty() && !itemsJson.trim().equals("[]")) {
            try {
                com.fasterxml.jackson.databind.JsonNode arr = objectMapper.readTree(itemsJson);
                if (arr.isArray()) {
                    for (com.fasterxml.jackson.databind.JsonNode n : arr) {
                        String code = n.path("code").asText("").trim();
                        int qty = Math.max(1, n.path("qty").asInt(1));
                        if (code.isEmpty()) continue;
                        hasItems = true;
                        MerchantProduct p = resolveProduct(pool, code);
                        if (p == null) {
                            unmatched.add(code);
                            // 名称型条目（buildDraftData 由 frameName/lensName 合成，不是 LC- 编码）：
                            // 商品库无此货时按自定义商品建行，单价取草稿里 AI 从单据读到的单价；
                            // 真编码（LC-数字）查不到绝不猜，仍只报 unmatched，由导购核对。
                            if (!code.matches("(?i)LC-\\d+")) {
                                boolean lens = nameLooksLens(code)
                                        || nameOverlap(normProductName(code), normProductName(str(d.getLensName())));
                                BigDecimal unitPrice = lens ? nvl(d.getLensPrice()) : nvl(d.getFramePrice());
                                items.add(buildCustomItem(code, lens ? "LENS" : "FRAME", unitPrice));
                            }
                            continue;
                        }
                        items.add(buildItem(code, p, isLensProduct(p) ? "LENS" : "FRAME", qty));
                    }
                }
            } catch (Exception e) {
                log.warn("[AI开单] 草稿#{} items_json 解析失败，退化为名称匹配：{}", d.getId(), itemsJson, e);
            }
        }
        if (!hasItems) {
            // 旧格式草稿（只有 frameName/lensName 两个字符串）：按名称匹配，行为与上轮一致
            MerchantProduct fp = matchByName(pool, d.getFrameName());
            if (fp != null) items.add(buildItem(d.getFrameName(), fp, isLensProduct(fp) ? "LENS" : "FRAME", 1));
            else if (!str(d.getFrameName()).isEmpty()) {
                // 2026-12-30：商品库没有这款镜架时不再阻塞开单，改按「自定义商品」建行。
                // 眼镜店大量镜架不在系统商品库里（生产实测：单据上的 1015 C1 / 1008 C2 / 轻松控
                // 在门店 1 的 34 款商品池里一个都没有），原先一律进 unmatched → items 为空 →
                // 缺项「商品（编码未识别或商品库无此货）」→ AI 拍完照还得手工重选，等于白拍。
                // 价格取草稿里 AI 从单据读到的单价（可能是 0），绝不猜、绝不按商品库同类商品估。
                items.add(buildCustomItem(str(d.getFrameName()), "FRAME", nvl(d.getFramePrice())));
                unmatched.add(str(d.getFrameName()));
            }
            MerchantProduct lp = matchByName(pool, d.getLensName());
            if (lp != null) items.add(buildItem(d.getLensName(), lp, isLensProduct(lp) ? "LENS" : "FRAME", 1));
            else if (!str(d.getLensName()).isEmpty()) {
                items.add(buildCustomItem(str(d.getLensName()), "LENS", nvl(d.getLensPrice())));
                unmatched.add(str(d.getLensName()));
            }
        }

        // ---- 套餐优先：识别商品与套餐子商品<b>严格相等</b>（且每件各 1 件）才命中 ----
        // 套餐表只存商品 id 数组（无数量字段）→ 套餐语义恒为「每件各 1 件」。
        // 所以必须同时满足：① 商品集合与套餐集合严格相等；② 每件数量都是 1。
        // 为什么加第②条：买 2 副同款镜架时集合仍然相等，但套餐只含 1 副 ——
        // 按套餐价收会少收一副的钱（资损）。多数量订单按散件计价，宁不少收。
        // 多候选全部列出让导购选（价低不自动选 —— 选哪款是业务决策，不是系统决策）。
        List<Map<String, Object>> candidates = new java.util.ArrayList<>();
        if (packageRepo != null && !items.isEmpty()) {
            java.util.Set<Long> ids = new java.util.LinkedHashSet<>();
            boolean allQtyOne = true;
            // 含自定义商品（productId 为 null）时一律不参与套餐匹配：
            // 套餐按商品 id 严格相等判定，null 进去既可能 NPE 也可能凑出假命中，
            // 按套餐价收会少收钱（资损）。自定义商品一律按散件计价。
            boolean allMatched = true;
            for (Map<String, Object> it : items) {
                Long pid = (Long) it.get("productId");
                if (pid == null) { allMatched = false; break; }
                ids.add(pid);
                if ((Integer) it.get("qty") != 1) allQtyOne = false;
            }
            if (allQtyOne && allMatched) {
                for (PrescriptionPackage p : packageRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "ACTIVE")) {
                    java.util.Set<Long> ps = parseProductIds(p.getProductIds());
                    if (ps.isEmpty() || !ps.equals(ids)) continue;
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", p.getId());
                    m.put("name", p.getPackageName());
                    m.put("price", nvl(p.getPrice()));
                    BigDecimal sum = BigDecimal.ZERO;
                    for (Map<String, Object> it : items) {
                        sum = sum.add(((BigDecimal) it.get("price")).multiply(BigDecimal.valueOf((Integer) it.get("qty"))));
                    }
                    m.put("sumOfParts", sum);
                    m.put("saving", sum.subtract(nvl(p.getPrice())));   // 负数=套餐比散件贵，如实显示
                    candidates.add(m);
                }
            }
        }
        Map<String, Object> pkg = null;
        if (packageIdSel != null) {
            for (Map<String, Object> c : candidates) {
                if (packageIdSel.equals(c.get("id"))) { pkg = c; break; }
            }
        }
        if (pkg == null && candidates.size() == 1) pkg = candidates.get(0);

        // ---- 缺项清单（能自动确定的不问，无法确定的一项都不猜）----
        if (custName.isEmpty()) miss.add("姓名");
        if (custPhone.isEmpty()) miss.add("手机号");
        if (!hasRx(parseRx(d.getPrescription()))) miss.add("验光处置单");
        if (items.isEmpty()) miss.add("商品（编码未识别或商品库无此货）");
        if (declared.compareTo(BigDecimal.ZERO) <= 0) miss.add("实收金额（须大于 0）");
        if (!storeId.equals(d.getStoreId())) miss.add("草稿不属于本店");
        if (!"PENDING".equals(d.getDraftStatus())) miss.add("草稿已处理过");
        // 代发货/快递：地址必填（用户 2026-10-22 硬约束「代发货一定要求有地址」）
        if ("AGENT_DELIVERY".equals(pm) || "EXPRESS".equals(pm)) {
            if (addr.isEmpty()) miss.add("收货地址（" + ("AGENT_DELIVERY".equals(pm) ? "代发货" : "快递") + "必填）");
        }
        // 多个套餐都能凑成 → 必须导购显式选，不默认
        if (candidates.size() > 1 && pkg == null) miss.add("选择套餐（命中 " + candidates.size() + " 个，请指定）");

        // ---- 计价：套餐价优先，否则商品零售价合计；都拿不到就退化为实收 ----
        BigDecimal goodsTotal;
        if (pkg != null) {
            goodsTotal = (BigDecimal) pkg.get("price");
        } else {
            goodsTotal = BigDecimal.ZERO;
            for (Map<String, Object> it : items) {
                goodsTotal = goodsTotal.add(((BigDecimal) it.get("price")).multiply(BigDecimal.valueOf((Integer) it.get("qty"))));
            }
        }
        goodsTotal = goodsTotal.add(fee);

        // ---- 会员/可用券/余额（按手机号查；只读展示，本期不核销不扣款）----
        Map<String, Object> member = null;
        List<Map<String, Object>> coupons = new java.util.ArrayList<>();
        Map<String, Object> balance = new LinkedHashMap<>();
        balance.put("hasWallet", false);
        balance.put("cash", BigDecimal.ZERO);
        balance.put("bonus", BigDecimal.ZERO);
        balance.put("frozen", BigDecimal.ZERO);
        balance.put("available", BigDecimal.ZERO);
        if (memberRepo != null && !custPhone.isEmpty()) {
            try {
                StoreMember m = memberRepo.findByStoreIdAndPhone(storeId, custPhone).orElse(null);
                if (m != null) {
                    member = new LinkedHashMap<>();
                    member.put("id", m.getId());
                    member.put("name", MemberNames.of(m));   // MEMBER-NAME-003：四级降级，避免显示 LensCabin会员XXXX
                    member.put("phone", custPhone);
                    member.put("level", str(m.getMemberLevel()));
                    member.put("points", m.getPoints());
                    // 可用券：会员手里 AVAILABLE 的券 × 模板在有效期 × 未发完 × 满门槛
                    if (couponRecordRepo != null && couponRepo != null) {
                        LocalDateTime now = LocalDateTime.now();
                        for (CouponRecord cr : couponRecordRepo.findByMemberIdOrderByClaimedAtDesc(m.getId())) {
                            if (!"AVAILABLE".equals(cr.getStatus())) continue;
                            Coupon c = couponRepo.findById(cr.getCouponId()).orElse(null);
                            if (c == null || !"ACTIVE".equals(c.getStatus())) continue;
                            if (c.getStartTime() != null && now.isBefore(c.getStartTime())) continue;
                            if (c.getEndTime() != null && now.isAfter(c.getEndTime())) continue;
                            if (c.getUsedQuantity() >= c.getTotalQuantity()) continue;
                            if (c.getThresholdAmount() != null && declared.compareTo(c.getThresholdAmount()) < 0) continue;
                            Map<String, Object> cm = new LinkedHashMap<>();
                            // ★ id 是券<b>模板</b> id，用于展示；核销必须用 recordId（领券记录 id）——
                            //   两者是不同表的自增主键，拿模板 id 去核销会核销到别人的券/核销不到。
                            cm.put("id", c.getId());
                            cm.put("recordId", cr.getId());
                            cm.put("title", str(c.getTitle()));
                            cm.put("couponType", str(c.getCouponType()));
                            cm.put("discountAmount", c.getDiscountAmount());
                            cm.put("discountRate", c.getDiscountRate());
                            cm.put("thresholdAmount", c.getThresholdAmount());
                            // 系统可抵金额：只认「满减/无门槛立减」两种能算准钱的类型。
                            // DISCOUNT（折扣）/FREE_SERVICE/CATEGORY 的面额依赖商品范围与折扣算法，
                            // 算错就是多收或少收，一律返回 null → 前端只展示、不做系统抵扣（线下按门店规则）。
                            cm.put("deduct", couponDeduct(c, declared));
                            coupons.add(cm);
                        }
                    }
                    // 余额：可用 = cash + bonus - frozen（与 MemberWallet 既有口径一致）
                    if (walletRepo != null) {
                        MemberWallet w = walletRepo.findByMemberId(m.getId()).orElse(null);
                        if (w != null) {
                            BigDecimal cash = nvl(w.getCashBalance());
                            BigDecimal bonus = nvl(w.getBonusBalance());
                            BigDecimal frozen = nvl(w.getFrozenBalance());
                            balance.put("hasWallet", true);
                            balance.put("cash", cash);
                            balance.put("bonus", bonus);
                            balance.put("frozen", frozen);
                            balance.put("available", cash.add(bonus).subtract(frozen).max(BigDecimal.ZERO));
                        }
                    }
                }
            } catch (Exception e) {
                // 券/余额查失败不阻塞开单：只是待确认单上少两块信息，导购可线下核实
                log.warn("[AI开单] 查会员/券/余额失败 phone={}", custPhone, e);
            }
        }

        out.put("customerName", custName);
        out.put("customerPhone", custPhone);
        out.put("declaredAmount", declared);
        out.put("fee", fee);
        out.put("pickupMethod", pm);
        out.put("shippingAddress", addr);
        out.put("items", items);
        out.put("unmatchedCodes", unmatched);
        // 2026-12-30（LC-PROD-KIND-1230）：自定义商品建档要用商家 id，precheck 已经查过，
        // 回传给 confirm 复用，避免第二段再查一次门店。
        out.put("factoryId", factoryId);
        out.put("package", pkg);
        out.put("packageCandidates", candidates);
        out.put("goodsTotal", goodsTotal);
        out.put("missing", miss);
        out.put("member", member);
        out.put("coupons", coupons);
        out.put("balance", balance);
        return out;
    }

    /**
     * 券的系统抵扣金额：只对「满减 / 无门槛立减」返回数值，其它类型返回 null。
     *
     * <p>为什么不给折扣券算金额：{@code DISCOUNT} 依赖 {@code discountRate} 的基准口径
     * （0.8 是 8 折还是 80%？）与 {@code applicableScope}（全场/品类/指定商品）的组合，
     * 算错一次就是多收或少收真金白银。宁可在待确认单上显示「该券需线下按门店规则抵扣」，
     * 也不猜金额（规矩 134：价格口径宁可按高价，不可少收）。</p>
     *
     * <p>抵扣上限夹到应收金额：券面 100 而应收 60 时只抵 60，绝不产生负收款。</p>
     */
    private BigDecimal couponDeduct(Coupon c, BigDecimal declared) {
        if (c == null) return null;
        String t = c.getCouponType() == null ? "" : c.getCouponType().trim().toUpperCase();
        BigDecimal amt = null;
        if ("FULL_REDUCTION".equals(t) || "NO_THRESHOLD".equals(t)) {
            amt = c.getDiscountAmount();
        }
        if (amt == null || amt.compareTo(BigDecimal.ZERO) <= 0) return null;
        if (declared != null && declared.compareTo(BigDecimal.ZERO) > 0 && amt.compareTo(declared) > 0) {
            amt = declared;
        }
        return amt.setScale(2, java.math.RoundingMode.HALF_UP);
    }

    /** 统一失败返回：不抛异常（本方法已把异常全 catch，抛了也不回滚），写过的表另调 {@link #markRollback()} */
    private Map<String, Object> fail(Map<String, Object> r, String msg) {
        r.put("success", false);
        r.put("message", msg);
        return r;
    }

    /**
     * 标记当前事务回滚。
     *
     * <p><b>为什么必须显式标记</b>：confirm() 整段包在 try/catch 里，catch 会把异常吞成
     * {@code success=false}。Spring 的 {@code @Transactional} 只对「抛出的异常」回滚，
     * 吞掉之后事务照常提交 —— 于是「券没核销成、订单却建了」或「余额没扣、单已出」。
     * 这里用 setRollbackOnly 让"返回错误"与"数据回滚"两件事同时成立。</p>
     */
    private void markRollback() {
        try {
            org.springframework.transaction.interceptor.TransactionAspectSupport
                    .currentTransactionStatus().setRollbackOnly();
        } catch (Exception ignore) {
            // 无活动事务（单测直调/未来去掉注解）：忽略，不影响返回
        }
    }

    /** 解析 id：空串/"null"/0/负数一律视为「没选」，不抛异常打断开单 */
    private Long parseIdOrNull(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return null;
        try {
            long n = Long.parseLong(s);
            return n > 0 ? n : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 解析金额：空/非数字按 0（券与余额都是可选项，脏值不该炸掉整单，但负数会在调用处被拒） */
    private BigDecimal parseMoney(Object v) {
        if (v == null) return BigDecimal.ZERO;
        String s = String.valueOf(v).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) return BigDecimal.ZERO;
        try {
            return new BigDecimal(s);
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }

    /** 支付构成落到 payment_method：对账时要能一眼看出钱从哪儿来 */
    private String payComposition(BigDecimal coupon, BigDecimal balance) {
        boolean c = coupon != null && coupon.signum() > 0;
        boolean b = balance != null && balance.signum() > 0;
        if (c && b) return "COMBINED";
        if (c) return "COUPON";
        if (b) return "BALANCE";
        return "WECHAT";
    }

    /**
     * 该单还需扫码支付多少 = 实收 − 券已核销 − 余额已扣。
     *
     * <p><b>为什么回查账本而不是读请求参数</b>：确认是幂等的（重复点「确认开单」走补码分支），
     * 补码时请求里可能没带 couponRecordId/balanceAmount。账本（券记录 + 钱包流水）是唯一事实来源，
     * 回查才既不多收、也不重复扣。</p>
     *
     * <p>查账异常时返回 0（不出码）而不是全款 —— 宁可让店员看到"已抵扣"去核实，
     * 也不能按全额出码把已抵扣的钱再收一遍。</p>
     */
    private BigDecimal remainingPayable(SpectacleOrder o) {
        BigDecimal total = nvl(o.getActualPayAmount());
        BigDecimal deducted = BigDecimal.ZERO;
        try {
            if (couponRecordRepo != null && o.getId() != null) {
                BigDecimal c = couponRecordRepo.sumUsedAmountByOrderId(o.getId());
                if (c != null) deducted = deducted.add(c);
            }
            if (walletTxRepo != null && o.getId() != null) {
                for (WalletTransaction tx : walletTxRepo.findBySourceOrderIdAndTxType(o.getId(), "CONSUME")) {
                    if (tx.getAmount() != null) deducted = deducted.add(tx.getAmount());
                }
            }
        } catch (Exception e) {
            log.error("[AI开单] 查订单已抵扣金额失败，为防多收暂不出码 orderId={}", o.getId(), e);
            return BigDecimal.ZERO;
        }
        BigDecimal rest = total.subtract(deducted);
        return rest.signum() < 0 ? BigDecimal.ZERO : rest;
    }

    /** 商品类型判定（三级）：明确 LENS → 镜片；明确非镜片（FRAME/FINISHED/…）→ 镜架；
     *  type 为空字符串 → 名称兜底。生产实测 11 个 ACTIVE 商品有 10 个 type=''，
     *  严格按常量判会把镜片全漏进镜架池（见踩坑日志 2026-10-22-21）。 */
    private boolean isLensProduct(MerchantProduct p) {
        String pt = p.getType() == null ? "" : p.getType().trim().toUpperCase();
        if (MerchantProduct.TYPE_LENS.equals(pt)) return true;
        if (pt.isEmpty()) return nameLooksLens(p.getName());
        return false;
    }

    /**
     * 名称判是否镜片（type 为空时的兜底）：<b>先排除、再白名单</b>。
     * 不能只看"镜"字 —— 「验光检查」「镜盒」「镜布」「太阳镜」「镜腿」全都含"镜"，
     * 用 contains("镜") 会把它们全判成镜片（本地 20 例边界验证过）。
     */
    private boolean nameLooksLens(String nm) {
        if (nm == null) return false;
        String s = nm.trim();
        if (s.isEmpty()) return false;
        if (s.contains("镜片") || s.contains("镜架")) return s.contains("镜片") && !s.contains("镜架");
        if (s.contains("隐形") || s.contains("护理液") || s.contains("美瞳")) return true;
        if (s.contains("眼镜") || s.contains("墨镜") || s.contains("太阳镜")
                || s.contains("镜框") || s.contains("镜盒") || s.contains("镜布")
                || s.contains("镜链") || s.contains("镜腿")) return false;
        return s.contains("老花镜") || s.contains("远视镜") || s.contains("近视镜")
                || s.contains("护目镜") || s.contains("夜视镜");
    }

    /**
     * 识别「模型在手写真单据上编造的 LC- 编码」（坑 2026-12-30-20）。
     *
     * <p>手写销货单/便签上并没有商品编码，模型照抄输出模板凭空给一个 LC-001，
     * precheck 见 items_json 非空就直接按编码查商品，把草稿里已经读对的 42 元镜架价
     * 覆盖成商品库里另一款 288 元商品的零售价，商品明细与实收完全对不上。
     * 判据（保守，避免误伤真实拍标签识别）：
     * ① items 中出现 LC-数字编码，且命中的商品名与草稿 frameName/lensName 均无 3 字以上重合 → 编造；
     * ② LC- 编码在商品池查不到 → 不可信；
     * ③ items 里放的是名称（非 LC- 编码）→ 不触发，走原有名称匹配逻辑。</p>
     */
    private boolean fabricatedCodeItems(String itemsJson, AiSalesAgentOrderDraft d, List<MerchantProduct> pool) {
        if (itemsJson == null || itemsJson.trim().isEmpty() || itemsJson.trim().equals("[]")) return false;
        try {
            com.fasterxml.jackson.databind.JsonNode arr = objectMapper.readTree(itemsJson);
            if (!arr.isArray() || arr.size() == 0) return false;
            String fn = normProductName(str(d.getFrameName()));
            String ln = normProductName(str(d.getLensName()));
            for (com.fasterxml.jackson.databind.JsonNode n : arr) {
                String code = n.path("code").asText("").trim();
                if (!code.matches("(?i)LC-\\d+")) continue;
                MerchantProduct p = resolveProduct(pool, code);
                if (p == null || p.getName() == null) return true;
                String pn = normProductName(p.getName());
                if (!nameOverlap(pn, fn) && !nameOverlap(pn, ln)) return true;
            }
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /** 名称归一：只留中文/字母/数字，用于判断商品名是否与单据品名同源 */
    private String normProductName(String s) {
        return s == null ? "" : s.replaceAll("[^\\p{L}\\p{N}]", "").toLowerCase();
    }

    /** 两个归一名称是否存在 ≥3 字符连续公共子串（或互相包含） */
    private boolean nameOverlap(String a, String b) {
        if (a == null || b == null || a.length() < 3 || b.length() < 3) return false;
        if (a.contains(b) || b.contains(a)) return true;
        for (int i = 0; i <= a.length() - 3; i++) {
            String sub = a.substring(i, i + 3);
            if (b.contains(sub)) return true;
        }
        return false;
    }

    /**
     * 按编码查商品：先 productNo（11/11 商品有值，可靠），再 productCode（仅 5/11 有值，兜底）；
     * 都查不到 → 按名称匹配（旧草稿 items 里放的是名称，走这条；大小写不敏感）。
     */
    private MerchantProduct resolveProduct(List<MerchantProduct> pool, String codeOrName) {
        if (codeOrName == null || codeOrName.trim().isEmpty()) return null;
        String kw = codeOrName.trim();
        for (MerchantProduct p : pool) {
            if (kw.equalsIgnoreCase(str(p.getProductNo()))) return p;
        }
        for (MerchantProduct p : pool) {
            if (kw.equalsIgnoreCase(str(p.getProductCode()))) return p;
        }
        return matchByName(pool, kw);
    }

    /** 按名称匹配商品：名称自身判镜架/镜片池（不跨池），精确相等优先，唯一包含才采用，多命中不猜 */
    private MerchantProduct matchByName(List<MerchantProduct> pool, String name) {
        if (name == null || name.trim().isEmpty()) return null;
        String kw = name.trim().toLowerCase();
        boolean wantLens = nameLooksLens(name);
        List<MerchantProduct> hits = new java.util.ArrayList<>();
        for (MerchantProduct p : pool) {
            if (p.getName() == null) continue;
            if (isLensProduct(p) != wantLens) continue;   // 不跨池匹配
            String pn = p.getName().trim().toLowerCase();
            if (pn.equals(kw) || pn.contains(kw) || kw.contains(pn)) hits.add(p);
        }
        for (MerchantProduct p : hits) {
            if (p.getName().trim().toLowerCase().equals(kw)) return p;
        }
        return hits.size() == 1 ? hits.get(0) : null;
    }

    /** 组装一条商品行（只放基础类型，响应可安全 JSON 序列化；不带实体引用） */
    private Map<String, Object> buildItem(String code, MerchantProduct p, String type, int qty) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", code);
        m.put("productId", p.getId());
        m.put("name", p.getName());
        m.put("type", type);
        m.put("qty", qty);
        m.put("price", nvl(p.getRetailPrice()));
        m.put("spec", specOf(p));
        m.put("material", str(p.getMaterial()).isEmpty() ? null : p.getMaterial());
        m.put("color", null);   // 商品库没有颜色字段：列已加（lc_order_item.color），有数据源前恒 null，不猜
        // 是否打折取 not_discountable 的反值；该列生产全为 NULL（实体默认 false）→ 一律可打折
        m.put("discountable", !Boolean.TRUE.equals(p.getNotDiscountable()));
        m.put("image", p.getMainImage());
        m.put("matched", true);
        return m;
    }

    /**
     * 组装一条「商品库没有」的自定义商品行（2026-12-30 新增）。
     *
     * <p>为什么需要：AI 从销货单读到的镜架/镜片大量不在门店商品库里（生产实测门店 1 的 34 款
     * 商品池里没有单据上的 1015 C1 / 1008 C2 / 轻松控）。原先这类名称一律进 unmatchedCodes，
     * items 为空 → 缺项「商品（编码未识别或商品库无此货）」→ 整单开不出来，
     * 导购拍完照还得手工重选商品，AI 只省了抄处方这一步。</p>
     *
     * <p>红线：价格只取草稿里 AI 从单据读到的单价（没有就是 0），<b>绝不按商品库同类商品估算</b>；
     * productId 为 null，明细行照写名称与单价，事后可按名称对账补档。</p>
     */
    private Map<String, Object> buildCustomItem(String name, String type, BigDecimal price) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("code", name);
        m.put("productId", null);
        m.put("name", name);
        m.put("type", type);
        m.put("qty", 1);
        m.put("price", nvl(price));
        m.put("spec", null);
        m.put("material", null);
        m.put("color", null);
        m.put("discountable", Boolean.TRUE);
        m.put("image", null);
        m.put("matched", false);   // 前端据此提示「商品库无此货，按自定义商品开单」
        return m;
    }

    /* ======================================================================
     * 2026-12-30 自定义商品闭环（LC-PROD-KIND-1230）
     * 用户口径：自定义商品自动入库，开单后自动出库，完成闭环；
     *          使用结束后没补全信息，不能在商城上架。
     * ====================================================================== */

    /**
     * 自定义商品自动建档 + 自动入门店仓。
     *
     * <p>对 items 里每一条 {@code productId == null} 的自定义商品：</p>
     * <ol>
     *   <li>按「本商家 + 名称完全相同」查已有商品，命中就复用，绝不建重复档；</li>
     *   <li>没有则新建 {@code lc_merchant_product}：{@code status=INACTIVE}、
     *       {@code infoIncomplete=true}、{@code sourceOrderNo=本单号} ——
     *       待补全的商品<b>禁止上架商城</b>（三处写入口都已加闸门）；</li>
     *   <li>回填 item 的 productId，明细行与订单主商品列从此挂真实商品 id；</li>
     *   <li>自动入门店仓 {@code lc_store_frame_inventory} +qty，并写 {@code lc_store_inventory_log} 流水。</li>
     * </ol>
     *
     * <p><b>失败不阻塞开单</b>：用户 2026-12-30 明确「手动开单和智能开单不受限制」。
     * 建档写库失败时只记 warn 并把原因回给前端，绝不把一笔真实成交拒掉。</p>
     *
     * @return 本次建档成功的商品（供前端提示「去补全」）；失败时为空列表
     */
    private List<Map<String, Object>> archiveCustomProducts(List<Map<String, Object>> items,
                                                            Long factoryId, Long storeId, String orderNo) {
        List<Map<String, Object>> archived = new java.util.ArrayList<>();
        if (items == null || productRepo == null || factoryId == null) return archived;
        String operator = MerchantAppContext.currentRealName();
        if (operator == null || operator.isEmpty()) operator = "AI开单";

        for (Map<String, Object> it : items) {
            if (it.get("productId") != null) continue;              // 已是商品库真实商品，跳过
            String name = str(it.get("name"));
            if (name.isEmpty()) continue;
            try {
                // ① 同名复用：本商家下名称完全相同就复用，避免每次开单都建一条重复档
                MerchantProduct p = null;
                for (MerchantProduct c : productRepo.findByFactoryVisibleToStore(factoryId, storeId)) {
                    if (name.equals(str(c.getName()))) { p = c; break; }
                }
                boolean created = false;
                if (p == null) {
                    p = new MerchantProduct();
                    p.setFactoryId(factoryId);
                    // 2027-01-01 门店隔离：AI 开单自定义商品归属当前门店，其它门店不可见
                    p.setSourceStoreId(storeId);
                    // 类型按草稿给的口径落：镜架/镜片；拿不到就 OTHER，绝不猜成镜架
                    String t = str(it.get("type"));
                    p.setType("LENS".equals(t) ? MerchantProduct.TYPE_LENS
                            : ("FRAME".equals(t) ? MerchantProduct.TYPE_FRAME : MerchantProduct.TYPE_OTHER));
                    p.setName(name);
                    p.setRetailPrice(nvl((BigDecimal) it.get("price")));
                    // 关键：待补全的商品绝不能进商城。status=INACTIVE + infoIncomplete=true 双保险。
                    p.setStatus("INACTIVE");
                    p.setInfoIncomplete(Boolean.TRUE);
                    p.setSourceOrderNo(orderNo);
                    p.setStock(0);
                    productRepo.save(p);
                    created = true;
                }
                Long pid = p.getId();
                if (pid == null) continue;
                // ② 回填真实商品 id：明细行与订单主商品列从此挂得上
                it.put("productId", pid);
                it.put("archived", Boolean.TRUE);

                // ③ 自动入门店仓 + 写流水（库存记在门店仓，用户 2026-12-30 选定）
                int qty = it.get("qty") instanceof Integer ? (Integer) it.get("qty") : 1;
                inboundStoreStock(storeId, pid, name, qty, operator,
                        "AI开单自定义商品自动入库，单号 " + orderNo);

                Map<String, Object> a = new LinkedHashMap<>();
                a.put("productId", pid);
                a.put("name", name);
                a.put("type", p.getType());
                a.put("created", created);
                a.put("infoIncomplete", Boolean.TRUE.equals(p.getInfoIncomplete()));
                archived.add(a);
            } catch (Exception e) {
                // 建档/入库失败不影响开单：只记 warn，item 保持 productId=null 按原口径写明细
                log.warn("[AI开单] 自定义商品建档入库失败 name={} orderNo={}", name, orderNo, e);
            }
        }
        return archived;
    }

    /**
     * 门店仓入库：+qty 并写流水。库位记录不存在就新建。
     * 失败只抛给调用方自己决定要不要吞 —— 本类在建档路径里已 catch。
     */
    private void inboundStoreStock(Long storeId, Long productId, String name, int qty,
                                   String operator, String remark) {
        if (frameInvRepo == null || storeId == null || productId == null || qty <= 0) return;
        com.lenscabin.common.entity.StoreFrameInventory inv =
                frameInvRepo.findByStoreIdAndFrameId(storeId, productId).orElse(null);
        int before = 0;
        if (inv == null) {
            inv = new com.lenscabin.common.entity.StoreFrameInventory();
            inv.setStoreId(storeId);
            inv.setFrameId(productId);
            inv.setFrameName(name);
            inv.setQuantity(0);
        } else {
            before = inv.getQuantity() == null ? 0 : inv.getQuantity();
        }
        int after = before + qty;
        inv.setQuantity(after);
        inv.setFrameName(name);
        frameInvRepo.save(inv);
        writeInvLog(storeId, productId, name, "INBOUND", qty, before, after, operator, remark);
    }

    /**
     * 门店仓出库：-qty 并写流水。
     * <p>库存不足时<b>照扣为负</b>并如实记流水 —— 开单是既成事实（货已经给顾客了），
     * 拦着不扣只会让账目比实物多，盘点时更难看。负库存由门店后续补货或盘点纠正。</p>
     */
    private void outboundStoreStock(Long storeId, Long productId, String name, int qty,
                                    String operator, String remark) {
        if (frameInvRepo == null || storeId == null || productId == null || qty <= 0) return;
        com.lenscabin.common.entity.StoreFrameInventory inv =
                frameInvRepo.findByStoreIdAndFrameId(storeId, productId).orElse(null);
        int before = inv == null || inv.getQuantity() == null ? 0 : inv.getQuantity();
        int after = before - qty;
        if (inv == null) {
            inv = new com.lenscabin.common.entity.StoreFrameInventory();
            inv.setStoreId(storeId);
            inv.setFrameId(productId);
            inv.setFrameName(name);
        }
        inv.setQuantity(after);
        frameInvRepo.save(inv);
        writeInvLog(storeId, productId, name, "OUTBOUND", -qty, before, after, operator, remark);
    }

    /** 写一条库存流水；流水写失败只记 warn，不影响主流程（库存本身已经落库） */
    private void writeInvLog(Long storeId, Long productId, String name, String opType, int qty,
                             int before, int after, String operator, String remark) {
        if (invLogRepo == null) return;
        try {
            com.lenscabin.common.entity.StoreInventoryLog lg = new com.lenscabin.common.entity.StoreInventoryLog();
            lg.setStoreId(storeId);
            lg.setFrameId(productId);
            lg.setFrameName(name);
            lg.setOperationType(opType);
            lg.setQuantity(qty);
            lg.setBeforeQuantity(before);
            lg.setAfterQuantity(after);
            lg.setOperator(operator);
            lg.setRemark(remark);
            invLogRepo.save(lg);
        } catch (Exception e) {
            log.warn("[AI开单] 库存流水写入失败 storeId={} productId={} op={}", storeId, productId, opType, e);
        }
    }

    /** 规格拼接：折射率｜度数范围。商品资料没有的就不拼 —— 留空不等于编造 */
    private String specOf(MerchantProduct p) {
        StringBuilder sb = new StringBuilder();
        String ri = str(p.getLensRefractiveIndex());
        String dr = str(p.getDegreeRange());
        if (!ri.isEmpty()) sb.append("折射率").append(ri);
        if (!dr.isEmpty()) {
            if (sb.length() > 0) sb.append("｜");
            sb.append("度数").append(dr);
        }
        return sb.length() == 0 ? null : sb.toString();
    }

    /** 解析套餐 product_ids（JSON 数组如 [1,3]）；解析失败/空 → 空集合（不猜） */
    private java.util.Set<Long> parseProductIds(String json) {
        java.util.Set<Long> s = new java.util.LinkedHashSet<>();
        if (json == null || json.trim().isEmpty()) return s;
        try {
            com.fasterxml.jackson.databind.JsonNode arr = objectMapper.readTree(json);
            if (arr.isArray()) {
                for (com.fasterxml.jackson.databind.JsonNode n : arr) {
                    long v = n.asLong(0);
                    if (v > 0) s.add(v);
                }
            }
        } catch (Exception e) {
            log.warn("[AI开单] 套餐 product_ids 解析失败：{}", json, e);
        }
        return s;
    }

    /** 把最终 items 序列化回草稿 items_json（留证据：这单究竟挂了哪些商品） */
    private String serializeItems(List<Map<String, Object>> items) {
        StringBuilder sb = new StringBuilder("[");
        for (Map<String, Object> it : items) {
            if (sb.length() > 1) sb.append(",");
            sb.append("{\"code\":\"").append(str(it.get("code")).replace("\\", "\\\\").replace("\"", "\\\""))
              .append("\",\"qty\":").append(it.get("qty")).append("}");
        }
        sb.append("]");
        return sb.toString();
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
    /**
     * 把「AI 文件对外地址」还原成服务器本地绝对路径（2026-11-03 新增，11-04 取回）。
     *
     * <p>抽帧必须读本地文件，而 App 传来的是 {@code /merchant/ai-files/...} 或
     * {@code https://lenscabin.com/merchant/ai-files/...}。这里统一成
     * {@code <aiUploadDir>/...} 并做<b>三重防穿越</b>：
     * 剥协议与主机 → 剥 /merchant/ai-files 前缀 → normalize 后必须仍在根目录下。
     * 只要出现 {@code ..} 或最终路径跳出根目录，一律返回 null（调用方按「地址不合法」报错）。
     *
     * <p>这段是安全边界，不是格式转换：放行了就等于把整个服务器文件系统暴露给抽帧进程。
     */
    private String localPathOfAiUrl(String url) {
        try {
            String u = url == null ? "" : url.trim();
            if (u.isEmpty()) return null;
            if (u.startsWith("http://") || u.startsWith("https://")) {
                int idx = u.indexOf('/', u.indexOf("//") + 2);
                u = idx > 0 ? u.substring(idx) : "";
            }
            String prefix = "/merchant/ai-files/";
            if (u.startsWith(prefix)) u = u.substring(prefix.length());
            u = u.replaceAll("^/+", "");
            if (u.isEmpty() || u.contains("..")) return null;
            Path root = Paths.get(aiUploadDir).toAbsolutePath().normalize();
            Path target = root.resolve(u).normalize();
            if (!target.startsWith(root)) return null;
            return target.toString();
        } catch (Exception e) {
            return null;
        }
    }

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
            // 多图（2026-11-03 新增，11-04 取回）：验光单/验光处置单多张、或视频抽出的多帧。
            // 去重是因为 recognize 会把 imageUrl 也塞进 imageUrls[0]，不去重模型会读到重复图、白烧 token。
            Object imgs = req.get("imageUrls");
            if (imgs instanceof List) {
                for (Object o : (List<?>) imgs) {
                    String u = o == null ? "" : String.valueOf(o).trim();
                    if (!u.isEmpty() && !ar.getImageUrls().contains(u)) {
                        ar.getImageUrls().add(u);
                    }
                }
            }
            Object ctx = req.get("context");
            if (ctx instanceof Map) ar.getContext().putAll((Map<String, Object>) ctx);

            AgentResponse resp = agentRouter.route(ar);
            out.put("success", resp.isSuccess());
            out.put("message", resp.getMessage());
            out.put("draftType", resp.getDraftType());
            out.put("draftId", resp.getDraftId());
            out.put("draftIds", resp.getDraftIds());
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

    /**
     * 坑 #196 修复配套（2026-11-03）：只认 agentResp 里<b>本次调用返回的 draftId</b>，
     * 拿不到就返回 null——绝不回读「最新 PENDING 草稿」顶数（那是把历史数据当本次结果的假成功）。
     */
    /**
     * 从 agent 返回里定位「本次新落的草稿」。
     * 2026-11-04 从生产 jar 取回（规矩 283）：仓库侧曾只认顶层 draftId 且只认 Number，
     * 生产侧还兼容 ① draftData.draftId（模型把 id 塞在草稿体里）② 字符串型 id。
     * 少这两条会让「识别成功但前端拿不到草稿」，所以必须按生产逻辑补齐。
     */
    @SuppressWarnings("unchecked")
    private AiSalesAgentOrderDraft draftByIdOf(Map<String, Object> agentResp) {
        if (agentResp == null) return null;
        Object did = agentResp.get("draftId");
        if (did == null) {
            Object dd = agentResp.get("draftData");
            if (dd instanceof Map) did = ((Map<String, Object>) dd).get("draftId");
        }
        if (did instanceof Number) {
            return draftRepo.findById(((Number) did).longValue()).orElse(null);
        }
        if (did instanceof String && !((String) did).isEmpty()) {
            try {
                return draftRepo.findById(Long.valueOf((String) did)).orElse(null);
            } catch (NumberFormatException ignore) {
                // 非数字 id 直接当「没草稿」，不把异常抛给用户
            }
        }
        return null;
    }

    private Map<String, Object> toDraftJson(AiSalesAgentOrderDraft d) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.getId());
        m.put("draftStatus", d.getDraftStatus());
        m.put("consumerName", nz(d.getCustomerName()));
        m.put("consumerPhone", nz(d.getCustomerPhone()));
        m.put("prescription", parseRx(d.getPrescription()));
        m.put("frameId", d.getFrameId());
        m.put("frameName", nz(d.getFrameName()));
        m.put("framePrice", d.getFramePrice());
        m.put("lensId", d.getLensId());
        m.put("lensName", nz(d.getLensName()));
        m.put("lensPrice", d.getLensPrice());
        m.put("processingFee", d.getProcessingFee());
        m.put("discountAmount", d.getDiscountAmount());
        m.put("totalAmount", d.getTotalAmount());
        m.put("actualPayAmount", d.getTotalAmount());
        // AI 的原文摘录与复核提示（存 recommend_reason）：导购靠它知道 AI 读了什么、哪些要自己核
        m.put("notes", nz(d.getRecommendReason()));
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

    /**
     * 前台展示用的字符串清洗：null → ""，字面量 "null"（历史脏数据/模型回填空值）→ ""。
     * 2026-11-04 从生产 jar 取回（规矩 283）：仓库侧一度只有 str()，
     * 结果 App 草稿里会把 null 显示成 "null"。
     */
    private static String nz(String s) {
        if (s == null) return "";
        String t = s.trim();
        return "null".equalsIgnoreCase(t) ? "" : t;
    }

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
                                 Map<String, Object> r, BigDecimal payAmount) {
        // 全额抵扣（券+余额 = 实收）时没有可收的钱，不出码
        if (payAmount == null || payAmount.signum() <= 0) return null;
        if (d.getPayQrCode() != null && !d.getPayQrCode().trim().isEmpty()) {
            return d.getPayQrCode();
        }
        try {
            PaymentRecord rec = wechatPayService.createNativePayment(
                    storeId, o.getId(), "sj.lenscabin.com", payAmount);
            d.setPayQrCode(rec.getCodeUrl());
            r.put("outTradeNo", rec.getOutTradeNo());
            log.info("[AI开单闭环] 草稿#{} 订单{} 付款码已生成 outTradeNo={} amount={}（实收{} − 已抵扣）",
                    d.getId(), o.getId(), rec.getOutTradeNo(), rec.getAmount(),
                    o.getActualPayAmount());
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

    /** 左眼瞳距：分眼 leftPd 优先；缺失时回退提示词单值 pd（双眼同瞳距） */
    private BigDecimal leftPd(Map<String, Object> rx) {
        BigDecimal v = dec(rx == null ? null : rx.get("leftPd"));
        return v != null ? v : dec(rx == null ? null : rx.get("pd"));
    }

    /** 右眼瞳距：分眼 rightPd 优先；缺失时回退提示词单值 pd（双眼同瞳距） */
    private BigDecimal rightPd(Map<String, Object> rx) {
        BigDecimal v = dec(rx == null ? null : rx.get("rightPd"));
        return v != null ? v : dec(rx == null ? null : rx.get("pd"));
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

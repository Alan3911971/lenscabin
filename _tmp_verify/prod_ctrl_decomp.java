// 
// Decompiled by Procyon v1.0-SNAPSHOT
// 

package com.lenscabin.merchant.controller;

import java.lang.invoke.CallSite;
import java.lang.reflect.UndeclaredThrowableException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.StringConcatFactory;
import java.lang.invoke.MethodType;
import java.lang.invoke.MethodHandles;
import org.slf4j.LoggerFactory;
import com.lenscabin.common.entity.PaymentRecord;
import java.util.concurrent.ThreadLocalRandom;
import com.lenscabin.ai.core.AgentResponse;
import com.lenscabin.ai.core.AgentRequest;
import com.lenscabin.common.entity.WalletTransaction;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import java.util.Set;
import com.lenscabin.common.util.MemberNames;
import com.lenscabin.common.entity.PrescriptionPackage;
import java.util.LinkedHashSet;
import com.fasterxml.jackson.databind.JsonNode;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.Store;
import java.util.LinkedHashMap;
import org.springframework.transaction.annotation.Transactional;
import com.lenscabin.common.entity.OrderItem;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.MemberWallet;
import java.math.RoundingMode;
import java.time.chrono.ChronoLocalDateTime;
import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.entity.CouponRecord;
import com.lenscabin.common.entity.StoreMember;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import com.lenscabin.common.entity.SpectacleOrder;
import java.util.Collection;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.PostMapping;
import java.nio.file.Path;
import java.nio.file.Files;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.Paths;
import java.util.UUID;
import java.time.format.DateTimeFormatter;
import java.time.LocalDate;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.GetMapping;
import java.util.Iterator;
import java.util.List;
import com.lenscabin.ai.entity.AiSalesAgentOrderDraft;
import java.util.ArrayList;
import com.lenscabin.merchant.service.MerchantAppContext;
import java.util.HashMap;
import java.util.Map;
import org.springframework.web.bind.annotation.RequestParam;
import com.lenscabin.saas.agentcore.MediaProcessor;
import org.springframework.beans.factory.annotation.Value;
import com.lenscabin.saas.service.MemberWalletService;
import com.lenscabin.common.repository.WalletTransactionRepository;
import com.lenscabin.common.repository.CouponRecordRepository;
import com.lenscabin.common.repository.CouponRepository;
import com.lenscabin.common.repository.MemberWalletRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.repository.PrescriptionPackageRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.OrderItemRepository;
import org.springframework.beans.factory.annotation.Autowired;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.merchant.service.MerchantWechatPayService;
import com.lenscabin.ai.core.AgentRouter;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.merchant.service.GuideOrderPricingService;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.ai.repository.AiSalesAgentOrderDraftRepository;
import org.slf4j.Logger;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping({ "/merchant/api/app/ai" })
public class MerchantAppAiController
{
    private static final Logger log;
    private final AiSalesAgentOrderDraftRepository draftRepo;
    private final SpectacleOrderRepository orderRepo;
    private final GuideOrderPricingService pricing;
    private final ObjectMapper objectMapper;
    private final AgentRouter agentRouter;
    private final MerchantWechatPayService wechatPayService;
    @Autowired(required = false)
    private MerchantProductRepository productRepo;
    @Autowired(required = false)
    private OrderItemRepository orderItemRepo;
    @Autowired(required = false)
    private OrderRepository siteOrderRepo;
    @Autowired(required = false)
    private StoreRepository storeRepo;
    @Autowired(required = false)
    private PrescriptionPackageRepository packageRepo;
    @Autowired(required = false)
    private StoreMemberRepository memberRepo;
    @Autowired(required = false)
    private MemberWalletRepository walletRepo;
    @Autowired(required = false)
    private CouponRepository couponRepo;
    @Autowired(required = false)
    private CouponRecordRepository couponRecordRepo;
    @Autowired(required = false)
    private WalletTransactionRepository walletTxRepo;
    @Autowired(required = false)
    private MemberWalletService walletService;
    @Value("${ai.upload.dir:/opt/lenscabin/uploads/ai}")
    private String aiUploadDir;
    @Value("${ai.media.script:/opt/lenscabin/tools/app_media.py}")
    private String mediaScript;
    @Value("${app.public.base:https://lenscabin.com}")
    private String publicBase;
    private volatile MediaProcessor mediaProcessor;
    
    private MediaProcessor media() {
        MediaProcessor m = this.mediaProcessor;
        if (m == null) {
            synchronized (this) {
                m = this.mediaProcessor;
                if (m == null) {
                    m = new MediaProcessor(this.mediaScript, "python3", 45000L, 150000L);
                    this.mediaProcessor = m;
                }
            }
        }
        return m;
    }
    
    public MerchantAppAiController(final AiSalesAgentOrderDraftRepository draftRepo, final SpectacleOrderRepository orderRepo, final GuideOrderPricingService pricing, final ObjectMapper objectMapper, final AgentRouter agentRouter, final MerchantWechatPayService wechatPayService) {
        this.draftRepo = draftRepo;
        this.orderRepo = orderRepo;
        this.pricing = pricing;
        this.objectMapper = objectMapper;
        this.agentRouter = agentRouter;
        this.wechatPayService = wechatPayService;
    }
    
    @GetMapping({ "/drafts" })
    @ResponseBody
    public Map<String, Object> drafts(@RequestParam(defaultValue = "5") final int limit) {
        final Map<String, Object> r = new HashMap<String, Object>();
        r.put("success", true);
        try {
            final Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) {
                r.put("success", false);
                r.put("message", "\u767b\u5f55\u6001\u7f3a\u5931\u95e8\u5e97");
                return r;
            }
            final List<AiSalesAgentOrderDraft> list = this.draftRepo.findByStoreIdOrderByIdDesc(storeId);
            final List<Map<String, Object>> out = new ArrayList<Map<String, Object>>();
            for (final AiSalesAgentOrderDraft d : list) {
                if (out.size() >= limit) {
                    break;
                }
                if (!"PENDING".equals(d.getDraftStatus())) {
                    continue;
                }
                out.add(this.toDraftJson(d));
            }
            r.put("list", out);
            r.put("total", out.size());
        }
        catch (final Exception e) {
            r.put("success", false);
            r.put("message", "\u8bfb\u8349\u7a3f\u5931\u8d25\uff1a" + e.getMessage());
        }
        return r;
    }
    
    @PostMapping({ "/upload" })
    @ResponseBody
    public Map<String, Object> upload(@RequestParam("file") final MultipartFile file) {
        final Map<String, Object> r = new HashMap<String, Object>();
        r.put("success", false);
        try {
            if (file == null || file.isEmpty()) {
                r.put("message", "\u6587\u4ef6\u4e3a\u7a7a");
                return r;
            }
            final String ct = (file.getContentType() == null) ? "" : file.getContentType();
            String kind;
            long limitMb;
            String subDir;
            if (ct.startsWith("image/")) {
                kind = "image";
                limitMb = 20L;
                subDir = "app";
            }
            else if (ct.startsWith("video/")) {
                kind = "video";
                limitMb = 80L;
                subDir = "videos/app";
            }
            else {
                if (!ct.startsWith("audio/") && !ct.equals("application/octet-stream")) {
                    r.put("message", "\u4e0d\u652f\u6301\u7684\u6587\u4ef6\u7c7b\u578b\uff1a" + ct + "\uff08\u53ea\u652f\u6301\u56fe\u7247 / \u89c6\u9891 / \u8bed\u97f3\uff09");
                    return r;
                }
                kind = "audio";
                limitMb = 20L;
                subDir = "audio/app";
            }
            if (file.getSize() > limitMb * 1024L * 1024L) {
                r.put("message", kind.equals("video") ? "\u89c6\u9891\u4e0d\u80fd\u8d85\u8fc7 80MB\uff0c\u8bf7\u62cd\u77ed\u4e00\u70b9" : (kind.equals("audio") ? "\u8bed\u97f3\u4e0d\u80fd\u8d85\u8fc7 20MB" : "\u56fe\u7247\u4e0d\u80fd\u8d85\u8fc7 20MB"));
                return r;
            }
            final String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            final String orig = file.getOriginalFilename();
            String ext = (orig != null && orig.contains(".")) ? orig.substring(orig.lastIndexOf(46)).toLowerCase() : "";
            if (ext.isEmpty() || ext.length() > 6) {
                if (kind.equals("video")) {
                    ext = ".mp4";
                }
                else if (kind.equals("audio")) {
                    ext = ".m4a";
                }
                else {
                    ext = ".jpg";
                }
            }
            final String name = UUID.randomUUID().toString().replace("-", "") + ext;
            final Path dir = Paths.get(this.aiUploadDir, subDir, date);
            Files.createDirectories(dir, (FileAttribute<?>[])new FileAttribute[0]);
            file.transferTo(dir.resolve(name).toFile());
            final String url = "/merchant/ai-files/" + subDir + "/" + date + "/" + name;
            final Map<String, Object> data = new HashMap<String, Object>();
            data.put("url", url);
            data.put("size", file.getSize());
            data.put("kind", kind);
            r.put("success", true);
            r.put("data", data);
            r.put("message", "\u4e0a\u4f20\u6210\u529f");
        }
        catch (final Exception e) {
            r.put("message", "\u4e0a\u4f20\u5931\u8d25\uff1a" + e.getMessage());
        }
        return r;
    }
    
    @PostMapping({ "/recognize" })
    @ResponseBody
    public Map<String, Object> recognize(@RequestBody final Map<String, Object> body) {
        final Map<String, Object> r = new HashMap<String, Object>();
        r.put("success", true);
        try {
            final Long storeId = MerchantAppContext.currentStoreId();
            final Long staffId = MerchantAppContext.currentStaffId();
            if (storeId == null) {
                r.put("success", false);
                r.put("message", "\u767b\u5f55\u6001\u7f3a\u5931\u95e8\u5e97");
                return r;
            }
            final String imageUrl = this.str(body.get("imageUrl"));
            final String imageName = this.str(body.get("imageName"));
            final String videoUrl = this.str(body.get("videoUrl"));
            final List<String> imageUrls = new ArrayList<String>();
            final Object multi = body.get("imageUrls");
            if (multi instanceof final List list) {
                for (final Object o : list) {
                    final String u = this.str(o);
                    if (!u.isEmpty()) {
                        imageUrls.add(u);
                    }
                }
            }
            if (!imageUrl.isEmpty() && !imageUrls.contains(imageUrl)) {
                imageUrls.add(0, imageUrl);
            }
            for (int i = 0; i < imageUrls.size(); ++i) {
                final String u2 = imageUrls.get(i);
                if (u2.startsWith("/")) {
                    imageUrls.set(i, this.publicBase + u2);
                }
            }
            final List<String> frameUrls = new ArrayList<String>();
            String message;
            if (!videoUrl.isEmpty()) {
                final String abs = this.localPathOfAiUrl(videoUrl);
                if (abs == null) {
                    r.put("success", false);
                    r.put("message", "\u89c6\u9891\u5730\u5740\u4e0d\u5408\u6cd5\uff1a" + videoUrl);
                    return r;
                }
                final String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
                String base = abs.substring(abs.lastIndexOf(47) + 1);
                final int dot = base.lastIndexOf(46);
                if (dot > 0) {
                    base = base.substring(0, dot);
                }
                final Path outDir = Paths.get(this.aiUploadDir, "frames/app", date, base);
                final MediaProcessor.FramesResult fr = this.media().extractFrames(abs, outDir.toString(), 4);
                if (!fr.ok) {
                    r.put("success", false);
                    r.put("message", "\u89c6\u9891\u62bd\u5e27\u5931\u8d25\uff1a" + fr.error);
                    return r;
                }
                for (String p : fr.frames) {
                    final String rel = Paths.get(this.aiUploadDir, new String[0]).relativize(Paths.get(p, new String[0])).toString().replace('\\', '/');
                    frameUrls.add(this.publicBase + "/merchant/ai-files/" + rel);
                }
                imageUrls.addAll(frameUrls);
                message = "\u8fd9\u662f\u4e00\u6bb5\u5f00\u5355\u73b0\u573a\u89c6\u9891\uff0c\u6211\u6309\u65f6\u95f4\u5747\u5300\u62bd\u4e86 " + frameUrls.size() + " \u5e27\uff08\u89c6\u9891\u65f6\u957f\u7ea6 " + Math.round(fr.duration) + " \u79d2\uff09\u3002\u8bf7\u9010\u5e27\u8bfb\u53d6\u5176\u4e2d\u7684\u9a8c\u5149\u5355/\u5904\u65b9\u624b\u5199\u5185\u5bb9\u4e0e\u955c\u67b6\u955c\u7247\u4fe1\u606f\uff0c\u6c47\u603b\u6210\u4e00\u5f20\u5f00\u5355\u8349\u7a3f\u3002";
                MerchantAppAiController.log.info("\u89c6\u9891\u8bc6\u522b\uff1avideo={} \u5e27\u6570={} \u65f6\u957f={}s", new Object[] { videoUrl, frameUrls.size(), fr.duration });
            }
            else {
                if (imageUrls.isEmpty()) {
                    r.put("success", false);
                    r.put("message", "\u6ca1\u6709\u6536\u5230\u56fe\u7247\uff08imageUrl \u4e3a\u7a7a\uff09");
                    return r;
                }
                message = "\u8bc6\u522b\u8fd9\u5f20\u9a8c\u5149\u5355\uff1a" + (imageName.isEmpty() ? imageUrls.get(0) : imageName);
            }
            final Map<String, Object> req = new HashMap<String, Object>();
            req.put("agentType", "ORDER_ASSIST");
            req.put("message", message);
            req.put("imageUrls", imageUrls);
            if (!imageUrls.isEmpty()) {
                req.put("imageUrl", imageUrls.get(0));
            }
            final Map<String, Object> agentResp = this.callAgentChat(req);
            if (!frameUrls.isEmpty()) {
                r.put("frames", frameUrls);
            }
            if (!Boolean.TRUE.equals(agentResp.get("success"))) {
                final String em = this.str(agentResp.get("errorMessage"));
                r.put("success", false);
                r.put("message", "\u8bc6\u522b\u5931\u8d25\uff1a" + (em.isEmpty() ? this.str(agentResp.get("message")) : em));
                return r;
            }
            final AiSalesAgentOrderDraft latest = this.draftByIdOf(agentResp);
            if (latest != null) {
                r.put("draft", this.toDraftJson(latest));
                r.put("summary", "\u5df2\u8bc6\u522b\uff0c\u8349\u7a3f #" + latest.getId() + (nz(latest.getCustomerName()).isEmpty() ? "" : /* invokedynamic(!) */ProcyonInvokeDynamicHelper_1.invoke(nz(latest.getCustomerName()))));
            }
            else {
                r.put("draft", null);
                final String sum = this.str(agentResp.get("message"));
                r.put("summary", sum.isEmpty() ? "\u8bc6\u522b\u5b8c\u6210\u4f46\u6ca1\u751f\u6210\u8349\u7a3f\uff0c\u8bf7\u624b\u52a8\u8f93\u5165\u6216\u91cd\u62cd\u4e00\u5f20" : sum);
            }
        }
        catch (final Exception e) {
            r.put("success", false);
            r.put("message", "\u8bc6\u522b\u5931\u8d25\uff1a" + e.getMessage());
        }
        return r;
    }
    
    @PostMapping({ "/text" })
    @ResponseBody
    public Map<String, Object> text(@RequestBody final Map<String, Object> body) {
        final Map<String, Object> r = new HashMap<String, Object>();
        r.put("success", true);
        try {
            final Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) {
                r.put("success", false);
                r.put("message", "\u767b\u5f55\u6001\u7f3a\u5931\u95e8\u5e97");
                return r;
            }
            final String msg = this.str(body.get("text"));
            if (msg.trim().isEmpty()) {
                r.put("success", false);
                r.put("message", "\u5185\u5bb9\u4e3a\u7a7a");
                return r;
            }
            r.putAll(this.draftFromText(msg));
        }
        catch (final Exception e) {
            r.put("success", false);
            r.put("message", "\u5904\u7406\u5931\u8d25\uff1a" + e.getMessage());
        }
        return r;
    }
    
    @PostMapping({ "/audio" })
    @ResponseBody
    public Map<String, Object> audio(@RequestParam("file") final MultipartFile file) {
        final Map<String, Object> r = new HashMap<String, Object>();
        r.put("success", false);
        final long t0 = System.currentTimeMillis();
        try {
            final Long storeId = MerchantAppContext.currentStoreId();
            if (storeId == null) {
                r.put("message", "\u767b\u5f55\u6001\u7f3a\u5931\u95e8\u5e97");
                return r;
            }
            if (file == null || file.isEmpty()) {
                r.put("message", "\u8bed\u97f3\u6587\u4ef6\u4e3a\u7a7a");
                return r;
            }
            if (file.getSize() > 20971520L) {
                r.put("message", "\u8bed\u97f3\u4e0d\u80fd\u8d85\u8fc7 20MB");
                return r;
            }
            final String date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
            final String orig = file.getOriginalFilename();
            String ext = (orig != null && orig.contains(".")) ? orig.substring(orig.lastIndexOf(46)).toLowerCase() : ".m4a";
            if (ext.length() > 6) {
                ext = ".m4a";
            }
            final String name = UUID.randomUUID().toString().replace("-", "") + ext;
            final Path dir = Paths.get(this.aiUploadDir, "audio/app", date);
            Files.createDirectories(dir, (FileAttribute<?>[])new FileAttribute[0]);
            final Path saved = dir.resolve(name);
            file.transferTo(saved.toFile());
            final MediaProcessor.AsrResult asr = this.media().transcribe(saved.toString());
            if (!asr.ok) {
                r.put("message", "\u8bed\u97f3\u8f6c\u5199\u5931\u8d25\uff1a" + asr.error);
                return r;
            }
            r.put("transcript", asr.text);
            r.put("asrMs", asr.costMs);
            r.put("audioSeconds", Math.round(asr.duration));
            final Map<String, Object> inner = this.draftFromText(asr.text);
            r.putAll(inner);
            r.put("elapsedMs", System.currentTimeMillis() - t0);
            MerchantAppAiController.log.info("\u8bed\u97f3\u5f00\u5355\uff1a\u95e8\u5e97={} \u97f3\u9891={}s \u8f6c\u5199={}ms \u6587\u672c\u957f\u5ea6={}", new Object[] { storeId, Math.round(asr.duration), asr.costMs, asr.text.length() });
        }
        catch (final Exception e) {
            r.put("success", false);
            r.put("message", "\u8bed\u97f3\u5904\u7406\u5931\u8d25\uff1a" + e.getMessage());
        }
        return r;
    }
    
    private Map<String, Object> draftFromText(final String msg) {
        final Map<String, Object> r = new HashMap<String, Object>();
        final Map<String, Object> req = new HashMap<String, Object>();
        req.put("agentType", "ORDER_ASSIST");
        req.put("message", msg);
        final Map<String, Object> agentResp = this.callAgentChat(req);
        if (!Boolean.TRUE.equals(agentResp.get("success"))) {
            final String em = this.str(agentResp.get("errorMessage"));
            r.put("success", false);
            r.put("message", "\u7406\u89e3\u5931\u8d25\uff1a" + (em.isEmpty() ? this.str(agentResp.get("message")) : em));
            return r;
        }
        final AiSalesAgentOrderDraft latest = this.draftByIdOf(agentResp);
        r.put("success", true);
        if (latest != null) {
            r.put("draft", this.toDraftJson(latest));
            r.put("summary", "\u8349\u7a3f #" + latest.getId() + " \u5df2\u66f4\u65b0");
        }
        else {
            r.put("draft", null);
            r.put("summary", this.str(agentResp.get("message")));
        }
        return r;
    }
    
    @PostMapping({ "/confirm" })
    @ResponseBody
    @Transactional(rollbackFor = { Exception.class })
    public Map<String, Object> confirm(@RequestBody final Map<String, Object> body) {
        final Map<String, Object> r = new HashMap<String, Object>();
        r.put("success", true);
        try {
            final Long storeId = MerchantAppContext.currentStoreId();
            final Long staffId = MerchantAppContext.currentStaffId();
            if (storeId == null) {
                r.put("success", false);
                r.put("message", "\u767b\u5f55\u6001\u7f3a\u5931\u95e8\u5e97");
                return r;
            }
            final Long draftId = (body.get("draftId") == null) ? null : Long.valueOf(String.valueOf(body.get("draftId")));
            if (draftId == null) {
                r.put("success", false);
                r.put("message", "draftId \u4e3a\u7a7a");
                return r;
            }
            final AiSalesAgentOrderDraft d = this.draftRepo.findById((Object)draftId).orElse(null);
            if (d == null) {
                r.put("success", false);
                r.put("message", "\u8349\u7a3f\u4e0d\u5b58\u5728");
                return r;
            }
            if ("CONFIRMED".equals(d.getDraftStatus()) && d.getFormalOrderId() != null) {
                final SpectacleOrder exist = this.orderRepo.findById((Object)d.getFormalOrderId()).orElse(null);
                if (exist == null) {
                    r.put("success", false);
                    r.put("message", "\u5173\u8054\u8ba2\u5355\u4e0d\u5b58\u5728\uff0c\u8bf7\u8054\u7cfb\u7ba1\u7406\u5458");
                    return r;
                }
                if ("PAID".equals(exist.getStatus())) {
                    if (!"PAID".equals(d.getDraftStatus())) {
                        d.setDraftStatus("PAID");
                        d.setUpdatedAt(LocalDateTime.now());
                        this.draftRepo.save((Object)d);
                    }
                    r.put("success", true);
                    r.put("alreadyPaid", true);
                    r.put("orderId", exist.getId());
                    r.put("orderNo", exist.getOrderNo());
                    r.put("codeUrl", d.getPayQrCode());
                    r.put("message", "\u8be5\u8349\u7a3f\u5df2\u652f\u4ed8\u5b8c\u6210\uff0c\u65e0\u9700\u91cd\u590d\u6536\u6b3e");
                    return r;
                }
                final BigDecimal remaining = this.remainingPayable(exist);
                if (remaining.signum() == 0) {
                    exist.setStatus("PAID");
                    if (exist.getPayTime() == null) {
                        exist.setPayTime(LocalDateTime.now());
                    }
                    this.orderRepo.save((Object)exist);
                    r.put("success", true);
                    r.put("alreadyPaid", true);
                    r.put("orderId", exist.getId());
                    r.put("orderNo", exist.getOrderNo());
                    r.put("payableAmount", BigDecimal.ZERO);
                    r.put("message", "\u5238\u4e0e\u4f59\u989d\u5df2\u5168\u989d\u62b5\u6263\uff0c\u672c\u5355\u5df2\u6536\u6b3e\uff0c\u65e0\u9700\u626b\u7801");
                    return r;
                }
                final String codeUrl = this.ensurePayCode(d, exist, storeId, r, remaining);
                if (codeUrl != null) {
                    r.put("success", true);
                    r.put("orderId", exist.getId());
                    r.put("orderNo", exist.getOrderNo());
                    r.put("actualPayAmount", exist.getActualPayAmount());
                    r.put("codeUrl", codeUrl);
                    r.put("retried", true);
                    r.put("message", "\u4ed8\u6b3e\u7801\u5df2\u751f\u6210\uff0c\u8bf7\u987e\u5ba2\u626b\u7801\u652f\u4ed8");
                }
                return r;
            }
            else {
                final boolean finalConfirm = Boolean.parseBoolean(String.valueOf(body.get("finalConfirm")));
                final String pickupMethod = this.str(body.get("pickupMethod"));
                final String shippingAddress = this.str(body.get("shippingAddress"));
                final String paymentMethod = this.str(body.get("paymentMethod"));
                final Long packageIdSel = (body.get("packageId") == null) ? null : Long.valueOf(String.valueOf(body.get("packageId")));
                final Long couponRecordId = this.parseIdOrNull(body.get("couponRecordId"));
                BigDecimal balanceDeduct = this.parseMoney(body.get("balanceAmount"));
                final String ovName = this.str(body.get("customerName"));
                final String ovPhone = this.str(body.get("customerPhone"));
                final BigDecimal ovAmount = (body.get("totalAmount") == null) ? null : new BigDecimal(String.valueOf(body.get("totalAmount")));
                final Map<String, Object> pc = this.precheck(d, storeId, ovName, ovPhone, ovAmount, pickupMethod, shippingAddress, packageIdSel);
                final List<String> miss = pc.get("missing");
                if (!finalConfirm) {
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
                    r.put("message", miss.isEmpty() ? "\u8bf7\u6838\u5bf9\u6574\u5355\u4fe1\u606f\uff08\u5546\u54c1/\u5957\u9910/\u53d6\u955c\u65b9\u5f0f/\u91d1\u989d\uff09\u540e\u786e\u8ba4\u5f00\u5355" : ("\u8fd8\u7f3a\uff1a" + String.join(" · ", miss)));
                    return r;
                }
                if (!miss.isEmpty()) {
                    r.put("success", false);
                    r.put("message", "\u8fd8\u7f3a\uff1a" + String.join(" · ", miss) + "\uff0c\u8865\u9f50\u540e\u624d\u80fd\u5f00\u5355");
                    return r;
                }
                final BigDecimal declaredAmount = pc.get("declaredAmount");
                if (declaredAmount.compareTo(BigDecimal.ZERO) <= 0) {
                    r.put("success", false);
                    r.put("message", "\u5b9e\u6536\u91d1\u989d\u987b\u5927\u4e8e 0\uff0c\u65e0\u6cd5\u5f00\u5355");
                    return r;
                }
                final BigDecimal fee = pc.get("fee");
                final BigDecimal goodsTotal = pc.get("goodsTotal");
                final String pmFinal = pc.get("pickupMethod");
                final String addrFinal = pc.get("shippingAddress");
                final String custName = pc.get("customerName");
                final String custPhone = pc.get("customerPhone");
                StoreMember payMember = null;
                if (this.memberRepo != null && !custPhone.isEmpty()) {
                    payMember = this.memberRepo.findByStoreIdAndPhone(storeId, custPhone).orElse(null);
                }
                CouponRecord useCoupon = null;
                BigDecimal couponDeductAmt = BigDecimal.ZERO;
                if (couponRecordId != null) {
                    if (this.couponRecordRepo == null || this.couponRepo == null) {
                        return this.fail(r, "\u5238\u670d\u52a1\u6682\u4e0d\u53ef\u7528\uff0c\u8bf7\u7a0d\u540e\u91cd\u8bd5\u6216\u7ebf\u4e0b\u5904\u7406");
                    }
                    useCoupon = this.couponRecordRepo.findById((Object)couponRecordId).orElse(null);
                    if (useCoupon == null) {
                        return this.fail(r, "\u5238\u4e0d\u5b58\u5728\uff0c\u8bf7\u5237\u65b0\u5f85\u786e\u8ba4\u5355\u540e\u91cd\u8bd5");
                    }
                    if (!"AVAILABLE".equals(useCoupon.getStatus())) {
                        return this.fail(r, "\u8be5\u5238\u5df2\u88ab\u4f7f\u7528\u6216\u5df2\u5931\u6548\uff08\u72b6\u6001 " + useCoupon.getStatus() + "\uff09\uff0c\u4e0d\u80fd\u518d\u6838\u9500");
                    }
                    if (payMember == null || !storeId.equals(useCoupon.getStoreId()) || !payMember.getId().equals(useCoupon.getMemberId())) {
                        return this.fail(r, "\u8be5\u5238\u4e0d\u5c5e\u4e8e\u672c\u5e97\u8fd9\u4f4d\u4f1a\u5458\uff0c\u4e0d\u80fd\u6838\u9500");
                    }
                    final Coupon tpl = this.couponRepo.findById((Object)useCoupon.getCouponId()).orElse(null);
                    if (tpl == null || !"ACTIVE".equals(tpl.getStatus())) {
                        return this.fail(r, "\u5238\u5df2\u505c\u7528\uff0c\u4e0d\u80fd\u6838\u9500");
                    }
                    final LocalDateTime nowT = LocalDateTime.now();
                    if (tpl.getStartTime() != null && nowT.isBefore(tpl.getStartTime())) {
                        return this.fail(r, "\u5238\u672a\u5230\u751f\u6548\u65f6\u95f4\uff0c\u4e0d\u80fd\u6838\u9500");
                    }
                    if (tpl.getEndTime() != null && nowT.isAfter(tpl.getEndTime())) {
                        return this.fail(r, "\u5238\u5df2\u8fc7\u671f\uff0c\u4e0d\u80fd\u6838\u9500");
                    }
                    if (tpl.getThresholdAmount() != null && declaredAmount.compareTo(tpl.getThresholdAmount()) < 0) {
                        return this.fail(r, "\u672a\u6ee1\u8db3\u5238\u95e8\u69db\uff08\u6ee1 " + String.valueOf(tpl.getThresholdAmount()) + " \u5143\u53ef\u7528\uff0c\u672c\u5355\u5b9e\u6536 " + String.valueOf(declaredAmount) + " \u5143\uff09");
                    }
                    final BigDecimal cpnAmt = this.couponDeduct(tpl, declaredAmount);
                    if (cpnAmt == null) {
                        return this.fail(r, "\u8be5\u5238\u7c7b\u578b\uff08" + tpl.getCouponType() + "\uff09\u4e0d\u652f\u6301\u7cfb\u7edf\u81ea\u52a8\u62b5\u6263\uff0c\u8bf7\u7ebf\u4e0b\u62b5\u6263\u540e\u6309\u6298\u540e\u5b9e\u6536\u91cd\u65b0\u63d0\u4ea4");
                    }
                    couponDeductAmt = cpnAmt;
                }
                if (balanceDeduct.signum() < 0) {
                    return this.fail(r, "\u4f59\u989d\u62b5\u6263\u91d1\u989d\u4e0d\u80fd\u4e3a\u8d1f");
                }
                if (balanceDeduct.signum() > 0) {
                    if (this.walletService == null || payMember == null) {
                        return this.fail(r, "\u67e5\u4e0d\u5230\u672c\u5e97\u4f1a\u5458\uff0c\u4e0d\u80fd\u7528\u4f1a\u5458\u4f59\u989d\u62b5\u6263");
                    }
                    balanceDeduct = balanceDeduct.setScale(2, RoundingMode.HALF_UP);
                    final BigDecimal payableAfterCoupon = declaredAmount.subtract(couponDeductAmt);
                    if (balanceDeduct.compareTo(payableAfterCoupon) > 0) {
                        return this.fail(r, "\u4f59\u989d\u62b5\u6263 " + String.valueOf(balanceDeduct) + " \u5143\u8d85\u8fc7\u672c\u5355\u5e94\u6536 " + String.valueOf(payableAfterCoupon) + " \u5143");
                    }
                    BigDecimal avail = BigDecimal.ZERO;
                    if (this.walletRepo != null) {
                        final MemberWallet w = this.walletRepo.findByMemberId(payMember.getId()).orElse(null);
                        if (w != null) {
                            avail = this.nvl(w.getCashBalance()).add(this.nvl(w.getBonusBalance())).subtract(this.nvl(w.getFrozenBalance())).max(BigDecimal.ZERO);
                        }
                    }
                    if (avail.compareTo(balanceDeduct) < 0) {
                        return this.fail(r, "\u4f1a\u5458\u4f59\u989d\u4e0d\u8db3\uff08\u53ef\u7528 " + String.valueOf(avail) + " \u5143\uff0c\u9700 " + String.valueOf(balanceDeduct) + " \u5143\uff09\uff0c\u672c\u5355\u672a\u521b\u5efa");
                    }
                }
                final List<Map<String, Object>> items = pc.get("items");
                final Map<String, Object> pkg = pc.get("package");
                final Map<String, Object> rx = this.parseRx(d.getPrescription());
                Map<String, Object> frameItem = null;
                Map<String, Object> lensItem = null;
                for (final Map<String, Object> it : items) {
                    if ("FRAME".equals(it.get("type")) && frameItem == null) {
                        frameItem = it;
                    }
                    if ("LENS".equals(it.get("type")) && lensItem == null) {
                        lensItem = it;
                    }
                }
                final SpectacleOrder o = new SpectacleOrder();
                o.setOrderNo(this.genOrderNo());
                o.setStoreId(storeId);
                o.setOrderSource("AGENT");
                o.setChannelType("STORE");
                o.setOrderType("SPECTACLE");
                o.setStatus("PENDING");
                o.setConsumerName(custName);
                o.setConsumerPhone(custPhone);
                o.setFrameName((frameItem != null) ? frameItem.get("name") : d.getFrameName());
                o.setFrameId((frameItem != null) ? frameItem.get("productId") : d.getFrameId());
                o.setFramePrice((frameItem != null) ? frameItem.get("price") : this.nvl(d.getFramePrice()));
                o.setLensName((lensItem != null) ? lensItem.get("name") : d.getLensName());
                o.setLensId((lensItem != null) ? lensItem.get("productId") : d.getLensId());
                o.setLensPrice((lensItem != null) ? lensItem.get("price") : this.nvl(d.getLensPrice()));
                o.setProcessingFee(fee);
                o.setActualPayAmount(declaredAmount);
                o.setTotalAmount(goodsTotal);
                o.setDiscountAmount(goodsTotal.subtract(declaredAmount));
                o.setOrderDate(LocalDateTime.now());
                o.setPickupMethod(pmFinal);
                o.setShippingAddress(addrFinal.isEmpty() ? null : addrFinal);
                o.setNotes("AI \u8349\u7a3f #" + d.getId() + " \u786e\u8ba4\u751f\u6210" + ((pkg != null) ? /* invokedynamic(!) */ProcyonInvokeDynamicHelper_2.invoke(String.valueOf(pkg.get("name")), String.valueOf(pkg.get("price"))) : ""));
                if (staffId != null) {
                    o.setStaffId(staffId);
                    o.setStaffName(MerchantAppContext.currentRealName());
                }
                o.setLeftSph(this.dec(rx.get("leftSph")));
                o.setLeftCyl(this.dec(rx.get("leftCyl")));
                o.setLeftAxis(this.axis(rx.get("leftAxis")));
                o.setLeftPd(this.dec(rx.get("leftPd")));
                o.setRightSph(this.dec(rx.get("rightSph")));
                o.setRightCyl(this.dec(rx.get("rightCyl")));
                o.setRightAxis(this.axis(rx.get("rightAxis")));
                o.setRightPd(this.dec(rx.get("rightPd")));
                if (("AGENT_DELIVERY".equals(pmFinal) || "EXPRESS".equals(pmFinal)) && addrFinal.isEmpty()) {
                    r.put("success", false);
                    r.put("message", ("AGENT_DELIVERY".equals(pmFinal) ? "\u4ee3\u53d1\u8d27" : "\u5feb\u9012") + "\u5fc5\u987b\u586b\u5199\u6536\u8d27\u5730\u5740\uff0c\u5426\u5219\u4e0d\u8bb8\u51fa\u5355");
                    return r;
                }
                this.orderRepo.save((Object)o);
                if (useCoupon != null) {
                    final int n = this.couponRecordRepo.redeem(useCoupon.getId(), payMember.getId(), storeId, o.getId(), couponDeductAmt);
                    if (n == 0) {
                        this.markRollback();
                        return this.fail(r, "\u5238\u521a\u88ab\u5176\u4ed6\u8bbe\u5907\u6838\u9500\u6216\u5df2\u5931\u6548\uff0c\u672c\u5355\u672a\u521b\u5efa\uff0c\u8bf7\u5237\u65b0\u540e\u91cd\u8bd5");
                    }
                    try {
                        this.couponRepo.incUsed(useCoupon.getCouponId());
                    }
                    catch (final Exception ce) {
                        MerchantAppAiController.log.warn("[AI\u5f00\u5355] \u5238\u6a21\u677f\u5df2\u7528\u6570\u9012\u589e\u5931\u8d25 couponId={}", (Object)useCoupon.getCouponId(), (Object)ce);
                    }
                }
                if (balanceDeduct.signum() > 0) {
                    boolean paidByWallet;
                    try {
                        paidByWallet = this.walletService.pay(payMember.getId(), storeId, balanceDeduct, o.getId());
                    }
                    catch (final Exception we) {
                        this.markRollback();
                        return this.fail(r, "\u4f59\u989d\u6263\u6b3e\u5931\u8d25\uff1a" + we.getMessage() + "\uff0c\u672c\u5355\u672a\u521b\u5efa");
                    }
                    if (!paidByWallet) {
                        this.markRollback();
                        return this.fail(r, "\u4f1a\u5458\u4f59\u989d\u4e0d\u8db3\u6216\u5df2\u88ab\u5176\u4ed6\u8bbe\u5907\u6263\u8d70\uff0c\u672c\u5355\u672a\u6536\u6210\u3001\u672a\u6263\u6b3e");
                    }
                }
                BigDecimal remainingPay = declaredAmount.subtract(couponDeductAmt).subtract(balanceDeduct);
                if (remainingPay.signum() < 0) {
                    remainingPay = BigDecimal.ZERO;
                }
                final boolean fullyDeducted = remainingPay.signum() == 0;
                if (fullyDeducted) {
                    o.setStatus("PAID");
                    o.setPayTime(LocalDateTime.now());
                    o.setPaymentMethod(this.payComposition(couponDeductAmt, balanceDeduct));
                    this.orderRepo.save((Object)o);
                }
                Long siteOrderId = null;
                if (this.siteOrderRepo != null) {
                    try {
                        final Order so = new Order();
                        so.setOrderNo(o.getOrderNo());
                        so.setSiteId(storeId);
                        so.setUserId(Long.valueOf(0L));
                        so.setPhone(o.getConsumerPhone());
                        so.setReceiverName(o.getConsumerName());
                        so.setShippingAddress(o.getShippingAddress());
                        so.setTotalAmount(this.nvl(o.getTotalAmount()));
                        so.setDiscountAmount(this.nvl(o.getDiscountAmount()));
                        so.setStatus((o.getStatus() != null) ? o.getStatus() : "PENDING");
                        so.setFulfillmentType("STORE_PICKUP".equals(pmFinal) ? "self_pickup" : "delivery");
                        so.setProcessingStatus((o.getProcessingStatus() != null) ? o.getProcessingStatus() : "PENDING");
                        so.setPayTime(o.getPayTime());
                        so.setCreatedAt(LocalDateTime.now());
                        so.setUpdatedAt(LocalDateTime.now());
                        if (o.getRightSph() != null) {
                            so.setRSph(o.getRightSph().toString());
                        }
                        if (o.getRightCyl() != null) {
                            so.setRCyl(o.getRightCyl().toString());
                        }
                        if (o.getRightAxis() != null) {
                            so.setRAxis(o.getRightAxis().toString());
                        }
                        if (o.getLeftSph() != null) {
                            so.setLSph(o.getLeftSph().toString());
                        }
                        if (o.getLeftCyl() != null) {
                            so.setLCyl(o.getLeftCyl().toString());
                        }
                        if (o.getLeftAxis() != null) {
                            so.setLAxis(o.getLeftAxis().toString());
                        }
                        if (o.getLeftPd() != null) {
                            so.setPd(o.getLeftPd().toString());
                        }
                        siteOrderId = ((Order)this.siteOrderRepo.save((Object)so)).getId();
                    }
                    catch (final Exception se) {
                        MerchantAppAiController.log.warn("[AI\u5f00\u5355] \u540c\u6b65\u524d\u53f0\u8ba2\u5355\u5931\u8d25\uff08\u4e0d\u5f71\u54cd\u5f00\u5355\uff09orderNo={}", (Object)o.getOrderNo(), (Object)se);
                    }
                }
                r.put("orderNo", o.getOrderNo());
                r.put("siteOrderId", siteOrderId);
                if (this.orderItemRepo != null && siteOrderId != null) {
                    try {
                        for (final Map<String, Object> it2 : items) {
                            final OrderItem oi = new OrderItem();
                            oi.setOrderId(siteOrderId);
                            final String type = it2.get("type");
                            final Long pid = it2.get("productId");
                            final String pname = it2.get("name");
                            final int qty = it2.get("qty");
                            final BigDecimal price = it2.get("price");
                            if ("LENS".equals(type)) {
                                oi.setItemType("LENS");
                                oi.setLensId(pid);
                                oi.setLensName(pname);
                            }
                            else {
                                oi.setItemType("FRAME");
                                oi.setFrameId(pid);
                                oi.setFrameName(pname);
                                oi.setFrameImage((String)it2.get("image"));
                            }
                            oi.setQuantity(Integer.valueOf(qty));
                            oi.setPrice(price);
                            oi.setSubtotal(price.multiply(BigDecimal.valueOf(qty)));
                            oi.setMaterial((String)it2.get("material"));
                            oi.setSpec((String)it2.get("spec"));
                            oi.setColor((String)it2.get("color"));
                            oi.setIsDiscountable(Boolean.valueOf(it2.get("discountable")));
                            this.orderItemRepo.save((Object)oi);
                        }
                    }
                    catch (final Exception ie) {
                        MerchantAppAiController.log.warn("[AI\u5f00\u5355] \u8ba2\u5355#{} \u5546\u54c1\u660e\u7ec6\u884c\u5199\u5165\u5931\u8d25\uff08\u4e0d\u5f71\u54cd\u5f00\u5355\uff09", (Object)o.getId(), (Object)ie);
                    }
                }
                if (!ovName.isEmpty()) {
                    d.setCustomerName(ovName);
                }
                if (!ovPhone.isEmpty()) {
                    d.setCustomerPhone(ovPhone);
                }
                if (ovAmount != null) {
                    d.setTotalAmount(ovAmount);
                }
                d.setDraftStatus("CONFIRMED");
                d.setFormalOrderId(o.getId());
                d.setPickupMethod(pmFinal);
                d.setShippingAddress(addrFinal.isEmpty() ? null : addrFinal);
                d.setPaymentMethod(paymentMethod.isEmpty() ? "WECHAT" : paymentMethod);
                d.setPackageId((pkg != null) ? pkg.get("id") : null);
                d.setConfirmedBy(staffId);
                d.setConfirmedAt(LocalDateTime.now());
                d.setItemsJson(this.serializeItems(items));
                d.setUpdatedAt(LocalDateTime.now());
                String codeUrl2 = null;
                if (!fullyDeducted) {
                    codeUrl2 = this.ensurePayCode(d, o, storeId, r, remainingPay);
                }
                this.draftRepo.save((Object)d);
                r.put("orderId", o.getId());
                r.put("actualPayAmount", o.getActualPayAmount());
                r.put("couponDeduct", couponDeductAmt);
                r.put("balanceDeduct", balanceDeduct);
                r.put("payableAmount", remainingPay);
                r.put("orderStatus", o.getStatus());
                r.put("goodsTotal", goodsTotal);
                r.put("itemCount", items.size());
                if (pkg != null) {
                    r.put("package", pkg);
                }
                if (fullyDeducted) {
                    r.put("paidByDeduction", true);
                    r.put("message", "\u5238\u4e0e\u4f59\u989d\u5df2\u5168\u989d\u62b5\u6263\u5b9e\u6536 " + String.valueOf(declaredAmount) + " \u5143\uff0c\u672c\u5355\u5df2\u6536\u6b3e\uff0c\u65e0\u9700\u626b\u7801");
                }
                else if (codeUrl2 != null) {
                    r.put("codeUrl", codeUrl2);
                    r.put("message", "\u8ba2\u5355\u5df2\u751f\u6210\uff0c\u8fd8\u9700\u626b\u7801\u652f\u4ed8 " + String.valueOf(remainingPay) + " \u5143" + ((couponDeductAmt.signum() > 0) ? /* invokedynamic(!) */ProcyonInvokeDynamicHelper_3.invoke(String.valueOf(couponDeductAmt)) : "") + ((balanceDeduct.signum() > 0) ? /* invokedynamic(!) */ProcyonInvokeDynamicHelper_4.invoke(String.valueOf(balanceDeduct)) : ""));
                }
                else {
                    r.put("payFailed", true);
                    r.put("message", "\u8ba2\u5355\u5df2\u751f\u6210\uff0c\u4f46\u4ed8\u6b3e\u7801\u751f\u6210\u5931\u8d25\u2014\u2014\u8bf7\u70b9\u51fb\u300c\u786e\u8ba4\u5f00\u5355\u300d\u91cd\u8bd5\u8865\u7801\uff0c\u8ba2\u5355\u4e0d\u4f1a\u91cd\u590d\u521b\u5efa");
                }
            }
        }
        catch (final Exception e) {
            this.markRollback();
            MerchantAppAiController.log.error("[AI\u5f00\u5355] \u786e\u8ba4\u5931\u8d25 draft={}", body.get("draftId"), (Object)e);
            r.put("success", false);
            r.put("message", "\u786e\u8ba4\u5931\u8d25\uff1a" + e.getMessage());
        }
        return r;
    }
    
    private Map<String, Object> precheck(final AiSalesAgentOrderDraft d, final Long storeId, final String ovName, final String ovPhone, final BigDecimal ovAmount, final String pickupMethod, final String shippingAddress, final Long packageIdSel) {
        final Map<String, Object> out = new LinkedHashMap<String, Object>();
        final List<String> miss = new ArrayList<String>();
        final String custName = ovName.isEmpty() ? this.str(d.getCustomerName()) : ovName;
        final String custPhone = ovPhone.isEmpty() ? this.str(d.getCustomerPhone()) : ovPhone;
        final BigDecimal declared = (ovAmount != null) ? ovAmount : this.nvl(d.getTotalAmount());
        final BigDecimal fee = this.nvl(d.getProcessingFee());
        String pm = pickupMethod.isEmpty() ? this.str(d.getPickupMethod()) : pickupMethod;
        if (pm.isEmpty()) {
            pm = "STORE_PICKUP";
        }
        final String addr = shippingAddress.isEmpty() ? this.str(d.getShippingAddress()) : shippingAddress;
        Long factoryId = null;
        if (this.storeRepo != null) {
            try {
                final Store st = this.storeRepo.findById((Object)storeId).orElse(null);
                if (st != null) {
                    factoryId = st.getFactoryId();
                }
            }
            catch (final Exception se) {
                MerchantAppAiController.log.warn("[AI\u5f00\u5355] \u67e5\u95e8\u5e97\u5546\u5bb6\u5f52\u5c5e\u5931\u8d25 storeId={}", (Object)storeId, (Object)se);
            }
        }
        final List<MerchantProduct> pool = new ArrayList<MerchantProduct>();
        if (this.productRepo != null && factoryId != null) {
            for (final MerchantProduct p : this.productRepo.findByFactoryId(factoryId)) {
                if (p.getName() == null) {
                    continue;
                }
                if (p.getStatus() != null && !"ACTIVE".equals(p.getStatus())) {
                    continue;
                }
                if ("mall_only".equals(p.getGoodsScope())) {
                    continue;
                }
                pool.add(p);
            }
        }
        final List<Map<String, Object>> items = new ArrayList<Map<String, Object>>();
        final List<String> unmatched = new ArrayList<String>();
        boolean hasItems = false;
        final String itemsJson = d.getItemsJson();
        if (itemsJson != null && !itemsJson.trim().isEmpty() && !itemsJson.trim().equals("[]")) {
            try {
                final JsonNode arr = this.objectMapper.readTree(itemsJson);
                if (arr.isArray()) {
                    for (final JsonNode n : arr) {
                        final String code = n.path("code").asText("").trim();
                        final int qty = Math.max(1, n.path("qty").asInt(1));
                        if (code.isEmpty()) {
                            continue;
                        }
                        hasItems = true;
                        final MerchantProduct p2 = this.resolveProduct(pool, code);
                        if (p2 == null) {
                            unmatched.add(code);
                        }
                        else {
                            items.add(this.buildItem(code, p2, this.isLensProduct(p2) ? "LENS" : "FRAME", qty));
                        }
                    }
                }
            }
            catch (final Exception e) {
                MerchantAppAiController.log.warn("[AI\u5f00\u5355] \u8349\u7a3f#{} items_json \u89e3\u6790\u5931\u8d25\uff0c\u9000\u5316\u4e3a\u540d\u79f0\u5339\u914d\uff1a{}", new Object[] { d.getId(), itemsJson, e });
            }
        }
        if (!hasItems) {
            final MerchantProduct fp = this.matchByName(pool, d.getFrameName());
            if (fp != null) {
                items.add(this.buildItem(d.getFrameName(), fp, this.isLensProduct(fp) ? "LENS" : "FRAME", 1));
            }
            else if (!this.str(d.getFrameName()).isEmpty()) {
                unmatched.add(d.getFrameName());
            }
            final MerchantProduct lp = this.matchByName(pool, d.getLensName());
            if (lp != null) {
                items.add(this.buildItem(d.getLensName(), lp, this.isLensProduct(lp) ? "LENS" : "FRAME", 1));
            }
            else if (!this.str(d.getLensName()).isEmpty()) {
                unmatched.add(d.getLensName());
            }
        }
        final List<Map<String, Object>> candidates = new ArrayList<Map<String, Object>>();
        if (this.packageRepo != null && !items.isEmpty()) {
            final Set<Long> ids = new LinkedHashSet<Long>();
            boolean allQtyOne = true;
            for (final Map<String, Object> it : items) {
                ids.add(it.get("productId"));
                if (it.get("qty") != 1) {
                    allQtyOne = false;
                }
            }
            if (allQtyOne) {
                for (final PrescriptionPackage p3 : this.packageRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "ACTIVE")) {
                    final Set<Long> ps = this.parseProductIds(p3.getProductIds());
                    if (!ps.isEmpty()) {
                        if (!ps.equals(ids)) {
                            continue;
                        }
                        final Map<String, Object> m = new LinkedHashMap<String, Object>();
                        m.put("id", p3.getId());
                        m.put("name", p3.getPackageName());
                        m.put("price", this.nvl(p3.getPrice()));
                        BigDecimal sum = BigDecimal.ZERO;
                        for (final Map<String, Object> it2 : items) {
                            sum = sum.add(it2.get("price").multiply(BigDecimal.valueOf(it2.get("qty"))));
                        }
                        m.put("sumOfParts", sum);
                        m.put("saving", sum.subtract(this.nvl(p3.getPrice())));
                        candidates.add(m);
                    }
                }
            }
        }
        Map<String, Object> pkg = null;
        if (packageIdSel != null) {
            for (final Map<String, Object> c : candidates) {
                if (packageIdSel.equals(c.get("id"))) {
                    pkg = c;
                    break;
                }
            }
        }
        if (pkg == null && candidates.size() == 1) {
            pkg = candidates.get(0);
        }
        if (custName.isEmpty()) {
            miss.add("\u59d3\u540d");
        }
        if (custPhone.isEmpty()) {
            miss.add("\u624b\u673a\u53f7");
        }
        if (!this.hasRx(this.parseRx(d.getPrescription()))) {
            miss.add("\u9a8c\u5149\u5904\u65b9");
        }
        if (items.isEmpty()) {
            miss.add("\u5546\u54c1\uff08\u7f16\u7801\u672a\u8bc6\u522b\u6216\u5546\u54c1\u5e93\u65e0\u6b64\u8d27\uff09");
        }
        if (declared.compareTo(BigDecimal.ZERO) <= 0) {
            miss.add("\u5b9e\u6536\u91d1\u989d\uff08\u987b\u5927\u4e8e 0\uff09");
        }
        if (!storeId.equals(d.getStoreId())) {
            miss.add("\u8349\u7a3f\u4e0d\u5c5e\u4e8e\u672c\u5e97");
        }
        if (!"PENDING".equals(d.getDraftStatus())) {
            miss.add("\u8349\u7a3f\u5df2\u5904\u7406\u8fc7");
        }
        if (("AGENT_DELIVERY".equals(pm) || "EXPRESS".equals(pm)) && addr.isEmpty()) {
            miss.add("\u6536\u8d27\u5730\u5740\uff08" + ("AGENT_DELIVERY".equals(pm) ? "\u4ee3\u53d1\u8d27" : "\u5feb\u9012") + "\u5fc5\u586b\uff09");
        }
        if (candidates.size() > 1 && pkg == null) {
            miss.add("\u9009\u62e9\u5957\u9910\uff08\u547d\u4e2d " + candidates.size() + " \u4e2a\uff0c\u8bf7\u6307\u5b9a\uff09");
        }
        BigDecimal goodsTotal;
        if (pkg != null) {
            goodsTotal = pkg.get("price");
        }
        else {
            goodsTotal = BigDecimal.ZERO;
            for (final Map<String, Object> it : items) {
                goodsTotal = goodsTotal.add(it.get("price").multiply(BigDecimal.valueOf(it.get("qty"))));
            }
        }
        goodsTotal = goodsTotal.add(fee);
        Map<String, Object> member = null;
        final List<Map<String, Object>> coupons = new ArrayList<Map<String, Object>>();
        final Map<String, Object> balance = new LinkedHashMap<String, Object>();
        balance.put("hasWallet", false);
        balance.put("cash", BigDecimal.ZERO);
        balance.put("bonus", BigDecimal.ZERO);
        balance.put("frozen", BigDecimal.ZERO);
        balance.put("available", BigDecimal.ZERO);
        if (this.memberRepo != null && !custPhone.isEmpty()) {
            try {
                final StoreMember i = this.memberRepo.findByStoreIdAndPhone(storeId, custPhone).orElse(null);
                if (i != null) {
                    member = new LinkedHashMap<String, Object>();
                    member.put("id", i.getId());
                    member.put("name", MemberNames.of(i));
                    member.put("phone", custPhone);
                    member.put("level", this.str(i.getMemberLevel()));
                    member.put("points", i.getPoints());
                    if (this.couponRecordRepo != null && this.couponRepo != null) {
                        final LocalDateTime now = LocalDateTime.now();
                        for (final CouponRecord cr : this.couponRecordRepo.findByMemberIdOrderByClaimedAtDesc(i.getId())) {
                            if (!"AVAILABLE".equals(cr.getStatus())) {
                                continue;
                            }
                            final Coupon c2 = this.couponRepo.findById((Object)cr.getCouponId()).orElse(null);
                            if (c2 == null) {
                                continue;
                            }
                            if (!"ACTIVE".equals(c2.getStatus())) {
                                continue;
                            }
                            if (c2.getStartTime() != null && now.isBefore(c2.getStartTime())) {
                                continue;
                            }
                            if (c2.getEndTime() != null && now.isAfter(c2.getEndTime())) {
                                continue;
                            }
                            if (c2.getUsedQuantity() >= c2.getTotalQuantity()) {
                                continue;
                            }
                            if (c2.getThresholdAmount() != null && declared.compareTo(c2.getThresholdAmount()) < 0) {
                                continue;
                            }
                            final Map<String, Object> cm = new LinkedHashMap<String, Object>();
                            cm.put("id", c2.getId());
                            cm.put("recordId", cr.getId());
                            cm.put("title", this.str(c2.getTitle()));
                            cm.put("couponType", this.str(c2.getCouponType()));
                            cm.put("discountAmount", c2.getDiscountAmount());
                            cm.put("discountRate", c2.getDiscountRate());
                            cm.put("thresholdAmount", c2.getThresholdAmount());
                            cm.put("deduct", this.couponDeduct(c2, declared));
                            coupons.add(cm);
                        }
                    }
                    if (this.walletRepo != null) {
                        final MemberWallet w = this.walletRepo.findByMemberId(i.getId()).orElse(null);
                        if (w != null) {
                            final BigDecimal cash = this.nvl(w.getCashBalance());
                            final BigDecimal bonus = this.nvl(w.getBonusBalance());
                            final BigDecimal frozen = this.nvl(w.getFrozenBalance());
                            balance.put("hasWallet", true);
                            balance.put("cash", cash);
                            balance.put("bonus", bonus);
                            balance.put("frozen", frozen);
                            balance.put("available", cash.add(bonus).subtract(frozen).max(BigDecimal.ZERO));
                        }
                    }
                }
            }
            catch (final Exception e2) {
                MerchantAppAiController.log.warn("[AI\u5f00\u5355] \u67e5\u4f1a\u5458/\u5238/\u4f59\u989d\u5931\u8d25 phone={}", (Object)custPhone, (Object)e2);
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
        out.put("package", pkg);
        out.put("packageCandidates", candidates);
        out.put("goodsTotal", goodsTotal);
        out.put("missing", miss);
        out.put("member", member);
        out.put("coupons", coupons);
        out.put("balance", balance);
        return out;
    }
    
    private BigDecimal couponDeduct(final Coupon c, final BigDecimal declared) {
        if (c == null) {
            return null;
        }
        final String t = (c.getCouponType() == null) ? "" : c.getCouponType().trim().toUpperCase();
        BigDecimal amt = null;
        if ("FULL_REDUCTION".equals(t) || "NO_THRESHOLD".equals(t)) {
            amt = c.getDiscountAmount();
        }
        if (amt == null || amt.compareTo(BigDecimal.ZERO) <= 0) {
            return null;
        }
        if (declared != null && declared.compareTo(BigDecimal.ZERO) > 0 && amt.compareTo(declared) > 0) {
            amt = declared;
        }
        return amt.setScale(2, RoundingMode.HALF_UP);
    }
    
    private Map<String, Object> fail(final Map<String, Object> r, final String msg) {
        r.put("success", false);
        r.put("message", msg);
        return r;
    }
    
    private void markRollback() {
        try {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
        catch (final Exception ex) {}
    }
    
    private Long parseIdOrNull(final Object v) {
        if (v == null) {
            return null;
        }
        final String s = String.valueOf(v).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) {
            return null;
        }
        try {
            final long n = Long.parseLong(s);
            return (n > 0L) ? Long.valueOf(n) : null;
        }
        catch (final NumberFormatException e) {
            return null;
        }
    }
    
    private BigDecimal parseMoney(final Object v) {
        if (v == null) {
            return BigDecimal.ZERO;
        }
        final String s = String.valueOf(v).trim();
        if (s.isEmpty() || "null".equalsIgnoreCase(s)) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(s);
        }
        catch (final NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }
    
    private String payComposition(final BigDecimal coupon, final BigDecimal balance) {
        final boolean c = coupon != null && coupon.signum() > 0;
        final boolean b = balance != null && balance.signum() > 0;
        if (c && b) {
            return "COMBINED";
        }
        if (c) {
            return "COUPON";
        }
        if (b) {
            return "BALANCE";
        }
        return "WECHAT";
    }
    
    private BigDecimal remainingPayable(final SpectacleOrder o) {
        final BigDecimal total = this.nvl(o.getActualPayAmount());
        BigDecimal deducted = BigDecimal.ZERO;
        try {
            if (this.couponRecordRepo != null && o.getId() != null) {
                final BigDecimal c = this.couponRecordRepo.sumUsedAmountByOrderId(o.getId());
                if (c != null) {
                    deducted = deducted.add(c);
                }
            }
            if (this.walletTxRepo != null && o.getId() != null) {
                for (final WalletTransaction tx : this.walletTxRepo.findBySourceOrderIdAndTxType(o.getId(), "CONSUME")) {
                    if (tx.getAmount() != null) {
                        deducted = deducted.add(tx.getAmount());
                    }
                }
            }
        }
        catch (final Exception e) {
            MerchantAppAiController.log.error("[AI\u5f00\u5355] \u67e5\u8ba2\u5355\u5df2\u62b5\u6263\u91d1\u989d\u5931\u8d25\uff0c\u4e3a\u9632\u591a\u6536\u6682\u4e0d\u51fa\u7801 orderId={}", (Object)o.getId(), (Object)e);
            return BigDecimal.ZERO;
        }
        final BigDecimal rest = total.subtract(deducted);
        return (rest.signum() < 0) ? BigDecimal.ZERO : rest;
    }
    
    private boolean isLensProduct(final MerchantProduct p) {
        final String pt = (p.getType() == null) ? "" : p.getType().trim().toUpperCase();
        return "LENS".equals(pt) || (pt.isEmpty() && this.nameLooksLens(p.getName()));
    }
    
    private boolean nameLooksLens(final String nm) {
        if (nm == null) {
            return false;
        }
        final String s = nm.trim();
        if (s.isEmpty()) {
            return false;
        }
        if (s.contains("\u955c\u7247") || s.contains("\u955c\u67b6")) {
            return s.contains("\u955c\u7247") && !s.contains("\u955c\u67b6");
        }
        return s.contains("\u9690\u5f62") || s.contains("\u62a4\u7406\u6db2") || s.contains("\u7f8e\u77b3") || (!s.contains("\u773c\u955c") && !s.contains("\u58a8\u955c") && !s.contains("\u592a\u9633\u955c") && !s.contains("\u955c\u6846") && !s.contains("\u955c\u76d2") && !s.contains("\u955c\u5e03") && !s.contains("\u955c\u94fe") && !s.contains("\u955c\u817f") && (s.contains("\u8001\u82b1\u955c") || s.contains("\u8fdc\u89c6\u955c") || s.contains("\u8fd1\u89c6\u955c") || s.contains("\u62a4\u76ee\u955c") || s.contains("\u591c\u89c6\u955c")));
    }
    
    private MerchantProduct resolveProduct(final List<MerchantProduct> pool, final String codeOrName) {
        if (codeOrName == null || codeOrName.trim().isEmpty()) {
            return null;
        }
        final String kw = codeOrName.trim();
        for (final MerchantProduct p : pool) {
            if (kw.equalsIgnoreCase(this.str(p.getProductNo()))) {
                return p;
            }
        }
        for (final MerchantProduct p : pool) {
            if (kw.equalsIgnoreCase(this.str(p.getProductCode()))) {
                return p;
            }
        }
        return this.matchByName(pool, kw);
    }
    
    private MerchantProduct matchByName(final List<MerchantProduct> pool, final String name) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        final String kw = name.trim().toLowerCase();
        final boolean wantLens = this.nameLooksLens(name);
        final List<MerchantProduct> hits = new ArrayList<MerchantProduct>();
        for (final MerchantProduct p : pool) {
            if (p.getName() == null) {
                continue;
            }
            if (this.isLensProduct(p) != wantLens) {
                continue;
            }
            final String pn = p.getName().trim().toLowerCase();
            if (!pn.equals(kw) && !pn.contains(kw) && !kw.contains(pn)) {
                continue;
            }
            hits.add(p);
        }
        for (final MerchantProduct p : hits) {
            if (p.getName().trim().toLowerCase().equals(kw)) {
                return p;
            }
        }
        return (hits.size() == 1) ? hits.get(0) : null;
    }
    
    private Map<String, Object> buildItem(final String code, final MerchantProduct p, final String type, final int qty) {
        final Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("code", code);
        m.put("productId", p.getId());
        m.put("name", p.getName());
        m.put("type", type);
        m.put("qty", qty);
        m.put("price", this.nvl(p.getRetailPrice()));
        m.put("spec", this.specOf(p));
        m.put("material", this.str(p.getMaterial()).isEmpty() ? null : p.getMaterial());
        m.put("color", null);
        m.put("discountable", !Boolean.TRUE.equals(p.getNotDiscountable()));
        m.put("image", p.getMainImage());
        m.put("matched", true);
        return m;
    }
    
    private String specOf(final MerchantProduct p) {
        final StringBuilder sb = new StringBuilder();
        final String ri = this.str(p.getLensRefractiveIndex());
        final String dr = this.str(p.getDegreeRange());
        if (!ri.isEmpty()) {
            sb.append("\u6298\u5c04\u7387").append(ri);
        }
        if (!dr.isEmpty()) {
            if (sb.length() > 0) {
                sb.append("\uff5c");
            }
            sb.append("\u5ea6\u6570").append(dr);
        }
        return (sb.length() == 0) ? null : sb.toString();
    }
    
    private Set<Long> parseProductIds(final String json) {
        final Set<Long> s = new LinkedHashSet<Long>();
        if (json == null || json.trim().isEmpty()) {
            return s;
        }
        try {
            final JsonNode arr = this.objectMapper.readTree(json);
            if (arr.isArray()) {
                for (final JsonNode n : arr) {
                    final long v = n.asLong(0L);
                    if (v > 0L) {
                        s.add(v);
                    }
                }
            }
        }
        catch (final Exception e) {
            MerchantAppAiController.log.warn("[AI\u5f00\u5355] \u5957\u9910 product_ids \u89e3\u6790\u5931\u8d25\uff1a{}", (Object)json, (Object)e);
        }
        return s;
    }
    
    private String serializeItems(final List<Map<String, Object>> items) {
        final StringBuilder sb = new StringBuilder("[");
        for (final Map<String, Object> it : items) {
            if (sb.length() > 1) {
                sb.append(",");
            }
            sb.append("{\"code\":\"").append(this.str(it.get("code")).replace("\\", "\\\\").replace("\"", "\\\"")).append("\",\"qty\":").append(it.get("qty")).append("}");
        }
        sb.append("]");
        return sb.toString();
    }
    
    private String localPathOfAiUrl(final String url) {
        try {
            String u = (url == null) ? "" : url.trim();
            if (u.isEmpty()) {
                return null;
            }
            if (u.startsWith("http://") || u.startsWith("https://")) {
                final int idx = u.indexOf(47, u.indexOf("//") + 2);
                u = ((idx > 0) ? u.substring(idx) : "");
            }
            final String prefix = "/merchant/ai-files/";
            if (u.startsWith(prefix)) {
                u = u.substring(prefix.length());
            }
            u = u.replaceAll("^/+", "");
            if (u.isEmpty() || u.contains("..")) {
                return null;
            }
            final Path root = Paths.get(this.aiUploadDir, new String[0]).toAbsolutePath().normalize();
            final Path target = root.resolve(u).normalize();
            if (!target.startsWith(root)) {
                return null;
            }
            return target.toString();
        }
        catch (final Exception e) {
            return null;
        }
    }
    
    private Map<String, Object> callAgentChat(final Map<String, Object> req) {
        final Map<String, Object> out = new HashMap<String, Object>();
        try {
            final AgentRequest ar = new AgentRequest();
            final String agentType = this.str(req.get("agentType"));
            ar.setAgentType(agentType.isEmpty() ? "ORDER_ASSIST" : agentType);
            String input = this.str(req.get("userInput"));
            if (input.isEmpty()) {
                input = this.str(req.get("message"));
            }
            ar.setUserInput(input);
            ar.setStoreId(MerchantAppContext.currentStoreId());
            ar.setUserId(MerchantAppContext.currentStaffId());
            ar.setUsername(MerchantAppContext.currentRealName());
            ar.setUserRole(MerchantAppContext.currentRole());
            ar.setSource("APP");
            final String sessionId = this.str(req.get("sessionId"));
            if (!sessionId.isEmpty()) {
                ar.setSessionId(sessionId);
            }
            final Object mt = req.get("maxTokens");
            if (mt instanceof final Number n) {
                ar.setMaxTokens(n.intValue());
            }
            final Object img = req.get("imageUrl");
            if (img != null && !String.valueOf(img).trim().isEmpty()) {
                ar.getImageUrls().add(String.valueOf(img).trim());
            }
            final Object imgs = req.get("imageUrls");
            if (imgs instanceof final List list) {
                for (final Object o : list) {
                    final String u = (o == null) ? "" : String.valueOf(o).trim();
                    if (!u.isEmpty() && !ar.getImageUrls().contains(u)) {
                        ar.getImageUrls().add(u);
                    }
                }
            }
            final Object ctx = req.get("context");
            if (ctx instanceof final Map map) {
                ar.getContext().putAll(map);
            }
            final AgentResponse resp = this.agentRouter.route(ar);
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
        }
        catch (final Exception e) {
            out.put("success", false);
            out.put("message", "Agent \u8c03\u7528\u5931\u8d25\uff1a" + e.getMessage());
            return out;
        }
    }
    
    private AiSalesAgentOrderDraft draftByIdOf(final Map<String, Object> agentResp) {
        if (agentResp == null) {
            return null;
        }
        Object did = agentResp.get("draftId");
        if (did == null) {
            final Object dd = agentResp.get("draftData");
            if (dd instanceof final Map map) {
                did = map.get("draftId");
            }
        }
        if (did instanceof final Number n) {
            return this.draftRepo.findById((Object)n.longValue()).orElse(null);
        }
        if (did instanceof String && !((String)did).isEmpty()) {
            try {
                return this.draftRepo.findById((Object)Long.valueOf((String)did)).orElse(null);
            }
            catch (final NumberFormatException ex) {}
        }
        return null;
    }
    
    private static String nz(final String s) {
        if (s == null) {
            return "";
        }
        final String t = s.trim();
        return "null".equalsIgnoreCase(t) ? "" : t;
    }
    
    private Map<String, Object> toDraftJson(final AiSalesAgentOrderDraft d) {
        final Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", d.getId());
        m.put("draftStatus", d.getDraftStatus());
        m.put("consumerName", nz(d.getCustomerName()));
        m.put("consumerPhone", nz(d.getCustomerPhone()));
        m.put("prescription", this.parseRx(d.getPrescription()));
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
        m.put("createdAt", (d.getCreatedAt() == null) ? null : d.getCreatedAt().toString());
        return m;
    }
    
    private Map<String, Object> parseRx(final String json) {
        if (json == null || json.trim().isEmpty()) {
            return new LinkedHashMap<String, Object>();
        }
        try {
            final Object o = this.objectMapper.readValue(json, (Class)Object.class);
            return (o instanceof Map) ? ((Map)o) : new LinkedHashMap<String, Object>();
        }
        catch (final Exception e) {
            return new LinkedHashMap<String, Object>();
        }
    }
    
    private boolean hasRx(final Map<String, Object> rx) {
        return rx != null && !rx.isEmpty() && (rx.get("rightSph") != null || rx.get("leftSph") != null);
    }
    
    private String str(final Object v) {
        return (v == null) ? "" : String.valueOf(v);
    }
    
    private BigDecimal nvl(final BigDecimal v) {
        return (v == null) ? BigDecimal.ZERO : v;
    }
    
    private String genOrderNo() {
        return "GO" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss")) + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }
    
    private String ensurePayCode(final AiSalesAgentOrderDraft d, final SpectacleOrder o, final Long storeId, final Map<String, Object> r, final BigDecimal payAmount) {
        if (payAmount == null || payAmount.signum() <= 0) {
            return null;
        }
        if (d.getPayQrCode() != null && !d.getPayQrCode().trim().isEmpty()) {
            return d.getPayQrCode();
        }
        try {
            final PaymentRecord rec = this.wechatPayService.createNativePayment(storeId, o.getId(), "sj.lenscabin.com", payAmount);
            d.setPayQrCode(rec.getCodeUrl());
            r.put("outTradeNo", rec.getOutTradeNo());
            MerchantAppAiController.log.info("[AI\u5f00\u5355\u95ed\u73af] \u8349\u7a3f#{} \u8ba2\u5355{} \u4ed8\u6b3e\u7801\u5df2\u751f\u6210 outTradeNo={} amount={}\uff08\u5b9e\u6536{} \u2212 \u5df2\u62b5\u6263\uff09", new Object[] { d.getId(), o.getId(), rec.getOutTradeNo(), rec.getAmount(), o.getActualPayAmount() });
            return rec.getCodeUrl();
        }
        catch (final Exception pe) {
            MerchantAppAiController.log.error("[AI\u5f00\u5355\u95ed\u73af] \u8349\u7a3f#{} \u8ba2\u5355{} \u4ed8\u6b3e\u7801\u751f\u6210\u5931\u8d25", new Object[] { d.getId(), o.getId(), pe });
            r.put("payError", pe.getMessage());
            return null;
        }
    }
    
    private BigDecimal dec(final Object v) {
        if (v == null) {
            return null;
        }
        final String s = String.valueOf(v).trim();
        if (s.isEmpty()) {
            return null;
        }
        try {
            return new BigDecimal(s);
        }
        catch (final NumberFormatException e) {
            return null;
        }
    }
    
    private Integer axis(final Object v) {
        final BigDecimal d = this.dec(v);
        if (d == null) {
            return null;
        }
        final int i = d.intValue();
        return (i > 0 && i <= 180) ? Integer.valueOf(i) : null;
    }
    
    static {
        log = LoggerFactory.getLogger((Class)MerchantAppAiController.class);
    }
    
    // This helper class was generated by Procyon to approximate the behavior of an
    // 'invokedynamic' instruction that it doesn't know how to interpret.
    private static final class ProcyonInvokeDynamicHelper_1
    {
        private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
        private static MethodHandle handle;
        private static volatile int fence;
        
        private static MethodHandle handle() {
            final MethodHandle handle = ProcyonInvokeDynamicHelper_1.handle;
            if (handle != null)
                return handle;
            return ProcyonInvokeDynamicHelper_1.ensureHandle();
        }
        
        private static MethodHandle ensureHandle() {
            ProcyonInvokeDynamicHelper_1.fence = 0;
            MethodHandle handle = ProcyonInvokeDynamicHelper_1.handle;
            if (handle == null) {
                MethodHandles.Lookup lookup = ProcyonInvokeDynamicHelper_1.LOOKUP;
                try {
                    handle = ((CallSite)StringConcatFactory.makeConcatWithConstants(lookup, "makeConcatWithConstants", MethodType.methodType(String.class, String.class), " · \u0001")).dynamicInvoker();
                }
                catch (Throwable t) {
                    throw new UndeclaredThrowableException(t);
                }
                ProcyonInvokeDynamicHelper_1.fence = 1;
                ProcyonInvokeDynamicHelper_1.handle = handle;
                ProcyonInvokeDynamicHelper_1.fence = 0;
            }
            return handle;
        }
        
        private static String invoke(String p0) {
            try {
                return ProcyonInvokeDynamicHelper_1.handle().invokeExact(p0);
            }
            catch (Throwable t) {
                throw new UndeclaredThrowableException(t);
            }
        }
    }
    
    // This helper class was generated by Procyon to approximate the behavior of an
    // 'invokedynamic' instruction that it doesn't know how to interpret.
    private static final class ProcyonInvokeDynamicHelper_2
    {
        private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
        private static MethodHandle handle;
        private static volatile int fence;
        
        private static MethodHandle handle() {
            final MethodHandle handle = ProcyonInvokeDynamicHelper_2.handle;
            if (handle != null)
                return handle;
            return ProcyonInvokeDynamicHelper_2.ensureHandle();
        }
        
        private static MethodHandle ensureHandle() {
            ProcyonInvokeDynamicHelper_2.fence = 0;
            MethodHandle handle = ProcyonInvokeDynamicHelper_2.handle;
            if (handle == null) {
                MethodHandles.Lookup lookup = ProcyonInvokeDynamicHelper_2.LOOKUP;
                try {
                    handle = ((CallSite)StringConcatFactory.makeConcatWithConstants(lookup, "makeConcatWithConstants", MethodType.methodType(String.class, String.class, String.class), "\uff08\u5957\u9910\uff1a\u0001\uff0c\u5957\u9910\u4ef7 \u0001 \u5143\uff09")).dynamicInvoker();
                }
                catch (Throwable t) {
                    throw new UndeclaredThrowableException(t);
                }
                ProcyonInvokeDynamicHelper_2.fence = 1;
                ProcyonInvokeDynamicHelper_2.handle = handle;
                ProcyonInvokeDynamicHelper_2.fence = 0;
            }
            return handle;
        }
        
        private static String invoke(String p0, String p1) {
            try {
                return ProcyonInvokeDynamicHelper_2.handle().invokeExact(p0, p1);
            }
            catch (Throwable t) {
                throw new UndeclaredThrowableException(t);
            }
        }
    }
    
    // This helper class was generated by Procyon to approximate the behavior of an
    // 'invokedynamic' instruction that it doesn't know how to interpret.
    private static final class ProcyonInvokeDynamicHelper_3
    {
        private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
        private static MethodHandle handle;
        private static volatile int fence;
        
        private static MethodHandle handle() {
            final MethodHandle handle = ProcyonInvokeDynamicHelper_3.handle;
            if (handle != null)
                return handle;
            return ProcyonInvokeDynamicHelper_3.ensureHandle();
        }
        
        private static MethodHandle ensureHandle() {
            ProcyonInvokeDynamicHelper_3.fence = 0;
            MethodHandle handle = ProcyonInvokeDynamicHelper_3.handle;
            if (handle == null) {
                MethodHandles.Lookup lookup = ProcyonInvokeDynamicHelper_3.LOOKUP;
                try {
                    handle = ((CallSite)StringConcatFactory.makeConcatWithConstants(lookup, "makeConcatWithConstants", MethodType.methodType(String.class, String.class), "\uff08\u5238\u5df2\u62b5 \u0001 \u5143\uff09")).dynamicInvoker();
                }
                catch (Throwable t) {
                    throw new UndeclaredThrowableException(t);
                }
                ProcyonInvokeDynamicHelper_3.fence = 1;
                ProcyonInvokeDynamicHelper_3.handle = handle;
                ProcyonInvokeDynamicHelper_3.fence = 0;
            }
            return handle;
        }
        
        private static String invoke(String p0) {
            try {
                return ProcyonInvokeDynamicHelper_3.handle().invokeExact(p0);
            }
            catch (Throwable t) {
                throw new UndeclaredThrowableException(t);
            }
        }
    }
    
    // This helper class was generated by Procyon to approximate the behavior of an
    // 'invokedynamic' instruction that it doesn't know how to interpret.
    private static final class ProcyonInvokeDynamicHelper_4
    {
        private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();
        private static MethodHandle handle;
        private static volatile int fence;
        
        private static MethodHandle handle() {
            final MethodHandle handle = ProcyonInvokeDynamicHelper_4.handle;
            if (handle != null)
                return handle;
            return ProcyonInvokeDynamicHelper_4.ensureHandle();
        }
        
        private static MethodHandle ensureHandle() {
            ProcyonInvokeDynamicHelper_4.fence = 0;
            MethodHandle handle = ProcyonInvokeDynamicHelper_4.handle;
            if (handle == null) {
                MethodHandles.Lookup lookup = ProcyonInvokeDynamicHelper_4.LOOKUP;
                try {
                    handle = ((CallSite)StringConcatFactory.makeConcatWithConstants(lookup, "makeConcatWithConstants", MethodType.methodType(String.class, String.class), "\uff08\u4f59\u989d\u5df2\u62b5 \u0001 \u5143\uff09")).dynamicInvoker();
                }
                catch (Throwable t) {
                    throw new UndeclaredThrowableException(t);
                }
                ProcyonInvokeDynamicHelper_4.fence = 1;
                ProcyonInvokeDynamicHelper_4.handle = handle;
                ProcyonInvokeDynamicHelper_4.fence = 0;
            }
            return handle;
        }
        
        private static String invoke(String p0) {
            try {
                return ProcyonInvokeDynamicHelper_4.handle().invokeExact(p0);
            }
            catch (Throwable t) {
                throw new UndeclaredThrowableException(t);
            }
        }
    }
}

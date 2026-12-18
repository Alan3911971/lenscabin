package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.saas.service.AiOrderNlpService;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin/store/pos")
public class StorePosController {

    private final StoreRepository storeRepository;
    private final StoreMemberRepository memberRepository;
    private final MerchantProductRepository frameRepository;
    private final LensProductRepository lensProductRepository;
    private final PrescriptionRepository prescriptionRepository;
    private final SpectacleOrderRepository orderRepository;
    private final StoreFrameInventoryRepository inventoryRepository;
    private final AiOrderNlpService aiNlp;

    public StorePosController(StoreRepository storeRepository,
                              StoreMemberRepository memberRepository,
                              MerchantProductRepository frameRepository,
                              LensProductRepository lensProductRepository,
                              PrescriptionRepository prescriptionRepository,
                              SpectacleOrderRepository orderRepository,
                              StoreFrameInventoryRepository inventoryRepository,
                              AiOrderNlpService aiNlp) {
        this.storeRepository = storeRepository;
        this.memberRepository = memberRepository;
        this.frameRepository = frameRepository;
        this.lensProductRepository = lensProductRepository;
        this.prescriptionRepository = prescriptionRepository;
        this.orderRepository = orderRepository;
        this.inventoryRepository = inventoryRepository;
        this.aiNlp = aiNlp;
    }

    /**
     * AI 自然语言开单 - 解析店员口语描述,返回预填表单字段.
     *
     * POST /admin/store/pos/ai-parse
     * body: {"text": "张三 13800001111 半框黑TR90 防蓝光1.60 右275左275瞳距62"}
     *
     * → {"code":200, "data": {source, confidence, consumerName, sphRight, ...}}
     */
    @PostMapping(value = "/ai-parse", produces = "application/json")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> aiParse(@RequestBody Map<String, String> body) {
        String text = body.getOrDefault("text", "");
        Long storeId = SessionUtils.currentStoreId();
        Long factoryId = SessionUtils.currentFactoryId();
        // 没登录也允许调用(只用到 NLP 解析,frame/lens 模糊匹配依赖 factoryId,无则跳过)
        Long lookupFactoryId = factoryId != null ? factoryId : 1L;

        AiOrderNlpService.ParsedOrder parsed = aiNlp.parse(lookupFactoryId, text);

        Map<String, Object> data = parsed.toMap();
        Map<String, Object> resp = new HashMap<>();
        resp.put("code", 200);
        resp.put("message", "parsed");
        resp.put("data", data);
        return ResponseEntity.ok(resp);
    }

    @GetMapping({"/", "/orders"})
    public String list(Model model) {
        // Demo: 默认使用storeId=1
        Long storeId = SessionUtils.currentStoreId();
        List<SpectacleOrder> orders = orderRepository.findByStoreIdOrderByCreatedAtDesc(storeId);
        model.addAttribute("orders", orders);
        model.addAttribute("storeId", storeId);

        // 指标卡口径：全量数据（不受来源筛选影响）
        int pending = 0, processing = 0, done = 0;
        for (SpectacleOrder o : orders) {
            if ("PENDING".equals(o.getStatus())) pending++;
            else if ("PROCESSING".equals(o.getStatus())) processing++;
            else if ("PICKED_UP".equals(o.getStatus())) done++;
        }
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("开单总数", orders.size()),
                ListStats.stat("待处理", pending, "warn"),
                ListStats.stat("加工中", processing, "accent"),
                ListStats.stat("已完成", done, "ok")
        ));
        return "admin/store/pos/orders";
    }

    @GetMapping("/create")
    public String createForm(Model model) {
        Long storeId = SessionUtils.currentStoreId();
        model.addAttribute("storeId", storeId);
        // 镜架列表(商家目录 → 商品表 FRAME)
        List<MerchantProduct> frames = frameRepository.findByFactoryIdAndStatus(
                SessionUtils.currentFactoryId() != null ? SessionUtils.currentFactoryId() : 1L, "ACTIVE");
        frames = frames.stream()
                .filter(p -> "FRAME".equalsIgnoreCase(p.getType()) || "镜框".equals(p.getProductCategory()))
                .collect(Collectors.toList());
        model.addAttribute("frames", frames);
        // 镜片列表
        List<LensProduct> lenses = lensProductRepository.findByFactoryId(SessionUtils.currentFactoryId());
        model.addAttribute("lenses", lenses);
        // 会员列表
        List<StoreMember> members = memberRepository.findByStoreId(storeId);
        model.addAttribute("members", members);
        return "admin/store/pos/create";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long memberId,
                       @RequestParam String consumerName,
                       @RequestParam String consumerPhone,
                       @RequestParam Long frameId,
                       @RequestParam Long lensId,
                       @RequestParam(required = false) BigDecimal framePrice,
                       @RequestParam(required = false) BigDecimal lensPrice,
                       @RequestParam(defaultValue = "0") BigDecimal processingFee,
                       @RequestParam String paymentMethod,
                       @RequestParam(defaultValue = "NORMAL") String urgent,
                       @RequestParam(required = false) String notes,
                       // 验光处置单参数
                       @RequestParam(required = false) BigDecimal sphRight,
                       @RequestParam(required = false) BigDecimal sphLeft,
                       @RequestParam(required = false) BigDecimal cylRight,
                       @RequestParam(required = false) BigDecimal cylLeft,
                       @RequestParam(required = false) Integer axisRight,
                       @RequestParam(required = false) Integer axisLeft,
                       @RequestParam(required = false) Integer pdTotal,
                       @RequestParam(required = false) Integer pdRight,
                       @RequestParam(required = false) Integer pdLeft,
                       @RequestParam(required = false) Integer phRight,
                       @RequestParam(required = false) Integer phLeft,
                       @RequestParam(required = false) BigDecimal addRight,
                       @RequestParam(required = false) BigDecimal addLeft) {
        Long storeId = SessionUtils.currentStoreId();

        // 获取镜架/镜片信息
        MerchantProduct frame = frameRepository.findById(frameId).orElse(null);
        LensProduct lens = lensProductRepository.findById(lensId).orElse(null);

        // 保存验光处置单
        Prescription pres = new Prescription();
        pres.setStoreId(storeId);
        pres.setMemberId(memberId);
        pres.setMemberName(consumerName);
        pres.setMemberPhone(consumerPhone);
        pres.setSphRight(sphRight);
        pres.setSphLeft(sphLeft);
        pres.setCylRight(cylRight);
        pres.setCylLeft(cylLeft);
        pres.setAxisRight(axisRight);
        pres.setAxisLeft(axisLeft);
        pres.setPdTotal(pdTotal);
        pres.setPdRight(pdRight);
        pres.setPdLeft(pdLeft);
        pres.setPhRight(phRight);
        pres.setPhLeft(phLeft);
        pres.setAddRight(addRight);
        pres.setAddLeft(addLeft);
        pres.setStaffName("管理员");
        prescriptionRepository.save(pres);

        // 生成订单号
        String orderNo = "LC" + DateTimeFormatter.ofPattern("yyyyMMddHHmmss").format(LocalDateTime.now())
                         + String.format("%04d", new Random().nextInt(10000));

        // 计算价格
        BigDecimal fp = framePrice != null ? framePrice : (frame != null ? frame.getRetailPrice() : BigDecimal.ZERO);
        BigDecimal lp = lensPrice != null ? lensPrice : (lens != null ? lens.getRetailPrice() : BigDecimal.ZERO);
        BigDecimal total = fp.add(lp).add(processingFee);

        // 保存配镜订单
        SpectacleOrder order = new SpectacleOrder();
        order.setOrderNo(orderNo);
        order.setStoreId(storeId);
        order.setMemberId(memberId);
        order.setConsumerName(consumerName);
        order.setConsumerPhone(consumerPhone);
        order.setFrameId(frameId);
        order.setFrameName(frame != null ? frame.getName() : "");
        order.setLensId(lensId);
        order.setLensName(lens != null ? lens.getName() : "");
        order.setPrescriptionId(pres.getId());
        order.setFramePrice(fp);
        order.setLensPrice(lp);
        order.setProcessingFee(processingFee);
        order.setTotalAmount(total);
        order.setStatus("PENDING");
        order.setPaymentMethod(paymentMethod);
        order.setUrgent(urgent);
        order.setStaffId(SessionUtils.currentUser().getUserId());
        order.setStaffName("管理员");
        order.setNotes(notes);
        // 自动生成6位取镜码
        if (order.getPickupCode() == null || order.getPickupCode().isBlank()) {
            order.setPickupCode(generatePickupCode());
        }
        order.setSubmittedAt(LocalDateTime.now());
        orderRepository.save(order);

        // 扣库存
        if (frame != null) {
            var invOpt = inventoryRepository.findByStoreIdAndFrameId(storeId, frameId);
            if (invOpt.isPresent()) {
                var inv = invOpt.get();
                inv.setQuantity(inv.getQuantity() - 1);
                inventoryRepository.save(inv);
            }
        }

        return "redirect:/admin/store/pos/orders";
    }

    @GetMapping("/detail/{id}")
    public String detail(@PathVariable Long id, Model model) {
        SpectacleOrder order = orderRepository.findById(id).orElse(null);
        if (order == null) {
            // 订单不存在时优雅处理：直接渲染订单列表页（200），不把 null 交给
            // detail.html（其中大量 ${order.xxx} 无 null 防护，会抛 TemplateInputException 导致 500）。
            // 此处不能用 redirect（302），调用方契约期望 200。
            return list(model);
        }
        if (order.getPrescriptionId() != null) {
            Prescription pres = prescriptionRepository.findById(order.getPrescriptionId()).orElse(null);
            model.addAttribute("prescription", pres);
        }
        model.addAttribute("order", order);
        return "admin/store/pos/detail";
    }

    /**
     * 生成6位数字取镜码，确保唯一
     */
    private String generatePickupCode() {
        String code;
        int attempts = 0;
        do {
            int num = ThreadLocalRandom.current().nextInt(100000, 999999);
            code = String.valueOf(num);
            attempts++;
        } while (orderRepository.findByPickupCode(code).isPresent() && attempts < 100);
        return code;
    }
}
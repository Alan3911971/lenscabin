package com.lenscabin.merchant.controller;

import com.lenscabin.common.util.MemberNames;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.common.entity.GuideProfile;
import com.lenscabin.common.entity.TryonRecord;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.entity.LensProduct;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.PrescriptionPackage;
import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.entity.MemberWallet;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.OrderItem;
import com.lenscabin.common.entity.FirstOrderDiscount;
import com.lenscabin.common.repository.FirstOrderDiscountRepository;
import com.lenscabin.common.repository.TryonRecordRepository;
import com.lenscabin.common.repository.GuideProfileRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.LensProductRepository;
import com.lenscabin.common.repository.PrescriptionPackageRepository;
import com.lenscabin.common.repository.CouponRepository;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.OrderItemRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.OrderService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.type.TypeReference;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.net.URLEncoder;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import jakarta.persistence.criteria.Predicate;

/** 门店后台 — 导购订单 */
@Controller
@RequestMapping("/merchant/guide-orders")
public class MerchantGuideOrderController {

    private final SpectacleOrderRepository orderRepo;
    private final GuideProfileRepository guideRepo;
    private final StoreStaffRepository staffRepo;
    private final StoreMemberRepository memberRepo;
    private final MerchantProductRepository frameRepo;
    private final LensProductRepository lensRepo;
    private final PrescriptionPackageRepository packageRepo;
    private final CouponRepository couponRepo;
    private final OrderRepository siteOrderRepo;
    private final OrderItemRepository siteOrderItemRepo;
    private final FirstOrderDiscountRepository firstOrderRepo;
    private final TryonRecordRepository tryonRepo;
    private final com.lenscabin.saas.service.MemberWalletService walletService;
    private final ObjectMapper objectMapper;
    private final OrderService orderService;

    public MerchantGuideOrderController(SpectacleOrderRepository orderRepo,
                                        GuideProfileRepository guideRepo,
                                        StoreStaffRepository staffRepo,
                                        StoreMemberRepository memberRepo,
                                        MerchantProductRepository frameRepo,
                                        LensProductRepository lensRepo,
                                        PrescriptionPackageRepository packageRepo,
                                        CouponRepository couponRepo,
                                        OrderRepository siteOrderRepo,
                                        OrderItemRepository siteOrderItemRepo,
                                        FirstOrderDiscountRepository firstOrderRepo,
                                        TryonRecordRepository tryonRepo,
                                        com.lenscabin.saas.service.MemberWalletService walletService,
                                        ObjectMapper objectMapper,
                                        OrderService orderService) {
        this.orderRepo = orderRepo;
        this.guideRepo = guideRepo;
        this.staffRepo = staffRepo;
        this.memberRepo = memberRepo;
        this.frameRepo = frameRepo;
        this.lensRepo = lensRepo;
        this.packageRepo = packageRepo;
        this.couponRepo = couponRepo;
        this.siteOrderRepo = siteOrderRepo;
        this.siteOrderItemRepo = siteOrderItemRepo;
        this.firstOrderRepo = firstOrderRepo;
        this.tryonRepo = tryonRepo;
        this.walletService = walletService;
        this.objectMapper = objectMapper;
        this.orderService = orderService;
    }

    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) Long guideId,
                       @RequestParam(required = false) Long tryonRecordId,
                       @RequestParam(required = false) Long storeId,
                       @RequestParam(defaultValue = "0") int page,
                       Model model) {
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        // URL 带了 storeId 但它只是「从哪个店进的试戴会话页」的上下文，
        // 真正取数据的必须还是当前登录门店 —— 否则改个 URL 参数就能看别家店的订单。
        Long storeIdActual = sessionStoreId;
        // 订单列表分页：10 条/页（2026-10-20 用户要求），服务端分页，按创建时间倒序
        int pageSize = 10;
        int safePage = Math.max(0, page);
        Pageable pageable = PageRequest.of(safePage, pageSize);
        Page<SpectacleOrder> orderPage = guideId != null
                ? orderRepo.findByGuideIdOrderByCreatedAtDesc(guideId, pageable)
                : orderRepo.findByStoreIdOrderByCreatedAtDesc(storeIdActual, pageable);
        model.addAttribute("orders", orderPage.getContent());
        model.addAttribute("page", safePage);
        model.addAttribute("pageSize", pageSize);
        model.addAttribute("totalPages", orderPage.getTotalPages());
        model.addAttribute("totalCount", orderPage.getTotalElements());
        List<GuideProfile> guides = guideRepo.findByStoreIdOrderByCreatedAtDesc(storeIdActual);

        // ---- 指标卡统计口径（2026-12-17 列表页标准块）----
        // 数全店订单（不带 guideId 筛选、不受分页影响）：用户切一下导购筛选，
        // 指标卡数字不该跟着变，否则会被当成数据丢了。
        // storeIdActual 为空（无门店上下文）时不统计任何订单，避免退化成全库计数。
        Specification<SpectacleOrder> storeSpec = (root, q, cb) -> storeIdActual != null
                ? cb.equal(root.get("storeId"), storeIdActual)
                : cb.disjunction();
        long statsTotal = orderRepo.count(storeSpec);
        long statsPaid = orderRepo.count(storeSpec.and((root, q, cb) -> cb.equal(root.get("status"), "PAID")));
        long statsPending = orderRepo.count(storeSpec.and((root, q, cb) -> cb.or(
                cb.equal(root.get("status"), "PENDING"),
                cb.equal(root.get("status"), "CREATED"))));
        long statsCompleted = orderRepo.count(storeSpec.and((root, q, cb) -> cb.equal(root.get("status"), "COMPLETED")));
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("门店订单", statsTotal),
                ListStats.stat("已支付", statsPaid, "ok"),
                ListStats.stat("待支付", statsPending, "warn"),
                ListStats.stat("已完成", statsCompleted, "accent"),
                ListStats.stat("导购人数", guides.size())
        ));

        model.addAttribute("guides", guides);
        Map<Long, String> guideNames = new HashMap<>();
        for (GuideProfile g : guides) {
            if (g.getStaffId() != null) {
                staffRepo.findById(g.getStaffId()).ifPresent(st -> guideNames.put(g.getId(), st.getRealName()));
            }
        }
        model.addAttribute("guideNames", guideNames);
        // 查询会员列表，用于开单时选择
        List<StoreMember> members = memberRepo.findByStoreId(storeIdActual);
        members.sort((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()));
        model.addAttribute("members", members);
        // 查询配镜套餐列表，用于开单时选择
        List<PrescriptionPackage> packages = packageRepo.findByStoreIdOrderByCreatedAtDesc(storeIdActual);
        model.addAttribute("packages", packages);
        // 查询优惠券列表，用于开单时选择
        List<Coupon> coupons = couponRepo.findByStoreIdAndStatus(storeIdActual, "ACTIVE");
        model.addAttribute("coupons", coupons);
        // 将会员数据转换为JSON，供JavaScript使用
        try {
            List<Map<String, Object>> membersJson = new ArrayList<>();
            for (StoreMember m : members) {
                Map<String, Object> map = new HashMap<>();
                map.put("id", m.getId());
                map.put("name", MemberNames.of(m));   // MEMBER-NAME-002
                map.put("phone", m.getPhone());
                membersJson.add(map);
            }
            model.addAttribute("membersJson", objectMapper.writeValueAsString(membersJson));
        } catch (Exception e) {
            model.addAttribute("membersJson", "[]");
        }
        // 将套餐数据转换为JSON，供JavaScript使用
        try {
            List<Map<String, Object>> packagesJson = new ArrayList<>();
            for (PrescriptionPackage p : packages) {
                Map<String, Object> map = new HashMap<>();
                map.put("id", p.getId());
                map.put("name", p.getPackageName());
                map.put("price", p.getPrice());
                map.put("productIds", p.getProductIds());
                packagesJson.add(map);
            }
            model.addAttribute("packagesJson", objectMapper.writeValueAsString(packagesJson));
        } catch (Exception e) {
            model.addAttribute("packagesJson", "[]");
        }
        model.addAttribute("currentGuideId", guideId);
        // 获取当前用户角色和当前员工信息
        String currentRole = MerchantSessionUtils.currentRole();
        model.addAttribute("currentRole", currentRole);
        Long currentUserId = MerchantSessionUtils.currentUserId();
        model.addAttribute("currentUserId", currentUserId);
        String currentUsername = MerchantSessionUtils.currentUsername();
        model.addAttribute("currentUsername", currentUsername);
        // 查找当前员工对应的导购ID
        Long currentGuideIdByUser = null;
        for (GuideProfile g : guides) {
            if (g.getStaffId() != null && g.getStaffId().equals(currentUserId)) {
                currentGuideIdByUser = g.getId();
                break;
            }
        }
        model.addAttribute("currentGuideIdByUser", currentGuideIdByUser);
        // 真实门店给前端：AI 开单的 storeId 原来写死 1
        model.addAttribute("sessionStoreId", sessionStoreId);

        // =================================================================
        // 试戴记录预填（2026-10-18 补链路的落点）
        //
        // 背景：tryon-sessions.html 的「基于此会话开单」按钮原来把 storeId 当 path 变量传，
        //       tryonRecordId 一个参数都没带，点完只能落到会员列表页 —— 试戴信息全丢。
        //       这里让 URL 把 tryonRecordId 带进来，把顾客 / 镜架 / 试戴图预填进开单表单，
        //       并在 save() 时通过隐藏域回传，订单侧落 order.tryon_record_id。
        //
        // 三条硬约束（都是真实踩过的坑，不是防御性编程）：
        //   ① 门店隔离：别家店的试戴记录一律拒绝，不静默改写成自己的店；
        //   ② 归因不抢功：记录已归属别的导购时不覆盖 —— 抢业绩比绑不上更糟；
        //   ③ 缺就留空：镜框/顾客查不到就显「—」，绝不用占位数据糊过去。
        // =================================================================
        model.addAttribute("tryonRecordId", null);
        model.addAttribute("tryonPrefill", null);
        if (tryonRecordId != null) {
            TryonRecord tr = tryonRepo.findById(tryonRecordId).orElse(null);
            if (tr == null) {
                model.addAttribute("tryonWarn", "试戴记录不存在（可能已被清理），请手工填写顾客与镜架");
            } else if (storeIdActual != null && tr.getStoreId() != null
                    && !storeIdActual.equals(tr.getStoreId())) {
                model.addAttribute("tryonWarn", "该试戴记录不属于本店，无法据此开单");
            } else {
                Map<String, Object> pf = new LinkedHashMap<>();
                pf.put("id", tr.getId());
                // 门店 ID 一并给前端：AI 开单按钮原来硬编码 storeId: 1，
                // 谁开单都算到 1 号店头上。这里把真实门店带给它。
                pf.put("storeId", storeIdActual != null ? storeIdActual : tr.getStoreId());
                pf.put("source", tr.getSource());
                pf.put("deviceSn", tr.getDeviceSn());
                pf.put("frameName", tr.getFrameName());
                pf.put("frameId", tr.getFrameId());
                pf.put("snapshotUrl", tr.getSnapshotUrl());
                pf.put("resultImage", tr.getResultImage());
                pf.put("createdAt", tr.getCreatedAt() == null ? null : tr.getCreatedAt().toString());
                // 日期格式化在 Java 侧做完再给模板，不要在 Thymeleaf 里写
                // ${x != null} ? ${#temporals.format(...)} : '...' 这种三元 + 方法调用 ——
                // Thymeleaf 会把整个三元当成一个表达式去求值，2026-10-18 实测直接抛
                // TemplateProcessingException 导致开单页 500（页面只剩 16KB、表单全丢）。
                pf.put("createdAtText", tr.getCreatedAt() == null ? null
                        : tr.getCreatedAt().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
                pf.put("durationSec", tr.getDurationSec());
                pf.put("alreadyAssignedToOther",
                        tr.getGuideId() != null && !tr.getGuideId().equals(currentGuideIdByUser));

                // 顾客：试戴记录本身没有姓名字段，只有 customer_id。
                // 先按 member.id 找，找不到再按 user_id 找 —— 生产两种都存在过。
                if (tr.getCustomerId() != null) {
                    StoreMember mem = memberRepo.findById(tr.getCustomerId()).orElse(null);
                    if (mem == null) {
                        mem = memberRepo.findByUserId(tr.getCustomerId()).stream().findFirst().orElse(null);
                    }
                    if (mem != null) {
                        pf.put("customerName", MemberNames.of(mem));   // MEMBER-NAME-002
                        pf.put("customerPhone", mem.getPhone());
                    }
                }
                model.addAttribute("tryonRecordId", tr.getId());
                model.addAttribute("tryonPrefill", pf);
            }
        }

        model.addAttribute("pageTitle", "导购订单");
        return "guide-orders";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long guideId,
                       @RequestParam String consumerName,
                       @RequestParam String consumerPhone,
                       @RequestParam(required = false) String frameName,
                       @RequestParam(required = false) BigDecimal framePrice,
                       @RequestParam(required = false) String lensName,
                       @RequestParam(required = false) BigDecimal lensPrice,
                       @RequestParam(required = false) BigDecimal processingFee,
                       @RequestParam(required = false) BigDecimal discount,
                       @RequestParam(required = false) String itemsJson,
                       @RequestParam(required = false) String paymentMethod,
                       @RequestParam(required = false) String leftDegree,
                       @RequestParam(required = false) String rightDegree,
                       @RequestParam(required = false) String leftAstigmatism,
                       @RequestParam(required = false) String rightAstigmatism,
                       @RequestParam(required = false) String orderDate,
                       @RequestParam(required = false) String lensSpecs,
                       @RequestParam(required = false) String lensBrand,
                       @RequestParam(required = false) String shippingAddress,
                       @RequestParam(required = false) String shippingAddressPickup,
                       @RequestParam(required = false) String pickupMethod,
                       @RequestParam(required = false) String applyFirstOrder,
                       @RequestParam(required = false) Long tryonRecordId,
                       RedirectAttributes ra) {
        try {
            Map<String, Object> r = orderService.createGuideOrder(guideId,
                    consumerName, consumerPhone,
                    frameName, framePrice,
                    lensName, lensPrice,
                    processingFee, discount,
                    itemsJson, paymentMethod,
                    leftDegree, rightDegree,
                    leftAstigmatism, rightAstigmatism,
                    orderDate, lensSpecs, lensBrand,
                    shippingAddress, shippingAddressPickup,
                    pickupMethod, applyFirstOrder,
                    tryonRecordId);
            String orderNo = String.valueOf(r.get("orderNo"));
            BigDecimal actualAmount = (BigDecimal) r.get("actualAmount");
            String status = (String) r.get("status");
            Long orderId = r.get("orderId") != null ? Long.valueOf(r.get("orderId").toString()) : null;
            if ("PAID".equals(status)) {
                ra.addFlashAttribute("success", "导购订单已创建并收费成功：" + orderNo + "，实收金额：¥" + actualAmount);
                ra.addFlashAttribute("printOrderId", orderId);
            } else {
                ra.addFlashAttribute("success", "导购订单已创建：" + orderNo + "，待收费");
            }
            return "redirect:/merchant/guide-orders";
        } catch (IllegalStateException e) {
            ra.addFlashAttribute("error", e.getMessage());
            return "redirect:/merchant/guide-orders";
        }
    }

    /** 当前登录员工对应的导购档案（没有就说明不是导购） */
    private GuideProfile findGuideProfileOfCurrentStaff() {
        try {
            Long staffId = MerchantSessionUtils.currentUserId();
            if (staffId == null) return null;
            return staffRepo.findById(staffId)
                    .map(s -> s.getGuideProfileId() != null ? guideRepo.findById(s.getGuideProfileId()).orElse(null) : null)
                    .orElse(null);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 手动认领试戴记录（2026-10-17 新增，对应设计稿 rec 屏「认领为我名下」按钮）。
     * POST /merchant/guide-orders/claim-tryon  body: tryonRecordId
     *
     * 用于消化历史遗留的 guide_id=NULL 的记录 —— 让导购自己认领，
     * 不用脚本替他决定这些记录属于谁。
     */
    @PostMapping("/claim-tryon")
    @ResponseBody
    public Map<String, Object> claimTryon(@RequestParam Long tryonRecordId,
                                          @RequestParam(required = false) Long guideId) {
        Map<String, Object> result = new HashMap<>();
        result.put("success", false);
        try {
            Long storeId = MerchantSessionUtils.currentStoreId();
            GuideProfile gp = findGuideProfileOfCurrentStaff();

            // ---- 认领人：两种来源 ----
            // ① 导购自己调用（不传 guideId）→ 归到「我」名下
            // ② 店长/管理员调用（传 guideId）→ 分配给指定导购
            //    店长自己也有 guide_profile_id 时，两种都支持。
            Long targetGuideId = guideId;
            String mode;
            if (targetGuideId == null) {
                if (gp == null) {
                    result.put("message", "当前账号没有导购身份，无法认领。店长请指定要分配给哪位导购");
                    return result;
                }
                targetGuideId = gp.getId();
                mode = "CLAIM";
            } else {
                // 指定导购时必须真实存在，且属于本店
                GuideProfile target = guideRepo.findById(targetGuideId).orElse(null);
                if (target == null) {
                    result.put("message", "指定的导购不存在");
                    return result;
                }
                if (storeId != null && target.getStoreId() != null && !storeId.equals(target.getStoreId())) {
                    result.put("message", "该导购不属于本店，不能分配");
                    return result;
                }
                mode = "ASSIGN";
            }

            TryonRecord rec = tryonRepo.findById(tryonRecordId).orElse(null);
            if (rec == null) {
                result.put("message", "试戴记录不存在");
                return result;
            }
            if (storeId != null && rec.getStoreId() != null && !storeId.equals(rec.getStoreId())) {
                result.put("message", "这条记录不属于本店，不能认领");
                return result;
            }
            if (rec.getGuideId() != null && !targetGuideId.equals(rec.getGuideId())) {
                result.put("message", "这条记录已归属其他导购，不能重复认领");
                return result;
            }
            rec.setGuideId(targetGuideId);
            tryonRepo.save(rec);
            result.put("success", true);
            result.put("message", "CLAIM".equals(mode)
                    ? "已认领，业绩归到你名下"
                    : "已分配给该导购");
            result.put("mode", mode);
            result.put("tryonRecordId", rec.getId());
            result.put("guideId", targetGuideId);
        } catch (Exception e) {
            result.put("message", "认领失败：" + e.getMessage());
        }
        return result;
    }

    /** 本店未归属的试戴记录数（rec 屏角标用；之前算不出来，所以设计稿只能显示「—」） */
    @GetMapping("/tryon-unassigned-count")
    @ResponseBody
    public Map<String, Object> tryonUnassignedCount() {
        Map<String, Object> result = new HashMap<>();
        try {
            Long storeId = MerchantSessionUtils.currentStoreId();
            List<TryonRecord> list = tryonRepo.findUnassignedByStoreId(storeId, PageRequest.of(0, 100));
            result.put("success", true);
            result.put("count", list.size());
            // 满 100 就是"至少 100"，不假装精确
            result.put("capped", list.size() >= 100);
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "查询失败：" + e.getMessage());
        }
        return result;
    }

    /**
     * 试戴转化：把一条试戴记录读成可直接开单的数据（2026-10-18 补）。
     *
     * <p><b>为什么补这个接口</b>：{@code docs/api.md}、{@code docs/AI试戴机使用指南.md}、
     * 全景架构图 v10/v11 三处都声明了 {@code from-tryon/{tryonRecordId}} 这个接口，
     * 但全仓 grep 只有这 4 处文档命中，<b>Java 代码零命中</b>；
     * {@code AiOrderService.startFromTryon()} 写好了却没有任何调用方，是死代码。
     * 也就是说文档在骗人：写「设备厂商集成指南」的人会照着调一个不存在的地址。
     *
     * <p><b>为什么放在 mod-merchant 而不是文档写的 /admin</b>：
     * 门店后台侧边栏的「试戴会话管理」「导购开单」都在 mod-merchant(:8090)，
     * 店员实际用的也是这个服务。文档里那条 /admin/store/guide-order 路径属于 mod-admin(:8089)，
     * 那是另一套部署，跨服务跳转会带不上 session 登录态。此处按真实使用路径实现，
     * 并把文档路径更正为 /merchant/guide-orders/from-tryon/{id}。
     *
     * <p><b>刻意不做的事</b>：
     * <ul>
     *   <li>不写库 —— 这是只读接口，认领和开单各有各的接口，不在这里偷偷改数据；</li>
     *   <li>不编造顾客 —— 试戴记录本身没有姓名字段，只反查会员表，查不到就 null；</li>
     *   <li>不替他决定业绩归属 —— 只如实返回这条记录现在归谁（可能为 null）；</li>
     *   <li>不跨店 —— 别家店的记录直接拒绝，不静默改写成当前店。</li>
     * </ul>
     */
    @GetMapping("/from-tryon/{tryonRecordId}")
    @ResponseBody
    public Map<String, Object> fromTryon(@PathVariable Long tryonRecordId) {
        Map<String, Object> result = new HashMap<>();
        result.put("success", false);
        try {
            Long storeId = MerchantSessionUtils.currentStoreId();
            TryonRecord tr = tryonRepo.findById(tryonRecordId).orElse(null);
            if (tr == null) {
                result.put("message", "试戴记录不存在");
                return result;
            }
            if (storeId != null && tr.getStoreId() != null && !storeId.equals(tr.getStoreId())) {
                result.put("message", "该试戴记录不属于本店，不能据此开单");
                return result;
            }

            Map<String, Object> data = new LinkedHashMap<>();
            data.put("tryonRecordId", tr.getId());
            data.put("storeId", tr.getStoreId());
            data.put("source", tr.getSource());
            data.put("deviceSn", tr.getDeviceSn());
            data.put("frameId", tr.getFrameId());
            data.put("frameName", tr.getFrameName());
            data.put("snapshotUrl", tr.getSnapshotUrl());
            data.put("durationSec", tr.getDurationSec());
            data.put("createdAt", tr.getCreatedAt() == null ? null : tr.getCreatedAt().toString());
            // resultImage 可能是 base64 或超长 TEXT，回给前端会撑爆响应。
            // 只回一个"有没有图"的标记，让前端决定要不要显示占位。
            data.put("hasResultImage", tr.getResultImage() != null && !tr.getResultImage().isEmpty());
            data.put("hasSnapshot", tr.getSnapshotUrl() != null && !tr.getSnapshotUrl().isEmpty());

            // 顾客：记录里只有 customer_id，姓名要回会员表反查。查不到就是 null，不猜。
            String customerName = null, customerPhone = null;
            if (tr.getCustomerId() != null) {
                StoreMember mem = memberRepo.findById(tr.getCustomerId()).orElse(null);
                if (mem == null) {
                    mem = memberRepo.findByUserId(tr.getCustomerId()).stream().findFirst().orElse(null);
                }
                if (mem != null) {
                    customerName = MemberNames.of(mem);   // MEMBER-NAME-002
                    customerPhone = mem.getPhone();
                }
            }
            data.put("customerId", tr.getCustomerId());
            data.put("customerName", customerName);
            data.put("customerPhone", customerPhone);

            // 镜架价格回商品表取实时售价，不信记录里的历史值（价格会变）
            BigDecimal framePrice = null;
            if (tr.getFrameId() != null) {
                MerchantProduct fp = frameRepo.findById(tr.getFrameId()).orElse(null);
                if (fp != null) framePrice = fp.getRetailPrice();
            }
            data.put("framePrice", framePrice);

            // 业绩归属：如实返回现状，不代填
            data.put("guideId", tr.getGuideId());
            data.put("alreadyAssigned", tr.getGuideId() != null);

            // 下一个动作的落地地址，前端不用自己拼
            data.put("nextAction", "/merchant/guide-orders?storeId=" + tr.getStoreId()
                    + "&tryonRecordId=" + tr.getId());
            data.put("claimAction", "/merchant/guide-orders/claim-tryon?tryonRecordId=" + tr.getId());

            result.put("success", true);
            result.put("data", data);
        } catch (Exception e) {
            result.put("message", "查询失败：" + e.getMessage());
        }
        return result;
    }

    @GetMapping("/search-member")
    @ResponseBody
    public Map<String, Object> searchMember(@RequestParam(required = false) String phone) {
        Map<String, Object> result = new HashMap<>();
        // 缺 phone 参数时返回可渲染的 JSON，不再抛 MissingServletRequestParameterException 500
        if (phone == null || phone.trim().isEmpty()) {
            result.put("success", false);
            result.put("message", "请输入手机号");
            return result;
        }
        try {
            Long storeId = MerchantSessionUtils.currentStoreId();
            List<StoreMember> members = memberRepo.findByStoreId(storeId);
            StoreMember found = null;
            for (StoreMember m : members) {
                if (phone.equals(m.getPhone())) {
                    found = m;
                    break;
                }
            }
            if (found != null) {
                result.put("success", true);
                Map<String, Object> memberData = new HashMap<>();
                memberData.put("id", found.getId());
                memberData.put("name", MemberNames.of(found));   // MEMBER-NAME-002
                memberData.put("phone", found.getPhone());
                memberData.put("shippingAddress", found.getShippingAddress());
                memberData.put("gender", found.getGender());
                memberData.put("memberLevel", found.getMemberLevel());
                memberData.put("points", found.getPoints());
                // ★ 2026-10-20 新增：赠送余额与积分余额，供结算区显示。
                //   钱包不存在（库里 0 行，从没发放过）就如实给 0，不返null 不报错。
                //   余额只有赠送(cash 余额本项目没有充值来源)，两个都返回方便前端以后接。
                try {
                    MemberWallet w = walletService.getByStore(found.getId(), storeId);
                    memberData.put("bonusBalance", w == null || w.getBonusBalance() == null
                            ? BigDecimal.ZERO : w.getBonusBalance());
                    memberData.put("cashBalance", w == null || w.getCashBalance() == null
                            ? BigDecimal.ZERO : w.getCashBalance());
                    memberData.put("totalBalance", w == null || w.getTotalBalance() == null
                            ? BigDecimal.ZERO : w.getTotalBalance());
                    memberData.put("hasWallet", w != null);
                } catch (Exception we) {
                    memberData.put("bonusBalance", BigDecimal.ZERO);
                    memberData.put("cashBalance", BigDecimal.ZERO);
                    memberData.put("totalBalance", BigDecimal.ZERO);
                    memberData.put("hasWallet", false);
                }
                result.put("member", memberData);
                // 查询会员历史订单
                List<SpectacleOrder> memberOrders = orderRepo.findByStoreIdAndConsumerPhoneOrderByCreatedAtDesc(storeId, phone);
                List<Map<String, Object>> ordersData = new ArrayList<>();
                BigDecimal totalAmount = BigDecimal.ZERO;
                for (SpectacleOrder o : memberOrders) {
                    Map<String, Object> orderMap = new HashMap<>();
                    orderMap.put("orderNo", o.getOrderNo());
                    orderMap.put("frameName", o.getFrameName());
                    orderMap.put("lensName", o.getLensName());
                    orderMap.put("totalAmount", o.getTotalAmount());
                    orderMap.put("status", o.getStatus());
                    orderMap.put("createdAt", o.getCreatedAt() != null ? o.getCreatedAt().toString() : "");
                    ordersData.add(orderMap);
                    if (o.getTotalAmount() != null) {
                        totalAmount = totalAmount.add(o.getTotalAmount());
                    }
                }
                result.put("orders", ordersData);
                result.put("orderCount", ordersData.size());
                result.put("totalAmount", totalAmount);
            } else {
                result.put("success", false);
                result.put("message", "未找到该手机号对应的会员");
            }
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "查询失败：" + e.getMessage());
        }
        return result;
    }

    @GetMapping("/search-frames")
    @ResponseBody
    public Map<String, Object> searchFrames(@RequestParam(required = false) String keyword) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long factoryId = MerchantSessionUtils.currentFactoryId();
            List<MerchantProduct> frames = frameRepo.findByFactoryIdAndStatus(factoryId, "ACTIVE");
            List<Map<String, Object>> frameData = new ArrayList<>();
            for (MerchantProduct f : frames) {
                // 只保留镜框商品
                if (!"FRAME".equalsIgnoreCase(f.getType()) && !"镜框".equals(f.getProductCategory())) {
                    continue;
                }
                if (keyword != null && !keyword.isEmpty()) {
                    String name = f.getName() != null ? f.getName() : "";
                    String brand = f.getBrand() != null ? f.getBrand() : "";
                    if (!name.contains(keyword) && !brand.contains(keyword)) {
                        continue;
                    }
                }
                Map<String, Object> map = new HashMap<>();
                map.put("id", f.getId());
                map.put("name", f.getName());
                map.put("brand", f.getBrand());
                map.put("frameMaterial", f.getMaterial());
                map.put("frameColor", specVal(f.getSpecJson(), "color"));
                map.put("frameShape", specVal(f.getSpecJson(), "shape"));
                map.put("frameSize", specVal(f.getSpecJson(), "size"));
                map.put("retailPrice", f.getRetailPrice());
                map.put("supplyPrice", f.getSupplyPrice());
                map.put("stock", f.getStock());
                frameData.add(map);
            }
            result.put("success", true);
            result.put("frames", frameData);
            result.put("total", frameData.size());
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "查询失败：" + e.getMessage());
        }
        return result;
    }

    @GetMapping("/search-lenses")
    @ResponseBody
    public Map<String, Object> searchLenses(@RequestParam(required = false) String keyword) {
        Map<String, Object> result = new HashMap<>();
        try {
            Long factoryId = MerchantSessionUtils.currentFactoryId();
            List<LensProduct> lenses = lensRepo.findByFactoryIdAndStatus(factoryId, "ACTIVE");
            List<Map<String, Object>> lensData = new ArrayList<>();
            for (LensProduct l : lenses) {
                if (keyword != null && !keyword.isEmpty()) {
                    String name = l.getName() != null ? l.getName() : "";
                    String brand = l.getBrand() != null ? l.getBrand() : "";
                    if (!name.contains(keyword) && !brand.contains(keyword)) {
                        continue;
                    }
                }
                Map<String, Object> map = new HashMap<>();
                map.put("id", l.getId());
                map.put("name", l.getName());
                map.put("brand", l.getBrand());
                map.put("refractiveIndex", l.getRefractiveIndex());
                map.put("features", l.getFeatures());
                map.put("retailPrice", l.getRetailPrice());
                map.put("supplyPrice", l.getSupplyPrice());
                lensData.add(map);
            }
            result.put("success", true);
            result.put("lenses", lensData);
            result.put("total", lensData.size());
        } catch (Exception e) {
            result.put("success", false);
            result.put("message", "查询失败：" + e.getMessage());
        }
        return result;
    }

    /** 从 spec_json 取字段值(容错) */
    private String specVal(String specJson, String key) {
        if (specJson == null || specJson.isBlank()) return "";
        try {
            Map<String, Object> spec = objectMapper.readValue(specJson, new TypeReference<Map<String, Object>>() {});
            Object v = spec.get(key);
            return v != null ? String.valueOf(v) : "";
        } catch (Exception e) {
            return "";
        }
    }
}

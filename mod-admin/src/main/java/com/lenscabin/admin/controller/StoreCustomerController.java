package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.time.LocalDateTime;
import java.util.*;

@Controller
@RequestMapping("/admin/store/customer")
public class StoreCustomerController {

    private final UserRepository customerRepo;
    private final TryonRecordRepository recordRepo;
    private final PrescriptionRepository prescriptionRepo;
    private final SpectacleOrderRepository orderRepo;
    private final StoreOnlineShopRepository shopRepo;
    private final MerchantProductRepository productRepo;
    private final StoreMemberRepository storeMemberRepo;
    private final MemberWalletRepository memberWalletRepo;

    public StoreCustomerController(UserRepository customerRepo,
                                    TryonRecordRepository recordRepo,
                                    PrescriptionRepository prescriptionRepo,
                                    SpectacleOrderRepository orderRepo,
                                    StoreOnlineShopRepository shopRepo,
                                    MerchantProductRepository productRepo,
                                    StoreMemberRepository storeMemberRepo,
                                    MemberWalletRepository memberWalletRepo) {
        this.customerRepo = customerRepo;
        this.recordRepo = recordRepo;
        this.prescriptionRepo = prescriptionRepo;
        this.orderRepo = orderRepo;
        this.shopRepo = shopRepo;
        this.productRepo = productRepo;
        this.storeMemberRepo = storeMemberRepo;
        this.memberWalletRepo = memberWalletRepo;
    }

    @GetMapping
    public String customerList(@RequestParam(required = false) String keyword, Model model) {
        // 查询所有用户，不按 storeId 过滤（createdAt 可能为空，需空值安全排序，否则 NPE 导致页面 500）
        List<User> allCustomers = customerRepo.findAll().stream()
            .sorted(Comparator.comparing(User::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
            .toList();
        List<User> customers = allCustomers;
        
        if (keyword != null && !keyword.isEmpty()) {
            customers = customers.stream()
                .filter(c -> (c.getNickname() != null && c.getNickname().contains(keyword))
                    || (c.getPhone() != null && c.getPhone().contains(keyword))
                    || (c.getRealName() != null && c.getRealName().contains(keyword)))
                .toList();
        }

        // 指标卡：口径为全量数据（关键词筛选之前）
        long withPhone = allCustomers.stream().filter(c -> c.getPhone() != null && !c.getPhone().isBlank()).count();
        long tryonTotal = allCustomers.stream().mapToLong(c -> c.getTotalTryonCount()).sum();
        java.math.BigDecimal spentTotal = allCustomers.stream()
            .map(c -> c.getTotalSpent() != null ? c.getTotalSpent() : java.math.BigDecimal.ZERO)
            .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("顾客总数", allCustomers.size()),
                ListStats.stat("已登记手机", withPhone, "ok"),
                ListStats.stat("累计试戴", tryonTotal),
                ListStats.stat("累计消费", "¥" + spentTotal.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString(), "accent")
        ));
        
        // 积分（按 userId 关联门店会员）
        Long storeId = SessionUtils.currentStoreId() != null ? SessionUtils.currentStoreId() : 1L;
        Map<Long, Integer> pointsMap = new HashMap<>();
        for (User cu : customers) {
            StoreMember sm = storeMemberRepo.findByStoreIdAndUserId(storeId, cu.getId()).orElse(null);
            pointsMap.put(cu.getId(), sm != null && sm.getPoints() != null ? sm.getPoints() : 0);
        }
        model.addAttribute("pointsMap", pointsMap);
        model.addAttribute("customers", customers);
        model.addAttribute("keyword", keyword);
        model.addAttribute("pageTitle", "消费者管理");
        return "admin/store/customer-list";
    }

    /**
     * 后台登记新顾客：先按手机号查重。
     * 手机号已存在 -> 自动匹配该顾客（补建当前门店会员关联，不重复建用户）；
     * 手机号不存在 -> 正常登记新顾客（创建用户 + 门店会员）。
     */
    @PostMapping("/create")
    public String customerCreate(@RequestParam String name,
                                 @RequestParam String phone,
                                 RedirectAttributes ra) {
        if (phone == null || phone.isBlank() || !phone.matches("^1[3-9]\\d{9}$")) {
            ra.addFlashAttribute("error", "请输入正确的手机号");
            return "redirect:/admin/store/customer";
        }
        if (name == null || name.isBlank()) {
            ra.addFlashAttribute("error", "请输入顾客姓名");
            return "redirect:/admin/store/customer";
        }
        Long storeId = SessionUtils.currentStoreId() != null ? SessionUtils.currentStoreId() : 1L;

        // 1. 先按手机号查重：已有顾客 -> 自动匹配，只补门店会员关联
        Optional<User> existing = customerRepo.findByPhone(phone);
        if (existing.isPresent()) {
            User u = existing.get();
            Optional<StoreMember> sm = storeMemberRepo.findByStoreIdAndUserId(storeId, u.getId());
            if (sm.isEmpty()) {
                StoreMember m = new StoreMember();
                m.setStoreId(storeId);
                m.setUserId(u.getId());
                m.setChannel("MANUAL");
                m.setName(name);
                m.setPhone(phone);
                m.setStatus("ACTIVE");
                m.setCreatedAt(LocalDateTime.now());
                storeMemberRepo.save(m);
            }
            ra.addFlashAttribute("success", "该手机号已存在顾客，已自动匹配（顾客ID " + u.getId() + "，昵称 " + (u.getNickname() != null ? u.getNickname() : "未命名") + "）");
            return "redirect:/admin/store/customer";
        }

        // 2. 手机号不存在 -> 正常登记新顾客
        User user = new User();
        user.setSiteId(1L);
        user.setPhone(phone);
        user.setNickname(name);
        user.setRole("CUSTOMER");
        user.setStatus("ACTIVE");
        user.setMemberLevel("NORMAL");
        user.setPoints(0);
        user.setPassword("$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy"); // 默认密码占位
        user.setCreatedAt(LocalDateTime.now());
        user.setUpdatedAt(LocalDateTime.now());
        user = customerRepo.save(user);

        StoreMember m = new StoreMember();
        m.setStoreId(storeId);
        m.setUserId(user.getId());
        m.setChannel("MANUAL");
        m.setName(name);
        m.setPhone(phone);
        m.setStatus("ACTIVE");
        m.setCreatedAt(LocalDateTime.now());
        storeMemberRepo.save(m);

        ra.addFlashAttribute("success", "顾客登记成功（顾客ID " + user.getId() + "）");
        return "redirect:/admin/store/customer";
    }

    @GetMapping("/detail/{id}")
    public String customerDetail(@PathVariable Long id, Model model) {
        User c = customerRepo.findById(id).orElse(null);
        if (c == null) return "redirect:/admin/store/customer";

        List<TryonRecord> tryonRecords = recordRepo.findByCustomerIdOrderByCreatedAtDesc(id);
        List<Prescription> prescriptions = prescriptionRepo.findByMemberIdOrderByCreatedAtDesc(id);
        
        // 查询订单：先按 memberId 筛选，再按 storeId 筛选（如果有）
        Long storeId = SessionUtils.currentStoreId();
        List<SpectacleOrder> orders;
        if (storeId != null) {
            orders = orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId).stream()
                .filter(o -> id.equals(o.getMemberId())).toList();
        } else {
            orders = orderRepo.findAll().stream()
                .filter(o -> id.equals(o.getMemberId()))
                .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .toList();
        }

        // 钱包与积分（门店会员钱包）
        Long currentStoreId = storeId != null ? storeId : 1L;
        StoreMember sm = storeMemberRepo.findByStoreIdAndUserId(currentStoreId, id).orElse(null);
        MemberWallet wallet = sm != null ? memberWalletRepo.findByMemberIdAndStoreId(sm.getId(), currentStoreId).orElse(null) : null;
        Map<String, Object> walletInfo = new HashMap<>();
        walletInfo.put("cashBalance", wallet != null ? wallet.getCashBalance() : java.math.BigDecimal.ZERO);
        walletInfo.put("bonusBalance", wallet != null ? wallet.getBonusBalance() : java.math.BigDecimal.ZERO);
        walletInfo.put("points", sm != null && sm.getPoints() != null ? sm.getPoints() : 0);
        model.addAttribute("wallet", walletInfo);
        model.addAttribute("customer", c);
        model.addAttribute("tryonRecords", tryonRecords);
        model.addAttribute("prescriptions", prescriptions);
        model.addAttribute("orders", orders);
        model.addAttribute("pageTitle", (c.getNickname() != null ? c.getNickname() : "未知") + " - 消费者详情");
        return "admin/store/customer-detail";
    }

    @GetMapping("/shop")
    public String shopConfig(@RequestParam(defaultValue = "1") Long storeId, Model model) {
        StoreOnlineShop shop = shopRepo.findByStoreId(storeId).orElse(new StoreOnlineShop());
        model.addAttribute("shop", shop);
        model.addAttribute("frames", productRepo.findByFactoryIdAndStatus(
                SessionUtils.currentFactoryId() != null ? SessionUtils.currentFactoryId() : 1L, "ACTIVE"));
        model.addAttribute("pageTitle", "线上商城配置");
        return "admin/store/online-shop";
    }

    @PostMapping("/shop/save")
    public String shopSave(@RequestParam Long storeId, @RequestParam String shopName,
                           @RequestParam(required = false) String shopLogo,
                           @RequestParam(required = false) String bannerImages,
                           @RequestParam(required = false) String productIds,
                           @RequestParam String deliveryType, @RequestParam String status,
                           RedirectAttributes ra) {
        StoreOnlineShop shop = shopRepo.findByStoreId(storeId).orElse(new StoreOnlineShop());
        shop.setStoreId(storeId); shop.setShopName(shopName); shop.setShopLogo(shopLogo);
        shop.setBannerImages(bannerImages); shop.setProductIds(productIds);
        shop.setDeliveryType(deliveryType); shop.setStatus(status);
        shopRepo.save(shop);
        ra.addFlashAttribute("success", "线上商城配置已保存");
        return "redirect:/admin/store/customer/shop?storeId=" + storeId;
    }
}

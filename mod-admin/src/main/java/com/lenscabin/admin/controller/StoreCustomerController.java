package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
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

    public StoreCustomerController(UserRepository customerRepo,
                                    TryonRecordRepository recordRepo,
                                    PrescriptionRepository prescriptionRepo,
                                    SpectacleOrderRepository orderRepo,
                                    StoreOnlineShopRepository shopRepo,
                                    MerchantProductRepository productRepo) {
        this.customerRepo = customerRepo;
        this.recordRepo = recordRepo;
        this.prescriptionRepo = prescriptionRepo;
        this.orderRepo = orderRepo;
        this.shopRepo = shopRepo;
        this.productRepo = productRepo;
    }

    @GetMapping
    public String customerList(@RequestParam(required = false) String keyword, Model model) {
        Long storeId = SessionUtils.currentStoreId();
        List<User> customers;
        if (keyword != null && !keyword.isEmpty()) {
            customers = customerRepo.findBySiteIdOrderByCreatedAtDesc(storeId).stream()
                .filter(c -> (c.getNickname() != null && c.getNickname().contains(keyword))
                    || (c.getPhone() != null && c.getPhone().contains(keyword))
                    || (c.getRealName() != null && c.getRealName().contains(keyword)))
                .toList();
        } else {
            customers = customerRepo.findBySiteIdOrderByCreatedAtDesc(storeId);
        }
        model.addAttribute("customers", customers);
        model.addAttribute("keyword", keyword);
        model.addAttribute("pageTitle", "消费者管理");
        return "admin/store/customer-list";
    }

    @GetMapping("/detail/{id}")
    public String customerDetail(@PathVariable Long id, Model model) {
        User c = customerRepo.findById(id).orElse(null);
        if (c == null) return "redirect:/admin/store/customer";

        List<TryonRecord> tryonRecords = recordRepo.findByCustomerIdOrderByCreatedAtDesc(id);
        List<Prescription> prescriptions = prescriptionRepo.findByMemberIdOrderByCreatedAtDesc(id);
        List<SpectacleOrder> orders = orderRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreId()).stream()
            .filter(o -> id.equals(o.getMemberId())).toList();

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

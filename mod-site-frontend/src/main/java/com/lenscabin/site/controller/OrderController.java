package com.lenscabin.site.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreRepository;
import java.time.format.DateTimeFormatter;
import java.util.Random;
import com.lenscabin.common.repository.ProductRepository;
import com.lenscabin.common.repository.OrderItemRepository;
import com.lenscabin.common.repository.AddressRepository;
import com.lenscabin.saas.filter.TenantFilter;
import com.lenscabin.saas.service.*;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Random;


@Controller
@RequestMapping("/order")
public class OrderController {

    private final CartService cartService;
    private final com.lenscabin.common.repository.OrderRepository orderRepository;
    private final com.lenscabin.common.repository.OrderItemRepository orderItemRepository;
    private final ProductRepository productRepository;
    private final AddressRepository addressRepository;

    private final SpectacleOrderRepository spectacleOrderRepository;
    private final StoreRepository storeRepository;

    public OrderController(CartService cartService,
                           com.lenscabin.common.repository.OrderRepository orderRepository,
                           com.lenscabin.common.repository.OrderItemRepository orderItemRepository,
                           ProductRepository productRepository,
                           AddressRepository addressRepository,
                           SpectacleOrderRepository spectacleOrderRepository,
                           StoreRepository storeRepository) {
        this.cartService = cartService;
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.productRepository = productRepository;
        this.addressRepository = addressRepository;
        this.spectacleOrderRepository = spectacleOrderRepository;
        this.storeRepository = storeRepository;
    }

    @GetMapping("/checkout")
    public String checkoutPage(HttpSession session, Model model) {
        UserSession user = AuthController.getCurrentUser(session);
        if (user == null) return "redirect:/login";

        Long siteId = TenantFilter.getCurrentSiteId();
        List<CartItem> items = cartService.getCart(siteId, user.getUserId());
        if (items.isEmpty()) return "redirect:/cart";

        BigDecimal total = cartService.getTotal(items);
        // 加载用户地址列表
        List<Address> addresses = addressRepository.findByUserIdOrderByIsDefaultDescCreatedAtDesc(user.getUserId());
        model.addAttribute("addresses", addresses);
        model.addAttribute("cartItems", items);
        model.addAttribute("total", total);
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("user", user);
        return "site/checkout";
    }

    @PostMapping("/place")
    public String placeOrder(@RequestParam(required = false) String shippingAddress,
                             @RequestParam(required = false) Long addressId,
                             HttpSession session, Model model) {
        UserSession user = AuthController.getCurrentUser(session);
        if (user == null) return "redirect:/login";

        Long siteId = TenantFilter.getCurrentSiteId();
        List<CartItem> items = cartService.getCart(siteId, user.getUserId());
        if (items.isEmpty()) return "redirect:/cart";

        // 如果传了addressId但没传shippingAddress，从数据库加载地址文本
        if ((shippingAddress == null || shippingAddress.isEmpty()) && addressId != null) {
            Address addr = addressRepository.findByIdAndUserId(addressId, user.getUserId()).orElse(null);
            if (addr != null) {
                shippingAddress = addr.getConsignee() + " " + addr.getPhone() + " - "
                    + (addr.getRegion() != null ? addr.getRegion() + " " : "") + addr.getAddress();
            }
        }

        // 库存检查 + 扣减
        for (CartItem cartItem : items) {
            Product prod = productRepository.findById(cartItem.getProductId()).orElse(null);
            if (prod == null || prod.getStock() < cartItem.getQuantity()) {
                model.addAttribute("stockError", "商品 \"" + cartItem.getProductName() + "\" 库存不足");
                model.addAttribute("cartItems", items);
                model.addAttribute("total", cartService.getTotal(items));
                model.addAttribute("cartCount", items.size());
                model.addAttribute("site", TenantFilter.getCurrentSite());
                model.addAttribute("user", user);
                return "site/cart";
            }
        }
        // 扣减库存
        for (CartItem cartItem : items) {
            Product prod = productRepository.findById(cartItem.getProductId()).orElse(null);
            if (prod != null) {
                prod.setStock(prod.getStock() - cartItem.getQuantity());
                prod.setSalesCount(prod.getSalesCount() != null ? prod.getSalesCount() + cartItem.getQuantity() : cartItem.getQuantity());
                productRepository.save(prod);
            }
        }

        // 创建订单
        Order order = new Order();
        order.setOrderNo("LC" + System.currentTimeMillis());
        order.setSiteId(siteId);
        order.setUserId(user.getUserId());
        order.setTotalAmount(cartService.getTotal(items));
        order.setStatus("PENDING");
        order.setShippingAddress(shippingAddress != null ? shippingAddress : "");
        order.setCreatedAt(LocalDateTime.now());
        order = orderRepository.save(order);

        // 创建订单明细
        for (CartItem cartItem : items) {
            OrderItem orderItem = new OrderItem();
            orderItem.setOrderId(order.getId());
            orderItem.setItemType("FRAME");
            orderItem.setFrameId(cartItem.getProductId());
            orderItem.setFrameName(cartItem.getProductName());
            orderItem.setFrameImage(cartItem.getProductImage());
            orderItem.setQuantity(cartItem.getQuantity());
            orderItem.setPrice(cartItem.getPrice());
            orderItem.setSubtotal(cartItem.getPrice().multiply(BigDecimal.valueOf(cartItem.getQuantity())));
            orderItemRepository.save(orderItem);
        }

        // 清空购物车
        cartService.clearCart(siteId, user.getUserId());

        // 同步创建配镜单写入门店后台流转（如果该站点关联了门店）
        Long storeId = TenantFilter.getCurrentStoreId();
        if (storeId != null && storeId > 0) {
            SpectacleOrder spectacleOrder = new SpectacleOrder();
            spectacleOrder.setOrderNo("LC-MALL-" + System.currentTimeMillis());
            spectacleOrder.setStoreId(storeId);
            spectacleOrder.setConsumerName(user.getUsername());
            spectacleOrder.setConsumerPhone(user.getPhone() != null ? user.getPhone() : "");
            spectacleOrder.setTotalAmount(order.getTotalAmount());
            spectacleOrder.setStatus("PENDING");
            spectacleOrder.setPaymentMethod("ONLINE");
            spectacleOrder.setNotes("线上商城下单 - 订单号: " + order.getOrderNo());
            spectacleOrder.setSubmittedAt(LocalDateTime.now());
            spectacleOrderRepository.save(spectacleOrder);
        }

        model.addAttribute("order", order);
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("user", user);
        return "site/order-success";
    }


    @GetMapping("/detail/{id}")
    public String orderDetail(@PathVariable Long id, HttpSession session, Model model) {
        UserSession user = AuthController.getCurrentUser(session);
        if (user == null) return "redirect:/login";

        Order order = orderRepository.findById(id).orElse(null);
        if (order == null || !order.getUserId().equals(user.getUserId())) {
            return "redirect:/order/list";
        }

        List<OrderItem> items = orderItemRepository.findByOrderId(id);
        model.addAttribute("order", order);
        model.addAttribute("items", items);
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("user", user);
        return "site/order-detail";
    }


    @PostMapping("/cancel/{id}")
    public String cancelOrder(@PathVariable Long id, HttpSession session) {
        UserSession user = AuthController.getCurrentUser(session);
        if (user == null) return "redirect:/login";

        Order order = orderRepository.findById(id).orElse(null);
        if (order != null && order.getUserId().equals(user.getUserId()) && "PENDING".equals(order.getStatus())) {
            order.setStatus("CANCELLED");
            order.setUpdatedAt(LocalDateTime.now());
            orderRepository.save(order);
        }
        return "redirect:/order/detail/" + id;
    }

    @GetMapping("/list")
    public String orderList(HttpSession session, Model model) {
        UserSession user = AuthController.getCurrentUser(session);
        if (user == null) return "redirect:/login";

        Long siteId = TenantFilter.getCurrentSiteId();
        List<Order> orders = orderRepository.findBySiteIdAndUserIdOrderByCreatedAtDesc(
                siteId, user.getUserId(), org.springframework.data.domain.PageRequest.of(0, 20)).getContent();

        // 加载关联的 SpectacleOrder (含试戴来源/加工进度)
        Map<String, SpectacleOrder> spectacleMap = new java.util.HashMap<>();
        for (Order o : orders) {
            if (o.getOrderNo() != null) {
                spectacleOrderRepository.findAll().stream()
                    .filter(so -> o.getOrderNo().equals(so.getOrderNo()))
                    .findFirst()
                    .ifPresent(so -> spectacleMap.put(o.getOrderNo(), so));
            }
        }

        model.addAttribute("orders", orders);
        model.addAttribute("spectacleMap", spectacleMap);
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("user", user);
        return "site/orders";
    }
}
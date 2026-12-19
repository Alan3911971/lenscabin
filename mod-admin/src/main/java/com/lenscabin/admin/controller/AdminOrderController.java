package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.Order;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.OrderItemRepository;
import com.lenscabin.common.entity.OrderItem;
import com.lenscabin.common.util.ListStats;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller
@RequestMapping("/admin/orders")
public class AdminOrderController {

    private final OrderRepository orderRepository;
    private final OrderItemRepository orderItemRepository;

    public AdminOrderController(OrderRepository orderRepository,
                                OrderItemRepository orderItemRepository) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
    }

    @GetMapping("/detail/{id}")
    public String detail(@PathVariable Long id, Model model) {
        Order order = orderRepository.findById(id).orElse(null);
        if (order == null) return "redirect:/admin/orders";
        List<OrderItem> items = orderItemRepository.findByOrderId(id);
        model.addAttribute("order", order);
        model.addAttribute("items", items);
        return "admin/order-detail";
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "0") int page, Model model) {
        Page<Order> orders = orderRepository.findAll(PageRequest.of(page, 20));
        // 指标卡口径：全量订单（非当前页），按状态聚合
        List<Order> allOrders = orderRepository.findAll();
        long pending = allOrders.stream().filter(o -> "PENDING".equals(o.getStatus())).count();
        long shipped = allOrders.stream().filter(o -> "SHIPPED".equals(o.getStatus())).count();
        long delivered = allOrders.stream().filter(o -> "DELIVERED".equals(o.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("全部订单", allOrders.size(), "accent"),
                ListStats.stat("待付款", pending),
                ListStats.stat("已发货", shipped),
                ListStats.stat("已收货", delivered, "ok")
        ));
        model.addAttribute("orders", orders.getContent());
        model.addAttribute("currentPage", page);
        model.addAttribute("totalPages", orders.getTotalPages());
        return "admin/orders";
    }

    @PostMapping("/status")
    public String updateStatus(@RequestParam Long id, @RequestParam String status) {
        Order order = orderRepository.findById(id).orElse(null);
        if (order != null) {
            order.setStatus(status);
            orderRepository.save(order);
        }
        return "redirect:/admin/orders";
    }


    @GetMapping("/export")
    public void exportCSV(jakarta.servlet.http.HttpServletResponse response) throws Exception {
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=orders_" + java.time.LocalDate.now() + ".csv");
        response.setCharacterEncoding("UTF-8");

        java.io.PrintWriter writer = response.getWriter();
        // BOM for Excel UTF-8 compatibility
        writer.write("\uFEFF");
        // Header
        writer.println("\u8ba2\u5355\u53f7,\u7528\u6237ID,\u603b\u91d1\u989d(\u5143),\u72b6\u6001,\u6536\u8d27\u5730\u5740,\u652f\u4ed8\u65b9\u5f0f,\u521b\u5efa\u65f6\u95f4");
        
        java.util.List<Order> orders = orderRepository.findAll();
        for (Order o : orders) {
            String statusText = "PENDING".equals(o.getStatus()) ? "\u5f85\u4ed8\u6b3e" :
                                "PAID".equals(o.getStatus()) ? "\u5df2\u4ed8\u6b3e" :
                                "SHIPPED".equals(o.getStatus()) ? "\u5df2\u53d1\u8d27" :
                                "DELIVERED".equals(o.getStatus()) ? "\u5df2\u5b8c\u6210" :
                                "CANCELLED".equals(o.getStatus()) ? "\u5df2\u53d6\u6d88" : o.getStatus();
            writer.println(
                escapeCsv(o.getOrderNo()) + "," +
                o.getUserId() + "," +
                o.getTotalAmount() + "," +
                statusText + "," +
                escapeCsv(o.getShippingAddress()) + "," +
                escapeCsv(o.getPaymentMethod()) + "," +
                o.getCreatedAt()
            );
        }
        writer.flush();
    }

    private String escapeCsv(String value) {
        if (value == null) return "";
        if (value.contains(",") || value.contains("\"") || value.contains("\n")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}

package com.lenscabin.admin.controller;
import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.math.BigDecimal;
import java.time.LocalDateTime;
@Controller @RequestMapping("/admin/store/flash-sale")
public class FlashSaleController {
    private final FlashSaleRepository saleRepo;
    public FlashSaleController(FlashSaleRepository saleRepo){this.saleRepo=saleRepo;}
    @GetMapping({"","/"}) public String list(Model m){
        java.util.List<FlashSale> sales=saleRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreIdOrDefault());
        m.addAttribute("sales",sales);
        long active=sales.stream().filter(s->"ACTIVE".equals(s.getStatus())).count();
        int sold=sales.stream().mapToInt(FlashSale::getSoldStock).sum();
        int total=sales.stream().mapToInt(FlashSale::getTotalStock).sum();
        m.addAttribute("stats",com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("秒杀活动",sales.size(),"accent"),
                com.lenscabin.common.util.ListStats.stat("进行中",active,"ok"),
                com.lenscabin.common.util.ListStats.stat("已售出",sold),
                com.lenscabin.common.util.ListStats.stat("剩余库存",Math.max(0,total-sold))));
        return "admin/store/flash-sale/list";}
    @GetMapping("/add") public String add(Model m){m.addAttribute("sale",new FlashSale());return "admin/store/flash-sale/form";}
    @GetMapping("/edit/{id}") public String edit(@PathVariable Long id, Model m){
        FlashSale s=saleRepo.findById(id).orElse(null);
        if(s==null) return "redirect:/admin/store/flash-sale/";
        m.addAttribute("sale",s);
        return "admin/store/flash-sale/form";
    }
    @PostMapping("/save") public String save(@RequestParam(required=false) Long id,@RequestParam Long productId,@RequestParam String productName,@RequestParam BigDecimal originalPrice,@RequestParam BigDecimal seckillPrice,@RequestParam int totalStock,@RequestParam(defaultValue="DRAFT") String status,RedirectAttributes ra){
        Long storeId=SessionUtils.currentStoreIdOrDefault();FlashSale s=id!=null?saleRepo.findById(id).orElse(new FlashSale()):new FlashSale();s.setStoreId(storeId);s.setProductId(productId);s.setProductName(productName);s.setOriginalPrice(originalPrice);s.setSeckillPrice(seckillPrice);s.setTotalStock(totalStock);s.setStatus(status);saleRepo.save(s);ra.addFlashAttribute("msg","秒杀活动已保存");return "redirect:/admin/store/flash-sale/";}
}
package com.lenscabin.admin.controller;
import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.math.BigDecimal;
@Controller @RequestMapping("/admin/store/group-buy")
public class GroupBuyController {
    private final GroupBuyRepository groupRepo;
    public GroupBuyController(GroupBuyRepository groupRepo){this.groupRepo=groupRepo;}
    @GetMapping({"","/"}) public String list(Model m){m.addAttribute("groups",groupRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreIdOrDefault()));return "admin/store/group-buy/list";}
    @GetMapping("/add") public String add(Model m){m.addAttribute("group",new GroupBuy());return "admin/store/group-buy/form";}
    @GetMapping("/edit/{id}") public String edit(@PathVariable Long id, Model m){
        GroupBuy g=groupRepo.findById(id).orElse(null);
        if(g==null) return "redirect:/admin/store/group-buy/";
        m.addAttribute("group",g);
        return "admin/store/group-buy/form";
    }
    @PostMapping("/save") public String save(@RequestParam(required=false) Long id,@RequestParam Long productId,@RequestParam String productName,@RequestParam BigDecimal originalPrice,@RequestParam BigDecimal groupPrice,@RequestParam(defaultValue="2") int groupSize,@RequestParam(defaultValue="DRAFT") String status,RedirectAttributes ra){
        Long storeId=SessionUtils.currentStoreIdOrDefault();GroupBuy g=id!=null?groupRepo.findById(id).orElse(new GroupBuy()):new GroupBuy();g.setStoreId(storeId);g.setProductId(productId);g.setProductName(productName);g.setOriginalPrice(originalPrice);g.setGroupPrice(groupPrice);g.setGroupSize(groupSize);g.setStatus(status);groupRepo.save(g);ra.addFlashAttribute("msg","拼团活动已保存");return "redirect:/admin/store/group-buy/";}
}
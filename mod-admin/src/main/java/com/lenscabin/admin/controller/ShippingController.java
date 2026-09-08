package com.lenscabin.admin.controller;
import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Controller; import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*; import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.math.BigDecimal;
@Controller @RequestMapping("/admin/store/shipping")
public class ShippingController {
    private final ShippingZoneRepository zoneRepo;
    public ShippingController(ShippingZoneRepository zoneRepo){this.zoneRepo=zoneRepo;}
    @GetMapping({"","/"}) public String list(Model m){
        m.addAttribute("zones",zoneRepo.findByStoreId(SessionUtils.currentStoreId()));return "admin/store/shipping/list";}
    @GetMapping("/add") public String add(Model m){m.addAttribute("zone",new ShippingZone());return "admin/store/shipping/form";}
    @PostMapping("/save") public String save(@RequestParam(required=false) Long id,@RequestParam String zoneName,@RequestParam BigDecimal baseFee,@RequestParam BigDecimal perKgFee,@RequestParam(required=false) BigDecimal freeThreshold,@RequestParam(defaultValue="3") int estimatedDays,RedirectAttributes ra){
        Long storeId=SessionUtils.currentStoreId();ShippingZone z=id!=null?zoneRepo.findById(id).orElse(new ShippingZone()):new ShippingZone();z.setStoreId(storeId);z.setZoneName(zoneName);z.setBaseFee(baseFee);z.setPerKgFee(perKgFee);z.setFreeThreshold(freeThreshold);z.setEstimatedDays(estimatedDays);zoneRepo.save(z);ra.addFlashAttribute("msg","运费模板已保存");return "redirect:/admin/store/shipping/";}
}
package com.lenscabin.site.controller;

import com.lenscabin.common.entity.Address;
import com.lenscabin.common.repository.AddressRepository;
import com.lenscabin.saas.filter.TenantFilter;
import com.lenscabin.saas.service.UserSession;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@Controller
@RequestMapping("/address")
public class AddressController {

    private final AddressRepository addressRepository;

    public AddressController(AddressRepository addressRepository) {
        this.addressRepository = addressRepository;
    }

    private UserSession getCurrentUser(HttpSession session) {
        return AuthController.getCurrentUser(session);
    }

    @GetMapping
    public String list(HttpSession session, Model model) {
        UserSession user = getCurrentUser(session);
        if (user == null) return "redirect:/login";
        List<Address> addresses = addressRepository.findByUserIdOrderByIsDefaultDescCreatedAtDesc(user.getUserId());
        model.addAttribute("addresses", addresses);
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/addresses";
    }

    @GetMapping("/add")
    public String addForm(HttpSession session, Model model) {
        UserSession user = getCurrentUser(session);
        if (user == null) return "redirect:/login";
        model.addAttribute("address", new Address());
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/address-form";
    }

    @PostMapping("/save")
    public String save(@ModelAttribute Address address, HttpSession session, Model model) {
        UserSession user = getCurrentUser(session);
        if (user == null) return "redirect:/login";
        Long siteId = TenantFilter.getCurrentSiteId();
        address.setUserId(user.getUserId());
        address.setSiteId(siteId);
        if (address.getId() == null) {
            address.setCreatedAt(java.time.LocalDateTime.now());
        }
        address.setUpdatedAt(java.time.LocalDateTime.now());
        // 如果设置为默认，取消其他默认
        if (address.getIsDefault()) {
            List<Address> existing = addressRepository.findByUserIdOrderByIsDefaultDescCreatedAtDesc(user.getUserId());
            for (Address a : existing) {
                if (!a.getId().equals(address.getId())) {
                    a.setIsDefault(false);
                    addressRepository.save(a);
                }
            }
        }
        addressRepository.save(address);
        return "redirect:/address";
    }

    @GetMapping("/edit/{id}")
    public String editForm(@PathVariable Long id, HttpSession session, Model model) {
        UserSession user = getCurrentUser(session);
        if (user == null) return "redirect:/login";
        Address address = addressRepository.findByIdAndUserId(id, user.getUserId())
            .orElse(null);
        if (address == null) return "redirect:/address";
        model.addAttribute("address", address);
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/address-form";
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, HttpSession session) {
        UserSession user = getCurrentUser(session);
        if (user == null) return "redirect:/login";
        addressRepository.findByIdAndUserId(id, user.getUserId())
            .ifPresent(addressRepository::delete);
        return "redirect:/address";
    }
}
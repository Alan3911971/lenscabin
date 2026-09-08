package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.SiteUser;
import com.lenscabin.common.repository.SiteUserRepository;
import com.lenscabin.common.repository.SiteRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@Controller
@RequestMapping("/admin/users")
public class AdminUserController {

    private final SiteUserRepository userRepository;
    private final SiteRepository siteRepository;

    public AdminUserController(SiteUserRepository userRepository, SiteRepository siteRepository) {
        this.userRepository = userRepository;
        this.siteRepository = siteRepository;
    }

    @GetMapping
    public String list(Model model) {
        List<SiteUser> users = userRepository.findAll();
        model.addAttribute("users", users);
        model.addAttribute("sites", siteRepository.findAll());
        return "admin/users";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id) {
        SiteUser user = userRepository.findById(id).orElse(null);
        if (user != null) {
            user.setStatus("ACTIVE".equals(user.getStatus()) ? "DISABLED" : "ACTIVE");
            userRepository.save(user);
        }
        return "redirect:/admin/users";
    }
}

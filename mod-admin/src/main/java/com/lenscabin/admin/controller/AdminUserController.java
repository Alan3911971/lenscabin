package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.UserRepository;
import com.lenscabin.common.repository.SiteRepository;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@Controller
@RequestMapping("/admin/users")
public class AdminUserController {

    private final UserRepository userRepository;
    private final SiteRepository siteRepository;

    public AdminUserController(UserRepository userRepository, SiteRepository siteRepository) {
        this.userRepository = userRepository;
        this.siteRepository = siteRepository;
    }

    @GetMapping
    public String list(Model model) {
        List<User> users = userRepository.findAll();
        model.addAttribute("users", users);
        model.addAttribute("sites", siteRepository.findAll());
        // 指标卡：口径为全量用户（默认角色 CUSTOMER 之外的视为管理角色）
        long active = 0;
        long adminRole = 0;
        for (User u : users) {
            if ("ACTIVE".equals(u.getStatus())) active++;
            if (u.getRole() != null && !"CUSTOMER".equalsIgnoreCase(u.getRole()) && !"USER".equalsIgnoreCase(u.getRole())) {
                adminRole++;
            }
        }
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("用户总数", users.size()),
                ListStats.stat("正常", active, "ok"),
                ListStats.stat("已禁用", users.size() - active, "warn"),
                ListStats.stat("管理角色", adminRole, "accent")
        ));
        return "admin/users";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id) {
        User user = userRepository.findById(id).orElse(null);
        if (user != null) {
            user.setStatus("ACTIVE".equals(user.getStatus()) ? "DISABLED" : "ACTIVE");
            userRepository.save(user);
        }
        return "redirect:/admin/users";
    }
}

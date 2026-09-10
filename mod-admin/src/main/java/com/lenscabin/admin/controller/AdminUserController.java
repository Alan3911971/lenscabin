package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.UserRepository;
import com.lenscabin.common.repository.SiteRepository;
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

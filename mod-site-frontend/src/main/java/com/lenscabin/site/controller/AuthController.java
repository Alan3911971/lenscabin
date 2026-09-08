package com.lenscabin.site.controller;

import com.lenscabin.saas.filter.TenantFilter;
import com.lenscabin.saas.service.AuthService;
import com.lenscabin.common.repository.SiteUserRepository;
import com.lenscabin.common.entity.SiteUser;
import com.lenscabin.saas.service.UserSession;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller
public class AuthController {

    private final AuthService authService;
    private final SiteUserRepository userRepository;

    public static final String SESSION_USER = "lenscabin_user";

    public AuthController(AuthService authService, SiteUserRepository userRepository) {
        this.authService = authService;
        this.userRepository = userRepository;
    }

    @GetMapping("/login")
    public String loginPage(@RequestParam(required = false) String redirect, Model model) {
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("redirect", redirect != null ? redirect : "/");
        return "site/login";
    }

    @PostMapping("/login")
    public String login(@RequestParam String username,
                        @RequestParam String password,
                        @RequestParam(required = false, defaultValue = "/") String redirect,
                        HttpSession session,
                        Model model) {
        Long siteId = TenantFilter.getCurrentSiteId();
        AuthService.Result result = authService.login(siteId, username, password);

        if (result.isSuccess()) {
            session.setAttribute(SESSION_USER, result.getUser());
            return "redirect:" + (redirect != null && !redirect.isEmpty() ? redirect : "/");
        }
        model.addAttribute("error", result.getMessage());
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("redirect", redirect != null ? redirect : "/");
        return "site/login";
    }

    @GetMapping("/register")
    public String registerPage(Model model) {
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/register";
    }

    @GetMapping("/forgot")
    public String forgotPage(Model model) {
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/forgot";
    }

    @PostMapping("/register")
    public String register(@RequestParam String username,
                           @RequestParam String password,
                           @RequestParam(name = "confirmPassword") String confirmPassword,
                           @RequestParam(required = false) String email,
                           @RequestParam(required = false) String phone,
                           HttpSession session,
                           Model model) {
        if (!password.equals(confirmPassword)) {
            model.addAttribute("error", "两次密码不一致");
            model.addAttribute("site", TenantFilter.getCurrentSite());
            return "site/register";
        }
        Long siteId = TenantFilter.getCurrentSiteId();
        AuthService.Result result = authService.register(siteId, username, password, email, phone);

        if (result.isSuccess()) {
            session.setAttribute(SESSION_USER, result.getUser());
            return "redirect:/";
        }
        model.addAttribute("error", result.getMessage());
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/register";
    }


    @GetMapping("/profile")
    public String profilePage(HttpSession session, Model model) {
        UserSession user = getCurrentUser(session);
        if (user == null) return "redirect:/login";
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/profile";
    }

    @PostMapping("/profile/save")
    public String saveProfile(@RequestParam(required = false) String email,
                              @RequestParam(required = false) String phone,
                              @RequestParam(required = false) String avatar,
                              HttpSession session, Model model) {
        UserSession user = getCurrentUser(session);
        if (user == null) return "redirect:/login";
        SiteUser updated = authService.updateProfile(user.getUserId(), email, phone, avatar);
        if (updated != null) {
            // Update session
            session.setAttribute(SESSION_USER, new UserSession(updated));
            model.addAttribute("success", "保存成功");
        }
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/profile";
    }

    @PostMapping("/profile/password")
    public String changePassword(@RequestParam String oldPassword,
                                 @RequestParam String newPassword,
                                 @RequestParam String confirmPassword,
                                 HttpSession session, Model model) {
        UserSession user = getCurrentUser(session);
        if (user == null) return "redirect:/login";
        if (!newPassword.equals(confirmPassword)) {
            model.addAttribute("pwdError", "两次密码不一致");
            model.addAttribute("site", TenantFilter.getCurrentSite());
            return "site/profile";
        }
        if (newPassword.length() < 6) {
            model.addAttribute("pwdError", "密码至少6位");
            model.addAttribute("site", TenantFilter.getCurrentSite());
            return "site/profile";
        }
        boolean ok = authService.updatePassword(user.getUserId(), oldPassword, newPassword);
        if (ok) {
            model.addAttribute("pwdSuccess", "密码修改成功");
        } else {
            model.addAttribute("pwdError", "原密码错误");
        }
        model.addAttribute("site", TenantFilter.getCurrentSite());
        return "site/profile";
    }

    @GetMapping("/logout")
    public String logout(HttpSession session) {
        session.removeAttribute(SESSION_USER);
        return "redirect:/";
    }

    public static UserSession getCurrentUser(HttpSession session) {
        return (UserSession) session.getAttribute(SESSION_USER);
    }
}

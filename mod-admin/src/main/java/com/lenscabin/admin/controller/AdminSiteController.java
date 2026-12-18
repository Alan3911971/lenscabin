package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.Site;
import com.lenscabin.common.entity.SiteBalance;
import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.SiteBalanceRepository;
import com.lenscabin.common.repository.SiteRepository;
import com.lenscabin.common.repository.UserRepository;
import com.lenscabin.common.util.ListStats;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Controller
@RequestMapping("/admin/sites")
public class AdminSiteController {

    private final SiteRepository siteRepository;
    private final SiteBalanceRepository balanceRepository;
    private final UserRepository userRepository;
    private final BCryptPasswordEncoder passwordEncoder;

    public AdminSiteController(SiteRepository siteRepository,
                               SiteBalanceRepository balanceRepository,
                               UserRepository userRepository) {
        this.siteRepository = siteRepository;
        this.balanceRepository = balanceRepository;
        this.userRepository = userRepository;
        this.passwordEncoder = new BCryptPasswordEncoder();
    }

    @GetMapping
    public String list(Model model) {
        List<Site> sites = siteRepository.findAll();
        model.addAttribute("sites", sites);
        // 指标卡：口径为全量站点
        long active = 0;
        long boundStore = 0;
        for (Site s : sites) {
            if ("ACTIVE".equals(s.getStatus())) active++;
            if (s.getStoreId() != null && s.getStoreId() > 0) boundStore++;
        }
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("站点总数", sites.size()),
                ListStats.stat("正常站点", active, "ok"),
                ListStats.stat("已禁用", sites.size() - active, "warn"),
                ListStats.stat("已关联门店", boundStore, "accent")
        ));
        return "admin/sites";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String domain,
                       @RequestParam String siteName,
                       @RequestParam(required = false) String description,
                       @RequestParam(required = false) String logo,
                       @RequestParam(required = false) String template,
                       @RequestParam(defaultValue = "ACTIVE") String status,
                       @RequestParam(required = false) String adminUsername,
                       @RequestParam(required = false) String adminPassword) {
        Site site;
        if (id != null && id > 0) {
            site = siteRepository.findById(id).orElse(new Site());
        } else {
            site = new Site();
            site.setCreatedAt(LocalDateTime.now());
        }
        site.setDomain(domain);
        site.setSiteName(siteName);
        site.setDescription(description);
        site.setLogo(logo);
        site.setTemplate(template != null && !template.isEmpty() ? template : "default");
        site.setStatus(status);
        site.setUpdatedAt(LocalDateTime.now());
        siteRepository.save(site);

        // 创建/更新商家管理员账号
        if (adminUsername != null && !adminUsername.isBlank()) {
            List<User> admins = userRepository.findBySiteIdAndRole(site.getId(), "FACTORY_ADMIN");
            User admin = admins.isEmpty() ? new User() : admins.get(0);
            if (admin.getId() == null) {
                admin.setSiteId(site.getId());
                admin.setRole("FACTORY_ADMIN");
                admin.setStatus("ACTIVE");
                admin.setCreatedAt(LocalDateTime.now());
            }
            admin.setUsername(adminUsername.trim());
            if (adminPassword != null && !adminPassword.isBlank()) {
                admin.setPassword(passwordEncoder.encode(adminPassword));
            } else if (admin.getId() == null) {
                // 新建站点未填密码，给个默认
                admin.setPassword(passwordEncoder.encode("123456"));
            }
            admin.setUpdatedAt(LocalDateTime.now());
            userRepository.save(admin);
        }

        if (id == null || id == 0) {
            SiteBalance balance = new SiteBalance();
            balance.setSiteId(site.getId());
            balance.setBalance(BigDecimal.ZERO);
            balance.setTotalRecharged(BigDecimal.ZERO);
            balance.setTotalConsumed(BigDecimal.ZERO);
            balanceRepository.save(balance);
        }
        return "redirect:/admin/sites";
    }

    @GetMapping("/edit/{id}")
    public String edit(@PathVariable Long id, Model model) {
        Site site;
        if (id == 0) {
            site = new Site();
        } else {
            site = siteRepository.findById(id).orElse(new Site());
        }
        model.addAttribute("site", site);
        List<User> admins = userRepository.findBySiteIdAndRole(site.getId(), "FACTORY_ADMIN");
        if (!admins.isEmpty()) {
            model.addAttribute("adminUsername", admins.get(0).getUsername());
        }
        return "admin/site-form";
    }

    @GetMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id) {
        Site site = siteRepository.findById(id).orElse(null);
        if (site != null) {
            site.setStatus("ACTIVE".equals(site.getStatus()) ? "DISABLED" : "ACTIVE");
            site.setUpdatedAt(LocalDateTime.now());
            siteRepository.save(site);
        }
        return "redirect:/admin/sites";
    }
}

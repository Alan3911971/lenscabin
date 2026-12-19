package com.lenscabin.admin.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 工厂店装修 Controller
 */
@Controller
@RequestMapping("/admin/store/decoration")
public class StoreDecorationController {

    private final StoreDecorationRepository decorationRepo;
    private final StoreRepository storeRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public StoreDecorationController(StoreDecorationRepository decorationRepo,
                                     StoreRepository storeRepository) {
        this.decorationRepo = decorationRepo;
        this.storeRepository = storeRepository;
    }

    @GetMapping
    public String home(Model model) {
        List<Store> stores = storeRepository.findAll();
        List<StoreDecoration> decorations = decorationRepo.findAll();
        model.addAttribute("stores", stores);
        model.addAttribute("decorations", decorations);
        // 2026-10-23：模板原写法 ${decorations.?[storeId == s.id].iterator()} —— SpEL 选择体 .?[...]
        // 内引用外层 th:each 变量 s 必抛 EL1008E（decorations/stores 都非空才炸，属潜伏雷）。
        // 改为控制器预算 storeId → 装修记录 的 Map，模板 Map[key] + 安全导航取值。
        Map<Long, StoreDecoration> decorationMap = new LinkedHashMap<>();
        for (StoreDecoration d : decorations) {
            if (d.getStoreId() != null) decorationMap.put(d.getStoreId(), d);
        }
        model.addAttribute("decorationMap", decorationMap);
        long publishedCount = decorations.stream().filter(d -> "PUBLISHED".equals(d.getStatus())).count();
        long draftCount = decorations.stream().filter(d -> "DRAFT".equals(d.getStatus())).count();
        long unsetCount = stores.stream().filter(s -> !decorationMap.containsKey(s.getId())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("门店数", stores.size()),
                ListStats.stat("已发布", publishedCount, "ok"),
                ListStats.stat("草稿", draftCount, "warn"),
                ListStats.stat("未设置", unsetCount)
        ));
        model.addAttribute("pageTitle", "工厂店装修");
        return "admin/store/decoration-home";
    }

    @GetMapping("/edit/{storeId}")
    public String edit(@PathVariable Long storeId, Model model) {
        Store store = storeRepository.findById(storeId).orElse(null);
        List<StoreDecoration> templates = decorationRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        StoreDecoration current = templates.isEmpty() ? new StoreDecoration() : templates.get(0);
        model.addAttribute("store", store);
        model.addAttribute("decoration", current);
        model.addAttribute("templates", templates);
        model.addAttribute("pageTitle", "编辑装修");

        // 解析当前 styleCategories 供表单回显
        List<Map<String, String>> styleCategories = new ArrayList<>();
        if (current.getLayoutConfig() != null && !current.getLayoutConfig().isBlank()) {
            try {
                JsonNode cfg = objectMapper.readTree(current.getLayoutConfig());
                JsonNode cats = cfg.get("styleCategories");
                if (cats != null && cats.isArray()) {
                    for (JsonNode c : cats) {
                        Map<String, String> m = new LinkedHashMap<>();
                        m.put("name", c.path("name").asText(""));
                        m.put("image", c.path("image").asText(""));
                        styleCategories.add(m);
                    }
                }
            } catch (Exception ignored) {
            }
        }
        while (styleCategories.size() < 4) {
            styleCategories.add(new LinkedHashMap<>());
        }
        model.addAttribute("styleCategories", styleCategories);
        return "admin/store/decoration-edit";
    }

    @PostMapping("/save")
    public String save(@RequestParam Long storeId,
                       @RequestParam String templateName,
                       @RequestParam String primaryColor,
                       @RequestParam String secondaryColor,
                       @RequestParam String backgroundColor,
                       @RequestParam(required = false) String bannerImage,
                       @RequestParam(required = false) String logoImage,
                       @RequestParam(required = false) String homeModules,
                       @RequestParam(required = false) List<String> styleCatName,
                       @RequestParam(required = false) List<String> styleCatImage,
                       @RequestParam String status,
                       RedirectAttributes ra) {
        StoreDecoration d = new StoreDecoration();
        d.setStoreId(storeId);
        d.setTemplateName(templateName);
        d.setPrimaryColor(primaryColor);
        d.setSecondaryColor(secondaryColor);
        d.setBackgroundColor(backgroundColor);
        d.setBannerImage(bannerImage);
        d.setLogoImage(logoImage);
        d.setHomeModules(homeModules);
        d.setStatus(status);
        if ("PUBLISHED".equals(status)) {
            d.setPublishedAt(LocalDateTime.now());
        }
        // 组装 layout_config：homeModules + styleCategories
        try {
            ObjectNode cfg = objectMapper.createObjectNode();
            if (homeModules != null && !homeModules.isBlank()) {
                try {
                    cfg.set("homeModules", objectMapper.readTree(homeModules));
                } catch (Exception ignored) {
                    cfg.put("homeModules", homeModules);
                }
            }
            ArrayNode cats = cfg.putArray("styleCategories");
            int sort = 1;
            if (styleCatName != null) {
                for (int i = 0; i < styleCatName.size(); i++) {
                    String name = styleCatName.get(i);
                    String image = (styleCatImage != null && i < styleCatImage.size()) ? styleCatImage.get(i) : "";
                    if (name != null && !name.isBlank()) {
                        ObjectNode c = cats.addObject();
                        c.put("id", sort);
                        c.put("name", name.trim());
                        c.put("image", image == null ? "" : image.trim());
                        c.put("sort", sort);
                        sort++;
                    }
                }
            }
            d.setLayoutConfig(cfg.toString());
        } catch (Exception e) {
            d.setLayoutConfig("{\"styleCategories\":[]}");
        }
        decorationRepo.save(d);
        ra.addFlashAttribute("success", "工厂店装修保存成功");
        return "redirect:/admin/store/decoration/edit/" + storeId;
    }

    @PostMapping("/publish/{id}")
    public String publish(@PathVariable Long id, RedirectAttributes ra) {
        StoreDecoration d = decorationRepo.findById(id).orElse(null);
        if (d != null) {
            d.setStatus("PUBLISHED");
            d.setPublishedAt(LocalDateTime.now());
            decorationRepo.save(d);
        }
        ra.addFlashAttribute("success", "已发布");
        return "redirect:/admin/store/decoration/edit/" + (d != null ? d.getStoreId() : "");
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        StoreDecoration d = decorationRepo.findById(id).orElse(null);
        Long storeId = d != null ? d.getStoreId() : null;
        if (d != null) decorationRepo.delete(d);
        ra.addFlashAttribute("success", "模板已删除");
        return "redirect:/admin/store/decoration/edit/" + (storeId != null ? storeId : "");
    }
}
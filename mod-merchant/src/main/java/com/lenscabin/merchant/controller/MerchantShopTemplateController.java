package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.ShopTemplate;
import com.lenscabin.common.repository.ShopTemplateRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 门店后台 — 工厂店模板 */
@Controller
@RequestMapping("/merchant/shop-templates")
public class MerchantShopTemplateController {

    private final ShopTemplateRepository templateRepo;

    public MerchantShopTemplateController(ShopTemplateRepository templateRepo) {
        this.templateRepo = templateRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<ShopTemplate> templates = storeId != null ? templateRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        model.addAttribute("templates", templates);
        // 指标卡统计口径：本店全量模板（页面无筛选，天然全量）
        long activeCount = templates.stream().filter(t -> "ACTIVE".equals(t.getStatus())).count();
        long draftCount = templates.stream().filter(t -> !"ACTIVE".equals(t.getStatus())).count();
        long typeCount = templates.stream()
                .map(ShopTemplate::getTemplateType)
                .filter(t -> t != null && !t.isBlank())
                .distinct().count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("模板总数", templates.size()),
                ListStats.stat("已启用", activeCount, "ok"),
                ListStats.stat("未启用", draftCount, "warn"),
                ListStats.stat("模板类型", typeCount + " 类", "accent")
        ));
        model.addAttribute("pageTitle", "工厂店模板");
        return "shop-templates";
    }

    /** v9 工作台只读数据接口：返回本店模板全量与概览统计，不改动任何业务写入逻辑 */
    @GetMapping("/api/list")
    @ResponseBody
    public Map<String, Object> listApi() {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<ShopTemplate> templates = storeId != null ? templateRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        long activeCount = templates.stream().filter(t -> "ACTIVE".equals(t.getStatus())).count();
        long draftCount = templates.size() - activeCount;
        long typeCount = templates.stream().map(ShopTemplate::getTemplateType)
                .filter(t -> t != null && !t.isBlank()).distinct().count();
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("total", templates.size());
        stats.put("active", activeCount);
        stats.put("draft", draftCount);
        stats.put("types", typeCount);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        // ★ 列表不返回完整 html_content：PC 首页模板正文有 120KB+，全量吐给列表页会拖慢首屏。
        //   只给长度与摘要，编辑 / 预览时再走 /api/detail/{id} 取全文。
        res.put("templates", templates.stream().map(this::toSummary).toList());
        res.put("stats", stats);
        return res;
    }

    /** 单个模板详情：含完整 html_content，供编辑与右侧预览使用 */
    @GetMapping("/api/detail/{id}")
    @ResponseBody
    public Map<String, Object> detailApi(@PathVariable Long id) {
        Map<String, Object> res = new LinkedHashMap<>();
        templateRepo.findById(id).ifPresent(t -> {
            res.put("success", true);
            res.put("template", toMap(t));
        });
        if (!res.containsKey("success")) {
            res.put("success", false);
            res.put("message", "模板不存在");
        }
        return res;
    }

    private Map<String, Object> toSummary(ShopTemplate t) {
        Map<String, Object> m = new LinkedHashMap<>();
        String html = t.getHtmlContent() == null ? "" : t.getHtmlContent();
        m.put("id", t.getId());
        m.put("name", t.getName());
        m.put("templateType", t.getTemplateType());
        m.put("status", t.getStatus());
        m.put("previewImage", t.getPreviewImage());
        m.put("htmlLength", html.length());
        // 摘要：给列表一个「有没有内容」的信号，正文长度单独给 htmlLength
        m.put("htmlContent", html.trim().isEmpty() ? "" : " ");
        m.put("createdAt", t.getCreatedAt() == null ? "" : t.getCreatedAt().format(DateTimeFormatter.ofPattern("MM-dd HH:mm")));
        return m;
    }

    private Map<String, Object> toMap(ShopTemplate t) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", t.getId());
        m.put("name", t.getName());
        m.put("templateType", t.getTemplateType());
        m.put("status", t.getStatus());
        m.put("htmlContent", t.getHtmlContent());
        m.put("htmlLength", t.getHtmlContent() == null ? 0 : t.getHtmlContent().length());
        m.put("previewImage", t.getPreviewImage());
        m.put("createdAt", t.getCreatedAt() == null ? "" : t.getCreatedAt().format(DateTimeFormatter.ofPattern("MM-dd HH:mm")));
        return m;
    }

    private boolean isAjax(HttpServletRequest req) {
        return "XMLHttpRequest".equals(req.getHeader("X-Requested-With"));
    }

    @PostMapping("/save")
    public Object save(@RequestParam(required = false) Long id,
                       @RequestParam String name,
                       @RequestParam(defaultValue = "HOME") String templateType,
                       @RequestParam(required = false) String htmlContent,
                       HttpServletRequest req,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        ShopTemplate t = id != null ? templateRepo.findById(id).orElse(new ShopTemplate()) : new ShopTemplate();
        t.setStoreId(storeId);
        t.setName(name);
        t.setTemplateType(templateType);
        t.setHtmlContent(htmlContent);
        if (t.getStatus() == null) t.setStatus("DRAFT");
        templateRepo.save(t);
        if (isAjax(req)) {
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("success", true);
            res.put("message", "模板已保存：" + name);
            res.put("id", t.getId());
            return ResponseEntity.ok(res);
        }
        ra.addFlashAttribute("success", "模板已保存：" + name);
        return "redirect:/merchant/shop-templates";
    }

    @PostMapping("/toggle/{id}")
    public Object toggle(@PathVariable Long id, HttpServletRequest req, RedirectAttributes ra) {
        final String[] newStatus = new String[1];
        templateRepo.findById(id).ifPresent(t -> {
            t.setStatus("ACTIVE".equals(t.getStatus()) ? "DRAFT" : "ACTIVE");
            templateRepo.save(t);
            newStatus[0] = t.getStatus();
        });
        if (isAjax(req)) {
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("success", true);
            res.put("message", "模板状态已切换");
            res.put("status", newStatus[0]);
            return ResponseEntity.ok(res);
        }
        ra.addFlashAttribute("success", "模板状态已切换");
        return "redirect:/merchant/shop-templates";
    }
}

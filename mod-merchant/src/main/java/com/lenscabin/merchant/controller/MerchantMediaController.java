package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreMedia;
import com.lenscabin.common.repository.StoreMediaRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 门店后台 — 图片空间 */
@Controller
@RequestMapping("/merchant/media")
public class MerchantMediaController {

    private final StoreMediaRepository mediaRepo;

    public MerchantMediaController(StoreMediaRepository mediaRepo) {
        this.mediaRepo = mediaRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        model.addAttribute("media", storeId != null ? mediaRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of());
        model.addAttribute("pageTitle", "图片空间");
        return "media";
    }

    /**
     * 上传图片空间素材。
     *
     * <p><b>2026-11-23（验收缺陷 D12）</b>：原方法只声明了 {@code @RequestParam("file")}，
     * 而前端（以及批量上传场景）传的是 {@code files} → Spring 直接抛
     * {@code MissingServletRequestPartException}（500）。现在两个字段名都接受并合并处理，
     * 上传目录与文件名策略保持不变。</p>
     */
    @PostMapping("/upload")
    @ResponseBody
    public Map<String, Object> upload(@RequestParam(value = "file", required = false) MultipartFile[] file,
                                      @RequestParam(value = "files", required = false) MultipartFile[] files) {
        Map<String, Object> r = new java.util.LinkedHashMap<>();
        java.util.List<MultipartFile> batch = new java.util.ArrayList<>();
        if (file != null) {
            for (MultipartFile f : file) {
                if (f != null) batch.add(f);
            }
        }
        if (files != null) {
            for (MultipartFile f : files) {
                if (f != null) batch.add(f);
            }
        }
        if (batch.isEmpty()) {
            r.put("success", false);
            r.put("message", "未选择文件");
            return r;
        }
        try {
            java.util.List<String> urls = new java.util.ArrayList<>();
            String dateDir = java.time.LocalDate.now().toString().replace("-", "");
            java.nio.file.Path saveDir = java.nio.file.Paths.get("/www/wwwroot/lenscabin.com/uploads", dateDir);
            java.nio.file.Files.createDirectories(saveDir);
            for (MultipartFile f : batch) {
                if (f == null || f.isEmpty()) continue;
                String orig = f.getOriginalFilename();
                String ext = "";
                if (orig != null && orig.contains(".")) {
                    ext = orig.substring(orig.lastIndexOf("."));
                }
                String filename = java.util.UUID.randomUUID().toString().substring(0, 12) + ext;
                f.transferTo(saveDir.resolve(filename).toFile());
                urls.add("/uploads/" + dateDir + "/" + filename);
            }
            if (urls.isEmpty()) {
                r.put("success", false);
                r.put("message", "没有可上传的文件");
                return r;
            }
            r.put("success", true);
            r.put("url", urls.get(0));
            r.put("urls", urls);
            r.put("message", "上传成功");
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "上传失败: " + e.getMessage());
        }
        return r;
    }

    /** v9 素材库只读接口：返回本店素材全量与概览统计 */
    @GetMapping("/api/list")
    @ResponseBody
    public Map<String, Object> listApi() {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<StoreMedia> media = storeId != null ? mediaRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        long images = media.stream().filter(m -> !"VIDEO".equals(m.getMediaType())).count();
        long videos = media.size() - images;
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("total", media.size());
        stats.put("images", images);
        stats.put("videos", videos);
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("media", media.stream().map(this::toMap).toList());
        res.put("stats", stats);
        return res;
    }

    private Map<String, Object> toMap(StoreMedia m) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", m.getId());
        o.put("name", m.getName());
        o.put("url", m.getUrl());
        o.put("mediaType", m.getMediaType());
        o.put("status", m.getStatus());
        o.put("createdAt", m.getCreatedAt() == null ? "" : m.getCreatedAt().format(DateTimeFormatter.ofPattern("MM-dd HH:mm")));
        return o;
    }

    private boolean isAjax(HttpServletRequest req) {
        return "XMLHttpRequest".equals(req.getHeader("X-Requested-With"));
    }

    @PostMapping("/save")
    public Object save(@RequestParam(required = false) Long id,
                       @RequestParam String name,
                       @RequestParam(required = false) String url,
                       @RequestParam(defaultValue = "IMAGE") String mediaType,
                       HttpServletRequest req,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        StoreMedia m = id != null ? mediaRepo.findById(id).orElse(new StoreMedia()) : new StoreMedia();
        m.setStoreId(storeId);
        m.setName(name);
        m.setUrl(url);
        m.setMediaType(mediaType);
        mediaRepo.save(m);
        if (isAjax(req)) {
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("success", true);
            res.put("message", "素材已保存：" + name);
            res.put("id", m.getId());
            res.put("media", toMap(m));
            return ResponseEntity.ok(res);
        }
        ra.addFlashAttribute("success", "素材已添加：" + name);
        return "redirect:/merchant/media";
    }

    /** v9 素材库删除：仅允许删除本店素材 */
    @PostMapping("/delete/{id}")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> delete(@PathVariable Long id, HttpServletRequest req) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        Map<String, Object> res = new LinkedHashMap<>();
        Optional<StoreMedia> found = mediaRepo.findById(id);
        if (found.isEmpty() || (storeId != null && !storeId.equals(found.get().getStoreId()))) {
            res.put("success", false);
            res.put("message", "素材不存在或不属于本店");
            return ResponseEntity.ok(res);
        }
        mediaRepo.delete(found.get());
        res.put("success", true);
        res.put("message", "素材已删除");
        return ResponseEntity.ok(res);
    }
}

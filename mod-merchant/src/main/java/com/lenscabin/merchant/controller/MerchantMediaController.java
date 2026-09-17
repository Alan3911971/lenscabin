package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreMedia;
import com.lenscabin.common.repository.StoreMediaRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Map;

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

    @PostMapping("/upload")
    @ResponseBody
    public Map<String, Object> upload(@RequestParam("file") MultipartFile[] files) {
        Map<String, Object> r = new java.util.LinkedHashMap<>();
        if (files == null || files.length == 0) {
            r.put("success", false);
            r.put("message", "文件为空");
            return r;
        }
        try {
            java.util.List<String> urls = new java.util.ArrayList<>();
            String dateDir = java.time.LocalDate.now().toString().replace("-", "");
            java.nio.file.Path saveDir = java.nio.file.Paths.get("/www/wwwroot/lenscabin.com/uploads", dateDir);
            java.nio.file.Files.createDirectories(saveDir);
            for (MultipartFile file : files) {
                if (file == null || file.isEmpty()) continue;
                String orig = file.getOriginalFilename();
                String ext = "";
                if (orig != null && orig.contains(".")) {
                    ext = orig.substring(orig.lastIndexOf("."));
                }
                String filename = java.util.UUID.randomUUID().toString().substring(0, 12) + ext;
                file.transferTo(saveDir.resolve(filename).toFile());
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

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String name,
                       @RequestParam(required = false) String url,
                       @RequestParam(defaultValue = "IMAGE") String mediaType,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        StoreMedia m = id != null ? mediaRepo.findById(id).orElse(new StoreMedia()) : new StoreMedia();
        m.setStoreId(storeId);
        m.setName(name);
        m.setUrl(url);
        m.setMediaType(mediaType);
        mediaRepo.save(m);
        ra.addFlashAttribute("success", "素材已添加：" + name);
        return "redirect:/merchant/media";
    }
}

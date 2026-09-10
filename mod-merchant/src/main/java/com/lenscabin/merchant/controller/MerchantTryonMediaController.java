package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.TryonMedia;
import com.lenscabin.common.repository.TryonMediaRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.util.*;

@Controller
@RequestMapping("/merchant/tryon-media")
public class MerchantTryonMediaController {

    @Autowired
    private TryonMediaRepository tryonMediaRepository;

    // 从session获取storeId，简化处理
    private Long getStoreId() {
        return 1L; // 默认门店ID，实际应从session获取
    }

    @GetMapping
    public String list(Model model) {
        List<TryonMedia> list = tryonMediaRepository.findByStoreIdOrderBySortOrderAscCreatedAtDesc(getStoreId());
        model.addAttribute("mediaList", list);
        model.addAttribute("pageTitle", "试戴屏保媒体");
        return "tryon-media";
    }

    @PostMapping("/upload")
    @ResponseBody
    public Map<String, Object> upload(@RequestParam("file") MultipartFile file,
                                       @RequestParam(value = "mediaType", defaultValue = "IMAGE") String mediaType,
                                       @RequestParam(value = "title", required = false) String title) {
        Map<String, Object> r = new LinkedHashMap<>();
        if (file.isEmpty()) {
            r.put("success", false);
            r.put("message", "文件为空");
            return r;
        }
        try {
            String dateDir = LocalDate.now().toString().replace("-", "");
            String originalFilename = file.getOriginalFilename();
            String ext = "";
            if (originalFilename != null && originalFilename.contains(".")) {
                ext = originalFilename.substring(originalFilename.lastIndexOf("."));
            }
            String filename = System.currentTimeMillis() + "_" + UUID.randomUUID().toString().substring(0, 8) + ext;
            Path saveDir = Paths.get("/www/wwwroot/lenscabin.com/uploads/tryon-media", dateDir);
            Files.createDirectories(saveDir);
            Path target = saveDir.resolve(filename);
            file.transferTo(target.toFile());
            String url = "/uploads/tryon-media/" + dateDir + "/" + filename;

            TryonMedia media = new TryonMedia();
            media.setStoreId(getStoreId());
            media.setMediaType(mediaType);
            media.setMediaUrl(url);
            media.setTitle(title != null ? title : originalFilename);
            media.setSortOrder(0);
            media.setStatus("ACTIVE");
            tryonMediaRepository.save(media);

            r.put("success", true);
            r.put("url", url);
            r.put("id", media.getId());
            r.put("message", "上传成功");
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "上传失败: " + e.getMessage());
        }
        return r;
    }

    @PostMapping("/delete/{id}")
    @ResponseBody
    public Map<String, Object> delete(@PathVariable Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Optional<TryonMedia> opt = tryonMediaRepository.findById(id);
            if (opt.isPresent()) {
                tryonMediaRepository.delete(opt.get());
                r.put("success", true);
                r.put("message", "删除成功");
            } else {
                r.put("success", false);
                r.put("message", "记录不存在");
            }
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "删除失败: " + e.getMessage());
        }
        return r;
    }

    @PostMapping("/update-sort")
    @ResponseBody
    public Map<String, Object> updateSort(@RequestBody List<Map<String, Object>> items) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            for (Map<String, Object> item : items) {
                Long id = Long.valueOf(item.get("id").toString());
                Integer sortOrder = Integer.valueOf(item.get("sortOrder").toString());
                Optional<TryonMedia> opt = tryonMediaRepository.findById(id);
                if (opt.isPresent()) {
                    TryonMedia media = opt.get();
                    media.setSortOrder(sortOrder);
                    tryonMediaRepository.save(media);
                }
            }
            r.put("success", true);
            r.put("message", "排序更新成功");
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "排序更新失败: " + e.getMessage());
        }
        return r;
    }

    @PostMapping("/toggle-status/{id}")
    @ResponseBody
    public Map<String, Object> toggleStatus(@PathVariable Long id) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Optional<TryonMedia> opt = tryonMediaRepository.findById(id);
            if (opt.isPresent()) {
                TryonMedia media = opt.get();
                media.setStatus("ACTIVE".equals(media.getStatus()) ? "INACTIVE" : "ACTIVE");
                tryonMediaRepository.save(media);
                r.put("success", true);
                r.put("status", media.getStatus());
                r.put("message", "状态更新成功");
            } else {
                r.put("success", false);
                r.put("message", "记录不存在");
            }
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "状态更新失败: " + e.getMessage());
        }
        return r;
    }

    // 公开接口：获取活跃的媒体列表（供前端试戴页使用）
    @GetMapping("/api/list")
    @ResponseBody
    public Map<String, Object> apiList(@RequestParam(value = "storeId", required = false) Long storeId,
                                        @RequestParam(value = "mediaType", required = false) String mediaType) {
        Map<String, Object> r = new LinkedHashMap<>();
        Long sid = storeId != null ? storeId : getStoreId();
        List<TryonMedia> list;
        if (mediaType != null && !mediaType.isEmpty()) {
            list = tryonMediaRepository.findByStoreIdAndMediaTypeAndStatusOrderBySortOrderAscCreatedAtDesc(sid, mediaType, "ACTIVE");
        } else {
            list = tryonMediaRepository.findByStoreIdAndStatusOrderBySortOrderAscCreatedAtDesc(sid, "ACTIVE");
        }
        List<Map<String, Object>> data = new ArrayList<>();
        for (TryonMedia m : list) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", m.getId());
            item.put("mediaType", m.getMediaType());
            item.put("mediaUrl", m.getMediaUrl());
            item.put("title", m.getTitle());
            item.put("description", m.getDescription());
            item.put("sortOrder", m.getSortOrder());
            data.add(item);
        }
        r.put("success", true);
        r.put("data", data);
        return r;
    }
}

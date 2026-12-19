package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.TryonMedia;
import com.lenscabin.common.repository.TryonMediaRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.AiAutomationQueryService;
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

    @Autowired
    private AiAutomationQueryService queryService;

    /* 2026-11-13-05 同族收口：原实现连 session 都不读、直接 return 1L，任何门店上传的试戴屏保
       都会写到 1 号店、任何门店都只能看到 1 号店的屏保（读别家 + 写错家）。
       改走权威规则 AiAutomationQueryService#resolvePcStore：身份看角色，绝不回落默认店。 */
    private Long getStoreId() {
        return queryService.resolvePcStore(MerchantSessionUtils.currentStoreId(),
                MerchantSessionUtils.currentFactoryId(), MerchantSessionUtils.currentRole());
    }

    @GetMapping
    public String list(Model model) {
        List<TryonMedia> list = tryonMediaRepository.findByStoreIdOrderBySortOrderAscCreatedAtDesc(getStoreId());
        model.addAttribute("mediaList", list);
        // 指标卡统计口径：本店全量媒体素材
        long imageCount = list.stream().filter(m -> "IMAGE".equals(m.getMediaType())).count();
        long videoCount = list.stream().filter(m -> "VIDEO".equals(m.getMediaType())).count();
        long activeCount = list.stream().filter(m -> "ACTIVE".equals(m.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("媒体总数", list.size()),
                ListStats.stat("图片", imageCount, "accent"),
                ListStats.stat("视频", videoCount, "accent"),
                ListStats.stat("启用中", activeCount, "ok"),
                ListStats.stat("已停用", list.size() - activeCount, "warn")
        ));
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
            /* 2026-11-13 IDOR 收口（同族：写前必须校验归属）：原实现 findById 后直接删，
               任意登录账号可按 id 跨店删别家屏保。先解析本会话门店，归属不符在写之前拒绝。 */
            Long storeId = getStoreId();
            Optional<TryonMedia> opt = tryonMediaRepository.findById(id);
            if (opt.isPresent()) {
                if (!storeId.equals(opt.get().getStoreId())) {
                    r.put("success", false);
                    r.put("message", "无权操作其他门店的素材");
                    return r;
                }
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
            /* 2026-11-13 IDOR 收口（同族：写前必须校验归属）：入参是 id 列表，原实现逐条 findById
               直接改，任意登录账号可夹带别家素材的 id 跨店改排序。方案选「整体拒绝」：
               先逐条校验完归属，只要有一条不是本店素材就整批拒绝、一条都不写，
               避免批量写出现「前半批已落库、后半批被拒」的半更新状态。 */
            Long storeId = getStoreId();
            List<TryonMedia> checked = new ArrayList<>();
            for (Map<String, Object> item : items) {
                Long id = Long.valueOf(item.get("id").toString());
                Integer sortOrder = Integer.valueOf(item.get("sortOrder").toString());
                Optional<TryonMedia> opt = tryonMediaRepository.findById(id);
                if (opt.isEmpty()) continue; // 原实现对缺行静默跳过，保持该口径
                if (!storeId.equals(opt.get().getStoreId())) {
                    r.put("success", false);
                    r.put("message", "无权操作其他门店的素材");
                    return r;
                }
                opt.get().setSortOrder(sortOrder);
                checked.add(opt.get());
            }
            for (TryonMedia media : checked) {
                tryonMediaRepository.save(media);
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
            /* 2026-11-13 IDOR 收口（同族：写前必须校验归属）：原实现 findById 后直接切换
               上下架状态，任意登录账号可按 id 让别家屏保下架/复活。写之前校验归属。 */
            Long storeId = getStoreId();
            Optional<TryonMedia> opt = tryonMediaRepository.findById(id);
            if (opt.isPresent()) {
                if (!storeId.equals(opt.get().getStoreId())) {
                    r.put("success", false);
                    r.put("message", "无权操作其他门店的素材");
                    return r;
                }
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

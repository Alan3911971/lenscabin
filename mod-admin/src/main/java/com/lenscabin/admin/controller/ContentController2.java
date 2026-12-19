package com.lenscabin.admin.controller;
import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller; import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
@Controller @RequestMapping("/admin/store/content2")
public class ContentController2 {
    private final ContentItemRepository contentRepo;
    public ContentController2(ContentItemRepository contentRepo){this.contentRepo=contentRepo;}
    @GetMapping({"","/"}) public String list(Model m){
        java.util.List<ContentItem> contents = contentRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreId());
        m.addAttribute("contents", contents);
        long published = contents.stream().filter(c -> "PUBLISHED".equals(c.getStatus())).count();
        long reviewing = contents.stream().filter(c -> "REVIEWING".equals(c.getStatus())).count();
        long approved = contents.stream().filter(c -> "APPROVED".equals(c.getStatus())).count();
        m.addAttribute("stats", ListStats.of(
                ListStats.stat("内容总数", contents.size(), "accent"),
                ListStats.stat("已发布", published, "ok"),
                ListStats.stat("审核中", reviewing, "warn"),
                ListStats.stat("已通过", approved)));
        return "admin/store/content/list";}
    @GetMapping("/videos") public String videos(Model m){
        m.addAttribute("videos",contentRepo.findByStoreIdAndStatus(SessionUtils.currentStoreId(),"PUBLISHED"));return "admin/store/content/videos";}
}
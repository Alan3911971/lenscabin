package com.lenscabin.admin.controller;
import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Controller; import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
@Controller @RequestMapping("/admin/store/content2")
public class ContentController2 {
    private final ContentItemRepository contentRepo;
    public ContentController2(ContentItemRepository contentRepo){this.contentRepo=contentRepo;}
    @GetMapping({"","/"}) public String list(Model m){
        m.addAttribute("contents",contentRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreId()));return "admin/store/content/list";}
    @GetMapping("/videos") public String videos(Model m){
        m.addAttribute("videos",contentRepo.findByStoreIdAndStatus(SessionUtils.currentStoreId(),"PUBLISHED"));return "admin/store/content/videos";}
}
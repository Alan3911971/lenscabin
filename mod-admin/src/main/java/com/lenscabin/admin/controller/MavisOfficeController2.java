package com.lenscabin.admin.controller;
import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Controller; import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
@Controller @RequestMapping("/admin/store/mavis2")
public class MavisOfficeController2 {
    private final AgentWorkflowRepository workflowRepo; private final AgentTaskRepository taskRepo;
    public MavisOfficeController2(AgentWorkflowRepository workflowRepo, AgentTaskRepository taskRepo){
        this.workflowRepo=workflowRepo;this.taskRepo=taskRepo;}
    @GetMapping({"","/"}) public String dashboard(Model m){
        Long storeId=SessionUtils.currentStoreId();
        m.addAttribute("workflows",workflowRepo.findByStoreIdOrderByCreatedAtDesc(storeId));
        m.addAttribute("runningCount",workflowRepo.findByStoreIdAndStatus(storeId,"RUNNING").size());
        return "admin/store/mavis/dashboard";}
    @GetMapping("/workflow/{id}") public String workflowDetail(@PathVariable Long id, Model m){
        m.addAttribute("workflow",workflowRepo.findById(id).orElse(null));return "admin/store/mavis/workflow-detail";}
}
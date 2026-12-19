package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.AgentTaskRepository;
import com.lenscabin.common.entity.AgentTask;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.List;

/**
 * 数字员工工作台页面。
 *
 * 与 mavis-office 的 9 个「单次生成」卡片区分开：
 * 这两个员工是真的会自己查数据、分多步干活的（引擎 + 工具 + 闸门）。
 */
@Controller
@RequestMapping("/admin/store/digital-employee")
public class DigitalEmployeeController {

    private final AgentTaskRepository taskRepo;
    private final com.lenscabin.common.repository.StoreRepository storeRepo;

    @Autowired
    public DigitalEmployeeController(AgentTaskRepository taskRepo,
                                     com.lenscabin.common.repository.StoreRepository storeRepo) {
        this.taskRepo = taskRepo;
        this.storeRepo = storeRepo;
    }

    @GetMapping
    public String page(@RequestParam(value = "agent", required = false) String agent, Model model) {
        if (agent == null || agent.isEmpty()) agent = "MARKETING";
        model.addAttribute("agentCode", agent.toUpperCase());
        model.addAttribute("agentLabel", "OPERATIONS".equalsIgnoreCase(agent) ? "数据Agent（经营诊断）" : "营销推广Agent");
        Long storeId = SessionUtils.currentStoreId();
        String role = SessionUtils.currentRole();

        // 平台管理员没有绑定门店，页面上要给他选门店的入口，否则接口会因为没有 storeId 直接 401
        if ("SAAS_ADMIN".equals(role) && storeId == null) {
            List<Store> stores = storeRepo.findAll();
            model.addAttribute("storeList", stores);
            if (!stores.isEmpty()) {
                storeId = stores.get(0).getId();
                model.addAttribute("delegated", true);
            }
        }

        if (storeId != null) {
            List<AgentTask> all = taskRepo.findByStoreIdAndAgentTypeOrderByCreatedAtDesc(
                    storeId, agent.toUpperCase());
            model.addAttribute("recentTasks", all.size() > 10 ? all.subList(0, 10) : all);
        } else {
            model.addAttribute("recentTasks", java.util.Collections.emptyList());
        }
        model.addAttribute("currentStoreId", storeId);
        return "admin/store/digital-employee";
    }
}

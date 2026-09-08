package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.saas.service.AiAgentService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Agent管理 Controller - 统一执行框架
 * 调用AiAgentService执行真实AI任务,替代之前的占位假输出
 */
@Controller
@RequestMapping("/admin/store/agent")
public class AgentController {

    private final AgentTaskRepository taskRepo;
    private final StoreQuotaModelRepository quotaRepo;
    private final QuotaConsumptionRepository consumptionRepo;
    private final AiAgentService aiAgentService;

    public AgentController(AgentTaskRepository taskRepo,
                           StoreQuotaModelRepository quotaRepo,
                           QuotaConsumptionRepository consumptionRepo,
                           AiAgentService aiAgentService) {
        this.taskRepo = taskRepo;
        this.quotaRepo = quotaRepo;
        this.consumptionRepo = consumptionRepo;
        this.aiAgentService = aiAgentService;
    }

    @GetMapping
    public String taskList(@RequestParam(required = false) String type, Model model) {
        List<AgentTask> tasks;
        if (type != null && !type.isEmpty()) {
            tasks = taskRepo.findByStoreIdAndAgentTypeOrderByCreatedAtDesc(SessionUtils.currentStoreId(), type);
        } else {
            tasks = taskRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreId());
        }
        StoreQuotaModel quota = quotaRepo.findByStoreId(SessionUtils.currentStoreId()).orElse(new StoreQuotaModel());
        model.addAttribute("tasks", tasks);
        model.addAttribute("quota", quota);
        model.addAttribute("type", type);
        model.addAttribute("pageTitle", "Agent管理");
        return "admin/store/agent-tasks";
    }

    @PostMapping("/execute")
    public String execute(@RequestParam String agentType,
                          @RequestParam String title,
                          @RequestParam String inputContent,
                          @RequestParam(required = false, defaultValue = "1000") Long estimatedTokens,
                          RedirectAttributes ra) {
        StoreQuotaModel quota = quotaRepo.findByStoreId(SessionUtils.currentStoreId()).orElse(null);
        if (quota == null || quota.getBalance() < estimatedTokens) {
            ra.addFlashAttribute("error", "模型额度不足! 当前剩余: " + (quota != null ? quota.getBalance() : 0) + " token");
            return "redirect:/admin/store/agent";
        }

        // 预扣额度
        quota.setBalance(quota.getBalance() - estimatedTokens);
        quota.setTotalConsumed(quota.getTotalConsumed() + estimatedTokens);
        quotaRepo.save(quota);

        // 创建任务记录
        AgentTask task = new AgentTask();
        task.setStoreId(SessionUtils.currentStoreId());
        task.setAgentType(agentType);
        task.setTitle(title);
        task.setInputContent(inputContent);
        task.setTokensUsed(estimatedTokens);
        task.setTriggeredBy("店员");
        task.setStatus("PROCESSING");
        task.setStartedAt(LocalDateTime.now());
        task = taskRepo.save(task);

        // 调用AiAgentService执行AI任务
        AiAgentService.AgentResult result = aiAgentService.call(agentType, inputContent, estimatedTokens);
        long actualTokens = result.getTokensUsed();

        task.setOutputContent(result.getContent());
        task.setTokensUsed(actualTokens);

        if (result.isSuccess()) {
            task.setStatus("COMPLETED");
            task.setCompletedAt(LocalDateTime.now());
        } else {
            task.setStatus("FAILED");
            task.setErrorMessage(result.getError());
        }
        taskRepo.save(task);

        // 如果实际消耗与预估不同，调整额度
        if (actualTokens < estimatedTokens) {
            quota.setBalance(quota.getBalance() + (estimatedTokens - actualTokens));
            quota.setTotalConsumed(quota.getTotalConsumed() - (estimatedTokens - actualTokens));
            quotaRepo.save(quota);
        } else if (actualTokens > estimatedTokens && quota.getBalance() >= (actualTokens - estimatedTokens)) {
            quota.setBalance(quota.getBalance() - (actualTokens - estimatedTokens));
            quota.setTotalConsumed(quota.getTotalConsumed() + (actualTokens - estimatedTokens));
            quotaRepo.save(quota);
        }

        // 记录消耗流水
        QuotaConsumption log = new QuotaConsumption();
        log.setStoreId(SessionUtils.currentStoreId()); log.setFactoryId(SessionUtils.currentFactoryId());
        log.setQuotaType("MODEL"); log.setAgentType(agentType);
        log.setModelTokens(actualTokens); log.setSource("AGENT");
        log.setRemark(title); log.setRefId(task.getId());
        consumptionRepo.save(log);

        ra.addFlashAttribute("success", "Agent执行完成! 消耗: " + actualTokens + " token");
        return "redirect:/admin/store/agent/detail/" + task.getId();
    }

    @GetMapping("/detail/{id}")
    public String taskDetail(@PathVariable Long id, Model model) {
        AgentTask task = taskRepo.findById(id).orElse(null);
        model.addAttribute("task", task);
        model.addAttribute("pageTitle", "Agent任务详情");
        return "admin/store/agent-detail";
    }
}
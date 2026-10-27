package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.saas.service.AiAgentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    private static final Logger logger = LoggerFactory.getLogger(AgentController.class);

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
        Long storeId = SessionUtils.currentStoreId();
        if (estimatedTokens <= 0) {
            ra.addFlashAttribute("error", "预估 token 必须大于 0");
            return "redirect:/admin/store/agent";
        }
        // 预扣额度：必须原子。原来是「查-改-写」，并发两个任务会在同一余额快照上互相覆盖，
        // 结果是额度被凭空多扣或少扣（历史 topay 与流水 6,796 的差额就来自这类写法）。
        // 扣之前要确保行存在，否则 UPDATE 影响 0 行会被误判成「余额不足」。
        ensureModelRow(storeId);
        int deducted = quotaRepo.deductBalanceAtomic(storeId, estimatedTokens);
        if (deducted == 0) {
            Long cur = quotaRepo.readBalance(storeId);
            ra.addFlashAttribute("error", "模型额度不足! 当前剩余: " + (cur == null ? 0 : cur) + " token");
            return "redirect:/admin/store/agent";
        }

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

        // 如果实际消耗与预估不同，调整额度（原子语句，避免并发下把差额加丢）
        boolean extraUnpaid = false;
        if (actualTokens < estimatedTokens) {
            long diff = estimatedTokens - actualTokens;
            int n = quotaRepo.refundBalanceAtomic(storeId, diff);
            if (n == 0) {
                logger.warn("[Agent] 差额退还失败 storeId={} diff={}", storeId, diff);
            }
        } else if (actualTokens > estimatedTokens) {
            long diff = actualTokens - estimatedTokens;
            // 补扣：余额不足时也必须记录真实消耗，不允许「消耗了却扣不到」的白嫖
            int n = quotaRepo.deductBalanceAtomic(storeId, diff);
            if (n == 0) {
                Long cur = quotaRepo.readBalance(storeId);
                logger.warn("[Agent] 超出预估部分补扣失败（余额不足）storeId={} diff={} balance={}", storeId, diff, cur);
                extraUnpaid = true;
            }
        }

        // 记录消耗流水
        QuotaConsumption log = new QuotaConsumption();
        log.setStoreId(SessionUtils.currentStoreId()); log.setFactoryId(SessionUtils.currentFactoryId());
        log.setQuotaType("MODEL"); log.setAgentType(agentType);
        log.setModelTokens(actualTokens); log.setSource("AGENT");
        log.setRemark(title); log.setRefId(task.getId());
        consumptionRepo.save(log);

        if (extraUnpaid) {
            // 超出预估的部分没扣到：必须让用户知道，不能被 success 提示盖掉
            ra.addFlashAttribute("error", "Agent 已执行，但实际消耗 " + actualTokens + " 超出预估 " + estimatedTokens
                    + "，超出的 " + (actualTokens - estimatedTokens) + " token 因余额不足未能扣除，请充值后核对流水");
        } else {
            ra.addFlashAttribute("success", "Agent执行完成! 消耗: " + actualTokens + " token");
        }
        return "redirect:/admin/store/agent/detail/" + task.getId();
    }

    /** 原子扣款要求行必须存在，否则影响 0 行会被误判成余额不足 */
    private void ensureModelRow(Long storeId) {
        try {
            if (quotaRepo.findByStoreId(storeId).isPresent()) {
                return;
            }
            StoreQuotaModel n = new StoreQuotaModel();
            n.setStoreId(storeId);
            n.setBalance(0L);
            n.setTotalRecharged(0L);
            quotaRepo.saveAndFlush(n);
        } catch (RuntimeException e) {
            logger.warn("[Agent] 并发创建模型额度行冲突 storeId={}", storeId);
        }
    }

    @GetMapping("/detail/{id}")
    public String taskDetail(@PathVariable Long id, Model model) {
        AgentTask task = taskRepo.findById(id).orElse(null);
        model.addAttribute("task", task);
        model.addAttribute("pageTitle", "Agent任务详情");
        return "admin/store/agent-detail";
    }
}
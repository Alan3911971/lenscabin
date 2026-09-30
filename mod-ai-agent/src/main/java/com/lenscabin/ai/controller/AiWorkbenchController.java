package com.lenscabin.ai.controller;

import com.lenscabin.ai.core.AgentPlugin;
import com.lenscabin.ai.core.AgentPluginRegistry;
import com.lenscabin.ai.service.DraftService;
import com.lenscabin.common.entity.SessionUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * AI 工作台 Controller
 * <p>
 * 提供 AI 工作台页面、Agent 列表、对话页面。
 * 集成在门店后台（mod-merchant）中，共享登录态。
 * </p>
 */
@Controller
@RequestMapping("/merchant/ai")
public class AiWorkbenchController {

    private static final Logger log = LoggerFactory.getLogger(AiWorkbenchController.class);

    private final AgentPluginRegistry pluginRegistry;
    private final DraftService draftService;

    @Autowired
    public AiWorkbenchController(AgentPluginRegistry pluginRegistry, DraftService draftService) {
        this.pluginRegistry = pluginRegistry;
        this.draftService = draftService;
    }

    /**
     * AI 工作台主页
     */
    @GetMapping("/workbench")
    public String workbench(HttpServletRequest request, Model model) {
        // 获取登录态
        HttpSession session = request.getSession();
        Object merchantUser = session.getAttribute("merchantUser");
        if (merchantUser == null) {
            return "redirect:/merchant/login";
        }

        Long storeId = (Long) session.getAttribute("storeId");
        Long factoryId = (Long) session.getAttribute("factoryId");
        String merchantRole = (String) session.getAttribute("merchantRole");

        // 获取所有已注册的 Agent
        List<AgentPlugin> agents = pluginRegistry.getAllPlugins();
        Map<String, List<AgentPlugin>> groupedAgents = groupAgentsByCategory(agents);

        model.addAttribute("agents", agents);
        model.addAttribute("groupedAgents", groupedAgents);
        model.addAttribute("agentCount", agents.size());
        model.addAttribute("storeId", storeId);
        model.addAttribute("factoryId", factoryId);
        model.addAttribute("merchantRole", merchantRole);
        model.addAttribute("pageTitle", "AI 工作台");
        model.addAttribute("activeMenu", "ai_workbench");

        log.info("AI工作台访问: storeId={}, role={}, agentCount={}", storeId, merchantRole, agents.size());

        return "ai/workbench";
    }

    /**
     * Agent 对话页面
     */
    @GetMapping("/chat/{agentType}")
    public String chat(@PathVariable String agentType, HttpServletRequest request, Model model) {
        // 获取登录态
        HttpSession session = request.getSession();
        Object merchantUser = session.getAttribute("merchantUser");
        if (merchantUser == null) {
            return "redirect:/merchant/login";
        }

        Long storeId = (Long) session.getAttribute("storeId");
        Long factoryId = (Long) session.getAttribute("factoryId");
        String merchantRole = (String) session.getAttribute("merchantRole");
        Long userId = (Long) session.getAttribute("merchantUserId");
        String username = (String) session.getAttribute("merchantUsername");

        // 获取 Agent 信息
        AgentPlugin agent = pluginRegistry.getPlugin(agentType);
        if (agent == null) {
            model.addAttribute("error", "未找到Agent: " + agentType);
            return "ai/workbench";
        }

        // 获取所有 Agent（用于侧边栏）
        List<AgentPlugin> agents = pluginRegistry.getAllPlugins();
        Map<String, List<AgentPlugin>> groupedAgents = groupAgentsByCategory(agents);

        model.addAttribute("agent", agent);
        model.addAttribute("agentType", agentType);
        model.addAttribute("agents", agents);
        model.addAttribute("groupedAgents", groupedAgents);
        model.addAttribute("storeId", storeId);
        model.addAttribute("factoryId", factoryId);
        model.addAttribute("merchantRole", merchantRole);
        model.addAttribute("userId", userId);
        model.addAttribute("username", username);
        model.addAttribute("pageTitle", agent.getAgentName());
        model.addAttribute("activeMenu", "ai_workbench");

        log.info("Agent对话页访问: agentType={}, storeId={}, userId={}", agentType, storeId, userId);

        return "ai/chat";
    }

    /**
     * 内容生产流水线页面
     */
    @GetMapping("/pipeline")
    public String pipeline(HttpServletRequest request, Model model) {
        HttpSession session = request.getSession();
        Object merchantUser = session.getAttribute("merchantUser");
        if (merchantUser == null) {
            return "redirect:/merchant/login";
        }

        Long storeId = (Long) session.getAttribute("storeId");
        Long userId = (Long) session.getAttribute("merchantUserId");

        model.addAttribute("storeId", storeId);
        model.addAttribute("userId", userId);
        model.addAttribute("pageTitle", "内容生产流水线");
        model.addAttribute("activeMenu", "ai_workbench");

        log.info("内容生产流水线页面访问: storeId={}, userId={}", storeId, userId);

        return "ai/pipeline";
    }

    /**
     * GEO效果监测页面
     */
    @GetMapping("/monitor")
    public String monitor(HttpServletRequest request, Model model) {
        HttpSession session = request.getSession();
        Object merchantUser = session.getAttribute("merchantUser");
        if (merchantUser == null) {
            return "redirect:/merchant/login";
        }
        Long storeId = (Long) session.getAttribute("storeId");
        model.addAttribute("storeId", storeId);
        model.addAttribute("pageTitle", "GEO效果监测");
        model.addAttribute("activeMenu", "ai_monitor");
        return "ai/monitor";
    }

    /**
     * 自动化任务页面
     */
    @GetMapping("/automation")
    public String automation(HttpServletRequest request, Model model) {
        HttpSession session = request.getSession();
        Object merchantUser = session.getAttribute("merchantUser");
        if (merchantUser == null) {
            return "redirect:/merchant/login";
        }
        Long storeId = (Long) session.getAttribute("storeId");
        model.addAttribute("storeId", storeId);
        model.addAttribute("pageTitle", "自动化任务");
        model.addAttribute("activeMenu", "ai_automation");
        return "ai/automation";
    }

    /**
     * 系统配置页面（品牌初始化 / 提示词模板 / AI 模型配置）
     */
    @GetMapping("/config")
    public String config(HttpServletRequest request, Model model) {
        HttpSession session = request.getSession();
        Object merchantUser = session.getAttribute("merchantUser");
        if (merchantUser == null) {
            return "redirect:/merchant/login";
        }
        Long storeId = (Long) session.getAttribute("storeId");
        model.addAttribute("storeId", storeId);
        model.addAttribute("pageTitle", "系统配置");
        model.addAttribute("activeMenu", "ai_config");
        return "ai/config";
    }

    /**
     * 成员管理页面
     */
    @GetMapping("/member")
    public String member(HttpServletRequest request, Model model) {
        HttpSession session = request.getSession();
        Object merchantUser = session.getAttribute("merchantUser");
        if (merchantUser == null) {
            return "redirect:/merchant/login";
        }
        Long storeId = (Long) session.getAttribute("storeId");
        model.addAttribute("storeId", storeId);
        model.addAttribute("pageTitle", "成员管理");
        model.addAttribute("activeMenu", "ai_member");
        return "ai/member";
    }

    /**
     * 内容分发页面（平台账号绑定 / 发布任务）
     */
    @GetMapping("/distribute")
    public String distribute(HttpServletRequest request, Model model) {
        HttpSession session = request.getSession();
        Object merchantUser = session.getAttribute("merchantUser");
        if (merchantUser == null) {
            return "redirect:/merchant/login";
        }
        Long storeId = (Long) session.getAttribute("storeId");
        model.addAttribute("storeId", storeId);
        model.addAttribute("pageTitle", "内容分发");
        model.addAttribute("activeMenu", "ai_distribute");
        return "ai/distribute";
    }

    /**
     * 广告投放页面（侧边栏统一跳转 /launch）
     */
    @GetMapping("/launch")
    public String launch(HttpServletRequest request, Model model) {
        HttpSession session = request.getSession();
        Object merchantUser = session.getAttribute("merchantUser");
        if (merchantUser == null) {
            return "redirect:/merchant/login";
        }
        Long storeId = (Long) session.getAttribute("storeId");
        model.addAttribute("storeId", storeId);
        model.addAttribute("pageTitle", "广告投放");
        model.addAttribute("activeMenu", "ai_launch");
        return "ai/launch";
    }

    /**
     * 草稿待办列表
     */
    @GetMapping("/drafts")
    public String draftList(@RequestParam(required = false) String status,
                            HttpServletRequest request, Model model) {
        HttpSession session = request.getSession();
        Object merchantUser = session.getAttribute("merchantUser");
        if (merchantUser == null) {
            return "redirect:/merchant/login";
        }

        Long storeId = (Long) session.getAttribute("storeId");
        Long userId = (Long) session.getAttribute("merchantUserId");

        // 查询草稿列表
        List<Map<String, Object>> drafts = draftService.getDraftList(storeId, status);

        // 统计各状态数量
        long pendingCount = drafts.stream().filter(d -> "PENDING".equals(d.get("status")) || "PENDING".equals(d.get("status"))).count();
        long approvedCount = drafts.stream().filter(d -> "APPROVED".equals(d.get("status"))).count();
        long rejectedCount = drafts.stream().filter(d -> "REJECTED".equals(d.get("status"))).count();

        model.addAttribute("drafts", drafts);
        model.addAttribute("totalCount", drafts.size());
        model.addAttribute("pendingCount", pendingCount);
        model.addAttribute("approvedCount", approvedCount);
        model.addAttribute("rejectedCount", rejectedCount);
        model.addAttribute("currentStatus", status);
        model.addAttribute("storeId", storeId);
        model.addAttribute("userId", userId);
        model.addAttribute("pageTitle", "草稿待办");
        model.addAttribute("activeMenu", "ai_drafts");

        log.info("草稿待办访问: storeId={}, status={}, total={}", storeId, status, drafts.size());

        return "ai/draft-todo";
    }

    /**
     * 草稿审核详情页
     */
    @GetMapping("/drafts/{draftType}/{draftId}")
    public String draftReview(@PathVariable String draftType, @PathVariable Long draftId,
                              HttpServletRequest request, Model model) {
        HttpSession session = request.getSession();
        Object merchantUser = session.getAttribute("merchantUser");
        if (merchantUser == null) {
            return "redirect:/merchant/login";
        }

        Long storeId = (Long) session.getAttribute("storeId");
        Long userId = (Long) session.getAttribute("merchantUserId");
        String username = (String) session.getAttribute("merchantUsername");

        // 查询草稿详情
        Map<String, Object> draftDetail = draftService.getDraftDetail(draftType, draftId);
        Object draft = draftDetail.get("draft");
        Object items = draftDetail.get("items");

        model.addAttribute("draftType", draftType);
        model.addAttribute("draftId", draftId);
        model.addAttribute("draft", draft);
        model.addAttribute("items", items);
        model.addAttribute("storeId", storeId);
        model.addAttribute("userId", userId);
        model.addAttribute("username", username);
        model.addAttribute("pageTitle", "草稿审核");
        model.addAttribute("activeMenu", "ai_drafts");

        log.info("草稿审核页访问: draftType={}, draftId={}, storeId={}", draftType, draftId, storeId);

        return "ai/draft-review";
    }

    /**
     * 按分类分组Agent
     * 业务Agent和营销Agent（按8大领域分组）
     */
    private Map<String, List<AgentPlugin>> groupAgentsByCategory(List<AgentPlugin> agents) {
        Map<String, List<AgentPlugin>> grouped = new LinkedHashMap<>();
        // 预设分类顺序
        List<String> businessCategories = new ArrayList<>();
        List<String> marketingCategories = new ArrayList<>();

        for (AgentPlugin agent : agents) {
            String category = agent.getCategory();
            if (category == null) {
                category = "其他";
            }
            // 营销技能按子分类分组
            String displayCategory;
            if (category.startsWith("营销技能-")) {
                displayCategory = category;
                if (!marketingCategories.contains(displayCategory)) {
                    marketingCategories.add(displayCategory);
                }
            } else if (category.contains("营销")) {
                displayCategory = "营销技能-其他";
                if (!marketingCategories.contains(displayCategory)) {
                    marketingCategories.add(displayCategory);
                }
            } else {
                displayCategory = "业务Agent";
                if (!businessCategories.contains(displayCategory)) {
                    businessCategories.add(displayCategory);
                }
            }
            grouped.computeIfAbsent(displayCategory, k -> new ArrayList<>()).add(agent);
        }
        return grouped;
    }
}

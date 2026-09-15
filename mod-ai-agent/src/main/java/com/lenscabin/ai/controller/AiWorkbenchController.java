package com.lenscabin.ai.controller;

import com.lenscabin.ai.core.AgentPlugin;
import com.lenscabin.ai.core.AgentPluginRegistry;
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

import java.util.List;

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

    @Autowired
    public AiWorkbenchController(AgentPluginRegistry pluginRegistry) {
        this.pluginRegistry = pluginRegistry;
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

        model.addAttribute("agents", agents);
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

        model.addAttribute("agent", agent);
        model.addAttribute("agentType", agentType);
        model.addAttribute("agents", agents);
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
     * 草稿待办列表
     */
    @GetMapping("/drafts")
    public String draftList(HttpServletRequest request, Model model) {
        HttpSession session = request.getSession();
        Object merchantUser = session.getAttribute("merchantUser");
        if (merchantUser == null) {
            return "redirect:/merchant/login";
        }

        Long storeId = (Long) session.getAttribute("storeId");
        model.addAttribute("storeId", storeId);
        model.addAttribute("pageTitle", "草稿待办");
        model.addAttribute("activeMenu", "ai_drafts");

        // TODO: 查询草稿列表（阶段四实现）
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

        model.addAttribute("draftType", draftType);
        model.addAttribute("draftId", draftId);
        model.addAttribute("pageTitle", "草稿审核");
        model.addAttribute("activeMenu", "ai_drafts");

        // TODO: 查询草稿详情（阶段四实现）
        return "ai/draft-review";
    }
}

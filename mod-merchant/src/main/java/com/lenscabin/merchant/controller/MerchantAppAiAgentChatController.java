package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.AppAgentChatService;
import com.lenscabin.merchant.support.AppErrorText;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App — 通用 Agent 对话（2026-11-17 新建）。
 *
 * <p>只做薄转发，业务全在 {@link AppAgentChatService}。这两条路径挂在
 * {@code /merchant/api/app/**} 下，自动获得 token 鉴权：
 * {@code MerchantAppAuthInterceptor} 解析 token → 写入 {@code MerchantAppContext}
 * → 按类级 {@code @RequireAppRole(OPERATOR)} 放行店长与店员（导购 403）。
 *
 * <p><b>智能开单不在本控制器</b>：ORDER 在本期前端依旧走原来的
 * {@code /ai/text} + {@code /ai/confirm}，本端点只服务非开单岗位。
 */
@RestController
@RequestMapping("/merchant/api/app/ai/agent")
@RequireAppRole(RequireAppRole.Level.OPERATOR)
public class MerchantAppAiAgentChatController {

    private final AppAgentChatService chatService;

    @Autowired
    public MerchantAppAiAgentChatController(AppAgentChatService chatService) {
        this.chatService = chatService;
    }

    /** 下达对话任务：POST /merchant/api/app/ai/agent/chat */
    @PostMapping("/chat")
    @SuppressWarnings("unchecked")
    public Map<String, Object> chat(@RequestBody Map<String, Object> body) {
        try {
            Map<String, Object> b = body == null ? Collections.emptyMap() : body;
            String code = b.get("agentCode") == null ? "" : String.valueOf(b.get("agentCode")).trim();
            String message = b.get("message") == null ? "" : String.valueOf(b.get("message")).trim();
            Object historyObj = b.get("history");
            List<Map> history = historyObj instanceof List
                    ? (List<Map>) historyObj : Collections.<Map>emptyList();
            return chatService.submit(code, message, history);
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "Agent对话", "任务提交失败，请稍后重试"));
        }
    }

    /** 轮询任务结果：GET /merchant/api/app/ai/agent/task/{id} */
    @GetMapping("/task/{id}")
    public Map<String, Object> task(@PathVariable Long id) {
        try {
            return chatService.view(id);
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "Agent对话", "任务状态读取失败，请稍后重试"));
        }
    }

    private Map<String, Object> fail(String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("message", message);
        return r;
    }
}

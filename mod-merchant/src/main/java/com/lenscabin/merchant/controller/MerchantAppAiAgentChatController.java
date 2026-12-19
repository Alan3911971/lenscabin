package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.AppAgentChatService;
import com.lenscabin.merchant.support.AppErrorText;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 店员端 App — 通用 Agent 能力入口（2026-11-17 新建，v1.1 最终口径）。
 *
 * <p>只做薄转发，业务全在 {@link AppAgentChatService}。路径挂在
 * {@code /merchant/api/app/**} 下，自动获得 token 鉴权：
 * {@code MerchantAppAuthInterceptor} 解析 token → 写入 {@code MerchantAppContext}
 * → 按类级 {@code @RequireAppRole(OPERATOR)} 放行店长与店员（导购 403）。
 *
 * <p><b>智能开单不在本控制器</b>：ORDER 在本期前端依旧走原来的
 * {@code /ai/text} + {@code /ai/confirm}，本端点只服务非开单岗位。
 *
 * <p><b>POST /chat 只认 agentCode 与 message</b>：clientMsgId 仅做日志，
 * history 不接（AgentEngine 不接受外部历史，传了只会误导）。
 */
@RestController
@RequestMapping("/merchant/api/app/ai/agent")
@RequireAppRole(RequireAppRole.Level.OPERATOR)
public class MerchantAppAiAgentChatController {

    private static final Logger log = LoggerFactory.getLogger(MerchantAppAiAgentChatController.class);

    private static final String SUBMIT_FAILED = "SUBMIT_FAILED";

    private final AppAgentChatService chatService;

    @Autowired
    public MerchantAppAiAgentChatController(AppAgentChatService chatService) {
        this.chatService = chatService;
    }

    /** 下达对话任务：POST /merchant/api/app/ai/agent/chat */
    @PostMapping("/chat")
    public Map<String, Object> chat(@RequestBody Map<String, Object> body) {
        try {
            Map<String, Object> b = body == null ? Collections.emptyMap() : body;
            String code = b.get("agentCode") == null ? "" : String.valueOf(b.get("agentCode")).trim();
            String message = b.get("message") == null ? "" : String.valueOf(b.get("message")).trim();
            if (b.get("clientMsgId") != null) {
                log.debug("[app agent chat] clientMsgId={} code={}", b.get("clientMsgId"), code);
            }
            return chatService.submit(code, message);
        } catch (Exception e) {
            return fail(SUBMIT_FAILED,
                    AppErrorText.safe(e, "Agent对话", "任务提交失败，请稍后重试"));
        }
    }

    /**
     * 执行一条待确认动作：POST /merchant/api/app/ai/agent/pending/execute
     *
     * <p>形态照 PC 的 {@code POST /merchant/api/ai/marketing/confirm}，只是把 Session 鉴权换成 App token。
     * 请求 {@code {taskId, index}}；<b>不接前端传的 storeId</b>，一律取 token 里的当前门店。
     */
    @PostMapping("/pending/execute")
    public Map<String, Object> executePending(@RequestBody Map<String, Object> body) {
        try {
            Map<String, Object> b = body == null ? Collections.emptyMap() : body;
            Long taskId = null;
            Integer index = null;
            try {
                taskId = Long.valueOf(String.valueOf(b.get("taskId")).trim());
                index = Integer.valueOf(String.valueOf(b.get("index")).trim());
            } catch (Exception e) {
                return fail(SUBMIT_FAILED, "参数错误：需要 taskId 和 index");
            }
            return chatService.executePending(taskId, index);
        } catch (Exception e) {
            return fail(SUBMIT_FAILED,
                    AppErrorText.safe(e, "商品上架", "上架失败，请稍后重试"));
        }
    }

    /** 轮询任务结果：GET /merchant/api/app/ai/agent/task/{id} */
    @GetMapping("/task/{id}")
    public Map<String, Object> task(@PathVariable Long id) {
        try {
            return chatService.view(id);
        } catch (Exception e) {
            return fail(SUBMIT_FAILED,
                    AppErrorText.safe(e, "Agent对话", "任务状态读取失败，请稍后重试"));
        }
    }

    private Map<String, Object> fail(String errorCode, String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("errorCode", errorCode);
        r.put("message", message);
        return r;
    }
}

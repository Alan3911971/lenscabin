package com.lenscabin.merchant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.AgentTask;
import com.lenscabin.common.repository.AgentTaskRepository;
import com.lenscabin.merchant.support.AppAgentCatalog;
import com.lenscabin.merchant.support.AppErrorText;
import com.lenscabin.saas.agentcore.DigitalEmployeeService;
import com.lenscabin.saas.service.ModelRouterService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 店员端 App 通用 Agent 对话薄适配层（2026-11-17 新建）。
 *
 * <p><b>不动的东西</b>：PC 的 {@code MerchantDigitalEmployeeController}、开单链路的
 * {@code MerchantAppAiController}，以及引擎 {@code DigitalEmployeeService} 本身。
 * 本类只在它们外面加一层 App 专用入口：有引擎的岗位复用引擎 submit()；
 * 没引擎的岗位用固定人设做单轮文本对话，落 lc_agent_task 供前端轮询。
 *
 * <p><b>线程边界</b>：身份参数（storeId/staffId/realName/历史）全部在主线程从
 * {@link MerchantAppContext} 取好后显式传给后台任务；后台线程绝不碰 ThreadLocal 上下文，
 * 否则池化线程会复用上一个人的身份。
 *
 * <p><b>计费边界</b>：LITE_CHAT 只走 {@link ModelRouterService#chatCompletionDetailed}
 * 这一个出口（预扣、实扣、失败退还都在那里），本类不自写额度扣减，
 * 也绝不调用 chatCompletionNoQuota。
 */
@Service
public class AppAgentChatService {

    private static final Logger log = LoggerFactory.getLogger(AppAgentChatService.class);

    /** LITE_CHAT 单轮对话的输出上限；与计费预扣同源 */
    private static final int LITE_MAX_TOKENS = 2048;

    /** 模型网关并发有限，池子刻意只开 2 个，与公共引擎保持同一量级 */
    private final ExecutorService pool = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "app-agent-lite-chat");
        t.setDaemon(true);
        return t;
    });

    private final DigitalEmployeeService employeeService;
    private final AgentTaskRepository taskRepo;
    private final ModelRouterService modelRouter;
    private final AppAgentCatalog catalog;
    private final ObjectMapper json;

    @Autowired
    public AppAgentChatService(DigitalEmployeeService employeeService,
                               AgentTaskRepository taskRepo,
                               ModelRouterService modelRouter,
                               AppAgentCatalog catalog,
                               ObjectMapper json) {
        this.employeeService = employeeService;
        this.taskRepo = taskRepo;
        this.modelRouter = modelRouter;
        this.catalog = catalog;
        this.json = json;
    }

    /**
     * 提交一次对话。返回 taskId 后立即让前端轮询，不在 HTTP 线程等模型。
     *
     * @param code    Agent 编码（大小写不敏感）
     * @param message 店员输入
     * @param history 前端历史 [{role,content|text}]，只取最近若干条 user/assistant
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public Map<String, Object> submit(String code, String message, List<Map> history) {
        AppAgentCatalog.AgentSpec spec = catalog.of(code);
        if (spec == null) {
            return fail("没有这个数字员工：" + (code == null ? "" : code.trim()));
        }
        String text = message == null ? "" : message.trim();
        if (text.length() < 4) {
            return fail("把想做的事说清楚一点（至少 4 个字）");
        }

        // 身份只从 App token 上下文取；body 里传的 storeId 从头到尾不参与
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            return fail("登录态缺失门店");
        }
        Long staffId = MerchantAppContext.currentStaffId();
        String realName = MerchantAppContext.currentRealName();

        try {
            if (spec.getMode() == AppAgentCatalog.Mode.ENGINE) {
                AgentTask task = employeeService.submit(
                        spec.getCode(), storeId, staffId, realName, text);
                return accepted(task.getId(), spec);
            }

            AgentTask task = new AgentTask();
            task.setStoreId(storeId);
            task.setAgentType(spec.getCode());
            task.setTitle(clip(spec.getLabel(), 60));
            task.setInputContent(text);
            task.setStatus("PROCESSING");
            task.setTriggeredBy(clip(realName, 50));
            task.setStartedAt(LocalDateTime.now());
            task.setCreatedAt(LocalDateTime.now());
            task = taskRepo.save(task);

            final Long taskId = task.getId();
            final List<ModelRouterService.ChatMessage> msgs = toChatMessages(history);
            pool.submit(() -> runLiteChat(taskId, storeId, spec, text, msgs));
            return accepted(taskId, spec);
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "Agent对话", "任务提交失败，请稍后重试"));
        }
    }

    /** 轮询任务。字段结构与 PC /merchant/api/ai/employee/task/{id} 逐字段一致，额外补 mode */
    public Map<String, Object> view(Long taskId) {
        Long storeId = MerchantAppContext.currentStoreId();
        try {
            AgentTask t = taskId == null ? null : taskRepo.findById(taskId).orElse(null);
            if (t == null) {
                return fail("任务不存在");
            }
            // 比 PC 更严：PC 允许 sid 为 null 时不校验，App 一律要能对上当前门店
            if (storeId == null || !storeId.equals(t.getStoreId())) {
                return fail("任务不属于当前门店");
            }

            Map<String, Object> m = new LinkedHashMap<>();
            m.put("success", true);
            m.put("taskId", t.getId());
            m.put("agentType", t.getAgentType());
            m.put("status", t.getStatus());
            m.put("title", t.getTitle());
            m.put("tokens", t.getTokensUsed());
            m.put("error", t.getErrorMessage());
            m.put("startedAt", t.getStartedAt() == null ? null : String.valueOf(t.getStartedAt()));
            m.put("completedAt", t.getCompletedAt() == null ? null : String.valueOf(t.getCompletedAt()));

            String out = t.getOutputContent();
            if (out != null && !out.isEmpty()) {
                try {
                    JsonNode node = json.readTree(out);
                    if (node.has("answer")) m.put("answer", node.get("answer").asText());
                    if (node.has("trace")) m.put("trace", node.get("trace").asText());
                    if (node.has("elapsedMs")) m.put("elapsedMs", node.get("elapsedMs").asLong());
                    if (node.has("stopReason")) m.put("stopReason", node.get("stopReason").asText());
                    if (node.has("delivered")) m.put("delivered", node.get("delivered").asBoolean());

                    JsonNode kids = node.path("children");
                    if (kids.isArray() && kids.size() > 0) {
                        List<Map<String, Object>> children = new ArrayList<>();
                        for (JsonNode k : kids) {
                            Map<String, Object> cm = new LinkedHashMap<>();
                            cm.put("taskId", k.path("taskId").asLong());
                            cm.put("agentType", k.path("agentType").asText());
                            cm.put("status", k.path("status").asText());
                            cm.put("tokens", k.path("tokens").asLong());
                            cm.put("elapsedSec", k.path("elapsedSec").asLong());
                            cm.put("delivered", k.path("delivered").asBoolean());
                            children.add(cm);
                        }
                        m.put("children", children);
                    }

                    List<Map<String, Object>> pending = new ArrayList<>();
                    JsonNode arr = node.path("pending");
                    if (arr.isArray()) {
                        int i = 0;
                        for (JsonNode p : arr) {
                            Map<String, Object> pm = new LinkedHashMap<>();
                            pm.put("index", i++);
                            pm.put("tool", p.path("tool").asText());
                            pm.put("confirmText", p.path("confirmText").asText());
                            pm.put("args", json.convertValue(p.path("args"), Map.class));
                            pm.put("executed", false);
                            pending.add(pm);
                        }
                    }
                    m.put("pending", pending);
                } catch (Exception parseEx) {
                    // 解析失败：原文当答案，别让店员看到一个空白任务
                    m.put("answer", out);
                }
            }

            AppAgentCatalog.AgentSpec spec = catalog.of(t.getAgentType());
            m.put("mode", spec == null ? "ENGINE" : spec.getMode().name());
            return m;
        } catch (Exception e) {
            return fail(AppErrorText.safe(e, "Agent对话", "任务状态读取失败，请稍后重试"));
        }
    }

    /** 后台单轮对话：无引擎岗位只产出文本，不调用任何工具、不触发业务动作 */
    private void runLiteChat(Long taskId, Long storeId, AppAgentCatalog.AgentSpec spec,
                             String text, List<ModelRouterService.ChatMessage> history) {
        long started = System.currentTimeMillis();
        try {
            ModelRouterService.ChatResult result = modelRouter.chatCompletionDetailed(
                    storeId, spec.getCode(), spec.getSystemPrompt(), text, history,
                    LITE_MAX_TOKENS, taskId);
            String answer = result == null || result.content() == null ? "" : result.content();

            AgentTask t = taskRepo.findById(taskId).orElse(null);
            if (t == null) return;
            Map<String, Object> output = new LinkedHashMap<>();
            output.put("answer", answer);
            output.put("elapsedMs", System.currentTimeMillis() - started);
            output.put("stopReason", "COMPLETED");
            output.put("source", AppAgentCatalog.Mode.LITE_CHAT.name());
            t.setOutputContent(json.writeValueAsString(output));
            t.setStatus("COMPLETED");
            t.setTokensUsed(result == null ? 0L : result.tokens());
            t.setErrorMessage(null);
            t.setCompletedAt(LocalDateTime.now());
            taskRepo.save(t);
        } catch (Exception e) {
            log.error("[App Agent] LITE_CHAT 执行失败 taskId={} code={}", taskId, spec.getCode(), e);
            AgentTask t = taskRepo.findById(taskId).orElse(null);
            if (t == null) return;
            t.setStatus("FAILED");
            t.setErrorMessage(clip(AppErrorText.safe(e, "Agent对话", "任务执行失败，请稍后重试"), 200));
            t.setCompletedAt(LocalDateTime.now());
            taskRepo.save(t);
        }
    }

    /** 前端历史 → 模型消息：只认 user/assistant，带 ai 别名兼容前端 message.role */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private List<ModelRouterService.ChatMessage> toChatMessages(List<Map> history) {
        List<ModelRouterService.ChatMessage> msgs = new ArrayList<>();
        if (history == null) return msgs;
        for (Map raw : history) {
            if (raw == null || msgs.size() >= 8) continue;
            Object roleObj = raw.get("role");
            Object contentObj = raw.get("content");
            if (contentObj == null) contentObj = raw.get("text");
            String role = roleObj == null ? "" : String.valueOf(roleObj).trim().toLowerCase(Locale.ROOT);
            if ("ai".equals(role)) role = "assistant";
            if (!"user".equals(role) && !"assistant".equals(role)) continue;
            String content = contentObj == null ? "" : String.valueOf(contentObj);
            if (content.trim().isEmpty()) continue;
            msgs.add(new ModelRouterService.ChatMessage(role, content));
        }
        return msgs;
    }

    private Map<String, Object> accepted(Long taskId, AppAgentCatalog.AgentSpec spec) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("taskId", taskId);
        r.put("agentCode", spec.getCode());
        r.put("agentName", spec.getLabel());
        r.put("status", "PROCESSING");
        r.put("mode", spec.getMode().name());
        r.put("message", "已接到任务，正在执行");
        return r;
    }

    private Map<String, Object> fail(String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("message", message);
        return r;
    }

    private static String clip(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}

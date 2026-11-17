package com.lenscabin.merchant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.AgentTask;
import com.lenscabin.common.repository.AgentTaskRepository;
import com.lenscabin.merchant.support.AppAgentCatalog;
import com.lenscabin.merchant.support.AppErrorText;
import com.lenscabin.saas.agentcore.DigitalEmployeeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 店员端 App 通用 Agent 薄适配层（2026-11-17 新建，v1.1 最终口径）。
 *
 * <p><b>不动的东西</b>：PC 的 {@code MerchantDigitalEmployeeController}、开单链路的
 * {@code MerchantAppAiController}，以及引擎 {@code DigitalEmployeeService} 本身。
 *
 * <p><b>只做两类事</b>：
 * <ul>
 *   <li>{@code ENGINE}：复用公共引擎 submit()，异步任务 + 前端轮询；</li>
 *   <li>{@code REDIRECT / UNAVAILABLE / ORDER}：明确返回失败与原因，
 *       <b>不建任务、不调模型、不产生 taskId</b>。有 taskId 前端就会去轮询并渲染成假成功。</li>
 * </ul>
 *
 * <p><b>计费边界</b>：本期只有 ENGINE 路走引擎内部唯一的模型调用出口，额度扣减、
 * 失败退还都由既有逻辑负责；其余三类零调用、零扣费。本类不写任何额度代码。
 *
 * <p><b>身份边界</b>：storeId/staffId/realName 只从 {@link MerchantAppContext} 取，
 * body 传的 storeId 一律忽略，取不到直接失败、不回落默认门店。
 */
@Service
public class AppAgentChatService {

    private static final String INVALID_AGENT = "INVALID_AGENT";
    private static final String CAPABILITY_REDIRECT = "CAPABILITY_REDIRECT";
    private static final String AGENT_NOT_AVAILABLE = "AGENT_NOT_AVAILABLE";
    private static final String MESSAGE_TOO_SHORT = "MESSAGE_TOO_SHORT";
    private static final String STORE_MISSING = "STORE_MISSING";
    private static final String SUBMIT_FAILED = "SUBMIT_FAILED";

    private final DigitalEmployeeService employeeService;
    private final AgentTaskRepository taskRepo;
    private final AppAgentCatalog catalog;
    private final ObjectMapper json;

    @Autowired
    public AppAgentChatService(DigitalEmployeeService employeeService,
                               AgentTaskRepository taskRepo,
                               AppAgentCatalog catalog,
                               ObjectMapper json) {
        this.employeeService = employeeService;
        this.taskRepo = taskRepo;
        this.catalog = catalog;
        this.json = json;
    }

    /**
     * 提交一次对话。只有 ENGINE 会拿到 taskId；其余类别返回带 errorCode 的失败体。
     *
     * @param code    Agent 编码（大小写不敏感）
     * @param message 店员输入（至少 4 个字）
     */
    public Map<String, Object> submit(String code, String message) {
        AppAgentCatalog.AgentSpec spec = catalog.of(code);
        if (spec == null) {
            return fail(INVALID_AGENT, "没有这个数字员工：" + (code == null ? "" : code.trim()));
        }
        String text = message == null ? "" : message.trim();
        if (text.length() < 4) {
            return fail(MESSAGE_TOO_SHORT, "把想做的事说清楚一点（至少 4 个字）");
        }

        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            return fail(STORE_MISSING, "登录态缺失门店");
        }

        switch (spec.getKind()) {
            case REDIRECT:
                // 硬红线：这里绝不能带 taskId，否则前端会当成功去轮询
                return redirect(spec);
            case UNAVAILABLE:
                return fail(AGENT_NOT_AVAILABLE, spec.getNotice());
            case ORDER:
                return fail(AGENT_NOT_AVAILABLE, spec.getNotice());
            case ENGINE:
            default:
                break;
        }

        try {
            AgentTask task = employeeService.submit(spec.getCode(), storeId,
                    MerchantAppContext.currentStaffId(),
                    MerchantAppContext.currentRealName(), text);
            return accepted(task.getId(), spec);
        } catch (Exception e) {
            return fail(SUBMIT_FAILED,
                    AppErrorText.safe(e, "Agent对话", "任务提交失败，请稍后重试"));
        }
    }

    /**
     * 轮询任务。字段结构与 PC /merchant/api/ai/employee/task/{id} 逐字段一致。
     *
     * <p>比 PC 更严：PC 在 sid 为 null 时不校验门店，App 只要 sid 缺失或门店对不上一律拒绝。
     */
    public Map<String, Object> view(Long taskId) {
        Long storeId = MerchantAppContext.currentStoreId();
        try {
            AgentTask t = taskId == null ? null : taskRepo.findById(taskId).orElse(null);
            if (storeId == null || t == null) {
                return failPlain("任务不存在");
            }
            if (!storeId.equals(t.getStoreId())) {
                return failPlain("任务不属于当前门店");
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
            return m;
        } catch (Exception e) {
            return failPlain(AppErrorText.safe(e, "Agent对话", "任务状态读取失败，请稍后重试"));
        }
    }

    private Map<String, Object> accepted(Long taskId, AppAgentCatalog.AgentSpec spec) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("taskId", taskId);
        r.put("agentCode", spec.getCode());
        r.put("agentName", spec.getLabel());
        r.put("status", "PROCESSING");
        r.put("message", "已接到任务，正在执行");
        return r;
    }

    /** 重定向失败体：只有 errorCode/redirectScreen/message，绝无 taskId */
    private Map<String, Object> redirect(AppAgentCatalog.AgentSpec spec) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("errorCode", CAPABILITY_REDIRECT);
        r.put("redirectScreen", spec.getRedirectScreen());
        r.put("message", spec.getNotice());
        return r;
    }

    private Map<String, Object> fail(String errorCode, String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("errorCode", errorCode);
        r.put("message", message);
        return r;
    }

    /** 轮询接口的失败体沿用旧口径：App 前端只认 success/message */
    private Map<String, Object> failPlain(String message) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("message", message);
        return r;
    }
}

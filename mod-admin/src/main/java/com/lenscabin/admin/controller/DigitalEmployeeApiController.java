package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.admin.service.agentcore.AgentResult;
import com.lenscabin.admin.service.agentcore.AgentToolContext;
import com.lenscabin.admin.service.agentcore.DigitalEmployeeService;
import com.lenscabin.common.entity.AgentTask;
import com.lenscabin.common.repository.AgentTaskRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 数字员工 REST API（门店后台）
 *   POST /admin/store/digital-employee/api/run    下达任务 {agentCode, goal}
 *   GET  /admin/store/digital-employee/api/task/{id}  查任务结果与轨迹
 *
 * 同步执行：一次任务最多 8 轮模型调用，实测单轮 3~10s。
 * 若 nginx proxy_read_timeout 小于任务耗时，前端会拿到 504 —— 届时再改异步，
 * 一期先保证链路可跑通、结果可复盘。
 */
@RestController
@RequestMapping("/admin/store/digital-employee/api")
public class DigitalEmployeeApiController {

    private static final Logger log = LoggerFactory.getLogger(DigitalEmployeeApiController.class);

    private final DigitalEmployeeService service;
    private final AgentTaskRepository taskRepo;

    @Autowired
    public DigitalEmployeeApiController(DigitalEmployeeService service, AgentTaskRepository taskRepo) {
        this.service = service;
        this.taskRepo = taskRepo;
    }

    @PostMapping("/run")
    public ResponseEntity<Map<String, Object>> run(@RequestBody Map<String, Object> body) {
        Map<String, Object> res = new LinkedHashMap<>();
        Long storeId = SessionUtils.currentStoreId();
        String role = SessionUtils.currentRole();

        // 平台管理员没有绑定门店，允许显式指定要代跑的门店（审计留痕）。
        // 其它角色一律只能用自己 session 里的 storeId —— 传了也忽略，防越权。
        boolean delegated = false;
        if ("SAAS_ADMIN".equals(role) && body.get("storeId") != null) {
            try {
                storeId = Long.valueOf(String.valueOf(body.get("storeId")));
                delegated = true;
            } catch (NumberFormatException ignore) {
                // 忽略非法 storeId，继续用默认逻辑
            }
        }

        if (storeId == null) {
            res.put("success", false);
            res.put("error", "未登录或没有绑定门店");
            return ResponseEntity.status(401).body(res);
        }
        String agentCode = body.get("agentCode") == null ? null : String.valueOf(body.get("agentCode"));
        String goal = body.get("goal") == null ? null : String.valueOf(body.get("goal"));

        Long userId = SessionUtils.currentUserId();
        String username = SessionUtils.currentUsername();

        if (delegated) {
            log.info("[数字员工] 平台管理员代跑: operator={} storeId={} agentCode={}", username, storeId, agentCode);
        }

        try {
            AgentTask t = service.submit(agentCode, storeId, userId, username, goal);
            res.put("success", true);
            res.put("taskId", t.getId());
            res.put("status", t.getStatus());
            res.put("message", "任务已提交，正在执行，请轮询 /task/{id} 获取结果");
            return ResponseEntity.ok(res);
        } catch (IllegalArgumentException e) {
            res.put("success", false);
            res.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(res);
        } catch (Exception e) {
            log.error("[数字员工] 接口异常 agentCode={} storeId={}", agentCode, storeId, e);
            res.put("success", false);
            res.put("error", "任务执行失败：" + e.getMessage());
            return ResponseEntity.status(500).body(res);
        }
    }

    @GetMapping("/task/{id}")
    public ResponseEntity<Map<String, Object>> task(@PathVariable Long id) {
        Map<String, Object> res = new LinkedHashMap<>();
        Long storeId = SessionUtils.currentStoreId();
        AgentTask t = taskRepo.findById(id).orElse(null);
        if (t == null) {
            res.put("success", false);
            res.put("error", "任务不存在");
            return ResponseEntity.status(404).body(res);
        }
        // 越权保护：只能看本门店的任务（平台管理员可跨门店查看）
        boolean saasAdmin = "SAAS_ADMIN".equals(SessionUtils.currentRole());
        if (!saasAdmin && storeId != null && t.getStoreId() != null && !t.getStoreId().equals(storeId)) {
            res.put("success", false);
            res.put("error", "无权查看该任务");
            return ResponseEntity.status(403).body(res);
        }
        res.put("success", true);
        res.put("id", t.getId());
        res.put("agentType", t.getAgentType());
        res.put("title", t.getTitle());
        res.put("status", t.getStatus());
        res.put("input", t.getInputContent());
        res.put("tokensUsed", t.getTokensUsed());
        res.put("errorMessage", t.getErrorMessage());
        res.put("startedAt", String.valueOf(t.getStartedAt()));
        res.put("completedAt", String.valueOf(t.getCompletedAt()));

        // 结果体在 outputContent（JSON），拆开给前端直接用
        try {
            if (t.getOutputContent() != null && t.getOutputContent().startsWith("{")) {
                com.fasterxml.jackson.databind.JsonNode n =
                        new com.fasterxml.jackson.databind.ObjectMapper().readTree(t.getOutputContent());
                res.put("answer", n.path("answer").asText(null));
                res.put("stopReason", n.path("stopReason").asText(null));
                res.put("trace", n.path("trace").asText(null));
                res.put("elapsedMs", n.path("elapsedMs").asLong(0));
                java.util.List<Map<String, Object>> pend = new java.util.ArrayList<>();
                com.fasterxml.jackson.databind.JsonNode arr = n.path("pending");
                if (arr.isArray()) {
                    for (com.fasterxml.jackson.databind.JsonNode p : arr) {
                        Map<String, Object> m = new LinkedHashMap<>();
                        m.put("tool", p.path("tool").asText());
                        m.put("confirmText", p.path("confirmText").asText());
                        pend.add(m);
                    }
                }
                res.put("pending", pend);
            } else {
                res.put("answer", t.getOutputContent());
            }
        } catch (Exception e) {
            res.put("answer", t.getOutputContent());
        }
        return ResponseEntity.ok(res);
    }

    private java.util.List<Map<String, Object>> toPendingList(AgentResult r) {
        java.util.List<Map<String, Object>> list = new java.util.ArrayList<>();
        if (r.pending == null) return list;
        for (AgentToolContext.PendingAction p : r.pending) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("tool", p.tool);
            m.put("args", p.args);
            m.put("confirmText", p.confirmText);
            list.add(m);
        }
        return list;
    }
}

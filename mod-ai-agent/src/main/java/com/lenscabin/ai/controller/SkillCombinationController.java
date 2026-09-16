package com.lenscabin.ai.controller;

import com.lenscabin.ai.agent.marketing.SkillCombinationEngine;
import com.lenscabin.common.entity.SkillCombination;
import com.lenscabin.common.entity.SkillCombinationLog;
import com.lenscabin.common.repository.SkillCombinationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 技能组合Controller
 * 提供技能组合的列表、详情、执行等REST API
 */
@Slf4j
@RestController
@RequestMapping("/merchant/api/ai/combinations")
public class SkillCombinationController {

    @Autowired
    private SkillCombinationRepository combinationRepository;

    @Autowired
    private SkillCombinationEngine combinationEngine;

    /**
     * 获取所有启用的技能组合
     */
    @GetMapping
    public ResponseEntity<Map<String, Object>> list() {
        Map<String, Object> result = new HashMap<>();
        try {
            List<SkillCombination> combinations = combinationRepository.findByStatus(1);
            result.put("success", true);
            result.put("data", combinations);
            result.put("total", combinations.size());
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("获取技能组合列表失败", e);
            result.put("success", false);
            result.put("message", "获取失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 获取技能组合详情
     */
    @GetMapping("/{combinationId}")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable String combinationId) {
        Map<String, Object> result = new HashMap<>();
        try {
            SkillCombination combination = combinationRepository.findByCombinationId(combinationId)
                    .orElse(null);
            if (combination == null) {
                result.put("success", false);
                result.put("message", "技能组合不存在");
                return ResponseEntity.status(404).body(result);
            }
            result.put("success", true);
            result.put("data", combination);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("获取技能组合详情失败", e);
            result.put("success", false);
            result.put("message", "获取失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 执行技能组合
     */
    @PostMapping("/{combinationId}/execute")
    public ResponseEntity<Map<String, Object>> execute(
            @PathVariable String combinationId,
            @RequestBody Map<String, Object> requestBody,
            HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        try {
            // 获取登录态
            HttpSession session = request.getSession();
            Object merchantUser = session.getAttribute("merchantUser");
            if (merchantUser == null) {
                result.put("success", false);
                result.put("message", "未登录");
                return ResponseEntity.status(401).body(result);
            }

            Long storeId = (Long) session.getAttribute("storeId");
            Long userId = (Long) session.getAttribute("merchantUserId");
            String userInput = (String) requestBody.get("userInput");

            if (userInput == null || userInput.isEmpty()) {
                result.put("success", false);
                result.put("message", "用户输入不能为空");
                return ResponseEntity.badRequest().body(result);
            }

            log.info("执行技能组合: combinationId={}, storeId={}, userInput={}",
                    combinationId, storeId, userInput);

            // 执行技能组合
            SkillCombinationLog execLog = combinationEngine.execute(combinationId, userInput, storeId, userId);

            result.put("success", "SUCCESS".equals(execLog.getStatus()));
            result.put("data", execLog);
            result.put("finalOutput", execLog.getFinalOutput());
            result.put("stepOutputs", execLog.getStepOutputs());

            if (!"SUCCESS".equals(execLog.getStatus())) {
                result.put("message", execLog.getErrorMessage());
                return ResponseEntity.status(500).body(result);
            }

            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("执行技能组合失败", e);
            result.put("success", false);
            result.put("message", "执行失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }
}

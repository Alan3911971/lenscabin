package com.lenscabin.ai.agent.marketing;

import com.lenscabin.ai.core.AgentPlugin;
import com.lenscabin.ai.core.AgentPluginRegistry;
import com.lenscabin.ai.core.AgentRequest;
import com.lenscabin.ai.core.AgentResponse;
import com.lenscabin.common.entity.SkillCombination;
import com.lenscabin.common.entity.SkillCombinationLog;
import com.lenscabin.common.repository.SkillCombinationLogRepository;
import com.lenscabin.common.repository.SkillCombinationRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 技能组合执行引擎
 * 按顺序执行多个技能步骤，将上一步输出作为下一步输入
 */
@Slf4j
@Service
public class SkillCombinationEngine {

    @Autowired
    private SkillCombinationRepository combinationRepository;

    @Autowired
    private SkillCombinationLogRepository logRepository;

    @Autowired
    private AgentPluginRegistry pluginRegistry;

    private static final ObjectMapper JSON = new ObjectMapper();

    /**
     * 执行技能组合
     */
    public SkillCombinationLog execute(String combinationId, String userInput,
                                        Long storeId, Long userId) {
        long startTime = System.currentTimeMillis();

        // 创建执行日志
        SkillCombinationLog execLog = new SkillCombinationLog();
        execLog.setCombinationId(combinationId);
        execLog.setStoreId(storeId);
        execLog.setUserId(userId);
        execLog.setUserInput(userInput);
        execLog.setStatus("RUNNING");
        execLog = logRepository.save(execLog);

        try {
            // 获取技能组合
            SkillCombination combination = combinationRepository.findByCombinationId(combinationId)
                    .orElseThrow(() -> new RuntimeException("技能组合不存在: " + combinationId));

            if (combination.getStatus() != 1) {
                throw new RuntimeException("技能组合已禁用: " + combinationId);
            }

            // 解析步骤定义
            List<Map<String, Object>> steps = parseSteps(combination.getSteps());
            log.info("开始执行技能组合[{}]: {}个步骤", combination.getName(), steps.size());

            // 执行步骤
            Map<String, Object> context = new HashMap<>();
            context.put("userInput", userInput);
            List<Map<String, Object>> stepOutputs = new ArrayList<>();
            String lastOutput = userInput;

            for (int i = 0; i < steps.size(); i++) {
                Map<String, Object> step = steps.get(i);
                String skillId = (String) step.get("skillId");
                String stepName = (String) step.get("name");
                String inputTemplate = (String) step.get("inputTemplate");

                log.info("执行步骤[{}/{}]: {} ({})", i + 1, steps.size(), stepName, skillId);

                // 构建步骤输入
                String stepInput = buildStepInput(inputTemplate, userInput, lastOutput, context);

                // 调用技能Agent
                String agentType = "MARKETING_" + skillId.toUpperCase();
                AgentPlugin agent = pluginRegistry.getPlugin(agentType);
                if (agent == null) {
                    throw new RuntimeException("技能Agent不存在: " + agentType);
                }

                AgentRequest request = new AgentRequest();
                request.setAgentType(agentType);
                request.setUserInput(stepInput);
                request.setStoreId(storeId);
                request.setUserId(userId);
                request.setSessionId("combination_" + execLog.getId() + "_" + i);
                request.setHistory(new ArrayList<>());
                request.setMaxTokens(2000);

                AgentResponse response = agent.handle(request);
                if (!response.isSuccess()) {
                    throw new RuntimeException("步骤执行失败: " + stepName + " - " + response.getMessage());
                }

                lastOutput = response.getMessage();
                context.put("step_" + i + "_output", lastOutput);

                // 保存步骤输出
                Map<String, Object> stepOutput = new HashMap<>();
                stepOutput.put("stepIndex", i);
                stepOutput.put("skillId", skillId);
                stepOutput.put("stepName", stepName);
                stepOutput.put("input", stepInput);
                stepOutput.put("output", lastOutput);
                stepOutputs.add(stepOutput);

                log.info("步骤[{}/{}]完成: {}", i + 1, steps.size(), stepName);
            }

            // 更新执行日志
            execLog.setStatus("SUCCESS");
            execLog.setFinalOutput(lastOutput);
            execLog.setStepOutputs(JSON.writeValueAsString(stepOutputs));
            execLog.setDurationMs(System.currentTimeMillis() - startTime);
            logRepository.save(execLog);

            log.info("技能组合[{}]执行完成，耗时{}ms", combination.getName(), execLog.getDurationMs());
            return execLog;

        } catch (Exception e) {
            log.error("技能组合执行失败: {}", e.getMessage(), e);
            execLog.setStatus("FAILED");
            execLog.setErrorMessage(e.getMessage());
            execLog.setDurationMs(System.currentTimeMillis() - startTime);
            logRepository.save(execLog);
            return execLog;
        }
    }

    /**
     * 解析步骤定义
     */
    private List<Map<String, Object>> parseSteps(String stepsJson) {
        try {
            return JSON.readValue(stepsJson, new TypeReference<List<Map<String, Object>>>() {});
        } catch (Exception e) {
            log.error("解析步骤定义失败: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    /**
     * 构建步骤输入
     * 支持模板变量：{userInput}、{lastOutput}、{step_N_output}
     */
    private String buildStepInput(String template, String userInput, String lastOutput,
                                   Map<String, Object> context) {
        if (template == null || template.isEmpty()) {
            return lastOutput;
        }
        String result = template;
        result = result.replace("{userInput}", userInput != null ? userInput : "");
        result = result.replace("{lastOutput}", lastOutput != null ? lastOutput : "");
        for (Map.Entry<String, Object> entry : context.entrySet()) {
            result = result.replace("{" + entry.getKey() + "}",
                    entry.getValue() != null ? entry.getValue().toString() : "");
        }
        return result;
    }
}

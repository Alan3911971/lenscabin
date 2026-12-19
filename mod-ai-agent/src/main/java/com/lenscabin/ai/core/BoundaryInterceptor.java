package com.lenscabin.ai.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;

/**
 * 网关边界拦截器（第二层防护）
 * <p>
 * 在 Agent 插件内部硬编码校验之前执行，做全局通用校验：
 * 1. 全局禁止关键词拦截
 * 2. 小程序端请求拦截（小程序仅通知预览，不能发起业务变更）
 * 3. 用户权限校验
 * 4. 请求频率限制（预留）
 * </p>
 * <p>
 * 越界请求直接拦截，不进入审批流程，写入审计日志。
 * </p>
 */
@Component
public class BoundaryInterceptor {

    private static final Logger log = LoggerFactory.getLogger(BoundaryInterceptor.class);

    /**
     * 全局禁止关键词（所有 Agent 通用）
     * 包含这些关键词的请求直接拦截，因为 Agent 仅生成草稿，不能执行这些操作
     */
    private static final List<String> GLOBAL_FORBIDDEN_KEYWORDS = Arrays.asList(
            "drop table",
            "truncate table",
            "delete from",
            "update .* set",
            "修改密码",
            "重置密码",
            "直接退款",
            "直接打款",
            "直接转账",
            "直接上线",
            "直接发布",
            "直接上架",
            "直接扣库存",
            "修改库存",
            "删库",
            "rm -rf",
            "format c:"
    );

    /**
     * 小程序端禁止的 Agent 类型（小程序仅通知预览，不能发起业务变更）
     * 实际上所有业务变更类 Agent 都禁止从小程序发起
     */
    private static final List<String> MINIAPP_FORBIDDEN_AGENTS = Arrays.asList(
            "ORDER_ASSIST",
            "PRODUCT_IMPORT",
            "WAREHOUSE",
            "MARKETING",
            "TECH",
            "CUSTOMER_SERVICE"
    );

    /**
     * 拦截校验
     * @param request Agent 请求
     * @return 校验结果
     */
    public BoundaryCheckResult intercept(AgentRequest request) {
        if (request == null) {
            return BoundaryCheckResult.block("NULL_REQUEST", "请求为空");
        }

        String input = request.getUserInput();
        if (input == null || input.trim().isEmpty()) {
            return BoundaryCheckResult.block("EMPTY_INPUT", "输入内容为空");
        }

        String lowerInput = input.toLowerCase();

        // 1. 全局禁止关键词拦截
        for (String keyword : GLOBAL_FORBIDDEN_KEYWORDS) {
            if (lowerInput.matches(".*" + keyword + ".*")) {
                String reason = "请求包含被禁止的操作关键词: " + keyword
                        + "。Agent仅生成草稿，所有生效操作需PC后台人工审核。";
                log.warn("边界拦截[全局关键词] agentType={}, keyword={}, input={}",
                        request.getAgentType(), keyword, abbrev(input, 100));
                return BoundaryCheckResult.block("FORBIDDEN_KEYWORD", reason);
            }
        }

        // 2. 小程序端请求拦截（小程序仅通知预览，不能发起业务变更）
        if ("WECHAT_MINIAPP".equalsIgnoreCase(request.getSource())) {
            if (request.getAgentType() != null
                    && MINIAPP_FORBIDDEN_AGENTS.contains(request.getAgentType().toUpperCase())) {
                String reason = "微信小程序仅支持消息通知和草稿预览，业务变更请求请在PC后台提交。";
                log.warn("边界拦截[小程序] agentType={}, source={}", request.getAgentType(), request.getSource());
                return BoundaryCheckResult.block("MINIAPP_FORBIDDEN", reason);
            }
        }

        // 3. Agent 类型校验
        if (request.getAgentType() == null || request.getAgentType().trim().isEmpty()) {
            return BoundaryCheckResult.block("NO_AGENT_TYPE", "未指定Agent类型");
        }

        // 4. 门店ID校验（除系统级操作外，都需要门店上下文）
        if (request.getStoreId() == null) {
            return BoundaryCheckResult.block("NO_STORE", "缺少门店上下文，请重新登录");
        }

        // 5. 用户ID校验
        if (request.getUserId() == null) {
            return BoundaryCheckResult.block("NO_USER", "缺少用户信息，请重新登录");
        }

        return BoundaryCheckResult.pass();
    }

    private static String abbrev(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }
}

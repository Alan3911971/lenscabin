package com.lenscabin.ai.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Agent 插件接口 —— 所有 Agent 必须实现此接口
 * <p>
 * 插件能力封闭式固化，运行时不能动态新增/修改 Agent 能力。
 * Agent 只负责接收输入、AI 解析、生成草稿/方案；
 * 不直接读写正式业务库、不直接执行业务动作。
 * 真实数据变更、活动上线、发送操作，全部需要 PC 后台人工审核确认之后，由基座执行。
 * </p>
 */
public interface AgentPlugin {

    /**
     * Agent 唯一标识（如 CUSTOMER_SERVICE / MARKETING / DATA_REPORT / ORDER_ASSIST）
     */
    String getAgentType();

    /**
     * Agent 显示名称（如"业务客服Agent"）
     */
    String getAgentName();

    /**
     * Agent 描述
     */
    String getDescription();

    /**
     * Agent 图标（emoji 或图标标识）
     */
    default String getIcon() {
        return "🤖";
    }

    /**
     * Agent 分类（如"营销技能"、"客服技能"等）
     */
    default String getCategory() {
        return "通用";
    }

    /**
     * 允许的能力列表（硬编码，用于边界校验和前端展示）
     */
    List<String> getAllowedCapabilities();

    /**
     * 禁止的能力列表（硬编码，用于边界校验）
     */
    List<String> getForbiddenCapabilities();

    /**
     * 系统提示词（构建 AI 请求时使用）
     */
    String getSystemPrompt();

    /**
     * 处理用户请求
     * @param request 统一请求（含用户输入、上下文、门店信息）
     * @return 统一响应（含草稿内容/建议/错误信息）
     */
    AgentResponse handle(AgentRequest request);

    /**
     * 插件内部硬编码边界校验（第一层防护）
     * <p>
     * 在 handle() 之前自动调用，越界直接拦截不进入业务逻辑。
     * 每个 Agent 应覆盖此方法，添加更精细的硬编码校验。
     * </p>
     */
    default BoundaryCheckResult checkBoundary(AgentRequest request) {
        return BoundaryCheckResult.pass();
    }

    /**
     * 是否需要审核（默认需要）
     */
    default boolean requireReview() {
        return true;
    }

    /**
     * 审核角色（哪些角色可以审核此 Agent 的草稿）
     */
    default List<String> getReviewRoles() {
        List<String> roles = new ArrayList<>();
        roles.add("FACTORY_ADMIN");
        roles.add("MANAGER");
        return roles;
    }

    /**
     * 草稿表名（此 Agent 生成的草稿写入哪张表）
     */
    String getDraftTableName();
}

package com.lenscabin.saas.agentcore;

import java.util.Map;

/**
 * 数字员工 · 工具契约
 *
 * 设计要点：
 * 1. description 必须写清「什么时候用」，不是写「这是什么」——模型靠它选工具，
 *    工具一多就选不准。工具数量控制在 8 个以内，按 agent 动态装配。
 * 2. dangerous=true 的工具，引擎侧会在代码层拦截，绝不依赖提示词约束
 *    （提示词闸门一次注入就绕过）。
 * 3. execute 抛异常时引擎会把错误文本回灌给模型，让模型能改参数重试；
 *    但「不该重试」的失败（权限不足/参数非法）应抛 NonRetryable。
 */
public interface AgentTool {

    /** 工具名，模型输出里引用的标识符，英文小写下划线 */
    String name();

    /**
     * 给模型看的描述。必须包含：能拿到什么 + 什么时候该用 + 什么时候不该用。
     */
    String description();

    /**
     * 参数说明（给模型看的 JSON 示例，不是 JSON Schema）。
     * 例：{"startDate":"2026-10-01","endDate":"2026-10-31"}
     */
    String argsExample();

    /** true = 不可逆写操作，必须走人工确认闸门 */
    boolean dangerous();

    /**
     * 执行。只读工具直接返回结果字符串；危险工具在本方法内也只做「生成待确认卡片」，
     * 真正的写动作由确认后的独立接口执行（见 AgentPendingAction）。
     */
    String execute(Map<String, Object> args, AgentToolContext ctx) throws Exception;

    /** 危险工具的人类可读确认文案；非危险工具返回 null 即可 */
    default String confirmText(Map<String, Object> args) {
        return null;
    }

    /**
     * 带上下文的确认文案。
     *
     * 触达类工具必须知道「这条通道现在能发给多少人」才能写出让人敢点的确认单
     * （好友池有多少人、有没有在线微信号、公众号配了没有），
     * 所以给一个能拿到 storeId / JdbcTemplate 的重载。
     * 默认实现回落到单参版本，老工具不用改。
     */
    default String confirmText(Map<String, Object> args, AgentToolContext ctx) {
        return confirmText(args);
    }

    /** 不可重试的失败：权限不足、参数非法、外部通道不可用。引擎不回灌重试，直接终止该分支 */
    class NonRetryable extends RuntimeException {
        public NonRetryable(String msg) {
            super(msg);
        }
    }
}

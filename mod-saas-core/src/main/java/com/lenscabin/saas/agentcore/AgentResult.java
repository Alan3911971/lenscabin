package com.lenscabin.saas.agentcore;

import java.util.List;
import java.util.Map;

/**
 * 一次 agent 运行的产出。
 *
 * 调用方（Controller）只认这个对象，不直接摸引擎内部状态，
 * 便于后面把引擎替换成别的实现而不动上层。
 */
public class AgentResult {

    public enum Status {
        /** 正常收敛，有最终答案 */
        SUCCESS,
        /** 被预算/超时/轮数熔断，answer 可能是半成品（页面要明确提示，不许伪装成功） */
        BUDGET_EXCEEDED,
        /** 出错：额度不足 / 模型不可用 / 工具不可用 */
        ERROR
    }

    public Status status = Status.SUCCESS;
    public String answer;
    public String errorMsg;
    public final AgentTrace trace = new AgentTrace();
    public List<AgentToolContext.PendingAction> pending;
    public Long taskId;

    /**
     * 本次有没有真的走到交付动作（产出单据 / 派出子任务）。
     *
     * 由引擎按「工具有没有被调用」赋值，绝不由答案文本推断 ——
     * 模型在被禁掉写动作之后照样会写「草稿已生成」，读文本判断等于把生成器的话当观测。
     */
    public boolean delivered = false;
    /** 本岗位的交付动作名；只读岗位为 null */
    public String deliveryTool;
    /**
     * 总管家派出去的子任务清单（工具调用层拼好后交给上层落库展示）。
     * 每条是「子任务 ID / 岗位 / 状态 / token / 耗时 / 是否产出单据」，全部取自任务表。
     */
    public List<Map<String, Object>> children;

    public boolean ok() {
        return status == Status.SUCCESS;
    }

    /** 是否有待人工确认的高危动作 */
    public boolean hasPending() {
        return pending != null && !pending.isEmpty();
    }

    public static AgentResult error(String msg) {
        AgentResult r = new AgentResult();
        r.status = Status.ERROR;
        r.errorMsg = msg;
        r.trace.stopReason = "ERROR";
        return r;
    }
}

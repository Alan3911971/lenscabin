package com.lenscabin.admin.service.agentcore;

import java.util.List;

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

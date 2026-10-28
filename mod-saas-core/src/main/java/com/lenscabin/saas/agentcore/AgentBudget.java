package com.lenscabin.admin.service.agentcore;

/**
 * 三重熔断：轮数 / 墙钟超时 / token 预算。
 *
 * 为什么三个都要：
 * - 只看轮数：模型可能在一轮里疯狂输出，token 照烧。
 * - 只看超时：慢通道（MiniMax 排队 15s+）下 8 轮可能耗时 2 分钟，体验已崩。
 * - 只看 token：死循环若每轮 token 很少（反复调用同一只失败工具），永远不触发。
 * 三者任一越界立刻抛 BudgetExceeded，由引擎收敛成明确失败（不静默）。
 */
public class AgentBudget {

    public static final int DEFAULT_MAX_TURNS = 8;
    public static final long DEFAULT_TIMEOUT_MS = 120_000L;
    public static final long DEFAULT_MAX_TOKENS = 30_000L;

    private final int maxTurns;
    private final long timeoutMs;
    private final long maxTokens;

    private long usedTokens;
    private final long startedAt;
    private int turns;

    public AgentBudget() {
        this(DEFAULT_MAX_TURNS, DEFAULT_TIMEOUT_MS, DEFAULT_MAX_TOKENS);
    }

    public AgentBudget(int maxTurns, long timeoutMs, long maxTokens) {
        this.maxTurns = maxTurns;
        this.timeoutMs = timeoutMs;
        this.maxTokens = maxTokens;
        this.startedAt = System.currentTimeMillis();
    }

    public void charge(long tokens) {
        usedTokens += Math.max(0, tokens);
        if (usedTokens > maxTokens) {
            throw new Exceeded("token 预算耗尽（已用 " + usedTokens + " > " + maxTokens + "）");
        }
        checkClock();
    }

    public void nextTurn() {
        turns++;
        if (turns > maxTurns) {
            throw new Exceeded("轮数上限（" + maxTurns + " 轮）已到，未在限定步数内收敛");
        }
        checkClock();
    }

    private void checkClock() {
        long elapsed = System.currentTimeMillis() - startedAt;
        if (elapsed > timeoutMs) {
            throw new Exceeded("墙钟超时（" + elapsed + "ms > " + timeoutMs + "ms）");
        }
    }

    public long usedTokens() {
        return usedTokens;
    }

    public int turns() {
        return turns;
    }

    public int maxTurns() {
        return maxTurns;
    }

    public long elapsedMs() {
        return System.currentTimeMillis() - startedAt;
    }

    /** 剩余预算是否还够再跑一轮（用于引擎判断是否提前收尾） */
    public boolean exhausted() {
        return usedTokens >= maxTokens || (System.currentTimeMillis() - startedAt) >= timeoutMs;
    }

    public static class Exceeded extends RuntimeException {
        public Exceeded(String msg) {
            super(msg);
        }
    }
}

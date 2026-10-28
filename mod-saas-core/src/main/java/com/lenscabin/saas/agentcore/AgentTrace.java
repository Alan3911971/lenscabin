package com.lenscabin.admin.service.agentcore;

import java.util.ArrayList;
import java.util.List;

/**
 * 运行轨迹。没有 trace 的 agent 是不可运维的 ——
 * 出问题时唯一的排查依据就是「它第几轮调了什么、传了什么参数、看到了什么结果」。
 */
public class AgentTrace {

    public static class Step {
        public int turn;
        public String thought;      // 模型原文（截断）
        public String tool;
        public String args;
        public String observation;  // 工具返回（截断）
        public boolean blocked;     // 是否被闸门拦截
        public long tokens;
        public long costMs;

        public Step(int turn) {
            this.turn = turn;
        }
    }

    public final List<Step> steps = new ArrayList<>();
    public String finalAnswer;
    public String stopReason;   // FINAL / MAX_TURNS / TIMEOUT / BUDGET / ERROR
    public long totalTokens;
    public long elapsedMs;

    public Step newStep(int turn) {
        Step s = new Step(turn);
        steps.add(s);
        return s;
    }

    /** 转成可落库/可读的紧凑文本 */
    public String toCompactText() {
        StringBuilder sb = new StringBuilder();
        for (Step s : steps) {
            sb.append("#").append(s.turn).append(' ');
            if (s.tool == null) {
                sb.append("[无工具调用] ");
            } else {
                sb.append(s.tool).append('(').append(abbr(s.args, 200)).append(") ");
                if (s.blocked) sb.append("[闸门拦截] ");
            }
            sb.append("tok=").append(s.tokens).append(" ").append(s.costMs).append("ms");
            if (s.observation != null) {
                sb.append("\n    -> ").append(abbr(s.observation, 300));
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    private static String abbr(String s, int max) {
        if (s == null) return "";
        String one = s.replace("\n", " ");
        return one.length() <= max ? one : one.substring(0, max) + "…";
    }
}

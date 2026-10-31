package com.lenscabin.ai.agent.marketing;

import java.util.regex.Pattern;

/**
 * 流水线产物「到底有没有真产出」的判定器。
 *
 * <p><b>为什么必须有这个类</b>：放行台此前用 {@code step3_output.trim().isEmpty()} 判产物缺失，
 * 于是把「还没跑到第 3 步的任务」（current_step=1、step3_status=PENDING）也报成
 * 「正文为空，请回流水线重跑第 3 步」。那两条根本没跑到那一步，让人去重跑一个还没轮到的步骤，
 * 是把「未到达」伪装成「不合格」—— 与 2026-10-31 的坑 #152（拿能力缺失当扣分）同源。
 *
 * <p><b>阈值有实测依据，不是拍脑袋</b>：2026-10-31 生产全量样本（9 条有正文的流水线）的
 * 有效字符数分布：
 * <pre>
 *   id=10 489   id=15 439   id=8 420   id=19 432   id=11 331   id=22 280
 *   id=18 114（可用正文，偏短）   id=12 2（残渣：**选题1）
 * </pre>
 * 可用与残渣之间是 114 → 2 的断崖，取 80 为 OK 线留约 30% 余量；20 以下单独判 STUB，
 * 因为那是「上一步的产物漏写进正文列」的形态，与「生成了一段但太短」的处置不同。
 *
 * <p>纯函数、无 IO、无 Spring 依赖 —— 判定必须能单测，否则上线后没人敢改。
 */
public final class PipelineCompleteness {

    private PipelineCompleteness() {}

    public enum Verdict {
        /** 还没跑到这一步，既不是合格也不是残缺 —— 不计入任何统计 */
        NOT_REACHED,
        /** 空 */
        EMPTY,
        /** 残渣：写了点东西但基本是别步的残留或占位符 */
        STUB,
        /** 生成了但明显偏短 */
        SHORT,
        /** 达到可放行的最低内容量 */
        OK
    }

    /** 可放行的最低有效字符数（依据见类注释的实测分布） */
    public static final int MIN_OK_CHARS = 80;

    /** 低于此数判残渣（依据见类注释） */
    public static final int STUB_CHARS = 20;

    /** markdown 装饰符与空白：统计「内容量」时要先剔掉，否则符号也算字数会把残渣判成正常。
     *  {@code \u3000} 全角空格也必须显式写进来 —— Java 正则的 {@code \s} 不认它，
     *  而中文排版里到处是全角空格，漏掉会把「一行空格」当成有内容。 */
    private static final Pattern DECORATION =
            Pattern.compile("[\\s　#*`>+\\-—_~\\[\\]()（）【】《》|｜“”‘’、，。！？：；,.:;!?\"']");

    /**
     * 判定第 3 步（正文创作）的产物状态。
     *
     * @param currentStep 流水线当前步骤游标，可能为 null
     * @param step3Status 第 3 步状态（PENDING / REVIEW / APPROVED / AUTO_APPROVED / EDITED / FAILED）
     * @param body        step3_output 原文
     */
    public static Verdict judge(Integer currentStep, String step3Status, String body) {
        int cur = currentStep == null ? 0 : currentStep;
        String st = step3Status == null ? "" : step3Status.trim().toUpperCase();

        // 「未到达」的唯一判据：游标还没走到第 3 步，且第 3 步确实没有任何处理痕迹。
        // 只要 step3_status 已经不是 PENDING（哪怕 FAILED），就说明它已被处理过，属残缺而非未到达。
        if (cur < 3 && (st.isEmpty() || "PENDING".equals(st))) {
            return Verdict.NOT_REACHED;
        }

        int n = effectiveChars(body);
        if (n <= 0) return Verdict.EMPTY;
        if (n < STUB_CHARS) return Verdict.STUB;
        if (n < MIN_OK_CHARS) return Verdict.SHORT;
        return Verdict.OK;
    }

    /** 有正文可评吗 —— 只有 OK 进放行队列，其余要么待修要么不算数 */
    public static boolean usable(Verdict v) {
        return v == Verdict.OK;
    }

    /** 属产物残缺吗（EMPTY / STUB / SHORT）—— 这类要进待修清单并考虑自动修复 */
    public static boolean broken(Verdict v) {
        return v == Verdict.EMPTY || v == Verdict.STUB || v == Verdict.SHORT;
    }

    /** 有效字符数：剔除空白与 markdown 装饰符后剩下的字符数 */
    public static int effectiveChars(String body) {
        if (body == null) return 0;
        return DECORATION.matcher(body).replaceAll("").length();
    }

    /** 给待修清单看的人话说明 */
    public static String describe(Verdict v) {
        switch (v == null ? Verdict.EMPTY : v) {
            case EMPTY: return "正文（step3）为空";
            case STUB:  return "正文（step3）只有残渣，疑似上一步产物写错列";
            case SHORT: return "正文（step3）过短，不足 " + MIN_OK_CHARS + " 有效字符";
            case NOT_REACHED: return "尚未执行到第 3 步";
            default: return "正文正常";
        }
    }
}

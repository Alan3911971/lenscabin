package com.lenscabin.saas.service;

/**
 * P1.2-S-a：试戴上游错误分类器（纯静态、无状态、无副作用）。
 *
 * <p>用途：把上游失败统一归类，区分“可降级错误”与“禁止跨块降级的欠费错误”。
 * 当前阶段（S-a）仅提供规则与单测，<b>不被生产调用路径接线</b>，不改变任何重试 / 换号 / 切换行为；
 * 待 D3/D4 决策定稿后由 S-b/S-c 逐步接入（先只观测日志，再接最小降级）。</p>
 *
 * <p>口径（用户硬约束 D5）：欠费 / 余额不足禁止跨供应商、跨钱包降级，不替付，只提示充值；
 * 可降级白名单仅限 超时 / 5xx / 429 / 404 / 401。</p>
 */
public final class TryonErrorClassifier {

    private TryonErrorClassifier() {
    }

    /** 错误类别；degradable 语义见 {@link #isDegradable(Kind)}。 */
    public enum Kind {
        /** 请求超时（连接 / 读取超时），可降级。 */
        TIMEOUT,
        /** 上游 5xx 服务端错误，可降级。 */
        UPSTREAM_5XX,
        /** 429 限流，可降级；注意：限流不等于欠费。 */
        RATE_LIMIT_429,
        /** 404 资源 / 任务不存在，可降级。 */
        NOT_FOUND_404,
        /** 401 未授权 / 密钥失效，可降级（密钥层面问题，非欠费）。 */
        AUTH_401,
        /** 欠费 / 余额不足 / 额度不足：<b>禁止跨块降级、禁止替付</b>，只提示充值。 */
        QUOTA_EXHAUSTED,
        /** 其他未归类错误：默认不降级，保守返回失败。 */
        OTHER
    }

    /**
     * 归类规则优先级：超时异常 → 欠费文案（阻断优先）→ HTTP 状态码 → 其他。
     *
     * @param httpStatus HTTP 状态码；无响应（网络异常）时传 null
     * @param ex         捕获到的异常；无异常传 null
     * @param message    上游错误文案；可为 null
     */
    public static Kind classify(Integer httpStatus, Throwable ex, String message) {
        if (isTimeout(ex, message)) {
            return Kind.TIMEOUT;
        }
        if (isQuotaExhaustedText(message)) {
            return Kind.QUOTA_EXHAUSTED;
        }
        if (httpStatus != null) {
            if (httpStatus == 429) {
                return Kind.RATE_LIMIT_429;
            }
            if (httpStatus == 404) {
                return Kind.NOT_FOUND_404;
            }
            if (httpStatus == 401) {
                return Kind.AUTH_401;
            }
            if (httpStatus >= 500 && httpStatus <= 599) {
                return Kind.UPSTREAM_5XX;
            }
        }
        return Kind.OTHER;
    }

    /**
     * 是否属于“允许降级”白名单。QUOTA_EXHAUSTED 与 OTHER 恒为 false（D5：欠费不跨块、不替付）。
     */
    public static boolean isDegradable(Kind kind) {
        if (kind == null) {
            return false;
        }
        return switch (kind) {
            case TIMEOUT, UPSTREAM_5XX, RATE_LIMIT_429, NOT_FOUND_404, AUTH_401 -> true;
            case QUOTA_EXHAUSTED, OTHER -> false;
        };
    }

    private static boolean isTimeout(Throwable ex, String message) {
        if (ex instanceof java.net.SocketTimeoutException
                || ex instanceof java.net.http.HttpTimeoutException) {
            return true;
        }
        String text = ex != null && ex.getMessage() != null ? ex.getMessage() : message;
        if (text == null) {
            return false;
        }
        String lower = text.toLowerCase();
        return lower.contains("timeout") || lower.contains("timed out");
    }

    /**
     * 欠费 / 额度不足文案识别；刻意不含 "429"、"rate limit"，避免把限流误判为欠费。
     * 包可见：阶段 1 起供 {@code HuoshanTryonService} 生产欠费判定统一复用（限流不触发换号）。
     */
    static boolean isQuotaExhaustedText(String message) {
        if (message == null) {
            return false;
        }
        String lower = message.toLowerCase();
        return lower.contains("余额不足")
                || lower.contains("账户余额不足")
                || lower.contains("额度不足")
                || lower.contains("insufficient balance")
                || lower.contains("insufficient_quota")
                || lower.contains("quota exceeded")
                || lower.contains("no enough balance")
                // 智云网关欠费报文（2026-11-05 实测，纯文本 401）：
                // "Request denied by Key Auth check. Consumer account is in arrears"
                || lower.contains("in arrears");
    }
}

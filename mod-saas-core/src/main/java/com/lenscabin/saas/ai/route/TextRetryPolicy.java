package com.lenscabin.saas.ai.route;

import com.lenscabin.saas.service.TryonErrorClassifier;

/**
 * 文本模型调用的分类重试策略。
 *
 * <p>── 为什么不能一律重试（2026-11-04 从生产包取回，此前 git 丢失）──────────────
 * 老的 {@code callOmniRouteApi} 是「失败就退避重试 5 次」，这在两类错误上是有害的：
 * <ul>
 *   <li><b>欠费 / 额度不足</b>：重试只会把错误拖成 15 秒超时，真正该做的是立刻把
 *       「余额不足」透传给用户去充值；</li>
 *   <li><b>401 凭证失效 / 404 资源不存在</b>：重试 5 次结果完全一样，纯浪费窗口。</li>
 * </ul>
 * 所以按 {@link TryonErrorClassifier.Kind} 分类：只有 429 限流、5xx、超时这三类
 * 值得有限退避重试（1s、2s，上限 {@value #DEFAULT_MAX_RETRIES} 次），其余一律快速失败。
 *
 * <p>开关是 {@code ai.omniroute.retry.classified.enabled}，默认 <b>false</b>
 * （保持老的 5 次指数退避行为）。改动重试策略属于影响面较大的变更，必须先灰度观测。
 * 这与「未知错误保守不重试」是同一条原则：没想清楚就不要自动放大流量。
 */
public final class TextRetryPolicy {

    /** 默认最多重试 2 次（即最多 3 次调用）。 */
    public static final int DEFAULT_MAX_RETRIES = 2;

    private static final long FIRST_BACKOFF_MS = 1000L;
    private static final long SECOND_BACKOFF_MS = 2000L;

    private TextRetryPolicy() {
    }

    public static RetryDecision decide(TryonErrorClassifier.Kind kind, int attempt) {
        return decide(kind, attempt, DEFAULT_MAX_RETRIES);
    }

    /**
     * @param kind       错误归类；null 视为未知，保守不重试
     * @param attempt    第几次重试（从 1 开始）
     * @param maxRetries 重试上限，负数按 0 处理
     */
    public static RetryDecision decide(TryonErrorClassifier.Kind kind, int attempt, int maxRetries) {
        if (attempt <= 0) {
            return abort("尝试序号非法，保守不重试");
        }
        if (kind == null) {
            return abort("错误类别缺失，保守不重试");
        }
        int cap = Math.max(0, maxRetries);
        switch (kind) {
            case AUTH_401:
                return abort("鉴权失败(401/403)：凭证失效，不盲目重试");
            case NOT_FOUND_404:
                return abort("资源不存在(404)：重试无意义，直接失败");
            case QUOTA_EXHAUSTED:
                return abort("欠费/额度不足：阻断优先，不重试掩盖，引导充值");
            case OTHER:
                return abort("未识别错误：保守不重试，先观测样本再决定是否放开");
            case RATE_LIMIT_429:
            case UPSTREAM_5XX:
            case TIMEOUT:
                if (attempt > cap) {
                    return abort("重试额度耗尽(上限" + cap + "次)，放弃并向上抛出");
                }
                long wait = (attempt == 1) ? FIRST_BACKOFF_MS : SECOND_BACKOFF_MS;
                return new RetryDecision(true, wait,
                        label(kind) + "：有限退避重试（第" + attempt + "次重试，等待" + wait + "ms）");
            default:
                return abort("未覆盖类别，保守不重试");
        }
    }

    private static RetryDecision abort(String reason) {
        return new RetryDecision(false, 0L, reason);
    }

    private static String label(TryonErrorClassifier.Kind kind) {
        return switch (kind) {
            case RATE_LIMIT_429 -> "限流429";
            case UPSTREAM_5XX -> "服务端5xx";
            case TIMEOUT -> "请求超时";
            default -> kind.name();
        };
    }

    /**
     * @param retry     是否继续重试
     * @param backoffMs 本次重试前等待毫秒数；不重试时为 0
     * @param reason    人类可读原因，直接进日志
     */
    public record RetryDecision(boolean retry, long backoffMs, String reason) {
    }
}

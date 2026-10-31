package com.lenscabin.merchant.service;

import com.lenscabin.ai.agent.marketing.ContentPipelineService;
import com.lenscabin.ai.agent.marketing.PipelineCompleteness;
import com.lenscabin.common.entity.ContentPipeline;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 流水线产物自动修复（目前只补第 3 步正文）。
 *
 * <p><b>它不是一个 Agent</b>：没有让 LLM 决定要不要修、修几次，全部是确定规则 ——
 * 判定::{@link PipelineCompleteness}，决策::{@link #plan}，执行::单次 {@code healStep3}。
 * 上 LLM 只会把「花钱」和「不确定」一起请进来，这里不需要。
 *
 * <p><b>为什么不用一张表记重试次数</b>：生产 profile 是 {@code ddl-auto: validate}，新建表会让服务起不来，
 * 而一次表变更要单独走发布窗口。现有列里 {@code last_error} 本就是「最近一次失败/修复原因」的语义，
 * 把修复记录写成 {@code [AH#n yyyy-MM-dd HH:mm] ...} 前缀复用它 —— 重启不丢计数（内存 Map 会丢，
 * 见 2026-10 的 journald volatile 教训）。代价：别的原因触发 {@code clearError()} 会把它覆盖掉，
 * 于是计数归零重新允许 2 次。可接受，因为上限是每个任务 2 次，最坏情况是重试一轮，不是无界循环。
 *
 * <p><b>有界自主（不得突破）</b>：
 * <ul>
 *   <li>每个任务累计最多 {@value #MAX_ATTEMPTS} 次，跑满即转人工，不再自动触发；</li>
 *   <li>两次之间冷却 {@value #COOLDOWN_MINUTES} 分钟；</li>
 *   <li>同一流水线并发只跑一个（{@code inFlight}），重复请求自动丢弃；</li>
 *   <li>线程池单线程串行，一次新品无论如何不会同时烧多路 LLM。</li>
 * </ul>
 * 修完的产物状态是 REVIEW 而不是自动放行 —— 机器补的东西还要人看一眼才发出去。
 */
@Service
public class PipelineAutoHealService {

    private static final Logger log = LoggerFactory.getLogger(PipelineAutoHealService.class);

    /** 单个任务的累计自动修复上限；跑满即不再自动触发 */
    public static final int MAX_ATTEMPTS = 2;

    /** 同一任务两次修复之间的冷却分钟数 */
    public static final int COOLDOWN_MINUTES = 10;

    /**
     * 修复记录：[AH#次数 时间] 正文。
     *
     * <p>时间戳那段是**可选**捕获：写残了（比如描述文案里混进 ']'、或被人手改过）也要能把次数算出来。
     * 次数算漏的后果比算重的后果严重得多 —— 算重最多是少补一次，算漏等于把熔断上限绕过去了。
     * 而 cooling 只是「别密集重试」的软保护，真正兜底的是 {@value #MAX_ATTEMPTS} 次硬上限。
     */
    private static final Pattern NOTE = Pattern.compile("\\[AH#(\\d+)(?:\\s+([^\\]]*))?\\]");

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final JdbcTemplate jdbc;
    private final ObjectProvider<ContentPipelineService> pipelineService;

    /** 单线程串行：补正文要调 LLM，并发只会把 OmniRoute 打到限流（504） */
    private final ExecutorService pool = Executors.newSingleThreadExecutor(new ThreadFactory() {
        private final AtomicInteger seq = new AtomicInteger();
        @Override public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "pipeline-autoheal-" + seq.incrementAndGet());
            t.setDaemon(true);
            return t;
        }
    });

    /** 正在修的任务，防重复下单 */
    private final Set<Long> inFlight = ConcurrentHashMap.newKeySet();

    public PipelineAutoHealService(JdbcTemplate jdbc, ObjectProvider<ContentPipelineService> pipelineService) {
        this.jdbc = jdbc;
        this.pipelineService = pipelineService;
    }

    /** 决策结果 */
    public static final class Plan {
        public final boolean go;
        public final int attemptNo;
        public final String reason;
        Plan(boolean go, int attemptNo, String reason) {
            this.go = go;
            this.attemptNo = attemptNo;
            this.reason = reason;
        }
        public static Plan yes(int n) { return new Plan(true, n, null); }
        public static Plan no(int n, String reason) { return new Plan(false, n, reason); }
    }

    /**
     * 这一步该不该自动修。纯函数，可单测。
     *
     * @param lastError 该流水线现在的 last_error（内含历史修复记录）
     * @param now       当前时间（注入，便于测试）
     */
    public static Plan plan(String lastError, LocalDateTime now) {
        int n = 0;
        LocalDateTime last = null;
        if (lastError != null) {
            Matcher m = NOTE.matcher(lastError);
            while (m.find()) {
                n = Integer.parseInt(m.group(1));
                LocalDateTime t = parse(m.group(2));
                if (t != null) last = t;
            }
        }
        if (n >= MAX_ATTEMPTS) {
            return Plan.no(n, "已自动修复 " + n + " 次仍不可用（上限 " + MAX_ATTEMPTS + " 次），转人工处理");
        }
        if (n > 0 && last != null) {
            long minutes = Duration.between(last, now).toMinutes();
            if (minutes < COOLDOWN_MINUTES) {
                return Plan.no(n, "上次修复在 " + minutes + " 分钟前，冷却 " + COOLDOWN_MINUTES + " 分钟内不重复触发");
            }
        }
        return Plan.yes(n + 1);
    }

    /** 已经自动修过几次（给页面展示） */
    public static int attemptsOf(String lastError) {
        int n = 0;
        if (lastError == null) return 0;
        Matcher m = NOTE.matcher(lastError);
        while (m.find()) n = Integer.parseInt(m.group(1));
        return n;
    }

    /**
     * 触发一次自动补全（异步，立即返回）。
     *
     * @param force true 表示人点了「立即修复」：跳过冷却，但次数上限照旧不松
     * @return 是否真的排上了队；false 时 reason 说明原因
     */
    public Plan heal(Long pipelineId, String taskId, Long storeId, boolean force, LocalDateTime now) {
        if (storeId == null) return Plan.no(0, "取不到当前门店，拒绝触发补全");
        if (taskId == null || taskId.isEmpty()) return Plan.no(0, "缺少任务号，无法补全");

        Map<String, Object> row;
        try {
            row = jdbc.queryForMap("SELECT current_step, step3_status, step3_output, last_error, store_id"
                    + " FROM lc_ai_content_pipeline WHERE id = ?", pipelineId);
        } catch (Exception e) {
            return Plan.no(0, "读不到流水线 #" + pipelineId);
        }

        // ① 越权保护：只能补自己门店的东西。放行台把自己暴露成一个 HTTP 接口，
        //    pipelineId 是纯自增数字，不校验门店等于把「替别人调大模型」的门开着。
        Long owner = row.get("store_id") == null ? null : ((Number) row.get("store_id")).longValue();
        if (owner == null || !owner.equals(storeId)) {
            return Plan.no(0, "流水线 #" + pipelineId + " 不属于当前门店，拒绝补全");
        }

        String lastError = row.get("last_error") == null ? null : row.get("last_error").toString();
        Plan p = force ? forcedPlan(lastError) : plan(lastError, now);
        if (!p.go) return p;

        // ② 已经能用的别再补：这条走在扫描路径里几乎不会命中（进到这里说明判过残缺），
        //    但人工点「立即修复」时不看这个 —— 那会白白再调一次大模型。
        PipelineCompleteness.Verdict v = PipelineCompleteness.judge(
                row.get("current_step") == null ? null : ((Number) row.get("current_step")).intValue(),
                row.get("step3_status") == null ? null : row.get("step3_status").toString(),
                row.get("step3_output") == null ? null : row.get("step3_output").toString());
        if (PipelineCompleteness.usable(v)) {
            return Plan.no(p.attemptNo, "正文已达可用标准，无需补全");
        }

        if (!inFlight.add(pipelineId)) {
            return Plan.no(p.attemptNo, "该任务正在修复中，请勿重复触发");
        }
        int attemptNo = p.attemptNo;
        pool.submit(() -> {
            try {
                ContentPipelineService svc = pipelineService.getIfAvailable();
                if (svc == null) {
                    writeNote(pipelineId, note(attemptNo, "补全失败：流水线服务未装配"));
                    return;
                }
                ContentPipeline cp = svc.healStep3(taskId);
                int chars = PipelineCompleteness.effectiveChars(cp.getStep3Output());
                writeNote(pipelineId, note(attemptNo, "第" + attemptNo + "次补全成功，正文有效字符 " + chars + "，需人工复核后再放行"));
                log.info("[autoheal] 流水线#{} 第{}次补全成功，有效字符 {}", pipelineId, attemptNo, chars);
            } catch (Exception e) {
                String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                writeNote(pipelineId, note(attemptNo, "第" + attemptNo + "次补全失败：" + clip(msg, 220)));
                log.warn("[autoheal] 流水线#{} 第{}次补全失败: {}", pipelineId, attemptNo, clip(msg, 200));
            } finally {
                inFlight.remove(pipelineId);
            }
        });
        return p;
    }

    /**
     * 人工点「立即修复」：只跳过冷却，次数上限不放松（防止变成无限重试）。
     */
    public static Plan forcedPlan(String lastError) {
        int n = attemptsOf(lastError);
        if (n >= MAX_ATTEMPTS) {
            return Plan.no(n, "已修复 " + n + " 次仍不可用（上限 " + MAX_ATTEMPTS + " 次），自动修复已封顶，请人工处理");
        }
        return Plan.yes(n + 1);
    }

    private static String note(int attemptNo, String text) {
        return "[AH#" + attemptNo + " " + LocalDateTime.now().format(TS) + "] " + text;
    }

    private void writeNote(Long pipelineId, String text) {
        try {
            jdbc.update("UPDATE lc_ai_content_pipeline SET last_error = ?, updated_at = NOW() WHERE id = ?",
                    clip(text, 490), pipelineId);
        } catch (Exception e) {
            log.error("[autoheal] 写回流水线#{} 的修复记录失败: {}", pipelineId, e.getMessage());
        }
    }

    private static LocalDateTime parse(String s) {
        try {
            return LocalDateTime.parse(s.trim(), TS);
        } catch (Exception e) {
            return null;
        }
    }

    private static String clip(String s, int n) {
        if (s == null) return "";
        String t = s.replaceAll("\\s+", " ").trim();
        return t.length() <= n ? t : t.substring(0, n) + "…";
    }
}

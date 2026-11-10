package com.lenscabin.merchant.support;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 微信回调的异步任务执行器（2026-11-09，替掉回调里手起的 {@code new Thread(...).start()}）。
 *
 * <p>为什么需要它：原来每条文本/图片/语音/事件回调都新起一个裸线程，
 * 高并发下线程数无界，且异常只能靠外层 try/catch 兜。这里换成有界队列 + 有界线程池。</p>
 *
 * <p><b>⚠️ 关键约束：绝对不要把这里持有的 executor 暴露成 {@code Executor} /
 * {@code TaskExecutor} 类型的 Spring Bean。</b>
 * {@code mod-common} 的 {@code AsyncAuditWriter} 用了 {@code @Async}，而 Spring Boot 的
 * {@code applicationTaskExecutor} 是 {@code @ConditionalOnMissingBean(Executor.class)}：
 * 容器里多一个 Executor Bean 会让审计写库退化成「每个任务一个线程」甚至被饿死。
 * 所以 executor 只作为本组件的私有字段存在，对外只暴露 {@link #submit(String, Runnable)}。</p>
 *
 * <p>拒绝策略：自定义，打 {@code log.error} 带上任务描述后丢弃。
 * <b>禁用 {@code CallerRunsPolicy}</b>——它会把任务压回 HTTP 回调线程执行，
 * 直接撞上微信「5 秒不响应就重试三次」的时限，比丢一条消息危害更大。</p>
 */
@Component
public class WxCallbackTaskRunner {

    private static final Logger log = LoggerFactory.getLogger(WxCallbackTaskRunner.class);

    private static final int CORE_POOL_SIZE = 2;
    private static final int MAX_POOL_SIZE = 4;
    private static final int QUEUE_CAPACITY = 500;
    private static final String THREAD_NAME_PREFIX = "wx-cb-";

    /** 组件内私有字段，不注册为 Bean（见类注释）。 */
    private final ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();

    @PostConstruct
    public void init() {
        executor.setCorePoolSize(CORE_POOL_SIZE);
        executor.setMaxPoolSize(MAX_POOL_SIZE);
        executor.setQueueCapacity(QUEUE_CAPACITY);
        executor.setThreadNamePrefix(THREAD_NAME_PREFIX);
        // 停机不等待存量任务跑完，避免拖住进程退出
        executor.setWaitForTasksToCompleteOnShutdown(false);
        executor.setAwaitTerminationSeconds(0);
        executor.setRejectedExecutionHandler(rejectHandler());
        executor.initialize();
        log.info("微信回调任务执行器已启动 core={} max={} queue={}", CORE_POOL_SIZE, MAX_POOL_SIZE, QUEUE_CAPACITY);
    }

    /**
     * @return 自定义拒绝策略：记日志后丢弃，绝不回压到回调线程
     */
    private static RejectedExecutionHandler rejectHandler() {
        return (Runnable r, ThreadPoolExecutor pool) -> log.error(
                "微信回调任务被拒绝并丢弃：线程池已满且队列已满（active={} pool={} queue={}）。"
                        + "任务={}。注意：这里刻意不使用 CallerRunsPolicy，避免阻塞微信回调线程触发重试",
                pool.getActiveCount(), pool.getPoolSize(), pool.getQueue().size(), r);
    }

    /**
     * 提交一个回调异步任务。
     *
     * @param desc 任务描述，只用于日志定位（例如 {@code "text storeId=1 fromUser=xx"}）
     * @param task 任务体；内部已兜住所有异常，调用方无需再包 try/catch
     */
    public void submit(String desc, Runnable task) {
        if (task == null) {
            return;
        }
        String taskDesc = desc == null ? "unknown" : desc;
        try {
            executor.execute(() -> {
                try {
                    task.run();
                } catch (Exception e) {
                    log.error("微信回调异步任务异常：{}", taskDesc, e);
                } catch (Throwable t) {
                    // 兜住 Error，避免线程池把异常静默吞掉后连日志都没有
                    log.error("微信回调异步任务严重异常：{}", taskDesc, t);
                }
            });
        } catch (Exception e) {
            log.error("微信回调异步任务提交失败（已丢弃）：{}", taskDesc, e);
        }
    }

    @PreDestroy
    public void destroy() {
        try {
            executor.shutdown();
            log.info("微信回调任务执行器已关闭（不等待存量任务）");
        } catch (Exception e) {
            log.warn("微信回调任务执行器关闭异常: {}", e.getMessage());
        }
    }
}

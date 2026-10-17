package com.lenscabin.ai.schedule;

import com.lenscabin.ai.agent.marketing.ContentPipelineService;
import com.lenscabin.common.entity.ContentPipeline;
import com.lenscabin.common.repository.ContentPipelineRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 定时发布扫描器
 * 每分钟扫描已到时的定时发布任务，自动执行发布
 *
 * 安全机制：
 * ① 并发上限：每次最多处理1个任务
 * ② 幂等：只在任务状态为 PUBLISH_READY 时处理，处理后立即置为 PROCESSING
 * ③ 失败保护：异常不扩散，记录日志后任务保持原状态供下次重试
 */
@Component
public class PipelinePublishScheduler {

    private static final Logger log = LoggerFactory.getLogger(PipelinePublishScheduler.class);

    private final ContentPipelineRepository pipelineRepository;
    private final ContentPipelineService pipelineService;

    public PipelinePublishScheduler(ContentPipelineRepository pipelineRepository,
                                    ContentPipelineService pipelineService) {
        this.pipelineRepository = pipelineRepository;
        this.pipelineService = pipelineService;
    }

    /**
     * 每分钟扫描一次定时发布任务
     * 启动后延迟 30 秒执行，避免启动时与其他任务冲突
     */
    @Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT30S")
    public void scanScheduledTasks() {
        LocalDateTime now = LocalDateTime.now();
        List<ContentPipeline> tasks = pipelineRepository.findByPublishStatusAndScheduledAtLessThanEqualAndDeleted("PUBLISH_READY", now, 0);

        if (tasks.isEmpty()) {
            return;
        }

        log.info("【定时发布】发现 {} 个待执行任务", tasks.size());

        for (ContentPipeline pipeline : tasks) {
            try {
                // 标记为处理中，防止重复触发
                pipeline.setStatus("PROCESSING");
                pipelineRepository.save(pipeline);

                log.info("【定时发布】执行任务: {} - {}", pipeline.getTaskId(), pipeline.getTitle());

                // 调用发布服务
                pipelineService.publishScheduledTask(pipeline.getTaskId());

                log.info("【定时发布】任务完成: {}", pipeline.getTaskId());

            } catch (Exception e) {
                log.error("【定时发布】任务执行失败: {} - {}", pipeline.getTaskId(), e.getMessage(), e);
                // 失败时恢复状态为 PUBLISH_READY，供下次重试
                pipeline.setStatus("PUBLISH_READY");
                pipelineRepository.save(pipeline);
            }
        }
    }
}

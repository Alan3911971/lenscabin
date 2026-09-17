package com.lenscabin.ai.service;

import com.lenscabin.common.entity.AiPublishTask;
import com.lenscabin.common.entity.ContentPipeline;
import com.lenscabin.common.repository.AiPublishTaskRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 模拟人工发布任务服务（agent 浏览器自动执行发布，后台记录任务状态流转）
 * 状态机：PENDING待执行 → UPLOADED已上传/FAILED失败 → AWAIT_CONFIRM待确认发布 → PUBLISHED已发布
 */
@Slf4j
@Service
public class AiSimulatePublishService {

    @Autowired
    private AiPublishTaskRepository taskRepository;

    /** 支持的平台 */
    public static final List<String> SUPPORTED_PLATFORMS = List.of("抖音", "快手", "小红书", "哔哩哔哩", "头条号", "视频号");

    /** 从流水线创建模拟发布任务（防重复：同视频同平台已发布或存在进行中任务时拒绝） */
    public AiPublishTask createTask(ContentPipeline pipeline, String platform) {
        if (!SUPPORTED_PLATFORMS.contains(platform)) {
            throw new IllegalArgumentException("不支持的平台: " + platform);
        }
        if (pipeline.getVideoUrl() == null || pipeline.getVideoUrl().isEmpty()) {
            throw new IllegalArgumentException("任务尚未生成视频，无法发布");
        }

        // 防重复发布：同一流水线任务在同一平台存在进行中/已发布状态时拒绝
        List<AiPublishTask> existing = taskRepository.findByTaskIdAndStoreIdOrderByIdAsc(pipeline.getTaskId(), pipeline.getStoreId());
        for (AiPublishTask t : existing) {
            if (platform.equals(t.getPlatform()) && isActiveStatus(t.getStatus())) {
                throw new IllegalArgumentException("该视频在「" + platform + "」已发布过或有未完成的发布任务（状态:" + t.getStatus() + "），请勿重复发布");
            }
        }

        // 标题：步骤2第一个标题
        String title = extractTitle(pipeline);
        // 正文：步骤3种草文案（去think块，截400）
        String content = extractDescription(pipeline);

        AiPublishTask task = new AiPublishTask();
        task.setTaskId(pipeline.getTaskId());
        task.setStoreId(pipeline.getStoreId());
        task.setPlatform(platform);
        task.setVideoUrl(pipeline.getVideoUrl());
        task.setTitle(title);
        task.setDescription(content);
        task.setStatus("PENDING");
        task.setResult("任务已创建，等待agent执行");
        return taskRepository.save(task);
    }

    /** 进行中/已发布状态（防重判断用） */
    private boolean isActiveStatus(String status) {
        return "PENDING".equals(status) || "UPLOADING".equals(status) || "WAIT_SCAN".equals(status)
                || "UPLOADED".equals(status) || "AWAIT_CONFIRM".equals(status) || "CONFIRMED".equals(status)
                || "PUBLISHING".equals(status) || "PUBLISHED".equals(status);
    }

    /** 查询某流水线的发布任务 */
    public List<AiPublishTask> listTasks(String taskId, Long storeId) {
        return taskRepository.findByTaskIdAndStoreIdOrderByIdAsc(taskId, storeId);
    }

    /** 更新任务状态（agent执行时回写） */
    public AiPublishTask updateStatus(Long id, Long storeId, String status, String result) {
        Optional<AiPublishTask> opt = taskRepository.findById(id);
        if (opt.isEmpty()) throw new IllegalArgumentException("发布任务不存在: " + id);
        AiPublishTask task = opt.get();
        if (!storeId.equals(task.getStoreId())) throw new IllegalArgumentException("无权操作该发布任务");
        task.setStatus(status);
        if (result != null) task.setResult(result);
        return taskRepository.save(task);
    }

    /** 提取标题（步骤2第一个标题，去序号） */
    public String extractTitle(ContentPipeline pipeline) {
        String titles = pipeline.getStep2Output() != null ? pipeline.getStep2Output() : "";
        if (!titles.isEmpty()) {
            String first = titles.split("\\n")[0].trim();
            first = first.replaceAll("^\\d+[.、．)]\\s*", "").replaceAll("^[（(]?\\d+[）)]?\\s*", "");
            if (!first.isEmpty()) return first.length() > 80 ? first.substring(0, 80) : first;
        }
        return pipeline.getTitle() != null ? pipeline.getTitle() : "眼镜内容";
    }

    /** 提取正文（步骤3，去think块，截400字符） */
    public String extractDescription(ContentPipeline pipeline) {
        String content = pipeline.getStep3Output() != null ? pipeline.getStep3Output() : "";
        content = content.replaceAll("(?s)<think>.*?</think>", "").trim();
        if (content.length() > 400) content = content.substring(0, 400);
        return content;
    }
}

package com.lenscabin.ai.controller;

import com.lenscabin.ai.agent.marketing.ContentPipelineService;
import com.lenscabin.common.entity.ContentPipeline;
import com.lenscabin.common.repository.ContentPipelineRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 内容生产流水线Controller
 */
@Slf4j
@RestController
@RequestMapping("/merchant/api/ai/pipeline")
public class ContentPipelineController {

    @Autowired
    private ContentPipelineService pipelineService;

    @Autowired
    private ContentPipelineRepository pipelineRepository;

    /**
     * 获取任务列表
     */
    @GetMapping("/list")
    public ResponseEntity<Map<String, Object>> list(HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        try {
            HttpSession session = request.getSession();
            Long storeId = (Long) session.getAttribute("storeId");
            if (storeId == null) {
                result.put("success", false);
                result.put("message", "未登录");
                return ResponseEntity.status(401).body(result);
            }

            List<ContentPipeline> list = pipelineRepository.findByStoreIdOrderByCreatedAtDesc(storeId);
            result.put("success", true);
            result.put("data", list);
            result.put("total", list.size());
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("获取任务列表失败", e);
            result.put("success", false);
            result.put("message", "获取失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 获取任务详情
     */
    @GetMapping("/{taskId}")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable String taskId) {
        Map<String, Object> result = new HashMap<>();
        try {
            ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId).orElse(null);
            if (pipeline == null) {
                result.put("success", false);
                result.put("message", "任务不存在");
                return ResponseEntity.status(404).body(result);
            }
            result.put("success", true);
            result.put("data", pipeline);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("获取任务详情失败", e);
            result.put("success", false);
            result.put("message", "获取失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 创建任务
     */
    @PostMapping("/create")
    public ResponseEntity<Map<String, Object>> create(
            @RequestBody Map<String, Object> requestBody,
            HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        try {
            HttpSession session = request.getSession();
            Long storeId = (Long) session.getAttribute("storeId");
            Long userId = (Long) session.getAttribute("merchantUserId");
            if (storeId == null) {
                result.put("success", false);
                result.put("message", "未登录");
                return ResponseEntity.status(401).body(result);
            }

            String title = (String) requestBody.get("title");
            String mode = (String) requestBody.get("mode");
            if (mode == null) mode = "STEP_REVIEW";

            // 产品图URL列表（可选）
            String imageUrls = null;
            Object imageUrlsObj = requestBody.get("imageUrls");
            if (imageUrlsObj instanceof List) {
                List<?> urlList = (List<?>) imageUrlsObj;
                if (!urlList.isEmpty()) {
                    imageUrls = urlList.stream()
                            .map(String::valueOf)
                            .filter(u -> u != null && !u.isEmpty())
                            .reduce((a, b) -> a + "," + b)
                            .orElse(null);
                }
            } else if (imageUrlsObj instanceof String && !((String) imageUrlsObj).isEmpty()) {
                imageUrls = (String) imageUrlsObj;
            }

            if (title == null || title.isEmpty()) {
                result.put("success", false);
                result.put("message", "需求描述不能为空");
                return ResponseEntity.badRequest().body(result);
            }

            ContentPipeline pipeline = pipelineService.createTask(title, mode, storeId, userId, imageUrls);
            log.info("创建流水线任务: {} - {} (产品图{}张)", pipeline.getTaskId(), title,
                    imageUrls == null ? 0 : imageUrls.split(",").length);

            result.put("success", true);
            result.put("data", pipeline);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("创建任务失败", e);
            result.put("success", false);
            result.put("message", "创建失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 开始执行
     */
    @PostMapping("/{taskId}/start")
    public ResponseEntity<Map<String, Object>> start(@PathVariable String taskId) {
        Map<String, Object> result = new HashMap<>();
        try {
            ContentPipeline pipeline = pipelineService.start(taskId);
            result.put("success", true);
            result.put("data", pipeline);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("开始执行失败", e);
            result.put("success", false);
            result.put("message", "执行失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 执行下一步（分步审核模式中，审核通过后调用）
     */
    @PostMapping("/{taskId}/next")
    public ResponseEntity<Map<String, Object>> next(@PathVariable String taskId) {
        Map<String, Object> result = new HashMap<>();
        try {
            ContentPipeline pipeline = pipelineService.executeNextStep(taskId);
            result.put("success", true);
            result.put("data", pipeline);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("执行下一步失败", e);
            result.put("success", false);
            result.put("message", "执行失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 审核通过当前步骤
     */
    @PostMapping("/{taskId}/approve")
    public ResponseEntity<Map<String, Object>> approve(
            @PathVariable String taskId,
            @RequestBody(required = false) Map<String, Object> requestBody) {
        Map<String, Object> result = new HashMap<>();
        try {
            String reviewNote = requestBody != null ? (String) requestBody.get("reviewNote") : null;
            ContentPipeline pipeline = pipelineService.approveStep(taskId, reviewNote);
            result.put("success", true);
            result.put("data", pipeline);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("审核通过失败", e);
            result.put("success", false);
            result.put("message", "审核失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 用户选择选题
     */
    @PostMapping("/{taskId}/select")
    public ResponseEntity<Map<String, Object>> select(
            @PathVariable String taskId,
            @RequestBody Map<String, Object> requestBody) {
        Map<String, Object> result = new HashMap<>();
        try {
            String selectedTopic = (String) requestBody.get("selectedTopic");
            ContentPipeline pipeline = pipelineService.selectTopic(taskId, selectedTopic);
            result.put("success", true);
            result.put("data", pipeline);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("选择选题失败", e);
            result.put("success", false);
            result.put("message", "选择失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 驳回当前步骤
     */
    @PostMapping("/{taskId}/reject")
    public ResponseEntity<Map<String, Object>> reject(
            @PathVariable String taskId,
            @RequestBody(required = false) Map<String, Object> requestBody) {
        Map<String, Object> result = new HashMap<>();
        try {
            String reviewNote = requestBody != null ? (String) requestBody.get("reviewNote") : null;
            ContentPipeline pipeline = pipelineService.rejectStep(taskId, reviewNote);
            result.put("success", true);
            result.put("data", pipeline);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("驳回失败", e);
            result.put("success", false);
            result.put("message", "驳回失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 轮询视频生成状态
     */
    @GetMapping("/{taskId}/video-status")
    public ResponseEntity<Map<String, Object>> videoStatus(@PathVariable String taskId) {
        Map<String, Object> result = new HashMap<>();
        try {
            ContentPipeline pipeline = pipelineService.pollVideoStatus(taskId);
            result.put("success", true);
            result.put("data", Map.of(
                    "videoStatus", pipeline.getVideoStatus(),
                    "videoUrl", pipeline.getVideoUrl() != null ? pipeline.getVideoUrl() : "",
                    "status", pipeline.getStatus()
            ));
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("轮询视频状态失败", e);
            result.put("success", false);
            result.put("message", "轮询失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 重试视频生成
     */
    @PostMapping("/{taskId}/video-retry")
    public ResponseEntity<Map<String, Object>> videoRetry(@PathVariable String taskId) {
        Map<String, Object> result = new HashMap<>();
        try {
            ContentPipeline pipeline = pipelineService.retryVideo(taskId);
            result.put("success", true);
            result.put("data", pipeline);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("重试视频生成失败", e);
            result.put("success", false);
            result.put("message", "重试失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 最终审核通过并发布
     */
    @PostMapping("/{taskId}/publish")
    public ResponseEntity<Map<String, Object>> publish(@PathVariable String taskId) {
        Map<String, Object> result = new HashMap<>();
        try {
            ContentPipeline pipeline = pipelineService.finalApprove(taskId);
            result.put("success", true);
            result.put("data", pipeline);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("发布失败", e);
            result.put("success", false);
            result.put("message", "发布失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 生成发布素材包（半自动发布：审核通过后一键复制到各平台个人账号发布）
     * 不使用任何平台API，产出：标题、正文、话题标签、视频永久链接、分平台发布时间建议
     */
    @GetMapping("/{taskId}/publish-kit")
    public ResponseEntity<Map<String, Object>> publishKit(@PathVariable String taskId) {
        Map<String, Object> result = new HashMap<>();
        try {
            ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId).orElse(null);
            if (pipeline == null) {
                result.put("success", false);
                result.put("message", "任务不存在");
                return ResponseEntity.status(404).body(result);
            }
            if (!"COMPLETED".equals(pipeline.getStatus()) && !"PUBLISHED".equals(pipeline.getStatus())) {
                result.put("success", false);
                result.put("message", "任务尚未完成，无法生成发布素材包");
                return ResponseEntity.badRequest().body(result);
            }

            // 标题：取步骤2输出的第一个标题（去掉序号）
            String titles = pipeline.getStep2Output() != null ? pipeline.getStep2Output() : "";
            String title = titles;
            if (!titles.isEmpty()) {
                String first = titles.split("\\n")[0].trim();
                first = first.replaceAll("^\\d+[.、．)]\\s*", "").replaceAll("^[（(]?\\d+[）)]?\\s*", "");
                if (!first.isEmpty()) title = first;
            }

            // 正文：步骤3种草文案（去掉think块）
            String content = pipeline.getStep3Output() != null ? pipeline.getStep3Output() : "";
            content = content.replaceAll("(?s)<think>.*?</think>", "").trim();

            // 话题标签：从正文尾部提取#标签
            List<String> tags = new java.util.ArrayList<>();
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("#[\\p{IsHan}A-Za-z0-9_]+").matcher(content);
            while (m.find()) {
                String t = m.group();
                if (!tags.contains(t)) tags.add(t);
            }

            // 发布优化建议（步骤5）
            String suggestions = pipeline.getStep5Output() != null ? pipeline.getStep5Output() : "";
            suggestions = suggestions.replaceAll("(?s)<think>.*?</think>", "").trim();

            // 视频
            String videoUrl = pipeline.getVideoUrl() != null ? pipeline.getVideoUrl() : "";
            String videoStatus = pipeline.getVideoStatus() != null ? pipeline.getVideoStatus() : "";

            Map<String, Object> kit = new HashMap<>();
            kit.put("title", title);
            kit.put("content", content);
            kit.put("tags", tags);
            kit.put("videoUrl", videoUrl);
            kit.put("videoStatus", videoStatus);
            kit.put("suggestions", suggestions);
            kit.put("taskId", pipeline.getTaskId());
            kit.put("productName", pipeline.getTitle());

            // 一键复制全文（标题+正文+标签）
            StringBuilder copyText = new StringBuilder();
            copyText.append("【").append(pipeline.getTitle()).append("】\n\n");
            copyText.append("标题：").append(title).append("\n\n");
            copyText.append(content).append("\n");
            if (!tags.isEmpty()) {
                copyText.append("\n").append(String.join(" ", tags)).append("\n");
            }
            if (!videoUrl.isEmpty()) {
                copyText.append("\n视频链接：").append(videoUrl).append("\n");
            }
            kit.put("copyText", copyText.toString());

            result.put("success", true);
            result.put("data", kit);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("生成发布素材包失败", e);
            result.put("success", false);
            result.put("message", "生成失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }
}

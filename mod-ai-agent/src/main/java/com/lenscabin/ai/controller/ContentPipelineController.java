package com.lenscabin.ai.controller;

import com.lenscabin.ai.agent.marketing.ContentPipelineService;
import com.lenscabin.ai.service.AiSimulatePublishService;
import com.lenscabin.ai.service.YixiaoerPublishService;
import com.lenscabin.common.entity.AiPublishTask;
import com.lenscabin.common.entity.ContentPipeline;
import com.lenscabin.common.entity.StoreConfig;
import com.lenscabin.common.repository.AiPublishTaskRepository;
import com.lenscabin.common.repository.ContentPipelineRepository;
import com.lenscabin.common.repository.StoreConfigRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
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

    @Autowired
    private YixiaoerPublishService yixiaoerPublishService;

    @Autowired
    private StoreConfigRepository storeConfigRepository;

    @Autowired
    private AiSimulatePublishService simulatePublishService;

    @Autowired
    private AiPublishTaskRepository aiPublishTaskRepository;

    /** 个人账号绑定（2026-10-10 多账户）：发布账号来源统一到这里，一平台可绑多个账号 */
    @Autowired
    private com.lenscabin.common.repository.PlatformAccountRepository platformAccountRepo;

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

            List<ContentPipeline> list = pipelineRepository.findByStoreIdAndDeletedOrderByCreatedAtDesc(storeId, 0);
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
     * 删除任务（软删：deleted=1，列表不再展示，数据保留可恢复）
     */
    @DeleteMapping("/{taskId}")
    public ResponseEntity<Map<String, Object>> deleteTask(@PathVariable String taskId, HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        try {
            HttpSession session = request.getSession();
            Long storeId = (Long) session.getAttribute("storeId");
            if (storeId == null) {
                result.put("success", false);
                result.put("message", "未登录");
                return ResponseEntity.status(401).body(result);
            }

            // 先校验存在性/归属，避免不存在的任务被 catch 成 500
            ContentPipeline exist = pipelineRepository.findByTaskId(taskId).orElse(null);
            if (exist == null) {
                result.put("success", false);
                result.put("message", "任务不存在: " + taskId);
                return ResponseEntity.status(404).body(result);
            }
            if (exist.getStoreId() != null && !exist.getStoreId().equals(storeId)) {
                result.put("success", false);
                result.put("message", "无权删除其它门店的任务");
                return ResponseEntity.status(403).body(result);
            }
            if (exist.getDeleted() != null && exist.getDeleted() == 1) {
                // 幂等：已删除直接返回成功，前端刷新即可
                result.put("success", true);
                result.put("message", "该任务已删除");
                return ResponseEntity.ok(result);
            }

            pipelineService.deleteTask(taskId, storeId);
            result.put("success", true);
            result.put("message", "已删除");
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("删除任务失败: " + taskId, e);
            result.put("success", false);
            result.put("message", "删除失败: " + e.getMessage());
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
     * 重新生成指定步骤（失败重跑 / 人工要求重跑）
     * body: {"step": 3}  —— step 可省略，默认重跑当前待执行的下一步
     */
    @PostMapping("/{taskId}/regenerate")
    public ResponseEntity<Map<String, Object>> regenerate(
            @PathVariable String taskId,
            @RequestBody(required = false) Map<String, Object> requestBody) {
        Map<String, Object> result = new HashMap<>();
        try {
            Integer step = null;
            if (requestBody != null && requestBody.get("step") != null) {
                Object s = requestBody.get("step");
                if (s instanceof Number) {
                    step = ((Number) s).intValue();
                } else {
                    try { step = Integer.parseInt(String.valueOf(s)); } catch (NumberFormatException ignore) {}
                }
            }
            // 人工二次调整指令：非空时 AI 在原有产出基础上按指令重写
            String instruction = null;
            if (requestBody != null && requestBody.get("instruction") != null) {
                instruction = String.valueOf(requestBody.get("instruction"));
                if (instruction.length() > 1000) {
                    instruction = instruction.substring(0, 1000);
                }
            }
            ContentPipeline pipeline = pipelineService.regenerate(taskId, step, instruction);
            result.put("success", true);
            result.put("data", pipeline);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("重新生成步骤失败", e);
            result.put("success", false);
            result.put("message", "重新生成失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 人工直接改写某一步输出（改错别字不用重跑 AI）
     * body: {"content": "改写后的正文"}
     */
    @PostMapping("/{taskId}/step/{step}/edit")
    public ResponseEntity<Map<String, Object>> editStep(
            @PathVariable String taskId,
            @PathVariable int step,
            @RequestBody Map<String, Object> requestBody) {
        Map<String, Object> result = new HashMap<>();
        try {
            String content = requestBody != null ? (String) requestBody.get("content") : null;
            ContentPipeline pipeline = pipelineService.editStep(taskId, step, content);
            result.put("success", true);
            result.put("data", pipeline);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("编辑步骤失败", e);
            result.put("success", false);
            result.put("message", "保存失败: " + e.getMessage());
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
     * 删除一条候选选题（仅「步骤1 待审核」阶段可用）
     */
    @PostMapping("/{taskId}/topic/remove")
    public ResponseEntity<Map<String, Object>> removeTopic(
            @PathVariable String taskId,
            @RequestBody Map<String, Object> requestBody,
            HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        try {
            HttpSession session = request.getSession();
            Long storeId = (Long) session.getAttribute("storeId");
            if (storeId == null) {
                result.put("success", false);
                result.put("message", "未登录");
                return ResponseEntity.status(401).body(result);
            }
            ContentPipeline exist = pipelineRepository.findByTaskId(taskId).orElse(null);
            if (exist == null) {
                result.put("success", false);
                result.put("message", "任务不存在: " + taskId);
                return ResponseEntity.status(404).body(result);
            }
            if (exist.getStoreId() != null && !exist.getStoreId().equals(storeId)) {
                result.put("success", false);
                result.put("message", "无权操作其它门店的任务");
                return ResponseEntity.status(403).body(result);
            }
            String topic = (String) requestBody.get("topic");
            ContentPipeline pipeline = pipelineService.removeTopic(taskId, topic);
            result.put("success", true);
            result.put("data", pipeline);
            result.put("message", "选题已删除");
            return ResponseEntity.ok(result);
        } catch (RuntimeException e) {
            log.warn("删除选题失败: {} - {}", taskId, e.getMessage());
            result.put("success", false);
            result.put("message", e.getMessage());
            return ResponseEntity.status(400).body(result);
        } catch (Exception e) {
            log.error("删除选题失败", e);
            result.put("success", false);
            result.put("message", "删除失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 清空指定步骤及其后所有步骤的产出（内容列表 ⋯ 菜单「删除内容」）
     */
    @DeleteMapping("/{taskId}/step/{step}")
    public ResponseEntity<Map<String, Object>> clearStep(
            @PathVariable String taskId,
            @PathVariable int step,
            HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        try {
            HttpSession session = request.getSession();
            Long storeId = (Long) session.getAttribute("storeId");
            if (storeId == null) {
                result.put("success", false);
                result.put("message", "未登录");
                return ResponseEntity.status(401).body(result);
            }
            ContentPipeline exist = pipelineRepository.findByTaskId(taskId).orElse(null);
            if (exist == null) {
                result.put("success", false);
                result.put("message", "任务不存在: " + taskId);
                return ResponseEntity.status(404).body(result);
            }
            if (exist.getStoreId() != null && !exist.getStoreId().equals(storeId)) {
                result.put("success", false);
                result.put("message", "无权操作其它门店的任务");
                return ResponseEntity.status(403).body(result);
            }
            ContentPipeline pipeline = pipelineService.clearStep(taskId, step);
            result.put("success", true);
            result.put("data", pipeline);
            result.put("message", "步骤" + step + "及后续内容已清空");
            return ResponseEntity.ok(result);
        } catch (RuntimeException e) {
            log.warn("清空步骤失败: {} step={} - {}", taskId, step, e.getMessage());
            result.put("success", false);
            result.put("message", e.getMessage());
            return ResponseEntity.status(400).body(result);
        } catch (Exception e) {
            log.error("清空步骤失败", e);
            result.put("success", false);
            result.put("message", "清空失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 分发页发布台账：本门店全部发布记录（最新在前）
     */
    @GetMapping("/publish-tasks")
    public ResponseEntity<Map<String, Object>> publishTasks(HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        try {
            HttpSession session = request.getSession();
            Long storeId = (Long) session.getAttribute("storeId");
            if (storeId == null) {
                result.put("success", false);
                result.put("message", "未登录");
                return ResponseEntity.status(401).body(result);
            }
            List<AiPublishTask> tasks = aiPublishTaskRepository.findByStoreIdOrderByIdDesc(storeId);
            List<Map<String, Object>> list = new ArrayList<>();
            for (AiPublishTask t : tasks) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", t.getId());
                m.put("taskId", t.getTaskId());
                m.put("platform", t.getPlatform());
                m.put("title", t.getTitle());
                m.put("status", t.getStatus());
                m.put("result", t.getResult());
                m.put("createdAt", t.getCreatedAt() == null ? null : t.getCreatedAt().toString());
                m.put("videoUrl", t.getVideoUrl());
                list.add(m);
            }
            result.put("success", true);
            result.put("data", list);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("获取发布台账失败", e);
            result.put("success", false);
            result.put("message", "获取失败: " + e.getMessage());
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
    public ResponseEntity<Map<String, Object>> publish(
            @PathVariable String taskId,
            @RequestBody(required = false) Map<String, Object> requestBody) {
        Map<String, Object> result = new HashMap<>();
        try {
            List<String> platforms = new java.util.ArrayList<>();
            if (requestBody != null && requestBody.get("platforms") instanceof List) {
                for (Object p : (List<?>) requestBody.get("platforms")) {
                    if (p != null && !p.toString().trim().isEmpty()) {
                        platforms.add(p.toString().trim());
                    }
                }
            }
            Map<String, List<String>> selected = parseSelectedAccounts(requestBody);
            ContentPipeline pipeline = pipelineService.finalApprove(taskId, platforms, selected);

            // 附上台账，前端直接展示"发到哪了、成功没成功"
            List<AiPublishTask> tasks = aiPublishTaskRepository.findByTaskIdOrderByIdAsc(taskId);
            result.put("success", true);
            result.put("data", pipeline);
            result.put("tasks", tasks);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("发布失败", e);
            result.put("success", false);
            result.put("message", "发布失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 解析 body 里的 accounts：{"抖音":["id1","id2"]} → 平台→本次要发的账号ID。
     * 传 null / 空 表示该平台全部已绑账号都发。
     */
    private Map<String, List<String>> parseSelectedAccounts(Map<String, Object> body) {
        if (body == null) return null;
        Object accObj = body.get("accounts");
        if (!(accObj instanceof Map)) return null;
        Map<String, List<String>> res = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : ((Map<?, ?>) accObj).entrySet()) {
            List<String> ids = new ArrayList<>();
            Object v = e.getValue();
            if (v instanceof List) {
                for (Object o : (List<?>) v) {
                    if (o != null && !o.toString().trim().isEmpty()) ids.add(o.toString().trim());
                }
            } else if (v != null && !v.toString().trim().isEmpty()) {
                ids.add(v.toString().trim());
            }
            if (!ids.isEmpty() && e.getKey() != null) res.put(String.valueOf(e.getKey()), ids);
        }
        return res.isEmpty() ? null : res;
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

    /**
     * 一键发布到多平台（蚁小二，店铺配置的账号）
     * body: {"platforms": ["快手", "抖音"]}
     */
    @PostMapping("/{taskId}/publish-platforms")
    public ResponseEntity<Map<String, Object>> publishPlatforms(
            @PathVariable String taskId,
            @RequestBody Map<String, Object> requestBody,
            HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        try {
            HttpSession session = request.getSession();
            Long storeId = (Long) session.getAttribute("storeId");
            if (storeId == null) {
                result.put("success", false);
                result.put("message", "未登录");
                return ResponseEntity.status(401).body(result);
            }

            ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId).orElse(null);
            if (pipeline == null) {
                result.put("success", false);
                result.put("message", "任务不存在");
                return ResponseEntity.status(404).body(result);
            }
            if (!storeId.equals(pipeline.getStoreId())) {
                result.put("success", false);
                result.put("message", "无权操作该任务");
                return ResponseEntity.status(403).body(result);
            }

            Object platformsObj = requestBody.get("platforms");
            List<String> platforms = new java.util.ArrayList<>();
            if (platformsObj instanceof List) {
                for (Object p : (List<?>) platformsObj) {
                    if (p != null && !p.toString().isEmpty()) {
                        platforms.add(p.toString());
                    }
                }
            }
            if (platforms.isEmpty()) {
                result.put("success", false);
                result.put("message", "请至少选择一个发布平台");
                return ResponseEntity.badRequest().body(result);
            }

            Map<String, Object> publishResult = yixiaoerPublishService.publish(pipeline, platforms, parseSelectedAccounts(requestBody));
            result.put("success", true);
            result.put("data", publishResult);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("多平台发布失败: {}", e.getMessage());
            result.put("success", false);
            result.put("message", "发布失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 读取店铺的AI发布配置（蚁小二apiKey脱敏 + 平台账号映射）
     */
    @GetMapping("/publish-config")
    public ResponseEntity<Map<String, Object>> publishConfig(HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        try {
            HttpSession session = request.getSession();
            Long storeId = (Long) session.getAttribute("storeId");
            if (storeId == null) {
                result.put("success", false);
                result.put("message", "未登录");
                return ResponseEntity.status(401).body(result);
            }
            Map<String, Object> config = new LinkedHashMap<>();
            StoreConfig apiCfg = storeConfigRepository.findByStoreIdAndConfigKey(storeId, YixiaoerPublishService.KEY_API).orElse(null);
            String apiKey = apiCfg != null ? apiCfg.getConfigValue() : "";
            config.put("apiKey", apiKey);
            config.put("apiKeyMasked", apiKey.length() > 8 ? apiKey.substring(0, 4) + "****" + apiKey.substring(apiKey.length() - 4) : apiKey);
            StoreConfig accCfg = storeConfigRepository.findByStoreIdAndConfigKey(storeId, YixiaoerPublishService.KEY_ACCOUNTS).orElse(null);
            // 2026-10-10 多账户：发布账号改为取「个人账号绑定」（分发页绑的那套），
            // 一个平台可返回多个账号；id = accountKey（发布器按它取对应登录态），name = 备注名。
            // 只返回已接入自动发布的平台（以 PLATFORM_CODE 为准），避免列出还没发布通道的平台。
            Map<String, Object> paAccounts = new LinkedHashMap<>();
            java.time.LocalDateTime paCutoff = java.time.LocalDateTime.now().minusDays(7);
            for (com.lenscabin.common.entity.PlatformAccount a :
                    platformAccountRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "ACTIVE")) {
                String cn = null;
                for (Map.Entry<String, String> e : AiSimulatePublishService.PLATFORM_CODE.entrySet()) {
                    if (e.getValue().equals(a.getPlatform())) { cn = e.getKey(); break; }
                }
                if (cn == null) continue;
                String aKey = (a.getAccountKey() == null || a.getAccountKey().trim().isEmpty()) ? "default" : a.getAccountKey();
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", aKey);
                m.put("name", a.getAccountName());
                m.put("accountKey", aKey);
                m.put("loginState", (a.getLastActiveAt() != null && a.getLastActiveAt().isAfter(paCutoff)) ? "VALID" : "EXPIRED");
                @SuppressWarnings("unchecked")
                List<Map<String, Object>> lst = (List<Map<String, Object>>) paAccounts.computeIfAbsent(cn, k -> new ArrayList<Map<String, Object>>());
                lst.add(m);
            }
            config.put("accounts", paAccounts);
            result.put("success", true);
            result.put("data", config);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("读取发布配置失败", e);
            result.put("success", false);
            result.put("message", "读取失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 保存店铺的AI发布配置（蚁小二apiKey + 平台账号映射）
     * body: {"apiKey":"xxx", "accounts":{"快手":"id1","抖音":"id2"}}
     */    @PostMapping("/publish-config")
    public ResponseEntity<Map<String, Object>> savePublishConfig(
            @RequestBody Map<String, Object> requestBody,
            HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        try {
            HttpSession session = request.getSession();
            Long storeId = (Long) session.getAttribute("storeId");
            if (storeId == null) {
                result.put("success", false);
                result.put("message", "未登录");
                return ResponseEntity.status(401).body(result);
            }

            String apiKey = (String) requestBody.get("apiKey");
            if (apiKey != null && !apiKey.isEmpty()) {
                StoreConfig cfg = storeConfigRepository.findByStoreIdAndConfigKey(storeId, YixiaoerPublishService.KEY_API)
                        .orElse(new StoreConfig());
                cfg.setStoreId(storeId);
                cfg.setConfigKey(YixiaoerPublishService.KEY_API);
                cfg.setConfigValue(apiKey.trim());
                cfg.setDescription("蚁小二apiKey（店铺AI发布）");
                storeConfigRepository.save(cfg);
            }

            /* 平台账号：一平台可绑多个（[{id,name}]），保存前统一规范化，
               旧的「平台→单个账号ID」配置读进来会自动转成单元素数组，不会丢。 */
            Object accountsObj = requestBody.get("accounts");
            if (accountsObj instanceof Map) {
                yixiaoerPublishService.saveStoreAccounts(storeId, accountsObj);
            }

            result.put("success", true);
            result.put("message", "发布配置已保存");
            result.put("accounts", yixiaoerPublishService.getStoreAccountList(storeId));
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("保存发布配置失败", e);
            result.put("success", false);
            result.put("message", "保存失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 创建模拟人工发布任务（agent浏览器自动执行）
     * body: {"platform": "抖音"}
     */
    @PostMapping("/{taskId}/simulate-publish")
    public ResponseEntity<Map<String, Object>> simulatePublish(
            @PathVariable String taskId,
            @RequestBody Map<String, Object> requestBody,
            HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        try {
            HttpSession session = request.getSession();
            Long storeId = (Long) session.getAttribute("storeId");
            if (storeId == null) {
                result.put("success", false);
                result.put("message", "未登录");
                return ResponseEntity.status(401).body(result);
            }
            ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId).orElse(null);
            if (pipeline == null) {
                result.put("success", false);
                result.put("message", "任务不存在");
                return ResponseEntity.status(404).body(result);
            }
            if (!storeId.equals(pipeline.getStoreId())) {
                result.put("success", false);
                result.put("message", "无权操作该任务");
                return ResponseEntity.status(403).body(result);
            }
            String platform = (String) requestBody.get("platform");
            if (platform == null || platform.isEmpty()) {
                result.put("success", false);
                result.put("message", "请选择发布平台");
                return ResponseEntity.badRequest().body(result);
            }
            AiPublishTask task = simulatePublishService.createTask(pipeline, platform);
            log.info("创建模拟发布任务: {} -> {} (id={})", taskId, platform, task.getId());
            result.put("success", true);
            result.put("data", task);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("创建模拟发布任务失败: {}", e.getMessage());
            result.put("success", false);
            result.put("message", e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * 查询某流水线的模拟发布任务
     */
    @GetMapping("/{taskId}/simulate-tasks")
    public ResponseEntity<Map<String, Object>> simulateTasks(
            @PathVariable String taskId,
            HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        try {
            HttpSession session = request.getSession();
            Long storeId = (Long) session.getAttribute("storeId");
            if (storeId == null) {
                result.put("success", false);
                result.put("message", "未登录");
                return ResponseEntity.status(401).body(result);
            }
            List<AiPublishTask> tasks = simulatePublishService.listTasks(taskId, storeId);
            result.put("success", true);
            result.put("data", tasks);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("查询模拟发布任务失败", e);
            result.put("success", false);
            result.put("message", "查询失败: " + e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }

    /**
     * agent执行回写模拟发布任务状态
     * body: {"status": "UPLOADED|AWAIT_CONFIRM|PUBLISHED|FAILED", "result": "说明"}
     */
    @PostMapping("/simulate-tasks/{id}/status")
    public ResponseEntity<Map<String, Object>> simulateTaskStatus(
            @PathVariable Long id,
            @RequestBody Map<String, Object> requestBody,
            HttpServletRequest request) {
        Map<String, Object> result = new HashMap<>();
        try {
            HttpSession session = request.getSession();
            Long storeId = (Long) session.getAttribute("storeId");
            if (storeId == null) {
                result.put("success", false);
                result.put("message", "未登录");
                return ResponseEntity.status(401).body(result);
            }
            String status = (String) requestBody.get("status");
            String note = (String) requestBody.get("result");
            if (status == null || status.isEmpty()) {
                result.put("success", false);
                result.put("message", "缺少状态");
                return ResponseEntity.badRequest().body(result);
            }
            AiPublishTask task = simulatePublishService.updateStatus(id, storeId, status, note);
            result.put("success", true);
            result.put("data", task);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("回写模拟发布任务状态失败: {}", e.getMessage());
            result.put("success", false);
            result.put("message", e.getMessage());
            return ResponseEntity.status(500).body(result);
        }
    }
}

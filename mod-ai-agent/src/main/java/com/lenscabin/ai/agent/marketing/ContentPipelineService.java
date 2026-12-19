package com.lenscabin.ai.agent.marketing;

import com.lenscabin.ai.core.AgentPlugin;
import com.lenscabin.ai.core.AgentPluginRegistry;
import com.lenscabin.ai.core.AgentRequest;
import com.lenscabin.ai.core.AgentResponse;
import com.lenscabin.ai.service.AiSimulatePublishService;
import com.lenscabin.ai.service.VideoGenerationService;
import com.lenscabin.common.entity.AiPublishTask;
import com.lenscabin.common.entity.ContentPipeline;
import com.lenscabin.common.entity.PlatformAccount;
import com.lenscabin.common.repository.AiPublishTaskRepository;
import com.lenscabin.common.repository.ContentPipelineRepository;
import com.lenscabin.common.repository.PlatformAccountRepository;
import lombok.extern.slf4j.Slf4j;
import java.time.LocalDateTime;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 内容生产流水线服务
 * 支持两种模式：分步审核（STEP_REVIEW）和最后审核（FINAL_REVIEW）
 */
@Slf4j
@Service
public class ContentPipelineService {

    @Autowired
    private ContentPipelineRepository pipelineRepository;

    @Autowired
    private AgentPluginRegistry pluginRegistry;

    @Autowired
    private com.lenscabin.ai.service.VideoGenerationService videoGenService;

    @Autowired
    private AiPublishTaskRepository aiPublishTaskRepository;

    /**
     * 发布账号来源（2026-10-10 统一）：一律取「个人账号绑定」lc_platform_account，
     * 与分发页绑的那套同源，含多账户 accountKey。蚁小二账号体系不再参与自动发布。
     */
    @Autowired
    private PlatformAccountRepository platformAccountRepo;

    /**
     * 出片扣费（2026-12-02 新增）。此前视频生成一分不扣，而 5 秒 720p 一条成本约 2.5 元，
     * 等于每出一条亏一条。扣费在提交前、失败按实扣数原额退回。
     */
    @Autowired
    private com.lenscabin.saas.service.AiCreditService creditService;

    /** T4 阶段 A 事实核验开关（默认关；开=step2/3 落库前跑 FactAuditService 写 facts_audit） */
    @org.springframework.beans.factory.annotation.Value("${facts.audit.enabled:false}")
    private boolean factAuditEnabled;

    @Autowired
    private com.lenscabin.ai.agent.marketing.facts.FactAuditService factAuditService;

    // 5个步骤的配置
    private static final String[][] STEPS = {
            {"creative_ideas", "选题策划", "MARKETING_CREATIVE_IDEAS"},
            {"viral_title", "标题生成", "MARKETING_VIRAL_TITLE"},
            {"social_content", "正文创作", "MARKETING_SOCIAL_CONTENT"},
            {"video_script", "视频脚本", "MARKETING_VIDEO_SCRIPT"},
            {"marketing_psychology", "发布优化", "MARKETING_MARKETING_PSYCHOLOGY"}
    };

    /** 步骤中文名（与 STEPS 对应），用于错误信息与前端展示 */
    public static final String[] STEP_LABELS = {"选题策划", "标题生成", "正文创作", "视频脚本", "发布优化"};

    private static final com.fasterxml.jackson.databind.ObjectMapper OM =
            new com.fasterxml.jackson.databind.ObjectMapper();

    /**
     * 创建任务
     */
    public ContentPipeline createTask(String title, String mode, Long storeId, Long userId) {
        return createTask(title, mode, storeId, userId, null);
    }

    /**
     * 角色约束前缀：避免模型把任务指令当成"用户提问"来回答（历史上出现过输出
     * "用户在询问我…/回顾上下文…"这类思维残留）。所有步骤输入统一前置。
     */
    private static final String ROLE_PREFIX =
            "你是一名眼镜零售门店的内容运营专家，正在执行一条固定的内容生产流水线任务。\n"
            + "下面给出的是【任务指令】，不是用户提问，不要回答、不要反问、不要复述指令。\n"
            + "直接输出任务要求的结果正文，不要输出思考过程，不要出现 <think> 标签。\n\n";

    /**
     * 创建任务（含产品图）
     */
    public ContentPipeline createTask(String title, String mode, Long storeId, Long userId, String imageUrls) {
        ContentPipeline pipeline = new ContentPipeline();
        pipeline.setTaskId("CP" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        pipeline.setTitle(title);
        pipeline.setMode(mode);
        pipeline.setStoreId(storeId);
        pipeline.setUserId(userId);
        pipeline.setStatus("PENDING");
        pipeline.setCurrentStep(0);
        pipeline.setStep1Input(title);
        if (imageUrls != null && !imageUrls.isEmpty()) {
            pipeline.setImageUrls(imageUrls);
        }
        return pipelineRepository.save(pipeline);
    }

    /**
     * 小程序「直接出片」：不跑五步流水线，拿着已经有的一屏文案 + 分镜直接出片。
     *
     * <p>复用同一张 lc_ai_content_pipeline 和同一套扣费，PC 后台任务列表里也能看到这条，
     * 出片后可以直接进发布队列。currentStep 置 6 表示五步已全部完成，只差出片。</p>
     */
    public ContentPipeline createVideoTask(String title, Long storeId, Long userId,
                                           String content, String script, String imageUrls) {
        ContentPipeline pipeline = new ContentPipeline();
        pipeline.setTaskId("CV" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        pipeline.setTitle(title);
        pipeline.setMode("VIDEO_ONLY");
        pipeline.setStoreId(storeId);
        pipeline.setUserId(userId);
        pipeline.setCurrentStep(6);
        pipeline.setStep1Input(title);
        pipeline.setStep3Output(content);
        pipeline.setStep4Output(script);
        pipeline.setStatus("PENDING");
        if (imageUrls != null && !imageUrls.isEmpty()) {
            pipeline.setImageUrls(imageUrls);
        }
        pipelineRepository.save(pipeline);
        // 扣费与提交都在这里；余额不足会落成 videoStatus=FAILED + 明确原因
        triggerVideoGeneration(pipeline);
        return pipelineRepository.save(pipeline);
    }

    /**
     * 开始执行（分步审核模式：执行第一步；最后审核模式：全自动执行所有步骤）
     */
    public ContentPipeline start(String taskId) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + taskId));

        if ("FINAL_REVIEW".equals(pipeline.getMode())) {
            // 最后审核模式：全自动执行所有步骤
            return executeAllSteps(pipeline);
        } else {
            // 分步审核模式：执行第一步
            return executeNextStep(pipeline);
        }
    }

    /**
     * 执行下一步（分步审核模式中，审核通过后调用）
     */
    public ContentPipeline executeNextStep(String taskId) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + taskId));
        return executeNextStep(pipeline);
    }

    /**
     * 审核通过当前步骤
     */
    public ContentPipeline approveStep(String taskId, String reviewNote) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + taskId));

        int step = pipeline.getCurrentStep();
        if (step < 1 || step > 5) {
            throw new RuntimeException("当前没有待审核的步骤");
        }

        // 保存审核意见
        setStepStatus(pipeline, step, "APPROVED", reviewNote);

        if (step >= 5) {
            // 所有步骤完成，触发视频生成
            pipeline.setCurrentStep(6);
            pipeline.setPublishStatus("REVIEW");
            triggerVideoGeneration(pipeline);
        } else {
            // 进入下一步，状态改为待执行
            pipeline.setStatus("PENDING");
        }

        return pipelineRepository.save(pipeline);
    }

    /**
     * 触发视频生成（步骤5审核通过后自动调用；未配置视频Key时任务仍完成，视频可稍后重试）
     */
    private void triggerVideoGeneration(ContentPipeline pipeline) {
        final String actionKey = videoGenService.creditActionKey();
        com.lenscabin.saas.service.AiCreditService.ChargeResult charge = null;
        try {
            if (!"SUCCESS".equals(pipeline.getVideoStatus())) {
                String script = cleanOutput(pipeline.getStep4Output());
                String content = cleanOutput(pipeline.getStep3Output());
                String title = pipeline.getTitle();

                String videoPrompt = "请根据以下产品信息和短视频脚本，生成一支产品种草短视频。"
                        + "\n\n产品需求：" + title
                        + "\n\n品牌信息（用于把握调性，不要把它画成文字）：" + BRAND_SLOGAN
                        + "\n\n种草文案：\n" + content
                        + "\n\n拍摄脚本：\n" + script
                        + "\n\n要求：画面真实自然、节奏明快，突出全钛金属镜架的高级质感与工厂直供的场景氛围，"
                        + "适合抖音/小红书等短视频平台投放；画面中不要出现任何文字、字幕或水印。";

                // 产品图作为视觉参考（图生视频）；无图则文生视频
                List<String> imageUrls = new ArrayList<>();
                if (pipeline.getImageUrls() != null && !pipeline.getImageUrls().isEmpty()) {
                    for (String u : pipeline.getImageUrls().split(",")) {
                        String trimmed = u.trim();
                        if (!trimmed.isEmpty()) imageUrls.add(trimmed);
                    }
                }

                if (!videoGenService.isConfigured()) {
                    log.warn("流水线任务[{}]视频生成未配置，跳过（任务内容已完成）", pipeline.getTaskId());
                    pipeline.setVideoStatus("FAILED");
                    pipeline.setVideoUrl(null);
                    pipeline.setStatus("COMPLETED");
                    pipeline.setFinalContent(getStepOutput(pipeline, 5));
                    return;
                }

                // 扣费必须在提交之前：视频一旦在服务端开跑，成本就已经发生，事后补扣会变成欠款
                charge = creditService.charge(pipeline.getStoreId(), actionKey,
                        "AI短视频生成 - " + pipeline.getTaskId());
                if (!charge.ok) {
                    pipeline.setVideoStatus("FAILED");
                    pipeline.setStatus("COMPLETED");
                    pipeline.setLastError(appendTag(pipeline.getLastError(),
                            "[VG] 积分不足：本次需要 " + charge.credits + " 分，当前余额 "
                                    + (charge.balance == null ? 0 : charge.balance) + " 分"));
                    pipeline.setFinalContent(getStepOutput(pipeline, 5));
                    log.warn("流水线任务[{}]积分不足，视频未生成: need={}, balance={}",
                            pipeline.getTaskId(), charge.credits, charge.balance);
                    return;
                }
                pipeline.setVideoCredits(charge.credits);

                // 提交视频生成任务（时长/分辨率走配置，默认 5 秒 720p，约 2.5 元/条）
                String taskId = videoGenService.submitGeneration(videoPrompt, imageUrls,
                        videoGenService.getDurationSeconds(), "9:16", videoGenService.getResolution());
                pipeline.setVideoTaskId(taskId);
                pipeline.setVideoStatus("GENERATING");
                pipeline.setStatus("VIDEO_GENERATING");
                log.info("流水线任务[{}]视频生成已提交: taskId={}, imageCount={}",
                        pipeline.getTaskId(), taskId, imageUrls.size());
            } else {
                pipeline.setStatus("COMPLETED");
                pipeline.setFinalContent(getStepOutput(pipeline, 5));
            }
        } catch (Exception e) {
            // 扣了分却没提交成功，原额退回，不能让店主白丢积分
            if (charge != null && charge.ok && charge.credits > 0) {
                creditService.refund(pipeline.getStoreId(), actionKey, charge.credits,
                        "视频提交失败退还 - " + pipeline.getTaskId());
                pipeline.setVideoCredits(0);
            }
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.error("流水线任务[{}]视频生成触发失败: {}", pipeline.getTaskId(), msg);
            pipeline.setVideoStatus("FAILED");
            pipeline.setStatus("COMPLETED");
            // 提交阶段的失败（401 鉴权被拒、key 失效、端点不通）以前只进日志，
            // 界面上就只显示 FAILED，看不出是配置问题还是内容问题。
            pipeline.setLastError(appendTag(pipeline.getLastError(),
                    "[VG] 视频提交失败：" + msg));
            pipeline.setFinalContent(getStepOutput(pipeline, 5));
        }
    }

    /**
     * 轮询视频生成状态（前端定时调用）
     */
    public ContentPipeline pollVideoStatus(String taskId) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + taskId));

        if (!"GENERATING".equals(pipeline.getVideoStatus()) || pipeline.getVideoTaskId() == null) {
            return pipeline;
        }

        try {
            VideoGenerationService.VideoGenResult result =
                    videoGenService.pollGeneration(pipeline.getVideoTaskId());
            switch (result.getStatus()) {
                case "SUCCESS":
                    // 视频转存永久链接（火山签名URL约24小时过期），失败时降级保留原URL
                    String permanentUrl = videoGenService.persistVideo(result.getVideoUrl(), pipeline.getStoreId());
                    pipeline.setVideoUrl(permanentUrl);
                    pipeline.setVideoStatus("SUCCESS");
                    pipeline.setStatus("COMPLETED");
                    // 上一次欠费/提交失败留下的 [VG] 提示必须清掉，
                    // 否则出片成功、页面上还挂着一条红字「积分不足」，店主会以为又扣钱了
                    pipeline.setLastError(clearTag(pipeline.getLastError(), "[VG]"));
                    // 把方舟回传的真实用量补进扣分流水：108900 token × 23元/百万 = 2.50 元，
                    // 这样「扣了多少分 / 花了多少钱」在同一行就能对上
                    if (result.getTokens() > 0) {
                        creditService.fillTokens(pipeline.getStoreId(), videoGenService.creditActionKey(), result.getTokens());
                    }
                    log.info("流水线任务[{}]视频生成成功并转存: {}，用量 {} token", taskId, permanentUrl, result.getTokens());
                    break;
                case "FAILED":
                    pipeline.setVideoStatus("FAILED");
                    pipeline.setStatus("COMPLETED");
                    // 出片失败不收费：按当时实扣数原额退回（不能用现价重算）
                    Integer paid = pipeline.getVideoCredits();
                    if (paid != null && paid > 0) {
                        creditService.refund(pipeline.getStoreId(),
                                videoGenService.creditActionKey(), paid,
                                "视频生成失败退还 - " + taskId);
                        pipeline.setVideoCredits(0);
                    }
                    // 原因必须落到库里：HTTP 401 这类问题只进日志的话，
                    // 人看到的就只有一个 "FAILED"，要自己去抓包才知道是 key 失效还是查询端点写错。
                    pipeline.setLastError(appendTag(pipeline.getLastError(),
                            "[VG] 视频生成失败：" + result.getError()));
                    log.warn("流水线任务[{}]视频生成失败: {}", taskId, result.getError());
                    break;
                default:
                    // QUEUED/RUNNING，保持GENERATING
                    log.info("流水线任务[{}]视频生成中...", taskId);
                    break;
            }
        } catch (Exception e) {
            log.warn("流水线任务[{}]视频状态轮询异常: {}", taskId, e.getMessage());
        }
        return pipelineRepository.save(pipeline);
    }

    /**
     * 重试视频生成（视频失败或未生成时前端调用）
     */
    public ContentPipeline retryVideo(String taskId) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + taskId));

        if ("GENERATING".equals(pipeline.getVideoStatus())) {
            throw new RuntimeException("视频正在生成中，请稍候");
        }
        pipeline.setVideoStatus(null);
        pipeline.setVideoUrl(null);
        pipeline.setVideoTaskId(null);
        triggerVideoGeneration(pipeline);
        return pipelineRepository.save(pipeline);
    }

    /**
     * 驳回当前步骤（需要重新生成）
     */
    public ContentPipeline rejectStep(String taskId, String reviewNote) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + taskId));

        int step = pipeline.getCurrentStep();
        if (step < 1 || step > 5) {
            throw new RuntimeException("当前没有待审核的步骤");
        }

        setStepStatus(pipeline, step, "REJECTED", reviewNote);
        pipeline.setStatus("PENDING"); // 可以重新执行
        return pipelineRepository.save(pipeline);
    }

    /**
     * 用户选择选题（步骤1完成后调用）
     */
    public ContentPipeline selectTopic(String taskId, String selectedTopic) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + taskId));

        if (pipeline.getCurrentStep() != 1 || !"REVIEW".equals(pipeline.getStatus())) {
            throw new RuntimeException("当前不在选题选择阶段");
        }
        if (selectedTopic == null || selectedTopic.isEmpty()) {
            throw new RuntimeException("请选择一个选题");
        }

        // 保存用户选择的选题
        pipeline.setSelectedTopic(selectedTopic);
        // 标记步骤1为已通过（用户已确认）
        setStepStatus(pipeline, 1, "APPROVED", "用户选择：" + selectedTopic);
        // 进入下一步
        pipeline.setStatus("PENDING");
        return pipelineRepository.save(pipeline);
    }

    /**
     * 品牌固定话术：每条短视频文案都必须带这一句，不允许漏。
     *
     * <p>放在服务端而不是让小程序传，是因为「必须」这件事不能依赖前端拼串：
     * PC 后台建的任务、以后别的入口建的任务，都得带上。</p>
     */
    public static final String BRAND_SLOGAN = "LensCabin高端全钛眼镜，高端的体验，工厂直销批发的价格";

    /**
     * 把品牌话术并进文案。已包含就不再追加，避免重发/多次入队时越堆越多。
     */
    public static String withBrandSlogan(String content) {
        String base = content == null ? "" : content.trim();
        // 归一化比较：全角/半角逗号、空格差异都算已包含
        String norm = base.replaceAll("[，,、\\s]", "");
        if (norm.contains(BRAND_SLOGAN.replaceAll("[，,、\\s]", ""))) {
            return base;
        }
        return base.isEmpty() ? BRAND_SLOGAN : base + "\n\n" + BRAND_SLOGAN;
    }

    /** 台账索引：平台 + 账号ID（一平台多账号时按账号区分） */
    private String plLedgerKey(String platform, String accountId) {
        return platform + "|" + (accountId == null ? "" : accountId);
    }

    /** 新建一条发布台账并落库 */
    private AiPublishTask newPublishTask(ContentPipeline pipeline, String platform, String accountId, String accountName,
                                         String title, String content, String videoUrl) {
        AiPublishTask t = new AiPublishTask();
        t.setTaskId(pipeline.getTaskId());
        t.setStoreId(pipeline.getStoreId());
        t.setPlatform(platform);
        t.setAccountId(accountId);
        t.setAccountName(accountName);
        t.setTitle(title.length() > 200 ? title.substring(0, 200) : title);
        t.setDescription(content);
        t.setVideoUrl(videoUrl.length() > 500 ? videoUrl.substring(0, 500) : videoUrl);
        t.setStatus("PENDING");
        t.setResult("待发布");
        return aiPublishTaskRepository.save(t);
    }

    /**
     * 清空指定步骤及后续步骤的产出（内容列表 ⋯ 菜单里的「删除内容」）。
     * 后续步骤依赖前序产出，一并清空并置为 PENDING；删第 1 步时回到选题选择阶段。
     *
     * @param taskId 任务号
     * @param step   步骤号 1-5
     */
    public ContentPipeline clearStep(String taskId, int step) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + taskId));
        if (step < 1 || step > 5) {
            throw new RuntimeException("步骤号不合法: " + step);
        }
        for (int i = step; i <= 5; i++) {
            setStepOutput(pipeline, i, "");
            setStepStatus(pipeline, i, "PENDING", null);
            clearStepTimes(pipeline, i);
        }
        pipeline.setCurrentStep(step);
        pipeline.setStatus(step == 1 ? "REVIEW" : "PENDING");
        pipeline.setLastError(null);
        return pipelineRepository.save(pipeline);
    }

    /**
     * 从步骤1的候选选题里移除某一条（选题列 ⋯ 菜单里的「删除选题」）。
     * 与 selectTopic 同阶段校验：只有处于「步骤1 待审核」时才允许增删选题。
     *
     * @param taskId 任务号
     * @param topic  要移除的选题原文（与前端 plSplitTopics 拆分后的文本一致）
     */
    public ContentPipeline removeTopic(String taskId, String topic) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + taskId));
        if (pipeline.getCurrentStep() != 1 || !"REVIEW".equals(pipeline.getStatus())) {
            throw new RuntimeException("当前不在选题选择阶段，不能删除选题");
        }
        if (topic == null || topic.isEmpty()) {
            throw new RuntimeException("请指定要删除的选题");
        }
        String out = pipeline.getStep1Output() == null ? "" : pipeline.getStep1Output();
        StringBuilder sb = new StringBuilder();
        boolean removed = false;
        for (String line : out.split("\r?\n")) {
            String t = line.replaceAll("^\\s*[-*·]\\s*", "").replace("**", "")
                    .replaceAll("^\\s*(选题|标题)?\\s*\\d+\\s*[.、．:：)]\\s*", "").trim();
            if (t.equals(topic)) {
                removed = true;
                continue;
            }
            sb.append(line).append("\n");
        }
        if (!removed) {
            throw new RuntimeException("未找到该选题: " + topic);
        }
        pipeline.setStep1Output(sb.toString().trim());
        if (topic.equals(pipeline.getSelectedTopic())) {
            pipeline.setSelectedTopic(null);
        }
        return pipelineRepository.save(pipeline);
    }

    /**
     * 重新生成指定步骤（失败重跑 / 人工要求重跑）。
     * 会清空该步及后续所有步骤的输出与状态，然后重新执行该步。
     *
     * @param taskId 任务号
     * @param step   步骤号 1-5；为 null 时表示重跑"当前失败/待执行的下一步"
     */
    /**
     * 软删任务（deleted=1）：列表不再展示，数据保留可恢复。
     * 带门店校验，防止跨门店删除。
     */
    public ContentPipeline deleteTask(String taskId, Long storeId) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + taskId));

        if (storeId != null && pipeline.getStoreId() != null && !storeId.equals(pipeline.getStoreId())) {
            throw new RuntimeException("无权删除其它门店的任务");
        }

        pipeline.setDeleted(1);
        pipeline.setUpdatedAt(java.time.LocalDateTime.now());
        return pipelineRepository.save(pipeline);
    }

    public ContentPipeline regenerate(String taskId, Integer step) {
        return regenerate(taskId, step, null);
    }

    /**
     * 重新生成指定步骤。
     * instruction 非空时表示「人工二次调整重新生成」——调整要求会追加进提示词，
     * AI 在原有产出基础上按指令重写，而不是从零重新发挥。
     */
    public ContentPipeline regenerate(String taskId, Integer step, String instruction) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + taskId));

        if ("RUNNING".equals(pipeline.getStatus())) {
            throw new RuntimeException("任务正在执行中，请稍候");
        }
        int cur = pipeline.getCurrentStep() == null ? 0 : pipeline.getCurrentStep();
        int target = (step == null || step <= 0) ? cur + 1 : step;
        if (target < 1 || target > 5) {
            throw new RuntimeException("没有可重新生成的步骤");
        }
        if (target > 1 && !"FAILED".equals(getStepStatus(pipeline, target - 1))
                && !"APPROVED".equals(getStepStatus(pipeline, target - 1))
                && !"AUTO_APPROVED".equals(getStepStatus(pipeline, target - 1))
                && !"REVIEW".equals(getStepStatus(pipeline, target - 1))
                && !"EDITED".equals(getStepStatus(pipeline, target - 1))) {
            throw new RuntimeException("步骤" + (target - 1) + "尚未完成，不能生成步骤" + target);
        }

        log.info("流水线任务[{}]重新生成步骤{}（原重试次数={}，二次调整指令={}）",
                taskId, target, pipeline.getRetryCount(),
                (instruction == null || instruction.trim().isEmpty()) ? "无" : instruction.trim());
        clearStepsFrom(pipeline, target);
        pipeline.setCurrentStep(target - 1);
        pipeline.setStatus("PENDING");
        pipelineRepository.save(pipeline);
        return executeNextStep(pipeline, instruction);
    }

    /**
     * 补跑第 3 步并原地写回（自动修复用）。
     *
     * <p><b>与 {@link #regenerate} 的唯一关键区别：不清后续步骤。</b>
     * regenerate 会 {@code clearStepsFrom(target)}，把第 4/5 步连同 video 一起抹掉 ——
     * 那是「人工点了重新生成」该有的行为（人知道自己要重来），
     * 但机器后台偷偷补全 tissue 时这么干，会把已经过了人工审核的产物丢掉，
     * 等于是自动化在替人撤销签字。所以这里只覆盖第 3 步自己。
     *
     * <p>生成后 {@code step3_status} 置为 REVIEW 而非 AUTO_APPROVED：机器补的东西必须让人再看一眼，
     * 既省了人「从零重跑」的力气，又不把「机器写的直接发出去」这条口子打开。
     * 流水线的 {@code status} / {@code currentStep} 一律不动 —— 改游标会让后续步骤与已审核状态对不上。
     *
     * @return 已写回的流水线实体（step3Output 为清洗后的新正文）
     */
    public ContentPipeline healStep3(String taskId) {
        return healStep(taskId, 3);
    }

    /**
     * 补全第 4 步（视频脚本）残缺的产物。
     *
     * <p>为什么单独开这个方法：生产 <b>id=22</b> 的 {@code step4_output} 只有 {@code ### ?45+看远\t}
     * （有效字面 5），而 {@code step4_status} 却是 APPROVED —— 残缺的脚本被当成已通过，
     * 于是流水线拿着一句标题去生成视频，从 2026-10-22 起一直卡在 VIDEO_GENERATING。
     * 没有这个入口，这类单子除了改数据库没有任何办法自己恢复。
     */
    public ContentPipeline healStep4(String taskId) {
        return healStep(taskId, 4);
    }

    /**
     * @param step 要重跑的步骤（2~5）
     */
    public ContentPipeline healStep(String taskId, int step) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + taskId));

        if ("RUNNING".equals(pipeline.getStatus())) {
            throw new RuntimeException("任务正在执行中，请稍候");
        }
        String prev = cleanOutput(getStepOutput(pipeline, step - 1));
        if (prev.isEmpty()) {
            throw new RuntimeException("第" + (step - 1) + "步产物为空，无法补全第" + step + "步");
        }

        String input = buildStepInput(pipeline, step);
        String agentType = STEPS[step - 1][2];
        String output = callAgent(agentType, input, pipeline.getStoreId(), pipeline.getUserId(),
                pipeline.getTaskId() + "_heal" + step);

        setStepOutput(pipeline, step, output);
        setStepStatus(pipeline, step, "REVIEW", null);
        pipeline.setUpdatedAt(java.time.LocalDateTime.now());
        log.info("流水线任务[{}]第{}步补全完成：有效字符 {}", taskId, step,
                PipelineCompleteness.effectiveChars(getStepOutput(pipeline, step)));
        return pipelineRepository.save(pipeline);
    }

    /**
     * 人工直接改写某一步的输出（改个错别字不用再跑一次 AI）。
     * 改后该步状态置为 EDITED，后续步骤不受影响。
     */
    public ContentPipeline editStep(String taskId, int step, String content) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + taskId));
        if (step < 1 || step > 5) {
            throw new RuntimeException("步骤不存在: " + step);
        }
        if (content == null || content.trim().isEmpty()) {
            throw new RuntimeException("内容不能为空");
        }
        setStepOutput(pipeline, step, content);
        setStepStatus(pipeline, step, "EDITED", "人工编辑");
        // 改的是最后一步时，同步刷新最终正文
        if (step == 5 && (pipeline.getFinalContent() != null && !pipeline.getFinalContent().isEmpty())) {
            pipeline.setFinalContent(pipeline.getStep5Output());
        }
        log.info("流水线任务[{}]步骤{}被人工改写", taskId, step);
        return pipelineRepository.save(pipeline);
    }

    /** 读取某步骤状态 */
    private String getStepStatus(ContentPipeline pipeline, int step) {
        switch (step) {
            case 1: return pipeline.getStep1Status();
            case 2: return pipeline.getStep2Status();
            case 3: return pipeline.getStep3Status();
            case 4: return pipeline.getStep4Status();
            case 5: return pipeline.getStep5Status();
            default: return null;
        }
    }

    /**
     * 最终审核通过并发布
     */
    public ContentPipeline finalApprove(String taskId) {
        return finalApprove(taskId, null);
    }

    /**
     * 最终审核通过并发布。
     * 这是「生产 → 审核 → 发布」的最后一道闸：审核通过后必须真的产生发布出口。
     * ① 账号源 = 个人账号绑定（lc_platform_account，含多账户 accountKey），蚁小二不再参与
     * ② 为每个「目标平台 × 账号」在 lc_ai_publish_task 建一条 PENDING 台账
     * ③ 交给 /opt/lenscabin-ai-publisher 轮询执行（上传 → 停在发布前 → 确认后点发布）
     * ④ 流水线 publish_status 只记 DISPATCHED；真发出去了由发布器回填 PUBLISHED/PARTIAL/FAILED
     *
     * @param platforms 目标平台中文名列表；为空时自动取工厂店已绑个人账号的全部平台
     */
    public ContentPipeline finalApprove(String taskId, List<String> platforms) {
        return finalApprove(taskId, platforms, null);
    }

    /**
     * @param selectedAccounts 平台→本次要发的账号ID列表；为 null 或不含该平台时，表示该平台全部账号都发
     */
    public ContentPipeline finalApprove(String taskId, List<String> platforms, Map<String, List<String>> selectedAccounts) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + taskId));

        if (!"COMPLETED".equals(pipeline.getStatus())) {
            throw new RuntimeException("任务尚未完成，不能最终审核");
        }

        // ① 账号源（2026-10-10 统一）：个人账号绑定 lc_platform_account，含多账户 accountKey。
        //    蚁小二账号体系不再参与自动发布。
        Map<String, List<Map<String, String>>> accountList = personalAccounts(pipeline.getStoreId());

        // 目标平台：入参 → 该门店已绑个人账号的平台
        List<String> targets = new ArrayList<>();
        if (platforms != null) {
            for (String p : platforms) {
                if (p != null && !p.trim().isEmpty() && !targets.contains(p.trim())) {
                    targets.add(p.trim());
                }
            }
        }
        if (targets.isEmpty()) {
            for (String k : accountList.keySet()) {
                if (k != null && !k.trim().isEmpty() && !targets.contains(k.trim())) targets.add(k.trim());
            }
        }

        // ② 发布素材（标题 / 正文 / 视频）
        String title = extractPublishTitle(pipeline);
        String content = cleanOutput(pipeline.getStep3Output());
        if (content == null || content.isEmpty()) content = cleanOutput(pipeline.getFinalContent());
        // 每条视频文案都必须带品牌话术，这里是发布出去的最后一道口子，兜住所有入口
        content = withBrandSlogan(content);
        String videoUrl = pipeline.getVideoUrl() != null ? pipeline.getVideoUrl() : "";

        // ③ 逐「平台 × 账号」建台账（一平台可绑多账号，每个账号落一条；accountId 存 accountKey，
        //    与发布器 db.py 的 account_id 对齐 —— 发布器按它取该账号的登录态）
        Map<String, AiPublishTask> ledger = new LinkedHashMap<>();
        for (String p : targets) {
            List<Map<String, String>> accs = accountList.getOrDefault(p, Collections.emptyList());
            if (accs.isEmpty()) {
                // 该平台没绑账号：落一条台账并直接标 FAILED。
                // 不能留 PENDING —— 发布器会去捡，捡到一条没有账号的任务只会产生无意义的失败。
                AiPublishTask t = newPublishTask(pipeline, p, "", "", title, content, videoUrl);
                t.setStatus("FAILED");
                t.setResult("该平台未绑定个人账号，跳过发布（请先在分发页扫码绑定）");
                aiPublishTaskRepository.save(t);
                ledger.put(plLedgerKey(p, ""), t);
                continue;
            }
            for (Map<String, String> acc : accs) {
                String aid = acc.get("id") == null ? "" : acc.get("id");
                String aname = acc.get("name") == null ? "" : acc.get("name");
                if (selectedAccounts != null && selectedAccounts.containsKey(p)
                        && !selectedAccounts.get(p).contains(aid)) {
                    continue; // 发布时用户取消勾选了该账号
                }
                ledger.put(plLedgerKey(p, aid), newPublishTask(pipeline, p, aid, aname, title, content, videoUrl));
            }
        }

        // ④ 派发（2026-10-10 统一）：不再同步调蚁小二，改为把台账置 PENDING 交给
        //    /opt/lenscabin-ai-publisher 轮询执行。这里只如实记「已派发」，
        //    真正的成功/失败由发布器执行完回填（release 侧 sync_pipeline）。
        //    ⚠ 规矩：没真发出去之前，绝不能把状态记成 PUBLISHED。
        List<Map<String, Object>> items = new ArrayList<>();
        int dispatched = 0;
        for (AiPublishTask t : ledger.values()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("platform", t.getPlatform());
            item.put("accountId", t.getAccountId() == null ? "" : t.getAccountId());
            if (t.getAccountId() == null || t.getAccountId().isEmpty()) {
                // ③ 里已记失败（该平台没绑账号），照实回显，不派发
                item.put("status", "FAILED");
                item.put("message", "该平台未绑定个人账号，跳过发布");
                items.add(item);
                continue;
            }
            t.setStatus("PENDING");
            t.setResult("已派发给发布器，等待执行");
            aiPublishTaskRepository.save(t);
            item.put("status", "DISPATCHED");
            item.put("message", "已派发给发布器（" + t.getPlatform() + "），等待执行");
            items.add(item);
            dispatched++;
        }
        if (ledger.isEmpty()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("platform", "");
            item.put("status", "NO_PLATFORM");
            item.put("message", "该门店没有绑定任何可自动发布的个人账号，本次只完成审核");
            items.add(item);
        }

        // ⑤ 回填流水线发布字段（只记"已派发"，绝不谎报成功）
        String publishStatus;
        if (dispatched == 0) {
            // 没选平台 / 账号一个都没勾 / 平台都没绑账号 → 没有出口，如实记 NO_PLATFORM
            publishStatus = "NO_PLATFORM";
        } else {
            publishStatus = "DISPATCHED";
        }
        try {
            pipeline.setPublishResult(OM.writeValueAsString(items));
        } catch (Exception e) {
            pipeline.setPublishResult("[]");
        }
        pipeline.setPublishStatus(publishStatus);
        // publishPlatforms 保持不动：真发出去之后由发布器回填，避免这里清掉历史真实结果
        log.info("流水线[{}]最终审核通过，目标{}个平台/派发{}条台账，publishStatus={}",
                taskId, targets.size(), dispatched, publishStatus);
        return pipelineRepository.save(pipeline);
    }

    /**
     * 发布账号源（2026-10-10 统一到个人账号体系）。
     * 取该门店 lc_platform_account 中 ACTIVE 的账号，按平台聚合；只保留已接入自动发布通道的平台
     * （以 {@link AiSimulatePublishService#PLATFORM_CODE} 为准），避免列出没有发布通道的平台。
     *
     * @return 中文平台名 → [{id=accountKey, name=备注名}]
     */
    private Map<String, List<Map<String, String>>> personalAccounts(Long storeId) {
        Map<String, List<Map<String, String>>> map = new LinkedHashMap<>();
        try {
            for (PlatformAccount a : platformAccountRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, "ACTIVE")) {
                String cn = null;
                for (Map.Entry<String, String> e : AiSimulatePublishService.PLATFORM_CODE.entrySet()) {
                    if (e.getValue().equals(a.getPlatform())) { cn = e.getKey(); break; }
                }
                if (cn == null) continue;
                String key = (a.getAccountKey() == null || a.getAccountKey().trim().isEmpty())
                        ? "default" : a.getAccountKey().trim();
                // default 一律剔除，不看登录态新旧：它落在 profiles/<平台>_userdata 这个
                // 共享单例目录上，两个店主绑了会静默互相覆盖。店主自己的号只认小程序扫码
                // 生成的 accountKey（s<storeId>_<平台>_<36进制时间戳>）。
                if ("default".equals(key)) {
                    continue;
                }
                // 登录态超过 7 天就作废（与 PC 侧 loginState=VALID 的口径一致）。
                // 已过期的账号派发出去只会拿到「浏览器未登录」，不该占一条台账去污染队列。
                if (a.getLastActiveAt() == null
                        || a.getLastActiveAt().isBefore(LocalDateTime.now().minusDays(7))) {
                    continue;
                }
                String name = a.getAccountName();
                if (name == null || name.trim().isEmpty()) {
                    name = "default".equals(key) ? (cn + "主号") : (cn + "（" + key + "）");
                }
                Map<String, String> m = new LinkedHashMap<>();
                m.put("id", key);
                m.put("name", name);
                map.computeIfAbsent(cn, k -> new ArrayList<>()).add(m);
            }
        } catch (Exception e) {
            log.warn("读取门店[{}]个人账号绑定失败: {}", storeId, e.getMessage());
        }
        return map;
    }

    /** 发布标题：取步骤2（标题生成）的第一条，去掉序号前缀 */
    private String extractPublishTitle(ContentPipeline pipeline) {
        String raw = cleanOutput(pipeline.getStep2Output());
        if (raw.isEmpty()) raw = pipeline.getTitle() != null ? pipeline.getTitle() : "";
        if (raw.isEmpty()) return "未命名内容";
        String first = raw.split("\\n")[0].trim();
        // 只剥「1.」「2、」「3)」这种带编号符号的前缀。
        // 不能裸剥数字 —— 商品名本身就是「型号 编号」（如 1807 C7-1），裸剥会把型号吃掉。
        first = first.replaceAll("^\\d+\\s*[.、．)）]\\s*", "").trim();
        return first.isEmpty() ? raw.split("\\n")[0].trim() : first;
    }

    /**
     * 执行下一步
     */
    private ContentPipeline executeNextStep(ContentPipeline pipeline) {
        return executeNextStep(pipeline, null);
    }

    /**
     * 执行下一步。instruction 为人工二次调整指令，非空时追加进该步提示词末尾。
     */
    private ContentPipeline executeNextStep(ContentPipeline pipeline, String instruction) {
        int nextStep = pipeline.getCurrentStep() + 1;
        if (nextStep > 5) {
            throw new RuntimeException("所有步骤已完成");
        }

        pipeline.setStatus("RUNNING");
        pipeline.setCurrentStep(nextStep);
        markStepStarted(pipeline, nextStep);
        pipelineRepository.save(pipeline);

        try {
            // 构建输入（带人工二次调整指令时一并写入，便于在生成过程里回看）
            String input = buildStepInput(pipeline, nextStep, instruction);
            setStepInput(pipeline, nextStep, input);

            // 调用AI
            String agentType = STEPS[nextStep - 1][2];
            String output = callAgent(agentType, input, pipeline.getStoreId(), pipeline.getUserId(),
                    pipeline.getTaskId() + "_" + nextStep);

            // 保存输出（setStepOutput 内部已清洗思维链）
            setStepOutput(pipeline, nextStep, output);
            setStepStatus(pipeline, nextStep, "REVIEW", null);
            markStepCompleted(pipeline, nextStep);
            pipeline.setStatus("REVIEW");
            clearError(pipeline);

            log.info("流水线任务[{}]步骤{}完成: {}", pipeline.getTaskId(), nextStep, STEPS[nextStep - 1][1]);
            return pipelineRepository.save(pipeline);

        } catch (Exception e) {
            log.error("流水线任务[{}]步骤{}失败: {}", pipeline.getTaskId(), nextStep, e.getMessage());
            // 失败：标记该步 FAILED + 清理后续步骤残留 + 记录错误与重试次数，可一键重跑
            markStepFailed(pipeline, nextStep, e.getMessage());
            return pipelineRepository.save(pipeline);
        }
    }

    /**
     * 全自动执行所有步骤（最后审核模式）
     */
    private ContentPipeline executeAllSteps(ContentPipeline pipeline) {
        pipeline.setStatus("RUNNING");
        pipelineRepository.save(pipeline);

        try {
            for (int step = 1; step <= 5; step++) {
                pipeline.setCurrentStep(step);
                markStepStarted(pipeline, step);

                // 构建输入
                String input = buildStepInput(pipeline, step);
                setStepInput(pipeline, step, input);

                // 调用AI
                String agentType = STEPS[step - 1][2];
                String output = callAgent(agentType, input, pipeline.getStoreId(), pipeline.getUserId(),
                        pipeline.getTaskId() + "_" + step);

                // 保存输出
                setStepOutput(pipeline, step, output);
                setStepStatus(pipeline, step, "AUTO_APPROVED", null);
                markStepCompleted(pipeline, step);

                log.info("流水线任务[{}]自动步骤{}完成: {}", pipeline.getTaskId(), step, STEPS[step - 1][1]);
                pipelineRepository.save(pipeline);
            }

            // 所有步骤完成，进入最后审核
            pipeline.setCurrentStep(6);
            pipeline.setPublishStatus("REVIEW");
            clearError(pipeline);
            // 触发视频生成（最后审核模式同样自动出片）
            triggerVideoGeneration(pipeline);
            return pipelineRepository.save(pipeline);

        } catch (Exception e) {
            log.error("流水线任务[{}]全自动执行失败: {}", pipeline.getTaskId(), e.getMessage());
            // 记录失败发生在哪一步，并清理其后步骤的残留
            int failedStep = Math.min(Math.max(pipeline.getCurrentStep() == null ? 1 : pipeline.getCurrentStep(), 1), 5);
            markStepFailed(pipeline, failedStep, e.getMessage());
            return pipelineRepository.save(pipeline);
        }
    }

    /**
     * 构建步骤输入
     */
    private String buildStepInput(ContentPipeline pipeline, int step) {
        return buildStepInput(pipeline, step, null);
    }

    /**
     * 构建步骤输入（支持人工二次调整指令）。
     * instruction 非空时，把调整要求追加到提示词末尾，让 AI 在原有产出基础上按要求重写，
     * 而不是从零重新发挥——这是「二次调整重新生成」与普通重新生成的唯一区别。
     */
    private String buildStepInput(ContentPipeline pipeline, int step, String instruction) {
        // 用 title（原始需求）而不是 step1Input——后者在第1步执行后已被覆盖成完整提示词，
        // 直接复用会导致提示词嵌套，模型跑偏。
        String userInput = pipeline.getTitle();
        if (userInput == null || userInput.isEmpty()) userInput = pipeline.getStep1Input();
        String body;
        if (step == 1) {
            body = "请为以下产品需求生成5个内容选题，编号为选题1-5。每个选题必须包含：选题标题、内容方向、内容框架、适合平台、传播亮点。5个选题要有明显差异化，覆盖不同内容类型（如场景种草、知识科普、情感共鸣、测评对比、时尚搭配等）。直接输出5个完整选题，不要提问，不要输出思考过程。注意：整体控制在500字以内，每个选题精炼为2-3行，不要长篇大论。\n\n产品需求：" + userInput;
        } else if (step == 2) {
            String topics = cleanOutput(pipeline.getStep1Output());
            String selected = pipeline.getSelectedTopic();
            // 如果有用户选择的选题，聚焦该选题生成标题
            String focus = (selected != null && !selected.isEmpty())
                    ? "用户已选择以下选题，请重点围绕它生成标题：\n" + selected + "\n\n（其他4个选题可以各生成1个备选标题）"
                    : "请为以下选题生成爆款标题";
            body = "请根据以下内容选题，生成5个高点击率爆款标题，标题要吸引眼球、包含关键词、符合平台风格。直接输出标题列表，不要提问。注意：每个标题不超过25字，整体控制在200字以内。\n\n" + focus + "\n\n全部选题：\n" + topics;
        } else if (step == 3) {
            String titles = cleanOutput(pipeline.getStep2Output());
            String selected = pipeline.getSelectedTopic();
            String focus = (selected != null && !selected.isEmpty())
                    ? "用户已选择这个选题，请围绕它创作：\n" + selected
                    : "请从以下标题中选择最合适的一个进行创作";
            body = "请根据以下标题和产品需求，创作一篇小红书种草文案，包含吸引人的开头、详细的产品介绍、使用场景、真实感受、互动引导和相关标签。文案要生动具体，有代入感。直接输出完整文案，不要提问。注意：整体控制在400字以内，精炼有重点，不要凑字数。\n\n产品需求：" + userInput + "\n\n" + focus + "\n\n备选标题：\n" + titles;
        } else if (step == 4) {
            String content = cleanOutput(pipeline.getStep3Output());
            body = "请根据以下种草文案，生成一个60秒短视频拍摄脚本，包含分镜序号、时长、画面描述、台词/旁白、字幕、背景音乐建议、拍摄技巧。脚本要可直接用于拍摄，节奏紧凑有吸引力。直接输出完整脚本，不要提问。注意：整体控制在400字以内，分镜精简为4-6个。\n\n种草文案：\n" + content;
        } else {
            String content = cleanOutput(pipeline.getStep3Output());
            String videoScript = cleanOutput(pipeline.getStep4Output());
            body = "请根据以下种草文案和短视频脚本，给出专业的发布优化建议，包括：1.最佳发布时间（分平台）；2.平台选择策略（小红书/抖音/视频号/公众号）；3.标签和话题建议；4.互动引导话术；5.封面图设计建议；6.投流建议。建议要具体可执行。直接输出优化建议，不要提问。注意：整体控制在400字以内，每条建议精炼为1-2句。\n\n种草文案：\n" + content + "\n\n短视频脚本：\n" + videoScript;
        }
        String base = ROLE_PREFIX + body;
        if (instruction != null && !instruction.trim().isEmpty()) {
            base += "\n\n【人工二次调整要求（必须严格满足）】\n" + instruction.trim()
                  + "\n\n请在你原本要输出的内容基础上，严格按上述调整要求重新生成；"
                  + "保持原有的格式与结构要求，未涉及的部分保留原意，不要推倒重来。";
        }
        return base;
    }

    /**
     * 清理输出内容，移除<think>标签和多余的思考内容。
     * 若正式输出为空但<think>内含内容（模型把正文写进思考块），提取think内内容兜底。
     */
    private String cleanOutput(String output) {
        if (output == null) return "";
        String raw = output;

        // 1) 移除成对的思考块：<think>…</think> / <thinking>…</thinking>（大小写不敏感）
        String cleaned = raw
                .replaceAll("(?is)<\\s*think\\s*>[\\s\\S]*?<\\s*/\\s*think\\s*>", "")
                .replaceAll("(?is)<\\s*thinking\\s*>[\\s\\S]*?<\\s*/\\s*thinking\\s*>", "");
        // 2) 移除未闭合的思考块（模型被截断）：从 <think> 一直到结尾
        cleaned = cleaned.replaceAll("(?is)<\\s*think(ing)?\\s*>[\\s\\S]*$", "");
        // 3) 兜底：残留的孤立标签
        cleaned = cleaned.replaceAll("(?i)</?\\s*think(ing)?\\s*>", "");

        cleaned = collapseBlank(cleaned.trim());
        if (!cleaned.isEmpty()) return cleaned;

        // 4) 正文全被写进思考块：提取 think 内容兜底，去掉开头的思考引导句
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?is)<\\s*think(ing)?\\s*>([\\s\\S]*?)(<\\s*/\\s*think(ing)?\\s*>|$)")
                .matcher(raw);
        if (m.find()) {
            String inner = collapseBlank(m.group(2).trim());
            if (!inner.isEmpty()) {
                // 去掉"用户需要我…""现在我需要…""让我…""好的，我…"等思考引导句
                String[] markers = {"**选题", "**标题", "**正文", "选题1", "标题1", "1.", "1、", "# ", "【", "今天", "这款", "眼镜"};
                int cut = -1;
                for (String mk : markers) {
                    int idx = inner.indexOf(mk);
                    if (idx > 0 && (cut == -1 || idx < cut)) cut = idx;
                }
                if (cut > 0) inner = inner.substring(cut).trim();
                return inner;
            }
        }
        return "";
    }

    /** 连续空行压成一行，去掉行尾空格 */
    private String collapseBlank(String s) {
        if (s == null) return "";
        return s.replaceAll("[ \\t]+\\n", "\n").replaceAll("\\n{3,}", "\n\n").trim();
    }

    /**
     * 调用AI Agent（带步骤级重试，应对OmniRoute间歇性限流）
     */
    private String callAgent(String agentType, String input, Long storeId, Long userId, String sessionId) {
        AgentPlugin agent = pluginRegistry.getPlugin(agentType);
        if (agent == null) {
            throw new RuntimeException("Agent不存在: " + agentType);
        }

        // 步骤级重试：3次，间隔10s/20s/30s（ModelRouterService内部还有5次重试，这里再兜底）
        Exception lastException = null;
        for (int retry = 1; retry <= 3; retry++) {
            try {
                AgentRequest request = new AgentRequest();
                request.setAgentType(agentType);
                request.setUserInput(input);
                request.setStoreId(storeId);
                request.setUserId(userId);
                request.setSessionId(sessionId + "_r" + retry);
                request.setHistory(new ArrayList<>());
                request.setMaxTokens(600);
                // 流水线步骤间传递AI输出，跳过边界校验（用户直接输入仍会校验）
                request.setSkipBoundaryCheck(true);

                AgentResponse response = agent.handle(request);
                if (!response.isSuccess()) {
                    throw new RuntimeException("AI调用失败: " + response.getMessage());
                }
                String output = response.getMessage();
                if (output == null || output.trim().isEmpty()) {
                    throw new RuntimeException("AI模型返回为空");
                }
                return output;
            } catch (Exception e) {
                lastException = e;
                log.warn("步骤AI调用失败(重试{}/3): {}", retry, e.getMessage());
                if (retry < 3) {
                    long waitMs = retry * 10000L; // 10s, 20s
                    log.info("等待{}ms后重试步骤AI调用...", waitMs);
                    try {
                        Thread.sleep(waitMs);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw new RuntimeException("线程中断", ie);
                    }
                }
            }
        }
        throw new RuntimeException("AI调用3次重试均失败: " + lastException.getMessage());
    }

    /** 步骤开始执行：记录 started 时间戳（重跑会覆盖旧值） */
    private void markStepStarted(ContentPipeline pipeline, int step) {
        LocalDateTime now = LocalDateTime.now();
        switch (step) {
            case 1: pipeline.setStep1StartedAt(now); break;
            case 2: pipeline.setStep2StartedAt(now); break;
            case 3: pipeline.setStep3StartedAt(now); break;
            case 4: pipeline.setStep4StartedAt(now); break;
            case 5: pipeline.setStep5StartedAt(now); break;
        }
    }

    /** 步骤产出落库：记录 completed 时间戳（失败时保持 NULL，不伪造完成时间） */
    private void markStepCompleted(ContentPipeline pipeline, int step) {
        LocalDateTime now = LocalDateTime.now();
        switch (step) {
            case 1: pipeline.setStep1CompletedAt(now); break;
            case 2: pipeline.setStep2CompletedAt(now); break;
            case 3: pipeline.setStep3CompletedAt(now); break;
            case 4: pipeline.setStep4CompletedAt(now); break;
            case 5: pipeline.setStep5CompletedAt(now); break;
        }
    }

    /** 清空步骤时间戳（与清空输出/状态配套，防止重跑后残留旧耗时） */
    private void clearStepTimes(ContentPipeline pipeline, int step) {
        switch (step) {
            case 1: pipeline.setStep1StartedAt(null); pipeline.setStep1CompletedAt(null); break;
            case 2: pipeline.setStep2StartedAt(null); pipeline.setStep2CompletedAt(null); break;
            case 3: pipeline.setStep3StartedAt(null); pipeline.setStep3CompletedAt(null); break;
            case 4: pipeline.setStep4StartedAt(null); pipeline.setStep4CompletedAt(null); break;
            case 5: pipeline.setStep5StartedAt(null); pipeline.setStep5CompletedAt(null); break;
        }
    }

    // 辅助方法：设置步骤状态
    private void setStepStatus(ContentPipeline pipeline, int step, String status, String reviewNote) {
        switch (step) {
            case 1:
                pipeline.setStep1Status(status);
                if (reviewNote != null) pipeline.setStep1ReviewNote(reviewNote);
                break;
            case 2:
                pipeline.setStep2Status(status);
                if (reviewNote != null) pipeline.setStep2ReviewNote(reviewNote);
                break;
            case 3:
                pipeline.setStep3Status(status);
                if (reviewNote != null) pipeline.setStep3ReviewNote(reviewNote);
                break;
            case 4:
                pipeline.setStep4Status(status);
                if (reviewNote != null) pipeline.setStep4ReviewNote(reviewNote);
                break;
            case 5:
                pipeline.setStep5Status(status);
                if (reviewNote != null) pipeline.setStep5ReviewNote(reviewNote);
                break;
        }
    }

    // 辅助方法：设置步骤输入
    private void setStepInput(ContentPipeline pipeline, int step, String input) {
        switch (step) {
            case 1: pipeline.setStep1Input(input); break;
            case 2: pipeline.setStep2Input(input); break;
            case 3: pipeline.setStep3Input(input); break;
            case 4: pipeline.setStep4Input(input); break;
            case 5: pipeline.setStep5Input(input); break;
        }
    }

    // 辅助方法：设置步骤输出（入口统一清洗思维链，保证库里存的永远是干净正文）
    private void setStepOutput(ContentPipeline pipeline, int step, String output) {
        String cleaned = cleanOutput(output);
        switch (step) {
            case 1: pipeline.setStep1Output(cleaned); break;
            case 2: pipeline.setStep2Output(cleaned); break;
            case 3: pipeline.setStep3Output(cleaned); break;
            case 4: pipeline.setStep4Output(cleaned); break;
            case 5: pipeline.setStep5Output(cleaned); break;
        }
        // T4 阶段 A（docs/T4内容facts溯源_设计稿_v1.md）：step2/step3 产出做确定性事实核验，
        // 结果写 facts_audit（matched/unsourced/contradicted 三态 JSON）。
        // 开关 facts.audit.enabled 默认关——上线=改配置开，回滚=改配置关，不动代码。
        if ((step == 2 || step == 3) && factAuditEnabled) {
            factAuditService.auditStep(pipeline, step, cleaned);
        }
    }

    /**
     * 清空某步骤之后（含该步骤）的所有残留状态/输出/输入。
     * 用于失败后重跑：避免留下"step2=FAILED 但 step3=REVIEW"这类脏状态。
     * @param fromStep 需要清空的起始步骤；传 0 表示从步骤1开始全清
     */
    private void clearStepsFrom(ContentPipeline pipeline, int fromStep) {
        for (int s = Math.max(fromStep, 1); s <= 5; s++) {
            setStepOutput(pipeline, s, null);
            setStepInput(pipeline, s, null);
            setStepStatus(pipeline, s, "PENDING", "");
            clearStepTimes(pipeline, s);
        }
    }

    /**
     * 步骤执行失败统一处理：标记失败、清理下游残留、记录错误与重试次数
     */
    private void markStepFailed(ContentPipeline pipeline, int step, String error) {
        String err = (error == null || error.isEmpty()) ? "未知错误" : error;
        if (err.length() > 400) err = err.substring(0, 400);
        setStepStatus(pipeline, step, "FAILED", err);
        clearStepsFrom(pipeline, step + 1);
        pipeline.setCurrentStep(step - 1);
        pipeline.setStatus("FAILED");
        pipeline.setRetryCount((pipeline.getRetryCount() == null ? 0 : pipeline.getRetryCount()) + 1);
        pipeline.setLastError("步骤" + step + "（" + STEP_LABELS[step - 1] + "）失败：" + err);
    }

    /** 步骤成功：清理上一次的错误标记 */
    private void clearError(ContentPipeline pipeline) {
        pipeline.setLastError(null);
    }

    // 辅助方法：获取步骤输出
    private String getStepOutput(ContentPipeline pipeline, int step) {
        switch (step) {
            case 1: return pipeline.getStep1Output();
            case 2: return pipeline.getStep2Output();
            case 3: return pipeline.getStep3Output();
            case 4: return pipeline.getStep4Output();
            case 5: return pipeline.getStep5Output();
            default: return null;
        }
    }

    /**
     * 往 last_error 尾部追加一条记录，超长保留最近的。
     *
     * <p>列宽 500，旧内容会被新的顶掉 —— 这是有意的：这一列是「最近一次发生了什么」，
     * 不是审计流水，留着三个月前的失败原因只会把真正要看的那条挤出屏幕。
     */
    static String appendTag(String current, String tag) {
        String t = tag == null ? "" : tag.trim();
        if (t.isEmpty()) return current;
        String merged = (current == null || current.isEmpty()) ? t : current + " " + t;
        return merged.length() > 500 ? merged.substring(merged.length() - 500) : merged;
    }

    /** 摘掉某一类标签（如 "[VG]"）连同其后的说明文字，其余标签保留 */
    static String clearTag(String current, String tagPrefix) {
        if (current == null || current.isEmpty()) return current;
        String cleaned = current
                .replaceAll(java.util.regex.Pattern.quote(tagPrefix) + "[^\\[]*", "")
                .replaceAll("\\s{2,}", " ")
                .trim();
        return cleaned.isEmpty() ? null : cleaned;
    }

    /**
     * 定时发布扫描器专用：取数据 + 直接走 finalApprove（与人工最终审核同链路）。
     * 与 finalApprove(taskId) 区别：本方法只针对 publish_status=PUBLISH_READY + scheduled_at 已经到点的任务，
     * 会重新检查该任务的状态处于 COMPLETED，缺失则报错（防止重复触发与不一致）。
     */
    public ContentPipeline publishScheduledTask(String taskId) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("定时发布任务不存在: " + taskId));
        if (!"PUBLISH_READY".equals(pipeline.getPublishStatus())) {
            throw new RuntimeException("任务不在 PUBLISH_READY 状态，当前=" + pipeline.getPublishStatus());
        }
        if (!"COMPLETED".equals(pipeline.getStatus())) {
            throw new RuntimeException("流水线尚未 COMPLETED，当前=" + pipeline.getStatus());
        }
        return finalApprove(taskId);
    }
}

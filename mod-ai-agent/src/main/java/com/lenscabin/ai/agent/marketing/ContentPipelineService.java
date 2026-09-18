package com.lenscabin.ai.agent.marketing;

import com.lenscabin.ai.core.AgentPlugin;
import com.lenscabin.ai.core.AgentPluginRegistry;
import com.lenscabin.ai.core.AgentRequest;
import com.lenscabin.ai.core.AgentResponse;
import com.lenscabin.ai.service.VideoGenerationService;
import com.lenscabin.common.entity.ContentPipeline;
import com.lenscabin.common.repository.ContentPipelineRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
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

    // 5个步骤的配置
    private static final String[][] STEPS = {
            {"creative_ideas", "选题策划", "MARKETING_CREATIVE_IDEAS"},
            {"viral_title", "标题生成", "MARKETING_VIRAL_TITLE"},
            {"social_content", "正文创作", "MARKETING_SOCIAL_CONTENT"},
            {"video_script", "视频脚本", "MARKETING_VIDEO_SCRIPT"},
            {"marketing_psychology", "发布优化", "MARKETING_MARKETING_PSYCHOLOGY"}
    };

    /**
     * 创建任务
     */
    public ContentPipeline createTask(String title, String mode, Long storeId, Long userId) {
        return createTask(title, mode, storeId, userId, null);
    }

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
        try {
            if (!"SUCCESS".equals(pipeline.getVideoStatus())) {
                String script = cleanOutput(pipeline.getStep4Output());
                String content = cleanOutput(pipeline.getStep3Output());
                String title = pipeline.getTitle();

                String videoPrompt = "请根据以下产品信息和短视频脚本，生成一支产品种草短视频。"
                        + "\n\n产品需求：" + title
                        + "\n\n种草文案：\n" + content
                        + "\n\n拍摄脚本：\n" + script
                        + "\n\n要求：画面真实自然、节奏明快，突出产品使用场景和核心卖点，适合抖音/小红书等短视频平台投放。";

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

                // 提交视频生成任务
                String taskId = videoGenService.submitGeneration(videoPrompt, imageUrls, 10, "9:16");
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
            log.error("流水线任务[{}]视频生成触发失败: {}", pipeline.getTaskId(), e.getMessage());
            pipeline.setVideoStatus("FAILED");
            pipeline.setStatus("COMPLETED");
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
                    log.info("流水线任务[{}]视频生成成功并转存: {}", taskId, permanentUrl);
                    break;
                case "FAILED":
                    pipeline.setVideoStatus("FAILED");
                    pipeline.setStatus("COMPLETED");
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
     * 最终审核通过并发布
     */
    public ContentPipeline finalApprove(String taskId) {
        ContentPipeline pipeline = pipelineRepository.findByTaskId(taskId)
                .orElseThrow(() -> new RuntimeException("任务不存在: " + taskId));

        if (!"COMPLETED".equals(pipeline.getStatus())) {
            throw new RuntimeException("任务尚未完成，不能最终审核");
        }

        pipeline.setPublishStatus("PUBLISHED");
        pipeline.setStatus("PUBLISHED");
        return pipelineRepository.save(pipeline);
    }

    /**
     * 执行下一步
     */
    private ContentPipeline executeNextStep(ContentPipeline pipeline) {
        int nextStep = pipeline.getCurrentStep() + 1;
        if (nextStep > 5) {
            throw new RuntimeException("所有步骤已完成");
        }

        pipeline.setStatus("RUNNING");
        pipeline.setCurrentStep(nextStep);
        pipelineRepository.save(pipeline);

        try {
            // 构建输入
            String input = buildStepInput(pipeline, nextStep);
            setStepInput(pipeline, nextStep, input);

            // 调用AI
            String agentType = STEPS[nextStep - 1][2];
            String output = callAgent(agentType, input, pipeline.getStoreId(), pipeline.getUserId(),
                    pipeline.getTaskId() + "_" + nextStep);

            // 保存输出
            setStepOutput(pipeline, nextStep, output);
            setStepStatus(pipeline, nextStep, "REVIEW", null);
            pipeline.setStatus("REVIEW");

            log.info("流水线任务[{}]步骤{}完成: {}", pipeline.getTaskId(), nextStep, STEPS[nextStep - 1][1]);
            return pipelineRepository.save(pipeline);

        } catch (Exception e) {
            log.error("流水线任务[{}]步骤{}失败: {}", pipeline.getTaskId(), nextStep, e.getMessage());
            setStepStatus(pipeline, nextStep, "FAILED", e.getMessage());
            // 失败后currentStep回退，状态改为PENDING，用户可以重新执行
            pipeline.setCurrentStep(nextStep - 1);
            pipeline.setStatus("PENDING");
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

                log.info("流水线任务[{}]自动步骤{}完成: {}", pipeline.getTaskId(), step, STEPS[step - 1][1]);
                pipelineRepository.save(pipeline);
            }

            // 所有步骤完成，进入最后审核
            pipeline.setCurrentStep(6);
            pipeline.setPublishStatus("REVIEW");
            // 触发视频生成（最后审核模式同样自动出片）
            triggerVideoGeneration(pipeline);
            return pipelineRepository.save(pipeline);

        } catch (Exception e) {
            log.error("流水线任务[{}]全自动执行失败: {}", pipeline.getTaskId(), e.getMessage());
            pipeline.setStatus("FAILED");
            return pipelineRepository.save(pipeline);
        }
    }

    /**
     * 构建步骤输入
     */
    private String buildStepInput(ContentPipeline pipeline, int step) {
        String userInput = pipeline.getStep1Input();
        if (step == 1) {
            return "请为以下产品需求生成5个内容选题，编号为选题1-5。每个选题必须包含：选题标题、内容方向、内容框架、适合平台、传播亮点。5个选题要有明显差异化，覆盖不同内容类型（如场景种草、知识科普、情感共鸣、测评对比、时尚搭配等）。直接输出5个完整选题，不要提问，不要输出思考过程。注意：整体控制在500字以内，每个选题精炼为2-3行，不要长篇大论。\n\n产品需求：" + userInput;
        } else if (step == 2) {
            String topics = cleanOutput(pipeline.getStep1Output());
            String selected = pipeline.getSelectedTopic();
            // 如果有用户选择的选题，聚焦该选题生成标题
            String focus = (selected != null && !selected.isEmpty())
                    ? "用户已选择以下选题，请重点围绕它生成标题：\n" + selected + "\n\n（其他4个选题可以各生成1个备选标题）"
                    : "请为以下选题生成爆款标题";
            return "请根据以下内容选题，生成5个高点击率爆款标题，标题要吸引眼球、包含关键词、符合平台风格。直接输出标题列表，不要提问。注意：每个标题不超过25字，整体控制在200字以内。\n\n" + focus + "\n\n全部选题：\n" + topics;
        } else if (step == 3) {
            String titles = cleanOutput(pipeline.getStep2Output());
            String selected = pipeline.getSelectedTopic();
            String focus = (selected != null && !selected.isEmpty())
                    ? "用户已选择这个选题，请围绕它创作：\n" + selected
                    : "请从以下标题中选择最合适的一个进行创作";
            return "请根据以下标题和产品需求，创作一篇小红书种草文案，包含吸引人的开头、详细的产品介绍、使用场景、真实感受、互动引导和相关标签。文案要生动具体，有代入感。直接输出完整文案，不要提问。注意：整体控制在400字以内，精炼有重点，不要凑字数。\n\n产品需求：" + userInput + "\n\n" + focus + "\n\n备选标题：\n" + titles;
        } else if (step == 4) {
            String content = cleanOutput(pipeline.getStep3Output());
            return "请根据以下种草文案，生成一个60秒短视频拍摄脚本，包含分镜序号、时长、画面描述、台词/旁白、字幕、背景音乐建议、拍摄技巧。脚本要可直接用于拍摄，节奏紧凑有吸引力。直接输出完整脚本，不要提问。注意：整体控制在400字以内，分镜精简为4-6个。\n\n种草文案：\n" + content;
        } else {
            String content = cleanOutput(pipeline.getStep3Output());
            String videoScript = cleanOutput(pipeline.getStep4Output());
            return "请根据以下种草文案和短视频脚本，给出专业的发布优化建议，包括：1.最佳发布时间（分平台）；2.平台选择策略（小红书/抖音/视频号/公众号）；3.标签和话题建议；4.互动引导话术；5.封面图设计建议；6.投流建议。建议要具体可执行。直接输出优化建议，不要提问。注意：整体控制在400字以内，每条建议精炼为1-2句。\n\n种草文案：\n" + content + "\n\n短视频脚本：\n" + videoScript;
        }
    }

    /**
     * 清理输出内容，移除<think>标签和多余的思考内容。
     * 若正式输出为空但<think>内含内容（模型把正文写进思考块），提取think内内容兜底。
     */
    private String cleanOutput(String output) {
        if (output == null) return "";
        String cleaned = output.replaceAll("<think>[\\s\\S]*?</think>", "").trim();
        if (!cleaned.isEmpty()) return cleaned;
        // 全在think内：提取think内容兜底，去掉开头明显的思考引导句
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<think>([\\s\\S]*?)</think>").matcher(output);
        if (m.find()) {
            String inner = m.group(1).trim();
            if (!inner.isEmpty()) {
                // 去掉"用户需要我...""现在我需要...""让我..."等思考引导句（到第一个正式结构标记为止）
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

    // 辅助方法：设置步骤输出
    private void setStepOutput(ContentPipeline pipeline, int step, String output) {
        switch (step) {
            case 1: pipeline.setStep1Output(output); break;
            case 2: pipeline.setStep2Output(output); break;
            case 3: pipeline.setStep3Output(output); break;
            case 4: pipeline.setStep4Output(output); break;
            case 5: pipeline.setStep5Output(output); break;
        }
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
}

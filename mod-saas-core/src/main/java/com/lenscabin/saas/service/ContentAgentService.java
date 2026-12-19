package com.lenscabin.saas.service;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.*;
@Service
public class ContentAgentService {
    private final ContentItemRepository contentRepo;
    private final AgentTaskRepository taskRepo;
    public ContentAgentService(ContentItemRepository contentRepo, AgentTaskRepository taskRepo){
        this.contentRepo=contentRepo;this.taskRepo=taskRepo;
    }
    /** AI 生成内容 */
    @Transactional
    public ContentItem generateContent(Long storeId, String title, String contentType){
        ContentItem c=new ContentItem();c.setStoreId(storeId);c.setTitle(title);
        c.setContentType(contentType);c.setStatus("DRAFT");
        // 创建 AI Agent 任务
        AgentTask task=new AgentTask();task.setStoreId(storeId);task.setAgentType("CONTENT_GENERATE");
        task.setInputContent("Generate "+contentType+" content: "+title);task.setStatus("PENDING");
        taskRepo.save(task);
        c.setAgentTaskId(task.getId());
        return contentRepo.save(c);
    }
    /** 审核内容 */
    @Transactional
    public ContentItem reviewContent(Long contentId, boolean approved){
        ContentItem c=contentRepo.findById(contentId).orElseThrow();
        c.setStatus(approved?"APPROVED":"REJECTED");
        return contentRepo.save(c);
    }
    /** 发布内容 */
    @Transactional
    public ContentItem publishContent(Long contentId){
        ContentItem c=contentRepo.findById(contentId).orElseThrow();
        if(!"APPROVED".equals(c.getStatus())) throw new IllegalArgumentException("content not approved");
        c.setStatus("PUBLISHED");c.setPublishedAt(LocalDateTime.now());
        return contentRepo.save(c);
    }
    public List<ContentItem> getStoreContents(Long storeId){return contentRepo.findByStoreIdOrderByCreatedAtDesc(storeId);}
}
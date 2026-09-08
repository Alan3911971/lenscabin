package com.lenscabin.saas.service;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.LocalDateTime;
import java.util.*;
@Service
public class MavisWorkflowService {
    private final AgentWorkflowRepository workflowRepo;
    private final AgentTaskRepository taskRepo;
    public MavisWorkflowService(AgentWorkflowRepository workflowRepo, AgentTaskRepository taskRepo){
        this.workflowRepo=workflowRepo;this.taskRepo=taskRepo;
    }
    /** 创建 n+8 流程 */
    @Transactional
    public AgentWorkflow createWorkflow(Long storeId, String name, String type, int totalSteps){
        AgentWorkflow w=new AgentWorkflow();w.setStoreId(storeId);w.setWorkflowName(name);
        w.setWorkflowType(type);w.setTotalSteps(totalSteps);w.setCurrentStep(0);
        w.setStatus("RUNNING");
        List<Map<String,Object>> steps=new ArrayList<>();
        for(int i=0;i<totalSteps;i++){Map<String,Object> s=new HashMap<>();s.put("name","Step "+(i+1));s.put("status","pending");steps.add(s);}
        w.setStepDetails(steps.toString());
        return workflowRepo.save(w);
    }
    /** 推进流程到下一步 */
    @Transactional
    public AgentWorkflow advanceStep(Long workflowId, String agentName, String result){
        AgentWorkflow w=workflowRepo.findById(workflowId).orElseThrow();
        w.setCurrentStep(w.getCurrentStep()+1);
        if(w.getCurrentStep()>=w.getTotalSteps()){w.setStatus("COMPLETED");w.setCompletedAt(LocalDateTime.now());}
        workflowRepo.save(w);
        // 记录 Agent 任务
        AgentTask t=new AgentTask();t.setStoreId(w.getStoreId());t.setAgentType(w.getWorkflowType());
        t.setTitle("Step "+w.getCurrentStep()+": "+agentName+" - "+result);t.setStatus("COMPLETED");
        taskRepo.save(t);
        return w;
    }
    /** 获取流程详情 */
    public AgentWorkflow getWorkflow(Long id){return workflowRepo.findById(id).orElse(null);}
    public List<AgentWorkflow> getStoreWorkflows(Long storeId){return workflowRepo.findByStoreIdOrderByCreatedAtDesc(storeId);}
}
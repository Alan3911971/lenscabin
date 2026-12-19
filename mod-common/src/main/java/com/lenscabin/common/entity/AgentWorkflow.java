package com.lenscabin.common.entity;
import jakarta.persistence.*; import lombok.Data; import java.time.LocalDateTime;
@Data @Entity @Table(name = "lc_agent_workflow")
public class AgentWorkflow {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY) private Long id;
    @Column(nullable=false) private Long storeId;
    @Column(nullable=false,length=200) private String workflowName;
    @Column(length=20) private String workflowType; // N8/ORDER/CONTENT/FOLLOWUP
    @Column(length=20) private String status="RUNNING"; // RUNNING/PAUSED/COMPLETED/FAILED
    private int currentStep=0; private int totalSteps=8;
    @Column(columnDefinition="TEXT") private String stepDetails; // JSON array of step status
    private Long agentTaskId;
    private LocalDateTime createdAt=LocalDateTime.now(); private LocalDateTime completedAt;
}
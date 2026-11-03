package com.lenscabin.ai.agent.marketing.facts;

import com.lenscabin.common.entity.ContentPipeline;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 事实核验编排（T4 阶段 A，设计稿 §3 A3 接线层）。
 *
 * 在 step2/step3 产出落库前做确定性核验，结果 JSON 写入 pipeline.factsAudit。
 * 调用方由 facts.audit.enabled 开关控制（默认关，回滚=关开关，列留 NULL 无害）。
 * 任何异常吞掉并保持字段不变——核验器自身故障不得影响流水线主链（验收 §5「不伤主链」）。
 */
@Slf4j
@Service
public class FactAuditService {

    @Autowired
    private FactCatalogService factCatalogService;

    /**
     * 核验某一步产出并写回 pipeline.factsAudit。
     * output 为 null/空（重跑清残留）时清空核验结果。
     */
    public void auditStep(ContentPipeline pipeline, int step, String output) {
        try {
            if (output == null || output.isEmpty()) {
                pipeline.setFactsAudit(null);
                return;
            }
            List<FactCard> catalog = factCatalogService.loadCatalog(pipeline.getStoreId());
            FactAuditReport report = new FactAuditor(catalog).audit(step, output);
            pipeline.setFactsAudit(report.toJson());
            log.info("[FactAudit] task={} step={} {}", pipeline.getTaskId(), step, report.summary());
        } catch (Exception e) {
            log.warn("[FactAudit] 核验失败（不阻断主链）task={} step={}: {}",
                    pipeline.getTaskId(), step, e.getMessage());
        }
    }
}

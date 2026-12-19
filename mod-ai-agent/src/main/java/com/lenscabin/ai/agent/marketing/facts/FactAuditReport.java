package com.lenscabin.ai.agent.marketing.facts;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 事实核验报告（阶段 A 产出，落 lc_ai_content_pipeline.facts_audit 的 JSON 内容）。
 *
 * 格式（设计稿 §3 阶段 A，matchedDetails 为本实现扩展，便于观测期归因）：
 * {"step":2,"matched":3,"matchedDetails":[{"claim":"1.67","factId":"product:..."}],
 *  "unsourced":["蔡司","变色"],
 *  "contradicted":[{"claim":"1.74","factId":"product:...:3:lens_refractive_index","actual":"1.67"}]}
 */
@Getter
public class FactAuditReport {

    private int step;
    private final List<String> unsourced = new ArrayList<>();
    private final List<Contradiction> contradicted = new ArrayList<>();
    private final List<MatchedClaim> matchedDetails = new ArrayList<>();

    /** 与具体商品不符的主张 */
    public static class Contradiction {
        public String claim;
        public String factId;
        public String actual;

        public Contradiction(String claim, String factId, String actual) {
            this.claim = claim;
            this.factId = factId;
            this.actual = actual;
        }
    }

    /** 命中事实的主张 */
    public static class MatchedClaim {
        public String claim;
        public String factId;

        public MatchedClaim(String claim, String factId) {
            this.claim = claim;
            this.factId = factId;
        }
    }

    public void setStep(int step) {
        this.step = step;
    }

    public void addMatched(String claim, String factId) {
        matchedDetails.add(new MatchedClaim(claim, factId));
    }

    public void addUnsourced(String claim) {
        if (!unsourced.contains(claim)) {
            unsourced.add(claim);
        }
    }

    public void addContradicted(String claim, String factId, String actual) {
        // 同一主张只记一条冲突，避免同一数值对多个商品重复报警
        boolean exists = contradicted.stream().anyMatch(c -> c.claim.equals(claim));
        if (!exists) {
            contradicted.add(new Contradiction(claim, factId, actual));
        }
    }

    public int getMatchedCount() {
        return matchedDetails.size();
    }

    /**
     * 序列化为落库 JSON。任何序列化异常都返回降级标记，绝不抛出（不伤主链，验收 §5）。
     */
    public String toJson() {
        try {
            ObjectMapper om = new ObjectMapper();
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("step", step);
            root.put("matched", getMatchedCount());
            List<Map<String, Object>> matched = new ArrayList<>();
            for (MatchedClaim m : matchedDetails) {
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("claim", m.claim);
                e.put("factId", m.factId);
                matched.add(e);
            }
            root.put("matchedDetails", matched);
            root.put("unsourced", new LinkedHashSet<>(unsourced));
            List<Map<String, Object>> contra = new ArrayList<>();
            for (Contradiction c : contradicted) {
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("claim", c.claim);
                e.put("factId", c.factId);
                e.put("actual", c.actual);
                contra.add(e);
            }
            root.put("contradicted", contra);
            return om.writeValueAsString(root);
        } catch (Exception e) {
            return "{\"error\":\"serialize_failed\"}";
        }
    }

    /** 空报告（核验器关闭或异常时的安全值） */
    public static FactAuditReport empty(int step) {
        FactAuditReport r = new FactAuditReport();
        r.setStep(step);
        return r;
    }

    /** 供日志/测试用的摘要 */
    public String summary() {
        Set<String> u = new LinkedHashSet<>(unsourced);
        return "matched=" + getMatchedCount() + ", unsourced=" + u + ", contradicted=" + contradicted.size();
    }
}

package com.lenscabin.saas.agentcore;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 放行台签字台账（T2）。
 *
 * <p>表 {@code lc_release_decision} 由独立 DDL 变更创建
 * （{@code _ops/sql/change-20261031-t2-release-decision.sql}），**本类不建表**。
 * 原因：建表是 DDL，必须走独立变更窗口并留下备份记录；代码里偷偷建表会让
 * 「谁在什么时候改了库结构」这个问题失去答案。
 *
 * <p><b>幂等语义由数据库保证，不是由 Java 保证</b>：
 * {@code released_key} 是生成列（只有 RELEASE 有值），配 {@code uk_released_once} 唯一索引 ⇒
 * 同一条只能被放行一次，但可以多次驳回（驳回后产线修完再提交是新的一次判定）。
 * 并发双击、两个浏览器同时点，都靠这个唯一索引兜底 —— 应用层的「先查再插」在并发下不可靠。
 *
 * <p><b>表不存在时的行为</b>：读接口返回空集合（页面退回「只读」形态），
 * 写接口返回明确错误码 {@link RecordResult#CODE_NO_TABLE}，不吞成「成功」。
 * 回滚老 jar 后无人读这张表，删表即回滚。
 */
public class ReleaseDecisionStore {

    /** 放行 */
    public static final String RELEASE = "RELEASE";
    /** 驳回 */
    public static final String REJECT = "REJECT";

    /** 发货放行的四项必核字段，顺序即页面勾选顺序 */
    public static final List<String> SHIPMENT_REQUIRED =
            Collections.unmodifiableList(java.util.Arrays.asList("商品", "规格", "数量", "收件人"));

    /** 三条产线 */
    public static final Set<String> KINDS = Collections.unmodifiableSet(
            new java.util.LinkedHashSet<>(java.util.Arrays.asList("content", "shipment", "video")));

    private static final int REASON_MAX = 500;
    private static final int REVIEWER_MAX = 64;
    private static final int BATCH_SEED_MAX = 32;

    private final JdbcTemplate jdbc;

    public ReleaseDecisionStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 签字前的校验，纯函数、无 IO —— 单测直接打这里。
     *
     * <p>抽成静态方法而不是埋在 Controller 里，是为了让「什么情况下不许签字」
     * 变成可测的判据，而不是只能靠点页面发现。
     *
     * @return null 表示通过；非 null 是给人看的中文原因
     */
    public static String validate(String kind, String itemId, String decision,
                                  String reason, Collection<String> checkedFields,
                                  Integer score, String grade) {
        String k = kind == null ? "" : kind.trim().toLowerCase();
        if (!KINDS.contains(k)) return "未知产线：" + kind;

        String iid = itemId == null ? "" : itemId.trim();
        if (iid.isEmpty()) return "条目 id 为空";
        if (!iid.startsWith(k + ":")) {
            return "条目 id 与产线不匹配：" + iid + "（应以 " + k + ": 开头）";
        }

        String dec = decision == null ? "" : decision.trim().toUpperCase();
        boolean isRelease = RELEASE.equals(dec);
        if (!isRelease && !REJECT.equals(dec)) return "decision 只能是 RELEASE 或 REJECT";

        String reasonV = reason == null ? "" : reason.trim();
        if (!isRelease && reasonV.length() < 2) {
            return "驳回必须写理由（至少 2 个字），否则产线不知道该修什么";
        }

        if (isRelease) {
            // 分数与等级是「当时按什么拍的板」，事后判断阈值合不合理全靠它，不许缺
            if (score == null || grade == null || grade.trim().isEmpty()) {
                return "放行必须带当时的分数与等级（留证用），当前 score=" + score + " grade=" + grade;
            }
            if ("shipment".equals(k)) {
                List<String> fields = new ArrayList<>();
                if (checkedFields != null) {
                    for (String f : checkedFields) {
                        if (f != null && !f.trim().isEmpty()) fields.add(f.trim());
                    }
                }
                List<String> missing = new ArrayList<>(SHIPMENT_REQUIRED);
                missing.removeAll(fields);
                if (!missing.isEmpty()) {
                    return "发货放行前必须逐项核对，还差：" + String.join(" / ", missing);
                }
                List<String> extra = new ArrayList<>(fields);
                extra.removeAll(SHIPMENT_REQUIRED);
                if (!extra.isEmpty()) {
                    return "勾选字段里有无效项：" + String.join(" / ", extra);
                }
            }
        }
        return null;
    }

    // ────────────────────────── 读 ──────────────────────────

    /**
     * 已放行的条目 id 集合（该门店、该产线）。
     *
     * <p>放行台用它把「人已经签过的」从队列里摘掉。读失败（表不存在 / 连接异常）
     * 一律返回空集合：宁可让条目多留一次，也不能因为读不到历史就把它当成已放行
     * —— 那等于替人签字（规矩 250 ②）。
     */
    public Set<String> releasedIds(long storeId, String kind) {
        try {
            List<String> ids = jdbc.queryForList(
                    "SELECT item_id FROM lc_release_decision"
                            + " WHERE store_id = ? AND item_kind = ? AND decision = ?",
                    String.class, storeId, kind, RELEASE);
            return new HashSet<>(ids);
        } catch (Exception e) {
            return Collections.emptySet();
        }
    }

    /**
     * 每条被驳回的条目「最近一次驳回」的时间（该门店、该产线）。
     *
     * <p>放行台用它把「已经驳回过的」从队列里摘掉 —— 否则驳回的条目第二天照样出现，
     * 人会被同一条反复打扰，最后退化成闭眼放行。
     *
     * <p><b>摘除是有条件的</b>：调用方必须比较驳回时间与该条目的 updated_at。
     * 条目被产线改过（updated_at 变新）说明已经修过，应当自动重回队列让人复核，
     * 否则驳回等于永久失效，产线改好了也没人再看。
     *
     * <p>读失败返回空 Map ⇒ 条目全部留在队列（宁可多留一次，不肯替人放过）。
     */
    public Map<String, java.sql.Timestamp> lastRejectAt(long storeId, String kind) {
        try {
            Map<String, java.sql.Timestamp> out = new java.util.HashMap<>();
            jdbc.query("SELECT item_id, MAX(created_at) AS last_at FROM lc_release_decision"
                            + " WHERE store_id = ? AND item_kind = ? AND decision = ?"
                            + " GROUP BY item_id",
                    rs -> {
                        out.put(rs.getString("item_id"), rs.getTimestamp("last_at"));
                    },
                    storeId, kind, REJECT);
            return out;
        } catch (Exception e) {
            return Collections.emptyMap();
        }
    }

    /** 台账是否可用（表存在且可读）。页面上据此决定显示「可签字」还是「未启用」 */
    public boolean available() {
        try {
            jdbc.queryForList("SELECT id FROM lc_release_decision LIMIT 1", Long.class);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 最近签字记录，倒序。用于「按人按日回溯审计」的验收。
     */
    public List<Map<String, Object>> recent(long storeId, int limit) {
        int cap = Math.max(1, Math.min(limit, 200));
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(
                    "SELECT id, item_kind, item_id, decision, reviewer, reason, checked_fields,"
                            + " batch_seed, score, grade, created_at"
                            + " FROM lc_release_decision WHERE store_id = ?"
                            + " ORDER BY id DESC LIMIT ?",
                    storeId, cap);
            List<Map<String, Object>> out = new ArrayList<>(rows.size());
            for (Map<String, Object> row : rows) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", row.get("id"));
                m.put("kind", row.get("item_kind"));
                m.put("itemId", row.get("item_id"));
                m.put("decision", row.get("decision"));
                m.put("reviewer", row.get("reviewer"));
                m.put("reason", row.get("reason"));
                m.put("checkedFields", row.get("checked_fields"));
                m.put("seed", row.get("batch_seed"));
                m.put("score", row.get("score"));
                m.put("grade", row.get("grade"));
                m.put("at", row.get("created_at") == null ? "" : row.get("created_at").toString());
                out.add(m);
            }
            return out;
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    // ────────────────────────── 写 ──────────────────────────

    /**
     * 落一条签字。**唯一索引是最后一道闸**：重复放行由数据库拒绝，不靠应用层判断。
     */
    public RecordResult record(long storeId, String kind, String itemId, String decision,
                               String reviewer, String reason, Collection<String> checkedFields,
                               String seed, Integer score, String grade) {
        String reasonV = trimToNull(reason, REASON_MAX);
        String reviewerV = trimToNull(reviewer, REVIEWER_MAX);
        String seedV = trimToNull(seed, BATCH_SEED_MAX);
        String fieldsV = joinFields(checkedFields);

        if (reviewerV == null) {
            return RecordResult.fail(RecordResult.CODE_NO_REVIEWER, "签字人缺失：会话里取不到登录账号，拒绝落库");
        }
        try {
            jdbc.update("INSERT INTO lc_release_decision"
                            + " (store_id, item_kind, item_id, decision, reviewer, reason,"
                            + "  checked_fields, batch_seed, score, grade)"
                            + " VALUES (?,?,?,?,?,?,?,?,?,?)",
                    storeId, kind, itemId, decision, reviewerV, reasonV,
                    fieldsV, seedV, score, grade);
            return RecordResult.ok();
        } catch (DuplicateKeyException e) {
            // 生成列 released_key 的唯一索引命中：这一条已经被放行过了
            return RecordResult.fail(RecordResult.CODE_ALREADY_RELEASED,
                    "这一条已经放行过了（同一条只能放行一次），刷新后再看");
        } catch (Exception e) {
            String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            boolean noTable = msg.toLowerCase().contains("doesn't exist")
                    || msg.toLowerCase().contains("does not exist")
                    || msg.toLowerCase().contains("unknown table");
            return RecordResult.fail(noTable ? RecordResult.CODE_NO_TABLE : RecordResult.CODE_OTHER,
                    noTable ? "签字台账 lc_release_decision 不存在（DDL 未执行），当前不能签字"
                            : "落库失败：" + msg);
        }
    }

    private static String joinFields(Collection<String> fields) {
        if (fields == null || fields.isEmpty()) return null;
        StringBuilder sb = new StringBuilder();
        for (String f : fields) {
            String t = f == null ? "" : f.trim();
            if (t.isEmpty()) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(t);
        }
        return sb.length() == 0 ? null : (sb.length() > 200 ? sb.substring(0, 200) : sb.toString());
    }

    private static String trimToNull(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        if (t.isEmpty()) return null;
        return t.length() <= max ? t : t.substring(0, max);
    }

    /** 写结果：区分「成功 / 已放行 / 台账不存在 / 缺签字人 / 其它」，页面据此给不同提示 */
    public static final class RecordResult {
        public static final int CODE_OK = 0;
        public static final int CODE_ALREADY_RELEASED = 1;
        public static final int CODE_NO_TABLE = 2;
        public static final int CODE_NO_REVIEWER = 3;
        public static final int CODE_OTHER = 9;

        private final int code;
        private final String message;

        private RecordResult(int code, String message) {
            this.code = code;
            this.message = message;
        }

        public static RecordResult ok() {
            return new RecordResult(CODE_OK, "已落库");
        }

        public static RecordResult fail(int code, String message) {
            return new RecordResult(code, message);
        }

        public boolean isOk() {
            return code == CODE_OK;
        }

        public int getCode() {
            return code;
        }

        public String getMessage() {
            return message;
        }
    }
}

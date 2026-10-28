package com.lenscabin.admin.service.agentp;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.security.MessageDigest;
import java.math.BigInteger;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Agent 平台 · 控制面收包端（用量包上行）—— 规范 01 第 5.3 节的 Java 真身。
 *
 * 三条语义（与数据面 syncer.py 严格对应，两边都写死了对方的行为预期）：
 *   201 APPLIED          首次且 packet_no 连续
 *   200 ALREADY_APPLIED  幂等重放（payload_sha256 必须一致，否则按串包/篡改拒）
 *   409 SEQ_GAP          断号 —— 停在这等补包，绝不跳过
 *
 * 校验顺序刻意固定（与参考实现一致，顺序本身就是安全语义）：
 *   1. 形参完整     → 400
 *   2. 摘要重算比对 → 409 PACKET_SHA_MISMATCH（在验签**前**：先确定包没被改，
 *      再谈签名归属；顺序反了会把"被改的包"消耗一次验签成本，且报错误导排查）
 *   3. 租户白名单   → 404 TENANT_UNKNOWN（终态拒绝，数据面不再重投）
 *   4. Ed25519 验签 → 401 PACKET_BAD_SIGNATURE
 *   5. 幂等查重     → 200 / 409
 *   6. 断号检查     → 409 SEQ_GAP
 *   7. 落账 + rollup → 201
 *
 * 并发正确性：同租户收包靠 **先锁 ap_tenant 行** 串行化（SELECT ... FOR UPDATE）。
 * 不能只依赖 UNIQUE 约束 —— 两个并发包分别是 N 和 N+1 时，约束只能防"同号重复"，
 * 防不了"乱序双写都通过断号检查"。租户行锁便宜（收包低频），换确定性正确。
 *
 * ★ 为什么用 TransactionTemplate(DataSourceTransactionManager) 而不是 @Transactional：
 *   admin 模块的事务管理器是 JpaTransactionManager，它**不会把 JDBC 连接绑进事务**，
 *   JdbcTemplate 因此每条语句自动提交 → SELECT ... FOR UPDATE 拿到的锁随即释放 = 没锁。
 *   2026-10-28 生产 e2e T13（5 个并发同号包）实测出现 3 个 500：并发都通过了幂等查重，
 *   然后在 INSERT 上撞 UNIQUE。这是"看着加了锁其实没锁"的典型形态 —— 只有并发用例能暴露。
 *
 * 用 JdbcTemplate + 显式 SQL，不建 JPA 实体：控制面表结构由 db/agent_platform_control_plane.sql
 * 手工演进，绝不能被 ddl-auto=update 反向改表（mod-merchant GEO 模块同款教训）。
 */
@Service
public class AgentPacketService {

    /** 单包上限。聚合包（脱敏计数）实际远小于此；超限大概率是异常或攻击。 */
    public static final int MAX_PACKET_BYTES = 2_000_000;

    private final JdbcTemplate jdbc;
    private final Ed25519PacketVerifier verifier;
    /** 显式 JDBC 事务：只服务于"锁租户行 + 查重 + 断号 + 落账 + rollup"这一段。 */
    private final TransactionTemplate tx;

    public AgentPacketService(JdbcTemplate jdbc, Ed25519PacketVerifier verifier,
                              DataSource dataSource) {
        this.jdbc = jdbc;
        this.verifier = verifier;
        this.tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
    }

    /** 业务拒绝：带 HTTP 状态与错误码，Controller 原样透出给数据面。 */
    public static class PacketReject extends RuntimeException {
        public final int httpStatus;
        public final String code;

        public PacketReject(int httpStatus, String code, String reason) {
            super(reason);
            this.httpStatus = httpStatus;
            this.code = code;
        }
    }

    /**
     * 应用一个用量包。wire 字段（见 packet.py::packet_to_wire）：
     * tenant_code / packet_no / from_seq / to_seq / payload / payload_sha256 / signature / kid
     *
     * @param rawBytes 原始请求体（做大小上限判定；重算摘要用解析后的 payload）
     * @return 2xx 响应体（packet_no + status）
     */
    public Map<String, Object> apply(Map<String, Object> wire, byte[] rawBytes) {
        String tenant = str(wire.get("tenant_code"));
        Object noRaw = wire.get("packet_no");
        Object payloadRaw = wire.get("payload");
        String claimedSha = str(wire.get("payload_sha256"));
        String signature = str(wire.get("signature"));
        String kid = str(wire.get("kid"));

        // ---- 1. 形参完整 ------------------------------------------------
        if (tenant == null || tenant.isBlank()) {
            throw new PacketReject(400, "BAD_REQUEST", "缺 tenant_code");
        }
        if (noRaw == null || payloadRaw == null) {
            throw new PacketReject(400, "BAD_REQUEST", "缺 packet_no/payload");
        }
        long packetNo;
        // 严格整数：Jackson 对 Object 目标会把 1.0/1.5 解析成 Double，
        // 这里绝不能 longValue() 静默截断 —— 1.5 截成 1 就是错号收包。
        if (noRaw instanceof Integer || noRaw instanceof Long || noRaw instanceof BigInteger
                || noRaw instanceof Short || noRaw instanceof Byte) {
            packetNo = ((Number) noRaw).longValue();
        } else {
            throw new PacketReject(400, "BAD_REQUEST", "packet_no 必须是整数");
        }
        if (!(payloadRaw instanceof Map)) {
            throw new PacketReject(400, "BAD_REQUEST", "payload 必须是对象");
        }
        if (rawBytes != null && rawBytes.length > MAX_PACKET_BYTES) {
            throw new PacketReject(413, "PACKET_TOO_LARGE",
                    "包体 " + rawBytes.length + " 字节超过上限 " + MAX_PACKET_BYTES);
        }

        // ---- 2. 摘要重算比对（防改包；摘要算法 = sha256(canonical_json(payload))）----
        byte[] canonical = PacketCanonicalJson.canonical(payloadRaw);
        byte[] digest = sha256(canonical);
        String realSha = hex(digest);
        if (claimedSha != null && !claimedSha.equalsIgnoreCase(realSha)) {
            throw new PacketReject(409, "PACKET_SHA_MISMATCH",
                    "包体已被改动：重算摘要与携带摘要不一致");
        }

        // ---- 3. 租户白名单（终态拒绝：未知租户重投多少次都不会变成已知）----
        @SuppressWarnings("deprecation")
        Long tenantId = firstLong("SELECT id FROM ap_tenant WHERE code = ?", tenant);
        if (tenantId == null) {
            throw new PacketReject(404, "TENANT_UNKNOWN",
                    "租户未在控制面登记：" + tenant);
        }

        // ---- 4. Ed25519 验签（签名对象 = 摘要本身，与数据面 signing_digest 一致）----
        if (signature == null || signature.isBlank()) {
            throw new PacketReject(401, "PACKET_BAD_SIGNATURE", "包未签名");
        }
        // ★ 传 digest 而不是 canonical：verifier.verify 的第二个参数就是签名对象
        // （= 数据面 signing_digest = sha256(canonical_json(payload))）。
        // 传 canonical 明文会让 Ed25519 校验一个"从未被签过的消息"，恒 401。
        // 这个错离线单体自检抓不到（它直接调 verify 并传 digest），只有真机 e2e 会暴露。
        Ed25519PacketVerifier.Failure failure = verifier.verify(kid, digest, signature);
        if (failure != null) {
            throw new PacketReject(401, "PACKET_BAD_SIGNATURE", "验签失败：" + failure);
        }

        // ---- 5~7. 幂等 / 断号 / 落账（同租户串行化：先锁租户行）----
        // 这一段必须在**同一个 JDBC 事务**里跑完：锁租户行 → 查重 → 断号 → INSERT → rollup。
        // 否则 FOR UPDATE 的锁在语句结束即释放（= 没锁），并发同号会撞 UNIQUE 抛 500。
        return tx.execute(status -> applyLocked(tenant, tenantId, packetNo, realSha,
                signature, kid, payloadRaw));
    }

    /** 事务内的收包主体：持租户行锁期间完成查重 / 断号 / 落账 / 月度汇总。 */
    private Map<String, Object> applyLocked(String tenant, Long tenantId, long packetNo,
                                            String realSha, String signature, String kid,
                                            Object payloadRaw) {
        // 锁 ap_tenant 行：同租户的并发收包在此排队，MAX(packet_no) 检查因此无竞态。
        jdbc.queryForMap("SELECT id FROM ap_tenant WHERE id = ? FOR UPDATE", tenantId);

        Map<String, Object> existing = firstRow(
                "SELECT payload_sha256, status FROM ap_usage_packet WHERE tenant_code = ? AND packet_no = ?",
                tenant, packetNo);
        if (existing != null) {
            String oldSha = (String) existing.get("payload_sha256");
            if (!realSha.equalsIgnoreCase(oldSha)) {
                throw new PacketReject(409, "PACKET_SHA_MISMATCH",
                        "同号包被重复提交但内容不同，疑似重放攻击或串号");
            }
            return Map.of("packet_no", packetNo, "status", "ALREADY_APPLIED");
        }

        Long lastNo = firstLong(
                "SELECT MAX(packet_no) FROM ap_usage_packet WHERE tenant_code = ?", tenant);
        long expected = (lastNo == null) ? 1L : lastNo + 1L;
        if (packetNo != expected) {
            // 断号：只停在这一包，不收更后面的。宽容开关一律不做：宽容 = 静默丢账。
            throw new PacketReject(409, "SEQ_GAP",
                    "断号：expected=" + expected + ", got=" + packetNo);
        }

        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) payloadRaw;
        long fromSeq = longOr(payload.get("from_seq"), 0);
        long toSeq = longOr(payload.get("to_seq"), 0);

        LocalDateTime now = LocalDateTime.now();
        try {
            jdbc.update("INSERT INTO ap_usage_packet (tenant_code, packet_no, from_seq, to_seq, "
                            + "payload, payload_sha256, signature, kid, status, received_at, applied_at) "
                            + "VALUES (?,?,?,?,?,?,?,?, 'APPLIED', ?, ?)",
                    tenant, packetNo, fromSeq, toSeq,
                    compactJson(payload), realSha, signature, kid, now, now);
        } catch (DuplicateKeyException e) {
            // 行锁之外的兜底（多实例部署 / 锁失效时的唯一防线）：
            // 撞 UNIQUE 说明同号已被写入，按幂等语义回 200，绝不把 500 丢给数据面
            // （500 会被数据面按可重试错误反复重投，形成噪声）。
            return Map.of("packet_no", packetNo, "status", "ALREADY_APPLIED");
        }

        rollup(tenant, payload, packetNo);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("packet_no", packetNo);
        out.put("status", "APPLIED");
        return out;
    }

    // ------------------------------------------------------------ rollup
    /** 月度汇总累加。period 取 exported_at 的 YYYY-MM 拼 "-01"（与参考实现一致）。 */
    private void rollup(String tenant, Map<String, Object> payload, long packetNo) {
        String exportedAt = str(payload.get("exported_at"));
        String period = "1970-01-01";
        if (exportedAt != null && exportedAt.length() >= 7) {
            period = exportedAt.substring(0, 7) + "-01";
        }
        Map<String, Object> totals = castMap(payload.get("totals"));
        long modelTokens = longOr(totals.get("model_tokens"), 0);
        long callCount = longOr(totals.get("call_count"), 0);
        long failedCount = longOr(totals.get("failed_count"), 0);
        long refunded = longOr(totals.get("refunded_tokens"), 0);
        long rejected = longOr(totals.get("rejected_count"), 0);

        jdbc.update("INSERT INTO ap_usage_rollup (tenant_code, period, model_tokens, call_count, "
                        + "failed_count, refunded_tokens, rejected_count, last_packet_no) "
                        + "VALUES (?,?,?,?,?,?,?,?) "
                        + "ON DUPLICATE KEY UPDATE model_tokens = model_tokens + VALUES(model_tokens), "
                        + "call_count = call_count + VALUES(call_count), "
                        + "failed_count = failed_count + VALUES(failed_count), "
                        + "refunded_tokens = refunded_tokens + VALUES(refunded_tokens), "
                        + "rejected_count = rejected_count + VALUES(rejected_count), "
                        + "last_packet_no = VALUES(last_packet_no)",
                tenant, period, modelTokens, callCount, failedCount, refunded, rejected, packetNo);
    }

    // ------------------------------------------------------------ helpers
    private static String str(Object o) {
        return (o instanceof String s) ? s : null;
    }

    private static long longOr(Object o, long def) {
        return (o instanceof Number n) ? n.longValue() : def;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> castMap(Object o) {
        return (o instanceof Map) ? (Map<String, Object>) o : Map.of();
    }

    private Long firstLong(String sql, Object... args) {
        var rows = jdbc.queryForList(sql, args);
        if (rows.isEmpty() || rows.get(0).values().iterator().next() == null) {
            return null;
        }
        return ((Number) rows.get(0).values().iterator().next()).longValue();
    }

    private Map<String, Object> firstRow(String sql, Object... args) {
        var rows = jdbc.queryForList(sql, args);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** 存库用的紧凑 JSON（仅存档用途，不参与签名/摘要 —— 摘要存的是重算结果；
     *  浮点已在 canonical() 校验时拦截，这里不会再遇到）。 */
    private static String compactJson(Map<String, Object> payload) {
        StringBuilder sb = new StringBuilder(1024);
        writeCompact(sb, payload);
        return sb.toString();
    }

    private static void writeCompact(StringBuilder sb, Object node) {
        if (node == null) {
            sb.append("null");
        } else if (node instanceof String s) {
            sb.append('"').append(s.replace("\\", "\\\\").replace("\"", "\\\"")
                    .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")).append('"');
        } else if (node instanceof Map<?, ?> m) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                sb.append('"').append(e.getKey()).append("\":");
                writeCompact(sb, e.getValue());
            }
            sb.append('}');
        } else if (node instanceof Iterable<?> l) {
            sb.append('[');
            boolean first = true;
            for (Object o : l) {
                if (!first) sb.append(',');
                first = false;
                writeCompact(sb, o);
            }
            sb.append(']');
        } else {
            sb.append(node);
        }
    }

    private static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (Exception e) {
            throw new IllegalStateException("JVM 缺 SHA-256", e);
        }
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16))
              .append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    /** 给运维日志用。 */
    public static String fmtNow() {
        return LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }
}

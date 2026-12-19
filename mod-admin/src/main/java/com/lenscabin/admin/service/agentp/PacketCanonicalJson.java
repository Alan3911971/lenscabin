package com.lenscabin.admin.service.agentp;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Agent 平台 · 用量包 canonical JSON 序列化（Java 侧）。
 *
 * ★ 本类是跨语言正确性的命门：控制面必须对解析后的 payload **重算**
 *   sha256(canonical_json(payload))，而 canonical_json 的定义在数据面
 *   _agent_platform_p0/gateway/agentp/ticket.py::canonical_json：
 *
 *     键按字典序 + 分隔符 (",", ":") + UTF-8 原样（ensure_ascii=False）
 *     + 拒绝浮点数
 *
 *   数据面签的就是这个摘要，控制面复算必须逐字节一致，否则"签了验不过"。
 *   绝对不能用 Jackson 默认序列化替代本类：Jackson 会转义非 ASCII、
 *   键序不保证、数字格式不同 —— 每一条都会破坏摘要一致性。
 *
 * 与 Python json.dumps 的转义差异逐条核对过：
 *   \" \\ \b \f \n \r \t 原样转义；其余 <0x20 → 反斜杠+u00xx（小写十六进制）；
 *   0x7F 与所有非 ASCII 字符**不转义**（ensure_ascii=False）；
 *   键排序按 Unicode 码点 —— 包体里的键全部是 ASCII（v/tenant_code/packet_no/
 *   from_seq/to_seq/row_count/exported_at/totals/by_model/...），
 *   Java 的 UTF-16 code unit 排序与 Python 码点排序在 ASCII 上等价；
 *   浮点数直接抛异常（数据面 _reject_float 同款语义，签名前就拦截）。
 */
public final class PacketCanonicalJson {

    private PacketCanonicalJson() {
    }

    /** 入口：把解析后的 payload（Jackson Map/List/Number/String/Boolean/null）序列化为 canonical 字节。 */
    public static byte[] canonical(Object node) {
        StringBuilder sb = new StringBuilder(1024);
        write(sb, node, "$");
        return sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static void write(StringBuilder sb, Object node, String path) {
        if (node == null) {
            sb.append("null");
            return;
        }
        if (node instanceof String s) {
            writeString(sb, s);
            return;
        }
        if (node instanceof Boolean b) {
            sb.append(b ? "true" : "false");
            return;
        }
        // 数字：只接受整数形式。任何浮点一律拒绝 —— 这不是风格问题，
        // 是"1.0 与 1 在两种语言里序列化不同"的签名杀手（规范 02 明文约定）。
        if (node instanceof Integer || node instanceof Long || node instanceof BigInteger) {
            sb.append(node);
            return;
        }
        if (node instanceof Double || node instanceof Float || node instanceof BigDecimal) {
            throw new IllegalArgumentException(
                    "用量包不允许浮点数（" + path + "）：跨语言序列化差异会破坏签名验证");
        }
        // 某些 Jackson 配置会给出其它 Number 子类；能无损转 long 才放行
        if (node instanceof Number n) {
            double d = n.doubleValue();
            if (d != Math.rint(d)) {
                throw new IllegalArgumentException(
                        "用量包不允许非整数数值（" + path + "）：跨语言序列化差异会破坏签名验证");
            }
            sb.append(BigDecimal.valueOf(d).toBigInteger());
            return;
        }
        if (node instanceof Map<?, ?> m) {
            writeObject(sb, m, path);
            return;
        }
        if (node instanceof List<?> l) {
            writeArray(sb, l, path);
            return;
        }
        throw new IllegalArgumentException(
                "用量包含不支持的节点类型 " + node.getClass().getName() + "（" + path + "）");
    }

    private static void writeObject(StringBuilder sb, Map<?, ?> m, String path) {
        // TreeMap<String,...)：键全 ASCII 时与 Python sort_keys（码点序）逐字节一致
        SortedMap<String, Object> sorted = new TreeMap<>();
        for (Map.Entry<?, ?> e : m.entrySet()) {
            if (!(e.getKey() instanceof String k)) {
                throw new IllegalArgumentException("用量包对象的键必须是字符串（" + path + "）");
            }
            sorted.put(k, e.getValue());
        }
        sb.append('{');
        boolean first = true;
        for (Map.Entry<String, Object> e : sorted.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            writeString(sb, e.getKey());
            sb.append(':');
            write(sb, e.getValue(), path + "." + e.getKey());
        }
        sb.append('}');
    }

    private static void writeArray(StringBuilder sb, List<?> l, String path) {
        sb.append('[');
        for (int i = 0; i < l.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            write(sb, l.get(i), path + "[" + i + "]");
        }
        sb.append(']');
    }

    private static void writeString(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        // 与 Python 一致：反斜杠+u 前缀 + 4 位小写十六进制，固定 4 位
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c); // 0x7F 与非 ASCII 一律原样（ensure_ascii=False）
                    }
                }
            }
        }
        sb.append('"');
    }
}

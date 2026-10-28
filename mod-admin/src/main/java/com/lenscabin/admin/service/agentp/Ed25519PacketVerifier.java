package com.lenscabin.admin.service.agentp;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

/**
 * Agent 平台 · 用量包 Ed25519 验签（控制面侧）。
 *
 * 密钥方向（不能搞反，数据面 packet.py 有完整论证）：
 *   ticket  = 控制面签 → 数据面验，证明"我授权你这么多额度"；
 *   packet  = 数据面签 → 控制面验，证明"这些用量确实发生在我这里"。
 * 本类只管后者：加载**数据面公钥**目录，kid → PublicKey。
 *
 * 公钥来源：配置目录 agentp.pubkeys.dir 下的 .pem / .pub 文件（SPKI PEM），
 * kid = 文件名去扩展名。目录由运维随部署分发（与数据面 keys 生成脚本同源）。
 *
 * ★ fail closed：目录缺失 / 空目录 / 解析失败 → 可信公钥为 0 → 拒绝一切包。
 *   绝不因为"没配公钥"就放行未验签流量。应用其他功能不受影响（不炸启动）。
 *
 * 签名对象 = sha256(canonical_json(payload))（数据面 signing_digest），
 * 签名值 = b64url（无填充）。Ed25519 用 Java 17 内置支持，无第三方依赖。
 */
@Component
public class Ed25519PacketVerifier {

    /** 验签失败的原因分类，调用方据此映射错误码。 */
    public enum Failure {
        NO_TRUSTED_KEYS, UNKNOWN_KID, KID_REQUIRED, BAD_SIGNATURE
    }

    private final Map<String, PublicKey> keys = new HashMap<>();

    public Ed25519PacketVerifier(
            @Value("${agentp.pubkeys.dir:./agentp/pubkeys}") String dir) {
        loadDir(Paths.get(dir));
    }

    private void loadDir(Path dir) {
        if (!Files.isDirectory(dir)) {
            return; // fail closed：keys 保持为空，verify() 一律拒绝
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir,
                "*.{pem,pub}")) {
            for (Path p : ds) {
                String name = p.getFileName().toString();
                String kid = name.substring(0, name.lastIndexOf('.'));
                try {
                    keys.put(kid, parsePem(Files.readAllBytes(p)));
                } catch (Exception e) {
                    // 单个公钥损坏只损失这一个 kid，不拖垮整个验签器；
                    // 但启动时必须能被看见 —— 打到 stderr，运维 grep 日志可见。
                    System.err.println("[agentp] 公钥加载失败 kid=" + kid + " : " + e);
                }
            }
        } catch (IOException e) {
            System.err.println("[agentp] 公钥目录读取失败 dir=" + dir + " : " + e);
        }
    }

    /** SPKI PEM（-----BEGIN PUBLIC KEY-----）→ Ed25519 PublicKey。 */
    static PublicKey parsePem(byte[] pem) throws Exception {
        String text = new String(pem, StandardCharsets.US_ASCII);
        String b64 = text.replaceAll("-----[A-Z ]+-----", "")
                .replaceAll("\\s", "");
        byte[] der = Base64.getDecoder().decode(b64);
        KeyFactory kf = KeyFactory.getInstance("Ed25519");
        return kf.generatePublic(new X509EncodedKeySpec(der));
    }

    /** 是否至少配置了一把可信公钥。运维自检用它做告警而不是等收包失败。 */
    public boolean hasTrustedKeys() {
        return !keys.isEmpty();
    }

    public int trustedKeyCount() {
        return keys.size();
    }

    /**
     * 验签。失败返回 Failure（调用方统一映射 401 PACKET_BAD_SIGNATURE），
     * 成功返回 null。
     *
     * @param kid          wire 里的 kid，允许为 null（兼容单公钥场景）
     * @param digest       sha256(canonical_json(payload))，调用方算好传入
     * @param sigB64u      数据面签名（b64url，无填充）
     */
    public Failure verify(String kid, byte[] digest, String sigB64u) {
        if (keys.isEmpty()) {
            return Failure.NO_TRUSTED_KEYS;
        }
        PublicKey key;
        if (kid == null || kid.isBlank()) {
            if (keys.size() != 1) {
                return Failure.KID_REQUIRED; // 多把公钥时必须标注 kid
            }
            key = keys.values().iterator().next();
        } else {
            key = keys.get(kid);
            if (key == null) {
                return Failure.UNKNOWN_KID;
            }
        }
        byte[] sig;
        try {
            sig = Base64.getUrlDecoder().decode(sigB64u);
        } catch (IllegalArgumentException e) {
            return Failure.BAD_SIGNATURE;
        }
        try {
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(key);
            verifier.update(digest);
            return verifier.verify(sig) ? null : Failure.BAD_SIGNATURE;
        } catch (Exception e) {
            return Failure.BAD_SIGNATURE;
        }
    }

    /** 供对账/排查：当前可信 kid 列表（只读快照）。 */
    public Map<String, PublicKey> snapshot() {
        return Map.copyOf(keys);
    }
}

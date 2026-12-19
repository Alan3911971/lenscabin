"""Java 控制面侧的离线自检：编译 + 验签语义。

两件事一起做（都不构建整包、不部署）：
  1) 用真实 Spring/JDBC classpath 编译 4 个新文件 —— 抓语法与 API 误用；
  2) Python 侧用数据面密钥签一个真实包，Java 侧验签 —— 抓"密钥方向搞反"和
     fail-closed 漏做（这两类错在 HTTP 层表现为一律 401，最难定位）。

用法：
  python check_java_packet_side.py --m2 J:\\devtools\\m2-repo --javac J:\\devtools\\jdk\\bin
（本机 /tmp 在 D:\\AI_Cache\\tmp，远程 Maven 仓库与 JDK 经 J: 映射访问）
"""

from __future__ import annotations

import argparse
import glob
import hashlib
import os
import re
import subprocess
import sys
import tempfile
from pathlib import Path

HERE = Path(__file__).resolve()
P0 = HERE.parents[1]
ADMIN_JAVA = P0.parent / "mod-admin/src/main/java/com/lenscabin/admin"
SERVICE_FILES = ["PacketCanonicalJson.java", "Ed25519PacketVerifier.java", "AgentPacketService.java"]
CONTROLLER = "AgentPacketController.java"
KEY = P0 / "keys-control/k2026a.key.pem"
PUB = P0 / "keys-control/k2026a.pem"

sys.path.insert(0, str(P0 / "gateway"))
from agentp.packet import PacketSigner  # noqa: E402
from agentp.ticket import canonical_json  # noqa: E402

CP_JARS = ["spring-core", "spring-beans", "spring-context", "spring-web", "spring-jdbc",
           "spring-tx", "spring-aop", "spring-expression", "jackson-databind", "jackson-core",
           "jackson-annotations", "slf4j-api", "jakarta.annotation-api", "spring-jcl"]

DRIVER = r"""
import com.lenscabin.admin.service.agentp.Ed25519PacketVerifier;
import java.nio.file.*;
import java.util.HexFormat;

public class VerifyDrv {
    public static void main(String[] a) throws Exception {
        String[] lines = Files.readString(Path.of("sig.txt")).trim().split("\n");
        byte[] digest = HexFormat.of().parseHex(lines[0].trim());
        String sig = lines[1].trim();
        Ed25519PacketVerifier v = new Ed25519PacketVerifier("pubkeys");
        int ok = 0, bad = 0;
        if (v.verify("k2026a", digest, sig) == null) { System.out.println("PASS 正确签名通过"); ok++; }
        else { System.out.println("FAIL 正确签名被拒"); bad++; }
        byte[] t = digest.clone(); t[0] ^= 0x01;
        if (v.verify("k2026a", t, sig) == Ed25519PacketVerifier.Failure.BAD_SIGNATURE)
            { System.out.println("PASS 篡改摘要被拒"); ok++; }
        else { System.out.println("FAIL 篡改摘要未被拒"); bad++; }
        char[] sc = sig.toCharArray(); sc[10] = (sc[10] == 'A') ? 'B' : 'A';
        if (v.verify("k2026a", digest, new String(sc)) == Ed25519PacketVerifier.Failure.BAD_SIGNATURE)
            { System.out.println("PASS 篡改签名被拒"); ok++; }
        else { System.out.println("FAIL 篡改签名未被拒"); bad++; }
        if (v.verify("ghost", digest, sig) == Ed25519PacketVerifier.Failure.UNKNOWN_KID)
            { System.out.println("PASS 未知 kid 被拒"); ok++; }
        else { System.out.println("FAIL 未知 kid 未拒"); bad++; }
        Files.createDirectories(Path.of("emptydir"));
        if (new Ed25519PacketVerifier("emptydir").verify(null, digest, sig)
                == Ed25519PacketVerifier.Failure.NO_TRUSTED_KEYS)
            { System.out.println("PASS 无公钥 fail closed"); ok++; }
        else { System.out.println("FAIL 无公钥未 fail closed"); bad++; }
        if (v.verify(null, digest, sig) == null) { System.out.println("PASS kid 省略兼容"); ok++; }
        else { System.out.println("FAIL kid 省略被拒"); bad++; }
        System.out.println("== " + ok + " passed / " + bad + " failed ==");
        System.exit(bad == 0 ? 0 : 1);
    }
}
"""


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--m2", default=r"J:\devtools\m2-repo")
    ap.add_argument("--javac", default=r"J:\devtools\jdk\bin")
    args = ap.parse_args()

    # ---- 源码级守卫：验签入参必须是摘要，不能是 canonical 明文 --------------
    # 为什么单体自检抓不到：VerifyDrv 直接调 verifier.verify(digest)，天然是对的；
    # 而 Service 里那行接线写错（传 canonical）时，单测照样全绿、真机恒 401。
    # 2026-10-28 真实发生过一次（生产 e2e 12 项里 6 项 401），所以固化成守卫。
    svc_src = (ADMIN_JAVA / "service/agentp" / "AgentPacketService.java").read_text(encoding="utf-8")
    if "verifier.verify(kid, digest" not in svc_src:
        print("[FAIL] AgentPacketService 没把 digest 传给 verifier.verify（真机必 401）")
        return 1
    if "verifier.verify(kid, canonical" in svc_src:
        print("[FAIL] AgentPacketService 把 canonical 明文当签名对象（签名对象错位）")
        return 1
    print("[PASS] 源码守卫：验签入参 = sha256(canonical) 摘要")

    # ---- 源码级守卫：锁必须在显式 JDBC 事务里 ------------------------------
    # admin 的 @Transactional 走 JpaTransactionManager，不会把 JDBC 连接绑进事务，
    # SELECT ... FOR UPDATE 语句结束即释放（"加了锁其实没锁"）。
    # 生产 e2e T13（5 并发同号）因此出过 3 个 500，故固化为守卫。
    if "new DataSourceTransactionManager" not in svc_src:
        print("[FAIL] AgentPacketService 未用 DataSourceTransactionManager 显式开事务（行锁会失效）")
        return 1
    if re.search(r"(?m)^\s*@Transactional\b", svc_src):
        print("[FAIL] AgentPacketService 仍用 @Transactional（对 JdbcTemplate 不绑定连接）")
        return 1
    print("[PASS] 源码守卫：行锁跑在 DataSourceTransactionManager 事务里")

    jars = []
    missing = []
    for n in CP_JARS:
        pats = [p for p in glob.glob(os.path.join(args.m2, "**", n + "-*.jar"), recursive=True)
                if "sources" not in p and "javadoc" not in p]
        if pats:
            jars.append(sorted(pats)[-1])
        else:
            missing.append(n)
    if missing:
        print(f"[FAIL] Maven 仓库缺 jar: {missing}（--m2 指错了？）")
        return 1

    work = Path(tempfile.mkdtemp(prefix="cpc_java_"))
    try:
        out = work / "out"
        out.mkdir()
        (work / "pubkeys").mkdir()
        (work / "pubkeys" / "k2026a.pem").write_bytes(PUB.read_bytes())
        (work / "VerifyDrv.java").write_text(DRIVER, encoding="utf-8")

        # Python 侧签一个真实包
        payload = {
            "v": 1, "tenant_code": "lenscabin", "packet_no": 7,
            "from_seq": 70, "to_seq": 79, "row_count": 1,
            "exported_at": "2026-10-28T12:00:00",
            "totals": {"call_count": 1, "failed_count": 0, "model_tokens": 700,
                       "refunded_tokens": 0, "rejected_count": 0},
            "by_model": [{"agent_type": "TRYON", "call_count": 1, "failed_count": 0,
                          "model": "眼镜-试戴助手", "model_tokens": 700,
                          "provider": "ark", "refunded_tokens": 0}],
        }
        signer = PacketSigner.from_pem(KEY.read_bytes(), "k2026a")
        digest = hashlib.sha256(canonical_json(payload)).hexdigest()
        (work / "sig.txt").write_text(digest + "\n" + signer.sign(payload) + "\n", encoding="utf-8")

        srcs = [str(ADMIN_JAVA / "service/agentp" / f) for f in SERVICE_FILES]
        srcs.append(str(ADMIN_JAVA / "controller" / CONTROLLER))
        srcs.append(str(work / "VerifyDrv.java"))
        cp = os.pathsep.join(jars)

        r = subprocess.run([os.path.join(args.javac, "javac.exe"), "-encoding", "UTF-8",
                            "-d", str(out), "-cp", cp] + srcs,
                           capture_output=True, text=True, encoding="utf-8", errors="replace")
        if r.returncode != 0:
            print("[FAIL] 编译失败：\n" + (r.stdout or "") + (r.stderr or ""))
            return 1
        print("[PASS] 4 个源文件编译通过（真实 Spring/JDBC classpath）")

        r = subprocess.run([os.path.join(args.javac, "java.exe"), "-Dfile.encoding=UTF-8",
                            "-cp", os.pathsep.join([str(out)] + jars), "VerifyDrv"],
                           cwd=str(work), capture_output=True, text=True,
                           encoding="utf-8", errors="replace")
        print(r.stdout.rstrip())
        if r.returncode != 0:
            print((r.stderr or "")[-2000:])
        return r.returncode
    finally:
        import shutil
        shutil.rmtree(work, ignore_errors=True)


if __name__ == "__main__":
    raise SystemExit(main())

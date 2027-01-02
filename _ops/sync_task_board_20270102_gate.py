import json
from pathlib import Path

ROOT = Path(r"Y:/")
P = ROOT / "task_board.lenscabin.json"
STAMP = "2027-01-02 16:04"
TID = "LC-GATE-JAVAHOME-FAILCLOSED-0102"

d = json.loads(P.read_text(encoding="utf-8"))
if any(x.get("id") == TID for x in d["tasks"]):
    print("ALREADY_PRESENT", TID)
else:
    d["tasks"].append({
        "id": TID,
        "title": "发版门禁 JAVA_HOME 自动探测与 fail-closed，消除 mvn 未启动假绿灯",
        "status": "done",
        "priority": "P2",
        "owner": "workbuddy-agent",
        "created_at": STAMP,
        "updated": STAMP,
        "progress": "100",
        "tags": ["发版门禁", "fail-closed", "技术债", "契约测试", "2027-01-02"],
        "summary": "门禁 3e 报 mvn test 退出码 1 却拿 age=1.98h 旧 surefire 报告放行；日志只有 The JAVA_HOME environment variable is not defined correctly，mvn 未启动。修 scripts/pre-deploy-verify.sh：JAVA_HOME 自动探测置于 mvn -B -fae test 之前，TEST_EXIT!=0 命中启动环境错误一律 ng 判 FAIL 并禁复用旧报告。新增 PreDeployVerifyGateTest 3 条。重跑门禁真跑 859 项 / 117 报告 / bad=0 / age=0.00h，WARN 4→2，GATE_RC=0；定向契约 6/6。",
        "next": "无（纯门禁工具与契约变更，未动生产静态层 / jar / DB）",
        "evidence": [
            "门禁日志 ${TMPDIR:-/tmp}/lenscabin-predeploy-test.log 修复前仅一行 JAVA_HOME 未定义；修复后 [PASS] 3e 自动探测 JAVA_HOME=/c/Users/Alan-su/devtools/jdk-17.0.21.1+2",
            "APPROVED=1 CHANGE_TYPE=java MVN_BIN=... bash scripts/pre-deploy-verify.sh ⇒ SUMMARY tests=859 reports=117 bad=0 baseline=0 new=0 fixed=0 age=0.00h，结论：全部通过（WARN × 2），GATE_RC=0",
            "定向契约 PreDeployVerifyGateTest + SplitAppPagesGuardTest 6/6；规矩 299 / 坑 2027-01-02-05",
        ],
    })
    d["updated_at"] = STAMP
    P.write_text(json.dumps(d, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print("ADDED", TID, "TOTAL", len(d["tasks"]))

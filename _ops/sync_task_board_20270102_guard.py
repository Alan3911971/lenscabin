# -*- coding: utf-8 -*-
"""2027-01-02 任务板：LC-APP-SPLITSRC-DEBT-1118 加 fail-closed 机械闸门后的状态更新。

真源 task_board.lenscabin.json；写回后须重跑 _tools/gen_task_board_md.py 生成工作面板.md（规矩 161）。
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BOARD = ROOT / "task_board.lenscabin.json"
STAMP = "2027-01-02 13:40"

d = json.loads(BOARD.read_text(encoding="utf-8"))
by_id = {t["id"]: t for t in d["tasks"]}
t = by_id["LC-APP-SPLITSRC-DEBT-1118"]
t["status"] = "in_progress"
t["progress"] = "50%"
t["updated"] = STAMP
t["next"] = (
    "误跑风险已由 _tools/split_app_pages.py 的 guard_before_build() fail-closed 硬闸门拦住"
    "（ASSET_V 倒退 / _live 独有补丁 / split-src 未跟踪 WIP 三项预检 + 显式 LC_ALLOW_SPLIT_REBUILD=1）。"
    "彻底消除双源仍需把 _live 独有 29 个皮肤/脚本回迁 split-src、同步 ASSET_V 并清理 WIP，"
    "属独立大工程，未在本次授权范围；日常继续以 _app_v2/_live/ 为真源、定向 cp 双份同步。"
)
guard_evidence = (
    f"[{STAMP}] 闸门实测：python _tools/split_app_pages.py 返回 RC=1，输出 FATAL[BUILD-GUARD] "
    "（ASSET_V=20261109i 落后线上 20270102erptext2；_live 有 29 个 split-src 未回迁补丁），"
    "_app_v2/split/goods.html md5 前后一致 ccb547006e15395bb4954a3e4a50077c；"
    "契约 SplitAppPagesGuardTest 3 条真实执行验证拒绝且产物零改动。"
)
if isinstance(t.get("evidence"), list):
    t["evidence"].insert(0, guard_evidence)
else:
    t["evidence"] = guard_evidence + "\n" + str(t.get("evidence", ""))
t.setdefault("notes", "")
if isinstance(t["notes"], list):
    t["notes"].append(
        f"[{STAMP}] 风险从「靠人记禁止重跑」升级为「运行前硬拦截」：新增 guard_before_build() 置于 build() 首行、"
        "rmtree(OUT) 之前，三项预检任一命中即 sys.exit；即使全过仍须显式 LC_ALLOW_SPLIT_REBUILD=1。"
        "双源债务本体未清，故保持 in_progress 50%。"
    )
else:
    t["notes"] += (
        f" [{STAMP}] 风险从「靠人记禁止重跑」升级为「运行前硬拦截」：新增 guard_before_build() 置于 build() 首行、"
        "rmtree(OUT) 之前，三项预检任一命中即 sys.exit；即使全过仍须显式 LC_ALLOW_SPLIT_REBUILD=1。"
        "双源债务本体未清，故保持 in_progress 50%。"
    )
t["tags"] = list(dict.fromkeys(t.get("tags", []) + ["机械闸门已落地", "fail-closed"]))

d["updated_at"] = STAMP
BOARD.write_text(json.dumps(d, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print("BOARD_OK", t["id"], t["status"], t["progress"])

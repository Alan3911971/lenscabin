# -*- coding: utf-8 -*-
"""2027-01-02 任务板：补记 site-api 托管纠偏与开机自启补全（LC-SITE-API-SYSTEMD-0102）。

真源 task_board.lenscabin.json；写回后须重跑 _tools/gen_task_board_md.py 生成工作面板.md（规矩 161）。
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
BOARD = ROOT / "task_board.lenscabin.json"
STAMP = "2027-01-02 15:26"

d = json.loads(BOARD.read_text(encoding="utf-8"))
tasks = d["tasks"]
by_id = {t["id"]: t for t in tasks}
item = dict(
    id="LC-SITE-API-SYSTEMD-0102",
    title="site-api 托管纠偏与开机自启补全（真实单元 lenscabin-api.service，纠正「裸进程」误判）",
    status="done", priority="P2", owner="workbuddy-agent",
    created_at="2027-01-02", updated=STAMP, progress="100",
    tags=["已上线", "运维", "systemd", "site-api", "口径纠偏", "2027-01-02"],
    summary=(
        "按规矩 262 遍历候选单元名，确认真实单元是 lenscabin-api.service（非 lenscabin-site-api.service），"
        "此前 active 但 disabled（仅缺开机自启），Restart=always 与 env.conf drop-in 一直在生效；"
        "共享记忆 10687「裸进程」结论已证伪并就地更正。用户点选授权后备份 unit、留裸进程回退脚本，"
        "优雅 TERM 旧主进程并 systemctl enable --now lenscabin-api，unit 与备份逐字一致未改。"
    ),
    next="无（已闭环；四服务全 active+enabled，无需再做托管变更）",
    evidence=[
        "APPROVED=1 CHANGE_TYPE=java 门禁 FAIL=0 / WARN×3（批准人=用户，批准时间 2027-01-02 15:04）",
        "_ops/restore_site_api_systemd.py：四服务 active+enabled、VOLC_=2、8081 PID=MainPID=2656071、公网 API 200、无 failed units；NRestarts=1 为主动 TERM 触发的预期自愈",
    ],
)
if item["id"] not in by_id:
    tasks.append(item)
d["updated_at"] = STAMP
BOARD.write_text(json.dumps(d, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print("BOARD_OK total=", len(tasks))

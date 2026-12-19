# -*- coding: utf-8 -*-
"""补记 12-11 V2 落地双推结果（避开 shell 反引号命令替换坑）。"""
import json
from pathlib import Path

R = Path("Y:/")
section = """

## 六、git 与双推结果（2026-12-11 23:05 补记）
- 提交 e90c5310（22 files changed, 1083 insertions(+), 18 deletions(-)，精确 add，未用 git add -A）。
- NAS 成功：git push nas main → 2343a9d1..e90c5310  main -> main。
- GitHub 未成功：git push origin main 首次 schannel: server closed abruptly (missing close_notify)；按既有口径仅重试一次，重试挂起 5m17s 后终止，未再尝试、未改凭据、未改 remote。属网络/凭据链路缺口，需用户侧处理；不影响线上发版与 NAS 副本。
- 记账补记时踩到 shell 反引号命令替换坑（python -c 里含反引号，被 bash 当命令执行，报 e90c5310: command not found 并使 git add 参数异常）；已复核 HEAD 仍 e90c5310、staged=0，改用脚本文件方式补记，未产生半提交。
"""

p = R / "docs/发版记录_20261211_V2落地.md"
t = p.read_text(encoding="utf-8")
if "## 六、git 与双推结果" not in t:
    p.write_text(t + section, encoding="utf-8")
    print("APPENDED release note")

# 共享记忆头部索引补一句双推结果
p = R / "共享记忆.md"
t = p.read_text(encoding="utf-8")
key = "详见正文 [2026-12-11 22:45] 与 docs/发版记录_20261211_V2落地.md"
if "23:05 双推" not in t:
    t = t.replace(key, key + "；23:05 双推：NAS 成功 e90c5310，GitHub 网络缺口仅重试一次后停止", 1)
    p.write_text(t, encoding="utf-8", newline="")
    print("APPENDED shared memory index")

# task_board notes 补记
p = R / "task_board.lenscabin.json"
d = json.loads(p.read_text(encoding="utf-8"))
for task in d["tasks"]:
    if task.get("id") == "LC-V2-LAND-1211":
        n = "[2026-12-11 23:05] 双推：NAS 2343a9d1..e90c5310 成功；GitHub origin/main schannel 连接中断，仅重试一次后停止，未改凭据。线上发版与 NAS 副本不受影响。"
        if n not in task["notes"]:
            task["notes"].insert(0, n)
            p.write_text(json.dumps(d, ensure_ascii=False, indent=2), encoding="utf-8")
            print("APPENDED task_board notes")
        break

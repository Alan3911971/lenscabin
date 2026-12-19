#!/usr/bin/env python
# -*- coding: utf-8 -*-
"""从 task_board.lenscabin.json 生成人类可读的工作面板 工作面板.md（只读视图）。

规矩 161：JSON 是唯一真源，本文件是派生产物，禁止手改。
用法： python _tools/gen_task_board_md.py
"""
import json
import os
from datetime import datetime

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "task_board.lenscabin.json")
OUT = os.path.join(ROOT, "工作面板.md")

ORDER = {"P0": 0, "P1": 1, "P2": 2, "P3": 3}
# 同优先级下：正在做的先看，其次被阻塞的（要去解锁），最后还没开始的
STATUS_RANK = {"in_progress": 0, "blocked": 1, "pending": 2}
STATUS_LABEL = {
    "in_progress": "进行中",
    "blocked": "被阻塞",
    "pending": "待开始",
    "done": "已完成",
    "cancelled": "已取消",
}
CLOSED_STATUSES = {"done", "cancelled"}


def clip(s, n=260):
    s = " ".join(str(s).split())
    return s if len(s) <= n else s[: n - 1] + "…"


def latest_note(t):
    notes = t.get("notes") or []
    if isinstance(notes, str):
        notes = [notes]
    if notes:
        return clip(notes[0])
    return clip(t.get("note") or "—")


def main():
    with open(SRC, encoding="utf-8") as f:
        data = json.load(f)
    tasks = data.get("tasks") or []
    if isinstance(tasks, dict):
        tasks = list(tasks.values())

    open_tasks = [t for t in tasks if t.get("status") not in CLOSED_STATUSES]
    open_tasks.sort(key=lambda t: (
        ORDER.get(str(t.get("priority", "P9")).upper(), 9),
        STATUS_RANK.get(t.get("status"), 3),
        t.get("id", ""),
    ))
    done_tasks = [t for t in tasks if t.get("status") == "done"]
    cancelled_tasks = [t for t in tasks if t.get("status") == "cancelled"]

    lines = []
    lines.append("# LensCabin 工作面板")
    lines.append("")
    lines.append("> **本文件由 `_tools/gen_task_board_md.py` 从 `task_board.lenscabin.json` 自动生成，禁止手改。**")
    lines.append("> 真源是 JSON；要改状态、加任务、写下一步，改 JSON 后重跑脚本（规矩 161）。")
    lines.append("")
    lines.append("项目：%s" % data.get("project", "LensCabin"))
    lines.append("")
    lines.append("面板更新时间：%s　|　生成时间：%s" % (
        data.get("updated_at", "—"), datetime.now().strftime("%Y-%m-%d %H:%M")))
    lines.append("")
    lines.append("统计：共 %d 条，未完成 %d 条（进行中 %d / 被阻塞 %d / 待开始 %d），已完成 %d 条，已取消 %d 条。" % (
        len(tasks), len(open_tasks),
        len([t for t in open_tasks if t.get("status") == "in_progress"]),
        len([t for t in open_tasks if t.get("status") == "blocked"]),
        len([t for t in open_tasks if t.get("status") == "pending"]),
        len(done_tasks), len(cancelled_tasks)))
    lines.append("")
    lines.append("---")
    lines.append("")
    lines.append("## 一、下次开工从这里挑（未完成，按优先级排序）")
    lines.append("")
    if not open_tasks:
        lines.append("暂无未完成事项。全部做完了，可按用户新指令开新条目。")
    else:
        for i, t in enumerate(open_tasks, 1):
            status = STATUS_LABEL.get(t.get("status"), t.get("status", "?"))
            prog = t.get("progress")
            prog_s = ("%s%%" % prog) if prog is not None else "—"
            lines.append("### %d. [%s] %s —— %s" % (
                i, t.get("id", "无ID"), t.get("title", "无标题"), status))
            lines.append("")
            lines.append("- 优先级：%s　进度：%s　负责人：%s" % (
                t.get("priority", "—"), prog_s, t.get("owner", "—")))
            if t.get("tags"):
                lines.append("- 标签：%s" % "、".join(str(x) for x in t["tags"]))
            lines.append("- 下一步 / 卡在哪：%s" % latest_note(t))
            lines.append("")
    lines.append("---")
    lines.append("")
    lines.append("## 二、最近完成（最多 10 条，证据在 JSON 里）")
    lines.append("")
    for t in done_tasks[-10:][::-1]:
        lines.append("- **%s** %s" % (t.get("id", "无ID"), t.get("title", "")))
        lines.append("  - %s" % latest_note(t, ))
    lines.append("")
    lines.append("---")
    lines.append("")
    lines.append("## 三、面板记账说明")
    lines.append("")
    lines.append("1. 开工：读本面板 → 看第一节未完成项 → 挑最高优先级直接开工，不要反问用户做什么。")
    lines.append("2. 收尾：改 `task_board.lenscabin.json`（状态 + 证据 + 下一轮第一件事）→ 重跑本脚本。")
    lines.append("3. 只有一种情况允许往旧条目上追加：别的会话已经改过 JSON —— 以文件当前内容为准，notes 往头部插，不重排别人条目。")
    lines.append("")

    with open(OUT, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines))
    print("written %s (%d bytes, open=%d, done=%d)" % (
        OUT, os.path.getsize(OUT), len(open_tasks), len(done_tasks)))


if __name__ == "__main__":
    main()

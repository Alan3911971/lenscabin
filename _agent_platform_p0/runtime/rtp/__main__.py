"""rt 的 CLI。

两条命令：
  run    —— 起一次 Agent 运行
  resume —— 带着人审批准重放某一次工具调用，继续往下走

★ rt 是个**无状态 worker**：所有状态都在网关那侧（账本、审计、工具快照），
  本地只保留当前进程内存里的一次运行。所以 rt 重启不会丢账，只会让那一次运行停在原地。
  （AWAITING_HUMAN 的续跑靠人工再发一次 resume，不是靠 rt 自己记得。）
"""

from __future__ import annotations

import json
import os
import sys

from .loop import AgentLoop, GatewayClient, GatewayError


def _tenant() -> str:
    """rt 是哪个租户。

    ★ 取值优先级：AP_TENANT 环境变量 > platform.yaml 的 `tenant` 字段。
      首选 platform.yaml 是因为**配置单一真源**：那里已经有 tenant 了，
      再配一份环境变量就多了一个可能与配置不一致的副本 ——
      而 rt 带错租户，扣的是别的租户的账。

    rt 是零依赖镜像（没有 PyYAML），所以这里只做**顶层单行**解析。
      这不是为了通用 YAML 解析，而是为了读一个我们自己能保证格式的字段；
      真要通用解析就得把 PyYAML 引进镜像，代价是离线包变大 + 依赖风险。
    """
    t = (os.environ.get("AP_TENANT") or "").strip()
    if t:
        return t
    cfg = os.environ.get("AP_CONFIG") or "/etc/agentp/platform.yaml"
    try:
        with open(cfg, "r", encoding="utf-8") as f:
            for line in f:
                # 顶层键必须是行首无缩进的 "tenant:"
                if line[:1] not in (" ", "\t", "\n", "#") and ":" in line:
                    k, _, v = line.partition(":")
                    if k.strip() == "tenant":
                        val = v.split("#", 1)[0].strip().strip('"').strip("'")
                        if val:
                            return val
    except OSError:
        pass
    raise SystemExit(
        "无法确定租户：请设 AP_TENANT，或保证 platform.yaml 里有顶层 tenant 字段")


def _client() -> GatewayClient:
    base = os.environ.get("AP_GATEWAY") or "http://gw:8080"
    return GatewayClient(base, _tenant())


def _loop(gw: GatewayClient) -> AgentLoop:
    # ★ 预算走环境变量而不是 platform.yaml：rt 是零依赖镜像（没有 PyYAML），
    #   yaml 只能做顶层单行解析，嵌套段读不到（见 _tenant 的取舍说明）。
    #   默认值与平台实测口径一致：4 轮约 2.8 万 token、带推理 token 5~6 万，
    #   7 万 / 180s 是"拦事故"不是"降成本"；要更紧就往下调这两个环境变量。
    return AgentLoop(
        gw,
        agent_code=os.environ.get("AP_AGENT_CODE") or "",
        agent_version=(int(os.environ["AP_AGENT_VERSION"])
                       if os.environ.get("AP_AGENT_VERSION") else None),
        agent_type=os.environ.get("AP_AGENT_TYPE") or "DEFAULT",
        source=os.environ.get("AP_SOURCE") or "API",
        max_turns=int(os.environ.get("AP_MAX_TURNS") or 6),
        model_max_tokens=int(os.environ.get("AP_MODEL_MAX_TOKENS") or 512),
        max_tokens_per_run=int(os.environ.get("AP_MAX_TOKENS_PER_RUN") or 70000),
        max_seconds_per_run=float(os.environ.get("AP_MAX_SECONDS_PER_RUN") or 180),
    )


def cmd_run(args) -> int:
    gw = _client()
    loop = _loop(gw)
    task = args.task or sys.stdin.read()
    res = loop.run(task, run_id=args.run_id)
    # ★ 挂起时把会话状态落盘：续跑要靠它"从挂起点继续"。
    #   不落盘的话，续跑只能从头重跑 → 撞 DUPLICATE_REQUEST → 链断。
    state_path = getattr(args, "state_file", None)
    if res.status == "AWAITING_HUMAN" and state_path:
        with open(state_path, "w", encoding="utf-8") as f:
            json.dump(res.resume_state, f, ensure_ascii=False)
    print(json.dumps({
        "run_id": res.run_id, "status": res.status, "output": res.output,
        "approval_id": res.approval_id, "approval_tool": res.approval_tool,
        "error": res.error, "token_total": res.token_total,
        "budget": res.budget,
        "steps": [{"seq": s.seq, "kind": s.kind, "ref": s.ref, "status": s.status,
                   "latency_ms": s.latency_ms} for s in res.steps],
    }, ensure_ascii=False, indent=2))
    return 0 if res.status == "SUCCEEDED" else 2


def cmd_resume(args) -> int:
    gw = _client()
    loop = _loop(gw)
    resume = dict(getattr(args, "state", {}) or {})
    resume["approval_id"] = args.approval_id
    if args.tool:
        resume["tool"] = args.tool
    res = loop.run(args.task or "", run_id=args.run_id, resume=resume)
    print(json.dumps({
        "run_id": res.run_id, "status": res.status, "output": res.output,
        "approval_id": res.approval_id, "error": res.error,
        "token_total": res.token_total, "budget": res.budget,
    }, ensure_ascii=False, indent=2))
    return 0 if res.status == "SUCCEEDED" else 2


def main(argv: list[str] | None = None) -> int:
    argv = list(sys.argv[1:] if argv is None else argv)
    cmd = argv[0] if argv else "run"
    rest = argv[1:]

    def _opt(name: str, default=None):
        if name in rest:
            i = rest.index(name)
            if i + 1 < len(rest):
                return rest[i + 1]
        return default

    if cmd == "run":
        class A:
            task = _opt("--task")
            run_id = _opt("--run-id")
            state_file = _opt("--state-file")
        return cmd_run(A())
    if cmd == "resume":
        class A:
            task = _opt("--task")
            run_id = _opt("--run-id")
            tool = _opt("--tool")
            approval_id = _opt("--approval-id")
            # ★ 续跑必须带挂起时的会话状态（--state-file）：否则只能从头重跑，
            #   而从头重跑会撞上网关的 DUPLICATE_REQUEST（同一 request_id 禁止重试），
            #   续跑链就断了。状态由 run 命令写进这个文件。
            state_file = _opt("--state-file")
        if not A.approval_id:
            raise SystemExit("resume 需要 --approval-id")
        if not A.state_file or not os.path.exists(A.state_file):
            raise SystemExit("resume 需要 --state-file（挂起时写下的会话状态）")
        with open(A.state_file, "r", encoding="utf-8") as f:
            A.state = json.load(f)
        return cmd_resume(A)
    if cmd == "idle":
        # ★ 默认动作：空转等待。rt 是"接到任务才跑"的工作进程，
        #   默认就跑 run 会读到空 stdin 然后拿空任务去调模型 ——
        #   那是白烧 token。空转时容器保持 Up，随时可以
        #   `docker compose run --rm rt run --task "..."` 起一个一次性任务。
        import time as _t
        while True:
            _t.sleep(3600)
    print(f"未知命令: {cmd}（可用：run / resume / idle）", file=sys.stderr)
    return 64


if __name__ == "__main__":
    sys.exit(main())

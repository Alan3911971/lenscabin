# 03 · MCP 工具网关与权限规范（P0）

> MCP 只是协议，真正的活是它外面的**权限、凭据与审计**。本规范只约束这三件事，不重复 MCP 协议本身。

---

## 1. 唯一出口原则

```
Agent 运行时  ──X──>  第三方 API            （禁止直连）
Agent 运行时  ──>  Tool Gateway  ──>  第三方 API
```

**必须从网络层保证**：运行时容器没有出网能力，只有 Gateway 容器有。这不是靠开发自觉——本项目已发生过一次硬编码直连外部模型、绕开计费单点的事故（`gen-copy` 直连 `api.minimax.cn`，导致不计账、余额为 0 也不拦）。**同一类事故在工具侧会变成"绕开审计直接改客户数据"，后果更严重。**

---

## 2. 工具注册：没有 Schema 不许注册

```json
{
  "name": "crm.read_contact",
  "version": "1.0.0",
  "description": "按手机号查询客户档案，返回姓名、等级、最近到店时间",
  "risk_level": "READ",
  "input_schema": {
    "type": "object",
    "properties": { "mobile": { "type": "string", "pattern": "^1[3-9]\\d{9}$" } },
    "required": ["mobile"],
    "additionalProperties": false
  },
  "output_schema": { "type": "object", "properties": { "name": {"type":"string"} } },
  "cred_ref": "vault://crm/prod-token",
  "rate_limit": { "per_minute": 30, "per_tenant_per_day": 5000 }
}
```

注册校验规则（不满足直接拒，不落库）：

| 校验项 | 规则 | 拒绝理由 |
|---|---|---|
| `name` | 必须 `^[a-z][a-z0-9_]*\.[a-z][a-z0-9_]*$`（`domain.action`） | 命名混乱会导致 allowlist 匹配歧义 |
| `input_schema` | 必须能通过 JSON Schema Draft 2020-12 校验器 | **没有 Schema 就无法做参数级鉴权**，是整个权限体系的地基 |
| `additionalProperties` | 必须显式 `false` | 否则模型可以塞任意字段绕过白名单 |
| `risk_level` | 必填，取值受控 | 决定是否人审 |
| `cred_ref` | 只允许 `vault://` 引用 | 禁止明文密钥入库 |
| `READ` 类 | 必须声明 `output_schema` | 输出结构不确定就无法做脱敏 |

---

## 3. 风险分级与默认策略

| 等级 | 定义 | 例子 | 默认策略 |
|---|---|---|---|
| `READ` | 只读，无副作用 | 查客户、查订单、查库存 | 放行 + 审计 |
| `WRITE` | 修改业务数据，可补偿 | 改客户标签、写跟进记录 | 放行 + 审计 + 速率限制 |
| `EXEC` | 执行代码/脚本/发消息/触发流程 | 跑脚本、发群发、提交审批 | **必须人工确认** |
| `EGRESS` | 数据出网 | 上传文件、调用外部 webhook | **必须人工确认 + 敏感检测** |

**分级不看工具"重要程度"，看"能不能撤销"**。改标签能改回来 → `WRITE`；发出去的微信撤销不了 → `EXEC`。这条判断标准比任何清单都好用。

---

## 4. 三层授权（缺一层就有洞）

```
第 1 层：租户级总开关      —— 这个客户有没有开这个能力（来自配额票 caps）
第 2 层：角色 RBAC        —— 这个用户/这个服务账号能不能用
第 3 层：本次运行的工具票据 —— 这一次 Agent 运行被允许用哪些工具（来自 dp_agent_def.tool_allowlist）
```

要点：

- **第 3 层是快照，不能在运行中扩大**。防止提示注入诱导 Agent"给自己加权限"——这是 Agent 平台最现实的攻击路径。
- 三层取**交集**，任何一层缺就拒。
- 拒绝必须留痕（`dp_tool_invocation.decision='DENY'`），否则出事后无法复盘"当时到底是没权限还是没调用"。

---

## 5. 人工确认（Human-in-the-loop）

触发条件（任一）：`risk_level in (EXEC, EGRESS)`、单次影响行数超阈值、涉及金额、`caps` 未显式开启。

流程：

```
Agent 请求 -> Gateway 判定 NEED_HUMAN -> 生成 approval_id
          -> 运行时把 run 置 AWAITING_HUMAN，返回等待
          -> 人工在控制台看到：谁、哪个 Agent、要调什么工具、参数摘要、影响范围
          -> 批准/拒绝 -> 带 approval_id 重放 -> Gateway 校验 approval_id 与参数摘要一致才放行
```

**关键防伪：approval 绑定的是"参数摘要"，不是"工具名"**。否则批准了"发一条给张三"，Agent 改成"发给全员"再重放，就用同一个 approval 干了另一件事。这是最容易漏的一处。

审批默认超时 **15 分钟自动拒绝**（不是自动通过）。

---

## 6. 凭据不出网关

- 第三方密钥只存在 Gateway 的 vault 区（P0 用文件 + 600 权限，P1 接 KMS）；
- 运行时拿到的是**一次性调用句柄**，不是密钥；
- 工具调用日志**只记参数摘要（sha256），不记明文参数**——参数里经常带手机号、地址。

---

## 7. 提示注入防护（工具侧）

工具返回的外部内容是**不可信输入**，规则：

1. 工具结果进入上下文前做**通道标记**（`<tool_result trust="external">`），且**永不进入系统指令通道**；
2. 长度硬截断（默认 8KB），超出截断并标记；
3. 剥离常见指令注入模式（"忽略以上指令"、`system:`、伪 XML 标签）；
4. **工具结果不能触发工具调用**——同一轮内，模型只能基于工具结果生成文本，不能直接链式调用下一个高危工具，必须回到运行时由策略重新裁决。

第 4 条是有代价的：多步任务会多一次往返、延迟上升。但这是唯一能挡住"网页里藏一句指令就让你去执行脚本"的办法。

---

## 8. 审计字段（本地落全量，上行只走计数）

```sql
-- 每次调用必落一行，字段见 01 文档 dp_tool_invocation
-- 补充要求：
--   args_digest   = sha256(canonical_json(args))
--   result_digest = sha256(canonical_json(result))   -- 大结果只存摘要
--   decision      ∈ ALLOW / DENY / NEED_HUMAN / HUMAN_APPROVED / HUMAN_REJECTED
--   decided_by    人审时为 user_id，策略放行时为 'policy:v1'
```

**上行只传**：`tool_name, risk_level, decision, count, p95_latency`。参数与结果摘要**永不出域**。

---

## 9. P0 的最小实现范围（别做多）

| 做 | 不做（留到 P1/P2） |
|---|---|
| 1 个 `READ` 工具（查订单）走通全链路 | 工具市场、动态发现 |
| Schema 校验 + 三层授权 + 拒绝留痕 | 参数级策略 DSL |
| `EXEC` 的人审流程（用 1 个假工具验证） | 审批工作流编排 |
| 凭据引用与摘要日志 | KMS 集成 |
| 出网 deny-all + 白名单 | DLP 深度检测 |

**判据**：越权调用 100% 被拦 + 审计能完整还原一次调用 + 注入用例（工具结果里嵌指令）不能触发高危工具。

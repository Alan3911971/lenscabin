# AOCI MCP 安装指令（给 Claude Code 看）

> **本文件由 DSH 会话生成，用于指导 Claude Code CLI 在本仓库完成 AOCI MCP 集成。**
> **工作区**：`D:\workspace-java\lenscabin-platform`（Windows，绝对路径）
> **目标**：让 Claude Code 会话能调用 `aoci_overview / aoci_maintain / aoci_update_entry` 等 9 个 MCP 工具。
> **官方源**：`https://github.com/aoci-spec/aoci-code`（v0.1.0-rc18，2026 年最新版）

---

## 第 0 步：先和用户确认

在动手前，**必须**先向用户确认下面 3 件事（按规矩 #1：未经用户明确同意不得擅自动手）：

1. 是否授权下载 aoci 二进制并放置到 `D:\tools\aoci\bin\`（替换或新建）
2. 是否授权修改本仓库根 `.mcp.json`（**项目根的 `.mcp.json` 当前已存在但路径指向旧版 v0.1.0-rc15，建议升级**）
3. 是否授权重启 Claude Code CLI（init 完成后 MCP 需要新会话才生效）

用户确认后，再开始执行下面步骤。

---

## 第 1 步：下载 AOCI v0.1.0-rc18 二进制

### 1.1 创建目标目录

```powershell
# 规矩 #9：工具不装 C 盘
New-Item -ItemType Directory -Force "D:\tools\aoci\bin" | Out-Null
```

### 1.2 下载方式 A（推荐：用 GitHub CLI）

```powershell
# 先确保 gh 已登录
gh auth login

# 下载 v0.1.0-rc18 的 Windows amd64 二进制
gh release download v0.1.0-rc18 `
  --repo aoci-spec/aoci-code `
  --pattern "aoci-windows-amd64*" `
  --dir "D:\tools\aoci\download"

# 解压到目标位置
Expand-Archive "D:\tools\aoci\download\aoci-windows-amd64*.zip" `
  -DestinationPath "D:\tools\aoci\bin" -Force

# 重命名为 aoci.exe
Move-Item "D:\tools\aoci\bin\aoci-windows-amd64.exe" "D:\tools\aoci\bin\aoci.exe" -Force
```

### 1.3 下载方式 B（手动）

打开浏览器访问：
https://github.com/aoci-spec/aoci-code/releases/tag/v0.1.0-rc18

下载 `aoci-windows-amd64.zip` → 解压 → 把 `aoci.exe` 放到 `D:\tools\aoci\bin\aoci.exe`

### 1.4 校验（**必须执行**）

按官方 [install.md#signed-github-release-packages](https://github.com/aoci-spec/aoci-code/blob/v0.1.0-rc18/docs/install.md) 做 3 档校验中的至少**基本档**（recommended 优先）：

```powershell
# 基本档：签名验证 + checksum
$aociExe = "D:\tools\aoci\bin\aoci.exe"
& $aociExe --version
# 应该输出: aoci version 0.1.0-rc18
& $aociExe capabilities
```

如果 `--version` 不是 `0.1.0-rc18`，**停下来报告用户**，不要继续。

---

## 第 2 步：升级本仓库的 `.mcp.json`

当前 `.mcp.json` 路径：
```
D:\workspace-java\lenscabin-platform\.mcp.json
```

当前内容（已读）：
```json
{
  "mcpServers": {
    "agent-tars": { ... },
    "aoci": {
      "args": ["--repo", "D:/workspace-java/lenscabin-platform", "mcp"],
      "command": "D:/tools/aoci/bin/aoci.exe"
    },
    "codegraph": { ... },
    "firecrawl": { ... },
    "superpowers": { ... }
  }
}
```

**这配置本身已经正确**（指向 `aoci.exe --repo 本仓 mcp`）。**只需确认二进制已升级到 v0.1.0-rc18**。如果第 1 步已通过校验，本文件不需要改。

**但要注意**（按官方 README "What appears after initialization"）：
> `init` writes host integration configuration whose command and repository paths are machine-bound absolute paths. Add those files to the repository's `.gitignore` and do not commit them.

如果本仓库的 `.mcp.json` 已被 git 追踪，**应该把它加入 `.gitignore`**（避免换机时路径错位）。但在改 `.gitignore` 前先问用户。

---

## 第 3 步：在 Claude Code 会话里初始化 AOCI

**重要：必须先重启 Claude Code 会话**，让第 1 步的二进制被 MCP loader 加载。

然后**新建一个 Claude Code 会话**（不要在已开的会话里 init，因为会话启动后才加载 MCP 工具），执行：

```
AOCI-CODE project: https://github.com/aoci-spec/aoci-code

Download the latest release package for this operating system and CPU architecture from
https://github.com/aoci-spec/aoci-code/releases, and follow the installation instructions
on the Release page to verify it. If no compatible release package exists, or if I
explicitly request the latest source, build it from the official repository.

After extracting the package, place aoci (aoci.exe on Windows) at a stable absolute path.
Then use that absolute path to do the following for my project:

1. Run init to initialize AOCI and integrate MCP for the current host; if this host does
   not write project configuration (Cursor, for example), give me the configuration I
   need to paste myself
2. Run scan

   scan takes its file inventory from Git, so do not add the cognition assets
   init writes (aoci.txt, aoci.meta.txt, aoci.code.txt, AGENTS.md) to .gitignore
   or .git/info/exclude — an ignored asset is silently skipped and the index
   cannot be built. Leave the host-config ignore init writes for itself as it is.

3. Tell me to restart the agent so the newly written MCP server takes effect

Stop after those three steps and do not build the index yet — I will tell you to continue
after the restart.
```

> **说明**：第 1 步已经完成，所以 Claude Code 会跳过下载，直接进入 init / scan。

### 3.1 Claude Code 会执行的大致动作

```
aoci --repo D:/workspace-java/lenscabin-platform init --locale en-US --agent claude
aoci --repo D:/workspace-java/lenscabin-platform scan
```

**注意：不要 build index**——本仓库已经有 2164 条 FRAS（`aoci.code.txt` 已存在），Claude Code 应该检测到这一点并报告。

---

## 第 4 步：再重启一次 Claude Code 会话

init 完成后，MCP 工具才会真正暴露。**第二次重启后再开新会话**：

```
First confirm the AOCI MCP server is connected, then build the AOCI index for this project. When it is complete, give me the AOCI panel link.
```

Claude Code 会启动面板：

```
aoci --repo D:/workspace-java/lenscabin-platform ui --detach --json
```

并把 `http://127.0.0.1:<port>` 形式的 URL 交给您。

---

## 第 5 步：验收

新会话里执行：

```
Using only AOCI, establish whole-framework cognition of this project, tell me your mastery of each area as a percentage, and whether you can take over development.
```

Claude Code 应该返回：
- 项目各区域掌握度百分比
- 9 个 `aoci_*` MCP 工具已可见（`aoci_rules / aoci_overview / aoci_maintain / aoci_update_entry / aoci_verify / aoci_report` 等）
- 面板 URL 可访问

**如果 9 个 MCP 工具没出现，说明 init 失败或 MCP 配置没被 loader 识别。** 这种情况下回去检查 `.mcp.json` 和二进制版本。

---

## 注意事项

### 与现有 AOCI 资产的关系

| 文件 | 现状 | 升级后的预期 |
|------|------|------------|
| `aoci.txt` | 7 行（仅 Root Manifest） | 不变 |
| `aoci.meta.txt` | 20 行（FRAS-Discipline 2） | 不变（规则没改） |
| `aoci.code.txt` | 2549 行 / 2164 条 FRAS | **可能需重 build**（rc18 schema 可能有微调，verify 会告知） |
| `.aoci/baseline.json` | 2410 行（2026-09-27） | init/scan 会重新生成 |
| `.aoci/verify_history/` | 现有 20260927T*.txt | 新增 v0.1.0-rc18 的 verify 记录 |
| `.aoci/config.json` | managed-scope-policy v2 | 不变（除非官方升级到 v3） |

### 不要做的事

1. ❌ 不要把 `aoci.txt` / `aoci.meta.txt` / `aoci.code.txt` / `AGENTS.md` 加入 `.gitignore`（官方明令禁止）
2. ❌ 不要在 init 之前 build index（init/scan 是 baseline，build index 在它之后）
3. ❌ 不要把 `.mcp.json` 提交到 git（机器绑定路径，换机即坏）—— **这之前要先和用户确认**
4. ❌ 不要用 `--force` 绕过 governance（"a scan --force is not a shortcut for redefining governance facts"）

### 验证命令

```powershell
$aoci = "D:\tools\aoci\bin\aoci.exe"
& $aoci --repo D:/workspace-java/lenscabin-platform verify
& $aoci --repo D:/workspace-java/lenscabin-platform check
& $aoci --repo D:/workspace-java/lenscabin-platform doctor
```

期望输出：`aligned` 状态 + 无 drift。

---

## 故障排除

| 症状 | 原因 | 修复 |
|------|------|------|
| `--version` 不是 0.1.0-rc18 | 下载到了 source build 或 tag 不对 | 删除 `D:\tools\aoci\bin\aoci.exe`，重下 |
| Claude Code 里没有 `aoci_*` 工具 | `.mcp.json` 路径错 或 二进制不可执行 | 检查 `.mcp.json`，确认 `D:/tools/aoci/bin/aoci.exe --repo D:/workspace-java/lenscabin-platform mcp` 单独跑能返回 JSON |
| init 报 "baseline drift" | 现有 baseline 是 rc15 生成的，rc18 schema 不兼容 | 先 `aoci --repo . verify` 看具体漂移，按官方升级文档处理 |
| init 报 "managed object not in baseline" | 现有索引里有些对象是 rc15 认、rc18 不认的 | 同上 |
| 面板启动后 403 / 404 | 端口冲突 | `aoci ui --port <另一个>` |

---

## 文档维护

安装完成后，请在以下文件追加记录（按规矩 #12 的 git 记账顺序）：

1. `踩坑日志.txt` —— 记录升级过程（如有坑）
2. `共享记忆.md` —— "AOCI CLI 版本升级到 v0.1.0-rc18"
3. `知识图谱.md` —— 更新 AOCI 章节
4. `规矩文档.txt` —— 如新增规约则追加
5. `git 提交` + 双推（GitHub + NAS）

---

**生成时间**：2026-10-05 21:13 (Asia/Shanghai)
**生成者**：DSH 会话（MiniMax-M3，profile 0.2.0-rc.2）
**官方版本**：aoci-code v0.1.0-rc18
**目标宿主**：Claude Code CLI（本机已装）

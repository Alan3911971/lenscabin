# C 盘空间根治方案

> 2026-10-19 制定
> 起因：C 盘只剩 8G / 90% 已用，`C:\Users\Administrator\.workbuddy` 占约 2GB

---

## 病根在哪

不是"某个会话占的"，是 WorkBuddy 的运行目录整个建在 C 盘，而且**日志不轮转**。

### 实测数据

| 目录 | 体积 | 增长速度 |
|---|---|---|
| `logs/` | 867M（原 979M，已清过一轮） | **每天 100~160 MB** |
| `binaries/` | 599M | 固定（内置 Node/Python/Git） |
| `plugins/` | 343M | 慢涨 |
| `projects/` | 68M | 慢涨 |

### 真正的大头是沙箱日志不轮转

```
20261017:  231 个文件,  99 MB
20261018:  199 个文件, 152 MB
20261019:   40 个文件, 159 MB     ← 今天还没过完

单文件：
  sandbox_center_26684_000.log   100.1 MB   ← 单个就 100M
  sandbox_center_26684_001.log    56.7 MB
```

**一个进程（26684）写了一整天，攒出 156MB。**

### 为什么官方配置管不住

翻 `app.asar` 的结果：

```javascript
// 日志清理只对这个格式生效
cleanupOldLogsAsync() {
  let e = new Date;
  e.setDate(e.getDate() - this.retentionDays);
  let n = this.formatDate(e), r = `${this.filePrefix}-`;
  for (let e of i.filter(e => e.startsWith(r) && e.endsWith('.log')))
    ...
}
```

- 它只清 `prefix-YYYY-MM-DD.log` **这种命名格式的日志**
- **`sandbox_*.log` 不符合该格式，永远不会被自动清理**
- `retentionDays` 虽然存在（默认 30），但只是 `BufferedFileLogger` 的构造参数，
  **没有暴露成用户配置项** —— `settings.json` 里只有 8 个键，没有它

结论：**官方没有开关能解决，只能自己动手。**

---

## 方案一：迁移（搬走 2GB）

见 `迁移WorkBuddy到D盘.md`，脚本已写好。

**这是治标 —— 搬走了但还会继续涨。**

---

## 方案二：定期清理（治本）

### 手动清理

运行 `cleanup_logs.bat`（右键以管理员身份运行）。

策略保守，不会误伤：

| 删什么 | 不删什么 |
|---|---|
| `*.expired-*` 过期归档 | 当天的目录 |
| 3 天前的日期目录 | 最近 3 天 |
| 3 天前修改过、且单文件 > 80MB 的 | 保留期内的大文件（正在被写） |

顶部可改：

```bat
set "KEEPDAYS=3"        rem 保留天数
set "BIGFILE_MB=80"     rem 超大文件阈值
```

### 自动清理（推荐）

运行 `install_autoclean_task.bat`，注册成 Windows 计划任务：

```
任务名: WorkBuddyLogCleanup
时间  : 每天 03:07
```

设 03:07 而不是 03:00，是避开系统其它定时任务的高峰。
脚本里 `/Z` 参数保证**错过计划（电脑关机的日子）会尽快补跑** —— 否则那几天日志就白堆了。

取消：

```cmd
schtasks /Delete /TN "WorkBuddyLogCleanup" /F
```

---

## 完整的根治组合

两个一起做，才算根治：

```
① 迁移到 D 盘        →  C 盘立刻腾出 2GB
② 每天自动清理日志    →  防止再堆回来
```

只做①，C 盘几个月后照样会满。
只做②，能省 300~500MB，但省不了 binaries/plugins 那 1GB。

---

## 我已经清了多少

- 删掉 `10-10` / `10-11` 两个 expired 归档目录，**释放 112MB**（979M → 867M）
- 剩下 6 个目录（10-09、10-12 ~ 10-16，合计 154.8MB）**被系统的安全删除机制拦住了**
  （报 `safe-delete / trash-failed`）—— 这个拦截是对的，不该绕过

剩余的这 154.8MB 请你手动删，或跑 `cleanup_logs.bat` 一次性清掉。

---

## 补充：沙箱日志为什么会这么大

**我自己是帮凶。** 今天早上查"谁占了 C 盘"时，我用了：

```bash
du -sh /            # 扫全盘，输出几百行
find /c/Users/... -type f -size +20M   # 扫用户目录
```

这些命令的**每一行输出都被完整写进沙箱日志**。查问题的命令本身成了问题的一部分。

以后排查磁盘占用应该：

- 用 `ls` + 定点 `du`，不用 `du -sh /`
- 用 `Get-ChildItem -Recurse` 限定到具体目录
- 输出多的命令先想一下"这会写多少进日志"

---

## 顺带：`.tmp` 文件也在积累

那 5 个 expired 目录里有 `.tmp-16988-1791820950204` 这类临时文件，
是进程异常退出留下的。清理脚本的 `/s`（递归）会一并带走。
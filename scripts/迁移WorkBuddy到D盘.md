# WorkBuddy 运行目录迁移到 D 盘

> 生成时间：2026-10-19
> 起因：C 盘只剩 8G / 90% 已用，`C:\Users\Administrator\.workbuddy` 占了约 **2GB**

---

## 一句话结论

**能迁。** WorkBuddy 官方支持 `WORKBUDDY_CONFIG_DIR` 环境变量指定运行目录。

但**必须先完全退出 WorkBuddy 再搬**，因为 `workbuddy.db` 是正在写入的 SQLite（带 WAL）。

---

## 原理

`app.asar` 里的路径解析逻辑（从反编译结果确认）：

```javascript
resolveConfigDir() {
  let e = process.env.WORKBUDDY_CONFIG_DIR?.trim();
  if (e) return e;                                    // ← 优先级最高
  let t = process.env.WORKBUDDY_DATA_FOLDER_NAME?.trim() || '.workbuddy';
  return path.join(os.homedir(), t);                 // ← 默认 C 盘
}
```

所以设 `WORKBUDDY_CONFIG_DIR` 就能覆盖默认路径。

> 注意：`WORKBUDDY_LOG_DIR` 之类**不存在**。代码里有个 `resolveLogDir()`，
> 但它走的是 `LOCALAPPDATA`，管的是系统级日志，不是 `.workbuddy/logs`。
> 要搬 `.workbuddy/logs` 只能整体搬。

---

## 要搬多少

| 目录 | 体积 | 说明 |
|---|---|---|
| logs | 955 M | 诊断日志，每天涨几十到上百 M |
| binaries | 599 M | 内置 Node / Python / Git 运行时 |
| plugins | 343 M | 插件缓存与安装记录 |
| projects | 68 M | 会话记录 |
| blobs / cache / 其他 | 约 100 M | 图片、缓存 |
| **合计** | **约 2 GB** | |

---

## 操作步骤（三步，顺序不能乱）

### 第 1 步：备份 + 复制

1. **完全退出 WorkBuddy**（托盘图标也退，或任务管理器结束 `WorkBuddy.exe`）
2. 右键 `migrate_01_copy.bat` → 以管理员身份运行
3. 脚本会检查进程、复制到 D 盘、设置环境变量、比对文件数

### 第 2 步：改名留存（不删数据）

3. 重新打开 WorkBuddy，确认这几项：
   - 能正常登录
   - **历史会话能看到**（这是数据库搬对没搬对的关键标志）
   - 插件、Skills 都在
   - 当前这个对话还在
4. 全部正常后，退出 WorkBuddy，运行 `migrate_02_cleanup.bat`
   —— 这一步只是把 C 盘目录**改名**为 `.workbuddy.old`，**不删任何东西**

### 第 3 步：真正删除

观察 1-2 天，确认一切正常后运行 `migrate_03_delete.bat`。
会要求输入大写 `YES` 才执行。

---

## 出问题怎么办

运行 `migrate_rollback.bat` 一键还原，或手动：

```cmd
ren C:\Users\Administrator\.workbuddy.old .workbuddy
reg delete "HKCU\Environment" /v WORKBUDDY_CONFIG_DIR /f
```

---

## 为什么设计成三步

| 设计 | 原因 |
|---|---|
| 先复制不删除 | 程序没完全退出就搬，SQLite 会不一致，**可能损坏数据库** |
| 先改名不删除 | 出问题时能立刻改回来，观察一两天再真删 |
| 每步都要确认进程已退出 | `workbuddy.db` 带 WAL（`-wal` / `-shm`），运行中复制会丢数据 |
| 删除要输 `YES` | 不可逆操作，得让人明确知道在做啥 |

---

## 迁移后还想彻底解决增长问题

`.workbuddy/logs` 每天涨几十到上百 MB，迁到 D 盘只是换了位置，**还会继续涨**。

根治办法（如果 WorkBuddy 支持配置项）：限制日志保留天数，或定期清理
`logs/*.expired-*`。没有官方开关的话，可以做个定时任务：

```bat
:: 每周一删掉 7 天前的 expired 日志
forfiles /p "%USERPROFILE%\.workbuddy\logs" /D -7 /S /C "cmd /c rmdir @path" /Q
```

---

## 这次踩的坑（同一晚）

**sdkmanager 装完 SDK 不退出**，空挂 11 小时占 699 MB 内存：

```
PID 7116  java  启动于 2026-10-18 21:42:03  线程数=1
SDK 文件时间戳停在 21:44（也就是两分钟就装完了）
```

装完类的命令（`sdkmanager` / `npm install` / `mvn` / `pip install`）
**不能只看"输出跑完了"**，要 `Get-Process` 确认进程真的退了。
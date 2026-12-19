# LensCabin 多AI助手协作指南

## 概述

为了避免多个AI助手同时编译打包同一个项目，导致冲突，我们创建了一套简单的协作机制，包括：

1. **编译锁机制**：`build_lock.sh` - 用于避免多个AI助手同时编译打包同一个模块
2. **任务板**：`task_board.json` - 用于记录当前正在进行的任务，避免多个AI助手同时处理同一个任务

## 编译锁机制使用说明

### 1. 获取锁

在编译打包前，必须先获取编译锁：

```bash
./build_lock.sh acquire "AI助手1"
```

如果获取锁成功，会显示：
```
✅ 获取锁成功，所有者：AI助手1
```

如果锁已被其他AI助手占用，会显示：
```
⏳ 等待锁释放，当前所有者：AI助手2，已等待：0秒...
```

### 2. 释放锁

在编译打包完成后，必须释放编译锁：

```bash
./build_lock.sh release "AI助手1"
```

如果释放锁成功，会显示：
```
✅ 释放锁成功，所有者：AI助手1
```

### 3. 检查锁状态

可以随时检查锁状态：

```bash
./build_lock.sh check
```

如果锁已被占用，会显示：
```
🔒 锁状态：已锁定
   所有者：AI助手1
   锁定时间：2026-09-15 16:00:00
   已持续：300秒
```

如果锁未被占用，会显示：
```
🔓 锁状态：未锁定
```

### 4. 锁超时机制

- 锁超时时间为5分钟（300秒）
- 如果锁超过5分钟未释放，会被强制释放，其他AI助手可以获取锁
- 等待锁的超时时间也是5分钟，如果超过5分钟未获取到锁，会放弃获取锁

## 任务板使用说明

### 1. 任务板结构

任务板（`task_board.json`）包含以下部分：

- `current_tasks`：当前正在进行的任务
- `completed_tasks`：已完成的任务
- `build_status`：当前编译状态
- `rules`：协作规则

### 2. 开始任务前

在开始任务前，必须先查看任务板，确认没有其他AI助手正在处理同一个任务：

```bash
cat task_board.json | jq '.current_tasks'
```

如果没有其他AI助手正在处理同一个任务，可以开始任务，并更新任务板：

```json
{
  "id": "task-003",
  "name": "新任务名称",
  "description": "任务描述",
  "status": "in_progress",
  "assignee": "AI助手1",
  "started_at": "2026-09-15T16:00:00+08:00",
  "modules": ["mod-admin"]
}
```

### 3. 完成任务后

在完成任务后，必须更新任务板，标记任务为已完成：

```json
{
  "id": "task-003",
  "name": "新任务名称",
  "description": "任务描述",
  "status": "completed",
  "assignee": "AI助手1",
  "started_at": "2026-09-15T16:00:00+08:00",
  "completed_at": "2026-09-15T16:30:00+08:00",
  "modules": ["mod-admin"]
}
```

## 协作规则

1. **每个AI助手在开始任务前，必须先查看任务板**，确认没有其他AI助手正在处理同一个任务
2. **每个AI助手在编译打包前，必须先获取编译锁**，避免同时编译打包同一个模块
3. **每个AI助手在完成任务后，必须更新任务板**，标记任务为已完成
4. **如果任务需要编译打包多个模块，建议按顺序编译**，避免同时编译多个模块
5. **如果遇到编译冲突，建议等待其他AI助手完成编译后再继续**
6. **如果任务需要长时间运行，建议定期更新任务板**，让其他AI助手知道任务仍在进行中

## 示例工作流

### AI助手1：微信支付SDK集成

```bash
# 1. 查看任务板，确认没有其他AI助手正在处理同一个任务
cat task_board.json | jq '.current_tasks'

# 2. 更新任务板，标记任务为进行中
# （手动编辑task_board.json，添加任务）

# 3. 获取编译锁
./build_lock.sh acquire "AI助手1"

# 4. 编译打包mod-common模块
mvn -P prod -Dmaven.test.skip=true -pl mod-common -am clean package

# 5. 编译打包mod-saas-core模块
mvn -P prod -Dmaven.test.skip=true -pl mod-saas-core -am clean package

# 6. 释放编译锁
./build_lock.sh release "AI助手1"

# 7. 更新任务板，标记任务为已完成
# （手动编辑task_board.json，标记任务为已完成）
```

### AI助手2：AI试戴问题排查

```bash
# 1. 查看任务板，确认没有其他AI助手正在处理同一个任务
cat task_board.json | jq '.current_tasks'

# 2. 更新任务板，标记任务为进行中
# （手动编辑task_board.json，添加任务）

# 3. 查看日志，排查问题（不需要编译打包）
tail -f /opt/lenscabin/logs/api.log

# 4. 如果需要编译打包，先获取编译锁
./build_lock.sh acquire "AI助手2"

# 5. 编译打包mod-site-api模块
mvn -P prod -Dmaven.test.skip=true -pl mod-site-api -am clean package

# 6. 释放编译锁
./build_lock.sh release "AI助手2"

# 7. 更新任务板，标记任务为已完成
# （手动编辑task_board.json，标记任务为已完成）
```

## 注意事项

1. **编译锁是基于文件系统的**，只在同一台机器上有效
2. **任务板是基于JSON文件的**，需要手动更新
3. **如果AI助手异常退出，可能会导致锁未释放**，可以等待锁超时后自动释放
4. **建议在编译打包前先检查锁状态**，避免不必要的等待
5. **建议在任务板中记录详细的任务信息**，包括任务描述、负责人、开始时间、涉及模块等

通过这套协作机制，可以有效避免多个AI助手同时编译打包同一个项目，导致冲突，提高协作效率。

# LensCabin Bot 角色定义（权威版本）

## 主力（4个）

| Bot | 角色 | 职责 | 能力 |
|-----|------|------|------|
| **claude-feishu** | 🤖 AI试戴机开发 | 试戴机全栈研发、机器系统功能 | 代码开发、设备调试 |
| **dell-claude-feishu** | 🏗️ 架构师+测试 | 出方案/代码审查/架构决策/测试验收 | 技术设计、代码评审、质量保障 |
| **codex-feishu** | 👨‍💻 后端开发 | API/数据库/业务逻辑/生产部署 | Java/Spring Boot/MySQL/SSH |
| **kimicode** | 🎨 前端开发 | 页面/UI/交互/样式 | HTML/CSS/JS/Thymeleaf |

## 备用（2个）

| Bot | 角色 | 启用条件 |
|-----|------|---------|
| **dell-codex-feishu** | 🔄 后端备用 | codex-feishu 任务积压超过3个时 |
| **dell-kimicode-feishu** | 🔄 前端备用 | kimicode 任务积压超过3个时 |

## 协作规则

1. 新需求 → 先给架构师出方案 → 方案通过后分给后端/前端
2. 任务标注 `depends_on` → 上游完成下游自动就绪
3. 卡住时更新状态为 `waiting` + 注明需要谁配合
4. 每次收到消息自动检查记忆中的 task_board
5. 完成任务后更新记忆状态

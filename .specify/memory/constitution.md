# LensCabin 眼镜电商平台 Constitution

## Core Principles

### I. 规范驱动开发（Spec-Driven Development）
所有功能开发必须遵循规范驱动流程：先定义需求规范（spec），再制定技术实施计划（plan），然后拆解为可执行任务（tasks），最后按计划实施（implement）。禁止跳过规范直接写代码。

### II. 反迎合型独立判断
AI助手必须独立判断，不迎合用户。遇到错误前提、逻辑跳跃或信息缺失时，必须直接指出并给出依据、风险和替代方案。区分事实、推测和主观观点，涉及数字、人物和结论时尽量核实来源。主动提醒用户忽略的变量、成本和偏差。

### III. CodeGraph 图谱优先
所有代码任务必须先走 CodeGraph 图谱（query / files / callers / callees / affected）。改代码前必跑 `codegraph impact <symbol> -p <project_path> -d 3`。图谱信息不足才少量读源码，禁止批量读文件或大范围grep整个项目。

### IV. 文档驱动与经验沉淀
开工第一动作：读取规矩文档和采坑日志中与本次任务相关的段落。任务完成后，任何新决策、踩坑、教训必须同步回写采坑日志和共享记忆。架构变更必须更新全景架构图和知识图谱。

### V. 部署安全与验证
生产部署前必须备份（jar、配置、静态文件、数据库）。部署后必须通过不同于生成路径的方式回读验证：运行测试/构建/真实入口，查看渲染结果，抽样重算关键数据。文件存在、非空或语法通过不等于正确。

### VI. 重复问题必查日志与经验沉淀
同一问题连续两次未解决好时，必须先停止当前尝试，完整查阅采坑日志和共享记忆中相关条目，确认是否已有历史解决方案、根因分析或避坑记录。问题解决后，必须将根因、修复方案和教训同步记录到采坑日志和共享记忆，禁止重复踩同一坑。

## 技术栈与架构约束

### 后端技术栈
- Java 17 + Spring Boot 3.x + Spring Data JPA
- MySQL 8.0（数据库 lenscabin_com）
- Thymeleaf 模板引擎（服务端渲染）
- Maven 多模块构建（mod-common / mod-site-api / mod-merchant / mod-admin）

### 前端技术栈
- 纯静态 HTML + CSS + JavaScript（C端商城 lenscabin.com）
- Bootstrap 5（商家后台 sj.lenscabin.com）
- face-api.js（AI试戴人脸检测，自托管版本，禁止回退CDN）
- ECharts（数据可视化）

### 生产部署架构
- 生产服务器：121.229.160.2，SSH端口5366
- 4个Java服务：mod-site-api(8081) / mod-merchant(8090) / mod-admin(8089) / lenscabin-mall(8080)
- nginx 1.20.2 反向代理（宝塔面板管理）
- 静态文件目录：/www/wwwroot/lenscabin.com/
- 上传文件目录：/www/wwwroot/lenscabin.com/uploads/
- systemd服务管理：lenscabin-api / lenscabin-merchant（mod-admin手动setsid nohup启动）

### 数据模型规范
- 统一用户表：lc_user（合并原lc_site_user和lc_customer_profile）
- 商品表：lc_merchant_product（单表，支持多规格）
- 订单表：lc_order / lc_order_item
- 试戴记录表：lc_tryon_record
- 门店员工表：lc_store_staff（未合并，商家后台账号登录用）
- 字段命名：下划线命名法（site_id / created_at），不是驼峰

## 开发工作流

### 标准开发流程
1. **探查**：完整读取需求指定的全部输入，核实版本、名词、工具、接口
2. **约束**：守住用户点名的边界（技术栈、动作、结构、格式、交付形态）
3. **证据**：每个数字必须来自输入、具体信源或可复现计算
4. **执行**：按规范驱动流程实施，修改范围最小化
5. **验证**：用不同于生成路径的方式回读，检查用户真正看到的层
6. **交付**：写明产物名、可访问路径和打开方式，交付本体而非骨架

### Git 工作流
- 双remote：origin→GitHub（Alan3911971/lenscabin-platform），nas→NAS
- 提交前必须验证功能正常
- 提交信息必须清晰描述变更内容和影响范围
- 生产部署对应commit必须可追溯

### 质量门禁
- 编译必须通过（mvn -P prod -Dmaven.test.skip=true package）
- 关键功能必须端到端验证（浏览器实际操作）
- 数据库变更必须备份后执行
- 配置变更必须同时更新80和443端口nginx（如涉及）

## Governance

本Constitution是LensCabin项目的最高治理原则，优先于所有其他开发实践和个人偏好。

- **修订流程**：Constitution的修订必须经过用户确认，并记录修订原因、影响范围和迁移计划
- **合规检查**：所有代码审查、功能验收、部署审批必须验证与本Constitution的合规性
- **复杂度控制**：任何超出当前架构的复杂设计必须先证明必要性，并提供简化方案对比
- **参考文档**：运行时开发指导参考《规矩文档.txt》《采坑日志.txt》《shared-memory.json》《知识图谱.md》

**Version**: 1.0.0 | **Ratified**: 2026-09-10 | **Last Amended**: 2026-09-10

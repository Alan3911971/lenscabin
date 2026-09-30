# LensCabin 平台 - AI 工作指南

## ⚠️ 重要：工作区绝对路径

**当前工作区绝对路径**: `/root/remote-workspace/lenscabin-platform`

**所有文件操作必须使用此绝对路径开头**，禁止使用相对路径（如 `.`、`./`、`../`）。

### 正确示例
```bash
ls -la /root/remote-workspace/lenscabin-platform/
cat /root/remote-workspace/lenscabin-platform/pom.xml
cd /root/remote-workspace/lenscabin-platform && mvn clean package
```

### 错误示例
```bash
ls -la .           # ❌ 相对路径，会报错
cat pom.xml         # ❌ 相对路径
./mvnw clean        # ❌ 相对路径
```

## 项目概述

LensCabin 是面向眼镜行业的全链路新零售 SaaS 平台，采用「总部 + 门店」二级管理架构。

| 层级 | 应用 | 端口 | 入口 |
|------|------|------|------|
| 消费者 | mod-site-frontend | 8080 | https://lenscabin.com/ |
| API | mod-site-api | 8081 | https://lenscabin.com/api/ |
| SaaS+门店后台 | mod-admin | 8089 | https://lenscabin.com/admin/ |
| 商家后台 | mod-merchant | 8090 | https://lenscabin.com/merchant/ |

## 技术栈

- **后端**: Java 17 + Spring Boot + JPA + Thymeleaf
- **数据库**: MySQL 8.0 (70 张 lc_ 表)
- **前端**: Thymeleaf + Bootstrap 5.3.3 + Chart.js + Font Awesome
- **架构**: 7 Maven 模块
- **AI**: OmniRoute 网关 + 4 探针
- **部署**: Nginx + 4 Java JAR + MySQL

## 代码模块布局

```
/root/remote-workspace/lenscabin-platform/
├── pom.xml                    根 reactor
├── mod-common/               共享 entity + repository
├── mod-saas-core/            Service 层
├── mod-site-api/             REST API
├── mod-site-frontend/        消费者商城
├── mod-admin/                SaaS管理+门店后台
├── mod-merchant/             商家后台 ERP
├── mod-data-init/            数据初始化
└── db/schema-mysql.sql       数据库 schema
```

## 开发规矩

1. **所有文件操作使用绝对路径** `/root/remote-workspace/lenscabin-platform/`
2. **修改代码前先备份**，修改后必须测试
3. **Java 代码修改后需要重新编译部署**
4. **数据库操作谨慎**，先备份再执行
5. **生产环境操作必须确认**

## 相关文档

- `CLAUDE.md` - Claude Code 使用指南（更详细）
- `LensCabin开发文档_v2.0.md` - 开发文档
- `LensCabin开发方案_v1.0.md` - 开发方案
- `DEPLOY.md` - 部署文档
- `README.md` - 项目说明

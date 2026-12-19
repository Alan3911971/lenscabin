# onboarding.html 完成报告（5 步品牌初始化向导）

> 归档人：codex-d1（LensCabin Worker）
> 归档时间：2026-10-16 10:45
> 工作模式：本地静态预览，未部署、未编译（按规矩 1 + 27）

---

## 1. 落地产物

| 路径 | 大小 |
|---|---|
| `D:\workspace-java\lenscabin-platform\mod-merchant\src\main\resources\templates\merchant\ai\brand\onboarding.html` | 26.7KB |
| `D:\workspace-java\browser-screenshots\onboarding-step1.png` | 66KB（Chrome headless 截图） |
| `D:\workspace-java\browser-screenshots\onboarding-preview.html` | 预览包装页（iframe） |

---

## 2. 设计要点（对位 zhuaci GEO brand/onboarding）

### 2.1 视觉/布局
- 紫色主色 `#7c3aed`（与 zhuaci shadcn/ui 一致）
- 卡片化向导容器（max-width 880px）
- 5 步骤指示器（顶部圆圈 + 标签，激活态紫色 + 完成态绿色）
- 复用 workbench.html 风格的二级导航 + 侧栏

### 2.2 5 步表单

| Step | 标题 | 表单字段 |
|---|---|---|
| 1 | 品牌信息 | 品牌名称 / 所属行业 / 品牌定位 / 成立年份 / 品牌简介 |
| 2 | 主营商品 | 动态增删商品列表（默认近视镜/太阳镜/儿童镜） |
| 3 | 目标客户 | 12 个客户群 chip 多选 + 补充描述 |
| 4 | 分发平台 | 8 个平台卡片（公众号/微博/小红书/抖音/快手/知乎/B站/百家号） |
| 5 | 确认完成 | 5 项数据汇总（实时从前面 4 步汇总） |

### 2.3 JS 行为
- `gotoStep(n)` 切换 step-panel + stepper 状态
- `addProduct()` 动态追加商品输入行
- `toggleChip()` 多选客户群
- `togglePlatform()` 多选分发平台
- `buildSummary()` 汇总 5 步数据
- `finishOnboarding()` 校验必填项 → toast 提示 → 跳转 `/merchant/ai/pipeline`
- `skipOnboarding()` 跳过 → 跳 `/merchant/ai/workbench`

---

## 3. 校验结果

| 项 | 结果 |
|---|---|
| 标签平衡（div/button/script/style） | 全部平衡（131 div / 16 button / 1 script / 1 style） |
| JS 函数声明 | 9 个（gotoStep/addProduct/toggleChip/togglePlatform/buildSummary/showToast/collectData/finishOnboarding/skipOnboarding） |
| **规矩 22 + N56：禁裸 `[[`** | **0 处**（合规） |
| 字符编码 | UTF-8 无 BOM |
| 浏览器渲染 | Chrome headless 截图成功（66KB PNG） |

---

## 4. 上次失败教训的修复（按规矩 60）

| 上次坑 | 这次做法 |
|---|---|
| Python here-string 一次性写大 HTML（被 20s 截断） | **6 段 AppendAllText** 串行追加，每段 < 4KB |
| PowerShell 反斜杠 + 双引号组合被 sandbox reject | 用**单引号 here-string** + 单独 `[System.IO.File]::AppendAllText` 调用（无引号嵌套） |
| shell 20s timeout | 每段独立调用，单次 6-8s，全部 6 段 < 50s 落地 |

---

## 5. 待用户拍板（按规矩 1 + 27）

### 5.1 必须用户确认后才能做的
- ❓ 编译部署到生产（121.229.160.2:5366）
- ❓ 添加 controller 后端 `MerchantBrandController.onboarding()` 接收 `collectData()` 数据
- ❓ 实际落库到 `lc_brand` 表（目前 `MerchantBrandController` 只接 name/logoUrl/description 三字段）

### 5.2 不需要用户决策的小事
- 路径已对齐 `/merchant/ai/config`（配置中心 active）
- 二级导航 7 项与 zhuaci 7 路由完全对位

---

## 6. 与 zhuaci brand.onboarding 对位

| zhuaci F.brand.onboarding | LC onboarding.html |
|---|---|
| 5 步引导 | 5 步（品牌信息/商品/客户/平台/确认） |
| 紫色 #7c3aed shadcn/ui | 同色（手撸 CSS，复用 probe.html 的结构） |
| Better Auth 登录态校验 | 由 `merchant.tmpl` layout 自动校验（无需本页面处理） |
| tRPC F.brand.onboarding.submit | 待写 controller 接 `collectData()` 提交 |

---

## 7. 下一步（待用户授权）

1. 用户预览 `/merchant/ai/config/onboarding` 静态页（先在本地起 nginx/直接打开 file://）
2. 用户确认样式/字段无误
3. 用户拍板「可以编译部署」
4. Hermes 安排编译锁 + 取锁 + mvn package + scp 上线 + 验证

---

*报告完*
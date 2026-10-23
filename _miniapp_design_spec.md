# 小程序视觉重设计规范（2026-10-23）

## 一、目标基准
- 目标稿：`D:\workspace-java\lenscabin-platform\_miniapp_redesign_preview.html`（单文件，含全部样式与目标版式，已由用户逐屏确认）
- 目标稿里每页是 `<div class="pg" id="pg-XXX"> ... </div>` 段落；所有 CSS 在同一文件的 `<style>` 里。
- **提取方法**：`grep -n 'id="pg-XXX"' _miniapp_redesign_preview.html` 定位行号，读该段落（到下一个 `<!-- =====` 注释为止）；再 `grep` 段落里出现的 class 名到 `<style>` 里找对应规则。

## 二、尺寸换算（必须遵守）
目标稿按 **375px 宽手机**绘制；小程序 `750rpx = 375px`，所以 **1px = 2rpx**。
- `padding:16px` → `32rpx`
- `border-radius:16px` → `32rpx`（目标稿卡片常见 14~18px → 28~36rpx）
- `font-size:13.5px` → `27rpx`
- `gap:9px` → `18rpx`
- 目标稿里的 `aspect-ratio`、`box-shadow`、`linear-gradient` 直接照搬数值换算。

## 三、设计 token（统一变量语义，直接写死数值即可）
| 语义 | 值 | 目标稿变量 |
|---|---|---|
| 页面背景 | `#f8f7f5` | --bg |
| 卡片底 | `#ffffff` | --card |
| 主文字 | `#1a1a1a` | --ink |
| 次要文字 | `#6b6862` | --ink2 |
| 辅助/占位文字 | `#a6a29a` | --ink3 |
| 分割线 | `#e5e2db` / 浅底分割 `#f0ede7` | --line |
| 强调红 | `#b3322a` | --accent |
| 资产金 | `#c9a35f` | 渐变 `linear-gradient(90deg,#c9a35f,#e0c08a)` |
| 卡片圆角 | `28rpx` | 14px |
| 卡片阴影 | `0 2rpx 4rpx rgba(26,26,26,.03), 0 16rpx 48rpx rgba(26,26,26,.05)` | |
| 页面左右边距 | `32rpx` | 16px |
| 主按钮 | 高 `88rpx`、圆角 `18rpx`、底 `#1a1a1a`、白字 `29rpx/650` | |
| 禁用态 | 灰底 `#ece9e3` + 字 `#a6a29a` | |

字号阶梯（rpx）：大标题 44 / 页面标题 34 / 卡片标题 30 / 正文 27 / 次要 24 / 辅助 21 / 角标 18。

## 四、硬性红线（违反=返工）
1. **禁止改任何 `.js` 文件**（业务逻辑、接口、字段名一律不动）。
2. **禁止删改 wxml 里的** `bind*`、`catch*`、`wx:if`、`wx:elif`、`wx:else`、`wx:for`、`wx:key`、`data-*`、`open-type`、`dataset`、`{{ }}` 表达式内容、**以及任何已有 `<view>/<text>` 承载的业务数据与分支**。
3. wxml 只许做三件事：① 给容器换/补 class 名；② 增删**纯装饰性** view/text（如图标位、分隔线、留白块）；③ 调整层级结构以匹配目标稿卡片/网格版式（但要保证每个数据节点仍完整渲染，不能漏商品、漏订单、漏列表项）。
4. wxss 可以**整文件重写**，但必须覆盖原 wxml 里出现的所有 class（可用脚本自查：提取 wxml 全部 class 名 ∩ wxss 选择器，缺失的要补）。
5. emoji 原则上替换为线性几何图形（view 画方块/圆角/线条），但**不影响功能**为前提；不能确定的保留原 emoji。
6. 不做任何选择性隐藏、不做 Feature Flag；不新增/删除页面；不动 `app.json`。
7. 单位统一用 **rpx**，禁止出现 px（除 1rpx 细线）。

## 五、验收自查（每个页面改完必须跑）
```bash
cd /d/workspace-java/lenscabin-platform
python - <<'EOF'
import io,re,os
d='lenscabin-miniapp/pages/<PAGE>/'
import glob
for wxml in glob.glob(d+'*.wxml'):
    w=io.open(wxml,encoding='utf-8').read()
    classes=set()
    for m in re.findall(r'class="([^"]*)"',w):
        for c in re.split(r'\s+',m):
            if c and '$' not in c and '{' not in c: classes.add(c)
    wx=io.open(glob.glob(d+'*.wxss')[0],encoding='utf-8').read()
    miss=sorted(c for c in classes if ('.'+c) not in wx)
    print(os.path.basename(wxml),'缺样式:',miss)
EOF
```
要求输出 `缺样式: []`（允许极少数纯布局 wrapper 缺失，但需在报告里列出说明）。
另需 `node --check` 不涉及（js 未改）；wxss 不允许出现 `css` 变量以外的语法错误（微信小程序**不支持** `var()` 之外的复杂函数、不支持 `*通配符`？——允许 class 级选择器，禁止属性选择器与 `:hover` 伪类）。

## 六、冲突避免
每个页面组**只改自己负责的目录**，绝对不要动其他页、不要动 `app.wxss`（主线程统一维护）。

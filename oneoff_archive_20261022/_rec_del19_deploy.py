# -*- coding: utf-8 -*-
"""LC-DEL19-1010 部署完成后的记账：日志 / 踩坑 / 共享记忆 / 知识图谱 / 任务板"""
import io, os, json

def append(p, text):
    """按原文件换行符追加"""
    if os.path.exists(p):
        s = io.open(p, encoding='utf-8', newline='').read()
        crlf = s.count('\r\n') * 2 > s.count('\n')
        if not s.endswith('\n'):
            text = '\n' + text
        if not text.endswith('\n'):
            text += '\n'
        if crlf:
            text = text.replace('\n', '\r\n')
        io.open(p, 'a', encoding='utf-8', newline='').write(text)
        print('appended ->', p, '(CRLF)' if crlf else '(LF)')
    else:
        io.open(p, 'w', encoding='utf-8', newline='').write(text)
        print('created  ->', p)

# ---------- 1. 工作日志 ----------
LOG = """
## 21:45 删除 19 个平台 LC-DEL19-1010 —— 已编译部署上线

- 部署前校验：类清单 生产 103 / 新 103，**零丢失**；jar 内 `.bak` = 0；
  字节码校验 12 个已删 code 全为 0（DUODUO_VIDEO/XIMALAYA/HUYA/DOUYU/HUOSHAN/MIAOPAI/
  MEIPAI/INFOQ/TIANYA/QQKD/TANTAN/OASIS），保留项 DOUYIN/KUAISHOU/XIAOHONGSHU/BILIBILI/
  TOUTIAO/MOMO/PEARVIDEO/MEITUAN 全为 1。
- 部署：备份 `backup/mod-merchant.jar.bak-20261010-2135-pre-del19` → scp（5m08s，
  md5 两端一致 `1e249c035a9321a2f5a85355784aa5ec`）→ `bash deploy_merchant.sh`
  → 21:42:36 Started，pid 3297436 监听 8090，systemctl active，无新增 ERROR。
- 线上复核：生产 jar 内两份模板，9 个已删平台关键词（喜马拉雅/虎牙/斗鱼/花椒/多多视频/
  美拍/秒拍/探探/绿洲）**全为 0**；两页 5 元素清单各 36 条。
- 编译锁：取锁 owner=workbuddy-agent，部署后已释放。
- ★ 追加清理（本次新发现的两处漏网）：
  1) 绑定页 `PLATFORM_META`（零引用死代码）里还有 XIMALAYA 与 PDD 两条 → 已删。
  2) 分发页 `DS_GROUPS`（**被引用**，第 253 行展开成 `DS_PLATFORMS`）里还有
     小红书商家号 / 美拍 / 多多视频 / 拼多多 四条 → 已删（47→43）。
     **企鹅号保留**（它是图文号 QIEHAO，用户删的是「企鹅」直播）。
"""
append('.workbuddy/memory/2026-10-10.md', LOG)

# ---------- 2. 踩坑日志 ----------
PIT = """

## 2026-10-10 21:45 · 删平台只改 5 处仍会漏：还有 DS_GROUPS 与 PLATFORM_META
**现象**：删 19 个平台时四处（总表/Java/绑定页/分发页）+ 服务端脚本都改完了，
打完包一查 jar 内模板，绑定页还残留 1 处「喜马拉雅」、分发页还残留「美拍」「多多视频」
「小红书商家号」「拼多多」。

**根因**：一个模板里不止一份平台清单。
- 绑定页：`PLATFORM_META`（第 73 行，**零引用死代码**）与生效的 `DS_PA_PLATFORMS` 并存，
  只删了后者。死代码里留着已删平台，不报错但会误导后来人。
- 分发页：`DS_GROUPS`（第 188 行，**被引用**——第 253 行展开为 `DS_PLATFORMS`）是一份
  独立的「可发布平台能力清单」（中文名 + 图标 + 类型，含 YouTube/TikTok 等海外平台），
  与账号绑定的 code 清单**不是一回事**，改清单时极容易漏。

**教训**：
1. 改平台清单前先枚举模板里**所有**平台清单变量，别只认自己上次改的那个：
   `grep -n "^var \|^const " 模板.html` 然后逐个看是不是平台清单。
2. 判断一份清单要不要同步改，看它**是否被引用**（grep 变量名出现次数 >1 就是被引用），
   被引用就必须同步删，否则界面上还会显示已删平台。
3. 死代码里的已删条目也要顺手清，别留坑。
4. **删之前先人工核对名字**：DS_GROUPS 里「抖音/快手/视频号/小红书」会被
   「抖音火山版」之类的子串匹配误判，`d in n or n in d` 的模糊匹配不能用，要列全量人工看。
   「企鹅号」（图文 QIEHAO）≠「企鹅」（直播），前者不能删。

**校验口径**（部署前必做，别只看本地源码）：
```
unzip -p 新jar BOOT-INF/classes/templates/... > /tmp/t.html
grep -a -c '喜马拉雅' /tmp/t.html      # 注意 -a，否则 BOM+CRLF 模板会返回 0
```
"""
append('踩坑日志.md', PIT)

# ---------- 3. 共享记忆 ----------
MEM = """

## 平台清单的「多份清单」陷阱（2026-10-10 LC-DEL19-1010 实锤）
改平台清单时，**一个模板里可能有多份平台清单**，只改生效的那份会漏：

| 文件 | 变量 | 是否生效 | 说明 |
|---|---|---|---|
| platform-accounts.html | `DS_PA_PLATFORMS` | ✅ 生效 | 账号绑定主清单（5 元素 code 清单） |
| platform-accounts.html | `PLATFORM_META` | ❌ 零引用死代码 | 旧清单，改它没用，但残留会误导人 |
| distribute.html | `DS_PA_PLATFORMS` | ✅ 生效 | 同主清单 |
| distribute.html | `DS_GROUPS` → `DS_PLATFORMS` | ✅ 生效 | **独立维度**：「可发布平台能力」清单（中文名+图标+类型，含海外平台），与账号绑定不是一回事 |

所以「删一个平台」的完整动作是 **6 处**：总表 + Java(PLATFORMS/SCAN_SUPPORTED/
SCAN_BLOCKED/CODE_ALIAS) + 绑定页(主清单 + PLATFORM_META) + 分发页(主清单 + DS_GROUPS)
+ 服务端 scan_bind.py(PLATFORM_PAGES/PLATFORM_CROP/userdata/专属前置块/tab 排除列表)。

**部署前校验必须用 jar 内模板**（不是本地源码），且 `grep` 要带 `-a`。
"""
append('共享记忆.md', MEM)

# ---------- 4. 知识图谱 ----------
KG = """

### 分发页 DS_GROUPS / DS_PLATFORMS（可发布平台能力清单）
- 位置：`distribute.html` 第 188 行 `var DS_GROUPS = [` → 第 253 行展开为 `DS_PLATFORMS`。
- 维度：中文名 + 图标文件名 + 内容类型（video/imageText/article），按 7 组展示
  （短视频 / 长视频影视 / 资讯号 / 社交社区 / 电商内容 / 海外 / 暂无发布通道）。
- 与账号绑定的 `DS_PA_PLATFORMS`（code 清单）**是两套独立数据**：前者回答「能发到哪些平台」，
  后者回答「绑了哪些账号」。2026-10-10 删 19 个平台后 47→43 条。
- ★ 注意「企鹅号」（图文 QIEHAO）与「企鹅」（直播）不是同一个平台，别误删。
"""
append('知识图谱.md', KG)

# ---------- 5. 任务板 ----------
p = 'task_board.lenscabin.json'
b = json.load(io.open(p, encoding='utf-8'))
for t in b['tasks']:
    if t['id'] == 'LC-DEL19-1010':
        t['status'] = 'done'
        t['progress'] = 100
        t['notes'] = (
            '【已完成部署 2026-10-10 21:45】删除 19 个平台（14 个 + 5 个直播）：'
            '喜马拉雅/QQ看点/探探/小红书商家/快手小店/抖音小店/天涯社区/绿洲/InfoQ/美拍/秒拍/'
            '抖音火山版/火山引擎/多多视频号 + 虎牙/斗鱼/企鹅/YY/花椒。'
            '★已上线：备份 backup/mod-merchant.jar.bak-20261010-2135-pre-del19 → scp（md5 一致 '
            '1e249c035a9321a2f5a85355784aa5ec）→ deploy_merchant.sh → 21:42:36 Started pid 3297436，'
            'systemctl active、无新增 ERROR。部署前校验：类清单 103/103 零丢失、jar 内 .bak=0、'
            '字节码 12 个已删 code 全 0。线上复核：两页模板 9 个已删关键词全 0、清单各 36 条。'
            '★部署前追加清理两处漏网：绑定页 PLATFORM_META 死代码里的 XIMALAYA/PDD；'
            '分发页 DS_GROUPS（被引用）里的小红书商家号/美拍/多多视频/拼多多（47→43，企鹅号保留）。'
            '规模：平台 55→36 / SCAN_SUPPORTED 47→35 / SCAN_BLOCKED 8→1（只剩 MOMO）/ 分类 8→6。'
            '★未决：库里 2 条孤儿记录 DUODUO_VIDEO(id=26)、HUOSHAN 是否清理（已问用户，未答复）。'
        )
        t['waiting'] = ['库里 2 条孤儿记录是否清理']
b['notes'] = (
    '[2026-10-10 21:45 workbuddy-agent] LC-DEL19-1010 **已部署上线**（pid 3297436，21:42:36 Started，'
    '无新增 ERROR，两页模板已删关键词全 0、清单各 36 条）。编译锁已释放。'
    '★给其他会话：改平台清单是 **6 处**同步——总表 + Java + 绑定页(DS_PA_PLATFORMS 与死代码 '
    'PLATFORM_META) + 分发页(DS_PA_PLATFORMS 与 DS_GROUPS) + 服务端 scan_bind.py；'
    'DS_GROUPS 是独立的「可发布平台能力清单」（含海外平台），被第 253 行引用，漏改会在界面上残留已删平台；'
    '「企鹅号」(QIEHAO 图文) ≠ 「企鹅」(直播)，别误删。'
    '★校验口径：unzip -p jar 内模板 + grep -a（不带 -a 对 BOM+CRLF 模板恒返回 0）。'
    '★未决：库里 DUODUO_VIDEO(id=26)、HUOSHAN 两条孤儿记录留着未删，等用户定。'
)
json.dump(b, io.open(p, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
print('board updated, tasks =', len(b['tasks']))

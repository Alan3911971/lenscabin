# -*- coding: utf-8 -*-
"""LC-HC11-1010 出码体检记账：工作日志 / 踩坑日志 / 共享记忆 / 知识图谱 / 任务板"""
import io
import json

LOG = """

## 23:45 平台扫码「出码体检」LC-HC11-1010（自查发起，非用户点名）

- 起因：梨视频的坑（配官网首页 → 拿不到码）说明「已配 36 个平台」里可能还有一批同病。
  静态审入口 URL，挑出 11 个「配的是官网首页/非登录页」的做体检。
- 结果：11 个里只有 2 个原本能出码（梨视频、得物），**9 个坏**。
  - 修好 3 个（改入口 + 改裁剪参数，服务端脚本，零编译）：
    大众点评 www.dianping.com/ → /login（跳 account.dianping.com/pclogin），CROP (0.71,0.28,0.86,0.48)
    企业微信 work.weixin.qq.com/ → /login，CROP (0.40,0.23,0.60,0.53)
    贴吧     tieba.baidu.com/ → passport.baidu.com/v2/?login，CROP (0.61,0.27,0.73,0.45)
    复验三家全部 qrv=ok（企业微信 crop_qr decoded ok (768,810)、贴吧 (462,486)）。
  - **确认无扫码登录 4 个**（待置灰，Java SCAN_BLOCKED，未动）：Soul、QQ空间、钉钉、简书。
  - **陌陌是假阳性**：首页那个码解出来是 http://www.immomo.com/download/qrcode（**App 下载码**，
    不是登录码），与当初美团 www.meituan.com 完全同款。陌陌维持 SCAN_BLOCKED 不动。
  - **飞书特殊**：accounts.feishu.cn 确实有真码（解码 {"qrlogin":{"token":...}}），但元素截图
    和整页截图一律 Timeout（页面持续动画，playwright 等不到稳定帧）→ 暂不可自动化，留专项。

- ★ 三大踩坑：
  1. **体检判定不能只看标记文件是否存在**：qrv_<slot> 里存的是 ok/no，只看存在性会把
     no_qr 全判成 OK（第一轮 11 个全绿就是这么来的）。必须读内容 == 'ok'。
  2. **/tmp/scan_bind 会堆积 200+ 历史残留标记**（含已删平台如喜马拉雅/YY直播），
     体检前必须清；但 bound_/scanned_ 要保留（删了会重复落库）。
  3. **元素截图解不出 ≠ 没有码**：大众点评/企业微信/贴吧 的 img 元素（138~157px）
     截图出来是占位/未渲染的图，只有整页截图能解 → 必须靠 PLATFORM_CROP 兜底，
     且 crop 要用 cv2 detectAndDecode 拿到像素框再换算比例（viewport 必须 1280x900）。

- ★ 体检方法（可复用，脚本已留在服务端 /opt/lenscabin-ai-publisher/_healthcheck.py）：
  把 scan_bind.py 复制到子目录再跑 —— BASE_DIR 随之改变，profiles 落隔离区，
  **不会污染真实登录态**；逐平台跑真实主流程，超时后读标记判定。
"""

PIT = """

### 2026-10-10 23:45 出码体检：判定口径与隔离方法（LC-HC11-1010）

**坑 1：qrv_ 标记文件的内容是 ok/no，不是"存在即成功"**
写体检脚本时只判断 `os.path.exists(mark_dir/qrv_<slot>)` 就判 OK，
结果 11 个平台里 9 个 no_qr 的全被判成 OK（第一轮输出全绿，差点被骗过去）。
`scan_bind.py` 里 `mark('qrv_%s' % slot, 'no')` 在失败分支也会写文件。
→ 必须 `read(...).strip() == 'ok'`。

**坑 2：/tmp/scan_bind 堆积 213 个历史残留标记**
里面混着已删平台（喜马拉雅、YY直播、虎牙直播…）和多账户 slot（__amv2xxxx）。
体检前不清就会读到上一轮的 qrv。
→ 清理时**保留 bound_ / scanned_ 前缀**（那是"已通知 Java 落库"的幂等标记，删了会重复落库），
  其余 state_/qrv_/noqr_/err_/prelog_/sms_/phone_ 全清。

**坑 3：元素截图解不出不代表没码，整页截图才是硬证据**
大众点评 / 企业微信 / 贴吧 三家，QR_SELECTORS 命中的 img（138~157px）截图后 cv2 解码 = None，
但整页截图能解出真实 URL。原因是二维码异步渲染，元素截图拿到的是占位图。
→ 这三家必须给 PLATFORM_CROP 配实测参数（走 crop_qr 兜底）。
→ crop 参数求法：整页截图 → cv2.QRCodeDetector().detectAndDecode 拿 pts 像素框 → 换算比例，
  **viewport 必须 1280x900**（与 scan_bind.py 第 607 行一致），否则响应式布局不同比例失效。

**坑 4：陌陌首页的二维码是 App 下载码**
解码 = http://www.immomo.com/download/qrcode?d=&v=&mark=& —— 是下载 App 的码，不是登录码。
与当初美团 www.meituan.com（首页 App 下载二维码被当成登录码）**完全同款假阳性**。
→ 判定"有没有登录码"必须看**解码后 URL 的语义**，光"解得出码"不够。

**坑 5：飞书页面截图一律 Timeout**
accounts.feishu.cn 有真码（canvas 里是 {"qrlogin":{"token":...}}），但
`locator.screenshot` 和 `page.screenshot` 都 30s/60s 超时（日志 waiting for fonts to load /
页面持续动画，playwright 等不到稳定帧）。→ 暂不可自动化，标记专项待处理。

**方法：体检如何不污染真实登录态**
把 scan_bind.py 复制到 `/opt/lenscabin-ai-publisher/_hc/scan_bind.py` 再跑。
脚本里 `BASE_DIR = os.path.dirname(os.path.abspath(__file__))`，
复制后 BASE_DIR 变成隔离目录 → `PROFILE_ROOT = BASE_DIR/profiles` 也落隔离区，
跑完 `rm -rf _hc` 即可，真实 profiles/ 毫发无损。
（QR_DIR 是绝对路径 /opt/lenscabin/uploads/ai/qr，仍会写二维码图，跑完单独清。）
"""

MEM = """

## 平台扫码「出码体检」方法与现状（2026-10-10 LC-HC11-1010）

### 可复用体检工具
服务端 `/opt/lenscabin-ai-publisher/_healthcheck.py`：
`DISPLAY=:99 python3 -u _healthcheck.py '平台A,平台B' 100`
- 自动把 scan_bind.py 复制到隔离目录跑（**不污染真实登录态**）、自动清理过程标记、
  逐平台跑真实主流程、超时后读标记判定，输出 `RESULT|<平台>|<判定>|state=|qrv=|file=`。
- 判定：QR_OK(qrv 内容=='ok') / NO_QR / LOGGED / ERROR / TIMEOUT。

### 判定铁律
1. **qrv_ 文件内容是 ok/no，不是"存在即成功"**（只看存在性会全绿假阳性）。
2. **解得出码 ≠ 有登录码**：必须看解码后 URL 语义。
   反例：陌陌首页 = immomo.com/download/qrcode（App 下载码）、美团首页 = App 下载码。
3. 元素截图解不出时**必须试整页截图**，三家（大众点评/企业微信/贴吧）都是整页才解得出。
4. 体检前清空 /tmp/scan_bind 过程标记（**保留 bound_/scanned_**），那里会堆 200+ 残留。

### 当前 36 平台出码现状（体检覆盖 11 个，其余未体检）
- 已确认能出码：梨视频、得物、大众点评、企业微信、贴吧（后三个本轮修好）。
- **确认无扫码登录（待置灰，需改 Java SCAN_BLOCKED，等用户确认才部署）**：
  Soul、QQ空间、钉钉、简书。陌陌已在 SCAN_BLOCKED（首页只有 App 下载码）。
- **飞书：有真码但截图机制卡死**（accounts.feishu.cn 解出 {"qrlogin":{"token":...}}，
  但 locator/page screenshot 一律 Timeout，页面持续动画）→ 专项待处理。
- 未体检的 25 个平台（入口看着像登录页，但没实测）：抖音、快手、视频号、B站、西瓜、
  头条号、百家号、企鹅号、大鱼号、网易号、搜狐号、微信公众号、知乎、CSDN、掘金、
  SegmentFault、开源中国、小红书、微博、豆瓣、淘宝直播、京东直播、唯品会、闲鱼、美团(手机号模式)。
"""

KG = """

### LC-HC11-1010 平台扫码出码体检（2026-10-10）

**问题域**：绑定页点「绑定账号」能否出二维码，取决于 scan_bind.py 里 PLATFORM_PAGES
配的入口 URL 是不是真的登录页。配了官网首页 → 必然 no_qr（梨视频就是这个病）。

**体检覆盖范围**：静态审 36 个入口，挑出 11 个「配的是官网首页」的实测。
结论：2 个原本 OK / 3 个修好后 OK / 4 个确认无扫码登录 / 1 个（陌陌）假阳性 / 1 个（飞书）截图卡死。

**修复三家的参数**（viewport 1280x900，cv2 实测像素框换算）：
| 平台 | 旧入口 | 新入口 | CROP |
|---|---|---|---|
| 大众点评 | www.dianping.com/ | www.dianping.com/login | (0.71,0.28,0.86,0.48) |
| 企业微信 | work.weixin.qq.com/ | work.weixin.qq.com/login | (0.40,0.23,0.60,0.53) |
| 贴吧 | tieba.baidu.com/ | passport.baidu.com/v2/?login | (0.61,0.27,0.73,0.45) |

**架构事实**：
- 抓码两步走：try_qr_shot（QR_SELECTORS 元素特写）→ 失败则 crop_qr（PLATFORM_CROP 整页裁剪+放大3x）。
  两步都必须 cv2 解码成功才算 qr_ok。
- 大众点评会 302 跳到 account.dianping.com/pclogin，配 /login 即可。
- 贴吧旧入口 tieba.baidu.com 会触发 sms_required（百度 passport 短信登录），换 passport 入口才有码。
"""


def app(path, text):
    s = io.open(path, encoding='utf-8').read()
    crlf = s.count('\r\n') * 2 > s.count('\n')
    if crlf:
        text = text.replace('\n', '\r\n')
    if not s.endswith('\n'):
        text = '\n' + text if not crlf else '\r\n' + text
    io.open(path, 'a', encoding='utf-8', newline='').write(text)
    print('appended:', path)


def main():
    app('.workbuddy/memory/2026-10-10.md', LOG)
    app('踩坑日志.md', PIT)
    app('共享记忆.md', MEM)
    app('知识图谱.md', KG)

    p = 'task_board.lenscabin.json'
    b = json.load(io.open(p, encoding='utf-8'))
    b['tasks'].append({
        "id": "LC-HC11-1010",
        "title": "11 个平台出码体检：修好 3 个、确认 4 个无扫码登录、陌陌假阳性、飞书专项",
        "bot": "workbuddy-agent",
        "status": "done",
        "progress": 100,
        "depends_on": [],
        "priority": "p1",
        "tags": ["平台清单", "扫码绑定", "体检"],
        "notes": (
            "2026-10-10 自查发起：静态审 36 个入口，挑 11 个「配官网首页」的做出码体检。\n"
            "★修好 3 个（仅改服务端 scan_bind.py，零编译，已上传生效，"
            "备份 backup/scan_bind.py.bak-20261010-2340-pre-hc3）：\n"
            "  大众点评 → www.dianping.com/login CROP(0.71,0.28,0.86,0.48)\n"
            "  企业微信 → work.weixin.qq.com/login CROP(0.40,0.23,0.60,0.53)\n"
            "  贴吧     → passport.baidu.com/v2/?login CROP(0.61,0.27,0.73,0.45)\n"
            "  复验三家 qrv=ok（企业微信 crop_qr decoded ok (768,810)、贴吧 (462,486)）。\n"
            "★确认无扫码登录 4 个（Soul/QQ空间/钉钉/简书）→ 建议加进 Java SCAN_BLOCKED 置灰，"
            "**需改 Java + 编译部署，等用户明确确认，尚未动**。\n"
            "★陌陌 = 假阳性：首页码是 immomo.com/download/qrcode（App 下载码），维持 BLOCKED 不动。\n"
            "★飞书 = 专项待处理：accounts.feishu.cn 有真码 {\"qrlogin\":{\"token\":...}}，"
            "但 locator/page screenshot 一律 Timeout（页面持续动画，等不到稳定帧），暂不可自动化。\n"
            "★体检工具留在服务端 /opt/lenscabin-ai-publisher/_healthcheck.py，可复跑。"
        ),
    })
    b['tasks'].append({
        "id": "LC-BLOCK4-PENDING",
        "title": "待用户确认：Soul/QQ空间/钉钉/简书 4 个无扫码登录平台加入 SCAN_BLOCKED 置灰",
        "bot": "workbuddy-agent",
        "status": "pending",
        "progress": 0,
        "depends_on": [],
        "priority": "p2",
        "tags": ["平台清单", "待用户确认", "需部署"],
        "notes": (
            "体检确认这 4 个平台确实没有网页扫码登录（Soul 官网 404、QQ空间 goto 超时且无码、"
            "钉钉跳授权页无码、简书只有手机号/密码登录）。"
            "建议加入 MerchantPlatformAccountController.SCAN_BLOCKED，前端卡片置灰。\n"
            "**改 Java 必须编译部署，按规矩第 1 条需用户明确确认，当前未动任何 Java 代码。**\n"
            "改动点：SCAN_BLOCKED = Set.of(\"MOMO\") → 追加 \"SOUL\",\"QZONE\",\"DINGTALK\",\"JIANSHU\""
            "（code 以 _platform_catalog.json 实际值为准）。"
        ),
    })
    b['tasks'].append({
        "id": "LC-FEISHU-PENDING",
        "title": "待处理：飞书有真码但截图机制卡死，需专项方案",
        "bot": "workbuddy-agent",
        "status": "pending",
        "progress": 0,
        "depends_on": [],
        "priority": "p2",
        "tags": ["平台清单", "扫码绑定", "专项"],
        "notes": (
            "accounts.feishu.cn 确实有登录二维码（canvas 解码 = {\"qrlogin\":{\"token\":...}}），"
            "但 locator.screenshot 与 page.screenshot 全部 Timeout（30s/60s 都超，"
            "日志 waiting for fonts to load / 页面持续动画导致 playwright 等不到稳定帧）。\n"
            "可行方向：① 用 canvas.toDataURL() 直接从 DOM 取图，绕开截图；"
            "② screenshot 加 animations='disabled' 或 caret='initial'；"
            "③ 改用 CDP Page.captureScreenshot。\n"
            "当前未改任何代码。"
        ),
    })
    b['notes'] = (
        "[2026-10-10 23:45 workbuddy-agent] LC-HC11-1010 出码体检完成：11 个平台里"
        "修好 3 个（大众点评/企业微信/贴吧，仅改服务端脚本已生效）、"
        "确认 4 个无扫码登录（Soul/QQ空间/钉钉/简书，**待用户确认后加 SCAN_BLOCKED 置灰，需编译部署**）、"
        "陌陌是 App 下载码假阳性维持置灰、飞书有码但截图卡死留专项。\n"
        "★给其他会话：判定「有没有登录码」必须 cv2 解码 + 看 URL 语义（下载码不算）；"
        "qrv_ 标记文件内容是 ok/no，别只看文件存在性；体检前清空 /tmp/scan_bind 但保留 bound_/scanned_；"
        "体检要复制 scan_bind.py 到隔离目录跑，否则污染真实 profiles。\n"
        "★体检工具：/opt/lenscabin-ai-publisher/_healthcheck.py 可复跑。"
    )
    json.dump(b, io.open(p, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
    print('board updated, tasks =', len(b['tasks']))


if __name__ == '__main__':
    main()

# -*- coding: utf-8 -*-
"""梨视频扫码修复（LC-PEAR-1010）记账：踩坑日志 / 共享记忆 / 知识图谱 / 工作日志 / 任务板。"""
import io
import json
import os

CRLF = False  # 三份文档实测均为 LF


def append(path, text):
    old = io.open(path, encoding='utf-8').read()
    if not old.endswith('\n'):
        text = '\n' + text
    io.open(path, 'a', encoding='utf-8').write(text)
    print('appended ->', path, len(text))


# ---------------------------------------------------------------- 踩坑日志
PIT = """
## 2026-10-10 21:00 梨视频（PEARVIDEO）扫码绑定修复 · LC-PEAR-1010

- **用户给的入口 `https://www.pearvideo.com/web/v1/tag_9589` 不是登录页**：
  是内容/创作者聚合页（标题「创作者-梨视频官网-Pear Video」，body 只有"首页"两个字）。
- **梨视频根本没有独立登录页**：
  - `/user/login`、`/login` 一律 302 回首页；`passport.pearvideo.com` 域名不存在（`ERR_NAME_NOT_RESOLVED`）。
  - 登录 = 首页点「登录」弹出的 **JS 浮层**（`showLoginDiv()`），浮层里是三条第三方授权
    `societylogin('WEIXIN')` / `('TENCENT')` / `('SINA')`，外加手机快捷登录 + 账号登录。
- **首页整页 cv2 解码 = None**（页面上有 2 个 `img[src*="qr"]`，但那是 App 下载二维码）。
  → 脚本原来配首页、又不点第三方授权，必然 `no_qr`。这就是它在绑定页上「没找到二维码」的真因。
- **解法：调 `societylogin('WEIXIN')` 唤起微信登录** → 跳转到
  `open.weixin.qq.com/connect/qrconnect?appid=wx4149b74644fc2af2&...`，
  cv2 解出 `https://open.weixin.qq.com/connect/confirm?uuid=...` ✅
- **★ 梨视频的手机号登录有滑块**（浮层文案「请按住滑块，拖动到最右边」）→
  手机号模式在梨视频上**不可行**，只能走微信扫码。这与美团（登录页无滑块）正好相反 ——
  「能不能用手机号登录」必须逐平台实测，不能想当然套用。
- 参数：二维码在 1280x900 下像素框 x567~706 / y385~524（139px），cv2 `detect` 直接拿到角点，
  换算 crop 兜底 `(0.44,0.42,0.56,0.59)`；实测 **`try_qr_shot` 用 `img[src*="qr" i]`
  元素定位就命中了（160x160）**，crop 只是兜底、实际没触发。
- `scan_bind.py` 四改：`PLATFORM_CROP` 加项、userdata 补 `'梨视频': 'pear_userdata'`
  （**原先漏配** → 一直 fallback 到 `default_userdata`，跟其他没配的平台**共用同一份登录态**，隐患）、
  专属前置 `societylogin('WEIXIN')` + sleep 10、通用「扫码登录」tab 切换排除它。
- **不需要改 Java、不需要编译部署**：`PEARVIDEO` 本来就在 `SCAN_SUPPORTED` 里，
  所以只传脚本就闭环（零编译、零重启）。备份 `backup/scan_bind.py.bak-20261010-2100-pre-pear`。
- 验收：真实跑会话 → `pear called societylogin(WEIXIN)` →
  `qr ok sel=img[src*="qr" i] box={'x':557,'y':375,'width':160,'height':160}` →
  `state=waiting_scan` / `qrv=ok`；落盘图 cv2 解码 = `.../connect/confirm?uuid=081UNXrS2uCyll2p`。
- 残留已清：`qr/scan_梨视频.png`、`/tmp/scan_bind/*梨视频*`、`profiles/{pear_userdata,_probe_pear_userdata,_probe_mt_userdata}`。
- ★ 教训（备份顺序）：这次先 `scp` 上传新文件、再 `cp` 备份 —— **备份下来的是新版不是旧版**，
  等于没备份。正确顺序：**先备份远端旧版（或先把旧版拉回本地留档），再上传**。已回头补存旧版。
"""

# ---------------------------------------------------------------- 共享记忆
MEM = """
## 2026-10-10 梨视频扫码绑定修复（LC-PEAR-1010）

- 梨视频**没有独立登录页**（`/user/login`、`/login` 都跳回首页，`passport.` 子域根本不存在）；
  登录 = 首页点「登录」弹 JS 浮层 → 选**微信 / QQ / 微博**第三方授权。
- `scan_bind.py` 前置动作改成调 `societylogin('WEIXIN')`，页面跳
  `open.weixin.qq.com/connect/qrconnect?appid=wx4149b74644fc2af2&...`
  → 出真二维码（cv2 解出 `.../connect/confirm?uuid=...`）。
  **只改脚本，不用动 Java、不用编译部署**（`PEARVIDEO` 本就在 `SCAN_SUPPORTED` 里）。
- ★ **通用方法论（重要）**：遇到「没有独立登录页 / 开首页抓不到码」的平台，别急着判死刑，
  先看**有没有第三方授权入口**（微信/QQ/微博）—— 授权页上的二维码是标准微信/QQ 码，
  解码率极高，是这类平台最可行的扫码路径。梨视频就是靠这条救回来的。
- ★ 反例对照：梨视频**手机号登录带滑块**（「请按住滑块，拖动到最右边」）→ 不能走手机号模式；
  美团创作者平台登录页**无滑块** → 可以。**是否支持手机号登录必须逐平台实测**。
- ★ 另发现：脚本 `userdata_dir_map` 里梨视频**原先漏配**，一直 fallback 到 `default_userdata`
  跟其他未配平台共用登录态 —— 已补 `pear_userdata`。**新增平台时务必检查这一项**。
"""

# ---------------------------------------------------------------- 知识图谱
KG = """
### 梨视频 PEARVIDEO（2026-10-10 修复，可扫码绑定 ✅）
  - **无独立登录页**：`/user/login`、`/login` 均 302 回首页；`passport.pearvideo.com` 不存在。
    登录入口 = 首页点「登录」弹 JS 浮层 `showLoginDiv()`；浮层容器 `.dx-veil-box.login-box`。
  - 浮层内容：手机快捷登录（**带滑块「请按住滑块，拖动到最右边」→ 手机号模式不可行**）、
    获取动态密码、账号登录、第三方 `societylogin('WEIXIN'/'TENCENT'/'SINA')`（图标 `.i-icon.wechat/.qq/.weibo`）。
  - **走微信授权**：跳 `open.weixin.qq.com/connect/qrconnect?appid=wx4149b74644fc2af2&...`，
    cv2 解出 `https://open.weixin.qq.com/connect/confirm?uuid=...`。
  - 脚本配置：`PLATFORM_PAGES['梨视频']='https://www.pearvideo.com/'`（首页，正确）；
    `PLATFORM_CROP['梨视频']=(0.44,0.42,0.56,0.59)`（1280x900 像素框 x567~706 / y385~524，**仅兜底**）；
    userdata `pear_userdata`；**专属前置 `societylogin('WEIXIN')` + sleep 10**；从通用 tab 切换里排除。
  - 实测：`try_qr_shot` 用 `img[src*="qr" i]` 直接命中（160x160），crop 未触发；
    `state=waiting_scan` / `qrv=ok`。
  - 用户提供的 `https://www.pearvideo.com/web/v1/tag_9589` 是**内容页不是登录页**（别配成登录入口）。
"""

# ---------------------------------------------------------------- 工作日志
LOG = """
## 21:00 梨视频扫码绑定修复 LC-PEAR-1010（只改服务端脚本，零编译零重启）

- 起因：用户给了梨视频入口 `pearvideo.com/web/v1/tag_9589`。实测那是**内容页**（标题「创作者-梨视频官网」），
  不是登录页；梨视频**没有独立登录页**，登录是首页点「登录」弹的 JS 浮层 + 微信/QQ/微博第三方授权。
- 四轮探测才定位到：① 首页/DOM ② 登录链接 href 全是 `javascript:` → 无独立页 ③ 点开浮层看到
  `societylogin('WEIXIN')` 且浮层手机号登录**带滑块** ④ cv2 `detect` 拿二维码精确角点 → 换算 crop 比例。
- 改 `scan_bind.py` 四处（crop 兜底 / userdata `pear_userdata` / 专属前置调 `societylogin('WEIXIN')` / 排除通用 tab）。
  **PEARVIDEO 本就在 SCAN_SUPPORTED → 不用改 Java、不用编译部署**。
- 验收：真实跑会话出码，`qrv=ok`，落盘图 cv2 解码 = `open.weixin.qq.com/connect/confirm?uuid=081UNX...`。
- 备份：`backup/scan_bind.py.bak-20261010-2100-pre-pear`（注意：这次一度先传后备份，已回头补存旧版）。
- 测试残留已全部清理。
"""

# ---------------------------------------------------------------- 任务板
def update_board():
    p = 'task_board.lenscabin.json'
    b = json.load(io.open(p, encoding='utf-8'))
    b['tasks'].append({
        "id": "LC-PEAR-1010",
        "title": "梨视频扫码绑定修复：无独立登录页，改走微信第三方授权出码",
        "bot": "workbuddy-agent",
        "status": "done",
        "progress": 100,
        "depends_on": [],
        "priority": "p1",
        "tags": ["扫码", "脚本", "梨视频", "第三方授权"],
        "notes": (
            "现象：梨视频在绑定页点扫码一直 no_qr。根因：脚本 PLATFORM_PAGES 配的是首页 "
            "https://www.pearvideo.com/ ，而梨视频**没有独立登录页**（/user/login、/login 都 302 回首页，"
            "passport.pearvideo.com 域名不存在），登录是首页点「登录」弹 JS 浮层 showLoginDiv()，"
            "浮层里是第三方授权 societylogin('WEIXIN'/'TENCENT'/'SINA')。首页整页 cv2 解码 = None"
            "（只有 App 下载二维码），不点授权必然抓不到码。修复：前置动作调 societylogin('WEIXIN') → "
            "跳 open.weixin.qq.com/connect/qrconnect?appid=wx4149b74644fc2af2 → 出真二维码；"
            "PLATFORM_CROP 补 (0.44,0.42,0.56,0.59) 兜底（1280x900 像素框 x567~706/y385~524）；"
            "userdata 补 pear_userdata（★原先漏配，一直 fallback 到 default_userdata 共用登录态）；"
            "通用「扫码登录」tab 切换排除梨视频。PEARVIDEO 本就在 SCAN_SUPPORTED，"
            "**只改脚本，零编译零重启**。验收：pear called societylogin(WEIXIN) → "
            "qr ok sel=img[src*=\"qr\" i] box=160x160 → state=waiting_scan / qrv=ok，"
            "落盘图 cv2 解码 = .../connect/confirm?uuid=081UNXrS2uCyll2p。"
            "★方法论：没有独立登录页的平台，先看有没有微信/QQ/微博第三方授权入口——"
            "授权页二维码是标准码、解码率高，是最可行路径。"
            "★反例：梨视频手机号登录**带滑块**（不可行），美团**无滑块**（可行）——是否支持手机号登录须逐平台实测。"
        ),
        "waiting": []
    })
    b['notes'] = (
        "[2026-10-10 21:00 workbuddy-agent] LC-PEAR-1010 完成（梨视频扫码修复，只改服务端 scan_bind.py，"
        "未编译未重启生产，PEARVIDEO 本就在 SCAN_SUPPORTED）。"
        "★给其他会话的两条通用结论：① 判断平台能否扫码，先看有没有**第三方授权入口**（微信/QQ/微博）——"
        "没独立登录页的平台（梨视频就是）靠这条路救得回来，别直接判 no_qr；"
        "②「能不能用手机号登录」必须逐平台实测滑块：梨视频浮层**有滑块**不可行，美团登录页**无滑块**可行。"
        "★备份顺序坑：scp 上传后再 cp 备份 = 备份的是新版，等于没备份；必须先备份旧版再上传。"
        "★待用户确认：美团「后台填手机号」模式预览已出（_preview_bind_meituan.html），"
        "确认后才改前端+后端+脚本三处并编译部署，目前**未动任何正式模板/Java**。"
        "★遗留（本轮未动）：userdata_dir_map 还有若干平台漏配（会共用 default_userdata），需逐个补。"
    )
    json.dump(b, io.open(p, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
    print('updated ->', p, 'tasks =', len(b['tasks']))


if __name__ == '__main__':
    append('踩坑日志.md', PIT)
    append('共享记忆.md', MEM)
    append('知识图谱.md', KG)
    d = os.path.join('.workbuddy', 'memory')
    if not os.path.isdir(d):
        os.makedirs(d)
    f = os.path.join(d, '2026-10-10.md')
    if os.path.exists(f):
        append(f, LOG)
    else:
        io.open(f, 'w', encoding='utf-8').write('# 2026-10-10 工作日志\n' + LOG)
        print('created ->', f)
    update_board()

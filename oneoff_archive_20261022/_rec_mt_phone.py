# -*- coding: utf-8 -*-
"""LC-MEITUAN-PHONE-1010 + 孤儿记录清理 的记账"""
import io, os, json

def append(p, text):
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
## 22:05 美团「手机号登录模式」LC-MEITUAN-PHONE-1010 —— 三处改造 + 部署

- 起因：美团创作者开放平台 `https://czz.meituan.com/new/login` **只有手机号+短信验证码**，
  没有二维码（用户 21:0x 给的入口）。走扫码流程必然 no_qr。
  实测该页**无滑块/拼图/图形验证码风控**，可全程自动化（与梨视频正好相反，梨视频手机号登录带滑块）。
- 三处改造（纯增量，不动现有扫码逻辑）：
  1. 前端（绑定页+分发页）：新增 `DS_PA_PHONE_LOGIN` / `dsIsPhoneLogin` / `dsShowPhoneModal`
     / `dsPhoneSend` / `dsMaskPhone`，`dsShowScanModal` 加 `phoneMode` 参数；
     手机号模式下隐藏二维码框与「我已扫码完成」；轮询新增 `phone_required` 状态。
     哪些平台走这个模式由后端 `/scan-platforms` 的 `phoneLogin` 决定（唯一数据源，前端不写死）。
  2. 后端：新增 `PHONE_LOGIN = Set.of("MEITUAN")`；`scan-start` 收 `phone` 参数
     （校验 `1[3-9]\\d{9}`、清旧 `phone_<slot>.txt`、写入新文件）；
     `scan-platforms` 多返回 `phoneLogin`。
  3. 服务端 `scan_bind.py`：在「已登录判定之后、抓二维码之前」插入**自包含**的美团分支
     （1147→1342 行）——等 phone 文件 → 填号 → 勾 `#inputChecked` → 点 `#sendCodeBtnText`
     → 写 `sms_req_<slot>`（掩码）→ 等 `sms_code_<slot>.txt` → 填码 → 点 `#iloginBtn`
     → 判定（最多 3 轮重填）。成功后 `notify_java` 落库并 return，不进抓码/轮询逻辑。
- 契约完全复用抖音那套短信验证：`phone_<slot>.txt` / `sms_req_<slot>` / `sms_code_<slot>.txt`，
  前端无需区分平台。
- 服务端脚本已上传生效（备份 `scan_bind.py.bak-20261010-2200-pre-mtphone`，远端编译 OK）。
- 孤儿记录清理（用户 22:00 指令「备份后清掉」）：
  备份 `backup/lc_platform_account-FULL-20261010-2155.sql` + 单独 2 条
  `lc_platform_account-orphans2-20261010-2155.sql`，然后
  `DELETE ... WHERE platform IN ('DUODUO_VIDEO','HUOSHAN')`，45→43 条，残留 0。
  两条都是无效记录（id=11 HUOSHAN 火山引擎账号 status=ACTIVE 但 token 全 NULL；
  id=26 DUODUO_VIDEO 多多视频号 status=UNBOUND）。
"""
append('.workbuddy/memory/2026-10-10.md', LOG)

# ---------- 2. 踩坑日志 ----------
PIT = """

## 2026-10-10 22:05 · 给 scan_bind.py 打补丁：先确认换行符，别被 CRLF 坑
**现象**：写补丁脚本用 `\\n` 拼锚点去匹配 `scan_bind.py`，断言「命中 0 次」。

**根因**：服务端 `scan_bind.py` 是 **CRLF**（1147 个 CRLF）。本地 `unzip -p`/`scp` 拿下来的
文件保持 CRLF，而 Python 里用 `\\n` 写的锚点字符串永远匹配不上。

**正确做法**（补丁脚本模板）：
```python
_raw  = io.open(p, encoding='utf-8', newline='').read()
_CRLF = _raw.count('\\r\\n') * 2 > _raw.count('\\n')
s     = _raw.replace('\\r\\n', '\\n')      # 统一成 LF 再改
...                                        # 所有替换都用 LF
if _CRLF: s = s.replace('\\n', '\\r\\n')   # 写回时还原
```
回读校验时也要 `replace('\\r\\n','\\n')` 再比对，否则「锚点仍存在」会假 FAIL。

**另一条**：给脚本加平台专属分支时，**优先做成自包含块**（自己走完全流程后 return），
而不是去包裹/缩进主流程的大段代码 —— 后者要改几十行缩进，极易改坏，且会牵连所有平台。
美团分支就是插在「已登录判定之后、抓二维码之前」，自己 return，对现有平台零影响。

**还有一条**：`douyin_verify` 虽然叫 douyin，实际是**通用**的短信填码函数（阶段1点发送/
阶段2填码/阶段3重填），只是它的确认按钮列表（验证/确认/完成/提交/确定）**不包含**
美团那个「登录 / 注册」按钮 —— 所以美团的登录按钮必须自己点（`#iloginBtn`）。
"""
append('踩坑日志.md', PIT)

# ---------- 3. 共享记忆 ----------
MEM = """

## 手机号登录模式（PHONE_LOGIN）2026-10-10 新增
有些平台登录页根本没有二维码，只有「手机号 + 短信验证码」（美团创作者平台是第一个）。
这类平台不能走扫码流程，改走**手机号登录模式**。

**契约**（与抖音短信验证完全一致，前端无需按平台区分）：
| 文件 | 谁写 | 谁读 | 用途 |
|---|---|---|---|
| `/tmp/scan_bind/phone_<slot>.txt` | 后端 scan-start（校验 `1[3-9]\\d{9}` 后） | 脚本 | 要登录的手机号 |
| `/tmp/scan_bind/sms_req_<slot>` | 脚本 | 后端 scan-status | 已发出短信，内容=掩码手机号；`RETRY`=上一次的码没通过 |
| `/tmp/scan_bind/sms_code_<slot>.txt` | 后端 sms-code | 脚本 | 用户在后台填的验证码 |

**状态机**：`phone_required`（服务端正在填号/点发送）→ `sms_required`（等用户填码）→ `done`。

**唯一数据源**：后端 `PHONE_LOGIN` 常量 → `/scan-platforms` 的 `phoneLogin` 字段 → 前端
`DS_PA_PHONE_LOGIN`。前端不写死平台码。目前只有 `MEITUAN`。

**能不能用手机号登录，必须一个平台一个平台实测**：美团无滑块风控（可全自动），
梨视频手机号登录**带滑块**（"请按住滑块，拖动到最右边"）→ 只能走微信扫码。
"""
append('共享记忆.md', MEM)

# ---------- 4. 知识图谱 ----------
KG = """

### 美团创作者开放平台登录页（czz.meituan.com/new/login）
- **没有二维码**，只有「手机号 + 短信验证码」登录 → 走 PHONE_LOGIN 手机号登录模式。
- **无滑块 / 拼图 / 图形验证码风控**（2026-10-10 实测扫了 11 个风控特征词，零命中），可全程自动化。
- 关键选择器：
  | 元素 | 选择器 |
  |---|---|
  | 手机号框 | `input[placeholder*="手机号"]`（type=tel, maxlength=11） |
  | 验证码框 | `input[placeholder*="验证码"]`（type=number, maxlength=6） |
  | 发送验证码 | `#sendCodeBtnText`（`<span>`） |
  | 登录按钮 | `#iloginBtn`（文案「登录 / 注册」） |
  | 协议勾选 | `#inputChecked`（`input[type=checkbox]`，不勾点发送会失败） |
- 填非法号 `10000000000` 点发送，页面回显「手机号输入不正确，请重新输入」（不会真发短信）。
- 登录后 URL 会离开 `/new/login`，脚本据此判定登录成功。
- 注意 `www.meituan.com` 首页有 App 下载二维码，曾被误判成"扫码可用"（假阳性）。
"""
append('知识图谱.md', KG)

# ---------- 5. 任务板 ----------
p = 'task_board.lenscabin.json'
b = json.load(io.open(p, encoding='utf-8'))
b['tasks'].append({
    "id": "LC-MEITUAN-PHONE-1010",
    "title": "美团手机号登录模式：前端弹窗 + 后端传参 + 脚本自包含分支",
    "bot": "workbuddy-agent",
    "status": "done",
    "progress": 100,
    "depends_on": [],
    "priority": "p0",
    "tags": ["平台绑定", "手机号登录", "美团"],
    "notes": (
        "美团创作者开放平台 czz.meituan.com/new/login 没有二维码，只有手机号+短信验证码，"
        "扫码流程必然 no_qr。2026-10-10 22:05 完成三处改造并部署："
        "① 前端（绑定页+分发页）新增 DS_PA_PHONE_LOGIN/dsIsPhoneLogin/dsShowPhoneModal/dsPhoneSend/"
        "dsMaskPhone，dsShowScanModal 加 phoneMode，手机号模式隐藏二维码框与「我已扫码完成」，"
        "轮询新增 phone_required 状态；"
        "② 后端新增 PHONE_LOGIN=Set.of(\"MEITUAN\")，scan-start 收 phone 参数（校验 1[3-9]\\d{9}、"
        "写 phone_<slot>.txt），scan-platforms 多返回 phoneLogin；"
        "③ 服务端 scan_bind.py 插入自包含美团分支（1147→1342 行）：等 phone 文件→填号→勾 #inputChecked→"
        "点 #sendCodeBtnText→写 sms_req→等 sms_code→填码→点 #iloginBtn→判定（最多 3 轮）。"
        "契约复用抖音短信那套 phone_/sms_req_/sms_code_ 文件。实测该页无滑块风控。"
        "★未验证环节：真手机号收到短信后能否成功登录（需用户用自己号码实跑一次）。"
    ),
    "waiting": ["用户用真手机号实跑一次验证短信登录闭环"]
})
b['tasks'].append({
    "id": "LC-ORPHAN-CLEAN-1010",
    "title": "清理已删平台的 2 条孤儿账号记录（备份后删除）",
    "bot": "workbuddy-agent",
    "status": "done",
    "progress": 100,
    "depends_on": [],
    "priority": "p2",
    "tags": ["数据库", "孤儿数据"],
    "notes": (
        "用户 22:00 指令「备份后清掉」。备份 backup/lc_platform_account-FULL-20261010-2155.sql "
        "（全表）+ lc_platform_account-orphans2-20261010-2155.sql（仅 2 条），然后 "
        "DELETE FROM lc_platform_account WHERE platform IN ('DUODUO_VIDEO','HUOSHAN')，"
        "45→43 条、残留 0。删的是 id=11 HUOSHAN（火山引擎账号，status=ACTIVE 但 token 全 NULL，假绑定）"
        "和 id=26 DUODUO_VIDEO（多多视频号，status=UNBOUND）。"
    ),
    "waiting": []
})
b['notes'] = (
    '[2026-10-10 22:05 workbuddy-agent] LC-MEITUAN-PHONE-1010 已部署：美团改走「手机号登录模式」'
    '（前端弹窗收手机号 → 后端校验写 phone_<slot>.txt → 脚本填号点发送 → 用户回填验证码 → 点 #iloginBtn）。'
    '新增后端常量 PHONE_LOGIN（唯一数据源，前端通过 /scan-platforms 的 phoneLogin 读取，不写死）。'
    '★给其他会话：① scan_bind.py 是 CRLF，打补丁必须统一换行再匹配（已写进踩坑日志）；'
    '② 给脚本加平台分支要做成自包含块自己 return，别去包裹/缩进主流程；'
    '③ douyin_verify 虽叫 douyin 实为通用短信填码函数，但确认按钮列表不含美团「登录 / 注册」，'
    '美团必须自己点 #iloginBtn；'
    '④ 能否用手机号登录要逐平台实测——美团无滑块（可全自动），梨视频有滑块（只能走微信扫码）。'
    '★待用户用真手机号实跑验证短信登录闭环。'
    '另：LC-ORPHAN-CLEAN-1010 已备份并清理 2 条孤儿记录（45→43）。'
)
json.dump(b, io.open(p, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
print('board updated, tasks =', len(b['tasks']))

# -*- coding: utf-8 -*-
"""平台账号扫码绑定服务（服务端模拟人工浏览器）
用法：python3 scan_bind.py <platform>
流程：打开平台创作者登录页 → 截图二维码(供前端展示) → 轮询检测登录成功
     → 写 done 标记 + 调商家后台 API 保存绑定；超时写 timeout 标记
平台: 抖音/快手/小红书/哔哩哔哩/头条号/视频号
"""
import os
import sys
import time
import json
import logging
import urllib.request
import subprocess

# 2026-10-10 14:45 扫码桌面隔离：后端 MerchantPlatformAccountController 里 ProcessBuilder
# 固定注入 DISPLAY=:99，而 :99 同时是微信营销 Agent 8 号的桌面（微信窗口铺满整屏），
# 后台扫码弹窗「展开远程桌面」的 noVNC 会显示成「扫码登录页 + 微信已登录界面」重叠。
# 这里在脚本层覆盖成扫码专用桌面 :55（由 ensure_scan_display.sh 保证存在）。
os.environ['DISPLAY'] = os.environ.get('LC_SCAN_DISPLAY', ':55')

logging.basicConfig(level=logging.INFO, format='%(asctime)s %(message)s')
log = logging.getLogger('scan_bind')

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
PROFILE_ROOT = os.path.join(BASE_DIR, 'profiles')
QR_DIR = '/opt/lenscabin/uploads/ai/qr'
MARK_DIR = '/tmp/scan_bind'

# 平台 -> 登录/创作者页（未登录会显示二维码/登录框）
PLATFORM_PAGES = {
    # ===== 短视频（10） =====
    '抖音': 'https://creator.douyin.com/creator-micro/content/upload',
    '快手': 'https://passport.kuaishou.com/pc/account/login/?sid=kuaishou.web.cp.api&callback=https%3A%2F%2Fcp.kuaishou.com%2Frest%2Finfra%2Fsts%3FfollowUrl%3Dhttps%253A%252F%252Fcp.kuaishou.com%252Fprofile%26setRootDomain%3Dtrue',
    '视频号': 'https://channels.weixin.qq.com/login.html',
    '哔哩哔哩': 'https://member.bilibili.com/platform/home',
    '西瓜视频': 'https://studio.ixigua.com/',
    '梨视频': 'https://www.pearvideo.com/',
    # ===== 图文资讯（14） =====
    '头条号': 'https://mp.toutiao.com/profile_v4/',
    '百家号': 'https://passport.baidu.com/v2/?login',
    '企鹅号': 'https://om.qq.com/userAuth/index',
    '大鱼号': 'https://mp.dayu.com/',
    '网易号': 'https://mp.163.com/#/',
    '搜狐号': 'https://mp.sohu.com/',
    '微信公众号': 'https://mp.weixin.qq.com/',
    '简书': 'https://www.jianshu.com/',
    '知乎': 'https://www.zhihu.com/signin',
    'CSDN': 'https://passport.csdn.net/login',
    '掘金': 'https://juejin.cn/login',
    'SegmentFault': 'https://segmentfault.com/user/login',
    '开源中国': 'https://www.oschina.net/home/login',
    # ===== 种草社区（6） =====
    '小红书': 'https://www.xiaohongshu.com/explore',
    '微博': 'https://passport.weibo.com/sso/signin?entry=miniblog&source=miniblog',
    '豆瓣': 'https://accounts.douban.com/passport/login',
    '贴吧': 'https://passport.baidu.com/v2/?login',
    # ===== 电商本地生活（11） =====
    '淘宝直播': 'https://login.taobao.com/havanaone/login/login.htm?bizName=taobao&sub=true&redirectURL=https%3A%2F%2Flive.taobao.com%2Fpassport%2Flogin',
    '京东直播': 'https://passport.jd.com/new/login.aspx',
    '唯品会': 'https://passport.vip.com/login',
    '得物': 'https://www.dewu.com/',
    '闲鱼': 'https://www.goofish.com/login',
    '大众点评': 'https://www.dianping.com/login',
    '美团': 'https://czz.meituan.com/new/login',
    # ===== 直播（5） =====
    # ===== 社交（5） =====
    '陌陌': 'https://www.immomo.com/',
    'Soul': 'https://www.soulapp.cn/',
    'QQ空间': 'https://qzone.qq.com/',
    # ===== 办公协作（3） =====
    '企业微信': 'https://work.weixin.qq.com/login',
    '钉钉': 'https://www.dingtalk.com/',
    '飞书': 'https://accounts.feishu.cn/',
    # ===== 音频（1） =====
}

# 平台二维码区域裁剪（x1,y1,x2,y2 千分比；元素定位失败时按区域裁出二维码特写）
PLATFORM_CROP = {
    '视频号': (0.60, 0.35, 0.94, 0.72),
    '抖音': (0.77, 0.45, 0.99, 0.88),
    # 2026-10-10 15:30 补丁16：快手登录页（passport.kuaishou.com）二维码在**右侧卡片**，
    # 旧值 (0.38,0.28,0.66,0.60) 裁的是正中偏左 → 离线解码实测 FAIL；新值实测解出
    # http://qr.kuaishou.com/l/xxx（候选 A/B/C 均可解，取最宽松的 A）。
    '快手': (0.68, 0.22, 0.95, 0.58),
    '小红书': (0.25, 0.36, 0.43, 0.61),
    '哔哩哔哩': (0.38, 0.30, 0.66, 0.62),
    '头条号': (0.58, 0.35, 0.75, 0.58),
    '微博': (0.28, 0.39, 0.41, 0.58),
    '知乎': (0.38, 0.28, 0.62, 0.62),
    '百家号': (0.40, 0.28, 0.60, 0.62),
    '西瓜视频': (0.40, 0.28, 0.60, 0.62),
    '微信公众号': (0.42, 0.30, 0.58, 0.60),
    '企鹅号': (0.40, 0.28, 0.60, 0.62),
    '大鱼号': (0.72, 0.19, 0.87, 0.37),
    '网易号': (0.40, 0.28, 0.60, 0.62),
    '搜狐号': (0.40, 0.28, 0.60, 0.62),
    '简书': (0.40, 0.28, 0.60, 0.62),
    '豆瓣': (0.40, 0.38, 0.60, 0.63),
    '大众点评': (0.71, 0.28, 0.86, 0.48),
    '美团': (0.40, 0.28, 0.60, 0.62),
    '梨视频': (0.44, 0.42, 0.56, 0.59),
    '淘宝直播': (0.19, 0.32, 0.42, 0.62),
    '京东直播': (0.20, 0.45, 0.41, 0.70),
    '得物': (0.40, 0.28, 0.60, 0.62),
    '闲鱼': (0.60, 0.43, 0.80, 0.69),
    '陌陌': (0.40, 0.28, 0.60, 0.62),
    'Soul': (0.40, 0.28, 0.60, 0.62),
    '贴吧': (0.61, 0.27, 0.73, 0.45),
    '豆瓣小组': (0.40, 0.28, 0.60, 0.62),
    '知乎专栏': (0.40, 0.28, 0.60, 0.62),
    'CSDN': (0.40, 0.28, 0.60, 0.62),
    '掘金': (0.40, 0.28, 0.60, 0.62),
    'SegmentFault': (0.40, 0.28, 0.60, 0.62),
    '开源中国': (0.40, 0.28, 0.60, 0.62),
    '稀土掘金': (0.40, 0.28, 0.60, 0.62),
    '微博故事': (0.40, 0.28, 0.60, 0.62),
    '微头条': (0.40, 0.28, 0.60, 0.62),
    '多闪': (0.40, 0.28, 0.60, 0.62),
    '飞书': (0.19, 0.39, 0.41, 0.66),
    '企业微信': (0.40, 0.23, 0.60, 0.53),
    '钉钉': (0.40, 0.28, 0.60, 0.62),
    '快手商家': (0.40, 0.28, 0.60, 0.62),
    '抖音商家': (0.40, 0.28, 0.60, 0.62),
    '视频号商家': (0.40, 0.28, 0.60, 0.62),
    'B站商家': (0.40, 0.28, 0.60, 0.62),
    '唯品会': (0.40, 0.28, 0.60, 0.62),
}
# 2026-10-11：第三方扫码授权页必须算「未登录」，否则点开微信/QQ 授权页的瞬间
# 就会被判成已登录并回调 bind-scan（体检实测企鹅号 state=done）。
LOGIN_MARKERS = ['login', 'passport', 'sso', 'signin', 'account/login', 'cas/login', 'verify',
                 'open.weixin.qq.com', 'qrconnect', 'qrcodecheck', 'qrlogin',
                 'qrauth', 'scan_index', 'ptlogin2.qq.com', 'xlogin']
# 2026-09-18 修复：补充小红书"短信登录/发送验证码"、抖音"创作者登录"等文案，避免宣传落地页被误判为已登录
LOGIN_TEXTS = ['扫码登录', '手机号登录', '账号登录', '立即登录', '短信登录',
               '发送验证码', '创作者登录', '登录/注册', '登 录', '账号密码登录']
# 2026-10-10 新增：判定「已登录」必须看到的正向证据（出现任一才算已登录）
LOGIN_EVIDENCE_TEXTS = ['退出登录', '退出帐号', '退出账号', '登出', '注销',
                        '我的主页', '我的作品', '个人中心', '账号设置', '帐号设置',
                        '创作者中心', '创作中心', '内容管理', '作品管理', '发布作品',
                        '发布视频', '发布文章', '草稿箱', '数据概览', '数据中心']
# 已登录时常见的后台路径特征（配合正向证据使用，避免只看 URL 就下结论）
LOGGED_URL_MARKERS = ['creator', 'member.', 'studio', 'cp.kuaishou', '/platform/',
                      'dashboard', 'console', '/manage', 'mp.toutiao', 'channels.weixin']


def mark(name, value):
    os.makedirs(MARK_DIR, exist_ok=True)
    with open(os.path.join(MARK_DIR, name), 'w', encoding='utf-8') as f:
        f.write(str(value))


def notify_java(platform, account_key='default'):
    """调商家后台 API 保存绑定（Java 侧将绑定写入 lc_platform_account）
    account_key: 多账户标识（2026-10-10），同一平台不同账号互不覆盖"""
    try:
        req = urllib.request.Request(
            'http://127.0.0.1:8090/merchant/api/platform-accounts/bind-scan',
            data=json.dumps({'platform': platform, 'accountKey': account_key}).encode('utf-8'),
            headers={'Content-Type': 'application/json'},
            method='POST')
        with urllib.request.urlopen(req, timeout=15) as resp:
            body = resp.read().decode('utf-8', 'ignore')
            log.info('notify_java resp=%s', body[:200])
            return 'true' in body.lower() or '"success":true' in body
    except Exception as e:
        log.warning('notify_java err: %s', str(e)[:150])
        return False


def is_logged_in(page):
    """是否已登录。2026-10-10 重写为【正向证据】判定。

    旧版是反向排除：没有登录 URL / 没有登录输入框 / 没有登录文案 就 return True。
    结果凡是配了「首页」的平台（首页自然没有登录框）全被判成已登录，
    notify_java 随即写入一条假绑定记录 —— 实测拼多多中招（写库 id=26）。
    现在必须看到登录态证据（退出入口/个人中心/创作者后台路径）才认可，否则一律视为未登录。
    """
    url = page.url.lower()
    for m in LOGIN_MARKERS:
        if m in url:
            return False
    # 2026-10-11：任何子 frame 停在第三方扫码授权页 → 一定未登录。
    # 企鹅号点「微信登录」后主 frame URL 不变（微信码在跨域 iframe 里），
    # 而 body 含「内容管理」等营销词会撞上正向证据 → 误判已登录 + 假绑定（实测）。
    try:
        for _f in page.frames:
            _fu = (_f.url or '').lower()
            if any(_k in _fu for _k in ('open.weixin.qq.com', 'qrconnect', 'ptlogin2',
                                        'xlogin', 'qrcodecheck', 'qrlogin', 'qrauth')):
                return False
    except Exception:
        pass
    body = ''
    try:
        body = page.evaluate('document.body ? document.body.innerText.slice(0,3000) : ""') or ''
    except Exception:
        body = ''
    # 2026-10-10 14:52 修「假登录」：页面拿不到任何文字（浏览器崩溃/白屏/还没加载完）时
    # 绝不能靠 URL 判定已登录——抖音登录页 URL 恰好是 creator.douyin.com/...，
    # 会被下方 LOGGED_URL_MARKERS 里的 'creator' 命中，导致全新 profile 被判「已登录」
    # 并 notify_java 写入一条假绑定记录（实测 __deskcheck 中招）。拿不到正文一律视为未登录。
    if not body.strip():
        return False
    # 登录表单特征：手机号/验证码/邮箱/账号输入框出现即视为登录页（小红书/抖音等）
    try:
        login_inputs = page.locator(
            'input[placeholder*="手机" i], input[placeholder*="验证码" i], '
            'input[placeholder*="邮箱" i], input[placeholder*="账号" i], '
            'input[placeholder*="password" i], input[type="password"]'
        ).count()
    except Exception:
        login_inputs = 0
    if login_inputs > 0:
        return False
    for t in LOGIN_TEXTS:
        if t in body:
            return False
    # 2026-10-11：页面上还能看到二维码（含微信/QQ 扫码授权 iframe）→ 一定未登录。
    # 硬证据优先于文案证据：企鹅号介绍页含「内容管理」「数据分析」等词，
    # 会撞上 LOGIN_EVIDENCE_TEXTS 被判已登录 + 假绑定（体检实测 state=done）。
    try:
        _qrloc = page.locator('img[src*="qrcode" i], img[src*="qr" i], '
                              'iframe[src*="open.weixin" i], iframe[src*="qrcode" i], '
                              'iframe[src*="ptlogin2" i]')
        for _i in range(min(_qrloc.count(), 5)):
            _el = _qrloc.nth(_i)
            try:
                if not _el.is_visible():
                    continue
                _bb = _el.bounding_box()
                if _bb and _bb['width'] >= 100 and _bb['height'] >= 60:
                    return False
            except Exception:
                continue
    except Exception:
        pass
    # ---- 以下为正向证据：看不到就认为未登录 ----
    for t in LOGIN_EVIDENCE_TEXTS:
        if t in body:
            return True
    for m in LOGGED_URL_MARKERS:
        if m in url:
            return True
    return False


QR_SELECTORS = [
    'canvas',
    'img[src^="data:image"]',
    'img[src*="qr" i]', 'img[src*="code" i]',
    'img[class*="qr" i]', 'img[class*="code" i]',
    'div[class*="qrcode" i] img', 'div[class*="qrcode" i] canvas',
    'div[class*="qr-code" i]', 'canvas[class*="qr" i]',
    '[id*="qrcode" i] img', '[id*="qrcode" i] canvas', '[id*="qr" i] img',
    'div[class*="scan" i] img', 'div[class*="login-code" i] img',
]


def read_mark(name):
    """读状态标记，不存在返回 None"""
    try:
        with open(os.path.join(MARK_DIR, name), 'r', encoding='utf-8') as f:
            return f.read().strip()
    except Exception:
        return None


def _decode_qr(path):
    """用 opencv 解码图片：返回二维码内容（非空字符串）才算真的是二维码，否则 None。
    这是"图里到底是不是二维码"的唯一判据——文件存在/尺寸正常都不算。"""
    try:
        import cv2
        img = cv2.imread(path)
        if img is None:
            return None
        gray = cv2.cvtColor(img, cv2.COLOR_BGR2GRAY)
        det = cv2.QRCodeDetector()
        # 2026-10-11：实测头条号/淘宝/京东/闲鱼的登录码带中心 logo，元素截图仅 130~210px，
        # 必须放大到 4 倍以上 cv2 才能定位成功（原实现最多 3 倍 → 一律误判 NO_QR）。
        # 小图放大 1/2/3/4/6/8 倍并追加 OTSU 二值化分支；大图（整页）仍限 3 倍，避免爆内存。
        _maxd = max(img.shape[:2])
        _scales = (1, 2, 3, 4, 6, 8) if _maxd <= 520 else (1, 2, 3)
        _preps = [gray]
        try:
            _preps.append(cv2.threshold(gray, 0, 255,
                                        cv2.THRESH_BINARY + cv2.THRESH_OTSU)[1])
        except Exception:
            pass
        for src in _preps:
            for scale in _scales:
                try:
                    im = src if scale == 1 else cv2.resize(src, None, fx=scale, fy=scale,
                                                           interpolation=cv2.INTER_CUBIC)
                    data, _pts, _ = det.detectAndDecode(im)
                    if data:
                        return data
                except Exception:
                    continue
        try:
            ok, datas, _p, _s = det.detectAndDecodeMulti(gray)
            if ok:
                for d in (datas or []):
                    if d:
                        return d
        except Exception:
            pass
    except Exception as e:
        log.warning('decode_qr err %s', str(e)[:100])
    return None


# 2026-10-11：登录页默认形态不显示二维码时，先点一下才出码（实测逐平台确认）。
# 值按序执行：普通字符串=按可见文本点；'@wx'=点页面里的微信登录图标；
# '@sel:<css>'=点选择器；'@nx,ny'=按视口比例坐标点。
PLATFORM_PRE = {
    '大鱼号': ['扫码登录'],
    '哔哩哔哩': ['微信登录'],
    'CSDN': ['App登录'],
    'SegmentFault': ['微信登录'],
    '企鹅号': ['微信登录', '@text:同意'],
    '小红书': ['登录'],
    '搜狐号': ['登录/注册', '@0.43,0.704'],
    '开源中国': ['@check', '@0.316,0.682'],
    '豆瓣': ['@wx'],
}
_JS_WX = """
() => {
  const kw = ['wechat','weixin','wx'];
  const els = document.querySelectorAll('a,img,button,i,span,div,li');
  for (const el of els) {
    const s = ((el.getAttribute('src')||'') + ' ' + (el.getAttribute('href')||'') + ' ' +
               (el.className||'').toString() + ' ' + (el.getAttribute('alt')||'')).toLowerCase();
    if (!kw.some(k => s.includes(k))) continue;
    const r = el.getBoundingClientRect();
    if (r.width < 14 || r.height < 14 || r.top < 0 || r.left < 0) continue;
    const st = getComputedStyle(el);
    if (st.visibility === 'hidden' || st.display === 'none') continue;
    el.click();
    return el.tagName + '|' + s.slice(0, 60);
  }
  return null;
}
"""


_JS_CHECK_AGREE = """
() => { let n = 0; document.querySelectorAll('input[type=checkbox]').forEach(c => { if (!c.checked) { c.click(); n++; } }); return n; }
"""


def pre_platform_click(page, platform):
    """平台专属前置点击。返回（可能已切换的）page 对象。"""
    for item in PLATFORM_PRE.get(platform, []):
        try:
            if item == '@wx':
                hit = page.evaluate(_JS_WX)
                log.info('pre wx %s -> %s', platform, hit)
            elif item == '@check':
                _n = page.evaluate(_JS_CHECK_AGREE)
                log.info('pre check %s -> %s', platform, _n)
            elif item.startswith('@sel:'):
                sel = item[5:]
                loc = page.locator(sel)
                for i in range(min(loc.count(), 8)):
                    l = loc.nth(i)
                    if l.is_visible():
                        l.click(timeout=3000)
                        log.info('pre sel %s %s', platform, sel[:50])
                        break
            elif item.startswith('@text:'):
                txt = item[6:]
                locs = page.get_by_text(txt, exact=True)
                hit = False
                for i in range(min(locs.count(), 8)):
                    l = locs.nth(i)
                    try:
                        if l.is_visible():
                            l.click(timeout=3000)
                            hit = True
                            break
                    except Exception:
                        continue
                log.info('pre text %s %s hit=%s', platform, txt, hit)
            elif item.startswith('@'):
                nx, ny = [float(v) for v in item[1:].split(',')]
                page.mouse.click(nx * 1280, ny * 900)
                log.info('pre mouse %s %s', platform, item)
            else:
                # 按「文本最短」优先点击：页面上常同时存在「同意」和「我已阅读并同意…」，
                # 直接取 first 会点到长文本（不可点）→ 实测企鹅号因此超时失败。
                locs = page.get_by_text(item, exact=False)
                cand = []
                for i in range(min(locs.count(), 12)):
                    l = locs.nth(i)
                    try:
                        if not l.is_visible():
                            continue
                        t = (l.inner_text(timeout=1000) or '').strip()
                        cand.append((len(t), i))
                    except Exception:
                        continue
                cand.sort()
                hit = False
                for _, i in cand:
                    try:
                        locs.nth(i).click(timeout=2500)
                        hit = True
                        break
                    except Exception:
                        continue
                log.info('pre click %s %s hit=%s', platform, item, hit)
            time.sleep(3.5)
            if len(page.context.pages) > 1:
                try:
                    pg = page.context.pages[-1]
                    pg.bring_to_front()
                    page = pg
                except Exception:
                    pass
        except Exception as e:
            log.warning('pre fail %s %s %s', platform, item, str(e)[:60])
    return page


def click_scan_tab(page):
    """部分平台登录页默认是验证码/密码登录，需要先切到「扫码登录」标签。
    只点文本很短的可点击元素，避免点到页脚/正文里的"扫码"字样。
    2026-10-11：exact=True 改为 False —— 实测大鱼号元素文本含空格/图标字，精确匹配点不中。"""
    for txt in ['扫码登录', '二维码登录']:
        try:
            loc = page.get_by_text(txt, exact=False).first
            if loc.count() > 0 and loc.is_visible():
                loc.click(timeout=3000)
                time.sleep(2)
                log.info('clicked scan tab: %s', txt)
                return True
        except Exception:
            continue
    return False


_LAST_DISMISS = 0.0


def _my_window_ids(userdata_dir):
    """本会话 Chrome 的 X 窗口 id 列表（补丁14，按 --user-data-dir 精确定位）。

    为什么必须精确到"本会话"：:55 上可能同时开着多个账号的扫码窗口（实测 15:20 就有
    快手 + 抖音两个真实会话），按窗口名找全部 Chrome 再广播按键，会把 Escape 之类
    送到**别人正在扫码的窗口**上。这里只认命令行里带本会话 user-data-dir 的 chrome 进程。
    """
    disp = os.environ.get('DISPLAY', ':55')
    env = dict(os.environ, DISPLAY=disp)
    pids = []
    try:
        for d in os.listdir('/proc'):
            if not d.isdigit():
                continue
            try:
                with open('/proc/%s/cmdline' % d, 'rb') as f:
                    cl = f.read().decode('utf-8', 'ignore')
            except Exception:
                continue
            if 'chrome-linux64/chrome' in cl and userdata_dir in cl:
                pids.append(d)
    except Exception:
        return []
    wins = []
    for pid in pids:
        try:
            out = subprocess.run(['xdotool', 'search', '--onlyvisible', '--pid', pid],
                                 env=env, capture_output=True, text=True, timeout=6).stdout
        except Exception:
            continue
        for w in out.split():
            if w not in wins:
                wins.append(w)
    return wins


def _dismiss_native_dialogs(wins=None):
    """清掉 Chromium 原生「Open xdg-open?」外部协议对话框（补丁13/14，2026-10-10）。

    实测结论（别再走弯路）：
      - 它是 Chrome **自绘**的 views 模态框，X 层没有独立 window（xdotool 按名字找不到）；
      - Playwright 的 page.keyboard.press('Escape') 对它无效（按键进的是网页）；
      - 启动参数 --disable-features=ExternalProtocolDialog 无效（feature 名不存在）；
      - Chromium 策略 URLBlocklist 也无效（Playwright 的 Chromium 不读 /etc/chromium/policies）；
      - 只有"从 X 层关"有效：向**本会话**的 Chrome 窗口发 Escape（10-10 上午人工验证），
        或更准地点它的 Cancel 按钮。
    参数 wins 必须是本会话窗口 id（见 _my_window_ids）。**wins 为空时什么都不做** ——
    绝不广播式发键，否则会误伤同一桌面上别的账号/会话正在用的窗口（这是真实踩过的坑）。
    只有 OCR 确实读到 'xdg-open' 字样才动作，避免把 Escape 送进正经页面。
    """
    global _LAST_DISMISS
    if not wins:
        return 0
    now = time.time()
    if now - _LAST_DISMISS < 4.0:      # 节流：窗口截图 + OCR 有成本
        return 0
    _LAST_DISMISS = now
    disp = os.environ.get('DISPLAY', ':55')
    env = dict(os.environ, DISPLAY=disp)
    n = 0
    for wid in wins:
        shot = '/tmp/_scan_dlg_%s.png' % wid
        try:
            if subprocess.run(['import', '-window', wid, shot], env=env,
                              capture_output=True, timeout=12).returncode != 0:
                continue
            tsv = subprocess.run(['tesseract', shot, 'stdout', '-l', 'eng', '--psm', '11', 'tsv'],
                                 capture_output=True, text=True, timeout=25).stdout
        except Exception as e:
            log.debug('dismiss: shot/ocr fail %s', str(e)[:60])
            continue
        hit = None
        cancel = None
        for line in tsv.splitlines()[1:]:
            parts = line.split('\t')
            if len(parts) < 12:
                continue
            word = (parts[11] or '').strip().lower()
            try:
                x, y, w, h = int(parts[6]), int(parts[7]), int(parts[8]), int(parts[9])
            except Exception:
                continue
            if 'xdg' in word:
                hit = (x + w // 2, y + h // 2)
            elif word in ('cancel', 'cance1', 'cancel.'):
                cancel = (x + w // 2, y + h // 2, y)
        if not hit:
            continue
        ox = oy = 0
        try:
            g = subprocess.run(['xdotool', 'getwindowgeometry', '--shell', wid],
                               env=env, capture_output=True, text=True, timeout=6).stdout
            for ln in g.splitlines():
                if ln.startswith('X='):
                    ox = int(ln.split('=')[1])
                elif ln.startswith('Y='):
                    oy = int(ln.split('=')[1])
        except Exception:
            pass
        if cancel and cancel[2] > hit[1]:
            try:
                subprocess.run(['xdotool', 'mousemove', str(ox + cancel[0]), str(oy + cancel[1])],
                               env=env, timeout=6)
                time.sleep(0.3)
                subprocess.run(['xdotool', 'click', '1'], env=env, timeout=6)
                time.sleep(0.6)
                log.info('dismissed xdg-open dialog: clicked Cancel win=%s at (%s,%s)',
                         wid, ox + cancel[0], oy + cancel[1])
                n += 1
                continue
            except Exception as e:
                log.debug('dismiss: click cancel fail %s', str(e)[:60])
        try:
            subprocess.run(['xdotool', 'key', '--window', wid, 'Escape'],
                           env=env, capture_output=True, timeout=6)
            log.info('dismissed xdg-open dialog: Escape win=%s', wid)
            n += 1
        except Exception:
            pass
    return n


def try_qr_shot(page, path):
    """定位二维码元素截图，并**解码验证**：解不出内容就不算成功（返回 False）。"""
    for sel in QR_SELECTORS:
        try:
            loc = page.locator(sel)
            cnt = min(loc.count(), 6)
            for i in range(cnt):
                el = loc.nth(i)
                try:
                    if not el.is_visible():
                        continue
                    box = el.bounding_box()
                    if not box or box['width'] < 80 or box['height'] < 80:
                        continue
                    # 过大的一律不是二维码（多半是整块容器），避免截一整页
                    if box['width'] > 620 or box['height'] > 620:
                        continue
                    el.screenshot(path=path)
                    if _decode_qr(path):
                        log.info('qr ok sel=%s box=%s', sel, box)
                        return True
                except Exception:
                    continue
        except Exception:
            continue
    return False


def _safe_shot(page, path, timeout=20000):
    """页面截图（容错）。第三方授权页常有持续动画 / 字体加载不完，普通 screenshot 会
    卡在 "waiting for fonts to load" 直到超时（企鹅号、飞书实测 30s Timeout）。
    依次尝试：普通 → animations='disabled' → 限视口 clip。全部失败返回 False。"""
    for _kw in ({}, {'animations': 'disabled'},
                {'animations': 'disabled',
                 'clip': {'x': 0, 'y': 0, 'width': 1280, 'height': 900}}):
        try:
            page.screenshot(path=path, timeout=timeout, **_kw)
            return True
        except Exception as e:
            log.warning('safe_shot fail(%s): %s',
                        _kw.get('animations', 'plain'), str(e)[:70])
    # 2026-10-11 飞书专项：Playwright 三次都失败时的最后兜底 —— 直接走 CDP 向渲染器要帧。
    # 第三方登录页（飞书/企鹅号实测）常卡在 "waiting for font" 直到超时，而 CDP
    # Page.captureScreenshot 不受这条等待约束（0.1~0.2s 返回，且解得出真码）。
    try:
        import base64 as _b64
        _cdp = page.context.new_cdp_session(page)
        _res = _cdp.send('Page.captureScreenshot',
                         {'format': 'png', 'fromSurface': False})
        with open(path, 'wb') as _f:
            _f.write(_b64.b64decode(_res['data']))
        if os.path.exists(path) and os.path.getsize(path) > 1000:
            log.info('safe_shot ok via CDP bytes=%d', os.path.getsize(path))
            return True
    except Exception as _e:
        log.warning('safe_shot cdp fail: %s', str(_e)[:90])
    return False


def crop_qr(page, path, platform):
    """按平台预置区域裁剪兜底（部分平台二维码在 canvas 内部，元素截图拿不到）。
    2026-10-10 起必须通过 opencv 解码验证：解不出内容的裁剪结果一律不算成功，
    避免把首页大图/插画当成二维码交给用户（实测大众点评、得物、企业微信均中招）。"""
    region = PLATFORM_CROP.get(platform)
    try:
        tmp = path + '.full.png'
        _safe_shot(page, tmp)
        if region:
            from PIL import Image
            im = Image.open(tmp)
            w, h = im.size
            x1, y1, x2, y2 = region
            box = (int(w * x1), int(h * y1), int(w * x2), int(h * y2))
            crop = im.crop(box)
            crop = crop.resize((crop.width * 3, crop.height * 3), Image.LANCZOS)
            crop.save(path)
            if _decode_qr(path):
                log.info('crop_qr decoded ok %s %s', platform, crop.size)
                try:
                    os.remove(tmp)
                except Exception:
                    pass
                return True
            log.info('crop_qr 裁剪区解不出二维码 %s（转整页扫描兜底）', platform)
        # 2026-10-11：region 缺失或裁错时不再直接放弃 —— 部分平台的码在 iframe/canvas 里
        # （淘宝/闲鱼/CSDN/SegmentFault 实测），page.locator 定位不到，只能从整页图里扫出来。
        ok = _scan_page_qr(tmp, path)
        try:
            os.remove(tmp)
        except Exception:
            pass
        if ok:
            log.info('fullpage_qr decoded ok %s', platform)
            return True
        log.info('crop_qr 整页扫描也未发现二维码 %s（不视为成功）', platform)
        return False
    except Exception as e:
        log.warning('crop_qr err %s', str(e)[:100])
        return False


def _scan_page_qr(full_png, out_path):
    """整页多尺度分块扫描二维码（兜底）：解出第一个真码就把该区域裁出存到 out_path。
    只在元素定位失败时走这里，所以整页优先（登录页通常只有一个主码），避免误取页脚小码。"""
    try:
        import cv2
        from PIL import Image
        img = cv2.imread(full_png)
        if img is None:
            return False
        h, w = img.shape[:2]
        det = cv2.QRCodeDetector()
        cands = [(0, 0, w, h, 2), (0, 0, w, h, 3)]
        for rows, cols in ((2, 2), (3, 3)):
            for r in range(rows):
                for c in range(cols):
                    cands.append((int(w * c / cols), int(h * r / rows),
                                  int(w * (c + 1) / cols), int(h * (r + 1) / rows), 2))
        for (x1, y1, x2, y2, s) in cands:
            sub = img[y1:y2, x1:x2]
            if sub is None or sub.size == 0:
                continue
            im = cv2.resize(sub, None, fx=s, fy=s, interpolation=cv2.INTER_CUBIC)
            try:
                data, pts, _ = det.detectAndDecode(im)
            except Exception:
                continue
            if not (data and pts is not None):
                continue
            p = pts.reshape(-1, 2) / float(s)
            bx1 = max(0, int(p[:, 0].min()) + x1)
            by1 = max(0, int(p[:, 1].min()) + y1)
            bx2 = min(w, int(p[:, 0].max()) + x1)
            by2 = min(h, int(p[:, 1].max()) + y1)
            if bx2 - bx1 < 40 or by2 - by1 < 40:
                continue
            mx = int((bx2 - bx1) * 0.08)
            my = int((by2 - by1) * 0.08)
            box = (max(0, bx1 - mx), max(0, by1 - my), min(w, bx2 + mx), min(h, by2 + my))
            im2 = Image.open(full_png).crop(box)
            im2 = im2.resize((max(im2.width, 60) * 3, max(im2.height, 60) * 3), Image.LANCZOS)
            im2.save(out_path)
            if _decode_qr(out_path):
                log.info('_scan_page_qr hit %s box=%s', os.path.basename(full_png), box)
                return True
        return False
    except Exception as e:
        log.warning('_scan_page_qr err %s', str(e)[:100])
        return False


def refresh_expired_qr(page):
    """检测二维码失效/刷新提示并点击刷新，返回是否刷新了"""
    try:
        for txt in ['点击刷新', '刷新二维码', '二维码失效', '刷新', 'reload']:
            loc = page.get_by_text(txt, exact=False).first
            if loc.count() > 0 and loc.is_visible():
                try:
                    loc.click(timeout=3000)
                    return True
                except Exception:
                    continue
    except Exception:
        pass
    return False


def main():
    platform = sys.argv[1] if len(sys.argv) > 1 else ''
    # 2026-10-10 多账户改造：第 2 个参数为账号标识 accountKey（默认 'default'）
    # slot 用于隔离：登录态目录 / storage_state / 状态标记 / 二维码文件
    # accountKey='default' 时 slot 与平台名完全相同，保证已有账号登录态平滑沿用
    account_key = sys.argv[2] if len(sys.argv) > 2 and sys.argv[2] else 'default'
    slot = platform if account_key == 'default' else '%s__%s' % (platform, account_key)
    page_url = PLATFORM_PAGES.get(platform)
    if not page_url:
        mark('err_%s' % slot, 'unknown platform')
        print('ERR unknown platform')
        return 1

    os.makedirs(PROFILE_ROOT, exist_ok=True)
    os.makedirs(QR_DIR, exist_ok=True)
    mark('state_%s' % slot, 'starting')

    from playwright.sync_api import sync_playwright
    # 用 user-data-dir 方式启动浏览器，和抖音 Agent 共享登录态
    userdata_dir_map = {
        '抖音': 'douyin_userdata',
        '快手': 'kuaishou_userdata',
        '小红书': 'xiaohongshu_userdata',
        '哔哩哔哩': 'bilibili_userdata',
        '头条号': 'toutiao_userdata',
        '视频号': 'channels_userdata',
        '微博': 'weibo_userdata',
        '知乎': 'zhihu_userdata',
        '百家号': 'baijiahao_userdata',
        '西瓜视频': 'xigua_userdata',
        '微信公众号': 'wechat_mp_userdata',
        '企鹅号': 'qiehao_userdata',
        '大鱼号': 'dayu_userdata',
        '网易号': 'wangyi_userdata',
        '搜狐号': 'sohu_userdata',
        '简书': 'jianshu_userdata',
        '豆瓣': 'douban_userdata',
        '大众点评': 'dianping_userdata',
        '美团': 'meituan_userdata',
        '淘宝直播': 'taobao_live_userdata',
        '京东直播': 'jd_live_userdata',
        '得物': 'dewu_userdata',
        '闲鱼': 'xianyu_userdata',
        '陌陌': 'momo_userdata',
        'Soul': 'soul_userdata',
        '贴吧': 'tieba_userdata',
        '豆瓣小组': 'douban_group_userdata',
        '知乎专栏': 'zhihu_zhuanlan_userdata',
        'CSDN': 'csdn_userdata',
        '掘金': 'juejin_userdata',
        'SegmentFault': 'segmentfault_userdata',
        '开源中国': 'oschina_userdata',
        '稀土掘金': 'xitu_juejin_userdata',
        '微博故事': 'weibo_story_userdata',
        '微头条': 'weitoutiao_userdata',
        '多闪': 'duoshan_userdata',
        '飞书': 'feishu_userdata',
        '企业微信': 'wework_userdata',
        '钉钉': 'dingtalk_userdata',
        '快手商家': 'ks_merchant_userdata',
        '抖音商家': 'douyin_merchant_userdata',
        '视频号商家': 'shipinhao_merchant_userdata',
        'B站商家': 'bilibili_merchant_userdata',
        '唯品会': 'vip_userdata',
        '梨视频': 'pear_userdata',
    }
    _ud = userdata_dir_map.get(platform, 'default_userdata')
    if account_key != 'default':
        _ud = '%s__%s' % (_ud, account_key)
    userdata_dir = os.path.join(PROFILE_ROOT, _ud)
    os.makedirs(userdata_dir, exist_ok=True)

    with sync_playwright() as p:
        # 2026-10-11 LC-MEITUAN-BIND-1011：美团创作者登录页(czz.meituan.com)会让
        #   本机 Chromium 渲染进程 SIGTRAP 崩溃（前端 Aw,Snap! / noVNC 白屏 /
        #   dmesg Compositor trap int3）。13 组启动参数矩阵实测：仅 --no-zygote
        #   能正常渲染，其余变体全崩。只对美团追加，其他平台参数完全不变。
        _launch_args = ['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu',
                        '--disable-features=ExternalProtocolDialog']
        if platform == '美团':
            _launch_args.append('--no-zygote')
        ctx = p.chromium.launch_persistent_context(
            user_data_dir=userdata_dir,
            headless=False,
            executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
            args=_launch_args,
            user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
            viewport={'width': 1280, 'height': 900},
        )
        # 2026-10-10 13:40 补丁10：抖音风控弹窗里混着 snssdk:// 这类唤起外部 App 的链接，
        # 点到会弹 Chromium 原生「要用 xdg-open 打开」对话框，页面被卡死、短信也发不出去。
        # 这里在页面里装一层拦截：任何非 http(s) 的链接点击/打开一律吞掉。
        try:
            ctx.add_init_script(
                '(function(){'
                'var _isBad=function(u){return !!(u&&typeof u==="string"&&!/^(https?:|#|\\/|about:|javascript:)/i.test(u));};'
                'var _block=function(e){try{var t=e.target,a=t&&t.closest?t.closest("a[href]"):null;'
                'if(a&&_isBad(a.getAttribute("href"))){e.preventDefault();e.stopPropagation();e.stopImmediatePropagation();}}catch(_){}};'
                'document.addEventListener("click",_block,true);'
                'window.addEventListener("click",_block,true);'
                'var _open=window.open;'
                'window.open=function(u){try{if(_isBad(u)){return null;}}catch(_){} return _open.apply(window,arguments);};'
                # 补丁12：自动唤起 App 不只靠点击，还常用 location.href 赋值 / 动态插 iframe，
                #   这两条路径上面的 click 拦截管不到，一并堵掉（都包 try，失败不影响原逻辑）。
                'try{var _la=window.location.assign.bind(window.location);'
                'window.location.assign=function(u){try{if(_isBad(u)){return;}}catch(_){} return _la.apply(window.location,arguments);};}catch(_){}'
                'try{var _lr=window.location.replace.bind(window.location);'
                'window.location.replace=function(u){try{if(_isBad(u)){return;}}catch(_){} return _lr.apply(window.location,arguments);};}catch(_){}'
                'try{var _mo=new MutationObserver(function(ms){for(var i=0;i<ms.length;i++){var ns=ms[i].addedNodes;'
                'for(var j=0;j<ns.length;j++){var nd=ns[j];if(nd&&nd.nodeType===1&&nd.getAttribute){'
                'var u2=nd.getAttribute("src")||nd.getAttribute("href");if(_isBad(u2)){try{nd.remove();}catch(_){}}}}}}});'
                '_mo.observe(document.documentElement||document,{childList:true,subtree:true});}catch(_){}'
                '})();'
            )
        except Exception as _e:
            log.warning('add_init_script fail: %s', str(_e)[:80])
        page = ctx.pages[0] if ctx.pages else ctx.new_page()

        # 补丁13/14：清原生弹窗的统一入口（每次都重算本会话窗口，避免误伤别的账号会话）
        def _dismiss():
            return _dismiss_native_dialogs(_my_window_ids(userdata_dir))

        # 2026-10-11：企鹅号/百家号等页面资源多，等 'load' 会 45s 超时并 FATAL 掉整个
        # 扫码流程（体检实测 ERROR）。改为 domcontentloaded 优先、commit 兜底，
        # 任何导航异常都不再中断后续抓码（抓码前本来还有渲染等待）。
        try:
            page.goto(page_url, timeout=45000, wait_until='domcontentloaded')
        except Exception as _ge:
            log.warning('goto domcontentloaded fail: %s', str(_ge)[:80])
            try:
                page.goto(page_url, timeout=30000, wait_until='commit')
            except Exception as _ge2:
                log.warning('goto commit fail: %s', str(_ge2)[:80])
        # 补丁12：页面一加载抖音就会自动唤起 App，立刻弹原生 xdg-open 对话框并阻塞渲染。
        # 先清一次再等渲染，等完再清一次，保证交给用户/抓码流程的是干净页面。
        _dismiss()
        time.sleep(15)
        _dismiss()
        # 抖音：先切到"扫码登录"tab（默认可能显示验证码登录，等页面完全加载再点）
        if platform == '抖音':
            # 2026-10-10：抖音登录页的切换入口不止一种文案/图标，只试 text=扫码登录
            # 一旦超时就彻底放弃，后面 crop_qr 会一直「裁剪区解不出二维码」（实测卡满 10 分钟）。
            # 这里改成多组备选选择器依次尝试，全部失败也如实记日志，方便定位。
            _tab_tried = False
            for _sel in ['text=扫码登录', 'text=二维码登录',
                         'div[class*="scan" i]', 'span[class*="scan" i]',
                         '[class*="qrcode" i]', '[class*="qr-code" i]',
                         'img[src*="qr" i]', 'canvas']:
                try:
                    _loc = page.locator(_sel).first
                    if _loc.count() > 0 and _loc.is_visible():
                        _loc.click(timeout=3000)
                        time.sleep(3)
                        _tab_tried = True
                        log.info('douyin switched to scan tab via %s', _sel)
                        break
                except Exception as _e:
                    log.warning('douyin scan tab fail[%s]: %s', _sel, str(_e)[:60])
            if not _tab_tried:
                log.warning('douyin scan tab: 所有备选选择器都没点到，后续可能抓不到二维码')
        # 微博：先切到"扫码登录"tab
        if platform == '微博':
            try:
                # 微博登录页默认是账号密码登录，需要点击二维码图标切到扫码
                qr_icon_selectors = [
                    'div[class*="qrcode" i]',
                    'span[class*="qr" i]',
                    'img[class*="qr" i]',
                    'text=扫码登录',
                ]
                for sel in qr_icon_selectors:
                    try:
                        loc = page.locator(sel).first
                        if loc.count() > 0 and loc.is_visible():
                            loc.click(timeout=3000)
                            time.sleep(3)
                            log.info('weibo switched to scan tab')
                            break
                    except Exception:
                        continue
            except Exception as e:
                log.warning('weibo scan tab click fail: %s', str(e)[:80])

        # 梨视频：登录入口不是独立页面，而是首页点「登录」弹的浮层里选「微信登录」才会出码。
        # 2026-10-10 实测：首页整页 cv2 解码 = None（只有 App 下载二维码），不点这步必然 no_qr；
        #   调 societylogin('WEIXIN') 后整页解码出 open.weixin.qq.com/connect/confirm?uuid=... 。
        # 前置动作必须放在 is_logged_in 之前，否则「已登录」判断会在浮层还没弹出来时就跑掉。
        if platform == '梨视频':
            _pear_ok = False
            try:
                _r = page.evaluate(
                    "(typeof societylogin === 'function') ? (societylogin('WEIXIN'), 'called') : 'nofunc'")
                if _r == 'called':
                    _pear_ok = True
                    log.info('pear called societylogin(WEIXIN)')
                else:
                    log.warning('pear societylogin not defined, fallback to click')
            except Exception as _e:
                log.warning('pear societylogin fail: %s', str(_e)[:80])
            if _pear_ok:
                time.sleep(10)   # 微信授权页加载 + 二维码渲染
            if not _pear_ok:
                for _sel in ['div[class*="wechat" i]', '[onclick*="WEIXIN"]', 'text=微信登录']:
                    try:
                        _loc = page.locator(_sel).first
                        if _loc.count() > 0 and _loc.is_visible():
                            _loc.click(timeout=4000)
                            time.sleep(10)
                            _pear_ok = True
                            log.info('pear clicked wechat via %s', _sel)
                            break
                    except Exception as _e:
                        log.warning('pear wechat click fail[%s]: %s', _sel, str(_e)[:60])
            if not _pear_ok:
                log.warning('梨视频：没唤起微信登录二维码，后续可能抓不到码')

        # 若已登录则直接成功
        if is_logged_in(page):
            try:
                ctx.storage_state(path=os.path.join(PROFILE_ROOT, slot + '.json'))
            except Exception:
                pass
            # 2026-10-10：已登录不会重新截图，必须清掉上一次的旧二维码，
            # 否则前端拿到的还是几天前的死码（曾显示过 09-19 的残留图）
            _old_qr = os.path.join(QR_DIR, 'scan_%s.png' % slot)
            if os.path.exists(_old_qr):
                os.remove(_old_qr)
            mark('qrv_%s' % slot, 'no')
            mark('state_%s' % slot, 'done')
            mark('prelog_%s' % slot, '1')
            notify_java(platform, account_key)
            ctx.close()
            print('ALREADY_LOGGED')
            return 0

        # ===== 美团：手机号登录模式（2026-10-10 新增）=====
        # 美团创作者开放平台登录页只有「手机号 + 短信验证码」，压根没有二维码，
        # 走扫码流程必然 no_qr。2026-10-10 实测无滑块风控，可全程自动化。
        # 这里自包含走完全流程后直接返回，不进后面的抓码 / 轮询逻辑。
        if platform == '\u7f8e\u56e2':
            # 2026-10-11 补丁2：风控页「身份核实」要填中文实名，但远程桌面没有中文输入法、
            # noVNC 只转发原始按键，用户打不出中文。这里从 risk_name_<slot>.txt 读文本，
            # 用 DOM value setter 直接注入（可写任意 Unicode），完全绕开 X 键盘。
            # 页面没出现风控页时什么都不做；文件不删除，保证幂等、可重复触发。
            def _mt_risk(_tag):
                _p = os.path.join(MARK_DIR, 'risk_name_%s.txt' % slot)
                if not os.path.exists(_p):
                    return False
                try:
                    _v = open(_p, encoding='utf-8').read().strip()
                except Exception:
                    return False
                if not _v:
                    return False
                try:
                    _b = page.evaluate(
                        "document.body ? document.body.innerText.slice(0,900) : ''") or ''
                except Exception:
                    return False
                if ('\u8eab\u4efd\u6838\u5b9e' not in _b) and ('\u5b9e\u540d' not in _b):
                    return False
                log.info('meituan risk-verify page @%s, injecting name len=%d', _tag, len(_v))
                try:
                    _r = page.evaluate("""(v) => {
                        const ins = [...document.querySelectorAll('input')]
                            .filter(i => i.offsetParent !== null && !i.disabled && i.type !== 'checkbox');
                        const t = ins[0];
                        if (!t) return 'no-input';
                        t.focus();
                        const st = Object.getOwnPropertyDescriptor(
                            HTMLInputElement.prototype, 'value').set;
                        st.call(t, v);
                        t.dispatchEvent(new Event('input', {bubbles: true}));
                        t.dispatchEvent(new Event('change', {bubbles: true}));
                        return 'ok:' + t.value;
                    }""", _v)
                    log.info('meituan risk name injected -> %s', str(_r)[:60])
                except Exception as _e:
                    log.warning('meituan risk inject fail: %s', str(_e)[:100])
                time.sleep(1)
                for _s in ['button:has-text("\u786e\u5b9a")',
                           'button:has-text("\u63d0\u4ea4")',
                           'a:has-text("\u786e\u5b9a")']:
                    try:
                        _l = page.locator(_s).first
                        if _l.count() > 0:
                            _l.click(timeout=5000)
                            log.info('meituan risk confirm clicked via %s', _s)
                            break
                    except Exception:
                        pass
                time.sleep(2)
                return True
            _mt_risk('branch-start')
            _mt_ph_path = os.path.join(MARK_DIR, 'phone_%s.txt' % slot)
            _mt_sms_path = os.path.join(MARK_DIR, 'sms_code_%s.txt' % slot)
            _mt_phone = ''
            # ① 等后端把手机号写进来（前端弹窗要用户填，最多等 3 分钟）
            for _i in range(60):
                try:
                    if os.path.exists(_mt_ph_path):
                        _mt_phone = open(_mt_ph_path, encoding='utf-8').read().strip()
                except Exception:
                    _mt_phone = ''
                if len(_mt_phone) >= 11:
                    break
                time.sleep(3)
            if len(_mt_phone) < 11:
                mark('qrv_%s' % slot, 'no')
                mark('state_%s' % slot, 'phone_required')
                log.warning('meituan: 3 分钟内没拿到手机号（%s 不存在或为空）', _mt_ph_path)
                ctx.close()
                return 1
            mark('state_%s' % slot, 'phone_required')
            log.info('meituan phone mode start, phone=%s****%s', _mt_phone[:3], _mt_phone[7:])
            _mt_risk('pre-phone')

            # ② 填手机号
            try:
                page.fill('input[placeholder*="\u624b\u673a\u53f7" i]', _mt_phone, timeout=8000)
                log.info('meituan phone filled')
            except Exception as _e:
                log.warning('meituan phone fill fail: %s', str(_e)[:100])
                try:
                    page.evaluate("""(v) => {
                        const i = document.querySelector('input[type=tel]');
                        if (!i) return 'no-input';
                        const st = Object.getOwnPropertyDescriptor(
                            HTMLInputElement.prototype, 'value').set;
                        st.call(i, v);
                        i.dispatchEvent(new Event('input', {bubbles: true}));
                        return 'ok';
                    }""", _mt_phone)
                    log.info('meituan phone filled via dom')
                except Exception as _e2:
                    log.warning('meituan phone dom fill fail: %s', str(_e2)[:80])
            time.sleep(1)

            # ③ 勾选用户协议（不勾点发送会失败）
            try:
                _ck = page.evaluate("""() => {
                    const c = document.getElementById('inputChecked');
                    if (!c) return 'no-checkbox';
                    if (!c.checked) c.click();
                    return c.checked ? 'checked' : 'unchecked';
                }""")
                log.info('meituan agreement -> %s', _ck)
            except Exception as _e:
                log.warning('meituan agreement fail: %s', str(_e)[:80])
            time.sleep(1)

            # ④ 点「发送验证码」
            _mt_sent = False
            for _sel in ['#sendCodeBtnText', 'text=\u53d1\u9001\u9a8c\u8bc1\u7801']:
                try:
                    _l = page.locator(_sel).first
                    if _l.count() > 0:
                        _l.click(timeout=5000)
                        _mt_sent = True
                        log.info('meituan send-code clicked via %s', _sel)
                        break
                except Exception as _e:
                    log.warning('meituan send-code fail[%s]: %s', _sel, str(_e)[:60])
            if not _mt_sent:
                mark('qrv_%s' % slot, 'no')
                mark('state_%s' % slot, 'error')
                log.warning('meituan: 没点到「发送验证码」按钮')
                ctx.close()
                return 1
            time.sleep(3)
            # 写 sms_req → 后端置 state=sms_required → 前端弹出填码框
            mark('sms_req_%s' % slot, _mt_phone[:3] + '****' + _mt_phone[7:])
            mark('state_%s' % slot, 'sms_required')
            log.info('meituan sms sent, waiting for code')

            # ⑤ 等用户在后台填的验证码，填进页面并点「登录 / 注册」（最多 3 轮，码错可重填）
            for _attempt in range(3):
                _mt_code = ''
                _mt_deadline = time.time() + 600
                while time.time() < _mt_deadline:
                    try:
                        if os.path.exists(_mt_sms_path):
                            _mt_code = open(_mt_sms_path, encoding='utf-8').read().strip()
                    except Exception:
                        _mt_code = ''
                    if _mt_code:
                        break
                    if read_mark('state_%s' % slot) == 'error':
                        break
                    time.sleep(2)
                if not _mt_code:
                    mark('state_%s' % slot, 'timeout')
                    log.warning('meituan: 等验证码超时')
                    ctx.close()
                    return 1

                # 填验证码
                try:
                    page.fill('input[placeholder*="\u9a8c\u8bc1\u7801" i]', _mt_code, timeout=8000)
                    log.info('meituan sms code filled')
                except Exception as _e:
                    log.warning('meituan sms fill fail: %s', str(_e)[:100])
                    try:
                        page.evaluate("""(v) => {
                            const ins = [...document.querySelectorAll('input')]
                                        .filter(i => i.offsetParent !== null);
                            const t = ins.find(i => (i.getAttribute('placeholder') || '')
                                                     .includes('\u9a8c\u8bc1\u7801')) || ins[0];
                            if (!t) return 'no-input';
                            const st = Object.getOwnPropertyDescriptor(
                                HTMLInputElement.prototype, 'value').set;
                            st.call(t, v);
                            t.dispatchEvent(new Event('input', {bubbles: true}));
                            return 'ok';
                        }""", _mt_code)
                        log.info('meituan sms code filled via dom')
                    except Exception as _e2:
                        log.warning('meituan sms dom fill fail: %s', str(_e2)[:80])
                time.sleep(1)

                # 点登录（美团按钮是 #iloginBtn，文案「登录 / 注册」）
                _mt_clicked = False
                for _sel in ['#iloginBtn', 'button:has-text("\u767b\u5f55")']:
                    try:
                        _l = page.locator(_sel).first
                        if _l.count() > 0:
                            _l.click(timeout=5000)
                            _mt_clicked = True
                            log.info('meituan login clicked via %s', _sel)
                            break
                    except Exception as _e:
                        log.warning('meituan login click fail[%s]: %s', _sel, str(_e)[:60])
                if not _mt_clicked:
                    log.warning('meituan: 没点到登录按钮')
                _mt_risk('post-login')

                # 等跳转 / 登录态（最多 20 秒）
                _mt_ok = False
                for _i in range(10):
                    time.sleep(2)
                    try:
                        _u = (page.url or '').lower()
                        _b = page.evaluate(
                            "document.body ? document.body.innerText.slice(0,1500) : ''") or ''
                    except Exception:
                        _u, _b = '', ''
                    if ('\u9a8c\u8bc1\u7801\u9519\u8bef' in _b or '\u9a8c\u8bc1\u7801\u6709\u8bef' in _b
                            or '\u9a8c\u8bc1\u7801\u4e0d\u6b63\u786e' in _b
                            or '\u8bf7\u91cd\u65b0\u83b7\u53d6' in _b
                            or '\u624b\u673a\u53f7\u8f93\u5165\u4e0d\u6b63\u786e' in _b):
                        log.warning('meituan login rejected by page: %s',
                                    _b.replace('\n', ' | ')[:200])
                        break
                    if is_logged_in(page) or ('new/login' not in _u and _u):
                        _mt_ok = True
                        break
                if _mt_ok:
                    try:
                        ctx.storage_state(path=os.path.join(PROFILE_ROOT, slot + '.json'))
                    except Exception:
                        pass
                    mark('qrv_%s' % slot, 'no')
                    mark('state_%s' % slot, 'done')
                    mark('scanned_%s' % slot, '1')
                    try:
                        os.remove(_mt_sms_path)
                    except Exception:
                        pass
                    notify_java(platform, account_key)
                    print('PHONE_LOGIN_OK')
                    ctx.close()
                    return 0
                # 没成功：清掉旧码、让用户重填
                try:
                    os.remove(_mt_sms_path)
                except Exception:
                    pass
                mark('sms_req_%s' % slot, 'RETRY')
                mark('state_%s' % slot, 'sms_required')
                log.warning('meituan login attempt %d failed, ask user to input again', _attempt + 1)

            mark('state_%s' % slot, 'timeout')
            print('PHONE_LOGIN_TIMEOUT')
            ctx.close()
            return 1

        # 截图二维码（抖音有装饰 canvas 干扰，跳过元素截图直接裁剪；其他平台优先元素特写）
        # 2026-10-10：抖音/微博已有专属 tab 处理，其余平台尝试通用「扫码登录」切换
        # 2026-10-11：平台专属前置优先（点扫码 tab / 微信登录 / 同意弹窗 / 跟随新标签页）
        if platform in PLATFORM_PRE:
            page = pre_platform_click(page, platform)
        elif platform not in ('抖音', '微博', '梨视频'):
            click_scan_tab(page)
        # 补丁12：切 tab 的点击可能触发唤起 App，抓码前再清一次，别让弹窗挡住二维码
        _dismiss()
        # 抓二维码：元素定位 → 区域裁剪，两步都必须解码成功
        qr_path = os.path.join(QR_DIR, 'scan_%s.png' % slot)
        qr_ok = try_qr_shot(page, qr_path)
        if not qr_ok:
            qr_ok = crop_qr(page, qr_path, platform)
        if qr_ok:
            mark('qr_%s' % slot, '/merchant/ai-files/qr/scan_%s.png' % slot)
            mark('qrv_%s' % slot, 'ok')
            mark('state_%s' % slot, 'waiting_scan')
            print('QR_READY', qr_path)
        else:
            # 没找到二维码：如实标记（前端提示可用远程桌面手动登录），并删掉可能写下的无效图
            try:
                if os.path.exists(qr_path):
                    os.remove(qr_path)
            except Exception:
                pass
            mark('qrv_%s' % slot, 'no')
            mark('state_%s' % slot, 'no_qr')
            print('NO_QR_FOUND')

        # 抖音身份验证交互：检测到"身份验证"弹窗 → 点"接收短信验证码" →
        # 轮询读取外部验证码文件（前端/用户后台写入）→ 填入 → 点确认
        # 2026-10-10：验证码文件必须按 slot 命名。原来按平台名命名，
        # 同一平台绑第二个账号时，A 账号填的码会被 B 账号的脚本读走（多账户串码）。
        sms_file = os.path.join(MARK_DIR, 'sms_code_%s.txt' % slot)
        sms_req_mark = 'sms_req_%s' % slot
        sms_retry_mark = 'sms_retry_%s' % slot
        for _old in (sms_req_mark, sms_retry_mark, 'vgate_%s' % slot):
            try:
                os.remove(os.path.join(MARK_DIR, _old))
            except Exception:
                pass
        sms_sent = False
        code_filled = False
        sms_filled_at = 0.0
        if os.path.exists(sms_file):
            os.remove(sms_file)

        def douyin_verify(page, sms_file, sms_sent, code_filled, sms_filled_at):
            """风控短信验证闭环。

            2026-10-10 重写（原来是个没人喂数据的死循环）：
            点「接收短信验证码」→ 写 sms_req_<slot> 告诉后端/前端该收码了 →
            读用户从后台填进来的验证码 → 填进页面 → 点确认 → 标记清空继续等登录。
            返回值增加 waiting_sms，供调用处延长超时（用户看手机、找短信要时间）。
            """
            import re  # scan_bind.py 顶部未导入 re，这里局部导入，避免动到模块头
            waiting_sms = False
            def _pick_phone(text):
                """从页面文本里挑手机号。2026-10-10 13:15：原来的 `1\\d{10}` 太宽，
                真实扫码时把抖音页面上的 '11000002002' 当成手机号显示在弹窗里，用户被误导。
                只认两种：掩码格式 188****8888，或合法号段 1[3-9]xxxxxxxxx；都没有就返回 None（前端显示通用提示）。"""
                import re as _re
                m = _re.search(r'1[3-9]\d{2}\*{3,6}\d{3,4}', text or '')
                if m:
                    return m.group(0)
                m = _re.search(r'(?<![0-9])1[3-9]\d{9}(?![0-9])', text or '')
                if m:
                    return m.group(0)
                return None

            # 探测页面上是否已经有「可见的验证码输入框」：有就说明短信已发/可直接填，
            # 不需要再点任何发送按钮（2026-10-10 用户明确：直接填写验证码即可）
            _CODE_INPUT_JS = (
                "() => {"
                " const ins=[...document.querySelectorAll('input')].filter(i=>i.offsetParent!==null);"
                " return ins.some(i => ((i.getAttribute('placeholder')||'').indexOf('验证码') >= 0"
                "                     || (i.getAttribute('name')||'').indexOf('code') >= 0"
                "                     || i.maxLength === 6));"
                " }")
            try:
                b = page.evaluate("document.body ? document.body.innerText.slice(0, 2500) : ''")
            except Exception:
                b = ''
            # 阶段0：用户在后台点了「重新发送验证码」
            # 2026-10-10 13:15：resend 必须**强制走点击分支**。否则 reset 后
            # skip send 探测又会看到页面上的输入框、直接标记 sms_required，
            # 结果一条短信都没真发出去（真实日志已证实：reset 后紧跟 skip send）。
            force_send = False
            if sms_sent and os.path.exists(os.path.join(MARK_DIR, sms_retry_mark)):
                try:
                    os.remove(os.path.join(MARK_DIR, sms_retry_mark))
                    sms_sent = False
                    force_send = True
                    log.info('sms resend requested, reset + force_send')
                except Exception:
                    pass
            # 阶段1：点「接收短信验证码」（文案/图标在不同版本抖音上不唯一，逐个试）
            _need = ('身份验证' in b or '安全验证' in b or '请完成验证' in b or '验证身份' in b)
            # 2026-10-10 12:05：抖音风控时短信通常已经发到手机、页面直接摆着输入框，
            # 再点「接收短信验证码」是多余动作（可能重复发码 / 把页面点歪）。
            # 只有确认页面上没有输入框时才退回到点按钮。
            if not sms_sent and _need and not force_send:
                # 2026-10-10 13:21 推翻补丁 7：有输入框 != 短信已发。
                # 用户实测「验证码短信没有发出去」——抖音必须点了发送按钮才发短信。
                # 只有页面**明确写了已发送**才跳过点击；其余一律走点击分支。
                import re as _re2
                _already = bool(_re2.search(r'(已发送|已发至|已发往|短信已发|已下发|验证码已发送)', b or ''))
                if _already:
                    try:
                        b2a = page.evaluate("document.body ? document.body.innerText.slice(0, 2500) : ''")
                    except Exception:
                        b2a = b
                    _m = _pick_phone(b2a)
                    mark(sms_req_mark, _m or '')
                    mark('state_%s' % slot, 'sms_required')
                    sms_sent = True
                    log.info('SMS_REQUIRED(skip send, page says already sent) slot=%s phone=%s',
                             slot, _m or '-')
            # 2026-10-10 13:50 补丁11：原条件 ('验证码' in b or '短信' in b) 太宽——
            # 抖音**登录页**本身就含「验证码登录 / 获取验证码」，用户还没扫码也会命中，
            # 于是脚本去点登录页上的「获取验证码」，把页面搞乱（用户实测：扫码授权后卡住、收不到短信）。
            # 改为必须命中风控专有文案才进入。
            _risk_txt = ('接收短信验证码' in (b or '')) or ('短信验证码' in (b or '')) or ('安全验证' in (b or ''))
            # 补丁18：扫码后抖音要先「在手机上进行确认」（手机上点一下即登录）。
            # 旧逻辑扫码 4 秒就抢跑点「接收短信验证码」，把扫码登录硬掰成短信登录，
            # 用户观感是「我明明扫了，怎么又让我收短信，然后就卡住了」。
            # 这里给手机确认留 20 秒：期间只要手机点了确认，轮询那边的 is_logged_in
            # 就会命中并直接 SCAN_OK，根本不用发短信。
            if _need and (_risk_txt or force_send) and not sms_sent:
                _vt = os.path.join(MARK_DIR, 'vgate_%s' % slot)
                _now = time.time()
                _t0 = 0.0
                try:
                    _t0 = float(open(_vt, encoding='utf-8').read().strip() or '0')
                except Exception:
                    _t0 = 0.0
                if not _t0 and not force_send:
                    try:
                        with open(_vt, 'w', encoding='utf-8') as _f:
                            _f.write(str(_now))
                    except Exception:
                        pass
                    log.info('verify dialog: wait 20s for phone-confirm before SMS slot=%s', slot)
                    return sms_sent, code_filled, sms_filled_at, True
                if _t0 and (_now - _t0) < 20 and not force_send:
                    return sms_sent, code_filled, sms_filled_at, True
                if force_send:
                    try:
                        os.remove(_vt)
                    except Exception:
                        pass
            if not sms_sent and _need and (_risk_txt or force_send):
                log.info('verify dialog judged: need=%s risk_txt=%s force=%s', _need, _risk_txt, force_send)
                # 2026-10-10 13:40 补丁10：不能无脑 text= 点第一个匹配——
                # 抖音风控弹窗里常混着「打开抖音App」这类 snssdk:// 外部协议链接，
                # 点到它就弹 Chromium 原生「要用 xdg-open 打开」对话框，页面卡死、短信没发出去。
                # 修法：点之前先看元素，跳过 <a> 且 href 不是 http(s)/#// 的。
                def _safe_click(_loc):
                    try:
                        _n = _loc.count()
                    except Exception:
                        return False
                    for _i in range(min(_n, 4)):
                        try:
                            _el = _loc.nth(_i)
                            _info = _el.evaluate(
                                "el => ({tag:(el.tagName||'').toUpperCase(), "
                                "href:(el.getAttribute && el.getAttribute('href'))||'', "
                                "txt:(el.innerText||'').slice(0,40)})")
                        except Exception:
                            continue
                        _href = (_info.get('href') or '').strip()
                        if _info.get('tag') == 'A' and _href and not (
                                _href.startswith('http://') or _href.startswith('https://')
                                or _href.startswith('#') or _href.startswith('/')):
                            log.warning('sms skip external-protocol link href=%s txt=%s',
                                        _href[:40], (_info.get('txt') or '').replace('\n', ' '))
                            continue
                        # 补丁11：text= 会匹配到未激活 tab / 隐藏区域里的元素，必须可见才点
                        try:
                            if not _el.is_visible():
                                log.warning('sms skip invisible element txt=%s',
                                            (_info.get('txt') or '').replace('\n', ' '))
                                continue
                        except Exception:
                            continue
                        try:
                            _el.click(timeout=5000)
                            return True
                        except Exception:
                            continue
                    return False

                for sel in ['text=接收短信验证码', 'text=接收验证码',
                            'text=获取短信验证码', 'text=发送验证码',
                            'button:has-text("短信验证码")']:
                    try:
                        if _safe_click(page.locator(sel)):
                            sms_sent = True
                            log.info('sms clicked send via %s', sel)
                            break
                    except Exception as e:
                        log.warning('sms click fail[%s]: %s', sel, str(e)[:60])
                # 主 frame 点不到时，抖音常把风控弹窗放进 iframe，遍历一次 frames
                if not sms_sent:
                    for fr in page.frames:
                        try:
                            if _safe_click(fr.locator('text=接收短信验证码')):
                                sms_sent = True
                                log.info('sms clicked send via frame')
                                break
                        except Exception:
                            continue
                if sms_sent:
                    time.sleep(2)
                    # 补丁12：原来这里无条件按 Escape，把刚打开的填码流程一起关掉了
                    # （10-10 上午"短信发不出去"的真凶之一）。改成只清真的原生 xdg-open 对话框。
                    _dismiss()
                    try:
                        b2 = page.evaluate("document.body ? document.body.innerText.slice(0, 2500) : ''")
                    except Exception:
                        b2 = b
                    _m = _pick_phone(b2)
                    _ph = _m if isinstance(_m, str) else (_m.group(0) if _m else '')
                    mark(sms_req_mark, _ph)
                    mark('state_%s' % slot, 'sms_required')
                    log.info('SMS_REQUIRED slot=%s phone=%s', slot, _ph or '-')
                    log.info('sms page text: %s', (b2 or '').replace('\n', ' | ')[:400])
                else:
                    log.warning('verify dialog detected but sms button not found')
                    # 兜底：照样弹填码框，不让用户干等到超时且连个入口都没有
                    try:
                        b3 = page.evaluate("document.body ? document.body.innerText.slice(0, 2500) : ''")
                    except Exception:
                        b3 = b
                    _m3 = _pick_phone(b3)
                    _ph3 = _m3 if isinstance(_m3, str) else (_m3.group(0) if _m3 else '')
                    mark(sms_req_mark, _ph3)
                    mark('state_%s' % slot, 'sms_required')
                    log.info('SMS_REQUIRED(fallback, no send button) slot=%s phone=%s', slot, _ph3 or '-')
                    log.info('sms page text: %s', (b3 or '').replace('\n', ' | ')[:400])
                    # 兜底：按钮找不到时不至于让用户干等到超时且没有任何填码入口，
                    # 照常标记 sms_required（万一短信其实已发出，用户还能填）。
                    _m = _pick_phone(b)
                    mark(sms_req_mark, _m or '')
                    mark('state_%s' % slot, 'sms_required')
                    sms_sent = True
                    log.info('SMS_REQUIRED(fallback, send button not found) slot=%s phone=%s',
                             slot, _m or '-')
            # 阶段2：读后台填进来的验证码，填进页面并点确认
            if sms_sent and not code_filled and os.path.exists(sms_file):
                try:
                    code = open(sms_file, encoding='utf-8').read().strip()
                    if code:
                        log.info('got sms code len=%d', len(code))
                        # 补丁17-1：填码必须校验落到哪个框。原来用 ins[0] 兜底，
                        # 一旦页面没有「请输入验证码」的 placeholder 就会填进手机号框，
                        # 而日志只打印 got sms code，看不出填错。
                        _tgt = page.evaluate("""(val) => {
                            const ins = [...document.querySelectorAll('input')]
                                        .filter(i => i.offsetParent !== null);
                            let t = ins.find(i => (i.getAttribute('placeholder')||'').includes('验证码'));
                            let how = 'placeholder';
                            if (!t) { t = ins[0]; how = 'fallback-input0'; }
                            if (!t) return {ok:false, how:'no-input', val:'', ph:''};
                            t.focus();
                            const s = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
                            s.call(t, val);
                            t.dispatchEvent(new Event('input', {bubbles: true}));
                            t.dispatchEvent(new Event('change', {bubbles: true}));
                            return {ok: (t.value === val), how: how,
                                    ph: (t.getAttribute('placeholder')||''), val: t.value};
                        }""", code)
                        log.info('sms code filled target=%s ok=%s val=%r ph=%s',
                                 (_tgt or {}).get('how'), (_tgt or {}).get('ok'),
                                 (_tgt or {}).get('val'), (_tgt or {}).get('ph'))
                        time.sleep(1)
                        _clicked = False
                        for sel in ['button:has-text("验证")', 'text="验证"', 'text=确认',
                                    'text=完成', 'text=提交', 'text=确定']:
                            try:
                                loc = page.locator(sel).first
                                if loc.count() > 0:
                                    loc.click(timeout=4000)
                                    log.info('sms confirm clicked via %s', sel)
                                    _clicked = True
                                    break
                            except Exception as e:
                                log.warning('sms confirm click fail[%s]: %s', sel, str(e)[:60])
                        if not _clicked:
                            # 补丁17-2：抖音登录弹窗的按钮多是 div/span，不是 <button>，
                            # `button:has-text("验证")` 匹配不到 —— 历史上 5 次填码全部
                            # 「静默未提交」（日志只有 sms code submitted，从无 clicked），
                            # 用户看到的就是「填了码却一直卡着」。这里不挑标签名，直接点。
                            try:
                                _hit = page.evaluate("""() => {
                                    const cs = [...document.querySelectorAll('button,div,span,a,li')]
                                      .filter(e => e.offsetParent !== null
                                                   && (e.innerText||'').trim() === '验证');
                                    if (!cs.length) return 'none';
                                    const el = cs[cs.length - 1];
                                    el.click();
                                    return (el.tagName||'')+'|'+(el.className||'').toString().slice(0,40);
                                }""")
                                log.info('sms confirm dom-click -> %s', _hit)
                                _clicked = (_hit != 'none')
                            except Exception as e:
                                log.warning('sms confirm dom-click err: %s', str(e)[:80])
                        if not _clicked:
                            # 没点成功就别当已完成，保留 sms_file 下一轮重试（3 秒后）
                            log.warning('sms confirm NOT clicked, will retry slot=%s', slot)
                            return sms_sent, False, sms_filled_at, False
                        # 点击后看页面反馈，验证码错了要让用户重填而不是干等
                        time.sleep(2)
                        try:
                            _fb = page.evaluate(
                                "document.body ? document.body.innerText.slice(0,800) : ''") or ''
                        except Exception:
                            _fb = ''
                        if ('验证码错误' in _fb or '验证码有误' in _fb or '验证码不正确' in _fb
                                or '验证码已过期' in _fb or '验证码无效' in _fb):
                            log.warning('sms code rejected by page slot=%s text=%s',
                                        slot, _fb.replace('\n', ' | ')[:200])
                        code_filled = True
                        sms_filled_at = time.time()
                        try:
                            os.remove(sms_file)
                        except Exception:
                            pass
                        try:
                            os.remove(os.path.join(MARK_DIR, sms_req_mark))
                        except Exception:
                            pass
                        mark('state_%s' % slot, 'waiting_scan')
                        log.info('sms code submitted')
                except Exception as e:
                    log.warning('code fill err: %s', str(e)[:100])
            # 阶段3：验证码错了/过期了 —— 页面还挂着验证弹窗就让用户再填一次
            if code_filled and sms_filled_at and time.time() - sms_filled_at > 25:
                try:
                    b3 = page.evaluate("document.body ? document.body.innerText.slice(0, 2500) : ''")
                except Exception:
                    b3 = ''
                # 补丁17-3：原来只认 '身份验证'/'安全验证'，而抖音实际的弹窗标题是
                # 「接收短信验证码」，条件永远命中不了 —— 验证码填错/没提交上去时
                # 既不报错也不让用户重填，就是「一直卡着」的观感来源。
                _still_input = False
                try:
                    _still_input = bool(page.evaluate(_CODE_INPUT_JS))
                except Exception:
                    pass
                if _still_input or (('身份验证' in b3 or '安全验证' in b3
                                     or '接收短信验证码' in b3) and '验证码' in b3):
                    code_filled = False
                    sms_filled_at = 0.0
                    mark(sms_req_mark, 'RETRY')
                    mark('state_%s' % slot, 'sms_required')
                    log.info('sms verify still pending, ask user to input again')
            if sms_sent and not code_filled:
                waiting_sms = True
            return sms_sent, code_filled, sms_filled_at, waiting_sms


        # 轮询检测登录（最长 10 分钟，含短信验证等待）
        deadline = time.time() + 600
        last_qr_refresh = 0
        while time.time() < deadline:
            time.sleep(3)
            sms_sent, code_filled, sms_filled_at, _wait = douyin_verify(
                page, sms_file, sms_sent, code_filled, sms_filled_at)
            # 等用户输入验证码的时间不算超时：用户要掏手机、看短信、回后台填，
            # 不加这段会卡在 600s 上限上，码还没填就被判超时退出。
            if _wait and deadline - time.time() < 300:
                deadline = time.time() + 600
                log.info('sms waiting: deadline extended +600s')
            try:
                if is_logged_in(page):
                    try:
                        ctx.storage_state(path=os.path.join(PROFILE_ROOT, slot + '.json'))
                    except Exception:
                        pass
                    mark('qrv_%s' % slot, 'no')
                    mark('state_%s' % slot, 'done')
                    _old_qr = os.path.join(QR_DIR, 'scan_%s.png' % slot)
                    if os.path.exists(_old_qr):
                        os.remove(_old_qr)
                    mark('scanned_%s' % slot, '1')
                    notify_java(platform, account_key)
                    print('SCAN_OK')
                    ctx.close()
                    return 0
            except Exception as e:
                log.warning('poll err %s', str(e)[:80])
            # 每 10 秒刷新二维码截图（二维码会过期，截图需反映最新状态）
            if time.time() - last_qr_refresh > 10:
                last_qr_refresh = time.time()
                try:
                    _dismiss()   # 补丁12：轮询期间页面仍可能自动唤起 App
                    refresh_expired_qr(page)
                    time.sleep(2)
                    _ok = try_qr_shot(page, qr_path) or crop_qr(page, qr_path, platform)
                    if _ok:
                        mark('qrv_%s' % slot, 'ok')
                        if read_mark('state_%s' % slot) == 'no_qr':
                            mark('state_%s' % slot, 'waiting_scan')
                    else:
                        mark('qrv_%s' % slot, 'no')
                except Exception:
                    pass

        mark('state_%s' % slot, 'timeout')
        print('SCAN_TIMEOUT')
        ctx.close()
        return 1


def _slot_from_argv():
    """从命令行参数反推 slot（异常兜底时用，保证能写到正确的标记文件）"""
    _p = sys.argv[1] if len(sys.argv) > 1 else ''
    _k = sys.argv[2] if len(sys.argv) > 2 and sys.argv[2] else 'default'
    return _p, _k, (_p if _k == 'default' else '%s__%s' % (_p, _k))


if __name__ == '__main__':
    # 2026-10-10：脚本异常退出必须留下可判读的标记。
    # 最典型的场景是「同一账号的登录环境被另一个扫码进程占用」，Chromium 抛
    # "Opening in existing browser session" —— 以前什么都不写，后端只能回 idle，
    # 前端连「失败」两个字都没有，用户就一直干等（本次用户反馈「没有提示成功」的成因之一）。
    try:
        sys.exit(main())
    except SystemExit:
        raise
    except Exception as _exc:
        import traceback
        _msg = str(_exc)[:200]
        if 'existing browser session' in _msg or 'already in use' in _msg:
            _msg = ('该账号的登录环境正被另一个扫码进程占用'
                    '（同一账号不能同时开两个登录页），请先关闭上一个再重试')
        elif 'Executable doesn\'t exist' in _msg or 'executable_path' in _msg:
            _msg = '服务端浏览器不可用，请联系管理员'
        _p, _k, _s = _slot_from_argv()
        try:
            mark('err_%s' % _s, _msg)
            mark('state_%s' % _s, 'error')
            mark('qrv_%s' % _s, 'no')
        except Exception:
            pass
        traceback.print_exc()
        print('FATAL', _msg)
        sys.exit(2)

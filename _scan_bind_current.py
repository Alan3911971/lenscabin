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

logging.basicConfig(level=logging.INFO, format='%(asctime)s %(message)s')
log = logging.getLogger('scan_bind')

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
PROFILE_ROOT = os.path.join(BASE_DIR, 'profiles')
QR_DIR = '/opt/lenscabin/uploads/ai/qr'
MARK_DIR = '/tmp/scan_bind'

# 平台 -> 登录/创作者页（未登录会显示二维码/登录框）
PLATFORM_PAGES = {
    '抖音': 'https://creator.douyin.com/creator-micro/content/upload',
    '快手': 'https://cp.kuaishou.com/profile',
    '小红书': 'https://creator.xiaohongshu.com/new/home',
    '哔哩哔哩': 'https://member.bilibili.com/platform/home',
    '头条号': 'https://mp.toutiao.com/profile_v4/',
    '视频号': 'https://channels.weixin.qq.com/',
    '微博': 'https://weibo.com/login.php',
    '知乎': 'https://www.zhihu.com/signin',
    '百家号': 'https://baijiahao.baidu.com/',
    '西瓜视频': 'https://studio.ixigua.com/',
    '微信公众号': 'https://mp.weixin.qq.com/',
    '火山引擎': 'https://www.volcengine.com/',
    '企鹅号': 'https://om.qq.com/',
    '大鱼号': 'https://mp.dayu.com/',
    '网易号': 'https://mp.163.com/',
    '搜狐号': 'https://mp.sohu.com/',
    '简书': 'https://www.jianshu.com/',
    '豆瓣': 'https://www.douban.com/',
    '大众点评': 'https://www.dianping.com/',
    '美团': 'https://www.meituan.com/',
    '淘宝直播': 'https://live.taobao.com/',
    '京东直播': 'https://live.jd.com/',
    '得物': 'https://www.dewu.com/',
    '闲鱼': 'https://www.goofish.com/',
    '虎牙直播': 'https://www.huya.com/',
    '斗鱼直播': 'https://www.douyu.com/',
    '企鹅直播': 'https://live.qq.com/',
    'YY直播': 'https://www.yy.com/',
    '花椒直播': 'https://www.huajiao.com/',
    '陌陌': 'https://www.immomo.com/',
    '探探': 'https://www.tantanapp.com/',
    'Soul': 'https://www.soulapp.cn/',
    '贴吧': 'https://tieba.baidu.com/',
    '豆瓣小组': 'https://www.douban.com/group/',
    '天涯社区': 'https://www.tianya.cn/',
    '知乎专栏': 'https://zhuanlan.zhihu.com/',
    'CSDN': 'https://www.csdn.net/',
    '掘金': 'https://juejin.cn/',
    'SegmentFault': 'https://segmentfault.com/',
    'InfoQ': 'https://www.infoq.cn/',
    '开源中国': 'https://www.oschina.net/',
    '稀土掘金': 'https://juejin.cn/',
    '微博故事': 'https://weibo.com/stories/',
    '绿洲': 'https://oasis.weibo.cn/',
    '微头条': 'https://www.toutiao.com/',
    '抖音火山版': 'https://www.huoshan.com/',
    '多闪': 'https://www.duoshanapp.com/',
    '飞书': 'https://www.feishu.cn/',
    '企业微信': 'https://work.weixin.qq.com/',
    '钉钉': 'https://www.dingtalk.com/',
    '小红书商家': 'https://www.xiaohongshu.com/',
    '快手商家': 'https://www.kuaishou.com/',
    '抖音商家': 'https://www.douyin.com/',
    '视频号商家': 'https://channels.weixin.qq.com/',
    'B站商家': 'https://www.bilibili.com/',
    '拼多多': 'https://www.pinduoduo.com/',
    '唯品会': 'https://passport.vip.com/login',
    '喜马拉雅': 'https://passport.ximalaya.com/login',
}

# 平台二维码区域裁剪（x1,y1,x2,y2 千分比；元素定位失败时按区域裁出二维码特写）
PLATFORM_CROP = {
    '视频号': (0.60, 0.35, 0.94, 0.72),
    '抖音': (0.77, 0.45, 0.99, 0.88),
    '快手': (0.38, 0.28, 0.66, 0.60),
    '小红书': (0.38, 0.32, 0.66, 0.64),
    '哔哩哔哩': (0.38, 0.30, 0.66, 0.62),
    '头条号': (0.38, 0.32, 0.66, 0.64),
    '微博': (0.42, 0.30, 0.62, 0.60),
    '知乎': (0.38, 0.28, 0.62, 0.62),
    '百家号': (0.40, 0.28, 0.60, 0.62),
    '西瓜视频': (0.40, 0.28, 0.60, 0.62),
    '微信公众号': (0.42, 0.30, 0.58, 0.60),
    '火山引擎': (0.40, 0.28, 0.60, 0.62),
    '企鹅号': (0.40, 0.28, 0.60, 0.62),
    '大鱼号': (0.40, 0.28, 0.60, 0.62),
    '网易号': (0.40, 0.28, 0.60, 0.62),
    '搜狐号': (0.40, 0.28, 0.60, 0.62),
    '简书': (0.40, 0.28, 0.60, 0.62),
    '豆瓣': (0.40, 0.28, 0.60, 0.62),
    '大众点评': (0.40, 0.28, 0.60, 0.62),
    '美团': (0.40, 0.28, 0.60, 0.62),
    '淘宝直播': (0.40, 0.28, 0.60, 0.62),
    '京东直播': (0.40, 0.28, 0.60, 0.62),
    '得物': (0.40, 0.28, 0.60, 0.62),
    '闲鱼': (0.40, 0.28, 0.60, 0.62),
    '虎牙直播': (0.40, 0.28, 0.60, 0.62),
    '斗鱼直播': (0.40, 0.28, 0.60, 0.62),
    '企鹅直播': (0.40, 0.28, 0.60, 0.62),
    'YY直播': (0.40, 0.28, 0.60, 0.62),
    '花椒直播': (0.40, 0.28, 0.60, 0.62),
    '陌陌': (0.40, 0.28, 0.60, 0.62),
    '探探': (0.40, 0.28, 0.60, 0.62),
    'Soul': (0.40, 0.28, 0.60, 0.62),
    '贴吧': (0.40, 0.28, 0.60, 0.62),
    '豆瓣小组': (0.40, 0.28, 0.60, 0.62),
    '天涯社区': (0.40, 0.28, 0.60, 0.62),
    '知乎专栏': (0.40, 0.28, 0.60, 0.62),
    'CSDN': (0.40, 0.28, 0.60, 0.62),
    '掘金': (0.40, 0.28, 0.60, 0.62),
    'SegmentFault': (0.40, 0.28, 0.60, 0.62),
    'InfoQ': (0.40, 0.28, 0.60, 0.62),
    '开源中国': (0.40, 0.28, 0.60, 0.62),
    '稀土掘金': (0.40, 0.28, 0.60, 0.62),
    '微博故事': (0.40, 0.28, 0.60, 0.62),
    '绿洲': (0.40, 0.28, 0.60, 0.62),
    '微头条': (0.40, 0.28, 0.60, 0.62),
    '抖音火山版': (0.40, 0.28, 0.60, 0.62),
    '多闪': (0.40, 0.28, 0.60, 0.62),
    '飞书': (0.40, 0.28, 0.60, 0.62),
    '企业微信': (0.40, 0.28, 0.60, 0.62),
    '钉钉': (0.40, 0.28, 0.60, 0.62),
    '小红书商家': (0.40, 0.28, 0.60, 0.62),
    '快手商家': (0.40, 0.28, 0.60, 0.62),
    '抖音商家': (0.40, 0.28, 0.60, 0.62),
    '视频号商家': (0.40, 0.28, 0.60, 0.62),
    'B站商家': (0.40, 0.28, 0.60, 0.62),
    '拼多多': (0.40, 0.28, 0.60, 0.62),
    '唯品会': (0.40, 0.28, 0.60, 0.62),
    '喜马拉雅': (0.40, 0.28, 0.60, 0.62),
}
LOGIN_MARKERS = ['login', 'passport', 'sso', 'signin', 'account/login', 'cas/login', 'verify']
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


def notify_java(platform):
    """调商家后台 API 保存绑定（Java 侧将绑定写入 lc_platform_account）"""
    try:
        req = urllib.request.Request(
            'http://127.0.0.1:8090/merchant/api/platform-accounts/bind-scan',
            data=json.dumps({'platform': platform}).encode('utf-8'),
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
    body = ''
    try:
        body = page.evaluate('document.body ? document.body.innerText.slice(0,3000) : ""') or ''
    except Exception:
        body = ''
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
    # ---- 以下为正向证据：看不到就认为未登录 ----
    for t in LOGIN_EVIDENCE_TEXTS:
        if t in body:
            return True
    for m in LOGGED_URL_MARKERS:
        if m in url:
            return True
    return False


def try_qr_shot(page, path):
    """尽量截图二维码元素特写；失败返回 False 由调用方整页截图"""
    selectors = [
        'canvas',
        'img[src*="qr" i]', 'img[src*="QR" i]',
        'img[class*="qr" i]', 'div[class*="qrcode" i] img', 'div[class*="QrCode" i] img',
        'img[class*="code" i]', 'div[class*="scan" i] img',
    ]
    for sel in selectors:
        try:
            loc = page.locator(sel).first
            if loc.count() > 0 and loc.is_visible():
                box = loc.bounding_box()
                if box and box['width'] > 80 and box['height'] > 80:
                    loc.screenshot(path=path)
                    return True
        except Exception:
            continue
    return False


def crop_qr(page, path, platform):
    """整页截图后按平台区域裁剪二维码，并放大2倍提高可扫性"""
    region = PLATFORM_CROP.get(platform)
    if not region:
        return False
    try:
        tmp = path + '.full.png'
        page.screenshot(path=tmp)
        from PIL import Image
        im = Image.open(tmp)
        w, h = im.size
        x1, y1, x2, y2 = region
        box = (int(w * x1), int(h * y1), int(w * x2), int(h * y2))
        crop = im.crop(box)
        crop = crop.resize((crop.width * 4, crop.height * 4), Image.LANCZOS)
        crop.save(path)
        os.remove(tmp)
        log.info('crop_qr ok %s %s', platform, crop.size)
        return True
    except Exception as e:
        log.warning('crop_qr err %s', str(e)[:100])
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
    page_url = PLATFORM_PAGES.get(platform)
    if not page_url:
        mark('err_%s' % platform, 'unknown platform')
        print('ERR unknown platform')
        return 1

    os.makedirs(PROFILE_ROOT, exist_ok=True)
    os.makedirs(QR_DIR, exist_ok=True)
    mark('state_%s' % platform, 'starting')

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
        '火山引擎': 'huoshan_userdata',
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
        '虎牙直播': 'huya_userdata',
        '斗鱼直播': 'douyu_userdata',
        '企鹅直播': 'qie_live_userdata',
        'YY直播': 'yy_userdata',
        '花椒直播': 'huajiao_userdata',
        '陌陌': 'momo_userdata',
        '探探': 'tantan_userdata',
        'Soul': 'soul_userdata',
        '贴吧': 'tieba_userdata',
        '豆瓣小组': 'douban_group_userdata',
        '天涯社区': 'tianya_userdata',
        '知乎专栏': 'zhihu_zhuanlan_userdata',
        'CSDN': 'csdn_userdata',
        '掘金': 'juejin_userdata',
        'SegmentFault': 'segmentfault_userdata',
        'InfoQ': 'infoq_userdata',
        '开源中国': 'oschina_userdata',
        '稀土掘金': 'xitu_juejin_userdata',
        '微博故事': 'weibo_story_userdata',
        '绿洲': 'oasis_userdata',
        '微头条': 'weitoutiao_userdata',
        '抖音火山版': 'douyin_huoshan_userdata',
        '多闪': 'duoshan_userdata',
        '飞书': 'feishu_userdata',
        '企业微信': 'wework_userdata',
        '钉钉': 'dingtalk_userdata',
        '小红书商家': 'xhs_merchant_userdata',
        '快手商家': 'ks_merchant_userdata',
        '抖音商家': 'douyin_merchant_userdata',
        '视频号商家': 'shipinhao_merchant_userdata',
        'B站商家': 'bilibili_merchant_userdata',
        '拼多多': 'pdd_userdata',
        '唯品会': 'vip_userdata',
        '喜马拉雅': 'ximalaya_userdata',
    }
    userdata_dir = os.path.join(PROFILE_ROOT, userdata_dir_map.get(platform, 'default_userdata'))
    os.makedirs(userdata_dir, exist_ok=True)

    with sync_playwright() as p:
        ctx = p.chromium.launch_persistent_context(
            user_data_dir=userdata_dir,
            headless=False,
            executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
            args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
            user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
            viewport={'width': 1280, 'height': 900},
        )
        page = ctx.pages[0] if ctx.pages else ctx.new_page()
        page.goto(page_url, timeout=45000)
        time.sleep(15)
        # 抖音：先切到"扫码登录"tab（默认可能显示验证码登录，等页面完全加载再点）
        if platform == '抖音':
            try:
                page.locator('text=扫码登录').first.click(timeout=5000)
                time.sleep(3)
                log.info('douyin switched to scan tab')
            except Exception as e:
                log.warning('douyin scan tab click fail: %s', str(e)[:80])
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

        # 若已登录则直接成功
        if is_logged_in(page):
            try:
                ctx.storage_state(path=os.path.join(PROFILE_ROOT, platform + '.json'))
            except Exception:
                pass
            # 2026-10-10：已登录不会重新截图，必须清掉上一次的旧二维码，
            # 否则前端拿到的还是几天前的死码（曾显示过 09-19 的残留图）
            _old_qr = os.path.join(QR_DIR, 'scan_%s.png' % platform)
            if os.path.exists(_old_qr):
                os.remove(_old_qr)
            mark('state_%s' % platform, 'done')
            notify_java(platform)
            ctx.close()
            print('ALREADY_LOGGED')
            return 0

        # 截图二维码（抖音有装饰 canvas 干扰，跳过元素截图直接裁剪；其他平台优先元素特写）
        qr_path = os.path.join(QR_DIR, 'scan_%s.png' % platform)
        if platform != '抖音':
            if not try_qr_shot(page, qr_path):
                crop_qr(page, qr_path, platform)
        else:
            crop_qr(page, qr_path, platform)
        mark('qr_%s' % platform, '/merchant/ai-files/qr/scan_%s.png' % platform)
        mark('state_%s' % platform, 'waiting_scan')
        print('QR_READY', qr_path)

        # 抖音身份验证交互：检测到"身份验证"弹窗 → 点"接收短信验证码" →
        # 轮询读取外部验证码文件（前端/用户后台写入）→ 填入 → 点确认
        sms_file = os.path.join(MARK_DIR, 'sms_code_%s.txt' % platform)
        sms_sent = False
        code_filled = False
        if os.path.exists(sms_file):
            os.remove(sms_file)

        def douyin_verify(page, sms_file, sms_sent, code_filled):
            try:
                b = page.evaluate("document.body ? document.body.innerText.slice(0, 1500) : ''")
            except Exception:
                b = ''
            # 阶段1：点接收短信验证码
            if not sms_sent and '身份验证' in b and '短信验证码' in b:
                try:
                    page.locator('text=接收短信验证码').first.click(timeout=5000)
                    sms_sent = True
                    log.info('douyin sms sent')
                    time.sleep(2)
                except Exception as e:
                    log.warning('douyin sms click fail: %s', str(e)[:80])
            # 阶段2：读外部验证码文件填入
            if sms_sent and not code_filled and os.path.exists(sms_file):
                try:
                    code = open(sms_file, encoding='utf-8').read().strip()
                    if code:
                        log.info('douyin got code %s', code)
                        page.evaluate("""(val) => {
                            const ins = [...document.querySelectorAll('input')].filter(i => i.offsetParent !== null);
                            const t = ins.find(i => (i.getAttribute('placeholder')||'').includes('验证码')) || ins[0];
                            if (!t) return;
                            const s = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
                            s.call(t, val);
                            t.dispatchEvent(new Event('input', {bubbles: true}));
                            t.dispatchEvent(new Event('change', {bubbles: true}));
                        }""", code)
                        time.sleep(1)
                        for sel in ['text=确认', 'text=完成', 'button:has-text("验证")', 'text=提交']:
                            try:
                                loc = page.locator(sel).first
                                if loc.count() > 0:
                                    loc.click(timeout=4000)
                                    break
                            except Exception:
                                continue
                        code_filled = True
                        os.remove(sms_file)
                except Exception as e:
                    log.warning('douyin code fill err: %s', str(e)[:100])
            return sms_sent, code_filled

        # 轮询检测登录（最长 10 分钟，含短信验证等待）
        deadline = time.time() + 600
        last_qr_refresh = 0
        while time.time() < deadline:
            time.sleep(3)
            sms_sent, code_filled = douyin_verify(page, sms_file, sms_sent, code_filled)
            try:
                if is_logged_in(page):
                    try:
                        ctx.storage_state(path=os.path.join(PROFILE_ROOT, platform + '.json'))
                    except Exception:
                        pass
                    mark('state_%s' % platform, 'done')
                    _old_qr = os.path.join(QR_DIR, 'scan_%s.png' % platform)
                    if os.path.exists(_old_qr):
                        os.remove(_old_qr)
                    notify_java(platform)
                    print('SCAN_OK')
                    ctx.close()
                    return 0
            except Exception as e:
                log.warning('poll err %s', str(e)[:80])
            # 每 10 秒刷新二维码截图（二维码会过期，截图需反映最新状态）
            if time.time() - last_qr_refresh > 10:
                last_qr_refresh = time.time()
                try:
                    refresh_expired_qr(page)
                    time.sleep(2)
                    if not try_qr_shot(page, qr_path):
                        crop_qr(page, qr_path, platform)
                except Exception:
                    pass

        mark('state_%s' % platform, 'timeout')
        print('SCAN_TIMEOUT')
        ctx.close()
        return 1


if __name__ == '__main__':
    sys.exit(main())

# -*- coding: utf-8 -*-
"""
scan_bind.py 总改造补丁（2026-10-10）—— 取代 _patch_scan_bind3.py

两部分：
  A. 多账户：第 2 参数 accountKey，slot = 平台名 或 平台名__accountKey
     隔离 profile 目录 / storage_state / 状态标记 / 二维码文件名 / 回调体
     accountKey='default' 时 slot 与平台名完全一致 → 现有老账号登录态平滑沿用
  B. 二维码抓取校准：新增 opencv 解码校验（_decode_qr），
     try_qr_shot 定位二维码元素后**必须解码成功**才算数；
     crop_qr 区域裁剪同样要解码成功；
     都拿不到 → state=no_qr + qrv=no（前端如实提示），**绝不用整页截图冒充二维码**
     （实测：大众点评截到首页风景图 / 网易号截到密码登录页 / 得物截到插画，都曾被当成"已就绪"）

所有替换都带计数校验，任何一处对不上就整体中止、不写文件。
"""
import ast
import io
import sys

P = '/opt/lenscabin-ai-publisher/scan_bind.py'
s = io.open(P, encoding='utf-8').read()
orig = s


def rep(old, new, cnt, label):
    global s
    n = s.count(old)
    if n != cnt:
        print('FAIL[%s] 期望 %d 处，实际 %d 处 -> 中止，未做任何修改' % (label, cnt, n))
        sys.exit(1)
    s = s.replace(old, new)
    print('OK  [%s] x%d' % (label, n))


# ============ A. 多账户 ============

rep("""def notify_java(platform):
    \"\"\"调商家后台 API 保存绑定（Java 侧将绑定写入 lc_platform_account）\"\"\"
    try:
        req = urllib.request.Request(
            'http://127.0.0.1:8090/merchant/api/platform-accounts/bind-scan',
            data=json.dumps({'platform': platform}).encode('utf-8'),""",
    """def notify_java(platform, account_key='default'):
    \"\"\"调商家后台 API 保存绑定（Java 侧将绑定写入 lc_platform_account）
    account_key: 多账户标识（2026-10-10），同一平台不同账号互不覆盖\"\"\"
    try:
        req = urllib.request.Request(
            'http://127.0.0.1:8090/merchant/api/platform-accounts/bind-scan',
            data=json.dumps({'platform': platform, 'accountKey': account_key}).encode('utf-8'),""",
    1, 'notify_java 定义')

rep("""def main():
    platform = sys.argv[1] if len(sys.argv) > 1 else ''
    page_url = PLATFORM_PAGES.get(platform)""",
    """def main():
    platform = sys.argv[1] if len(sys.argv) > 1 else ''
    # 2026-10-10 多账户改造：第 2 个参数为账号标识 accountKey（默认 'default'）
    # slot 用于隔离：登录态目录 / storage_state / 状态标记 / 二维码文件
    # accountKey='default' 时 slot 与平台名完全相同，保证已有账号登录态平滑沿用
    account_key = sys.argv[2] if len(sys.argv) > 2 and sys.argv[2] else 'default'
    slot = platform if account_key == 'default' else '%s__%s' % (platform, account_key)
    page_url = PLATFORM_PAGES.get(platform)""",
    1, 'main 入口 accountKey/slot')

rep("mark('err_%s' % platform", "mark('err_%s' % slot", 1, 'err 标记')
rep("mark('state_%s' % platform", "mark('state_%s' % slot", 5, 'state 标记')
rep("        mark('qr_%s' % platform, '/merchant/ai-files/qr/scan_%s.png' % platform)",
    "        mark('qr_%s' % slot, '/merchant/ai-files/qr/scan_%s.png' % slot)", 1, 'qr 标记')
rep("'scan_%s.png' % platform", "'scan_%s.png' % slot", 3, '二维码文件名')
rep("os.path.join(PROFILE_ROOT, platform + '.json')",
    "os.path.join(PROFILE_ROOT, slot + '.json')", 2, 'storage_state 路径')
rep("    userdata_dir = os.path.join(PROFILE_ROOT, userdata_dir_map.get(platform, 'default_userdata'))",
    """    _ud = userdata_dir_map.get(platform, 'default_userdata')
    if account_key != 'default':
        _ud = '%s__%s' % (_ud, account_key)
    userdata_dir = os.path.join(PROFILE_ROOT, _ud)""",
    1, 'user-data-dir 隔离')
rep("notify_java(platform)", "notify_java(platform, account_key)", 2, 'notify_java 调用')

# ============ B. 二维码抓取：解码校验 ============

rep('''def try_qr_shot(page, path):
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
    return False''',
    '''QR_SELECTORS = [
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
        for src in (gray, img):
            for scale in (1, 2, 3):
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


def click_scan_tab(page):
    """部分平台登录页默认是验证码/密码登录，需要先切到「扫码登录」标签。
    只点文本很短的可点击元素，避免点到页脚/正文里的"扫码"字样。"""
    for txt in ['扫码登录', '二维码登录']:
        try:
            loc = page.get_by_text(txt, exact=True).first
            if loc.count() > 0 and loc.is_visible():
                loc.click(timeout=3000)
                time.sleep(2)
                log.info('clicked scan tab: %s', txt)
                return True
        except Exception:
            continue
    return False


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
    return False''',
    1, 'try_qr_shot + 解码校验 + 切tab')

rep('''def crop_qr(page, path, platform):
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
        return False''',
    '''def crop_qr(page, path, platform):
    """按平台预置区域裁剪兜底（部分平台二维码在 canvas 内部，元素截图拿不到）。
    2026-10-10 起必须通过 opencv 解码验证：解不出内容的裁剪结果一律不算成功，
    避免把首页大图/插画当成二维码交给用户（实测大众点评、得物、企业微信均中招）。"""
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
        crop = crop.resize((crop.width * 3, crop.height * 3), Image.LANCZOS)
        crop.save(path)
        os.remove(tmp)
        if _decode_qr(path):
            log.info('crop_qr decoded ok %s %s', platform, crop.size)
            return True
        log.info('crop_qr 裁剪区解不出二维码 %s（不视为成功）', platform)
        return False
    except Exception as e:
        log.warning('crop_qr err %s', str(e)[:100])
        return False''',
    1, 'crop_qr 解码校验')

# main 里的抓码段（A 阶段已把 platform 换成 slot）
rep('''        qr_path = os.path.join(QR_DIR, 'scan_%s.png' % slot)
        if platform != '抖音':
            if not try_qr_shot(page, qr_path):
                crop_qr(page, qr_path, platform)
        else:
            crop_qr(page, qr_path, platform)
        mark('qr_%s' % slot, '/merchant/ai-files/qr/scan_%s.png' % slot)
        mark('state_%s' % slot, 'waiting_scan')
        print('QR_READY', qr_path)''',
    '''        # 2026-10-10：抖音/微博已有专属 tab 处理，其余平台尝试通用「扫码登录」切换
        if platform not in ('抖音', '微博'):
            click_scan_tab(page)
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
            print('NO_QR_FOUND')''',
    1, 'main 抓码段')

# 已登录分支：无二维码，qrv 标 no（两处）
rep('''            _old_qr = os.path.join(QR_DIR, 'scan_%s.png' % slot)
            if os.path.exists(_old_qr):
                os.remove(_old_qr)
            mark('state_%s' % slot, 'done')''',
    '''            _old_qr = os.path.join(QR_DIR, 'scan_%s.png' % slot)
            if os.path.exists(_old_qr):
                os.remove(_old_qr)
            mark('qrv_%s' % slot, 'no')
            mark('state_%s' % slot, 'done')''',
    1, 'done 分支1 qrv')

rep('''                    mark('state_%s' % slot, 'done')
                    _old_qr = os.path.join(QR_DIR, 'scan_%s.png' % slot)''',
    '''                    mark('qrv_%s' % slot, 'no')
                    mark('state_%s' % slot, 'done')
                    _old_qr = os.path.join(QR_DIR, 'scan_%s.png' % slot)''',
    1, 'done 分支2 qrv')

# 轮询中的二维码刷新：同样要解码校验，并让 no_qr 状态在拿到真码后自动升级
rep('''                try:
                    refresh_expired_qr(page)
                    time.sleep(2)
                    if not try_qr_shot(page, qr_path):
                        crop_qr(page, qr_path, platform)
                except Exception:
                    pass''',
    '''                try:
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
                    pass''',
    1, '轮询刷新段')

if s == orig:
    print('WARN 内容未变化')
    sys.exit(2)

ast.parse(s)
io.open(P, 'w', encoding='utf-8').write(s)
print('SYNTAX_OK')
print('PATCH4_DONE 多账户 + 二维码解码校验 已应用')

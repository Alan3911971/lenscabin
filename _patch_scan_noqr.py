# -*- coding: utf-8 -*-
"""扫码出码修复补丁（2026-10-11，针对 24 平台体检暴露的 16 个 BAD）

根因（实测证据，不是猜）：
  A 解码器太弱 —— 头条号/淘宝直播/京东直播/闲鱼的登录码带中心 logo，元素截图只有
     130~210px，cv2 放大到 4 倍以上才能定位成功；原 _decode_qr 最多放大 3 倍 → 全判 NO_QR。
     （证据：/tmp/_try_decode.py 对 头条号_f0_0.png 在 raw+4x 解出 i.snssdk.com/passport/...）
  B 抓码区域失真 —— 淘宝/京东/闲鱼/头条号的 PLATFORM_CROP 还是占位默认值
     (0.40,0.28,0.60,0.62)，裁的是页面正中空白。已按截图实测重算并逐张验证解码通过。
  C 默认形态不是扫码 —— 大鱼号/哔哩哔哩/CSDN/SegmentFault/企鹅号/小红书 等需先点一下
     （扫码 tab / 微信登录 / 同意弹窗）才出码。
  D 入口 URL 失效 —— 微博/小红书 走的是内容页或旧入口。

本补丁只动服务端 /opt/lenscabin-ai-publisher/scan_bind.py，改前自动备份：
  1) _decode_qr 增强（放大 4/6/8x + OTSU，大图仍限 3x 防爆内存）
  2) PLATFORM_CROP 修正实测区域
  3) crop_qr 增加整页多尺度兜底扫描（新增 _scan_page_qr）
  4) 新增 PLATFORM_PRE + pre_platform_click（平台专属前置点击，支持文本/坐标/微信图标）
  5) click_scan_tab 放宽 exact 匹配
  6) PLATFORM_PAGES 修正失效入口

用法: python3 _patch_scan_noqr.py apply | dry
"""
import os
import shutil
import sys
import time

SRC = '/opt/lenscabin-ai-publisher/scan_bind.py'

# ---------------- 1) 解码增强 ----------------
OLD1 = """        for src in (gray, img):
            for scale in (1, 2, 3):
                try:
                    im = src if scale == 1 else cv2.resize(src, None, fx=scale, fy=scale,
                                                           interpolation=cv2.INTER_CUBIC)
                    data, _pts, _ = det.detectAndDecode(im)
                    if data:
                        return data
                except Exception:
                    continue
"""
NEW1 = """        # 2026-10-11：实测头条号/淘宝/京东/闲鱼的登录码带中心 logo，元素截图仅 130~210px，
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
"""

# ---------------- 2) CROP 修正 ----------------
CROP_FIX = {
    "'头条号': (0.38, 0.32, 0.66, 0.64),": "'头条号': (0.58, 0.35, 0.75, 0.58),",
    "'淘宝直播': (0.40, 0.28, 0.60, 0.62),": "'淘宝直播': (0.19, 0.32, 0.42, 0.62),",
    "'京东直播': (0.40, 0.28, 0.60, 0.62),": "'京东直播': (0.20, 0.45, 0.41, 0.70),",
    "'闲鱼': (0.40, 0.28, 0.60, 0.62),": "'闲鱼': (0.60, 0.43, 0.80, 0.69),",
    "'大鱼号': (0.40, 0.28, 0.60, 0.62),": "'大鱼号': (0.72, 0.19, 0.87, 0.37),",
    "'小红书': (0.38, 0.32, 0.66, 0.64),": "'小红书': (0.25, 0.36, 0.43, 0.61),",
    "'豆瓣': (0.40, 0.28, 0.60, 0.62),": "'豆瓣': (0.40, 0.38, 0.60, 0.63),",
}

# ---------------- 3) crop_qr 重写 + 整页兜底 ----------------
OLD3 = """    region = PLATFORM_CROP.get(platform)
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
        return False
"""
NEW3 = """    region = PLATFORM_CROP.get(platform)
    try:
        tmp = path + '.full.png'
        page.screenshot(path=tmp)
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
    \"\"\"整页多尺度分块扫描二维码（兜底）：解出第一个真码就把该区域裁出存到 out_path。
    只在元素定位失败时走这里，所以整页优先（登录页通常只有一个主码），避免误取页脚小码。\"\"\"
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
"""

# ---------------- 4) PLATFORM_PRE + 前置点击函数 ----------------
ANCHOR4 = "def click_scan_tab(page):"
PRE_BLOCK = '''# 2026-10-11：登录页默认形态不显示二维码时，先点一下才出码（实测逐平台确认）。
# 值按序执行：普通字符串=按可见文本点；'@wx'=点页面里的微信登录图标；
# '@sel:<css>'=点选择器；'@nx,ny'=按视口比例坐标点。
PLATFORM_PRE = {
    '大鱼号': ['扫码登录'],
    '哔哩哔哩': ['微信登录'],
    'CSDN': ['App登录'],
    'SegmentFault': ['微信登录'],
    '企鹅号': ['微信登录', '@text:同意'],
    '小红书': ['登录'],
    '搜狐号': ['登录/注册', '@wx'],
    '开源中国': ['@wx'],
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


def pre_platform_click(page, platform):
    """平台专属前置点击。返回（可能已切换的）page 对象。"""
    for item in PLATFORM_PRE.get(platform, []):
        try:
            if item == '@wx':
                hit = page.evaluate(_JS_WX)
                log.info('pre wx %s -> %s', platform, hit)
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


'''
OLD4 = "def click_scan_tab(page):\n    \"\"\"部分平台登录页默认是验证码/密码登录，需要先切到「扫码登录」标签。\n    只点文本很短的可点击元素，避免点到页脚/正文里的\"扫码\"字样。\"\"\"\n    for txt in ['扫码登录', '二维码登录']:\n        try:\n            loc = page.get_by_text(txt, exact=True).first"
NEW4 = PRE_BLOCK + "def click_scan_tab(page):\n    \"\"\"部分平台登录页默认是验证码/密码登录，需要先切到「扫码登录」标签。\n    只点文本很短的可点击元素，避免点到页脚/正文里的\"扫码\"字样。\n    2026-10-11：exact=True 改为 False —— 实测大鱼号元素文本含空格/图标字，精确匹配点不中。\"\"\"\n    for txt in ['扫码登录', '二维码登录']:\n        try:\n            loc = page.get_by_text(txt, exact=False).first"

# ---------------- 5) 主流程调用 ----------------
OLD5 = """        # 2026-10-10：抖音/微博已有专属 tab 处理，其余平台尝试通用「扫码登录」切换
        if platform not in ('抖音', '微博', '梨视频'):
            click_scan_tab(page)"""
NEW5 = """        # 2026-10-10：抖音/微博已有专属 tab 处理，其余平台尝试通用「扫码登录」切换
        # 2026-10-11：平台专属前置优先（点扫码 tab / 微信登录 / 同意弹窗 / 跟随新标签页）
        if platform in PLATFORM_PRE:
            page = pre_platform_click(page, platform)
        elif platform not in ('抖音', '微博', '梨视频'):
            click_scan_tab(page)"""

# ---------------- 6) 入口 URL 修正 ----------------
PAGES_FIX = {
    "'小红书': 'https://creator.xiaohongshu.com/new/home',":
        "'小红书': 'https://www.xiaohongshu.com/explore',",
    "'百家号': 'https://baijiahao.baidu.com/builder/theme/bjh/login',":
        "'百家号': 'https://passport.baidu.com/v2/?login',",
}


def apply_patch(dry=False):
    txt = open(SRC, encoding='utf-8').read()
    n = 0

    def rep(old, new, label, cnt=1):
        nonlocal txt, n
        c = txt.count(old)
        assert c == cnt, '[%s] 期望匹配 %d 处，实际 %d 处' % (label, cnt, c)
        txt = txt.replace(old, new)
        n += c
        print('  ok  %-22s x%d' % (label, c))

    rep(OLD1, NEW1, 'decode 增强')
    for o, v in CROP_FIX.items():
        rep(o, v, 'crop ' + v.split("'")[1])
    rep(OLD3, NEW3, 'crop_qr+兜底扫描')
    rep(OLD4, NEW4, 'PLATFORM_PRE+前置点击')
    rep(OLD5, NEW5, '主流程调用')
    for o, v in PAGES_FIX.items():
        rep(o, v, '入口 URL ' + v.split("'")[1])

    if dry:
        print('DRY RUN：共 %d 处替换，未写盘' % n)
        return
    bak = SRC + '.bak-noqr-' + time.strftime('%Y%m%d-%H%M%S')
    shutil.copy2(SRC, bak)
    open(SRC, 'w', encoding='utf-8').write(txt)
    print('已写入 %s（备份 %s），共 %d 处' % (SRC, bak, n))


if __name__ == '__main__':
    apply_patch(dry=(len(sys.argv) > 1 and sys.argv[1] == 'dry'))

# -*- coding: utf-8 -*-
"""梨视频第四轮：弹出微信登录浮层后，用 cv2 直接拿到二维码的精确像素框，
   换算成 scan_bind.py 需要的比例参数 (x1,y1,x2,y2)，并回测「裁剪+放大3倍」能否解码成功。

viewport 必须与 scan_bind.py 一致（1280×900），否则响应式布局不同、比例失效。"""
import sys
import time

from playwright.sync_api import sync_playwright

HOME = 'https://www.pearvideo.com/'
W, H = 1280, 900
FULL = '/tmp/_probe_pear4_full.png'


def main():
    with sync_playwright() as p:
        ctx = p.chromium.launch_persistent_context(
            user_data_dir='/opt/lenscabin-ai-publisher/profiles/_probe_pear_userdata',
            headless=False,
            executable_path='/root/.cache/ms-playwright/chromium-1223/chrome-linux64/chrome',
            args=['--no-sandbox', '--disable-dev-shm-usage', '--disable-gpu'],
            user_agent='Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36',
            viewport={'width': W, 'height': H},
        )
        page = ctx.pages[0] if ctx.pages else ctx.new_page()
        page.goto(HOME, timeout=45000)
        time.sleep(8)
        # 弹微信登录浮层（实测这条 JS 调用稳定生效）
        page.evaluate("if (typeof societylogin === 'function') societylogin('WEIXIN');")
        time.sleep(9)
        print('TITLE =', page.title())
        print('URL   =', page.url)
        # 浮层里的 iframe（微信授权页通常嵌在 iframe 里）
        frames = [(f.url or '')[:90] for f in page.frames]
        print('FRAMES =', frames)
        page.screenshot(path=FULL)
        print('SHOT', FULL)

        import cv2
        img = cv2.imread(FULL)
        print('IMG SIZE =', img.shape)
        det = cv2.QRCodeDetector()
        data, points, _ = det.detectAndDecode(img)
        print('DECODE =', (data[:90] if data else None))
        print('POINTS =', points)
        if points is None:
            print('!! 整页解不出二维码，需要换思路')
            ctx.close()
            return 1
        pts = points.reshape(-1, 2)
        xs = pts[:, 0]
        ys = pts[:, 1]
        # 留 6% 边距，防止边缘裁掉定位角
        mx = (xs.max() - xs.min()) * 0.06
        my = (ys.max() - ys.min()) * 0.06
        x1 = max(0.0, (xs.min() - mx) / W)
        y1 = max(0.0, (ys.min() - my) / H)
        x2 = min(1.0, (xs.max() + mx) / W)
        y2 = min(1.0, (ys.max() + my) / H)
        print('QR PIXEL BOX = x %.0f~%.0f  y %.0f~%.0f' % (xs.min(), xs.max(), ys.min(), ys.max()))
        print('REGION = (%.2f, %.2f, %.2f, %.2f)' % (x1, y1, x2, y2))

        # 回测：按 scan_bind.py 的 crop_qr 逻辑（裁剪 → 放大3倍 → 解码）
        from PIL import Image
        im = Image.open(FULL)
        w, h = im.size
        box = (int(w * x1), int(h * y1), int(w * x2), int(h * y2))
        crop = im.crop(box)
        crop = crop.resize((crop.width * 3, crop.height * 3), Image.LANCZOS)
        out = '/tmp/_probe_pear4_crop.png'
        crop.save(out)
        d2, _, _ = det.detectAndDecode(cv2.imread(out))
        print('CROP SIZE =', crop.size)
        print('CROP DECODE =', (d2[:90] if d2 else None))
        print('RESULT =', 'OK' if d2 else 'FAIL')
        ctx.close()
    return 0


if __name__ == '__main__':
    sys.exit(main())

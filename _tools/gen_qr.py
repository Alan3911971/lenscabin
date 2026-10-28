# -*- coding: utf-8 -*-
"""生成二维码（通用）。用法: python _tools/gen_qr.py <内容> <输出png>"""
import sys
import qrcode
from qrcode.image.styledpil import StyledPilImage
from qrcode.image.styles.moduledrawers.pil import RoundedModuleDrawer

def main():
    text = sys.argv[1] if len(sys.argv) > 1 else "https://saas.lenscabin.com/admin/store/mavis"
    out = sys.argv[2] if len(sys.argv) > 2 else "_tools/qr.png"
    qr = qrcode.QRCode(version=None, error_correction=qrcode.constants.ERROR_CORRECT_M,
                       box_size=12, border=3)
    qr.add_data(text)
    qr.make(fit=True)
    try:
        img = qr.make_image(image_factory=StyledPilImage,
                            module_drawer=RoundedModuleDrawer(),
                            fill_color=(24, 26, 32), back_color="white")
    except Exception:
        img = qr.make_image(fill_color=(24, 26, 32), back_color="white")
    img.save(out)
    print("QR saved:", out, "| content:", text)

if __name__ == "__main__":
    main()

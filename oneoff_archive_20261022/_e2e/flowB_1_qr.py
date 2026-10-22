# -*- coding: utf-8 -*-
"""生成充值二维码"""
import sys
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e\libs')
import pyqrcode
from pyqrcode import QRCode
import png
url = "weixin://wxpay/bizpayurl?pr=5QQN6TqLVdA8OcJO"
qr = pyqrcode.create(url)
qr.png(r'D:\workspace-java\lenscabin-platform\_e2e\recharge_qr.png', scale=10, module_color=(0,0,0), background=(255,255,255))
print("QR saved")

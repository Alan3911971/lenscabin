# -*- coding: utf-8 -*-
"""生成支付二维码PNG（libs在D盘）"""
import sys
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e\libs')
import pyqrcode

qr = pyqrcode.create("weixin://wxpay/bizpayurl?pr=5QQN6Hw3ODQIBMf2", error='L')
qr.png(r"D:\workspace-java\lenscabin-platform\_e2e\pay_qr.png", scale=8)
import os
print("saved:", os.path.getsize(r"D:\workspace-java\lenscabin-platform\_e2e\pay_qr.png"), "bytes")

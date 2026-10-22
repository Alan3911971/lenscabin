# -*- coding: utf-8 -*-
"""生成微信支付二维码PNG"""
try:
    import qrcode
    img = qrcode.make("weixin://wxpay/bizpayurl?pr=5QQN6Hw3ODQIBMf2")
    img.save(r"D:\workspace-java\lenscabin-platform\_e2e\pay_qr.png")
    print("qrcode OK, saved pay_qr.png")
except Exception as e:
    print("qrcode lib fail:", e)
    # 兜底：用纯文本文件记录code_url
    import io
    io.open(r"D:\workspace-java\lenscabin-platform\_e2e\code_url.txt", "w", encoding="utf-8").write(
        "weixin://wxpay/bizpayurl?pr=5QQN6Hw3ODQIBMf2")
    print("fallback: code_url.txt written")

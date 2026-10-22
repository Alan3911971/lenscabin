# -*- coding: utf-8 -*-
"""流程E: 小程序后端链路 - mini-login接口验证"""
import sys, io, json, time
sys.path.insert(0, r'D:\workspace-java\lenscabin-platform\_e2e')
import api_client
out = io.StringIO()

# 1. mini-login（无效code预期报微信错误而非404）
ts = str(int(time.time() * 1000))
r = api_client.call('POST', '/api/v1/wechat/mini-login', {"code": "test_invalid_code_xyz", "storeId": 1})
out.write("1. mini-login(无效code): " + json.dumps(r, ensure_ascii=False)[:400] + "\n")

# 2. mini-phone（无效code）
r = api_client.call('POST', '/api/v1/wechat/mini-phone', {"code": "test_invalid_phone_code", "storeId": 1, "openid": "test_openid"})
out.write("2. mini-phone(无效code): " + json.dumps(r, ensure_ascii=False)[:400] + "\n")

# 3. 微信钱包查询（不存在openid → exists=false）
r = api_client.call('GET', '/api/v1/wechat/wallet?openid=test_openid_nonexist&storeId=1')
out.write("3. wallet(不存在openid): " + json.dumps(r, ensure_ascii=False)[:300] + "\n")

with open(r'D:\workspace-java\lenscabin-platform\_e2e\flowE_out.txt', 'w', encoding='utf-8') as f:
    f.write(out.getvalue())
print("DONE")

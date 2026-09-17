# -*- coding: utf-8 -*-
import json, io

body = json.load(io.open('tryon_body_real.json', encoding='utf-8'))
photo = body['photoBase64']
payload = {
    'deviceSn': 'TC-MINIAPP',
    'photoBase64': photo,
    'frameId': 15,
    'frameName': '测试方形镜框'
}
json.dump(payload, io.open('tryon_test_payload.json', 'w', encoding='utf-8'), ensure_ascii=False)
print('payload saved, photo len =', len(photo))

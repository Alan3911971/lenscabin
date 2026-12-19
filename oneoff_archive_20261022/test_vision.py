# -*- coding: utf-8 -*-
import json, io, urllib.request

body = json.load(io.open('tryon_body_real.json', encoding='utf-8'))
photo = body['photoBase64'][:200000]
key = 'f9044644-95c6-40a1-b21a-121bba49421a'

cands = [
    'doubao-1-5-vision-pro-32k-250115',
    'doubao-1-5-vision-lite-250315',
    'doubao-seed-1-6-vision-250815',
    'doubao-1-5-vision-pro-250328',
]
for model in cands:
    payload = {
        'model': model,
        'messages': [{
            'role': 'user',
            'content': [
                {'type': 'image_url', 'image_url': {'url': 'data:image/jpeg;base64,' + photo}},
                {'type': 'text', 'text': '判断这张人脸的脸型，只回答一个英文词：ROUND/SQUARE/HEART/DIAMOND/OVAL'}
            ]
        }],
        'max_tokens': 100
    }
    req = urllib.request.Request('https://ark.cn-beijing.volces.com/api/v3/chat/completions',
                                 data=json.dumps(payload).encode(),
                                 headers={'Content-Type': 'application/json', 'Authorization': 'Bearer ' + key})
    try:
        resp = urllib.request.urlopen(req, timeout=60)
        r = json.loads(resp.read().decode())
        content = r.get('choices', [{}])[0].get('message', {}).get('content', '')
        print(model, '-> OK:', str(content)[:60])
    except urllib.error.HTTPError as e:
        print(model, '-> ERR', e.code, e.read().decode()[:110])
    except Exception as e:
        print(model, '-> EXC', str(e)[:90])

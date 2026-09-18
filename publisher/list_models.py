# -*- coding: utf-8 -*-
"""列出方舟账号可用模型"""
import json
import urllib.request

KEY = "ark-ec7a427b-0f33-44a9-ac13-610e114b6cfc-f97f6"
for path in ["/api/v3/models", "/api/v3/endpoints"]:
    url = "https://ark.cn-beijing.volces.com" + path
    req = urllib.request.Request(url, headers={'Authorization': 'Bearer ' + KEY})
    try:
        with urllib.request.urlopen(req, timeout=20) as resp:
            data = json.loads(resp.read().decode('utf-8'))
            print(path, '->', json.dumps(data, ensure_ascii=False)[:800])
    except Exception as e:
        err = ''
        if hasattr(e, 'read'):
            try:
                err = e.read().decode('utf-8', 'ignore')[:300]
            except Exception:
                pass
        print(path, '-> ERR', str(e)[:150], err)

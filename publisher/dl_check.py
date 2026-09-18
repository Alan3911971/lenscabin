# -*- coding: utf-8 -*-
"""下载测试视频并检查音轨"""
import json
import urllib.request

url = "https://ark-acg-cn-beijing.tos-cn-beijing.volces.com/doubao-seedance-2-0/02178970340374700000000000000000000ffffac183e71686bef.mp4?X-Tos-Algorithm=TOS4-HMAC-SHA256&X-Tos-Credential=AKLTYWJkZTExNjA1ZDUyNDc3YzhjNTM5OGIyNjBhNDcyOTQ%2F20260918%2Fcn-beijing%2Ftos%2Frequest&X-Tos-Date=20260918T035213Z&X-Tos-Expires=86400&X-Tos-Signature=5bf50cd0522d8f63f9606c82cdfacea695059e14dd23d44a6069ef42820abd1a&X-Tos-SignedHeaders=host"
req = urllib.request.Request(url)
with urllib.request.urlopen(req, timeout=120) as resp:
    data = resp.read()
with open('/tmp/seedance2_test.mp4', 'wb') as f:
    f.write(data)
print('downloaded', len(data))

# 检查音轨
mp4a = data.count(b'mp4a')
avc1 = data.count(b'avc1')
hvc1 = data.count(b'hvc1')
print('mp4a(audio):', mp4a, 'avc1(video):', avc1, 'hvc1:', hvc1)

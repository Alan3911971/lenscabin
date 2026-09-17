# -*- coding: utf-8 -*-
import hmac, hashlib, datetime, urllib.request, json

AK = 'AKLTZjc2ZjI1YmM5OTQ4NDNhNTk5YTI4ZDFkMjRmYzVjNzc'
SK = 'TmpjMU1UZ3dORE5rT0dZeU5EUXlNMkkwTUdGa1pUTTBNVGxrWlRZNVlqZw=='
service = 'ark'; region = 'cn-beijing'; host = 'ark.cn-beijing.volcengineapi.com'
now = datetime.datetime.now(datetime.timezone.utc)
xdate = now.strftime('%Y%m%dT%H%M%SZ'); date = now.strftime('%Y%m%d')

def call(action, body_obj, extra_query=''):
    query_str = 'Action=%s&Version=%s%s' % (action, '2024-01-01', extra_query)
    body = json.dumps(body_obj)
    bodyhash = hashlib.sha256(body.encode()).hexdigest()
    canon_headers = 'content-type:application/json\nhost:%s\nx-content-sha256:%s\nx-date:%s\n' % (host, bodyhash, xdate)
    signed = 'content-type;host;x-content-sha256;x-date'
    canon_req = 'POST\n/\n%s\n%s\n%s\n%s' % (query_str, canon_headers, signed, bodyhash)
    scope = '%s/%s/%s/request' % (date, region, service)
    string_to_sign = 'HMAC-SHA256\n%s\n%s\n%s' % (xdate, scope, hashlib.sha256(canon_req.encode()).hexdigest())
    def hm(k, m): return hmac.new(k, m.encode(), hashlib.sha256).digest()
    k = hm(SK.encode(), date); k = hm(k, region); k = hm(k, service); k = hm(k, 'request')
    sig = hmac.new(k, string_to_sign.encode(), hashlib.sha256).hexdigest()
    auth = 'HMAC-SHA256 Credential=%s/%s, SignedHeaders=%s, Signature=%s' % (AK, scope, signed, sig)
    req = urllib.request.Request('https://%s/?%s' % (host, query_str), data=body.encode(),
                                 headers={'Content-Type': 'application/json', 'Authorization': auth,
                                          'X-Date': xdate, 'X-Content-Sha256': bodyhash})
    try:
        resp = urllib.request.urlopen(req, timeout=30)
        return json.loads(resp.read().decode())
    except urllib.error.HTTPError as e:
        return {'__error__': e.code, 'body': e.read().decode()[:300]}

# 尝试 ListModels 和 ListEndpoints 找 seedream 的 endpoint ID
for action, body, q in [
    ('ListModels', {'PageSize': 100}, ''),
    ('ListEndpoints', {'PageSize': 100}, ''),
]:
    r = call(action, body, q)
    print('=====', action, '=====')
    if '__error__' in r:
        print('ERR', r['__error__'], r['body'])
        continue
    print(json.dumps(r, ensure_ascii=False)[:1500])

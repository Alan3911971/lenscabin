# -*- coding: utf-8 -*-
import hmac, hashlib, datetime, urllib.request, json

def query(AK, SK, label):
    service = 'ark'; region = 'cn-beijing'; host = 'ark.cn-beijing.volcengineapi.com'
    now = datetime.datetime.now(datetime.timezone.utc)
    xdate = now.strftime('%Y%m%dT%H%M%SZ'); date = now.strftime('%Y%m%d')
    query_str = 'Action=ListModelActivations&Version=2024-01-01'
    body = json.dumps({'WithFreeUsage': True, 'PageSize': 100})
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
    resp = urllib.request.urlopen(req, timeout=30)
    j = json.loads(resp.read().decode())
    print('=====', label, '=====')
    for it in j.get('Result', {}).get('Items', []):
        n = it.get('FoundationModelName', '')
        if 'seedream' in n or 'vision' in n:
            free = it.get('FreeResourcePackItems') or []
            tot = sum(int(f.get('Total') or 0) for f in free if f.get('Type') == 'FreeInference')
            con = sum(int(f.get('Consumed') or 0) for f in free if f.get('Type') == 'FreeInference')
            print('  %s: State=%s, 免费=%s, 已用=%s, 剩余=%s' % (n, it.get('State'), tot, con, tot - con))

query('AKLTZjc2ZjI1YmM5OTQ4NDNhNTk5YTI4ZDFkMjRmYzVjNzc',
      'TmpjMU1UZ3dORE5rT0dZeU5EUXlNMkkwTUdGa1pUTTBNVGxrWlRZNVlqZw==', '主账号13851918986')
query('AKLTMGFlYjlkM2YwY2Q5NGMyMWEwYWRmZmEwZWNhODhlNjQ',
      'TVRRNVltRmtOMkZrWXpZNE5HVmlNV0UxTUdRMU5ERmlabVUxWlRsaFptSQ==', '1338811348')

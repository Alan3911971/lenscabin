# -*- coding: utf-8 -*-
"""三端联动测试 - C端API驱动工具"""
import json, sys, urllib.request, urllib.error

BASE = "https://lenscabin.com"

def call(method, path, body=None, token=None, timeout=30):
    url = BASE + path
    data = json.dumps(body).encode('utf-8') if body is not None else None
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header('Content-Type', 'application/json')
    if token:
        req.add_header('Authorization', 'Bearer ' + token)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, json.loads(r.read().decode('utf-8'))
    except urllib.error.HTTPError as e:
        try:
            return e.code, json.loads(e.read().decode('utf-8'))
        except Exception:
            return e.code, {'error': 'HTTP ' + str(e.code)}
    except Exception as e:
        return 0, {'error': str(e)}

if __name__ == '__main__':
    # 登录
    st, d = call('POST', '/api/v1/auth/login', {'username': '13851918986', 'password': '123456'})
    print('login status:', st)
    print(json.dumps(d, ensure_ascii=False)[:600])
    token = d.get('token')
    if token:
        # 查用户信息
        st, me = call('GET', '/api/v1/auth/me', token=token)
        print('me:', json.dumps(me, ensure_ascii=False)[:400])
        # 查地址
        st, addr = call('GET', '/api/v1/addresses?userId=32', token=token)
        print('addresses:', json.dumps(addr, ensure_ascii=False)[:400])
        # 查订单
        st, od = call('GET', '/api/v1/orders/list?page=1&limit=3', token=token)
        print('orders:', json.dumps(od, ensure_ascii=False)[:500])
        # 查试戴记录
        st, tr = call('GET', '/api/v1/tryon/studio/records?customerId=32&page=0&size=5', token=token)
        print('tryon records:', json.dumps(tr, ensure_ascii=False)[:500])

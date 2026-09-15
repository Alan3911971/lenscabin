#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
测试火山引擎管控面API调用
使用官方SDK的签名实现
"""

import sys
import os

# 添加volcengine-python-sdk的安装路径
sys.path.insert(0, r"C:\Program Files\Python314\Lib\site-packages")

import json
import requests
import hashlib
import hmac
from datetime import datetime, timezone
from urllib.parse import quote

# 火山引擎账号配置
AK = "AKLTZjc2ZjI1YmM5OTQ4NDNhNTk5YTI4ZDFkMjRmYzVjNzc"
SK = "TmpjMU1UZ3dORE5rT0dZeU5EUXlNMkkwTUdGa1pUTTBNVGxrWlRZNVlqZw=="
REGION = "cn-beijing"
SERVICE = "ark"
HOST = "ark.cn-beijing.volcengineapi.com"

def hmac_sha256(key, msg):
    """HMAC-SHA256签名"""
    return hmac.new(key, msg.encode('utf-8'), hashlib.sha256).digest()

def get_signing_secret_key_v4(sk, date, region, service):
    """生成签名密钥（官方SDK实现）"""
    kdate = hmac_sha256(sk.encode('utf-8'), date)
    kregion = hmac_sha256(kdate, region)
    kservice = hmac_sha256(kregion, service)
    return hmac_sha256(kservice, 'request')

def canonical_query(query):
    """查询参数编码（官方SDK实现）"""
    res = []
    for key in query:
        value = str(query[key])
        res.append((quote(key, safe='-_.~'), quote(value, safe='-_.~')))
    sorted_key_vals = []
    for key, value in sorted(res):
        sorted_key_vals.append('%s=%s' % (key, value))
    return '&'.join(sorted_key_vals)

def main():
    # 请求参数
    method = "GET"
    path = "/"
    
    # 查询参数
    query = {
        "Action": "ListModelActivations",
        "Version": "2024-01-01",
        "WithFreeUsage": "true",
        "PageSize": "100"
    }
    
    body = ""
    
    # 生成时间戳
    format_date = datetime.now(timezone.utc).strftime("%Y%m%dT%H%M%SZ")
    date = format_date[:8]
    
    # 构建请求头
    headers = {
        "Content-Type": "application/json",
        "Host": HOST,
        "X-Date": format_date
    }
    
    # 计算body的SHA256哈希
    body_hash = hashlib.sha256(body.encode('utf-8')).hexdigest()
    headers["X-Content-Sha256"] = body_hash
    
    # 签名头的处理（官方SDK实现）
    signed_headers = dict()
    for key in headers:
        if key in ['Content-Type', 'Content-Md5', 'Host'] or key.startswith('X-'):
            signed_headers[key.lower()] = headers[key]
    
    # 处理Host头中的端口号
    if 'host' in signed_headers:
        v = signed_headers['host']
        if v.find(':') != -1:
            split = v.split(':')
            port = split[1]
            if str(port) == '80' or str(port) == '443':
                signed_headers['host'] = split[0]
    
    # 构建签名头字符串
    signed_str = ''
    for key in sorted(signed_headers.keys()):
        signed_str += key + ':' + signed_headers[key] + '\n'
    
    signed_headers_string = ';'.join(sorted(signed_headers.keys()))
    
    # 构建规范请求
    canonical_request = '\n'.join(
        [method, path, canonical_query(dict(query)), signed_str, signed_headers_string, body_hash])
    
    # 构建待签字符串
    credential_scope = '/'.join([date, REGION, SERVICE, 'request'])
    signing_str = '\n'.join(['HMAC-SHA256', format_date, credential_scope,
                             hashlib.sha256(canonical_request.encode('utf-8')).hexdigest()])
    
    # 计算签名密钥
    signing_key = get_signing_secret_key_v4(SK, date, REGION, SERVICE)
    
    # 计算签名
    signature = hmac.new(signing_key, signing_str.encode('utf-8'), hashlib.sha256).hexdigest()
    
    # 构建Authorization头
    credential = AK + '/' + credential_scope
    headers['Authorization'] = 'HMAC-SHA256' + ' Credential=' + credential + ', SignedHeaders=' + \
                               signed_headers_string + ', Signature=' + signature
    
    # 发送请求
    url = "https://" + HOST + "/?" + canonical_query(dict(query))
    
    print("请求URL：", url)
    print("请求头：", json.dumps(headers, indent=2))
    print("规范请求：", repr(canonical_request))
    print("待签字符串：", repr(signing_str))
    print("签名：", signature)
    print()
    
    try:
        response = requests.get(url, headers=headers, timeout=30)
        print("响应状态码：", response.status_code)
        print("响应内容：")
        print(json.dumps(response.json(), indent=2, ensure_ascii=False))
    except Exception as e:
        print("请求失败：", str(e))
        import traceback
        traceback.print_exc()

if __name__ == "__main__":
    main()

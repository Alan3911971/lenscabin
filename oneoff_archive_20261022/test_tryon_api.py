import urllib.request
import json

# API地址
url = 'https://lenscabin.com/api/v1/device/tryon'

# 请求参数
data = {
    'deviceSn': 'TC-MINIAPP',
    'userPhoto': 'test',
    'frameId': 1,
    'frameName': '测试眼镜'
}

# 发送请求
print('正在测试 /tryon 接口...')
print(f'请求URL: {url}')
print(f'请求参数: {json.dumps(data, ensure_ascii=False)}')

try:
    # 创建请求
    req = urllib.request.Request(
        url,
        data=json.dumps(data).encode('utf-8'),
        headers={'Content-Type': 'application/json'},
        method='POST'
    )
    
    # 发送请求
    with urllib.request.urlopen(req, timeout=30) as response:
        response_data = response.read().decode('utf-8')
        print(f'\n响应状态码: {response.status}')
        print(f'响应内容: {response_data}')
        
        # 解析响应
        result = json.loads(response_data)
        if result.get('success'):
            print('\n✅ 接口调用成功！设备自动创建功能正常！')
        else:
            print(f'\n❌ 接口调用失败: {result.get("message")}')
except Exception as e:
    print(f'\n❌ 请求异常: {e}')

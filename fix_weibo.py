# 读取脚本
with open('/opt/lenscabin-ai-publisher/scan_bind.py', 'r', encoding='utf-8') as f:
    content = f.read()

# 1. 在PLATFORM_PAGES里加微博
old = """    '视频号': 'https://channels.weixin.qq.com/',
}"""
new = """    '视频号': 'https://channels.weixin.qq.com/',
    '微博': 'https://weibo.com/login.php',
}"""
content = content.replace(old, new)

# 2. 在PLATFORM_CROP里加微博
old2 = """    '头条号': (0.38, 0.32, 0.66, 0.64),
}"""
new2 = """    '头条号': (0.38, 0.32, 0.66, 0.64),
    '微博': (0.42, 0.30, 0.62, 0.60),
}"""
content = content.replace(old2, new2)

# 3. 在userdata_dir_map里加微博
old3 = """        '视频号': 'channels_userdata',
    }"""
new3 = """        '视频号': 'channels_userdata',
        '微博': 'weibo_userdata',
    }"""
content = content.replace(old3, new3)

# 写回文件
with open('/opt/lenscabin-ai-publisher/scan_bind.py', 'w', encoding='utf-8') as f:
    f.write(content)

print("微博支持已添加到扫码脚本！")

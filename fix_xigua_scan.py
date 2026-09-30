# 读取脚本
with open('/opt/lenscabin-ai-publisher/scan_bind.py', 'r', encoding='utf-8') as f:
    content = f.read()

# 1. 在PLATFORM_PAGES里加西瓜视频
old = """    '百家号': 'https://baijiahao.baidu.com/',
}"""
new = """    '百家号': 'https://baijiahao.baidu.com/',
    '西瓜视频': 'https://studio.ixigua.com/',
}"""
content = content.replace(old, new)

# 2. 在PLATFORM_CROP里加西瓜视频
old2 = """    '百家号': (0.40, 0.28, 0.60, 0.62),
}"""
new2 = """    '百家号': (0.40, 0.28, 0.60, 0.62),
    '西瓜视频': (0.40, 0.28, 0.60, 0.62),
}"""
content = content.replace(old2, new2)

# 3. 在userdata_dir_map里加西瓜视频
old3 = """        '百家号': 'baijiahao_userdata',
    }"""
new3 = """        '百家号': 'baijiahao_userdata',
        '西瓜视频': 'xigua_userdata',
    }"""
content = content.replace(old3, new3)

# 写回文件
with open('/opt/lenscabin-ai-publisher/scan_bind.py', 'w', encoding='utf-8') as f:
    f.write(content)

print("西瓜视频支持已添加到扫码脚本！")

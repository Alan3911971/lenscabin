# 读取脚本
with open('/opt/lenscabin-ai-publisher/scan_bind.py', 'r', encoding='utf-8') as f:
    content = f.read()

# 1. 在PLATFORM_PAGES里加百家号
old = """    '知乎': 'https://www.zhihu.com/signin',
}"""
new = """    '知乎': 'https://www.zhihu.com/signin',
    '百家号': 'https://baijiahao.baidu.com/',
}"""
content = content.replace(old, new)

# 2. 在PLATFORM_CROP里加百家号
old2 = """    '知乎': (0.38, 0.28, 0.62, 0.62),
}"""
new2 = """    '知乎': (0.38, 0.28, 0.62, 0.62),
    '百家号': (0.40, 0.28, 0.60, 0.62),
}"""
content = content.replace(old2, new2)

# 3. 在userdata_dir_map里加百家号
old3 = """        '知乎': 'zhihu_userdata',
    }"""
new3 = """        '知乎': 'zhihu_userdata',
        '百家号': 'baijiahao_userdata',
    }"""
content = content.replace(old3, new3)

# 写回文件
with open('/opt/lenscabin-ai-publisher/scan_bind.py', 'w', encoding='utf-8') as f:
    f.write(content)

print("百家号支持已添加到扫码脚本！")

# 读取服务器上的脚本，先下载到本地修改
import urllib.request
# 先把脚本下载下来
url = 'http://127.0.0.1:8090' # 不对，我直接用SSH修改

# 我直接在本地写一个修改脚本，通过SSH执行
script = '''
import re

# 读取脚本
with open('/opt/lenscabin-ai-publisher/scan_bind.py', 'r', encoding='utf-8') as f:
    content = f.read()

# 1. 在PLATFORM_PAGES里加微博
old_pages = """    '视频号': 'https://channels.weixin.qq.com/',
}"""
new_pages = """    '视频号': 'https://channels.weixin.qq.com/',
    '微博': 'https://weibo.com/login.php',
}"""
content = content.replace(old_pages, new_pages)

# 2. 在PLATFORM_CROP里加微博
old_crop = """    '头条号': (0.38, 0.32, 0.66, 0.64),
}"""
new_crop = """    '头条号': (0.38, 0.32, 0.66, 0.64),
    '微博': (0.42, 0.30, 0.62, 0.60),
}"""
content = content.replace(old_crop, new_crop)

# 3. 在userdata_dir_map里加微博
old_userdata = """        '视频号': 'channels_userdata',
    }"""
new_userdata = """        '视频号': 'channels_userdata',
        '微博': 'weibo_userdata',
    }"""
content = content.replace(old_userdata, new_userdata)

# 写回文件
with open('/opt/lenscabin-ai-publisher/scan_bind.py', 'w', encoding='utf-8') as f:
    f.write(content)

print("微博已添加到扫码脚本！")
'''

# 把这个脚本写到服务器上执行
import subprocess
# 先把内容写到临时文件
with open('/tmp/fix_weibo.py', 'w', encoding='utf-8') as f:
    f.write(script)

print("修改脚本已准备好！")

# -*- coding: utf-8 -*-
"""
scan_bind.py 多账户改造补丁（2026-10-10）

目标：同一平台可绑定多个账号，各自的浏览器登录态 / storage_state / 状态标记 / 二维码文件互不干扰。

设计：
  脚本第 2 个参数 = accountKey（账号标识），默认 'default'
  slot = 平台名（accountKey=='default' 时） 或  平台名__accountKey
  - accountKey='default' 时 slot 与平台名完全一致 → 现有 23 条老账号的登录态目录/文件不受影响（平滑迁移）
  - 新增账号用 notes 生成的 key → 独立目录 profiles/抖音_userdata__城南/、profiles/抖音__城南.json
"""
import io
import sys

P = '/opt/lenscabin-ai-publisher/scan_bind.py'
s = io.open(P, encoding='utf-8').read()
orig = s


def rep(old, new, cnt, label):
    global s
    n = s.count(old)
    if n != cnt:
        print('FAIL[%s] 期望 %d 处，实际 %d 处 -> 中止，未做任何修改' % (label, cnt, n))
        sys.exit(1)
    s = s.replace(old, new)
    print('OK  [%s] x%d' % (label, n))


# 1) notify_java 增加 accountKey 参数
rep("""def notify_java(platform):
    \"\"\"调商家后台 API 保存绑定（Java 侧将绑定写入 lc_platform_account）\"\"\"
    try:
        req = urllib.request.Request(
            'http://127.0.0.1:8090/merchant/api/platform-accounts/bind-scan',
            data=json.dumps({'platform': platform}).encode('utf-8'),""",
    """def notify_java(platform, account_key='default'):
    \"\"\"调商家后台 API 保存绑定（Java 侧将绑定写入 lc_platform_account）
    account_key: 多账户标识（2026-10-10），同一平台不同账号互不覆盖\"\"\"
    try:
        req = urllib.request.Request(
            'http://127.0.0.1:8090/merchant/api/platform-accounts/bind-scan',
            data=json.dumps({'platform': platform, 'accountKey': account_key}).encode('utf-8'),""",
    1, 'notify_java 定义')

# 2) main 入口解析 accountKey，计算 slot
rep("""def main():
    platform = sys.argv[1] if len(sys.argv) > 1 else ''
    page_url = PLATFORM_PAGES.get(platform)""",
    """def main():
    platform = sys.argv[1] if len(sys.argv) > 1 else ''
    # 2026-10-10 多账户改造：第 2 个参数为账号标识 accountKey（默认 'default'）
    # slot 用于隔离：登录态目录 / storage_state / 状态标记 / 二维码文件
    # accountKey='default' 时 slot 与平台名完全相同，保证已有账号登录态平滑沿用
    account_key = sys.argv[2] if len(sys.argv) > 2 and sys.argv[2] else 'default'
    slot = platform if account_key == 'default' else '%s__%s' % (platform, account_key)
    page_url = PLATFORM_PAGES.get(platform)""",
    1, 'main 入口 accountKey/slot')

# 3) 状态标记全部改用 slot
rep("mark('err_%s' % platform", "mark('err_%s' % slot", 1, 'err 标记')
rep("mark('state_%s' % platform", "mark('state_%s' % slot", 5, 'state 标记')
rep("        mark('qr_%s' % platform, '/merchant/ai-files/qr/scan_%s.png' % platform)",
    "        mark('qr_%s' % slot, '/merchant/ai-files/qr/scan_%s.png' % slot)", 1, 'qr 标记')

# 4) 二维码文件路径改用 slot
rep("'scan_%s.png' % platform", "'scan_%s.png' % slot", 3, '二维码文件名')

# 5) storage_state 按账号隔离
rep("os.path.join(PROFILE_ROOT, platform + '.json')",
    "os.path.join(PROFILE_ROOT, slot + '.json')", 2, 'storage_state 路径')

# 6) 浏览器 user-data-dir 按账号隔离
rep("    userdata_dir = os.path.join(PROFILE_ROOT, userdata_dir_map.get(platform, 'default_userdata'))",
    """    _ud = userdata_dir_map.get(platform, 'default_userdata')
    if account_key != 'default':
        _ud = '%s__%s' % (_ud, account_key)
    userdata_dir = os.path.join(PROFILE_ROOT, _ud)""",
    1, 'user-data-dir 隔离')

# 7) 回调携带 accountKey
rep("notify_java(platform)", "notify_java(platform, account_key)", 2, 'notify_java 调用')

if s == orig:
    print('WARN 内容未变化')
    sys.exit(2)

io.open(P, 'w', encoding='utf-8').write(s)
import ast
ast.parse(s)
print('SYNTAX_OK')
print('PATCH3_DONE 多账户改造已应用（accountKey=%s 兼容默认 default）')

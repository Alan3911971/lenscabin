# -*- coding: utf-8 -*-
"""
发布器多账户补丁（2026-10-10）—— /opt/lenscabin-ai-publisher

目标：发布时按「任务里的账号标识」取对应登录态，而不是永远用平台主号。
  - 任务表的 account_id 列 = accountKey（'default' 或 aXXXX）
  - slot = 平台名（default）或 平台名__accountKey
  - profiles/<平台>_userdata__<key>/ 与 profiles/<平台>__<key>.json
  - 旧任务 account_id 为空 → 走 default，行为与改造前完全一致（兼容）

涉及文件：db.py / main.py / run_agent_task.py / agents/browser_utils.py
          / agents/douyin_account.py / agents/bilibili_account.py / agents/video_account.py
"""
import ast
import io
import os
import sys

ROOT = '/opt/lenscabin-ai-publisher'
ok_all = True


def patch(rel, pairs, label):
    """pairs: [(old, new, count), ...]"""
    global ok_all
    p = os.path.join(ROOT, rel)
    s = io.open(p, encoding='utf-8').read()
    orig = s
    for old, new, cnt in pairs:
        n = s.count(old)
        if n != cnt:
            print('FAIL[%s/%s] 期望 %d 处，实际 %d 处' % (label, rel, cnt, n))
            ok_all = False
            return
        s = s.replace(old, new)
    if s == orig:
        print('WARN[%s/%s] 无变化' % (label, rel))
        ok_all = False
        return
    ast.parse(s)
    io.open(p, 'w', encoding='utf-8').write(s)
    print('OK  [%s] %s' % (label, rel))


# ---------- 1. db.py：任务带上账号标识 ----------
COLS_OLD = "SELECT id, task_id, store_id, platform, video_url, title, description, status FROM lc_ai_publish_task"
COLS_NEW = "SELECT id, task_id, store_id, platform, account_id, account_name, video_url, title, description, status FROM lc_ai_publish_task"
patch('db.py', [
    (COLS_OLD + " WHERE status='PENDING' ORDER BY id LIMIT 5",
     COLS_NEW + " WHERE status='PENDING' ORDER BY id LIMIT 5", 1),
    (COLS_OLD + " WHERE id=%s",
     COLS_NEW + " WHERE id=%s", 1),
    (COLS_OLD + " WHERE status='CONFIRMED' ORDER BY id LIMIT 5",
     COLS_NEW + " WHERE status='CONFIRMED' ORDER BY id LIMIT 5", 1),
], 'db.py 任务字段')

# ---------- 2. main.py：心跳带账号 + 传给子进程的是任务本身 ----------
patch('main.py', [
    ("""def heartbeat(platform):
    \"\"\"平台登录态保鲜：运行时通知商家后台更新 last_active_at（7天内有效）\"\"\"
    try:
        import urllib.request
        req = urllib.request.Request(
            'http://127.0.0.1:8090/merchant/api/platform-accounts/heartbeat',
            data=json.dumps({'platform': platform}).encode('utf-8'),""",
     """def heartbeat(platform, account_key=None):
    \"\"\"平台登录态保鲜：运行时通知商家后台更新 last_active_at（7天内有效）
    多账户（2026-10-10）：带 accountKey，各账号登录态各自保鲜\"\"\"
    try:
        import urllib.request
        req = urllib.request.Request(
            'http://127.0.0.1:8090/merchant/api/platform-accounts/heartbeat',
            data=json.dumps({'platform': platform, 'accountKey': account_key or 'default'}).encode('utf-8'),""", 1),
    ("                    heartbeat(task['platform'])", "                    heartbeat(task['platform'], task.get('account_id'))", 2),
], 'main.py 心跳')

# ---------- 3. run_agent_task.py：心跳带账号 + 告诉 Agent 用哪个账号 ----------
patch('run_agent_task.py', [
    ("""def heartbeat(platform):
    \"\"\"平台登录态保鲜\"\"\"
    try:
        import urllib.request
        import json
        req = urllib.request.Request(
            'http://127.0.0.1:8090/merchant/api/platform-accounts/heartbeat',
            data=json.dumps({'platform': platform}).encode('utf-8'),""",
     """def heartbeat(platform, account_key=None):
    \"\"\"平台登录态保鲜（多账户：带 accountKey，各账号各自保鲜）\"\"\"
    try:
        import urllib.request
        import json
        req = urllib.request.Request(
            'http://127.0.0.1:8090/merchant/api/platform-accounts/heartbeat',
            data=json.dumps({'platform': platform, 'accountKey': account_key or 'default'}).encode('utf-8'),""", 1),
    ("    heartbeat(platform)\n", "    heartbeat(platform, task.get('account_id'))\n", 2),
    ("""    agent = agent_cls(task)
    try:
        agent.prepare()""",
     """    # 多账户：告诉 browser_utils 本次任务用哪个账号的登录态（空=主号）
    try:
        from agents.browser_utils import set_account_key
        set_account_key(task.get('account_id'))
    except Exception as e:
        log.warning('set_account_key 失败: %s', str(e)[:80])

    agent = agent_cls(task)
    try:
        agent.prepare()""", 1),
    ("""    agent = agent_cls(task)
    try:
        agent.publish()""",
     """    try:
        from agents.browser_utils import set_account_key
        set_account_key(task.get('account_id'))
    except Exception as e:
        log.warning('set_account_key 失败: %s', str(e)[:80])

    agent = agent_cls(task)
    try:
        agent.publish()""", 1),
], 'run_agent_task.py 账号传递')

# ---------- 4. browser_utils.py：登录态按账号隔离 ----------
patch('agents/browser_utils.py', [
    ("""def launch_browser(platform, headless=False):
    \"\"\"启动浏览器，用 user-data-dir 方式共享登录态\"\"\"
    userdata_dir = PLATFORM_USERDATA.get(platform, 'default_userdata')
    user_data_dir = os.path.join(BASE_DIR, 'profiles', userdata_dir)
    os.makedirs(user_data_dir, exist_ok=True)""",
     """# ===== 多账户（2026-10-10）=====
# 由 run_agent_task.py 在执行任务前设置：账号标识为空/'default' 即平台主号。
# 登录态目录与 storage_state 都按 slot 隔离：
#   slot = 平台名（主号，沿用历史目录，不打断已有登录态）
#        = 平台名__accountKey（新增账号，独立目录）
CURRENT_ACCOUNT_KEY = 'default'


def set_account_key(k):
    \"\"\"设置本次执行使用的账号标识（由任务里的 account_id 传入）\"\"\"
    global CURRENT_ACCOUNT_KEY
    ks = (str(k).strip() if k else '') or 'default'
    CURRENT_ACCOUNT_KEY = ks
    return ks


def account_slot(platform, account_key=None):
    k = account_key if account_key else CURRENT_ACCOUNT_KEY
    k = k or 'default'
    return platform if k == 'default' else '%s__%s' % (platform, k)


def userdata_path(platform, account_key=None):
    \"\"\"该账号的 user-data-dir（主号沿用 <平台>_userdata）\"\"\"
    d = PLATFORM_USERDATA.get(platform, 'default_userdata')
    k = (account_key if account_key else CURRENT_ACCOUNT_KEY) or 'default'
    if k != 'default':
        d = '%s__%s' % (d, k)
    return os.path.join(BASE_DIR, 'profiles', d)


def profile_file(platform, account_key=None):
    \"\"\"该账号的 storage_state json（主号沿用 <平台>.json）\"\"\"
    return os.path.join(BASE_DIR, 'profiles', account_slot(platform, account_key) + '.json')


def launch_browser(platform, headless=False, account_key=None):
    \"\"\"启动浏览器，按账号取 user-data-dir 共享登录态\"\"\"
    user_data_dir = userdata_path(platform, account_key)
    os.makedirs(user_data_dir, exist_ok=True)""", 1),
], 'browser_utils.py 账号隔离')

# ---------- 5. 各 Agent 改用按账号的登录态文件 ----------
patch('agents/douyin_account.py', [
    ("PROFILE_FILE = os.path.join(BASE_DIR, 'profiles', '抖音.json')",
     """def PROFILE_FILE():
    \"\"\"当前账号的 storage_state（多账户：主号=抖音.json，其它=抖音__<key>.json）\"\"\"
    from .browser_utils import profile_file
    return profile_file('抖音')""", 1),
    ("self.context.storage_state(path=PROFILE_FILE)", "self.context.storage_state(path=PROFILE_FILE())", 1),
    ('log.info(f"[抖音] 登录态已保存: {PROFILE_FILE} ({os.path.getsize(PROFILE_FILE)}B)")',
     'log.info(f"[抖音] 登录态已保存: {PROFILE_FILE()} ({os.path.getsize(PROFILE_FILE())}B)")', 1),
], 'douyin 账号隔离')

patch('agents/bilibili_account.py', [
    ("PROFILE_FILE = os.path.join(BASE_DIR, 'profiles', '哔哩哔哩.json')",
     """def PROFILE_FILE():
    \"\"\"当前账号的 storage_state（多账户：主号=哔哩哔哩.json，其它=哔哩哔哩__<key>.json）\"\"\"
    from .browser_utils import profile_file
    return profile_file('哔哩哔哩')""", 1),
    ("storage_state=PROFILE_FILE if os.path.exists(PROFILE_FILE) else None,",
     "storage_state=PROFILE_FILE() if os.path.exists(PROFILE_FILE()) else None,", 1),
], 'bilibili 账号隔离')

patch('agents/video_account.py', [
    ("PROFILE_DIR = os.path.join(BASE_DIR, 'profiles', 'video_account')",
     """def PROFILE_DIR():
    \"\"\"当前账号的 user-data-dir（多账户：按 slot 取）\"\"\"
    from .browser_utils import userdata_path
    return userdata_path('视频号')""", 1),
    ("os.makedirs(PROFILE_DIR, exist_ok=True)", "os.makedirs(PROFILE_DIR(), exist_ok=True)", 1),
    ("user_data_dir=PROFILE_DIR,", "user_data_dir=PROFILE_DIR(),", 1),
], 'video 账号隔离')

if not ok_all:
    print('PUBLISHER_PATCH_FAILED 有替换未命中，请检查（未命中的文件已跳过）')
    sys.exit(1)
print('PUBLISHER_PATCH_DONE 发布器多账户改造完成')

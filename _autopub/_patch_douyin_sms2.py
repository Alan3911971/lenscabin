# -*- coding: utf-8 -*-
"""抖音 Agent 短信验证码文件：按账号 slot 读取（幂等）。
背景：Java 侧写的文件名是 sms_code_<slot>.txt，slot = 抖音（主号）/ 抖音__<accountKey>（子号）；
原 Agent 读死文件名 sms_code_抖音.txt，子号的码永远读不到 -> 验证码填不进去。
"""
import io, sys

P = '/opt/lenscabin-ai-publisher/agents/douyin_account.py'
s = io.open(P, encoding='utf-8').read()

if s.count('def _sms_file(') > 0:
    print('已存在 _sms_file，跳过（幂等）')
    sys.exit(0)

FUNC = '''
def _sms_file():
    """短信验证码文件路径：按账号 slot 优先，回退主号固定名。

    Java 侧 /api/platform-accounts/sms-code 写的是 sms_code_<slot>.txt，
    主号 slot=抖音，子号 slot=抖音__<accountKey>（2026-10-12 修正）。
    """
    try:
        from .browser_utils import account_slot
        slot = account_slot('抖音')
    except Exception:
        slot = '抖音'
    p1 = '/tmp/scan_bind/sms_code_%s.txt' % slot
    if slot != '抖音' and not os.path.exists(p1):
        p2 = '/tmp/scan_bind/sms_code_抖音.txt'
        if os.path.exists(p2):
            return p2
    return p1

'''

ANCHOR = 'TITLE_MAX = 30  # 抖音标题上限 30 字'
if s.count(ANCHOR) != 1:
    print('!! 锚点异常 %d' % s.count(ANCHOR)); sys.exit(2)
s = s.replace(ANCHOR, ANCHOR + '\n' + FUNC)

# 1) _wait_for_scan 里的读取改成动态解析
OLD1 = """            if sms_sent and not code_filled and os.path.exists(sms_file):
                try:
                    code = open(sms_file, encoding='utf-8').read().strip()"""
NEW1 = """            cand = _sms_file()
            if sms_sent and not code_filled and os.path.exists(cand):
                try:
                    code = open(cand, encoding='utf-8').read().strip()"""
if s.count(OLD1) != 1:
    print('!! OLD1 数量 %d' % s.count(OLD1)); sys.exit(2)
s = s.replace(OLD1, NEW1)
s = s.replace("""                        code_filled = True
                        os.remove(sms_file)""",
              """                        code_filled = True
                        os.remove(cand)""")

# 2) _handle_sms_verify 里的读取改成动态解析
OLD2 = """            if sent and not filled and os.path.exists(sms_file):
                try:
                    code = open(sms_file, encoding='utf-8').read().strip()"""
NEW2 = """            cand = _sms_file()
            if sent and not filled and os.path.exists(cand):
                try:
                    code = open(cand, encoding='utf-8').read().strip()"""
if s.count(OLD2) != 1:
    print('!! OLD2 数量 %d' % s.count(OLD2)); sys.exit(2)
s = s.replace(OLD2, NEW2)
s = s.replace("""                        filled = True
                        try:
                            os.remove(sms_file)
                        except Exception:
                            pass""",
              """                        filled = True
                        try:
                            os.remove(cand)
                        except Exception:
                            pass""")

io.open(P, 'w', encoding='utf-8').write(s)
print('补丁2 已应用')

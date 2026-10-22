
import io, py_compile
P='/opt/lenscabin-ai-publisher/scan_bind.py'
s=io.open(P,encoding='utf-8').read()
a = "r'1[3-9]\\\\d{2}\\\\*{3,6}\\\\d{3,4}'"
b = "r'1[3-9]\\d{2}\\*{3,6}\\d{3,4}'"
c = "r'(?<![0-9])1[3-9]\\\\d{9}(?![0-9])'"
d = "r'(?<![0-9])1[3-9]\\d{9}(?![0-9])'"
assert a in s, 'A not found'
assert c in s, 'C not found'
s = s.replace(a,b,1).replace(c,d,1)
io.open(P,'w',encoding='utf-8').write(s)
py_compile.compile(P, doraise=True)
print('REGEX FIXED, SYNTAX OK')

# 实测：把 _pick_phone 抠出来单跑
import re
def _pick_phone(text):
    m = re.search(r'1[3-9]\d{2}\*{3,6}\d{3,4}', text or '')
    if m: return m.group(0)
    m = re.search(r'(?<![0-9])1[3-9]\d{9}(?![0-9])', text or '')
    if m: return m.group(0)
    return None
tests = ['验证码已发送至 188****8888', '您的手机 13812345678 将收到验证码',
         '11000002002', '客服电话 11000002002 身份验证 验证码', '页面上没有号码']
for t in tests:
    print(repr(t[:32]), '->', _pick_phone(t))

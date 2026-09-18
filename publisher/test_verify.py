import hashlib
import time
import random
import string
import urllib.request

token = "wx05a588674344ed25"
ts = str(int(time.time()))
nonce = ''.join(random.choices(string.ascii_letters + string.digits, k=8))
echostr = "verify_ok_20260918"
arr = sorted([token, ts, nonce])
sig = hashlib.sha1((''.join(arr)).encode('utf-8')).hexdigest()
url = ("http://127.0.0.1:8090/merchant/api/wx/callback?storeId=1"
       "&signature=%s&timestamp=%s&nonce=%s&echostr=%s" % (sig, ts, nonce, echostr))
req = urllib.request.Request(url)
try:
    resp = urllib.request.urlopen(req, timeout=10)
    body = resp.read().decode('utf-8', 'ignore')
    print("HTTP", resp.status)
    print("BODY:", body[:100])
    print("PASS" if body.strip() == echostr else "MISMATCH")
except Exception as e:
    print("ERR:", str(e)[:200])

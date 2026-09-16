import urllib.request
import json

data = json.dumps({
    "model": "high-availability",
    "messages": [{"role": "user", "content": "hello"}],
    "max_tokens": 100
}).encode()

req = urllib.request.Request(
    "http://lingdie.com:20128/v1/chat/completions",
    data=data,
    headers={
        "Content-Type": "application/json",
        "Authorization": "Bearer sk-d57065a6f41ca163-3c5bc7-a476a3b5"
    }
)

try:
    resp = urllib.request.urlopen(req, timeout=60)
    print("Status:", resp.status)
    print("Response:", resp.read().decode()[:2000])
except urllib.error.HTTPError as e:
    print("HTTP Error:", e.code)
    print("Response:", e.read().decode()[:2000])
except Exception as e:
    print("Error:", e)

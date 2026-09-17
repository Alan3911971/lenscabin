import json
import urllib.request
import urllib.error
import time

api_url = "https://ark.cn-beijing.volces.com/api/v3/contents/generations/tasks"
api_key = "ark-ec7a427b-0f33-44a9-ac13-610e114b6cfc-f97f6"
task_id = "cgt-20260917083750-h2bgd"

for i in range(30):
    qreq = urllib.request.Request(api_url + "/" + task_id, headers={
        'Authorization': 'Bearer ' + api_key
    })
    try:
        qresp = urllib.request.urlopen(qreq, timeout=30)
        qbody = json.loads(qresp.read().decode('utf-8'))
        status = qbody.get('status', '')
        print(f"[{i}] status={status}", flush=True)
        if status in ('succeeded', 'failed', 'expired'):
            print("FULL:", json.dumps(qbody, ensure_ascii=False)[:1000])
            break
    except Exception as e:
        print(f"[{i}] ERROR: {e}", flush=True)
    time.sleep(20)

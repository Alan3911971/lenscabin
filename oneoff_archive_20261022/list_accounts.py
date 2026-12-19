import json
import subprocess, os
os.environ["YIXIAOER_PROJECT_DIR"] = "/opt/yxer-project/yixiaoer-skill-3.2.20"
out = subprocess.run(["yxer", "accounts", "list", "--json"], capture_output=True, text=True, cwd="/opt/yxer-project/yixiaoer-skill-3.2.20").stdout
d = json.loads(out)
for acc in d["data"]:
    print(acc["platformName"], "|", acc["platformAccountName"], "| status:", acc["status"], "| freeze:", acc["isFreeze"], "| id:", acc["id"])

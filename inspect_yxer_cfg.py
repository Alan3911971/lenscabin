import subprocess, os, json

os.environ["YIXIAOER_PROJECT_DIR"] = "/opt/yxer-project/yixiaoer-skill-3.2.20"

def run(args, extra_env=None):
    env = os.environ.copy()
    if extra_env:
        env.update(extra_env)
    p = subprocess.run(args, capture_output=True, text=True, cwd="/opt/yxer-project/yixiaoer-skill-3.2.20", env=env, timeout=60)
    return p.stdout

print("=== config set help ===")
print(run(["yxer", "config", "set", "--help"])[:1500])

print("=== env override test ===")
out = run(["yxer", "config", "get"], {"YIXIAOER_API_KEY": "test123"})
print(out[:500])

print("=== config file (masked) ===")
try:
    cfg = json.load(open("/root/.yxer/config.json"))
    if "apiKey" in cfg:
        cfg["apiKey"] = "***"
    print(json.dumps(cfg, ensure_ascii=False, indent=1))
except Exception as e:
    print("read err", e)

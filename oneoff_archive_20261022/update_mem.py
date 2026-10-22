# -*- coding: utf-8 -*-
import json, io

path = "shared-memory.json"
with io.open(path, "r", encoding="utf-8") as f:
    data = json.load(f)

data["git_backup"] = {
    "status": "done",
    "date": "2026-09-08",
    "local_repo": "D:\\workspace-java\\lenscabin-platform",
    "local_head": "ed554459b287c3825f8a4f8ada2a7d5c91f0f653",
    "remotes": {
        "origin": "https://github.com/Alan3911971/lenscabin-platform.git (token 一次性 URL 推送，config 不存 token)",
        "nas": "ssh://Alan@192.168.31.228/volume1/homes/alan/lenscabin-platform.git (SSH 免密，authorized_keys 已有本机 ed25519)"
    },
    "backup_cmds": "git push origin main; git push nas main",
    "nas_creds": "Alan / Su001912 (DSM 5001 登录；SSH 端口 22 已启用)",
    "repo_setup": "git init --bare /volume1/homes/alan/lenscabin-platform.git (Synology Git Server 套件无 Web UI，SSH 手动建裸仓库)",
    "pits": "详见采坑日志 P27（DSM HTTPS 自签/两步登录/桌面图标不在 DOM/SSH 需点应用/id_rsa libcrypto 警告无害等 9 条）"
}

with io.open(path, "w", encoding="utf-8") as f:
    json.dump(data, f, ensure_ascii=False, indent=2)

print("saved")
# 验证
with io.open(path, "r", encoding="utf-8") as f:
    d2 = json.load(f)
print("keys:", list(d2.keys()))
print("git_backup:", d2["git_backup"]["status"], d2["git_backup"]["local_head"][:8])

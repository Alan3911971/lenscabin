# -*- coding: utf-8 -*-
"""从 SaaS 后台配置（lc_saas_config）同步大模型密钥到 llm_keys.json

★ 目的：密钥的**唯一数据源**是 SaaS 后台配置，本脚本把它同步到 Python 侧，
  避免两处手填导致不一致。目前同步 MiniMax（走 ai.omniroute.* 通道）。

用法（在生产 /opt/lenscabin-ai-publisher/ 下执行）：
    python sync_saas_llm.py           # 同步
    python sync_saas_llm.py --dry     # 只看差异，不写文件

依赖：mysql 命令行（不需要 pymysql）
"""

import io
import json
import os
import re
import subprocess
import sys

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
KEYS_FILE = os.path.join(BASE_DIR, 'llm_keys.json')
YML_CANDIDATES = [
    '/opt/lenscabin/config/application-prod.yml',
    '/opt/lenscabin/config/application-admin-prod.yml',
]

# provider -> (base_url 键, api_key 键, model 键)
# ★ model 键写 None 表示**不同步**——MiniMax 的 model 由 llm_keys.json 本地固定为
#   minimax-cn/MiniMax-Text-01。SaaS 里的 high-availability 会路由到推理模型 M2.7，
#   带大段英文 <think>，吃光 max_tokens 且易触发中转站 15s 队列超时 504。
SAAS_MAP = {
    'minimax': ('ai.omniroute.api_url', 'ai.omniroute.api_key', None),
}


def db_cred():
    """从生产配置里解析 datasource 账号密码

    ★ 坑：不能用 `datasource:(.*?)(?=\\n\\s*\\S)` 这种非贪婪写法——
      datasource 下一行缩进更深，lookahead 立刻命中，捕获结果为空。
      正确做法是按缩进取块：只收缩进比 datasource 大的行，遇到同级键就停。
    """
    for yml in YML_CANDIDATES:
        if not os.path.exists(yml):
            continue
        lines = io.open(yml, encoding='utf-8', errors='ignore').read().split('\n')
        for i, ln in enumerate(lines):
            if not re.match(r'^\s+datasource:\s*$', ln):
                continue
            base = len(ln) - len(ln.lstrip())
            blk = []
            for nxt in lines[i + 1:]:
                if not nxt.strip():
                    continue
                if (len(nxt) - len(nxt.lstrip())) <= base:
                    break
                blk.append(nxt)
            joined = '\n'.join(blk)
            u = re.search(r'username:\s*(\S+)', joined)
            p = re.search(r'password:\s*(\S+)', joined)
            if u and p:
                return u.group(1), p.group(1)
    raise RuntimeError('未能从 %s 解析到数据库账号' % YML_CANDIDATES)


def mysql_query(sql):
    user, pwd = db_cred()
    cmd = ['mysql', '-u%s' % user, '-p%s' % pwd, 'lenscabin_com', '-N', '-B', '-e', sql]
    out = subprocess.run(cmd, capture_output=True)
    if out.returncode != 0:
        raise RuntimeError('mysql 执行失败: %s' % out.stderr.decode('utf-8', 'ignore'))
    return out.stdout.decode('utf-8', 'ignore')


def fetch_saas_cfg(keys):
    inlist = ','.join("'%s'" % k for k in keys)
    rows = mysql_query(
        "SELECT config_key, config_value FROM lc_saas_config WHERE config_key IN (%s);" % inlist
    )
    cfg = {}
    for line in rows.strip().split('\n'):
        if not line.strip():
            continue
        parts = line.split('\t')
        if len(parts) >= 2:
            cfg[parts[0].strip()] = parts[1].strip()
    return cfg


def main():
    dry = '--dry' in sys.argv

    keys_file = {}
    if os.path.exists(KEYS_FILE):
        keys_file = json.load(io.open(KEYS_FILE, encoding='utf-8'))

    all_keys = []
    for trio in SAAS_MAP.values():
        all_keys.extend(trio)
    cfg = fetch_saas_cfg(all_keys)

    changed = []
    for name, (url_k, key_k, model_k) in SAAS_MAP.items():
        got = {
            'base_url': cfg.get(url_k, ''),
            'api_key': cfg.get(key_k, ''),
        }
        if model_k:
            got['model'] = cfg.get(model_k, '')
        if not got['api_key']:
            print('  %-8s 跳过：SaaS 配置 %s 为空' % (name, key_k))
            continue
        old = keys_file.get(name) or {}
        stale = (old.get('api_key') != got['api_key']
                 or old.get('base_url') != got['base_url']
                 or (model_k and old.get('model') != got.get('model')))
        if stale:
            changed.append(name)
            print('  %-8s %s -> %s' % (name, old.get('api_key', '(空)')[:12], got['api_key'][:12]))
        merged = dict(old)
        merged.update(got)
        merged['_src'] = ('%s / %s' % (key_k, url_k)) + (' / %s' % model_k if model_k else '（model 不同步，本地固定）')
        keys_file[name] = merged

    if not changed:
        print('MiniMax 配置已是最新，无需同步')
        return
    if dry:
        print('--dry 模式，未写入')
        return

    io.open(KEYS_FILE, 'w', encoding='utf-8').write(
        json.dumps(keys_file, ensure_ascii=False, indent=2) + '\n'
    )
    print('已同步 %d 项到 %s' % (len(changed), KEYS_FILE))


if __name__ == '__main__':
    main()

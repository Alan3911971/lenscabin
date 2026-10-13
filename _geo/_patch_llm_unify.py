# -*- coding: utf-8 -*-
"""把 regenerate_steps.py 的火山 Key 改为「优先读统一配置 llm_keys.json」。

幂等：已打过补丁则跳过（靠 START/END 标记，规矩 55）。
安全：读不到配置时保留原硬编码，存量功能不受任何影响。
"""
import io
import os
import sys

TARGET = '/opt/lenscabin-ai-publisher/regenerate_steps.py'
MARK_START = '# === GEO-LLM-UNIFY START ==='
MARK_END = '# === GEO-LLM-UNIFY END ==='

BLOCK = MARK_START + """
# 统一密钥管理：优先读 llm_keys.json（与 GEO 巡检探针共用一处配置）
# 读不到或出错时保留上方硬编码值，存量行为完全不变。
try:
    import llm_config as _llm_cfg
    _k = _llm_cfg.get_key('doubao')
    if _k:
        API_KEY = _k if isinstance(_k, str) else (_k.get('api_key') or API_KEY)
except Exception:
    pass
""" + MARK_END + '\n'


def main():
    if not os.path.exists(TARGET):
        print('目标文件不存在: %s' % TARGET)
        return 1
    s = io.open(TARGET, encoding='utf-8').read()
    if MARK_START in s:
        print('已打过补丁，跳过（幂等）')
        return 0

    # 插到 API_KEY / MODEL 定义之后（紧跟 MODEL 行之后最稳）
    lines = s.split('\n')
    idx = None
    for i, ln in enumerate(lines):
        if ln.startswith('MODEL'):
            idx = i + 1
            break
    if idx is None:
        print('未找到 MODEL 定义行，放弃')
        return 1
    lines.insert(idx, BLOCK)
    import shutil
    bak = TARGET + '.bak-llmunify-' + time.strftime('%Y%m%d-%H%M%S') if False else \
        TARGET + '.bak-llmunify-' + __import__('time').strftime('%Y%m%d-%H%M%S')
    shutil.copyfile(TARGET, bak)
    io.open(TARGET, 'w', encoding='utf-8').write('\n'.join(lines))
    print('已打补丁，备份: %s' % os.path.basename(bak))
    return 0


if __name__ == '__main__':
    sys.exit(main())

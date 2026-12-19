# -*- coding: utf-8 -*-
import io, re
for name in ['ProductImportAgent', 'WarehouseAgent', 'CustomerServiceAgent']:
    p = r'D:\workspace-java\lenscabin-platform\mod-ai-agent\src\main\java\com\lenscabin\ai\agent' + '\\' + name + '.java'
    s = io.open(p, encoding='utf-8').read()
    t = re.search(r'getAgentType\(\).*?return "(\w+)"', s, re.S)
    n = re.search(r'getAgentName\(\).*?return "([^"]+)"', s, re.S)
    d = re.search(r'getDescription\(\).*?return "([^"]+)"', s, re.S)
    tb = re.search(r'getDraftTableName\(\).*?return "([^"]+)"', s, re.S)
    print(name, '| type:', t.group(1) if t else '?', '| name:', n.group(1) if n else '?', '| table:', tb.group(1) if tb else '?')
    print('  desc:', d.group(1) if d else '?')
    # 找 draftData 字段（handle 里 put 的 key）
    keys = re.findall(r'draftData\.put\("(\w+)"', s)
    print('  draft keys:', sorted(set(keys))[:20])

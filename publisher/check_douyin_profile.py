#!/usr/bin/env python3
import json
with open('/opt/lenscabin-ai-publisher/profiles/抖音.json', 'r') as f:
    d = json.load(f)
print('cookies:', len(d.get('cookies', [])))
print('origins:', len(d.get('origins', [])))

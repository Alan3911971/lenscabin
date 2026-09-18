# -*- coding: utf-8 -*-
import sys
sys.path.insert(0, '/opt/lenscabin-ai-publisher')
from agents import AGENT_REGISTRY
from login_guard import PLATFORM_URLS
import io
s = io.open('/opt/lenscabin-ai-publisher/agents/video_account.py', encoding='utf-8').read()
print('agents:', list(AGENT_REGISTRY.keys()))
print('guard urls:', len(PLATFORM_URLS))
print('video has skip:', 'SKIPPED' in s)
print('video has wait_scan removed:', 'def _wait_for_scan' not in s or 'wait_for_scan' not in s.split('def prepare')[1].split('def ')[0])

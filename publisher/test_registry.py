#!/usr/bin/env python3
import sys
sys.path.insert(0, '/opt/lenscabin-ai-publisher')
from agents import AGENT_REGISTRY
print('已注册平台:', list(AGENT_REGISTRY.keys()))
print('抖音 Agent:', AGENT_REGISTRY.get('抖音'))

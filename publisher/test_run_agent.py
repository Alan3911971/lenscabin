# -*- coding: utf-8 -*-
"""单次执行：取最新 PENDING 任务，交给平台 Agent 跑 prepare()（上传+填表+存草稿）"""
import sys
import os

sys.path.insert(0, '/opt/lenscabin-ai-publisher')

from db import get_pending_tasks
from agents import AGENT_REGISTRY

tasks = get_pending_tasks()
if not tasks:
    print('NO_PENDING')
    sys.exit(0)

task = tasks[0]
print('TASK:', task['id'], task['platform'], task['title'][:30])
agent_cls = AGENT_REGISTRY.get(task['platform'])
if not agent_cls:
    print('NO_AGENT for', task['platform'])
    sys.exit(1)
agent_cls(task).prepare()
print('PREPARE_DONE')

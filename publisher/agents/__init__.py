# -*- coding: utf-8 -*-
"""平台 Agent 注册表：总指挥按平台名路由到对应 Agent"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

# 逐个导入平台 Agent（每个 Agent 实现 prepare() 和 publish()）
from .video_account import VideoAccountAgent
from db import update_status

# 未接入平台占位 Agent：提示待接入，不阻塞批量创建
class _PendingAgent:
    def __init__(self, task):
        self.task = task
        self.task_id = task['id']

    def prepare(self):
        update_status(self.task_id, 'FAILED', '平台 Agent 待接入（当前已支持：视频号）')

    def publish(self):
        pass


AGENT_REGISTRY = {
    '视频号': VideoAccountAgent,
    '抖音': _PendingAgent,
    '快手': _PendingAgent,
    '小红书': _PendingAgent,
    '哔哩哔哩': _PendingAgent,
    '头条号': _PendingAgent,
}

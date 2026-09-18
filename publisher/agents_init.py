# -*- coding: utf-8 -*-
"""平台 Agent 注册表：总指挥按平台名路由到对应 Agent
发布前置：先检测浏览器登录态，未登录的平台自动跳过（SKIPPED），只执行能发的。"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

# 逐个导入平台 Agent（每个 Agent 实现 prepare() 和 publish()）
from .video_account import VideoAccountAgent
from db import update_status
from login_guard import guard_skip

# 未接入平台 Agent：先做登录态检测，未登录自动跳过；已登录则提示待接入
class _PendingAgent:
    def __init__(self, task):
        self.task = task
        self.task_id = task['id']

    def prepare(self):
        platform = self.task.get('platform')
        # 登录态检测：未登录 → SKIPPED（自动跳过，不阻塞其它平台）
        if not guard_skip(self.task):
            return
        update_status(self.task_id, 'FAILED',
                      '浏览器已登录「%s」但平台 Agent 待接入（当前已支持：视频号）' % platform)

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

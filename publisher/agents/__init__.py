# -*- coding: utf-8 -*-
"""平台 Agent 注册表：总指挥按平台名路由到对应 Agent"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

# 逐个导入平台 Agent（每个 Agent 实现 prepare() 和 publish()）
from .video_account import VideoAccountAgent

# 后续批量接入：抖音 / 快手 / 小红书 / B站 / 头条号
# from .douyin import DouyinAgent
# from .kuaishou import KuaishouAgent
# from .xiaohongshu import XiaohongshuAgent
# from .bilibili import BilibiliAgent
# from .toutiao import ToutiaoAgent

AGENT_REGISTRY = {
    '视频号': VideoAccountAgent,
}

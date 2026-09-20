#!/usr/bin/env python3
import sys
sys.path.insert(0, '/opt/lenscabin-ai-publisher')

from agents.douyin_account import DouyinAccountAgent

task = {
    'id': 1,
    'title': '测试视频标题',
    'content': '测试视频内容',
    'video_url': 'https://example.com/test.mp4'
}

agent = DouyinAccountAgent(task)
print("抖音 Agent 初始化成功")
print(f"平台: {agent.platform}")

# 测试 prepare
print("\n=== 测试 prepare ===")
result = agent.prepare()
print(f"prepare 结果: {result}")

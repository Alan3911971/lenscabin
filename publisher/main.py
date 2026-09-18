# -*- coding: utf-8 -*-
"""
LensCabin AI 发布总指挥 - 执行器核心
轮询 lc_ai_publish_task 中的 PENDING 任务，按平台调度对应 Agent 自动完成
上传、填表，停在发布前(AWAIT_CONFIRM)，人工确认后自动点发布。
"""
import time
import json
import os
import sys
import logging
from datetime import datetime

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from db import get_pending_tasks, claim_task, update_status, get_confirmed_tasks
from agents import AGENT_REGISTRY

logging.basicConfig(
    level=logging.INFO,
    format='%(asctime)s [%(levelname)s] %(message)s',
    handlers=[
        logging.StreamHandler(),
        logging.FileHandler(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'publisher.log'), encoding='utf-8')
    ]
)
log = logging.getLogger('orchestrator')

POLL_INTERVAL = 10          # 新任务轮询间隔（秒）
AWAIT_POLL_INTERVAL = 5     # 确认轮询间隔（秒）


def heartbeat(platform):
    """平台登录态保鲜：运行时通知商家后台更新 last_active_at（7天内有效）"""
    try:
        import urllib.request
        req = urllib.request.Request(
            'http://127.0.0.1:8090/merchant/api/platform-accounts/heartbeat',
            data=json.dumps({'platform': platform}).encode('utf-8'),
            headers={'Content-Type': 'application/json'}, method='POST')
        with urllib.request.urlopen(req, timeout=10) as resp:
            resp.read()
    except Exception as e:
        log.warning('heartbeat %s err %s', platform, str(e)[:80])


def handle_task(task):
    """总指挥调度：将任务交给对应平台的 Agent 执行"""
    platform = task.get('platform')
    agent_cls = AGENT_REGISTRY.get(platform)
    if not agent_cls:
        update_status(task['id'], 'FAILED', f'不支持的平台: {platform}')
        return

    heartbeat(platform)
    log.info(f"[总指挥] 调度 {task['id']} → {platform} Agent 执行 ({task['title'][:30]})")
    agent = agent_cls(task)
    try:
        # 阶段1: 上传 + 填表（Agent 内部推进状态）
        agent.prepare()
        # prepare 内部会回写 UPLOADED / AWAIT_CONFIRM；若失败已回写 FAILED
    except Exception as e:
        log.exception(f"[{platform}] 任务 {task['id']} 执行异常")
        update_status(task['id'], 'FAILED', f'执行异常: {str(e)[:200]}')


def main():
    log.info("=== LensCabin AI 发布总指挥 启动 ===")
    while True:
        try:
            # 1. 取 PENDING 任务 → 调度执行
            pending = get_pending_tasks()
            for task in pending:
                if claim_task(task['id']):
                    handle_task(task)

            # 2. 取 AWAIT_CONFIRM 且已人工确认的任务 → 点发布
            confirmed = get_confirmed_tasks()
            for task in confirmed:
                if claim_task(task['id'], claim_field='confirmed'):
                    platform = task.get('platform')
                    agent_cls = AGENT_REGISTRY.get(platform)
                    if agent_cls:
                        try:
                            heartbeat(platform)
                            agent_cls(task).publish()
                        except Exception as e:
                            log.exception(f"[{platform}] 发布确认执行异常")
                            update_status(task['id'], 'FAILED', f'发布异常: {str(e)[:200]}')
        except Exception as e:
            log.exception("主循环异常")
        time.sleep(POLL_INTERVAL)


if __name__ == '__main__':
    main()

# -*- coding: utf-8 -*-
"""
单个任务执行器：由指挥Agent以子进程方式调用
用法: python3 run_agent_task.py <task_id>
"""
import sys
import os
import logging

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from db import get_task, update_status
from agents import AGENT_REGISTRY

logging.basicConfig(
    level=logging.INFO,
    format='%(asctime)s [%(levelname)s] %(name)s - %(message)s',
    handlers=[logging.StreamHandler()]
)
log = logging.getLogger('task-runner')


def heartbeat(platform):
    """平台登录态保鲜"""
    try:
        import urllib.request
        import json
        req = urllib.request.Request(
            'http://127.0.0.1:8090/merchant/api/platform-accounts/heartbeat',
            data=json.dumps({'platform': platform}).encode('utf-8'),
            headers={'Content-Type': 'application/json'}, method='POST')
        with urllib.request.urlopen(req, timeout=10) as resp:
            resp.read()
    except Exception as e:
        log.warning('heartbeat %s err %s', platform, str(e)[:80])


def run_task(task_id):
    task = get_task(task_id)
    if not task:
        log.error(f'任务 {task_id} 不存在')
        return

    platform = task.get('platform')
    agent_cls = AGENT_REGISTRY.get(platform)
    if not agent_cls:
        update_status(task_id, 'FAILED', f'不支持的平台: {platform}')
        return

    heartbeat(platform)
    log.info(f'开始执行任务 {task_id} → {platform} Agent')

    agent = agent_cls(task)
    try:
        agent.prepare()
        log.info(f'任务 {task_id} prepare 完成')
    except Exception as e:
        log.exception(f'任务 {task_id} prepare 失败')
        update_status(task_id, 'FAILED', f'执行异常: {str(e)[:200]}')


def publish_task(task_id):
    task = get_task(task_id)
    if not task:
        log.error(f'任务 {task_id} 不存在')
        return

    platform = task.get('platform')
    agent_cls = AGENT_REGISTRY.get(platform)
    if not agent_cls:
        update_status(task_id, 'FAILED', f'不支持的平台: {platform}')
        return

    heartbeat(platform)
    log.info(f'开始发布任务 {task_id} → {platform} Agent')

    agent = agent_cls(task)
    try:
        agent.publish()
        log.info(f'任务 {task_id} publish 完成')
    except Exception as e:
        log.exception(f'任务 {task_id} publish 失败')
        update_status(task_id, 'FAILED', f'发布异常: {str(e)[:200]}')


if __name__ == '__main__':
    if len(sys.argv) < 2:
        print('用法: python3 run_agent_task.py <task_id> [publish]')
        sys.exit(1)

    task_id = int(sys.argv[1])
    action = sys.argv[2] if len(sys.argv) > 2 else 'prepare'

    if action == 'publish':
        publish_task(task_id)
    else:
        run_task(task_id)

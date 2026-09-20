# -*- coding: utf-8 -*-
"""
LensCabin AI 发布总指挥 - 执行器核心
轮询 lc_ai_publish_task 中的 PENDING 任务，按平台调度对应 Agent 自动完成
上传、填表，停在发布前(AWAIT_CONFIRM)，人工确认后自动点发布。
用子进程方式运行每个任务，避免 Playwright Sync API 冲突。
"""
import time
import json
import os
import sys
import logging
import subprocess
from datetime import datetime

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from db import get_pending_tasks, claim_task, update_status, get_confirmed_tasks

logging.basicConfig(
    level=logging.INFO,
    format='%(asctime)s [%(levelname)s] %(name)s - %(message)s',
    handlers=[
        logging.StreamHandler(),
        logging.FileHandler(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'publisher.log'), encoding='utf-8')
    ]
)
log = logging.getLogger('orchestrator')

POLL_INTERVAL = 10          # 新任务轮询间隔（秒）
AWAIT_POLL_INTERVAL = 5     # 确认轮询间隔（秒）
AGENT_SCRIPT = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'run_agent_task.py')
WORK_DIR = os.path.dirname(os.path.abspath(__file__))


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


def run_task_subprocess(task_id, action='prepare'):
    """用子进程方式运行单个任务，避免 Playwright Sync API 冲突"""
    log.info(f'启动子进程执行任务 {task_id} ({action})')
    try:
        result = subprocess.run(
            ['python3', '-u', AGENT_SCRIPT, str(task_id), action],
            cwd=WORK_DIR,
            capture_output=True,
            text=True,
            timeout=600,  # 10分钟超时
            env={**os.environ, 'DISPLAY': ':99'}
        )
        if result.returncode == 0:
            log.info(f'任务 {task_id} 子进程执行成功')
        else:
            log.error(f'任务 {task_id} 子进程执行失败，返回码: {result.returncode}')
            log.error(f'stderr: {result.stderr[:500]}')
    except subprocess.TimeoutExpired:
        log.error(f'任务 {task_id} 子进程执行超时（10分钟）')
        update_status(task_id, 'FAILED', '执行超时（10分钟）')
    except Exception as e:
        log.exception(f'任务 {task_id} 子进程启动失败: {str(e)[:200]}')


def main():
    log.info("=== LensCabin AI 发布总指挥 启动（子进程模式） ===")
    while True:
        try:
            # 1. 取 PENDING 任务 → 子进程执行
            pending = get_pending_tasks()
            for task in pending:
                if claim_task(task['id']):
                    heartbeat(task['platform'])
                    log.info(f"[总指挥] 调度 {task['id']} → {task['platform']} Agent 执行 ({task['title'][:30]})")
                    run_task_subprocess(task['id'], 'prepare')

            # 2. 取 AWAIT_CONFIRM 且已人工确认的任务 → 子进程点发布
            confirmed = get_confirmed_tasks()
            for task in confirmed:
                if claim_task(task['id'], claim_field='confirmed'):
                    heartbeat(task['platform'])
                    log.info(f"[总指挥] 发布确认 {task['id']} → {task['platform']} Agent")
                    run_task_subprocess(task['id'], 'publish')

        except Exception as e:
            log.exception("主循环异常")
        time.sleep(POLL_INTERVAL)


if __name__ == '__main__':
    main()

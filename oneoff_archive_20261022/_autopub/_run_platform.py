# -*- coding: utf-8 -*-
"""
按「英文 key + 可选账号」触发单个平台的补发。
命令行只走 ASCII，中文平台名在本文件内映射 —— 避免 SSH/Git Bash 传中文的编码问题。
用法: python3 _run_platform.py <key> [account_id] [task_id]
"""
import sys
import runpy

KEY2ZH = {
    'douyin': '抖音',
    'kuaishou': '快手',
    'xiaohongshu': '小红书',
    'bilibili': '哔哩哔哩',
    'toutiao': '头条号',
    'channels': '视频号',
}

BASE_DIR = '/opt/lenscabin-ai-publisher'
DEFAULT_TASK = 'CP4917CC9F'


def main():
    if len(sys.argv) < 2:
        print('usage: _run_platform.py <key> [account_id] [task_id]')
        return 2
    key = sys.argv[1]
    account = sys.argv[2] if len(sys.argv) > 2 and sys.argv[2] else None
    task = sys.argv[3] if len(sys.argv) > 3 and sys.argv[3] else DEFAULT_TASK
    zh = KEY2ZH.get(key)
    if not zh:
        print('unknown key %s (可选: %s)' % (key, ','.join(KEY2ZH)))
        return 2
    argv = ['auto_publish_agent.py', '--task', task, '--retry',
            '--platforms', zh, '--max-minutes', '30']
    if account:
        argv += ['--account', account]
    sys.path.insert(0, BASE_DIR)
    sys.argv = argv
    runpy.run_path(BASE_DIR + '/auto_publish_agent.py', run_name='__main__')
    return 0


if __name__ == '__main__':
    sys.exit(main())

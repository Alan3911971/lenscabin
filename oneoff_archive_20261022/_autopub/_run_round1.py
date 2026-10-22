# -*- coding: utf-8 -*-
"""轮1：重跑「在线/本地已登录」的平台（哔哩哔哩、头条号、视频号）"""
import sys
import runpy

sys.path.insert(0, '/opt/lenscabin-ai-publisher')
sys.argv = ['auto_publish_agent.py', '--task', 'CP4917CC9F', '--retry',
            '--platforms', '哔哩哔哩,头条号,视频号', '--max-minutes', '50']
runpy.run_path('/opt/lenscabin-ai-publisher/auto_publish_agent.py', run_name='__main__')

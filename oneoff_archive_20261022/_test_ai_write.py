# -*- coding: utf-8 -*-
"""验证 AI 中心接口的写入闭环（品牌保存 / 提示词 CRUD / 自动化任务 CRUD）。"""
import json
import subprocess
import sys

sys.stdout.reconfigure(encoding='utf-8')
BASE = 'http://127.0.0.1:8090'
CJ = '/tmp/lc_aiw.txt'


def curl(args):
    return subprocess.run(['curl', '-s', '-b', CJ, '--max-time', '25'] + args,
                          capture_output=True, text=True).stdout


def post(path, data):
    return json.loads(curl(['-X', 'POST', '-d', data, BASE + path]))


def get(path):
    return json.loads(curl([BASE + path]))


subprocess.run(['rm', '-f', CJ], check=False)
subprocess.run(['curl', '-s', '-c', CJ, '-X', 'POST', '-d',
                'username=sjdz&password=admin321', '-o', '/dev/null', BASE + '/merchant/login'], check=False)

print('1) 保存品牌信息')
r = post('/merchant/api/ai/config/brand',
         'name=LensCabin&industry=眼镜 / 光学 / 视光健康&positioning=专业配镜 · 全链路新零售'
         '&audience=近视人群 / 时尚人群 / 儿童家长&description=LensCabin 是面向眼镜行业的全链路新零售品牌。'
         '&site=https://lenscabin.com')
print('   ->', r)
d = get('/merchant/api/ai/config')
print('   复核 brand.inited =', d['brand']['inited'], '| savedAt =', d['brand']['savedAt'])

print('2) 新建提示词模板')
r = post('/merchant/api/ai/config/prompt/save',
         'type=文章&name=接口自测模板&contentType=文章&content=你是一名眼镜行业内容专家 {{keyword}}&refs=')
print('   ->', r)
pid = r.get('id')
d = get('/merchant/api/ai/config')
print('   复核 prompts 条数 =', len(d['prompts']), '| 最新 =', json.dumps((d['prompts'] or [{}])[0], ensure_ascii=False))

print('3) 更新该模板')
print('   ->', post('/merchant/api/ai/config/prompt/save',
                    'id=%s&type=图文&name=接口自测模板(改)&contentType=图文&content=改后的内容&refs=' % pid))

print('4) 删除该模板')
print('   ->', post('/merchant/api/ai/config/prompt/delete', 'id=%s' % pid))
d = get('/merchant/api/ai/config')
print('   复核 prompts 条数 =', len(d['prompts']))

print('5) 商品开关（停用再启用第 15 号商品）')
print('   ->', post('/merchant/api/ai/config/product/toggle', 'id=15&enabled=false'))
print('   ->', post('/merchant/api/ai/config/product/toggle', 'id=15&enabled=true'))
d = get('/merchant/api/ai/config')
print('   复核 productStat =', d['productStat'])

print('6) 新建自动化任务')
r = post('/merchant/api/ai/automation/save',
         'type=定时生成&name=接口自测任务&freq=每天&time=09:00&keywords=眼镜类&contentType=文章&platform=抖音&status=立即启用')
print('   ->', r)
tid = r.get('id')
a = get('/merchant/api/ai/automation')
print('   复核 tasks =', len(a['tasks']), '| 最新 =', json.dumps((a['tasks'] or [{}])[0], ensure_ascii=False))

print('7) 暂停 -> 复核')
print('   ->', post('/merchant/api/ai/automation/status', 'id=%s&action=pause' % tid))
a = get('/merchant/api/ai/automation')
print('   复核 status =', (a['tasks'] or [{}])[0].get('status'))

print('8) 删除 -> 复核')
print('   ->', post('/merchant/api/ai/automation/delete', 'id=%s' % tid))
a = get('/merchant/api/ai/automation')
print('   复核 tasks =', len(a['tasks']))

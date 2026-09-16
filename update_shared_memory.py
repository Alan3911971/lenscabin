import json

p = r'D:\workspace-java\lenscabin-platform\shared-memory.json'
data = json.load(open(p, encoding='utf-8-sig'))
v = data.get('volc_account_multi_config', {})
v['status'] = '已完成并部署验证'
v['pending'] = [
    '后台余额显示需用户登录后目视确认（代码已返回445次格式）',
    '小程序摄像头布局待微信开发者工具最终验证'
]
v['balance_fix_20260917'] = {
    'root_cause': 'queryArkBalance 用旧 GET 方式查 ListModelActivations（PageSize=10），FreeResourcePackItems 为空导致 balance=--，被误判余额不足拦截试戴',
    'fix': '改 POST + body {WithFreeUsage:true, PageSize:100}，实测拿到 seedream 免费包（5-0:50/4-5:200/4-0:200已用5=445次）；解析优先返回 seedream 剩余次数"445次"；HuoshanTryonService 对 -- 放行、找不到余额账号返回 true',
    'verified': '端到端真实试戴多次成功：/api/v1/tryon/studio/generate -> success:true + resultImage',
    'jar_deployed': 'mod-site-api.jar + mod-admin.jar 2026-09-17 01:19 启动（PID 3657079 / 3657458）'
}
data['volc_account_multi_config'] = v
json.dump(data, open(p, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
print('SHARED_MEMORY_UPDATED')

# -*- coding: utf-8 -*-
import json, io

p = r'D:\workspace-java\lenscabin-platform\task_board.lenscabin.json'
d = json.load(io.open(p, encoding='utf-8-sig'))

# 已有 LC-TEST-001 则不重复添加
ids = [t['id'] for t in d['tasks']]
if 'LC-TEST-001' not in ids:
    d['tasks'].append({
        "id": "LC-TEST-001",
        "title": "小程序1.0.85版本全量测试（含昵称布局/价格/授权/退款入口/下单履约）",
        "bot": "codex-d2",
        "status": "pending",
        "progress": 0,
        "depends_on": ["LC-MINI-003", "LC-MINI-004", "LC-MINI-005"],
        "priority": "p0",
        "tags": ["小程序", "测试"],
        "notes": "待1.0.85上传后测试：①我的页授权登录后昵称alan+黄金会员标签贴头像(间距32rpx) ②商品详情原价/现价正确(元字段不除100) ③登录授权流程(chooseAvatar+nickname+getPhoneNumber) ④refund页申请退款入口 ⑤完整下单履约(购物车/直接购买/自取/物流/退费/加工流程)",
        "waiting": ["codex-d2"]
    })
    print('added LC-TEST-001')
else:
    print('exists')

d['notes'] = '2026-09-29 codex-d1 完成 LC-MINI-001~007 修复，1.0.85 待 codex-d2 测试'
d['updated_at'] = '2026-09-29T12:10:00+08:00'
json.dump(d, io.open(p, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
print('OK taskboard saved')

# -*- coding: utf-8 -*-
import json, io

p = r'D:\workspace-java\lenscabin-platform\task_board.lenscabin.json'
d = json.load(io.open(p, encoding='utf-8-sig'))
done_ids = ['LC-MINI-001','LC-MINI-002','LC-MINI-003','LC-MINI-004','LC-MINI-005','LC-MINI-006','LC-MINI-007']
notes = {
 'LC-MINI-001': '已验证：order-detail.js 已有 https://lenscabin.com 前缀拼接逻辑',
 'LC-MINI-002': '已验证：statusMap 已含 processing=加工中',
 'LC-MINI-003': '已修复：detail.js marketPrice/retailPrice/originalPrice 为元字段不再除100，新增 yuanStr',
 'LC-MINI-004': '已修复：login.js 移除废弃 wx.getUserProfile，改用 chooseAvatar+nickname+getPhoneNumber',
 'LC-MINI-005': '已修复：refund.wxml 新增申请退款/换货入口按钮(跳订单列表)',
 'LC-MINI-006': '已验证：order.js 已支持 express/pickup 配送方式切换+校验',
 'LC-MINI-007': '已验证：banner1-6.jpg 线上全部存在(HTTP 200)'
}
done = 0
for t in d['tasks']:
    if t['id'] in done_ids:
        t['status'] = 'done'
        t['progress'] = 100
        t['bot'] = 'codex-d1'
        t['notes'] = notes[t['id']]
        done += 1
d['notes'] = '2026-09-29 codex-d1 处理完成 LC-MINI-001~007，待用户确认后上传新版本'
d['updated_at'] = '2026-09-29T12:00:00+08:00'
json.dump(d, io.open(p, 'w', encoding='utf-8'), ensure_ascii=False, indent=2)
print('OK tasks updated:', done)

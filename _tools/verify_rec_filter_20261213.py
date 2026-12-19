#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
试戴推荐过滤 · 生产验活（2026-12-13）

直接打线上 /api/v1/device/analyze，按不同人群/镜种各请求一次，
核对返回的镜框名称是否落在该类型应有的集合内。

判据（与商品库真实数据对应）：
  成人+近视镜   -> 只应有 黑金/商务钛金/半框/肖邦/CP-* 等普通镜框，不得出现 KIDS 编号(TR/YZ/88xxx/8962)
  成人+太阳镜   -> 只应有 时尚猫眼/飞行员/1945/1820/1897/1807，不得出现普通镜框
  儿童+儿童镜   -> 只应有 TR 88051 / 88112 / YZ1007 / YZ1003 / YZ1008 / 8962
  儿童+太阳镜   -> 应为 0（库中无儿童墨镜），且 emptyReason 非空
  成人+泳镜     -> 应为 0（库中无泳镜），且 emptyReason 非空

用法（在服务器上）：python3 /tmp/verify_rec_filter.py
"""
import base64
import json
import urllib.request

API = 'http://127.0.0.1:8081/api/v1/device/analyze'
IMG = '/tmp/vf_face.jpg'

KIDS_NAMES = ('TR 88051', '88112', 'YZ1007', 'YZ1003', 'YZ1008', '8962')
SUN_NAMES = ('时尚猫眼太阳镜', '飞行员款墨镜')
SUN_CODES = ('1945', '1820', '1897', '1807')


def is_kids(name):
    return name in KIDS_NAMES or name.startswith(('TR ', 'YZ'))


def is_sun(name):
    return name in SUN_NAMES or any(name.startswith(c) for c in SUN_CODES)


def call(age, typ):
    photo = base64.b64encode(open(IMG, 'rb').read()).decode()
    body = json.dumps({
        'deviceSn': 'TC-VERIFY',
        'photoBase64': 'data:image/jpeg;base64,' + photo,
        'limit': 10,
        'age': age,
        'type': typ,
    }).encode()
    req = urllib.request.Request(API, data=body, headers={'Content-Type': 'application/json'})
    with urllib.request.urlopen(req, timeout=150) as r:
        return json.load(r)


def main():
    combos = [
        ('adult', 'myopia', '成人 + 近视镜'),
        ('adult', 'sunglasses', '成人 + 太阳镜'),
        ('children', 'children', '儿童 + 儿童镜'),
        ('children', 'sunglasses', '儿童 + 太阳镜'),
        ('adult', 'swimming', '成人 + 泳镜'),
    ]
    failures = []
    for age, typ, label in combos:
        try:
            d = call(age, typ)
        except Exception as e:
            failures.append('%s 请求失败: %s' % (label, e))
            print('%-14s REQUEST_ERROR %s' % (label, e))
            continue
        recs = d.get('recommendations') or []
        names = [r.get('frameName') for r in recs]
        flags = d.get('filters') or {}
        print('\n%-14s n=%d  filters=%s' % (label, len(recs), json.dumps(flags, ensure_ascii=False)))
        for n in names:
            print('     -', n)
        if not names:
            print('     emptyReason:', d.get('emptyReason'))

        if (age, typ) == ('adult', 'myopia'):
            bad = [n for n in names if is_kids(n) or is_sun(n)]
            if bad:
                failures.append('成人+近视镜 混入: %s' % bad)
        elif (age, typ) == ('adult', 'sunglasses'):
            bad = [n for n in names if not is_sun(n)]
            if bad:
                failures.append('成人+太阳镜 混入非墨镜: %s' % bad)
            if not names:
                failures.append('成人+太阳镜 返回空（库中应有 14 件墨镜）')
        elif (age, typ) == ('children', 'children'):
            bad = [n for n in names if not is_kids(n)]
            if bad:
                failures.append('儿童+儿童镜 混入成人镜: %s' % bad)
            if len(names) != 6:
                failures.append('儿童+儿童镜 应为 6 件，实得 %d' % len(names))
        elif (age, typ) == ('children', 'sunglasses'):
            if names:
                failures.append('儿童+太阳镜 应为空，实得 %s' % names)
            if not d.get('emptyReason'):
                failures.append('儿童+太阳镜 缺 emptyReason')
        elif (age, typ) == ('adult', 'swimming'):
            if names:
                failures.append('成人+泳镜 应为空，实得 %s' % names)
            if not d.get('emptyReason'):
                failures.append('成人+泳镜 缺 emptyReason')

    print('\n================ VERDICT ================')
    if failures:
        print('FAIL')
        for f in failures:
            print('  -', f)
        raise SystemExit(1)
    print('PASS 全部 5 组选择均按类型过滤，无跨人群/跨镜种泄漏')


if __name__ == '__main__':
    main()

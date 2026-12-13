#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
试戴推荐过滤 · 真实数据离线对照（2026-12-13）

用途：在不部署的前提下，用生产商品数据看「改前 vs 改后」各选择会返回什么。
判定规则与 FrameRecommenderService.kindOf / accepts 保持一致
（Java 侧才是执行主体，本脚本只做对照取证，不参与线上逻辑）。

用法：
  1) 导出商品（只读）：
     printf '%s\n' "SELECT id,name,type,product_category,stock,COALESCE(main_image,''),COALESCE(spec_json,'') \\
       FROM lc_merchant_product WHERE status='ACTIVE' ORDER BY id;" > _dump_products.sql
     ssh tycloud 'mysql --defaults-file=/root/.my.cnf lenscabin_com -N -B' < _dump_products.sql > _products.tsv
  2) python3 simulate_recommend_filter_20261213.py _products.tsv
"""
import json
import sys
import io

KW_NOT = ('礼包', '赠品', '服务', '护理', '代金券', '验光券', '套餐')
KW_KIDS = ('儿童', '小孩', '宝宝', '青少年')
KW_SUN = ('墨镜', '太阳镜', '偏光', '遮阳', '蛤蟆镜')
KW_SPORT = ('泳镜', '运动镜', '骑行镜', '篮球镜')
KW_READ = ('老花', '渐进多焦点', '阅读镜')

TRYABLE = {'FRAME', 'KIDS', 'SUNGLASSES', 'SPORTS', 'READING'}


def load(path):
    rows = []
    for line in io.open(path, encoding='utf-8'):
        if not line.strip():
            continue
        p = line.rstrip('\n').split('\t')
        spec = {}
        if len(p) > 6 and p[6].strip():
            try:
                spec = json.loads(p[6])
            except Exception:
                spec = {}
        rows.append(dict(id=int(p[0]), name=p[1], type=(p[2] or '').upper(),
                         cat=(p[3] or '').strip(), stock=int(p[4] or 0),
                         img=p[5], spec=spec))
    return rows


def kind(p):
    t, cat, name = p['type'], p['cat'], p['name']
    hay = name + ' ' + cat
    age = str(p['spec'].get('age_group', ''))
    if t == 'LENS' or '镜片' in cat:
        return 'LENS'
    if t == 'OTHER':
        return 'OTHER'
    if any(k in hay for k in KW_NOT):
        return 'OTHER'
    if '儿童' in age or 'kid' in age.lower():
        return 'KIDS'
    if t == 'KIDS':
        return 'KIDS'
    if any(k in hay for k in KW_KIDS):
        return 'KIDS'
    if t == 'SUNGLASSES':
        return 'SUNGLASSES'
    if any(k in hay for k in KW_SUN):
        return 'SUNGLASSES'
    if t == 'SPORTS':
        return 'SPORTS'
    if any(k in hay for k in KW_SPORT):
        return 'SPORTS'
    if t == 'READING':
        return 'READING'
    if any(k in hay for k in KW_READ):
        return 'READING'
    if t == 'FRAME' or cat == '镜框' or cat.upper() == 'FRAME':
        return 'FRAME'
    return 'OTHER'


def accepts(p, age, typ):
    k = kind(p)
    if k not in TRYABLE:
        return False
    if typ == 'children':
        age = 'children'
    if age == 'children' and k != 'KIDS':
        return False
    if age in ('adult', 'elder') and k == 'KIDS':
        return False
    if typ == 'sunglasses':
        return k == 'SUNGLASSES'
    if typ == 'myopia':
        return k not in ('SUNGLASSES', 'READING')
    if typ == 'children':
        return k == 'KIDS'
    if typ == 'swimming':
        return k == 'SPORTS'
    if typ == 'reading':
        return k == 'READING'
    if typ == '':
        return True
    return False


def old_is_frame(p):
    """旧实现判据：type==FRAME || type 含 frame || category==镜框（无人群/镜种过滤）"""
    t, cat = p['type'], p['cat']
    return t == 'FRAME' or 'FRAME' in t or cat == '镜框'


def main():
    path = sys.argv[1] if len(sys.argv) > 1 else '_products.tsv'
    rows = load(path)
    print('商品总数（ACTIVE）:', len(rows))

    print('\n=== 改前（旧 isFrame 判据）===')
    old = [p for p in rows if old_is_frame(p)]
    print('  进入候选池 %d 件' % len(old))
    by_kind = {}
    for p in old:
        by_kind.setdefault(kind(p), []).append(p)
    for k, ps in sorted(by_kind.items()):
        print('    %-10s %d 件: %s' % (k, len(ps), ', '.join(x['name'] for x in ps[:6])))

    print('\n=== 改后：按已选条件过滤 ===')
    combos = [('adult', 'myopia', '成人 + 近视镜'), ('adult', 'sunglasses', '成人 + 太阳镜'),
              ('children', 'children', '儿童 + 儿童镜'), ('children', 'sunglasses', '儿童 + 太阳镜'),
              ('elder', 'reading', '老人 + 老花镜'), ('adult', 'swimming', '成人 + 泳镜')]
    for age, typ, label in combos:
        hit = [p for p in rows if accepts(p, age, typ)]
        kinds = sorted(set(kind(p) for p in hit))
        print('  %-14s -> %2d 件  品类=%s' % (label, len(hit), ','.join(kinds) or '无'))


if __name__ == '__main__':
    main()

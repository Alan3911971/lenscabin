# -*- coding: utf-8 -*-
"""对照 before/after 两份测量，断言：
   1) 目标按钮的 border-radius 已落到台上标准值，font-weight 已到 650
   2) height / padding / margin / display / font-size / background / color 一律没变
"""
import json, sys

EXPECT_R = {}   # 由 _btnpatch.py 的 PLAN 决定


def load(tag):
    d = json.load(open('_btn_%s.json' % tag, encoding='utf-8'))
    out = {}
    for p, v in d.items():
        for it in v['items']:
            k = (p, it['tag'], it['cls'], it['id'], round(it['w']), round(it['h']), it['txt'])
            it['_page']=p
            out[k] = it
    return out


def radius_for(h):
    for lim, r in ((42, '14px'), (38, '12px'), (34, '11px'), (30, '10px'),
                   (26, '9px'), (22, '7px')):
        if h >= lim:
            return r
    return None


# 需要改 button 的判定：非圆形、非指示器
def should_change(it):
    if it['w'] == it['h'] and ('50%' in it['radius'] or it['radius'].startswith('999')):
        return False        # 圆形图标按钮
    if it['h'] <= 5:
        return False        # 轮播指示条
    if it['txt'] in ('X', '✕'):
        return False        # 关闭叉
    if it['cls'].strip() in ('',) and it['h'] == 40 and it['w'] == 40:
        return False
    # Tab：导航用下划线指示器的不动
    if 'ts-tab' in it['cls'] or it['cls'].strip() in ('login-tab', 'login-tab active'):
        return False
    if 'tab-btn' in it['cls'] and it['txt'] in ('男', '女'):
        return False
    # tryon.html = 门店触摸屏 kiosk 页，本轮有意保持其自有控件语言
    if it['_page'] == 'tryon':
        return False
    # 纯图标链接：既无底色也无描边 —— 改圆角不可见，不算按钮
    if (it['bg'] in ('rgba(0, 0, 0, 0)', 'transparent') and it['bw'] == '0px'
            and it['w'] <= 48):
        return False
    return True


FROZEN = ['h', 'w', 'pad', 'mar', 'fs', 'disp', 'bg', 'color', 'ls', 'trans']

if __name__ == '__main__':
    a, b = load('before'), load('after')
    print('%d -> %d 个元素' % (len(a), len(b)))
    changed = fixed = frozen_bad = miss_radius = miss_fw = 0
    detail = []
    for k, it in sorted(b.items()):
        old = a.get(k)
        if old is None:
            continue
        diffs = [f for f in FROZEN if str(old.get(f)) != str(it.get(f))]
        if diffs:
            frozen_bad += 1
            detail.append('  !! 冻结项被改动 %s %s: %s' % (
                k[0], k[2][:26], ','.join('%s %s->%s' % (d, old[d], it[d]) for d in diffs)))
        if not should_change(it):
            if old['radius'] != it['radius'] or old['fw'] != it['fw']:
                detail.append('  !! 应保持不变却被改 %s %s: %s->%s fw %s->%s'
                              % (k[0], k[2][:26], old['radius'], it['radius'], old['fw'], it['fw']))
                frozen_bad += 1
            continue
        want = radius_for(it['h'])
        if want is None:
            continue
        if old['radius'] != it['radius']:
            changed += 1
        if it['radius'] != want:
            miss_radius += 1
            detail.append('  ~  圆角未达标 %-14s %-24s h=%-3d 现=%-6s 应=%s'
                          % (k[0], k[2][:24], it['h'], it['radius'], want))
        if it['fw'] != '650':
            miss_fw += 1
            detail.append('  ~  字重未达标 %-14s %-24s h=%-3d fw=%s'
                          % (k[0], k[2][:24], it['h'], it['fw']))
    print()
    for d in detail[:40]:
        print(d)
    print()
    print('圆角发生变化的按钮数：%d' % changed)
    print('仍未达标的圆角：%d' % miss_radius)
    print('仍未达标的字重：%d' % miss_fw)
    print('冻结项被改动（必须为 0）：%d' % frozen_bad)

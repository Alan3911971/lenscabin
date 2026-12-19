#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""发版门禁 3e：单元测试棘轮（2026-11-11）。

为什么不是简单的「mvn test 退出码非 0 就 FAIL」：
  实测全仓 518 用例里有 65 条历史失效（MockMvc 路径 404、Spring 上下文加载失败、
  token 长度断言过期），分布在 mod-site-api 与 mod-admin。按 FAIL>0 直接拒绝会把发版
  永久卡死，而「全部忽略」又等于没接。故采用棘轮：允许 scripts/test-baseline.txt
  里已登记的失败，任何「新出现的失败」或「报告缺失 / 过期 / 检查器异常」一律否决。
  修好一条就从基线删一行，门禁自动收紧，不允许回退。

用法：python3 scripts/check-test-gate.py --root <项目根> [--baseline <文件>]
退出码：0 = 通过；1 = 否决发版
"""
import argparse
import glob
import os
import sys
import time
import xml.etree.ElementTree as ET


def read_baseline(path):
    out = set()
    if not os.path.isfile(path):
        return out
    with open(path, encoding='utf-8') as f:
        for line in f:
            s = line.strip()
            if s and not s.startswith('#'):
                out.add(s)
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--root', default='.')
    ap.add_argument('--baseline', default=None)
    ap.add_argument('--max-age-hours', type=float, default=24.0)
    args = ap.parse_args()
    root = os.path.abspath(args.root)
    baseline_path = args.baseline or os.path.join(root, 'scripts', 'test-baseline.txt')

    try:
        reports = sorted(glob.glob(os.path.join(root, '*', 'target',
                                                'surefire-reports', 'TEST-*.xml')))
        if not reports:
            print('FAIL no-report|未找到任何 surefire 报告，说明测试根本没跑')
            print('RESULT DENY 报告缺失，不能当作通过')
            return 1

        newest = max(os.path.getmtime(p) for p in reports)
        age_h = (time.time() - newest) / 3600.0
        if age_h > args.max_age_hours:
            print('FAIL stale-report|最新报告距今 %.1f 小时（上限 %.1f），发版前需重跑 mvn test'
                  % (age_h, args.max_age_hours))
            print('RESULT DENY 报告过期')
            return 1

        total = 0
        bad = {}
        for p in reports:
            tree = ET.parse(p)
            for tc in tree.getroot().iter('testcase'):
                total += 1
                node = tc.find('failure')
                if node is None:
                    node = tc.find('error')
                if node is None:
                    continue
                key = '%s#%s' % (tc.get('classname', '?'), tc.get('name', '?'))
                lines = (node.get('message') or '').splitlines()
                bad[key] = (node.tag, lines[0][:120] if lines else '')

        baseline = read_baseline(baseline_path)
        new_bad = sorted(set(bad) - baseline)
        fixed = sorted(baseline - set(bad))
        print('SUMMARY tests=%d reports=%d bad=%d baseline=%d new=%d fixed=%d age=%.2fh'
              % (total, len(reports), len(bad), len(baseline), len(new_bad), len(fixed), age_h))

        for k in new_bad:
            tag, msg = bad[k]
            print('FAIL %s|%s|%s' % (k, tag, msg))
        for k in fixed:
            print('FIXED %s' % k)

        if new_bad:
            print('RESULT DENY 新增 %d 条失败，禁止发版' % len(new_bad))
            return 1
        if fixed:
            print('RESULT PASS 但基线可收紧：%d 条已修好，请从 %s 删除对应行'
                  % (len(fixed), baseline_path))
        else:
            print('RESULT PASS 基线内 %d 条存量失败（不阻断，仍需修复）' % len(bad))
        return 0
    except Exception as e:
        print('FAIL checker-error|%s: %s' % (type(e).__name__, e))
        print('RESULT DENY 检查器异常，不能当作通过')
        return 1


if __name__ == '__main__':
    sys.exit(main())

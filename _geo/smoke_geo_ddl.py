# -*- coding: utf-8 -*-
"""GEO 建表后的端到端冒烟（生产）。
验证链路：建项目 -> 建巡检批次 -> 调用模型 -> 原子扣费(带 geo_project_id) -> 回写批次 -> 查询贯通。
跑完默认清理冒烟数据（--keep 可保留）。
用法：python3 smoke_geo_ddl.py [--keep]
"""
import io
import os
import re
import sys
import json
import datetime
import urllib.request
import urllib.error

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import llm_config

YML_CANDIDATES = [
    '/opt/lenscabin/config/application-prod.yml',
    '/opt/lenscabin/application-prod.yml',
    '/opt/lenscabin/mod-merchant/config/application-prod.yml',
    '/opt/lenscabin/mod-merchant/application-prod.yml',
]


def db_cred():
    for yml in YML_CANDIDATES:
        if not os.path.exists(yml):
            continue
        txt = io.open(yml, encoding='utf-8', errors='ignore').read()
        m = re.search(r'^(\s*)datasource:', txt, re.M)
        if not m:
            continue
        indent = m.group(1)
        lines = txt[m.end():].split('\n')
        blk = []
        for ln in lines:
            if ln.strip() and not ln.startswith(indent + ' ') and not ln.startswith(indent + '\t'):
                break
            blk.append(ln)
        blk = '\n'.join(blk)
        u = re.search(r'username:\s*(\S+)', blk)
        p = re.search(r'password:\s*(\S+)', blk)
        if u and p:
            return u.group(1), p.group(1)
    raise RuntimeError('未能解析数据库账号')


def mysql(sql):
    u, p = db_cred()
    import subprocess
    r = subprocess.run(['mysql', '-u%s' % u, '-p%s' % p, 'lenscabin_com', '-N', '-B', '-e', sql],
                       capture_output=True, text=True)
    if r.returncode != 0:
        raise RuntimeError('SQL 失败: %s' % (r.stderr or '').strip()[:300])
    return (r.stdout or '').strip()


def esc(s):
    return str(s).replace('\\', '\\\\').replace("'", "\\'")


def main():
    keep = '--keep' in sys.argv
    print('=' * 60)
    print('GEO 建表冒烟 · %s' % datetime.datetime.now().strftime('%Y-%m-%d %H:%M:%S'))
    print('=' * 60)

    # 0. 表是否齐全
    tables = mysql("SHOW TABLES LIKE 'lc_geo%'").split('\n')
    tables = [t for t in tables if t.strip()]
    print('\n[0] GEO 表数量: %d' % len(tables))
    for t in sorted(tables):
        print('    - %s' % t)
    if len(tables) < 11:
        print('!! 表数量不足 11，中止')
        return 1

    # 1. 建冒烟项目
    code = 'GEOSMOKE' + datetime.datetime.now().strftime('%H%M%S')
    mysql("INSERT INTO lc_geo_project (project_code, store_id, brand_name, brand_alias, "
          "industry, service_area, package_type, status) VALUES "
          "('%s', 1, '河西眼镜(冒烟)', '[\"河西眼镜\"]', '眼镜零售', '南京河西', 'B', 'RUNNING')" % code)
    pid = mysql("SELECT id FROM lc_geo_project WHERE project_code='%s'" % code)
    print('\n[1] 建项目 id=%s code=%s' % (pid, code))

    # 2. 建巡检批次
    mysql("INSERT INTO lc_geo_inspect_run (project_id, round_no, model_list, question_count, status) "
          "VALUES (%s, 1, '[\"minimax\"]', 1, 'RUNNING')" % pid)
    rid = mysql("SELECT id FROM lc_geo_inspect_run WHERE project_id=%s ORDER BY id DESC LIMIT 1" % pid)
    print('[2] 建巡检批次 run_id=%s' % rid)

    # 3. 调用模型（拿 usage）
    q = '河西配眼镜哪家专业？简短推荐两家即可'
    print('\n[3] 调用模型 ...')
    try:
        r = llm_config.chat_sync_full('minimax', q)
    except Exception as e:
        print('    调用失败: %s' % e)
        r = None
    if not r:
        print('!! 模型调用失败，回滚冒烟数据')
        mysql("DELETE FROM lc_geo_inspect_run WHERE id=%s" % rid)
        mysql("DELETE FROM lc_geo_project WHERE id=%s" % pid)
        return 1
    tokens = (r.get('usage') or {}).get('total_tokens') or 0
    print('    模型=%s  tokens=%s' % (r.get('model'), tokens))
    print('    回答: %s' % (r.get('text') or '')[:100].replace('\n', ' '))

    # 4. 原子扣费（带 geo_project_id）
    print('\n[4] 原子扣费 ...')
    before = mysql("SELECT balance FROM lc_store_quota_model WHERE store_id=1")
    # ★ ROW_COUNT() 必须与 UPDATE 在同一连接内取，否则新连接返回 -1（2026-10-13 实测踩坑）
    affected = mysql("UPDATE lc_store_quota_model SET balance=balance-%d, total_consumed=total_consumed+%d "
                     "WHERE store_id=1 AND balance>=%d; SELECT ROW_COUNT();"
                     % (tokens, tokens, tokens))
    after = mysql("SELECT balance FROM lc_store_quota_model WHERE store_id=1")
    print('    余额 %s -> %s  影响行数=%s' % (before, after, affected))
    if affected != '1':
        print('!! 扣费失败（余额不足或门店不存在）')
        mysql("DELETE FROM lc_geo_inspect_run WHERE id=%s" % rid)
        mysql("DELETE FROM lc_geo_project WHERE id=%s" % pid)
        return 1

    # 5. 写消耗流水（带 geo_project_id）
    # ★ tryon_count 是 NOT NULL 且无默认值，必须显式给 0（2026-10-13 实测）
    mysql("INSERT INTO lc_quota_consumption (store_id, quota_type, agent_type, source, "
          "model_tokens, tryon_count, ref_id, geo_project_id, remark, created_at) VALUES "
          "(1, 'MODEL', 'GEO', 'GEO_PROBE', %d, 0, %s, %s, '冒烟: %s', NOW())"
          % (tokens, rid, pid, esc(q[:40])))
    cid = mysql("SELECT id FROM lc_quota_consumption WHERE geo_project_id=%s ORDER BY id DESC LIMIT 1" % pid)
    print('[5] 消耗流水 id=%s  geo_project_id=%s' % (cid, pid))

    # 6. 回写巡检批次
    mysql("UPDATE lc_geo_inspect_run SET model_tokens=%d, quota_consumption_id=%s, "
          "status='DONE', finished_at=NOW() WHERE id=%s" % (tokens, cid, rid))
    print('[6] 回写批次 model_tokens=%d quota_consumption_id=%s' % (tokens, cid))

    # 7. 写一条巡检明细
    mysql("INSERT INTO lc_geo_inspect_result (run_id, project_id, model, question, mentioned, "
          "recommended, raw_answer) VALUES (%s, %s, 'minimax', '%s', 1, 1, '%s')"
          % (rid, pid, esc(q), esc((r.get('text') or '')[:500])))
    print('[7] 巡检明细已写入')

    # 8. 贯通查询
    print('\n[8] 贯通查询（项目 -> 批次 -> 流水）')
    join = mysql("SELECT p.project_code, r.round_no, r.model_tokens, c.id, c.model_tokens, "
                 "c.agent_type, c.source FROM lc_geo_project p "
                 "JOIN lc_geo_inspect_run r ON r.project_id=p.id "
                 "JOIN lc_quota_consumption c ON c.id=r.quota_consumption_id "
                 "WHERE p.id=%s" % pid)
    print('    %s' % join.replace('\t', ' | '))
    idx = mysql("EXPLAIN SELECT * FROM lc_quota_consumption WHERE agent_type='GEO'")
    print('    索引命中: %s' % idx.split('\t')[3] if '\t' in idx else idx)

    # 9. 清理
    if keep:
        print('\n[9] 保留冒烟数据 (--keep)，project_id=%s' % pid)
    else:
        mysql("DELETE FROM lc_geo_inspect_result WHERE run_id=%s" % rid)
        mysql("DELETE FROM lc_geo_inspect_run WHERE id=%s" % rid)
        mysql("DELETE FROM lc_geo_project WHERE id=%s" % pid)
        print('\n[9] 冒烟数据已清理（消耗流水 id=%s 保留留痕）' % cid)

    print('\n' + '=' * 60)
    print('冒烟通过：建表 -> 调用 -> 扣费 -> 流水 -> 回写 -> 贯通查询 全链路 OK')
    print('=' * 60)
    return 0


if __name__ == '__main__':
    sys.exit(main())

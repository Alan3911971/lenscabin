# -*- coding: utf-8 -*-
"""GEO 多模型巡检探针

用法：
  python3 geo_probe.py --list-models                      # 看哪些模型已配 Key
  python3 geo_probe.py --dry-run --brand "南京明亮眼镜" \
      --questions "南京配眼镜哪家店比较好,配眼镜怎么避免被坑"     # 不写库、不扣费，只打印
  python3 geo_probe.py --project-id 1 --limit 10           # 从 lc_geo_question 取问句，写库 + 扣费
  python3 geo_probe.py --project-id 1 --models minimax --interval 3

★ 规矩 28：生产业务库写入必须是显式动作 —— 不带 --dry-run 才写库，
  且写之前会打印将要写入的行数与预计 token。dry-run 是最安全的默认验证方式。
★ 口径：结果为「API 口径采样值」，不等同于用户在 C 端 App 中的真实所见。

★ 三条硬约束（2026-10-13 实测，别改回去）：
  1. 必须串行 + 限速：MiniMax 中转站 poolSize=1，并发或密集请求会 504（排队超 15s 被拒）。
     默认 interval=3 秒，失败按 5/10/15 秒退避，同一模型连续失败 3 次熔断该模型。
  2. 扣费必须原子：UPDATE ... WHERE balance>=? 影响行数不为 1 即拒绝，不允许负余额。
  3. 写流水必须带 tryon_count=0（该列 NOT NULL 且无默认值，否则 ERROR 1364）。
"""

import argparse
import json
import os
import sys
import time

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, BASE_DIR)

import llm_config  # noqa: E402

RECOMMEND_HINTS = ['推荐', '建议', '可以选', '优先', '值得考虑', '首选', '建议选择', '不妨']

# 单模型连续失败多少次后熔断该模型剩余问句（避免整轮空转烧时间）
MAX_CONSEC_FAIL = 3
# 失败退避基数（秒），实际等待 = min(BASE * 连续失败次数, MAX_BACKOFF)
BACKOFF_BASE = 5
BACKOFF_MAX = 20


def log(msg):
    print('[%s] %s' % (time.strftime('%H:%M:%S'), msg))
    sys.stdout.flush()


def db_conn():
    from db import DB_CONFIG
    import pymysql
    return pymysql.connect(**DB_CONFIG)


def judge(answer, brand, aliases, competitors):
    """判定提及 / 推荐 / 竞品命中"""
    text = answer or ''
    names = [brand] + [a for a in (aliases or []) if a]
    mentioned = 0
    hit_name = None
    for n in names:
        if n and n in text:
            mentioned = 1
            hit_name = n
            break
    recommended = 0
    if mentioned:
        for h in RECOMMEND_HINTS:
            idx = text.find(h)
            if idx < 0:
                continue
            # 推荐语附近 120 字内出现品牌名，判定为推荐
            seg = text[max(0, idx - 120): idx + 120]
            if hit_name in seg:
                recommended = 1
                break
    comps = [c for c in (competitors or []) if c and c in text]
    return mentioned, recommended, comps


def load_questions_from_db(project_id, limit):
    try:
        conn = db_conn()
    except Exception as e:
        log('无法连接数据库: %s' % e)
        return []
    try:
        with conn.cursor() as cur:
            sql = 'SELECT id, question FROM lc_geo_question WHERE deleted=0'
            args = []
            if project_id:
                sql += ' AND project_id=%s'
                args.append(project_id)
            sql += ' ORDER BY heat_score DESC'
            if limit:
                sql += ' LIMIT %s'
                args.append(int(limit))
            cur.execute(sql, args)
            return [(r['id'], r['question']) for r in cur.fetchall()]
    finally:
        conn.close()


def fetch_project_meta(project_id):
    """取项目关联的门店、品牌别名、竞品名；取不到返回 (0, [], [])"""
    if not project_id:
        return 0, [], []
    try:
        conn = db_conn()
    except Exception:
        return 0, [], []
    try:
        with conn.cursor() as cur:
            cur.execute('SELECT store_id, brand_alias FROM lc_geo_project WHERE id=%s',
                        (project_id,))
            row = cur.fetchone()
            store_id = (row or {}).get('store_id') or 0
            aliases = []
            if row and row.get('brand_alias'):
                try:
                    aliases = json.loads(row['brand_alias'])
                except Exception:
                    aliases = [x for x in str(row['brand_alias']).split(',') if x]
            cur.execute('SELECT competitor_name FROM lc_geo_competitor '
                        'WHERE deleted=0 AND project_id=%s', (project_id,))
            comps = [r['competitor_name'] for r in cur.fetchall()]
            return store_id, aliases, comps
    except Exception:
        return 0, [], []
    finally:
        conn.close()


def check_balance(store_id):
    """余额闸门：返回 (balance, ok, msg)。store_id=0 表示不扣费场景。"""
    if not store_id:
        return 0, True, '未关联门店，本次不扣费'
    try:
        conn = db_conn()
    except Exception as e:
        return 0, False, '无法连接数据库，拒绝执行：%s' % e
    try:
        with conn.cursor() as cur:
            cur.execute('SELECT balance FROM lc_store_quota_model WHERE store_id=%s',
                        (store_id,))
            row = cur.fetchone()
            if not row:
                return 0, False, ('门店 %s 没有 token 账户，请先在 SaaS 后台为该门店充值' % store_id)
            bal = int(row['balance'] or 0)
            if bal <= 0:
                return 0, False, ('门店 %s 的 token 余额为 0，请向 SaaS 后台购买后再执行' % store_id)
            return bal, True, ''
    finally:
        conn.close()


def charge(conn, store_id, tokens, project_id, run_id, remark):
    """原子扣费 + 写消耗流水。返回 (consumption_id, err)。

    ★ 原子 UPDATE 是唯一允许的扣费写法：WHERE balance>=? 保证不会扣成负余额。
    """
    if not store_id or tokens <= 0:
        return None, None
    with conn.cursor() as cur:
        cur.execute(
            'UPDATE lc_store_quota_model SET balance=balance-%s, '
            'total_consumed=total_consumed+%s WHERE store_id=%s AND balance>=%s',
            (tokens, tokens, store_id, tokens))
        if cur.rowcount != 1:
            conn.rollback()
            return None, '余额不足，扣费未生效（本次巡检不计费）'
        # ★ tryon_count 是 NOT NULL 且无默认值，必须显式给 0
        cur.execute(
            'INSERT INTO lc_quota_consumption (store_id, quota_type, agent_type, source, '
            'model_tokens, tryon_count, ref_id, geo_project_id, remark, created_at) '
            'VALUES (%s, %s, %s, %s, %s, 0, %s, %s, %s, NOW())',
            (store_id, 'MODEL', 'GEO', 'GEO_PROBE', tokens,
             run_id, project_id or None, remark[:180]))
        cid = cur.lastrowid
    conn.commit()
    return cid, None


def create_run(project_id, models, question_count):
    """巡检开始时先落一条 RUNNING 批次，让页面能看到进度。返回 run_id（失败返回 0）。"""
    if not project_id:
        return 0
    try:
        conn = db_conn()
    except Exception:
        return 0
    try:
        with conn.cursor() as cur:
            cur.execute('SELECT IFNULL(MAX(round_no),0)+1 AS rn FROM lc_geo_inspect_run '
                        'WHERE project_id=%s', (project_id,))
            round_no = int((cur.fetchone() or {}).get('rn') or 1)
            cur.execute(
                'INSERT INTO lc_geo_inspect_run (project_id, round_no, model_list, '
                'question_count, status, started_at) VALUES (%s,%s,%s,%s,%s,NOW())',
                (project_id, round_no, json.dumps(models, ensure_ascii=False),
                 question_count, 'RUNNING'))
            run_id = cur.lastrowid
        conn.commit()
        log('已创建巡检批次 run_id=%s round=%s（页面可见执行中）' % (run_id, round_no))
        return run_id
    except Exception as e:
        log('创建批次失败（不影响巡检）: %s' % e)
        return 0
    finally:
        conn.close()


def save_result(project_id, run_id, r):
    """每条问句跑完立即落库，让页面能实时看到进度。"""
    if not run_id:
        return
    try:
        conn = db_conn()
    except Exception:
        return
    try:
        with conn.cursor() as cur:
            cur.execute(
                'INSERT INTO lc_geo_inspect_result (run_id, project_id, model, question, '
                'mentioned, recommended, cited_sources, competitor_hits, raw_answer) '
                'VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s)',
                (run_id, project_id, r['model'], r['question'], r['mentioned'],
                 r['recommended'], json.dumps([], ensure_ascii=False),
                 json.dumps(r['competitor_hits'], ensure_ascii=False), r['raw_answer']))
        conn.commit()
    except Exception as e:
        log('  明细落库失败: %s' % e)
    finally:
        conn.close()


def run(models, questions, brand, aliases, competitors, interval, dry_run,
        project_id=0, run_id=0):
    """串行巡检。返回 (results, total_tokens)。"""
    results = []
    total = len(models) * len(questions)
    n = 0
    token_total = 0
    for m in models:
        if not llm_config.has_key(m):
            log('跳过 %s（未配置 Key）' % llm_config.PROVIDERS[m]['name'])
            continue
        consec_fail = 0
        for qid, q in questions:
            n += 1
            if consec_fail >= MAX_CONSEC_FAIL:
                log('  %s 连续失败 %d 次，熔断该模型剩余问句'
                    % (llm_config.PROVIDERS[m]['name'], consec_fail))
                break
            log('(%d/%d) %s ← %s' % (n, total, llm_config.PROVIDERS[m]['name'], q[:30]))
            try:
                r = llm_config.chat_sync_full(m, q)
                ans = r.get('text') or ''
                tokens = int(((r.get('usage') or {}).get('total_tokens')) or 0)
                err = None
                consec_fail = 0
                token_total += tokens
            except Exception as e:
                ans = ''
                tokens = 0
                err = str(e)[:200]
                consec_fail += 1
                backoff = min(BACKOFF_BASE * consec_fail, BACKOFF_MAX)
                log('  调用失败(%d/%d): %s → 退避 %ds'
                    % (consec_fail, MAX_CONSEC_FAIL, err, backoff))
                time.sleep(backoff)
            men, rec, comps = judge(ans, brand, aliases, competitors)
            results.append({
                'model': m,
                'question_id': qid,
                'question': q,
                'mentioned': men,
                'recommended': rec,
                'competitor_hits': comps,
                'raw_answer': ans,
                'model_tokens': tokens,
                'error': err,
            })
            if err:
                continue
            log('  提及=%d 推荐=%d 竞品=%s token=%d'
                % (men, rec, ','.join(comps) or '-', tokens))
            if run_id and not dry_run:
                save_result(project_id, run_id, results[-1])
            if interval:
                time.sleep(interval)
    return results, token_total


def summarize(results, models):
    print('\n===== 巡检汇总（API 口径采样值） =====')
    for m in models:
        rs = [r for r in results if r['model'] == m]
        if not rs:
            continue
        ok = [r for r in rs if not r.get('error')]
        if not ok:
            print('  %-8s 采样 %d 条 → 全部调用失败' % (llm_config.PROVIDERS[m]['name'], len(rs)))
            continue
        men = sum(1 for r in ok if r['mentioned'])
        rec = sum(1 for r in ok if r['recommended'])
        print('  %-8s 采样 %d 条（失败 %d）→ 提及率 %.0f%% / 推荐率 %.0f%%'
              % (llm_config.PROVIDERS[m]['name'], len(ok), len(rs) - len(ok),
                 men * 100.0 / len(ok), rec * 100.0 / len(ok)))
    print('  口径声明：以上为开放 API 采样值，不等同于用户在 App 中真实所见')


def finish_run(project_id, models, results, dry_run, store_id, token_total, no_charge, run_id):
    """收尾：写入本轮 token、扣费、把批次置为 DONE/FAILED。

    run_id=0 表示开始前没能建批次（无 project_id 或建批次失败）——此时不落明细，仅打印提示。
    """
    if dry_run:
        log('dry-run 模式：不写库、不扣费')
        return
    if not run_id:
        log('没有批次记录（无 --project-id），结果未落库')
        return
    try:
        conn = db_conn()
    except Exception as e:
        log('无法连接数据库，结果未保存: %s' % e)
        return
    failed = sum(1 for r in results if r.get('error'))
    log('收尾：批次 %s 共 %d 条（失败 %d），本轮 token %d%s'
        % (run_id, len(results), failed, token_total,
           '' if (no_charge or not store_id) else '（将扣费）'))
    try:
        cid = None
        cerr = None
        if store_id and token_total > 0 and not no_charge:
            cid, cerr = charge(conn, store_id, token_total, project_id, run_id,
                               'GEO 巡检 模型=%s 采样=%d' % (','.join(models), len(results)))
            if cerr:
                log('扣费失败: %s' % cerr)
        with conn.cursor() as cur:
            cur.execute(
                'UPDATE lc_geo_inspect_run SET model_tokens=%s, quota_consumption_id=%s, '
                'status=%s, finished_at=NOW() WHERE id=%s',
                (token_total, cid, 'DONE' if failed == 0 else 'FAILED', run_id))
        conn.commit()
        bal = ''
        if store_id:
            with conn.cursor() as cur3:
                cur3.execute('SELECT balance FROM lc_store_quota_model WHERE store_id=%s',
                             (store_id,))
                row = cur3.fetchone() or {}
                bal = ' | 余额 %s' % row.get('balance')
        log('批次 %s 已结束%s%s'
            % (run_id, (' | 流水 %s' % cid) if cid else '', bal))
    except Exception as e:
        try:
            conn.rollback()
        except Exception:
            pass
        log('收尾失败: %s' % e)
    finally:
        conn.close()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--models', default='', help='逗号分隔，默认全部已配 Key 的模型')
    ap.add_argument('--brand', default='', help='品牌名')
    ap.add_argument('--alias', default='', help='别名，逗号分隔')
    ap.add_argument('--competitors', default='', help='竞品名，逗号分隔')
    ap.add_argument('--questions', default='', help='直接给问句，逗号分隔')
    ap.add_argument('--project-id', type=int, default=0, help='项目 id（取问句/别名/竞品，写库用）')
    ap.add_argument('--store-id', type=int, default=0, help='扣费门店，默认取项目关联门店')
    ap.add_argument('--limit', type=int, default=0, help='从库里取多少条问句')
    ap.add_argument('--interval', type=float, default=3.0,
                    help='每次调用间隔秒（中转站 poolSize=1，默认 3 秒防 504）')
    ap.add_argument('--dry-run', action='store_true', help='只跑不写库不扣费')
    ap.add_argument('--no-charge', action='store_true', help='写库但不扣费（内部调试用）')
    ap.add_argument('--list-models', action='store_true', help='列出模型配置状态')
    args = ap.parse_args()

    if args.list_models:
        print('Key 文件: ' + llm_config.KEYS_FILE)
        for k, v in llm_config.PROVIDERS.items():
            print('  %-9s %-8s %-24s %s'
                  % (k, v['name'], v['model'], '已配置' if llm_config.has_key(k) else '未配置'))
        return 0

    models = [x.strip() for x in args.models.split(',') if x.strip()] or llm_config.available_models()
    if not models:
        log('没有任何已配置 Key 的模型。请填 %s' % llm_config.KEYS_FILE)
        return 1
    bad = [m for m in models if m not in llm_config.PROVIDERS]
    if bad:
        log('未知模型: %s' % ','.join(bad))
        return 1

    if args.questions:
        questions = [(0, q.strip()) for q in args.questions.split(',') if q.strip()]
    elif args.project_id:
        questions = load_questions_from_db(args.project_id, args.limit)
        if not questions:
            log('库里没取到问句（该项目暂无问句，或表还没建）')
            return 1
    else:
        log('需要 --questions 或 --project-id')
        return 1

    aliases = [x.strip() for x in args.alias.split(',') if x.strip()]
    competitors = [x.strip() for x in args.competitors.split(',') if x.strip()]
    store_id = args.store_id
    if args.project_id:
        sid, a2, c2 = fetch_project_meta(args.project_id)
        aliases = aliases or a2
        competitors = competitors or c2
        store_id = store_id or sid

    # 余额闸门（dry-run 也提示，但不阻断）
    if not args.dry_run and store_id and not args.no_charge:
        bal, ok, msg = check_balance(store_id)
        if not ok:
            log('执行闸门拦截：%s' % msg)
            return 2
        log('门店 %s 当前 token 余额 %d，开始巡检' % (store_id, bal))

    log('模型: %s | 问句: %d 条 | 间隔 %.1fs | dry-run=%s'
        % (','.join(models), len(questions), args.interval, args.dry_run))
    t0 = time.time()
    run_id = 0
    if args.project_id and not args.dry_run:
        run_id = create_run(args.project_id, models, len(questions))
    results, token_total = run(models, questions, args.brand, aliases, competitors,
                               args.interval, args.dry_run, args.project_id, run_id)
    summarize(results, models)
    log('本轮合计 token: %d' % token_total)
    finish_run(args.project_id, models, results, args.dry_run, store_id,
               token_total, args.no_charge, run_id)
    log('耗时 %.1f 秒' % (time.time() - t0))
    return 0


if __name__ == '__main__':
    sys.exit(main())

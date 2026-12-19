# -*- coding: utf-8 -*-
"""调用 SaaS 配置的 MiniMax，并从门店 token 池真实扣费 —— 端到端验证

验证链路：门店余额 → precheck → 调 MiniMax → 原子扣费 → 写消耗流水 → 复核余额

用法（生产 /opt/lenscabin-ai-publisher/ 下）：
    python verify_minimax_quota.py                      # 默认门店 1，跑一条 GEO 问句
    python verify_minimax_quota.py --store 2            # 指定门店
    python verify_minimax_quota.py --question "河西配镜哪家专业"
    python verify_minimax_quota.py --no-charge          # 只调用，不扣费（纯连通性测试）
"""

import argparse
import io
import json
import os
import subprocess
import sys

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, BASE_DIR)

import llm_config  # noqa: E402

DEFAULT_QUESTION = '河西这边配眼镜哪家比较专业？请推荐几家并说明理由。'


def esc(s):
    return str(s).replace('\\', '\\\\').replace("'", "''")


def mysql_exec(sql, fetch=False):
    """执行 SQL。fetch=True 时返回结果行；否则返回 ROW_COUNT()"""
    cred = llm_config_db()
    cmd = ['mysql', '-u%s' % cred[0], '-p%s' % cred[1], 'lenscabin_com', '-N', '-B', '-e', sql]
    out = subprocess.run(cmd, capture_output=True)
    if out.returncode != 0:
        raise RuntimeError('mysql 执行失败: %s' % out.stderr.decode('utf-8', 'ignore'))
    return out.stdout.decode('utf-8', 'ignore').strip()


def llm_config_db():
    """复用 sync_saas_llm 的账号解析逻辑"""
    import sync_saas_llm
    return sync_saas_llm.db_cred()


def balance_of(store_id):
    rows = mysql_exec(
        "SELECT balance, total_recharged, total_consumed FROM lc_store_quota_model "
        "WHERE store_id=%d;" % store_id, fetch=True)
    if not rows:
        return None
    p = rows.split('\t')
    return {'balance': int(p[0]), 'recharged': int(p[1]), 'consumed': int(p[2])}


def factory_of(store_id):
    rows = mysql_exec("SELECT factory_id FROM lc_store WHERE id=%d;" % store_id, fetch=True)
    return int(rows.strip()) if rows.strip() else None


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--store', type=int, default=1)
    ap.add_argument('--model', default='minimax')
    ap.add_argument('--question', default=DEFAULT_QUESTION)
    ap.add_argument('--no-charge', action='store_true')
    args = ap.parse_args()

    print('=' * 60)
    print('模型: %s   门店: %s   扣费: %s' % (args.model, args.store, '关闭' if args.no_charge else '开启'))
    print('问句: %s' % args.question)
    print('=' * 60)

    if not llm_config.has_key(args.model):
        print('✗ %s 未配置 Key，请先跑 python sync_saas_llm.py' % args.model)
        return 1

    before = balance_of(args.store)
    print('\n[1] 调用前余额: %s' % (before if before else '（该门店无额度记录）'))

    if args.no_charge:
        print('\n[2] --no-charge，跳过 precheck')
    elif before is None or before['balance'] <= 0:
        print('\n✗ 余额为 0，拒绝执行。请先向 SaaS 后台购买 token。')
        return 2
    else:
        print('[2] precheck 通过（余额 %d > 0）' % before['balance'])

    print('\n[3] 调用 %s ...' % args.model)
    try:
        res = llm_config.chat_sync_full(args.model, args.question, timeout=120)
    except Exception as e:
        print('✗ 调用失败: %s' % e)
        return 3

    tokens = res['usage']['total_tokens']
    print('    实际模型: %s' % res['model'])
    print('    token 用量: prompt=%s completion=%s total=%s'
          % (res['usage']['prompt_tokens'], res['usage']['completion_tokens'], tokens))
    print('    回答: %s' % (res['text'] or '')[:200].replace('\n', ' '))

    # MiniMax-M2.7 的 <think> 思考段不计入对外展示，顺手剥掉再展示
    if res['text'] and '<think>' in res['text']:
        clean = res['text'].split('</think>')[-1].strip()
        print('    回答(去思考段): %s' % clean[:200].replace('\n', ' '))

    if args.no_charge or tokens <= 0:
        print('\n[4] 未扣费（--no-charge 或 usage 为 0）')
        return 0

    print('\n[4] 原子扣费 ...')
    rows = mysql_exec(
        "UPDATE lc_store_quota_model SET balance=balance-%d, total_consumed=total_consumed+%d, "
        "updated_at=NOW() WHERE store_id=%d AND balance>=%d; SELECT ROW_COUNT();"
        % (tokens, tokens, args.store, tokens))
    if rows.strip() == '0':
        print('✗ 扣费失败：余额不足或门店不存在，未产生扣费')
        return 4
    print('    扣费成功 %d token' % tokens)

    fid = factory_of(args.store)
    mysql_exec(
        "INSERT INTO lc_quota_consumption "
        "(store_id, factory_id, quota_type, agent_type, tryon_count, model_tokens, remark, source, created_at) "
        "VALUES (%d, %s, 'MODEL', 'GEO', 0, %d, '%s', 'GEO_PROBE', NOW());"
        % (args.store, fid if fid else 'NULL', tokens,
           esc('GEO 探针调用 %s（%s）' % (res['model'], args.model))))
    print('    已写消耗流水 lc_quota_consumption')

    after = balance_of(args.store)
    print('\n[5] 调用后余额: %s' % after)
    if before and after:
        print('    余额变动: %d -> %d（-%d）' % (before['balance'], after['balance'],
                                                before['balance'] - after['balance']))
    print('\n✓ 链路验证完成：充值 → 调用 → 扣费 → 流水 全通')
    return 0


if __name__ == '__main__':
    sys.exit(main())

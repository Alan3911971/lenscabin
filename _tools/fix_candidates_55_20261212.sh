#!/bin/bash
# 修复候选梯队：rank1=5.5（走后台供应商配置 key），rank2=5-pro（cand3 独立 key，已验证 518KB 出图）
# 背景：用户把后台供应商模型改成 doubao-seedream-5.5，候选 rank1 仍写 5-pro，
#       导致 configuredKey 匹配不到 → 回落 cand1（零授权 key）→ 401 Invalid credentials。
set -u
DB="mysql --defaults-file=/root/.my.cnf lenscabin_com"
TS=$(date +%Y%m%d_%H%M%S)
BK=/opt/lenscabin/backups/tryon_candidates_$TS.json

NEW='[{"order":1,"provider":"zhiyun","code":"doubao-seedream-5.5","keyRef":"","enabled":true,"verified":true},{"order":2,"provider":"zhiyun","code":"doubao-seedream-5-pro","keyRef":"tryon.zy.cand3.key","enabled":true,"verified":true},{"order":3,"provider":"zhiyun","code":"Doubao-seedream-4.0","keyRef":"tryon.zy.cand2.key","enabled":true,"verified":false},{"order":4,"provider":"zhiyun","code":"qwen-image-2.0-pro","keyRef":"tryon.zy.cand4.key","protocol":"qwen_chat","enabled":true,"verified":false},{"order":5,"provider":"zhiyun","code":"Doubao-seedream-5.0-lite","keyRef":"tryon.zy.cand5.key","enabled":true,"verified":false},{"order":6,"provider":"zhiyun","code":"Wan2.6-Image","keyRef":"tryon.zy.cand6.key","enabled":true,"verified":false},{"order":7,"provider":"volc","code":"doubao-seedream-4-5-251128","keyRef":"huoshan.ark_api_key","enabled":true,"verified":true},{"order":8,"provider":"volc","code":"doubao-seedream-4-0-250828","keyRef":"huoshan.ark_api_key","enabled":true,"verified":true},{"order":9,"provider":"volc","code":"doubao-seedream-5-0-260128","keyRef":"huoshan.ark_api_key","enabled":true,"verified":true},{"order":10,"provider":"volc","code":"doubao-seedream-5-0-pro-260628","keyRef":"huoshan.ark_api_key","enabled":true,"verified":true}]'

echo "===== 1. 备份当前值 ====="
$DB -N -r -s -e "SELECT config_value FROM lc_saas_config WHERE config_key='tryon.candidates.json';" > "$BK"
echo "  BACKUP=$BK ($(wc -c < "$BK") bytes)"

echo "===== 2. 写入 ====="
$DB -e "UPDATE lc_saas_config SET config_value='$NEW', updated_at=NOW() WHERE config_key='tryon.candidates.json';"
echo "  affected rows: $($DB -N -r -s -e "SELECT ROW_COUNT();" 2>/dev/null)"

echo "===== 3. 回读校验 ====="
$DB -N -r -s -e "SELECT config_value FROM lc_saas_config WHERE config_key='tryon.candidates.json';" > /tmp/cand_after.json
python3 - <<'PY'
import json
d = json.load(open('/tmp/cand_after.json', encoding='utf-8'))
print('  条目数:', len(d))
live = []
for c in d:
    ok = c.get('enabled') and c.get('verified')
    mark = 'ACTIVE' if ok else 'skip  '
    if ok and c.get('provider') in ('zhiyun', '', None):
        live.append(c)
    print('  %-6s order=%-2s %-26s %-11s keyRef=%s' % (mark, c.get('order'), c.get('code'), c.get('provider'), c.get('keyRef') or '(provider-config)'))
print('  --- 实际会执行的智云候选:', len(live), '条 ---')
for c in live:
    print('     ', c['code'], '|', c.get('keyRef') or 'provider-config')
PY
echo "  CONFIG_WRITE=DONE"

#!/bin/bash
# 生产业务流程跑通脚本（只读外部副作用：发布环节由蚁小二403兜底，不会真发出去）
BASE="http://127.0.0.1:18090/merchant/api/ai/pipeline"
CK="/tmp/lc2.txt"
J() { python -c "import sys,json;d=json.load(open('/tmp/r.json'));print(json.dumps(d,ensure_ascii=False)[:600])" 2>/dev/null || head -c 400 /tmp/r.json; }
call() { # method path [body]
  local m=$1 p=$2 b=$3
  if [ -n "$b" ]; then
    curl -s -b "$CK" -c "$CK" -X "$m" -H "Content-Type: application/json" -d "$b" "$BASE$p" -o /tmp/r.json
  else
    curl -s -b "$CK" -c "$CK" -X "$m" "$BASE$p" -o /tmp/r.json
  fi
  J
}
echo "=== $1 ==="

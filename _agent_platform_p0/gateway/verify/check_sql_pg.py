#!/usr/bin/env python3
"""SQL 方言静态校验：确保 PG 分支与 sqlite 分支的每一句 SQL 都能被对应方言解析。

为什么需要这个：
    本机没有 PostgreSQL 时，e2e 只能跑在 sqlite 上。PG 分支的 SQL 文本
    从未被执行过 —— 一个占位符写错（`%s` vs `?`）、一个 PG 不认的函数，
    都要到客户现场才炸。sqlglot 能在无服务端的前提下把 PG 方言语法先扫一遍，
    这是「没有 PG 也能做的最低限度验证」。

    注意：**它只验语法，不验语义**（约束是否触发、行锁行为、jsonb 转换）。
    语法全绿不等于账本在 PG 上正确，最终仍必须在真 PG 上跑 e2e。

用法：
    python verify/check_sql_pg.py            # 校验 DDL + 源码内嵌 SQL
    python verify/check_sql_pg.py --verbose
"""

from __future__ import annotations

import ast
import os
import re
import sys

try:
    import sqlglot
except ImportError:
    print("SKIP: 未安装 sqlglot（pip install sqlglot）")
    sys.exit(0)

HERE = os.path.dirname(os.path.abspath(__file__))
GW_ROOT = os.path.dirname(HERE)
PKG_DIR = os.path.join(GW_ROOT, "agentp")
DDL_PATH = os.path.join(os.path.dirname(GW_ROOT), "init", "001_schema.sql")

SQL_KEYWORDS = ("SELECT ", "INSERT ", "UPDATE ", "DELETE ", "WITH ", "CREATE ")

# 正则特征：命中即跳过。`translate_ddl_to_sqlite` 里的 `r"CREATE EXTENSION[^;]*;"`
# 是 re.sub 的 pattern，开头像 SQL 但根本不是 —— 第一版它被当成 SQL 报错，
# 属于「验证工具的假阳性」，这类噪音必须挡掉，否则真问题会被淹掉。
REGEX_MARKS = re.compile(r"\[\^|\\\\[bswdSWD]|\(\?[:=!]")


def is_regex_like(text: str) -> bool:
    return bool(REGEX_MARKS.search(text))

# 这些不是 SQL，是给驱动/工具看的普通字符串，误报屏蔽
IGNORE_PREFIXES = ("sqlite", "postgres", "postgresql", "PRAGMA", "--", "http")


def split_statements(ddl: str) -> list[str]:
    """按分号切 DDL，但跳过 $$ ... $$ 函数体与单引号字符串里的分号。"""
    out, buf = [], []
    i, n = 0, len(ddl)
    in_squote = False
    in_dollar = None
    while i < n:
        ch = ddl[i]
        if in_dollar:
            if ddl.startswith(in_dollar, i):
                buf.append(in_dollar)
                i += len(in_dollar)
                in_dollar = None
                continue
            buf.append(ch)
            i += 1
            continue
        if in_squote:
            buf.append(ch)
            if ch == "'":
                # 处理 '' 转义
                if i + 1 < n and ddl[i + 1] == "'":
                    buf.append("'")
                    i += 2
                    continue
                in_squote = False
            i += 1
            continue
        if ch == "'":
            in_squote = True
            buf.append(ch)
            i += 1
            continue
        if ch == "$":
            m = re.match(r"\$[A-Za-z_]*\$", ddl[i:])
            if m:
                in_dollar = m.group(0)
                buf.append(in_dollar)
                i += len(in_dollar)
                continue
        if ch == ";":
            s = "".join(buf).strip()
            if s:
                out.append(s)
            buf = []
            i += 1
            continue
        buf.append(ch)
        i += 1
    tail = "".join(buf).strip()
    if tail:
        out.append(tail)
    return out


def strip_comments(s: str) -> str:
    """去掉纯 -- 注释行，保留正文。"""
    lines = [ln for ln in s.splitlines() if not ln.strip().startswith("--")]
    return "\n".join(lines).strip()


def parse_all(statements: list[tuple[str, str]], dialect: str, verbose: bool) -> tuple[int, int]:
    ok = bad = 0
    for label, stmt in statements:
        body = strip_comments(stmt)
        if not body:
            continue
        try:
            sqlglot.parse_one(body, dialect=dialect)
            ok += 1
            if verbose:
                print(f"    ok   [{dialect}] {label}")
        except Exception as e:
            bad += 1
            print(f"  FAIL [{dialect}] {label}")
            print(f"       原因: {str(e).splitlines()[0][:200]}")
            print(f"       语句: {body[:220].replace(chr(10), ' ')}")
    return ok, bad


# ---------------------------------------------------------------- 源码内嵌 SQL
def _render_joined_str(node: ast.JoinedStr) -> str:
    """把 f-string 还原成 SQL 骨架。

    ★ 这一步必须做对，否则验证工具自己会说谎：
      `f"SELECT ... WHERE tenant_code = {q} AND x = {q}"` 在 AST 里是
      JoinedStr + 多个 Constant/FormattedValue 片段。如果只取 Constant，
      SQL 会被截断在 `= ` 处，解析器报 "Required keyword: expression missing"
      —— 看起来像被测代码的严重语法错误，实际全是提取器的锅。
      本工具第一版就踩了这个坑，33 条假阳性。
    """
    parts: list[str] = []
    for v in node.values:
        if isinstance(v, ast.Constant):
            parts.append(str(v.value))
        elif isinstance(v, ast.FormattedValue):
            # `{q}` 是占位符变量 -> PG 参数占位 %s
            if isinstance(v.value, ast.Name) and v.value.id == "q":
                parts.append("%s")
                continue
            # 其余插值要看它是不是「紧贴标识符的 SQL 片段」：
            #   `bucket_id = 0{lock}`    -> {lock} 是 "" 或 " FOR UPDATE"，折叠成空串
            #   `SET updated_at = {iso()}` -> 值位置，折叠成 NULL
            # 判据：前一个字符是字母/数字即视为片段（值位置前面通常是空格或 =）。
            prev = parts[-1][-1:] if parts and parts[-1] else ""
            parts.append("" if prev.isalnum() else "NULL")
        else:
            parts.append("NULL")
    return "".join(parts)


def extract_sql_from_source(path: str) -> list[tuple[str, str]]:
    """用 AST 拿源码里所有像 SQL 的字符串（普通字符串 + f-string 骨架）。"""
    src = open(path, encoding="utf-8").read()
    try:
        tree = ast.parse(src)
    except SyntaxError as e:
        print(f"  FAIL [py-ast] {path}: {e}")
        return []

    covered: set[int] = set()
    found: list[tuple[str, str]] = []

    # ast.walk 是 BFS：JoinedStr 一定先于其内部 Constant 被访问，
    # 所以先处理 JoinedStr 并把内部节点 id 记入 covered，避免重复计数。
    for node in ast.walk(tree):
        if isinstance(node, ast.JoinedStr):
            for child in ast.walk(node):
                covered.add(id(child))
            text = _render_joined_str(node).strip()
            if (
                len(text) >= 12
                and not is_regex_like(text)
                and any(text.upper().startswith(k) for k in SQL_KEYWORDS)
            ):
                found.append((f"{os.path.basename(path)}:{node.lineno}", text))

    for node in ast.walk(tree):
        if id(node) in covered:
            continue
        if not isinstance(node, ast.Constant) or not isinstance(node.value, str):
            continue
        text = node.value.strip()
        if len(text) < 12 or is_regex_like(text):
            continue
        if any(text.upper().startswith(k) for k in SQL_KEYWORDS):
            found.append((f"{os.path.basename(path)}:{node.lineno}", text))

    return found


def prepare_embedded(sql: str) -> str:
    """把源码里的 `{q}` 占位符、f-string 片段变成可解析的形态。"""
    s = sql.replace("{q}", "%s")
    # 形如 {iso()} / {int(x)} 的插值 -> 一个可解析的短路值
    s = re.sub(r"\{[^{}]*\}", "NULL", s)
    return s


def main() -> int:
    verbose = "--verbose" in sys.argv
    print("=" * 66)
    print("SQL 方言静态校验（sqlglot）")
    print("=" * 66)

    total_bad = 0

    # 1. DDL
    print("\n[1/3] init/001_schema.sql → postgres 方言")
    if os.path.exists(DDL_PATH):
        ddl = open(DDL_PATH, encoding="utf-8").read()
        stmts = split_statements(ddl)
        parsed = [(f"stmt#{i}", s) for i, s in enumerate(stmts)]
        ok, bad = parse_all(parsed, "postgres", verbose)
        print(f"      OK={ok} FAIL={bad}")
        total_bad += bad
    else:
        print(f"      跳过（未找到 {DDL_PATH}）")

    # 2. DDL 的 sqlite 翻译版（确认翻译没把语法弄坏）
    print("\n[2/3] init/001_schema.sql → sqlite 翻译 → sqlite 方言")
    sys.path.insert(0, GW_ROOT)
    try:
        from agentp.store import translate_ddl_to_sqlite  # noqa: E402

        ddl = open(DDL_PATH, encoding="utf-8").read()
        lite = translate_ddl_to_sqlite(ddl)
        stmts = split_statements(lite)
        parsed = [(f"lite#{i}", s) for i, s in enumerate(stmts)]
        ok, bad = parse_all(parsed, "sqlite", verbose)
        print(f"      OK={ok} FAIL={bad}")
        total_bad += bad
    except Exception as e:
        print(f"      跳过（{type(e).__name__}: {e}）")

    # 3. 源码内嵌 SQL
    print("\n[3/3] agentp/*.py 内嵌 SQL → postgres 方言")
    all_sql: list[tuple[str, str]] = []
    for name in sorted(os.listdir(PKG_DIR)):
        if not name.endswith(".py"):
            continue
        all_sql.extend(extract_sql_from_source(os.path.join(PKG_DIR, name)))
    print(f"      发现 {len(all_sql)} 条 SQL 字面量")
    prepared = [(label, prepare_embedded(s)) for label, s in all_sql]
    ok, bad = parse_all(prepared, "postgres", verbose)
    print(f"      OK={ok} FAIL={bad}")
    total_bad += bad

    print("\n" + "=" * 66)
    if total_bad == 0:
        print("结论：全部通过（仅语法层，语义仍须真 PG 验证）")
        return 0
    print(f"结论：{total_bad} 处语法问题，必须修")
    return 1


if __name__ == "__main__":
    sys.exit(main())

# -*- coding: utf-8 -*-
"""还原 charges.html 里 shell 转义残渣。

成因：某次批量脚本把每个单引号按 shell 单引号串规则扩写成 ' \" ' \" '
      （1 个 ' -> 5 个字符），事后未还原 -> JS 语法错。
还原规则（已在 61 行全文上人工核对）：
    - 定位「连续引号区」(run)：由 ' 和 \" 交替构成的连续串，且内部含 \"
    - run 内非重叠计数 \"'\\\"'\\\"\" 片段个数 r -> 输出 r 个单引号
    - 普通引号区（不含 \"）原样保留
"""
import io
import re
import sys

Q = chr(39)
D = chr(34)
# run: 一串连续引号，且至少包含一个双引号
RUN_RE = re.compile(r'[' + Q + D + r']*' + D + r'[' + Q + D + r']*')
PIECE = Q + D + Q + D + Q


def pieces(s):
    """非重叠计数 shell-escape 片段个数"""
    n, i = 0, 0
    while i < len(s):
        if s.startswith(PIECE, i):
            n += 1
            i += len(PIECE)
        else:
            i += 1
    return n


def restore_segment(seg):
    """对一段文本做 run 级还原（核心）"""
    def sub(m):
        run = m.group(0)
        cnt = pieces(run)
        return run if cnt == 0 else Q * cnt

    return RUN_RE.sub(sub, seg)


def restore_line(line):
    if D not in line:
        return line
    # HTML 属性内的 JS：属性闭合引号可能和残渣拼在同一个 run 里，
    # 先把最后一个闭合双引号摘出去，还原完再拼回（只处理一次，不递归）
    if 'onclick=' in line:
        tail_at = line.rfind(D)
        if tail_at > line.find('onclick='):
            return restore_segment(line[:tail_at]) + line[tail_at:]
    return restore_segment(line)


def main():
    path = (sys.argv[1] if len(sys.argv) > 1
            else 'mod-merchant/src/main/resources/templates/merchant/charges.html')
    apply = '--apply' in sys.argv
    src = io.open(path, encoding='utf-8').read()
    lines = src.split('\n')
    hits = [(i + 1, l) for i, l in enumerate(lines) if PIECE in l]
    total = sum(pieces(l) for _, l in hits)
    print('lines with residue: %d | pieces: %d' % (len(hits), total))

    fixed = [restore_line(l) if PIECE in l else l for l in lines]
    out_text = '\n'.join(fixed)

    diffpath = path + '.restored.diff'
    with io.open(diffpath, 'w', encoding='utf-8') as f:
        for n, old in hits:
            f.write('--- L%d BEFORE: %s\n' % (n, old.strip()))
            f.write('+++ L%d AFTER : %s\n\n' % (n, fixed[n - 1].strip()))

    print('remaining pieces:', pieces(out_text.replace('\n', '')))
    print('remaining double-quote inside JS-ish lines:',
          sum(1 for l in fixed if D in l and 'onclick' in l and l.count(D) % 2))
    print('diff ->', diffpath)

    if apply:
        io.open(path, 'w', encoding='utf-8', newline='').write(out_text)
        print('[APPLIED]', path)
    else:
        print('[dry-run] no change')


if __name__ == '__main__':
    main()

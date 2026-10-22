"""
校验 class 字节码中是否包含本次修复引入的 UTF-8 常量串。
直接解析 class 常量池（CONSTANT_Utf8），不依赖 javap 的转义输出。
"""
import struct
import sys


def read_utf8_constants(path):
    data = open(path, 'rb').read()
    assert data[:4] == b'\xca\xfe\xba\xbe', '不是有效 class 文件'
    pos = 8
    cp_count = struct.unpack('>H', data[pos:pos + 2])[0]
    pos += 2
    consts = []
    i = 1
    while i < cp_count:
        tag = data[pos]
        pos += 1
        if tag == 1:  # CONSTANT_Utf8
            length = struct.unpack('>H', data[pos:pos + 2])[0]
            pos += 2
            raw = data[pos:pos + length]
            pos += length
            # class 文件用 modified UTF-8，中文实际是标准 UTF-8 三字节序列
            consts.append(raw.decode('utf-8', errors='replace'))
        elif tag in (7, 8, 16, 19, 20):
            pos += 2
        elif tag in (15,):
            pos += 3
        elif tag in (3, 4, 9, 10, 11, 12, 17, 18):
            pos += 4
        elif tag in (5, 6):  # Long / Double 占两个槽
            pos += 8
            i += 1
        else:
            raise ValueError('未知常量池 tag=%d at %d' % (tag, pos - 1))
        i += 1
    return consts


def main():
    path = sys.argv[1]
    consts = read_utf8_constants(path)
    joined = '\n'.join(consts)

    checks = [
        ('实收金额（须大于 0）', '入口校验：缺项提示（修复版新增）'),
        ('实际收到的金额后重新确认', '第二道防线提示（修复版新增）'),
        ('实收金额为 ', '第二道防线前缀（修复版新增）'),
    ]
    # 反面证据：旧版才有、新版已删
    negatives = [
        ('组装算价用的商品项', '旧版 item() 方法注释（修复版应已删除）'),
    ]

    fails = 0
    print('class: %s' % path)
    print('常量池 UTF8 条目数: %d\n' % len(consts))

    for kw, desc in checks:
        ok = kw in joined
        if not ok:
            fails += 1
        print('%s  应有: %s  (%s)' % ('[PASS]' if ok else '[FAIL]', kw, desc))

    for kw, desc in negatives:
        gone = kw not in joined
        if not gone:
            fails += 1
        print('%s  应无: %s  (%s)' % ('[PASS]' if gone else '[FAIL]', kw, desc))

    print('\n结果: %s' % ('全部通过' if fails == 0 else '失败 %d 项' % fails))
    sys.exit(0 if fails == 0 else 1)


if __name__ == '__main__':
    main()

# -*- coding: utf-8 -*-
"""
把「能否扫码」写进唯一数据源 _platform_catalog.json（平台对象新增可选字段 scan:false）。

背景：生成器的 BLOCKED 是硬编码常量，已删平台的 code 还留在里面（DOUYU/HUAJIAO/TIANYA/
INFOQ/HUOSHAN_APP/QQKD/MIAOPAI 都已从总表删除），且新确认的无码平台无处表达。
按规矩第 40 条（唯一数据源），该状态必须落在总表里，生成器从总表读。

本次标记 scan:false 的 5 个：
  MOMO     陌陌   —— 首页二维码是 App 下载码（immomo.com/download/qrcode），非登录码
  SOUL     Soul   —— 官网 404，无网页登录
  QQZONE   QQ空间 —— goto 超时且整页无码
  DINGTALK 钉钉   —— 跳授权页，无登录二维码
  JIANSHU  简书   —— 只有手机号/密码登录，无扫码入口
（前 4 个为 2026-10-10 出码体检实测结论，判据均为 cv2 解码 + URL 语义）
"""
import io
import json
import shutil

P = '_platform_catalog.json'
BAK = '_platform_catalog.json.bak-scan1011'
NO_SCAN = {
    'MOMO': '陌陌：首页二维码是 App 下载码（immomo.com/download/qrcode），不是登录码',
    'SOUL': 'Soul：官网 404，无网页登录',
    'QQZONE': 'QQ空间：整页无码且 goto 超时',
    'DINGTALK': '钉钉：跳授权页，无登录二维码',
    'JIANSHU': '简书：只有手机号/密码登录，无扫码入口',
}


def main():
    shutil.copy(P, BAK)
    raw = io.open(P, encoding='utf-8').read()
    d = json.loads(raw)

    total = 0
    touched = []
    for c in d['categories']:
        for p in c['platforms']:
            total += 1
            if p['code'] in NO_SCAN:
                p['scan'] = False
                touched.append(p['code'])
    missing = set(NO_SCAN) - set(touched)
    assert not missing, '总表里找不到：%s' % missing
    print('平台总数 =', total, ' 标记 scan:false =', touched)

    io.open(P, 'w', encoding='utf-8').write(
        json.dumps(d, ensure_ascii=False, indent=2) + '\n')

    # 复核
    d2 = json.loads(io.open(P, encoding='utf-8').read())
    n = sum(1 for c in d2['categories'] for p in c['platforms'])
    no_scan = [p['code'] for c in d2['categories'] for p in c['platforms']
               if p.get('scan') is False]
    print('复核：平台总数 =', n, ' scan:false =', sorted(no_scan))
    assert n == total, '平台数变了！'
    assert sorted(no_scan) == sorted(NO_SCAN), 'scan:false 集合不对'
    print('VERDICT = PASS')


if __name__ == '__main__':
    main()

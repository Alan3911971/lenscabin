# -*- coding: utf-8 -*-
"""补丁19：用批量探测结果重写 scan_bind.py 的 PLATFORM_PAGES。

来源：/tmp/probe_platforms.json（_probe_platforms.py headless 实测），
并人工修正了探测里明显跳错的地方（京东直播落在 www.jd.com、西瓜跳到抖音等）。
平台集合与 _platform_catalog.json（55 个 / 8 类）对齐。
"""
import io
import os
import re
import shutil
import time

P = '/opt/lenscabin-ai-publisher/scan_bind.py'

PAGES = [
    ('# ===== 短视频（10） =====', None),
    ('抖音', 'https://creator.douyin.com/creator-micro/content/upload'),
    ('快手', 'https://passport.kuaishou.com/pc/account/login/?sid=kuaishou.web.cp.api'
             '&callback=https%3A%2F%2Fcp.kuaishou.com%2Frest%2Finfra%2Fsts%3FfollowUrl%3D'
             'https%253A%252F%252Fcp.kuaishou.com%252Fprofile%26setRootDomain%3Dtrue'),
    ('视频号', 'https://channels.weixin.qq.com/login.html'),
    ('哔哩哔哩', 'https://member.bilibili.com/platform/home'),
    ('西瓜视频', 'https://studio.ixigua.com/'),
    ('火山引擎', 'https://www.volcengine.com/'),
    ('抖音火山版', 'https://www.huoshanzhibo.com/'),
    ('秒拍', 'https://www.miaopai.com/'),
    ('美拍', 'https://www.meipai.com/'),
    ('梨视频', 'https://www.pearvideo.com/'),

    ('# ===== 图文资讯（14） =====', None),
    ('头条号', 'https://mp.toutiao.com/profile_v4/'),
    ('百家号', 'https://baijiahao.baidu.com/builder/theme/bjh/login'),
    ('企鹅号', 'https://om.qq.com/userAuth/index'),
    ('大鱼号', 'https://mp.dayu.com/'),
    ('网易号', 'https://mp.163.com/#/'),
    ('搜狐号', 'https://mp.sohu.com/'),
    ('微信公众号', 'https://mp.weixin.qq.com/'),
    ('简书', 'https://www.jianshu.com/'),
    ('知乎', 'https://www.zhihu.com/signin'),
    ('CSDN', 'https://passport.csdn.net/login'),
    ('掘金', 'https://juejin.cn/login'),
    ('SegmentFault', 'https://segmentfault.com/user/login'),
    ('InfoQ', 'https://www.infoq.cn/'),
    ('开源中国', 'https://www.oschina.net/home/login'),

    ('# ===== 种草社区（6） =====', None),
    ('小红书', 'https://creator.xiaohongshu.com/new/home'),
    ('微博', 'https://weibo.com/newlogin?url='),
    ('豆瓣', 'https://accounts.douban.com/passport/login'),
    ('贴吧', 'https://tieba.baidu.com/'),
    ('天涯社区', 'https://www.tianya.cn/'),
    ('绿洲', 'https://oasis.weibo.cn/'),

    ('# ===== 电商本地生活（11） =====', None),
    ('淘宝直播', 'https://login.taobao.com/havanaone/login/login.htm?bizName=taobao&sub=true'
                 '&redirectURL=https%3A%2F%2Flive.taobao.com%2Fpassport%2Flogin'),
    ('京东直播', 'https://passport.jd.com/new/login.aspx'),
    ('拼多多', 'https://www.pinduoduo.com/'),
    ('唯品会', 'https://passport.vip.com/login'),
    ('得物', 'https://www.dewu.com/'),
    ('闲鱼', 'https://www.goofish.com/login'),
    ('大众点评', 'https://www.dianping.com/'),
    ('美团', 'https://www.meituan.com/'),
    ('抖音小店', 'https://fxg.jinritemai.com/'),
    ('快手小店', 'https://login.kwaixiaodian.com/?biz=zone'
                 '&redirect_url=https%3A%2F%2Fs.kwaixiaodian.com%2F'),
    ('小红书商家', 'https://ark.xiaohongshu.com/'),

    ('# ===== 直播（5） =====', None),
    ('虎牙直播', 'https://passport.huya.com/'),
    ('斗鱼直播', 'https://passport.douyu.com/'),
    ('企鹅直播', 'https://www.qie.tv/'),
    ('YY直播', 'https://passport.yy.com/'),
    ('花椒直播', 'https://www.huajiao.com/'),

    ('# ===== 社交（5） =====', None),
    ('陌陌', 'https://www.immomo.com/'),
    ('探探', 'https://tantanapp.com/'),
    ('Soul', 'https://www.soulapp.cn/'),
    ('QQ空间', 'https://qzone.qq.com/'),
    ('QQ看点', 'https://kandian.qq.com/'),

    ('# ===== 办公协作（3） =====', None),
    ('企业微信', 'https://work.weixin.qq.com/'),
    ('钉钉', 'https://www.dingtalk.com/'),
    ('飞书', 'https://www.feishu.cn/'),

    ('# ===== 音频（1） =====', None),
    ('喜马拉雅', 'https://passport.ximalaya.com/login'),
]


def build_block():
    lines = ['PLATFORM_PAGES = {']
    for name, url in PAGES:
        if url is None:
            lines.append('    ' + name)
            continue
        lines.append("    '%s': '%s'," % (name, url))
    lines.append('}')
    return '\n'.join(lines)


def main():
    src = io.open(P, encoding='utf-8').read()
    # 定位顶格的 PLATFORM_PAGES = { ... }（结束于顶格的 }）
    m = re.search(r'^PLATFORM_PAGES = \{.*?^\}', src, re.S | re.M)
    if not m:
        raise SystemExit('未找到 PLATFORM_PAGES 块')
    bak = os.path.join(os.path.dirname(P), 'backup',
                       'scan_bind.py.bak-%s-platformpages' % time.strftime('%Y%m%d-%H%M%S'))
    os.makedirs(os.path.dirname(bak), exist_ok=True)
    shutil.copy2(P, bak)
    new = src[:m.start()] + build_block() + src[m.end():]
    io.open(P, 'w', encoding='utf-8').write(new)
    n = len([1 for k, v in PAGES if v])
    print('备份:', bak)
    print('PLATFORM_PAGES 已重写，平台数 =', n)


if __name__ == '__main__':
    main()

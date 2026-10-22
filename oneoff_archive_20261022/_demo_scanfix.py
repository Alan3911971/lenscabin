# -*- coding: utf-8 -*-
"""扫码二维码修复 · 生产后台真实演示（规矩 30：真浏览器、真登录、真点击、真数据）
用法: CDP_PORT=9225 python _demo_scanfix.py
演示两个场景：
  A. 未绑定且脚本支持的平台 -> 点绑定 -> 等二维码真出来（img naturalWidth>0）
  B. 已登录平台（抖音）      -> 点绑定 -> 应显示「已登录，无需扫码」而不是旧码
"""
import sys
import time

sys.path.insert(0, '.')
import _cdp

SHOT = '_demo_scanfix_%s.png'


def shot(c, tag):
    p = SHOT % tag
    c.shot(p)
    print('  截图 ->', p)


def login(c):
    c.js('location.href="/merchant/login"')
    time.sleep(4)
    c.js("""fetch('/merchant/login',{method:'POST',
        headers:{'Content-Type':'application/x-www-form-urlencoded'},
        body:'username=sjdz&password=admin321'}).then(r=>{window.__L=r.status;});""")
    time.sleep(3)
    return c.js('window.__L')


def main():
    c, tid = _cdp.open_tab('https://lenscabin.com/merchant/login')
    print('登录:', login(c))

    c.js('location.href="/merchant/ai/distribute?v=scanfix"')
    time.sleep(7)
    print('URL :', c.js('location.href'))
    print('卡片数:', c.js("document.querySelectorAll('#platGrid .platform-card').length"))
    print('平台数:', c.js('DS_PA_PLATFORMS.length'))

    # 读账号状态，挑一个未绑定(missing)的平台
    time.sleep(3)
    print('状态分布:', c.js("""JSON.stringify(Object.keys(DS_PA_STATE||{}).reduce(function(a,k){a[DS_PA_STATE[k]]=(a[DS_PA_STATE[k]]||0)+1;return a;},{}))"""))
    missing = c.js("""JSON.stringify(Object.keys(DS_PA_STATE||{}).filter(function(k){return DS_PA_STATE[k]==='missing';}).slice(0,8))""")
    print('未绑定平台:', missing)

    # ---------- 场景 A：点一个未绑定平台，等二维码真出来 ----------
    target = c.js("""(function(){
        var ks=Object.keys(DS_PA_STATE||{}).filter(function(k){return DS_PA_STATE[k]==='missing';});
        if(!ks.length) return null;
        for(var i=0;i<ks.length;i++){
            var code=ks[i];
            var cards=document.querySelectorAll('#platGrid .platform-card');
            for(var j=0;j<cards.length;j++){
                var bs=cards[j].querySelectorAll('button');
                for(var b=0;b<bs.length;b++){
                    if((bs[b].textContent||'').indexOf('绑定账号')>=0 && bs[b].getAttribute('onclick').indexOf(code)>=0){
                        bs[b].click(); return code;
                    }
                }
            }
        }
        return null;
    })()""")
    print('场景A 点击平台:', target)

    if target:
        got = False
        for k in range(30):
            time.sleep(3)
            st = c.js("""(function(){var s=document.getElementById('dsScanState');return s?s.textContent.trim():'NO_MODAL';})()""")
            ready = c.js("""(function(){var i=document.getElementById('dsScanImg');
                return i? (i.style.display==='block' && i.naturalWidth>0 ? 'IMG_OK_'+i.naturalWidth+'x'+i.naturalHeight : 'no_img') : 'no_img';})()""")
            print('   t+%2ds state=%s | img=%s' % ((k + 1) * 3, st, ready))
            if ready.startswith('IMG_OK'):
                got = True
                shot(c, 'a_qr_ready')
                break
            if k == 0:
                shot(c, 'a_generating')
        print('场景A 二维码是否真的出来:', got)
        # 关掉弹窗
        c.js("(function(){var m=document.getElementById('dsScanModal');if(m)m.remove();})()")
        time.sleep(1)

    # ---------- 场景 B：已登录平台应提示无需扫码 ----------
    b = c.js("""(function(){
        var cards=document.querySelectorAll('#platGrid .platform-card');
        for(var j=0;j<cards.length;j++){
            var bs=cards[j].querySelectorAll('span.link,button');
            for(var b=0;b<bs.length;b++){
                var t=(bs[b].textContent||'').trim();
                if(t.indexOf('重新扫码')>=0||t.indexOf('绑定账号')>=0){
                    if((bs[b].getAttribute('onclick')||'').indexOf('DOUYIN')>=0){bs[b].click();return 'DOUYIN';}
                }
            }
        }
        return null;
    })()""")
    print('场景B 点击平台:', b)
    for k in range(20):
        time.sleep(3)
        st = c.js("""(function(){var s=document.getElementById('dsScanState');return s?s.textContent.trim():'NO_MODAL';})()""")
        ph = c.js("""(function(){var p=document.getElementById('dsScanPh');return p?p.textContent.trim():'';})()""")
        print('   t+%2ds state=%s | 占位=%s' % ((k + 1) * 3, st, ph))
        if '已登录' in st or '绑定' in st or '不支持' in st:
            shot(c, 'b_result')
            break
    print('场景B 结果:', c.js("""(function(){var s=document.getElementById('dsScanState');return s?s.textContent.trim():'GONE';})()"""))
    c.js("(function(){var m=document.getElementById('dsScanModal');if(m)m.remove();})()")

    c.js('location.href="/merchant/ai/distribute?v=final"')
    time.sleep(6)
    shot(c, 'final_page')
    c.close()
    print('DONE')


if __name__ == '__main__':
    main()

# -*- coding: utf-8 -*-
"""用户视角最终验证：真实浏览器里点「绑定账号」，二维码是否真的显示出来。
用法: CDP_PORT=9226 python _demo_qr_show.py
"""
import sys
import time

sys.path.insert(0, '.')
import _cdp

CODE = 'VIPSHOP'
NAME = '唯品会'


def main():
    c, tid = _cdp.open_tab('https://lenscabin.com/merchant/login')
    time.sleep(4)
    c.js("""fetch('/merchant/login',{method:'POST',
        headers:{'Content-Type':'application/x-www-form-urlencoded'},
        body:'username=sjdz&password=admin321'}).then(r=>{window.__L=r.status;});""")
    time.sleep(3)
    print('登录:', c.js('window.__L'))

    c.js('location.href="/merchant/ai/distribute?v=qrshow"')
    time.sleep(7)
    print('卡片数:', c.js("document.querySelectorAll('#platGrid .platform-card').length"))

    # 滚动到唯品会卡片
    found = c.js("""(function(){
        var cards=document.querySelectorAll('#platGrid .platform-card');
        for(var i=0;i<cards.length;i++){
            if((cards[i].textContent||'').indexOf('%s')>=0){
                cards[i].scrollIntoView({block:'center'});
                return i;
            }
        }
        return -1;
    })()""" % NAME)
    print('唯品会卡片位置:', found)
    time.sleep(1.5)

    # 真实点击「绑定账号」
    clicked = c.js("""(function(){
        var cards=document.querySelectorAll('#platGrid .platform-card');
        for(var i=0;i<cards.length;i++){
            if((cards[i].textContent||'').indexOf('%s')<0) continue;
            var bs=cards[i].querySelectorAll('button,span.link');
            for(var j=0;j<bs.length;j++){
                var t=(bs[j].textContent||'').trim();
                if(t.indexOf('绑定账号')>=0||t.indexOf('重新扫码')>=0){
                    bs[j].click(); return t;
                }
            }
        }
        return null;
    })()""" % NAME)
    print('点击按钮:', clicked)

    ok = False
    for k in range(24):
        time.sleep(3)
        st = c.js("""(function(){var s=document.getElementById('dsScanState');return s?s.textContent.trim():'NO_MODAL';})()""")
        img = c.js("""(function(){var i=document.getElementById('dsScanImg');
            if(!i) return 'no_el';
            if(i.style.display==='block'&&i.naturalWidth>0) return 'SHOWN '+i.naturalWidth+'x'+i.naturalHeight;
            return 'hidden';})()""")
        print('  t+%2ds state=%s | 图片=%s' % ((k + 1) * 3, st, img))
        if img.startswith('SHOWN'):
            ok = True
            time.sleep(1)
            c.shot('_demo_qr_visible.png')
            print('  >>> 截图 _demo_qr_visible.png')
            break
    print('二维码在页面上显示:', ok)
    c.close()
    print('DONE')


if __name__ == '__main__':
    main()

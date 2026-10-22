from playwright.sync_api import sync_playwright
with sync_playwright() as pw:
    b=pw.chromium.launch(); ctx=b.new_context(viewport={'width':1280,'height':900})
    ctx.add_init_script("localStorage.setItem('lenscabin_user',JSON.stringify({mobile:'13800000000',phone:'13800000000'}));")
    pg=ctx.new_page(); errs=[]
    pg.on('pageerror', lambda e: errs.append(str(e)[:120]))
    pg.route("**/api/v1/public/addresses?phone=*", lambda route: route.fulfill(
        status=200, content_type="application/json",
        body='{"code":0,"msg":"success","success":true,"data":['
             '{"id":11,"receiver":"张三","phone":"13800000000","addr":"上海市静安区南京西路100号","detail":"3号楼502","is_default":true},'
             '{"id":12,"receiver":"李四","phone":"13900000000","addr":"北京市朝阳区建国路88号","detail":"A座1201","is_default":false}'
             ']}'))
    pg.goto('https://lenscabin.com/addresses.html', wait_until='load', timeout=45000)
    pg.wait_for_timeout(2500)
    print('pageerror:', errs if errs else 'none')
    cards=pg.query_selector_all('.addr-card')
    print('地址卡片数:', len(cards))
    for i,c in enumerate(cards):
        print('  card%d class=%r'%(i, c.get_attribute('class')))
        r=c.query_selector('.receiver')
        print('     行:', r.inner_text().replace('\n',' ')[:60] if r else None)
        print('     默认徽章:', '有' if c.query_selector('.badge') else '无')
    print()
    print('--- 生成的 HTML（前 400 字符）---')
    print(pg.evaluate("document.getElementById('addrList').innerHTML")[:400])
    b.close()

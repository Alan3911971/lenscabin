"""2027-01-02 试镜舱 App「新建入库单」与电脑后台全量对齐上线脚本。

范围：merchant jar + App 静态层 8 文件 + 生产真链路验收。
进价口径：门店可见结算价 supply_price（不下发总部 cost_price）。
"""
import base64
import hashlib
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SSH = [
    "ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=20",
    "-o", "HostKeyAlgorithms=+ssh-rsa", "-o", "PubkeyAcceptedAlgorithms=+ssh-rsa",
    "-o", "KexAlgorithms=+diffie-hellman-group1-sha1", "tycloud",
]
REMOTE_DIR = "/www/wwwroot/lenscabin.com/storeapp"
TAG = "bak-20270102_inboundpc"
FILES = [
    ("_app_v2/_live/goods.html", "goods.html"),
    ("_app_v2/_live/home.html", "home.html"),
    ("_app_v2/_live/erpnew-v5.css", "erpnew-v5.css"),
    ("_app_v2/_live/erp-v5.css", "erp-v5.css"),
    ("_app_v2/_live_js/app-core.js", "app-core.js"),
    ("_app_v2/_live_js/page-erp.js", "page-erp.js"),
    ("_app_v2/_live_js/page-erpnew.js", "page-erpnew.js"),
    ("_app_v2/_live_js/page-aierp.js", "page-aierp.js"),
]
JAR = ROOT / "mod-merchant/target/mod-merchant-1.0.0-SNAPSHOT.jar"

VERIFY_PY = r"""
import json, ssl, subprocess, urllib.request
from playwright.sync_api import sync_playwright
BASE='https://lenscabin.com'
CTX=ssl.create_default_context(); CTX.check_hostname=False; CTX.verify_mode=ssl.CERT_NONE

def api(path, token=None, body=None):
    hdr={'Content-Type':'application/json'}
    if token: hdr['Authorization']='Bearer '+token
    data=json.dumps(body).encode() if body is not None else None
    req=urllib.request.Request(BASE+path, data=data, headers=hdr)
    return json.loads(urllib.request.urlopen(req, context=CTX, timeout=25).read())

tok=api('/merchant/api/app/login', body={'username':'li','password':'123123'}).get('token')
assert tok, 'App login failed'

# 1) 单头元信息
meta=api('/merchant/api/app/inventory/inbound/meta', tok)
print('META', json.dumps(meta, ensure_ascii=False))
assert meta.get('success') is True
assert meta.get('todayText') and meta.get('purchaser')
assert meta['warehouse']['warehouseType']=='STORE'
assert len(meta['inboundTypes'])==4

# 2) 严格模式拒绝（不写库）
prods=api('/merchant/api/app/products?size=200', tok)
allp=(prods.get('frames') or [])+(prods.get('lenses') or [])
good=[p for p in allp if p.get('costPrice') not in (None,'') and float(p['costPrice'])>0]
assert good, '无带结算价商品'
p0=good[0]
bad1=api('/merchant/api/app/inventory/inbound', tok, {
    'strict':True,'inboundType':'PURCHASE','supplierName':'',
    'items':[{'productId':p0['id'],'qty':1,'unitPrice':p0['costPrice']}]})
print('REJECT_NO_SUPPLIER', bad1.get('message'))
assert bad1.get('success') is False and '采购入库必须填写供应商' in bad1.get('message','')
bad2=api('/merchant/api/app/inventory/inbound', tok, {
    'strict':True,'inboundType':'PURCHASE','supplierName':'验收供应商',
    'items':[{'productId':p0['id'],'qty':1,'unitPrice':''}]})
print('REJECT_NO_PRICE', bad2.get('message'))
assert bad2.get('success') is False and '未维护进价' in bad2.get('message','')

# 3) 真实建单 + 10 秒防重复
body={
    'strict':True,'inboundType':'PURCHASE','supplierName':'验收供应商',
    'purchaser':meta['purchaser'],'remark':'2027-01-02 入库对齐验收，验收后作废',
    'items':[{'productId':p0['id'],'qty':1,'unitPrice':p0['costPrice']}]}
ok=api('/merchant/api/app/inventory/inbound', tok, body)
print('CREATE', json.dumps(ok, ensure_ascii=False))
assert ok.get('success') is True and ok.get('orderNo')
dup=api('/merchant/api/app/inventory/inbound', tok, body)
print('DUP', json.dumps(dup, ensure_ascii=False))
assert dup.get('success') is True and dup.get('orderNo')==ok['orderNo']
assert '未重复创建' in dup.get('message','')

# 4) 核对落库字段（含仓库/采购人/明细 JSON）
sql="SELECT order_no,inbound_type,supplier_name,created_by,warehouse_type,warehouse_id,warehouse_name,total_qty,total_amount,status,items_json FROM lc_inbound_order WHERE id=%d" % ok['id']
row=subprocess.check_output(['mysql','--defaults-file=/root/.my.cnf','-D','lenscabin_com','-N','-B','-e',sql], text=True).strip().split('\t')
print('DB_ROW', json.dumps(row[:10], ensure_ascii=False))
assert row[1]=='PURCHASE' and row[2]=='验收供应商' and row[4]=='STORE'
assert row[5]==str(meta['warehouse']['warehouseId']) and row[6]==meta['warehouse']['warehouseName']
assert row[7]=='1' and row[9]=='PENDING'
assert '"productCode"' in row[10] and '"image"' in row[10]

# 5) 作废验收单（只改状态，不动库存）
subprocess.check_call(['mysql','--defaults-file=/root/.my.cnf','-D','lenscabin_com','-e',
    "UPDATE lc_inbound_order SET status='CANCELLED' WHERE id=%d AND status='PENDING'" % ok['id']],
    stdout=subprocess.DEVNULL)

# 6) 真机尺寸页面验收
errs=[]
with sync_playwright() as p:
    b=p.chromium.launch(headless=False, args=['--no-zygote','--no-sandbox'])
    pg=b.new_page(viewport={'width':390,'height':844})
    pg.on('pageerror', lambda e: errs.append(str(e)))
    url=BASE+'/storeapp/goods.html?v=20270102inboundpc#s-erpnew&doc=in'
    pg.goto(url, wait_until='domcontentloaded')
    pg.evaluate('(t)=>localStorage.setItem("lc_app_token",t)', tok)
    pg.goto(url, wait_until='domcontentloaded')
    pg.wait_for_timeout(1800)
    ui=pg.evaluate('''()=>{
      var box=document.getElementById('newBody')||document;
      var txt=box.textContent||'';
      var types=Array.from(box.querySelectorAll('select[data-nf="inboundType"] option')).map(x=>x.textContent.trim());
      return {
        hasOrderNo: txt.indexOf('保存后自动生成')>=0,
        types: types,
        hasSupplier: !!box.querySelector('input[data-nf="supplierName"][list="newSupplierHistory"]'),
        hasPurchaser: !!box.querySelector('select[data-nf="purchaser"]'),
        hasWarehouse: txt.indexOf('（门店仓）')>=0,
        hasDate: txt.indexOf('以服务器保存时间为准')>=0,
        hasCost: txt.indexOf('进价 ')>=0,
        addBtns: box.querySelectorAll('[data-e5add]').length,
        hasTotal: !!box.querySelector('.e5-total'),
        overflow: document.documentElement.scrollWidth - document.documentElement.clientWidth
      };
    }''')
    print('UI', json.dumps(ui, ensure_ascii=False))
    assert ui['hasOrderNo'] and ui['hasSupplier'] and ui['hasPurchaser']
    assert ui['hasWarehouse'] and ui['hasDate'] and ui['hasCost'] and ui['hasTotal']
    assert len(ui['types'])==4 and ui['addBtns']>0 and ui['overflow']==0
    # 点「有进价」商品卡右下「＋」直接加明细，验进价默认带出、小计与合计
    priced = pg.locator('#s-erpnew .e5-pickcard:has(.e5-pickcost:text("进价 ¥")) [data-e5add]')
    assert priced.count() > 0, '商品池缺少带默认进价的商品'
    assert pg.locator('#s-erpnew .e5-pickcost:text("待填进价")').count() > 0, '缺少待填进价提示'
    priced.first.click()
    pg.wait_for_timeout(400)
    it=pg.evaluate('''()=>({
      rows: document.querySelectorAll('#s-erpnew [data-nrow]').length,
      price: (document.querySelector('#s-erpnew input[data-np]')||{}).value,
      sub: (document.querySelector('#s-erpnew .e5-sub')||{}).textContent,
      total: (document.querySelector('#s-erpnew .e5-total')||{}).textContent
    })''')
    print('ITEM', json.dumps(it, ensure_ascii=False))
    assert it['rows']==1 and it['price'] and '小计' in (it['sub'] or '')
    assert '入库成本' in (it['total'] or '')
    # 采购未填供应商，点保存应被前端拦住（不写库）
    pg.locator('#s-erpnew [data-newact="submit"]').click()
    pg.wait_for_timeout(400)
    still=pg.locator('#s-erpnew [data-nrow]').count()
    print('BLOCK_EMPTY_SUPPLIER', still)
    assert still==1
    pg.fill('#s-erpnew input[data-nf="supplierName"]', '验收供应商')
    pg.screenshot(path='/root/_live_inbound_pc_align.png', full_page=True)
    print('PAGE_ERRORS', json.dumps(errs, ensure_ascii=False))
    assert not errs, '页面 JS 报错'
    b.close()
"""


def run(cmd, **kw):
    return subprocess.run(cmd, check=True, **kw)


def md5(p):
    return hashlib.md5(p.read_bytes()).hexdigest()


def main():
    assert JAR.is_file(), "生产 jar 不存在: %s" % JAR

    # 1) 部署 jar（先上传 /tmp，比对类清单，替换后 deploy_merchant.sh）
    run(SSH + ["cat > /tmp/mod-merchant.jar.new"], input=JAR.read_bytes(), capture_output=True)
    remote_sha = run(SSH + ["sha256sum /tmp/mod-merchant.jar.new"], capture_output=True).stdout.decode().strip()
    local_sha = hashlib.sha256(JAR.read_bytes()).hexdigest()
    print("JAR_SHA", local_sha, remote_sha, flush=True)
    assert remote_sha.startswith(local_sha)

    deploy = (
        "set -e\n"
        "cp /tmp/mod-merchant.jar.new /opt/lenscabin/mod-merchant.jar\n"
        "bash /opt/lenscabin/deploy_merchant.sh\n"
        "for i in $(seq 1 45); do\n"
        "  c=$(curl -s -o /dev/null -w '%{http_code}' http://127.0.0.1:8090/merchant/login || true)\n"
        "  if [ \"$c\" != \"000\" ]; then echo \"LOCAL_READY $c\"; break; fi\n"
        "  sleep 2\n"
        "done\n"
        "echo \"SVC $(systemctl is-active lenscabin-merchant) RESTARTS $(systemctl show -p NRestarts --value lenscabin-merchant)\"\n"
        "echo \"PUBLIC $(curl -s -o /dev/null -w '%{http_code}' https://lenscabin.com/merchant/login)\"\n"
    )
    out = run(SSH + ["bash -s --"], input=deploy.replace("\r\n", "\n").encode("utf-8"),
              capture_output=True).stdout.decode("utf-8", "replace").strip()
    print(out, flush=True)
    assert "SVC active" in out

    # 2) 静态层备份 + 上传 + md5 核对
    bak = "set -euo pipefail\ncd %s\n" % REMOTE_DIR
    for _, name in FILES:
        bak += '[ -f "%s.%s" ] || cp -f "%s" "%s.%s"\n' % (name, TAG, name, name, TAG)
    run(SSH + ["bash -s --"], input=bak.replace("\r\n", "\n").encode("utf-8"), capture_output=True)
    print("BACKUP_OK", TAG, flush=True)

    for local, name in FILES:
        data = (ROOT / local).read_bytes()
        run(SSH + ["cat > %s/%s" % (REMOTE_DIR, name)], input=data, capture_output=True)
        print("UPLOAD", name, len(data), md5(ROOT / local), flush=True)

    chk = "set -euo pipefail\ncd %s\n" % REMOTE_DIR
    for _, name in FILES:
        chk += 'echo "%s $(md5sum %s | cut -d" " -f1)"\n' % (name, name)
    chk += 'echo "HTTP_GOODS $(curl -s -o /dev/null -w %{http_code} https://lenscabin.com/storeapp/goods.html?v=20270102inboundpc)"\n'
    out = run(SSH + ["bash -s --"], input=chk.replace("\r\n", "\n").encode("utf-8"),
              capture_output=True).stdout.decode("utf-8", "replace").strip()
    print(out, flush=True)
    for line in out.splitlines():
        parts = line.split()
        if len(parts) == 2 and parts[0].endswith((".html", ".css", ".js")):
            local_md5 = md5(ROOT / next(l for l, n in FILES if n == parts[0]))
            assert parts[1] == local_md5, "md5 不一致: " + parts[0]
    assert "HTTP_GOODS 200" in out

    # 3) 真链路验收
    b64 = base64.b64encode(VERIFY_PY.replace("\r\n", "\n").encode("utf-8")).decode("ascii")
    cmd = "echo '%s' | base64 -d > /root/_lc_verify_inbound_pc.py && DISPLAY=:55 python3 /root/_lc_verify_inbound_pc.py" % b64
    res = run(SSH + ["bash -s --"], input=cmd.encode("utf-8"), capture_output=True)
    print(res.stdout.decode("utf-8", "replace").strip(), flush=True)
    if res.returncode != 0:
        print(res.stderr.decode("utf-8", "replace").strip(), file=sys.stderr)
        raise SystemExit(res.returncode)
    print("ALL_PASS")


if __name__ == "__main__":
    main()


with open(r'D:\workspace-java\lenscabin-platform\orders.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 在页面上添加调试信息显示区域
old = """  <div id="ordersContainer" class="orders-container"></div>"""
new = """  <div id="debugInfo" style="background:#fff3cd;padding:10px;margin:10px;border-radius:5px;font-size:12px;color:#856404;display:none;"></div>
  <div id="ordersContainer" class="orders-container"></div>"""
content = content.replace(old, new)

# 修改loadOrders函数，在页面上显示调试信息
old2 = """  .then(function(d){
    console.log('loadOrders response:', d);
    allOrders=d.orders||d.data||d.items||d.list||d||[];
    if(!Array.isArray(allOrders))allOrders=[];
    console.log('allOrders count:', allOrders.length);
    loading.style.display='none';
    renderOrders();
  })"""
new2 = """  .then(function(d){
    console.log('loadOrders response:', d);
    allOrders=d.orders||d.data||d.items||d.list||d||[];
    if(!Array.isArray(allOrders))allOrders=[];
    console.log('allOrders count:', allOrders.length);
    var debugEl=document.getElementById('debugInfo');
    if(debugEl){
      debugEl.style.display='block';
      debugEl.innerHTML='<strong>调试信息：</strong><br>loginPhone='+loginPhone+'<br>接口返回订单数='+allOrders.length+'<br>订单状态列表='+allOrders.map(function(o){return o.status+'('+(o.orderNo||o.id)+')';}).join(', ');
    }
    loading.style.display='none';
    renderOrders();
  })"""
content = content.replace(old2, new2)

with open(r'D:\workspace-java\lenscabin-platform\orders.html', 'w', encoding='utf-8') as f:
    f.write(content)
print('Done')

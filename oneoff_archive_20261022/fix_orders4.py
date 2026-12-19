
with open(r'D:\workspace-java\lenscabin-platform\orders.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修改过滤逻辑，让"已完成"标签也能识别"COMPLETED"状态的订单
old1 = """  else if(currentFilter){filtered=allOrders.filter(function(o){return (o.status||'').toLowerCase()===currentFilter});}"""
new1 = """  else if(currentFilter==='done'){filtered=allOrders.filter(function(o){var s=(o.status||'').toLowerCase();return s==='done'||s==='completed';});}
  else if(currentFilter){filtered=allOrders.filter(function(o){return (o.status||'').toLowerCase()===currentFilter});}"""
content = content.replace(old1, new1)

# 在statusMap中添加"COMPLETED"状态的中文翻译
old2 = """var statusMap={'pending':'待付款','paid':'待发货','shipped':'已发货','done':'已完成','cancelled':'已取消','refunding':'退货中','refunded':'已退款','PENDING':'待付款','PAID':'待发货','SHIPPED':'已发货','DONE':'已完成','CANCELLED':'已取消','REFUNDING':'退货中','REFUNDED':'已退款'};"""
new2 = """var statusMap={'pending':'待付款','paid':'待发货','shipped':'已发货','done':'已完成','completed':'已完成','cancelled':'已取消','refunding':'退货中','refunded':'已退款','PENDING':'待付款','PAID':'待发货','SHIPPED':'已发货','DONE':'已完成','COMPLETED':'已完成','CANCELLED':'已取消','REFUNDING':'退货中','REFUNDED':'已退款'};"""
content = content.replace(old2, new2)

with open(r'D:\workspace-java\lenscabin-platform\orders.html', 'w', encoding='utf-8') as f:
    f.write(content)
print('Done')

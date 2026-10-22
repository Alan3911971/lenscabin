
with open(r'D:\workspace-java\lenscabin-platform\orders.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 在renderOrders函数中添加调试信息
old = """function renderOrders(){
  var filtered;
  if(currentFilter==='aftersale'){filtered=allOrders.filter(function(o){var s=(o.status||'').toLowerCase();return s==='refunding'||s==='refunded';});}
  else if(currentFilter==='comment'){filtered=allOrders.filter(function(o){var s=(o.status||'').toLowerCase();return s==='done'||s==='shipped';});}
  else if(currentFilter){filtered=allOrders.filter(function(o){return (o.status||'').toLowerCase()===currentFilter});}
  else{filtered=allOrders;}"""
new = """function renderOrders(){
  console.log('renderOrders: allOrders count=', allOrders.length, 'currentFilter=', currentFilter);
  var filtered;
  if(currentFilter==='aftersale'){filtered=allOrders.filter(function(o){var s=(o.status||'').toLowerCase();return s==='refunding'||s==='refunded';});}
  else if(currentFilter==='comment'){filtered=allOrders.filter(function(o){var s=(o.status||'').toLowerCase();return s==='done'||s==='shipped';});}
  else if(currentFilter){filtered=allOrders.filter(function(o){return (o.status||'').toLowerCase()===currentFilter});}
  else{filtered=allOrders;}
  console.log('renderOrders: filtered count=', filtered.length);
  console.log('renderOrders: allOrders statuses=', allOrders.map(function(o){return o.status;}));"""
content = content.replace(old, new)

with open(r'D:\workspace-java\lenscabin-platform\orders.html', 'w', encoding='utf-8') as f:
    f.write(content)
print('Done')

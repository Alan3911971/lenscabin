
with open(r'D:\workspace-java\lenscabin-platform\orders.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 修改loginPhone的获取逻辑
old1 = "var loginPhone=loginUser&&loginUser.phone?encodeURIComponent(loginUser.phone):'';"
new1 = "var loginPhone=loginUser&&(loginUser.phone||loginUser.mobile)?encodeURIComponent(loginUser.phone||loginUser.mobile):'';console.log('loginPhone:', loginPhone, 'loginUser:', loginUser);"
content = content.replace(old1, new1)

# 修改loadOrders函数，添加调试信息，删除演示数据
old2 = """  .catch(function(){
    // Demo data
    loading.style.display='none';
    allOrders=["""
new2 = """  .catch(function(err){
    console.error('loadOrders error:', err);
    loading.style.display='none';
    allOrders=[];
    renderOrders();
    return;
    // Demo data (disabled)
    allOrders=["""
content = content.replace(old2, new2)

# 添加调试信息到then分支
old3 = """  .then(function(d){
    allOrders=d.orders||d.data||d.items||d.list||d||[];"""
new3 = """  .then(function(d){
    console.log('loadOrders response:', d);
    allOrders=d.orders||d.data||d.items||d.list||d||[];"""
content = content.replace(old3, new3)

with open(r'D:\workspace-java\lenscabin-platform\orders.html', 'w', encoding='utf-8') as f:
    f.write(content)
print('Done')

#!/usr/bin/env python3
# -*- coding: utf-8 -*-

with open('/www/wwwroot/lenscabin.com/checkout.html', 'r', encoding='utf-8') as f:
    lines = f.readlines()

# 删除第 195-199 行（索引从 0 开始，所以是 194-198）
# 第 195 行: var list="";
# 第 196 行: cart.forEach(function(i){
# 第 197 行:   list+='<div...'
# 第 198 行: });
# 第 199 行: document.getElementById("orderItems").innerHTML=list;

new_lines = []
for i, line in enumerate(lines):
    # 第 195-199 行（索引 194-198）替换成新的代码
    if i == 194:  # 第 195 行
        new_lines.append('  // 从接口获取商品名称，避免购物车里的乱码\n')
        new_lines.append('  fetch(\'/api/v1/public/products\').then(function(r){return r.json()}).then(function(d){\n')
        new_lines.append('    var products=d.data||[];\n')
        new_lines.append('    var list="";\n')
        new_lines.append('    cart.forEach(function(i){\n')
        new_lines.append('      var p=products.find(function(x){return x.id===i.id});\n')
        new_lines.append('      var name=p?p.name:(i.name||"商品");\n')
        new_lines.append('      list+=\'<div style="display:flex;justify-content:space-between;padding:8px 0;border-bottom:1px solid #eee;font-size:13px"><span>\'+name+\' x\'+(i.qty||1)+\'</span><span>\'+fp((i.price||0)*(i.qty||1))+\'</span></div>\';\n')
        new_lines.append('    });\n')
        new_lines.append('    document.getElementById("orderItems").innerHTML=list;\n')
        new_lines.append('  }).catch(function(){\n')
        new_lines.append('    var list="";\n')
        new_lines.append('    cart.forEach(function(i){\n')
        new_lines.append('      list+=\'<div style="display:flex;justify-content:space-between;padding:8px 0;border-bottom:1px solid #eee;font-size:13px"><span>\'+(i.name||"商品")+\' x\'+(i.qty||1)+\'</span><span>\'+fp((i.price||0)*(i.qty||1))+\'</span></div>\';\n')
        new_lines.append('    });\n')
        new_lines.append('    document.getElementById("orderItems").innerHTML=list;\n')
        new_lines.append('  });\n')
    elif i < 194 or i > 198:  # 跳过第 195-199 行
        new_lines.append(line)

with open('/www/wwwroot/lenscabin.com/checkout.html', 'w', encoding='utf-8') as f:
    f.writelines(new_lines)

print('修改成功')

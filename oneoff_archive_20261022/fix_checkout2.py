#!/usr/bin/env python3
# -*- coding: utf-8 -*-
import re

with open('/www/wwwroot/lenscabin.com/checkout.html', 'r', encoding='utf-8') as f:
    content = f.read()

# 找到需要替换的部分
old_pattern = r'var list="";\s*cart\.forEach\(function\(i\)\{[^}]*document\.getElementById\("orderItems"\)\.innerHTML=list;'

new_code = '''// 从接口获取商品名称，避免购物车里的乱码
  fetch('/api/v1/public/products').then(function(r){return r.json()}).then(function(d){
    var products=d.data||[];
    var list="";
    cart.forEach(function(i){
      var p=products.find(function(x){return x.id===i.id});
      var name=p?p.name:(i.name||"商品");
      list+='<div style="display:flex;justify-content:space-between;padding:8px 0;border-bottom:1px solid #eee;font-size:13px"><span>'+name+' x'+(i.qty||1)+'</span><span>'+fp((i.price||0)*(i.qty||1))+'</span></div>';
    });
    document.getElementById("orderItems").innerHTML=list;
  }).catch(function(){
    var list="";
    cart.forEach(function(i){
      list+='<div style="display:flex;justify-content:space-between;padding:8px 0;border-bottom:1px solid #eee;font-size:13px"><span>'+(i.name||"商品")+' x'+(i.qty||1)+'</span><span>'+fp((i.price||0)*(i.qty||1))+'</span></div>';
    });
    document.getElementById("orderItems").innerHTML=list;
  });'''

content = re.sub(old_pattern, new_code, content)

with open('/www/wwwroot/lenscabin.com/checkout.html', 'w', encoding='utf-8') as f:
    f.write(content)

print('修改成功')

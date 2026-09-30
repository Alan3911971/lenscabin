# -*- coding: utf-8 -*-
import io
p = r'D:\workspace-java\lenscabin-platform\mod-site-api\src\main\java\com\lenscabin\api\controller\ApiAuthController.java'
c = io.open(p, encoding='utf-8').read()
print('phone check:', '手机号已被注册' in c)
print('LC-DU-001 mark:', 'LC-DU-001' in c)
print('setPhone(phone):', 'user.setPhone(phone);' in c)
print('old body.get(phone):', 'user.setPhone(body.get("phone"));' in c)
print('username check still there:', '用户名已存在' in c)

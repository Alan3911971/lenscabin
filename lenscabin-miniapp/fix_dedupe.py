# -*- coding: utf-8 -*-
import io

p = r'D:\workspace-java\lenscabin-platform\mod-site-api\src\main\java\com\lenscabin\api\controller\ApiAuthController.java'
c = io.open(p, encoding='utf-8').read()
nl = '\r\n' if '\r\n' in c else '\n'

old = nl.join([
    "        if (userRepo.findByUsername(username).isPresent()) {",
    "            AuditLogger.audit(AuditLogger.Module.SITE, \"user.register\", null, username,",
    "                    AuditLogger.Result.FAIL, \"用户名已存在\", null, null, null, null);",
    "            r.put(\"success\", false); r.put(\"error\", \"用户名已存在\");",
    "            return ResponseEntity.ok(r);",
    "        }",
    "        User user = new User();",
    "        user.setSiteId(1L); user.setUsername(username);",
    "        user.setPassword(encoder.encode(password));",
    "        user.setPhone(body.get(\"phone\")); user.setRole(\"USER\");",
])

new = nl.join([
    "        if (userRepo.findByUsername(username).isPresent()) {",
    "            AuditLogger.audit(AuditLogger.Module.SITE, \"user.register\", null, username,",
    "                    AuditLogger.Result.FAIL, \"用户名已存在\", null, null, null, null);",
    "            r.put(\"success\", false); r.put(\"error\", \"用户名已存在\");",
    "            return ResponseEntity.ok(r);",
    "        }",
    "        // LC-DU-001: 手机号唯一性校验，防止同一手机号重复注册",
    "        String phone = body.get(\"phone\");",
    "        if (phone != null && !phone.isBlank() && userRepo.findByPhone(phone).isPresent()) {",
    "            AuditLogger.audit(AuditLogger.Module.SITE, \"user.register\", null, username,",
    "                    AuditLogger.Result.FAIL, \"手机号已被注册\", null, null, null, null);",
    "            r.put(\"success\", false); r.put(\"error\", \"手机号已被注册\");",
    "            return ResponseEntity.ok(r);",
    "        }",
    "        User user = new User();",
    "        user.setSiteId(1L); user.setUsername(username);",
    "        user.setPassword(encoder.encode(password));",
    "        user.setPhone(phone); user.setRole(\"USER\");",
])

if old in c:
    c = c.replace(old, new)
    io.open(p, 'w', encoding='utf-8', newline='').write(c)
    print('OK register phone check added')
else:
    print('FAIL pattern not found')

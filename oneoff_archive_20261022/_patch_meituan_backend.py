# -*- coding: utf-8 -*-
"""LC-MEITUAN-PHONE-1010 后端改造：
美团创作者开放平台（czz.meituan.com/new/login）登录页只有「手机号 + 短信验证码」、没有二维码，
所以新增「手机号登录模式」：前端先收手机号 → 后端校验后写 phone_<slot>.txt → 脚本读取并完成登录。

改动集中在 MerchantPlatformAccountController：
  A) 新增 PHONE_LOGIN 常量（唯一数据源，前端不写死）
  B) scan-start 收 phone 参数：校验 11 位、清理旧 phone 文件、写 phone_<slot>.txt
  C) scan-platforms 多返回 phoneLogin 清单
纯增量，不动任何现有扫码逻辑。
"""
import io, sys

JAVA = 'mod-merchant/src/main/java/com/lenscabin/merchant/controller/MerchantPlatformAccountController.java'


def rd(p):
    s = io.open(p, encoding='utf-8', newline='').read()
    return s.replace('\r\n', '\n'), (s.count('\r\n') * 2 > s.count('\n'))


def wr(p, s, crlf):
    if crlf:
        s = s.replace('\n', '\r\n')
    io.open(p, 'w', encoding='utf-8', newline='').write(s)


def sub1(s, old, new, tag):
    n = s.count(old)
    if n != 1:
        raise AssertionError('%s 命中 %d 次（应为 1）\n---old---\n%s' % (tag, n, old[:200]))
    return s.replace(old, new, 1)


s, crlf = rd(JAVA)
print('Java CRLF =', crlf)

# ---------- A) PHONE_LOGIN 常量 ----------
A_OLD = """    public static final java.util.Set<String> SCAN_BLOCKED = java.util.Set.of(
            "MOMO"
        );
"""
A_NEW = """    public static final java.util.Set<String> SCAN_BLOCKED = java.util.Set.of(
            "MOMO"
        );

    /** 2026-10-10 新增：手机号登录模式。这些平台的登录页根本没有二维码，只有「手机号 + 短信验证码」
     *  （实测美团创作者开放平台 czz.meituan.com/new/login 无滑块风控，可全程自动化）。
     *  流程：前端先弹手机号输入窗 → 后端校验后写 phone_<slot>.txt → 脚本读取、填号、点「发送验证码」
     *  → 用户回填验证码 → 脚本提交完成登录。验证码环节复用扫码那套 sms_req / sms-code 契约。
     *  唯一数据源：前端由 /scan-platforms 的 phoneLogin 字段决定谁走这个模式，不写死。 */
    public static final java.util.Set<String> PHONE_LOGIN = java.util.Set.of(
            "MEITUAN"
        );
"""
s = sub1(s, A_OLD, A_NEW, 'A PHONE_LOGIN 常量')

# ---------- B1) scan-start 清理旧 phone 文件 ----------
B1_OLD = """                    + " /tmp/scan_bind/sms_req_" + slot + " /tmp/scan_bind/sms_retry_" + slot
                    + " /tmp/scan_bind/sms_code_" + slot + ".txt");"""
B1_NEW = """                    + " /tmp/scan_bind/sms_req_" + slot + " /tmp/scan_bind/sms_retry_" + slot
                    + " /tmp/scan_bind/sms_code_" + slot + ".txt"
                    // 2026-10-10 手机号登录：上一次填的手机号必须清掉，否则脚本会拿旧号码去发短信
                    + " /tmp/scan_bind/phone_" + slot + ".txt");"""
s = sub1(s, B1_OLD, B1_NEW, 'B1 清理 phone 文件')

# ---------- B2) scan-start 收 phone 参数并写文件 ----------
B2_OLD = """        String accountName = body.get("accountName") == null ? "" : body.get("accountName").toString().trim();
        if (!accountName.isEmpty()) PENDING_NAMES.put(slot, accountName);"""
B2_NEW = """        String accountName = body.get("accountName") == null ? "" : body.get("accountName").toString().trim();
        if (!accountName.isEmpty()) PENDING_NAMES.put(slot, accountName);
        /* 2026-10-10 手机号登录模式：前端先收手机号再启动脚本。
           号码写进 phone_<slot>.txt 交给脚本（脚本是独立进程，只能靠文件传参）。 */
        String phone = body.get("phone") == null ? "" : body.get("phone").toString().trim();
        if (!phone.isEmpty()) {
            if (!PHONE_LOGIN.contains(code)) {
                return Map.of("success", false, "message", name + " 不支持手机号登录");
            }
            // 只认中国大陆 11 位手机号，别让脏数据进脚本
            if (!phone.matches("1[3-9]\\\\d{9}")) {
                return Map.of("success", false, "message", "请填写正确的 11 位手机号");
            }
            writeMark("phone_" + slot + ".txt", phone);
            log.info("scan_start {} slot={} phone mode, phone={}****{}", name, slot,
                    phone.substring(0, 3), phone.substring(7));
        }"""
s = sub1(s, B2_OLD, B2_NEW, 'B2 phone 参数')

# ---------- C) scan-platforms 返回 phoneLogin ----------
C_OLD = """        return Map.of("success", true, "platforms", new ArrayList<>(SCAN_SUPPORTED),
                "blocked", new ArrayList<>(SCAN_BLOCKED));"""
C_NEW = """        return Map.of("success", true, "platforms", new ArrayList<>(SCAN_SUPPORTED),
                "blocked", new ArrayList<>(SCAN_BLOCKED),
                // 2026-10-10 手机号登录模式平台清单，前端据此决定先弹手机号窗还是直接扫码
                "phoneLogin", new ArrayList<>(PHONE_LOGIN));"""
s = sub1(s, C_OLD, C_NEW, 'C scan-platforms')

wr(JAVA, s, crlf)

# ---------- 回读校验 ----------
s2 = io.open(JAVA, encoding='utf-8').read()
checks = {
    'PHONE_LOGIN 常量': 'PHONE_LOGIN = java.util.Set.of' in s2,
    'phone 参数校验': 'phone.matches("1[3-9]' in s2,
    '写 phone 文件': 'writeMark("phone_" + slot + ".txt", phone)' in s2,
    '清理 phone 文件': '/tmp/scan_bind/phone_" + slot + ".txt' in s2,
    'phoneLogin 返回': '"phoneLogin", new ArrayList<>(PHONE_LOGIN)' in s2,
}
print('--- 校验 ---')
for k, v in checks.items():
    print('  %-16s %s' % (k, 'OK' if v else 'FAIL'))
assert all(checks.values()), '有校验项未通过'
print('OK')

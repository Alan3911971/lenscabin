#!/usr/bin/env python3
import subprocess, sys
try:
    import bcrypt
except ImportError:
    try:
        import bcrypt as _unused  # noqa
    except Exception:
        print('NO_BCRYPT_MODULE')
        sys.exit(0)
out = subprocess.run(
    ["mysql", "-ulenscabin_com", "-p${DB_PASSWORD:CHANGE_ME_SEE_SERVER}", "lenscabin_com", "-N", "-e",
     "SELECT password FROM lc_user WHERE username='admin' AND role='FACTORY_ADMIN' LIMIT 1"],
    capture_output=True, text=True)
h = out.stdout.strip()
print('hash_len', len(h))
for pw in ['admin123', '123456', 'admin', 'password', 'lenscabin', 'lenscabin123', 'LensCabin123', '12345678']:
    try:
        print(pw, bcrypt.checkpw(pw.encode(), h.encode()))
    except Exception as e:
        print(pw, 'ERR', e)

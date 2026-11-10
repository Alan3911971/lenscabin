-- 密钥已于 2026-11-10 移除（不再入库）；执行前用占位符注入，勿再写字面量
﻿UPDATE lc_volc_account SET access_key='__REDACTED_54267127__', secret_key='__REDACTED_13e651d8__' WHERE id=1;
SELECT id, account_phone, account_name, access_key, secret_key FROM lc_volc_account WHERE id=1;

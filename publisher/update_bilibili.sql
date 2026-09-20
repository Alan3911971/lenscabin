UPDATE lc_platform_account SET status='ACTIVE', last_active_at=NOW(), bind_at=NOW() WHERE platform='BILIBILI';
SELECT platform, status, last_active_at FROM lc_platform_account;

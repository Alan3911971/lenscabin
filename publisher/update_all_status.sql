UPDATE lc_platform_account SET status='ACTIVE', last_active_at=NOW(), bind_at=NOW() WHERE platform='DOUYIN';
UPDATE lc_platform_account SET status='ACTIVE', last_active_at=NOW(), bind_at=NOW() WHERE platform='KUAISHOU';
SELECT platform, status, last_active_at FROM lc_platform_account;

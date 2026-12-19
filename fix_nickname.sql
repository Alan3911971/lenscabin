UPDATE lc_user 
SET nickname = 'Alan' 
WHERE phone = '13851918986';

SELECT id, nickname, phone, openid 
FROM lc_user 
WHERE phone = '13851918986';

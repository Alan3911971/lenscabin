UPDATE lc_merchant_product 
SET main_image = '/static/uploads/glasses_placeholder.svg' 
WHERE main_image IS NULL OR main_image = '' OR main_image LIKE '%placeholder%';

SELECT id, name, main_image FROM lc_merchant_product LIMIT 10;

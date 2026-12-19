SELECT id, name, main_image FROM lc_merchant_product WHERE main_image IS NULL OR main_image = '' OR main_image LIKE '%placeholder%' LIMIT 20;

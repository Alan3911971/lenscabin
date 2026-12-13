SELECT id, name, type, product_category, stock, COALESCE(main_image,''), COALESCE(spec_json,'') FROM lc_merchant_product WHERE status='ACTIVE' ORDER BY id;

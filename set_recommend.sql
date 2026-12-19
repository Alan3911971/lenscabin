UPDATE lc_merchant_product SET is_recommend=1, is_new=0, is_hot=0 WHERE id=1;
SELECT id, name, is_recommend, is_new, is_hot FROM lc_merchant_product WHERE id=1;

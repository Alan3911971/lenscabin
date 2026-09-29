SELECT COLUMN_NAME FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = 'lenscabin_com' AND TABLE_NAME = 'lc_spectacle_order'
AND COLUMN_NAME IN ('processing_status','processing_progress','processing_node','processor_name','express_company','express_no');

SELECT id, store_name, bind_domain, status FROM lc_store WHERE bind_domain IS NOT NULL AND bind_domain != '' LIMIT 20;

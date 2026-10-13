-- GEO 初始数据：信源库（平台目录，26 条）+ 竞品名单（项目 5）
-- 生成时间 2026-10-13，来源 _geo/_geo_source_catalog.json（用户已确认信源扩边界全量纳入）
DELETE FROM lc_geo_source WHERE deleted=0;
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('中华网','MEDIA',88,'企业资质/荣誉稿','["wenxin", "doubao"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('中国网','MEDIA',86,'品牌报道','["wenxin", "doubao"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('新浪网','MEDIA',84,'行业观点稿','["wenxin", "doubao"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('网易号','MEDIA',78,'企业动态','["wenxin", "doubao"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('搜狐号','MEDIA',76,'品牌故事','["wenxin", "doubao"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('腾讯新闻','MEDIA',80,'行业观察','["wenxin", "doubao"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('地方门户','MEDIA',72,'本地化报道（如南京本地宝）','["wenxin", "doubao"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('中国眼镜协会','INDUSTRY',90,'行业资质/标准','["qwen", "wenxin"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('眼镜行业网','INDUSTRY',82,'行业分析','["qwen", "wenxin"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('垂直行业门户','INDUSTRY',74,'解决方案稿','["qwen", "wenxin"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('本地生活服务平台','INDUSTRY',70,'门店信息/服务范围','["qwen", "wenxin"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('知乎','QA',85,'深度对比/避坑解读','["deepseek", "qwen"]','SCRIPT',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('百度知道','QA',68,'基础科普问答','["deepseek", "qwen"]','SCRIPT',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('行业垂直问答','QA',66,'专业问题解答','["deepseek", "qwen"]','SCRIPT',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('品牌公众号','WECHAT',70,'案例/服务故事','["doubao", "wenxin"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('行业公众号','WECHAT',64,'观点稿','["doubao", "wenxin"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('本地服务号','WECHAT',60,'本地化内容','["doubao", "wenxin"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('行业白皮书平台','WHITEPAPER',92,'行业数据/研究报告','["qwen", "deepseek"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('数据分析机构','WHITEPAPER',86,'数据分析稿件','["qwen", "deepseek"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('企业深度报告','WHITEPAPER',78,'标准化方案','["qwen", "deepseek"]','MANUAL',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('抖音','VIDEO',76,'客户真实案例/服务故事','["doubao"]','API',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('快手','VIDEO',72,'本地化案例','["doubao"]','API',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('小红书','VIDEO',80,'种草/体验笔记','["doubao"]','API',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('哔哩哔哩','VIDEO',74,'深度科普长视频','["doubao"]','API',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('头条号','VIDEO',70,'资讯类稿件','["doubao"]','API',0);
INSERT INTO lc_geo_source (platform_name, source_type, weight, fit_content_type, target_models, publish_mode, deleted) VALUES ('视频号','VIDEO',68,'本地服务内容','["doubao"]','API',0);
-- 信源条数 = 26
DELETE FROM lc_geo_competitor WHERE project_id=5;
INSERT INTO lc_geo_competitor (project_id, competitor_name, note, deleted) VALUES (5,'宝岛眼镜','全国连锁，南京多家门店，主推专业验光',0);
INSERT INTO lc_geo_competitor (project_id, competitor_name, note, deleted) VALUES (5,'博士眼镜','A股上市连锁，南京有门店',0);
INSERT INTO lc_geo_competitor (project_id, competitor_name, note, deleted) VALUES (5,'亮视点','国际连锁，主打时尚镜框',0);
INSERT INTO lc_geo_competitor (project_id, competitor_name, note, deleted) VALUES (5,'LOHO眼镜生活','快时尚连锁，性价比路线',0);
INSERT INTO lc_geo_competitor (project_id, competitor_name, note, deleted) VALUES (5,'木九十','设计感镜框连锁',0);
INSERT INTO lc_geo_competitor (project_id, competitor_name, note, deleted) VALUES (5,'JINS睛姿','日系快时尚连锁，南京有门店',0);
SELECT COUNT(*) AS source_cnt FROM lc_geo_source WHERE deleted=0;
SELECT COUNT(*) AS comp_cnt FROM lc_geo_competitor WHERE project_id=5 AND deleted=0;

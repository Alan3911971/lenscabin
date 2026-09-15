-- ============================================================
-- AI Agent 草稿表 - 15张
-- 数据库：lenscabin_com
-- 前缀：ai_
-- 创建日期：2026-09-15
-- ============================================================

-- 通用字段说明（所有草稿表均包含）：
-- id              BIGINT PK AUTO_INCREMENT
-- store_id        BIGINT 门店ID
-- factory_id      BIGINT 商家ID（冗余）
-- agent_type      VARCHAR(50) 生成此草稿的Agent类型
-- draft_status    VARCHAR(20) PENDING(待审核)/REJECTED(已驳回)/APPROVED(已通过)/APPLIED(已生效)
-- audit_admin_id  BIGINT 审核人ID
-- audit_remark    VARCHAR(500) 审核备注
-- audit_time      DATETIME 审核时间
-- created_by      BIGINT 创建人（提交者）
-- created_at      DATETIME 创建时间
-- updated_at      DATETIME 更新时间

-- ============================================================
-- 1. 退款赔付草稿
-- ============================================================
CREATE TABLE IF NOT EXISTS `ai_refund_compensate_draft` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `store_id` BIGINT NOT NULL,
    `factory_id` BIGINT DEFAULT NULL,
    `agent_type` VARCHAR(50) DEFAULT 'CUSTOMER_SERVICE',
    `draft_status` VARCHAR(20) DEFAULT 'PENDING',
    `audit_admin_id` BIGINT DEFAULT NULL,
    `audit_remark` VARCHAR(500) DEFAULT NULL,
    `audit_time` DATETIME DEFAULT NULL,
    `created_by` BIGINT DEFAULT NULL,
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `order_no` VARCHAR(64) DEFAULT NULL COMMENT '关联订单号',
    `customer_name` VARCHAR(100) DEFAULT NULL COMMENT '客户姓名',
    `customer_phone` VARCHAR(20) DEFAULT NULL COMMENT '客户手机号',
    `refund_type` VARCHAR(20) DEFAULT NULL COMMENT '退款/赔付/补偿',
    `amount` DECIMAL(10,2) DEFAULT 0.00 COMMENT '金额',
    `compensation_type` VARCHAR(20) DEFAULT NULL COMMENT '补偿方式：余额/优惠券/现金',
    `reason` TEXT COMMENT '问题原因',
    `solution` TEXT COMMENT '处理方案',
    `evidence_images` TEXT COMMENT '证据图片URL列表（JSON数组）',
    `problem_type` VARCHAR(50) DEFAULT NULL COMMENT '问题类型：质量/物流/尺寸/佩戴不适/其他',
    PRIMARY KEY (`id`),
    KEY `idx_store_id` (`store_id`),
    KEY `idx_draft_status` (`draft_status`),
    KEY `idx_order_no` (`order_no`),
    KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI退款赔付草稿';

-- ============================================================
-- 2. bug处理工单
-- ============================================================
CREATE TABLE IF NOT EXISTS `ai_bug_task` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `store_id` BIGINT NOT NULL,
    `factory_id` BIGINT DEFAULT NULL,
    `agent_type` VARCHAR(50) DEFAULT 'CUSTOMER_SERVICE',
    `draft_status` VARCHAR(20) DEFAULT 'PENDING',
    `audit_admin_id` BIGINT DEFAULT NULL,
    `audit_remark` VARCHAR(500) DEFAULT NULL,
    `audit_time` DATETIME DEFAULT NULL,
    `created_by` BIGINT DEFAULT NULL,
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `bug_type` VARCHAR(50) DEFAULT NULL COMMENT 'bug类型：前端样式/功能异常/数据错误',
    `page_url` VARCHAR(500) DEFAULT NULL COMMENT '页面URL',
    `title` VARCHAR(200) DEFAULT NULL COMMENT 'bug标题',
    `description` TEXT COMMENT '问题描述',
    `screenshot` VARCHAR(500) DEFAULT NULL COMMENT '截图URL',
    `priority` VARCHAR(20) DEFAULT 'LOW' COMMENT '优先级：LOW/MEDIUM/HIGH/URGENT',
    `fix_suggestion` TEXT COMMENT '修复建议',
    `assignee_id` BIGINT DEFAULT NULL COMMENT '分配处理人',
    `fix_status` VARCHAR(20) DEFAULT 'PENDING' COMMENT '处理状态：PENDING/PROCESSING/FIXED/VERIFIED/CLOSED',
    PRIMARY KEY (`id`),
    KEY `idx_store_id` (`store_id`),
    KEY `idx_priority` (`priority`),
    KEY `idx_fix_status` (`fix_status`),
    KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI bug处理工单';

-- ============================================================
-- 3. 店铺装修草稿
-- ============================================================
CREATE TABLE IF NOT EXISTS `ai_store_decorate_draft` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `store_id` BIGINT NOT NULL,
    `factory_id` BIGINT DEFAULT NULL,
    `agent_type` VARCHAR(50) DEFAULT 'TECH',
    `draft_status` VARCHAR(20) DEFAULT 'PENDING',
    `audit_admin_id` BIGINT DEFAULT NULL,
    `audit_remark` VARCHAR(500) DEFAULT NULL,
    `audit_time` DATETIME DEFAULT NULL,
    `created_by` BIGINT DEFAULT NULL,
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `page_type` VARCHAR(50) DEFAULT NULL COMMENT '页面类型：首页/详情页/活动页',
    `page_name` VARCHAR(200) DEFAULT NULL COMMENT '页面名称',
    `layout_config` TEXT COMMENT '布局配置（JSON）',
    `style_config` TEXT COMMENT '样式配置（JSON）',
    `html_snippet` TEXT COMMENT 'HTML片段',
    `css_snippet` TEXT COMMENT 'CSS片段',
    `description` TEXT COMMENT '装修说明',
    PRIMARY KEY (`id`),
    KEY `idx_store_id` (`store_id`),
    KEY `idx_page_type` (`page_type`),
    KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI店铺装修草稿';

-- ============================================================
-- 4. 角色权限调整草稿
-- ============================================================
CREATE TABLE IF NOT EXISTS `ai_role_adjust_draft` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `store_id` BIGINT NOT NULL,
    `factory_id` BIGINT DEFAULT NULL,
    `agent_type` VARCHAR(50) DEFAULT 'TECH',
    `draft_status` VARCHAR(20) DEFAULT 'PENDING',
    `audit_admin_id` BIGINT DEFAULT NULL,
    `audit_remark` VARCHAR(500) DEFAULT NULL,
    `audit_time` DATETIME DEFAULT NULL,
    `created_by` BIGINT DEFAULT NULL,
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `target_user_id` BIGINT DEFAULT NULL COMMENT '目标用户ID',
    `target_username` VARCHAR(100) DEFAULT NULL COMMENT '目标用户名',
    `current_role` VARCHAR(50) DEFAULT NULL COMMENT '当前角色',
    `target_role` VARCHAR(50) DEFAULT NULL COMMENT '目标角色',
    `permission_changes` TEXT COMMENT '权限变更明细（JSON）',
    `reason` TEXT COMMENT '调整原因',
    PRIMARY KEY (`id`),
    KEY `idx_store_id` (`store_id`),
    KEY `idx_target_user` (`target_user_id`),
    KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI角色权限调整草稿';

-- ============================================================
-- 5. 预开单草稿
-- ============================================================
CREATE TABLE IF NOT EXISTS `ai_sales_agent_order_draft` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `store_id` BIGINT NOT NULL,
    `factory_id` BIGINT DEFAULT NULL,
    `agent_type` VARCHAR(50) DEFAULT 'ORDER_ASSIST',
    `draft_status` VARCHAR(20) DEFAULT 'PENDING',
    `audit_admin_id` BIGINT DEFAULT NULL,
    `audit_remark` VARCHAR(500) DEFAULT NULL,
    `audit_time` DATETIME DEFAULT NULL,
    `created_by` BIGINT DEFAULT NULL,
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `customer_name` VARCHAR(100) DEFAULT NULL COMMENT '客户姓名',
    `customer_phone` VARCHAR(20) DEFAULT NULL COMMENT '客户手机号',
    `customer_photo` VARCHAR(500) DEFAULT NULL COMMENT '客户面部照片URL',
    `prescription` TEXT COMMENT '验光处方信息（JSON：球镜/柱镜/轴位/瞳距/近用ADD）',
    `prescription_image` VARCHAR(500) DEFAULT NULL COMMENT '验光单照片URL',
    `frame_id` BIGINT DEFAULT NULL COMMENT '镜架商品ID',
    `frame_name` VARCHAR(200) DEFAULT NULL COMMENT '镜架名称',
    `frame_price` DECIMAL(10,2) DEFAULT 0.00 COMMENT '镜架价格',
    `lens_id` BIGINT DEFAULT NULL COMMENT '镜片商品ID',
    `lens_name` VARCHAR(200) DEFAULT NULL COMMENT '镜片名称',
    `lens_price` DECIMAL(10,2) DEFAULT 0.00 COMMENT '镜片价格',
    `processing_fee` DECIMAL(10,2) DEFAULT 0.00 COMMENT '加工费',
    `discount_amount` DECIMAL(10,2) DEFAULT 0.00 COMMENT '折扣金额',
    `discount_reason` VARCHAR(500) DEFAULT NULL COMMENT '折扣原因',
    `total_amount` DECIMAL(10,2) DEFAULT 0.00 COMMENT '合计金额',
    `guide_id` BIGINT DEFAULT NULL COMMENT '导购ID',
    `guide_name` VARCHAR(100) DEFAULT NULL COMMENT '导购姓名',
    `recommend_reason` TEXT COMMENT 'AI推荐理由',
    `formal_order_id` BIGINT DEFAULT NULL COMMENT '审核通过后生成的正式订单ID',
    `pay_qr_code` VARCHAR(500) DEFAULT NULL COMMENT '付款二维码URL',
    PRIMARY KEY (`id`),
    KEY `idx_store_id` (`store_id`),
    KEY `idx_customer_phone` (`customer_phone`),
    KEY `idx_guide_id` (`guide_id`),
    KEY `idx_draft_status` (`draft_status`),
    KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI预开单草稿';

-- ============================================================
-- 6. 商品批量上架草稿（主表）
-- ============================================================
CREATE TABLE IF NOT EXISTS `ai_batch_goods_draft` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `store_id` BIGINT NOT NULL,
    `factory_id` BIGINT DEFAULT NULL,
    `agent_type` VARCHAR(50) DEFAULT 'PRODUCT_IMPORT',
    `draft_status` VARCHAR(20) DEFAULT 'PENDING',
    `audit_admin_id` BIGINT DEFAULT NULL,
    `audit_remark` VARCHAR(500) DEFAULT NULL,
    `audit_time` DATETIME DEFAULT NULL,
    `created_by` BIGINT DEFAULT NULL,
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `batch_no` VARCHAR(64) DEFAULT NULL COMMENT '批次号',
    `total_count` INT DEFAULT 0 COMMENT '总数量',
    `confirmed_count` INT DEFAULT 0 COMMENT '已确认数量',
    `rejected_count` INT DEFAULT 0 COMMENT '已拒绝数量',
    `source_type` VARCHAR(20) DEFAULT NULL COMMENT '来源类型：IMAGE/ZIP/EXCEL',
    `source_file` VARCHAR(500) DEFAULT NULL COMMENT '来源文件URL',
    `category_id` BIGINT DEFAULT NULL COMMENT '默认分类ID',
    `brand_id` BIGINT DEFAULT NULL COMMENT '默认品牌ID',
    PRIMARY KEY (`id`),
    KEY `idx_store_id` (`store_id`),
    KEY `idx_batch_no` (`batch_no`),
    KEY `idx_draft_status` (`draft_status`),
    KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI商品批量上架草稿（主表）';

-- ============================================================
-- 7. 商品批量上架草稿（明细表）
-- ============================================================
CREATE TABLE IF NOT EXISTS `ai_batch_goods_item_draft` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `draft_id` BIGINT NOT NULL COMMENT '关联主表ID',
    `store_id` BIGINT NOT NULL,
    `product_name` VARCHAR(200) DEFAULT NULL COMMENT '商品名称',
    `spec` VARCHAR(200) DEFAULT NULL COMMENT '规格',
    `color` VARCHAR(100) DEFAULT NULL COMMENT '颜色',
    `material` VARCHAR(100) DEFAULT NULL COMMENT '材质',
    `shape` VARCHAR(50) DEFAULT NULL COMMENT '形状',
    `brand` VARCHAR(100) DEFAULT NULL COMMENT '品牌',
    `category_id` BIGINT DEFAULT NULL COMMENT '分类ID',
    `brand_id` BIGINT DEFAULT NULL COMMENT '品牌ID',
    `suggested_price` DECIMAL(10,2) DEFAULT 0.00 COMMENT '建议售价',
    `actual_price` DECIMAL(10,2) DEFAULT 0.00 COMMENT '实际售价（审核时设置）',
    `quantity` INT DEFAULT 0 COMMENT '数量',
    `image_url` VARCHAR(500) DEFAULT NULL COMMENT '商品图片URL',
    `additional_images` TEXT COMMENT '附加图片URL列表（JSON数组）',
    `description` TEXT COMMENT '商品描述',
    `parse_confidence` DECIMAL(5,2) DEFAULT 0.00 COMMENT '识别置信度（0-100）',
    `item_status` VARCHAR(20) DEFAULT 'PENDING' COMMENT '条目状态：PENDING/CONFIRMED/REJECTED',
    `item_remark` VARCHAR(500) DEFAULT NULL COMMENT '条目备注',
    `formal_product_id` BIGINT DEFAULT NULL COMMENT '审核通过后生成的正式商品ID',
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_draft_id` (`draft_id`),
    KEY `idx_store_id` (`store_id`),
    KEY `idx_item_status` (`item_status`),
    KEY `idx_confidence` (`parse_confidence`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI商品批量上架草稿（明细表）';

-- ============================================================
-- 8. 仓库出入库调拨盘点草稿
-- ============================================================
CREATE TABLE IF NOT EXISTS `ai_warehouse_inout_draft` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `store_id` BIGINT NOT NULL,
    `factory_id` BIGINT DEFAULT NULL,
    `agent_type` VARCHAR(50) DEFAULT 'WAREHOUSE',
    `draft_status` VARCHAR(20) DEFAULT 'PENDING',
    `audit_admin_id` BIGINT DEFAULT NULL,
    `audit_remark` VARCHAR(500) DEFAULT NULL,
    `audit_time` DATETIME DEFAULT NULL,
    `created_by` BIGINT DEFAULT NULL,
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `biz_type` VARCHAR(20) DEFAULT NULL COMMENT '业务类型：INBOUND入库/OUTBOUND出库/TRANSFER调拨/STOCKTAKE盘点',
    `biz_no` VARCHAR(64) DEFAULT NULL COMMENT '业务单号',
    `warehouse_id` BIGINT DEFAULT NULL COMMENT '仓库ID',
    `warehouse_name` VARCHAR(200) DEFAULT NULL COMMENT '仓库名称',
    `from_warehouse_id` BIGINT DEFAULT NULL COMMENT '调出仓库ID（调拨时）',
    `to_warehouse_id` BIGINT DEFAULT NULL COMMENT '调入仓库ID（调拨时）',
    `supplier_id` BIGINT DEFAULT NULL COMMENT '供应商ID（入库时）',
    `supplier_name` VARCHAR(200) DEFAULT NULL COMMENT '供应商名称',
    `related_order_no` VARCHAR(64) DEFAULT NULL COMMENT '关联订单号（出库时）',
    `items` TEXT COMMENT '商品明细（JSON数组：商品ID/名称/规格/数量/单价/金额）',
    `total_quantity` INT DEFAULT 0 COMMENT '总数量',
    `total_amount` DECIMAL(10,2) DEFAULT 0.00 COMMENT '总金额',
    `profit_quantity` INT DEFAULT 0 COMMENT '盘盈数量（盘点时）',
    `loss_quantity` INT DEFAULT 0 COMMENT '盘亏数量（盘点时）',
    `profit_amount` DECIMAL(10,2) DEFAULT 0.00 COMMENT '盘盈金额',
    `loss_amount` DECIMAL(10,2) DEFAULT 0.00 COMMENT '盘亏金额',
    `diff_rate` DECIMAL(5,2) DEFAULT 0.00 COMMENT '差异率（%）',
    `remark` TEXT COMMENT '备注',
    `source_file` VARCHAR(500) DEFAULT NULL COMMENT '来源文件URL（送货单/盘点表）',
    `formal_biz_id` BIGINT DEFAULT NULL COMMENT '审核通过后生成的正式业务单ID',
    PRIMARY KEY (`id`),
    KEY `idx_store_id` (`store_id`),
    KEY `idx_biz_type` (`biz_type`),
    KEY `idx_biz_no` (`biz_no`),
    KEY `idx_draft_status` (`draft_status`),
    KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI仓库出入库调拨盘点草稿';

-- ============================================================
-- 9. 营销活动草稿
-- ============================================================
CREATE TABLE IF NOT EXISTS `ai_marketing_activity_draft` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `store_id` BIGINT NOT NULL,
    `factory_id` BIGINT DEFAULT NULL,
    `agent_type` VARCHAR(50) DEFAULT 'MARKETING',
    `draft_status` VARCHAR(20) DEFAULT 'PENDING',
    `audit_admin_id` BIGINT DEFAULT NULL,
    `audit_remark` VARCHAR(500) DEFAULT NULL,
    `audit_time` DATETIME DEFAULT NULL,
    `created_by` BIGINT DEFAULT NULL,
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `activity_name` VARCHAR(200) DEFAULT NULL COMMENT '活动名称',
    `activity_type` VARCHAR(20) DEFAULT NULL COMMENT '活动类型：COUPON优惠券/FLASH_SALE秒杀/GROUP_BUY团购/FISSION裂变',
    `activity_config` TEXT COMMENT '完整活动配置参数（JSON）',
    `goods_list` TEXT COMMENT '参与商品ID列表（JSON数组）',
    `activity_desc` TEXT COMMENT '活动描述、规则文案',
    `poster_copy` TEXT COMMENT '海报文案',
    `start_time` DATETIME DEFAULT NULL COMMENT '活动开始时间',
    `end_time` DATETIME DEFAULT NULL COMMENT '活动结束时间',
    `formal_activity_id` BIGINT DEFAULT NULL COMMENT '审核通过后生成的正式活动ID',
    PRIMARY KEY (`id`),
    KEY `idx_store_id` (`store_id`),
    KEY `idx_activity_type` (`activity_type`),
    KEY `idx_draft_status` (`draft_status`),
    KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI营销活动草稿';

-- ============================================================
-- 10. 营销推广物料草稿
-- ============================================================
CREATE TABLE IF NOT EXISTS `ai_marketing_promote_draft` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `store_id` BIGINT NOT NULL,
    `factory_id` BIGINT DEFAULT NULL,
    `agent_type` VARCHAR(50) DEFAULT 'MARKETING',
    `draft_status` VARCHAR(20) DEFAULT 'PENDING',
    `audit_admin_id` BIGINT DEFAULT NULL,
    `audit_remark` VARCHAR(500) DEFAULT NULL,
    `audit_time` DATETIME DEFAULT NULL,
    `created_by` BIGINT DEFAULT NULL,
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `relate_activity_id` BIGINT DEFAULT NULL COMMENT '关联营销活动草稿ID',
    `promote_type` VARCHAR(20) DEFAULT NULL COMMENT '推广类型：EMAIL邮件/GROUP_CHAT社群',
    `email_templates` TEXT COMMENT '多套邮件模板（JSON数组：标题/正文/按钮/签名）',
    `group_words_json` TEXT COMMENT '微信群QQ群多套话术草稿（JSON数组）',
    `send_time_suggestion` VARCHAR(500) DEFAULT NULL COMMENT '发送时间策略建议',
    `ab_test_enabled` TINYINT DEFAULT 0 COMMENT '是否启用A/B测试',
    PRIMARY KEY (`id`),
    KEY `idx_store_id` (`store_id`),
    KEY `idx_promote_type` (`promote_type`),
    KEY `idx_relate_activity` (`relate_activity_id`),
    KEY `idx_draft_status` (`draft_status`),
    KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI营销推广物料草稿';

-- ============================================================
-- 11. 邮件收件人人工维护表
-- ============================================================
CREATE TABLE IF NOT EXISTS `ai_marketing_mail_receiver` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `store_id` BIGINT NOT NULL,
    `factory_id` BIGINT DEFAULT NULL,
    `email` VARCHAR(200) NOT NULL COMMENT '邮箱地址',
    `name` VARCHAR(100) DEFAULT NULL COMMENT '姓名',
    `tag` VARCHAR(100) DEFAULT NULL COMMENT '标签/分组',
    `status` VARCHAR(20) DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE/UNSUBSCRIBED/INVALID',
    `source` VARCHAR(50) DEFAULT NULL COMMENT '来源（人工导入，Agent不爬虫）',
    `remark` VARCHAR(500) DEFAULT NULL COMMENT '备注',
    `created_by` BIGINT DEFAULT NULL,
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_store_email` (`store_id`, `email`),
    KEY `idx_store_id` (`store_id`),
    KEY `idx_tag` (`tag`),
    KEY `idx_status` (`status`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI营销邮件收件人人工维护表';

-- ============================================================
-- 12. 数据运营报表草稿
-- ============================================================
CREATE TABLE IF NOT EXISTS `ai_operation_report_draft` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `store_id` BIGINT NOT NULL,
    `factory_id` BIGINT DEFAULT NULL,
    `agent_type` VARCHAR(50) DEFAULT 'DATA_REPORT',
    `draft_status` VARCHAR(20) DEFAULT 'PENDING',
    `audit_admin_id` BIGINT DEFAULT NULL,
    `audit_remark` VARCHAR(500) DEFAULT NULL,
    `audit_time` DATETIME DEFAULT NULL,
    `created_by` BIGINT DEFAULT NULL,
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `report_name` VARCHAR(200) DEFAULT NULL COMMENT '报表名称',
    `report_type` VARCHAR(20) DEFAULT NULL COMMENT '报表类型：FINANCE财务/OPERATION运营/INVENTORY库存/SALES销售/MARKETING营销',
    `report_content` TEXT COMMENT '报表数据（JSON：表格数据，全部来自数据库真实聚合结果）',
    `chart_data` TEXT COMMENT '图表数据（JSON：ECharts配置）',
    `export_url` VARCHAR(500) DEFAULT NULL COMMENT '导出文件地址',
    `source_query_sql` TEXT COMMENT '溯源标识，记录本次报表对应的基座查询来源SQL',
    `user_query` TEXT COMMENT '用户自然语言查询',
    `status` VARCHAR(20) DEFAULT 'PENDING' COMMENT '状态：PENDING待查看/VIEWED已查看/EXPORTED已导出',
    PRIMARY KEY (`id`),
    KEY `idx_store_id` (`store_id`),
    KEY `idx_report_type` (`report_type`),
    KEY `idx_created_by` (`created_by`),
    KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI数据运营报表草稿';

-- ============================================================
-- 13. 马维斯文案草稿
-- ============================================================
CREATE TABLE IF NOT EXISTS `ai_marvis_content_draft` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `store_id` BIGINT NOT NULL,
    `factory_id` BIGINT DEFAULT NULL,
    `agent_type` VARCHAR(50) DEFAULT 'MARVIS_CONTENT',
    `draft_status` VARCHAR(20) DEFAULT 'PENDING',
    `audit_admin_id` BIGINT DEFAULT NULL,
    `audit_remark` VARCHAR(500) DEFAULT NULL,
    `audit_time` DATETIME DEFAULT NULL,
    `created_by` BIGINT DEFAULT NULL,
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `content_type` VARCHAR(50) DEFAULT NULL COMMENT '内容类型：HOTSPOT热点文案/SEEDING种草文/NOTICE公告',
    `title` VARCHAR(200) DEFAULT NULL COMMENT '标题',
    `content` TEXT COMMENT '正文内容',
    `tags` TEXT COMMENT '标签列表（JSON数组）',
    `source_url` VARCHAR(500) DEFAULT NULL COMMENT '热点来源URL',
    `summary` VARCHAR(500) DEFAULT NULL COMMENT '内容摘要',
    PRIMARY KEY (`id`),
    KEY `idx_store_id` (`store_id`),
    KEY `idx_content_type` (`content_type`),
    KEY `idx_draft_status` (`draft_status`),
    KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI马维斯文案草稿';

-- ============================================================
-- 14. 马维斯音视频素材草稿
-- ============================================================
CREATE TABLE IF NOT EXISTS `ai_marvis_media_draft` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `store_id` BIGINT NOT NULL,
    `factory_id` BIGINT DEFAULT NULL,
    `agent_type` VARCHAR(50) DEFAULT 'MARVIS_VIDEO',
    `draft_status` VARCHAR(20) DEFAULT 'PENDING',
    `audit_admin_id` BIGINT DEFAULT NULL,
    `audit_remark` VARCHAR(500) DEFAULT NULL,
    `audit_time` DATETIME DEFAULT NULL,
    `created_by` BIGINT DEFAULT NULL,
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `media_type` VARCHAR(20) DEFAULT NULL COMMENT '素材类型：IMAGE图片/VIDEO短视频/SUBTITLE字幕/BGM背景音乐',
    `title` VARCHAR(200) DEFAULT NULL COMMENT '标题',
    `script` TEXT COMMENT '脚本/口播文案',
    `file_url` VARCHAR(500) DEFAULT NULL COMMENT '文件URL',
    `thumbnail_url` VARCHAR(500) DEFAULT NULL COMMENT '缩略图URL',
    `duration` INT DEFAULT 0 COMMENT '时长（秒）',
    `related_content_id` BIGINT DEFAULT NULL COMMENT '关联文案草稿ID',
    `scenes` TEXT COMMENT '场景列表（JSON数组）',
    `hashtags` TEXT COMMENT '话题标签（JSON数组）',
    `bgm_url` VARCHAR(500) DEFAULT NULL COMMENT 'BGM文件URL',
    `subtitle_url` VARCHAR(500) DEFAULT NULL COMMENT '字幕文件URL',
    PRIMARY KEY (`id`),
    KEY `idx_store_id` (`store_id`),
    KEY `idx_media_type` (`media_type`),
    KEY `idx_related_content` (`related_content_id`),
    KEY `idx_draft_status` (`draft_status`),
    KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI马维斯音视频素材草稿';

-- ============================================================
-- 15. 马维斯发布任务表
-- ============================================================
CREATE TABLE IF NOT EXISTS `ai_marvis_publish_task` (
    `id` BIGINT NOT NULL AUTO_INCREMENT,
    `store_id` BIGINT NOT NULL,
    `factory_id` BIGINT DEFAULT NULL,
    `agent_type` VARCHAR(50) DEFAULT 'MARVIS_PUBLISH',
    `draft_status` VARCHAR(20) DEFAULT 'PENDING',
    `audit_admin_id` BIGINT DEFAULT NULL,
    `audit_remark` VARCHAR(500) DEFAULT NULL,
    `audit_time` DATETIME DEFAULT NULL,
    `created_by` BIGINT DEFAULT NULL,
    `created_at` DATETIME DEFAULT CURRENT_TIMESTAMP,
    `updated_at` DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `content_id` BIGINT DEFAULT NULL COMMENT '关联文案草稿ID',
    `media_id` BIGINT DEFAULT NULL COMMENT '关联素材草稿ID',
    `platform` VARCHAR(50) DEFAULT NULL COMMENT '发布平台：DOUYIN抖音/WECHAT_CHANNEL视频号/XIAOHONGSHU小红书/WECHAT_MP公众号',
    `title` VARCHAR(200) DEFAULT NULL COMMENT '发布标题',
    `content` TEXT COMMENT '发布正文',
    `tags` TEXT COMMENT '标签列表（JSON数组）',
    `cover_url` VARCHAR(500) DEFAULT NULL COMMENT '封面图URL',
    `video_url` VARCHAR(500) DEFAULT NULL COMMENT '视频文件URL',
    `scheduled_time` DATETIME DEFAULT NULL COMMENT '定时发布时间',
    `publish_type` VARCHAR(20) DEFAULT 'IMMEDIATE' COMMENT '发布类型：IMMEDIATE立即/SCHEDULED定时',
    `status` VARCHAR(20) DEFAULT 'PENDING' COMMENT '状态：PENDING待确认/SCHEDULED已调度/PUBLISHING发布中/PUBLISHED已发布/FAILED失败',
    `platform_response` TEXT COMMENT '平台返回结果（JSON）',
    `platform_post_id` VARCHAR(200) DEFAULT NULL COMMENT '平台返回的作品ID',
    `published_at` DATETIME DEFAULT NULL COMMENT '实际发布时间',
    `error_message` VARCHAR(500) DEFAULT NULL COMMENT '失败原因',
    `retry_count` INT DEFAULT 0 COMMENT '重试次数',
    PRIMARY KEY (`id`),
    KEY `idx_store_id` (`store_id`),
    KEY `idx_platform` (`platform`),
    KEY `idx_status` (`status`),
    KEY `idx_scheduled_time` (`scheduled_time`),
    KEY `idx_created_at` (`created_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='AI马维斯发布任务表';

-- ============================================================
-- 建表完成
-- ============================================================
-- 共15张表：
-- 1. ai_refund_compensate_draft
-- 2. ai_bug_task
-- 3. ai_store_decorate_draft
-- 4. ai_role_adjust_draft
-- 5. ai_sales_agent_order_draft
-- 6. ai_batch_goods_draft
-- 7. ai_batch_goods_item_draft
-- 8. ai_warehouse_inout_draft
-- 9. ai_marketing_activity_draft
-- 10. ai_marketing_promote_draft
-- 11. ai_marketing_mail_receiver
-- 12. ai_operation_report_draft
-- 13. ai_marvis_content_draft
-- 14. ai_marvis_media_draft
-- 15. ai_marvis_publish_task
-- ============================================================

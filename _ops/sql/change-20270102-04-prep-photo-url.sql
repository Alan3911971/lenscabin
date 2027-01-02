-- 2027-01-02 用户授权「全部做完」：加工台备料拍照最小闭环
-- 仅新增一列，复用已有 /merchant/ai-files/** 静态映射与 /opt/lenscabin/uploads/ai 上传根目录
-- MySQL 5.7 不支持 ADD COLUMN IF NOT EXISTS，执行前先查 information_schema 确认列不存在
ALTER TABLE lc_spectacle_order
  ADD COLUMN prep_photo_url VARCHAR(255) NULL COMMENT '门店送厂备料实拍照片相对地址';

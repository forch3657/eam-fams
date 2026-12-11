-- =============================================================
-- 柳讯审批外部字段（P1，2026-12-11）
--
-- 首批只落在入库单/派发单两张表：
--   fixed_asset_doc_lists_inbound
--   fixed_asset_doc_lists_alloc
--
-- 契约真源：fams-frontend/src/services/contract/schema.js
-- 本 DDL 必须与导出的 resources.json 同时生效，否则通用查询会报未知列。
--
-- 用法：mysql --default-character-set=utf8mb4 -h 127.0.0.1 -u root -p fams < 26-liuxun-approval-fields.sql
-- 幂等：检查 information_schema，列已存在则跳过。
-- =============================================================

USE `fams`;

-- 入库单
SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fixed_asset_doc_lists_inbound' AND COLUMN_NAME = 'approval_source');
SET @ddl := IF(@col = 0, 'ALTER TABLE `fixed_asset_doc_lists_inbound` ADD COLUMN `approval_source` VARCHAR(64) NULL COMMENT ''APPROVAL_SOURCE 审批来源，提交时固化'' AFTER `status`', 'SELECT ''inbound.approval_source exists'' AS message');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fixed_asset_doc_lists_inbound' AND COLUMN_NAME = 'external_flow_no');
SET @ddl := IF(@col = 0, 'ALTER TABLE `fixed_asset_doc_lists_inbound` ADD COLUMN `external_flow_no` VARCHAR(255) NULL COMMENT ''柳讯流程编号，回调幂等/关联'' AFTER `approval_source`', 'SELECT ''inbound.external_flow_no exists'' AS message');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fixed_asset_doc_lists_inbound' AND COLUMN_NAME = 'external_draft_id');
SET @ddl := IF(@col = 0, 'ALTER TABLE `fixed_asset_doc_lists_inbound` ADD COLUMN `external_draft_id` VARCHAR(255) NULL COMMENT ''柳讯草稿ID'' AFTER `external_flow_no`', 'SELECT ''inbound.external_draft_id exists'' AS message');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fixed_asset_doc_lists_inbound' AND COLUMN_NAME = 'external_draft_url');
SET @ddl := IF(@col = 0, 'ALTER TABLE `fixed_asset_doc_lists_inbound` ADD COLUMN `external_draft_url` VARCHAR(512) NULL COMMENT ''柳讯草稿链接'' AFTER `external_draft_id`', 'SELECT ''inbound.external_draft_url exists'' AS message');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fixed_asset_doc_lists_inbound' AND COLUMN_NAME = 'external_approval_url');
SET @ddl := IF(@col = 0, 'ALTER TABLE `fixed_asset_doc_lists_inbound` ADD COLUMN `external_approval_url` VARCHAR(512) NULL COMMENT ''柳讯审批单详情链接'' AFTER `external_draft_url`', 'SELECT ''inbound.external_approval_url exists'' AS message');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fixed_asset_doc_lists_inbound' AND COLUMN_NAME = 'external_status');
SET @ddl := IF(@col = 0, 'ALTER TABLE `fixed_asset_doc_lists_inbound` ADD COLUMN `external_status` VARCHAR(255) NULL COMMENT ''柳讯原始状态'' AFTER `external_approval_url`', 'SELECT ''inbound.external_status exists'' AS message');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fixed_asset_doc_lists_inbound' AND COLUMN_NAME = 'hold_reason');
SET @ddl := IF(@col = 0, 'ALTER TABLE `fixed_asset_doc_lists_inbound` ADD COLUMN `hold_reason` VARCHAR(255) NULL COMMENT ''占用原因，如 WITHDRAWN'' AFTER `external_status`', 'SELECT ''inbound.hold_reason exists'' AS message');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 派发单
SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fixed_asset_doc_lists_alloc' AND COLUMN_NAME = 'approval_source');
SET @ddl := IF(@col = 0, 'ALTER TABLE `fixed_asset_doc_lists_alloc` ADD COLUMN `approval_source` VARCHAR(64) NULL COMMENT ''APPROVAL_SOURCE 审批来源，提交时固化'' AFTER `status`', 'SELECT ''alloc.approval_source exists'' AS message');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fixed_asset_doc_lists_alloc' AND COLUMN_NAME = 'external_flow_no');
SET @ddl := IF(@col = 0, 'ALTER TABLE `fixed_asset_doc_lists_alloc` ADD COLUMN `external_flow_no` VARCHAR(255) NULL COMMENT ''柳讯流程编号，回调幂等/关联'' AFTER `approval_source`', 'SELECT ''alloc.external_flow_no exists'' AS message');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fixed_asset_doc_lists_alloc' AND COLUMN_NAME = 'external_draft_id');
SET @ddl := IF(@col = 0, 'ALTER TABLE `fixed_asset_doc_lists_alloc` ADD COLUMN `external_draft_id` VARCHAR(255) NULL COMMENT ''柳讯草稿ID'' AFTER `external_flow_no`', 'SELECT ''alloc.external_draft_id exists'' AS message');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fixed_asset_doc_lists_alloc' AND COLUMN_NAME = 'external_draft_url');
SET @ddl := IF(@col = 0, 'ALTER TABLE `fixed_asset_doc_lists_alloc` ADD COLUMN `external_draft_url` VARCHAR(512) NULL COMMENT ''柳讯草稿链接'' AFTER `external_draft_id`', 'SELECT ''alloc.external_draft_url exists'' AS message');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fixed_asset_doc_lists_alloc' AND COLUMN_NAME = 'external_approval_url');
SET @ddl := IF(@col = 0, 'ALTER TABLE `fixed_asset_doc_lists_alloc` ADD COLUMN `external_approval_url` VARCHAR(512) NULL COMMENT ''柳讯审批单详情链接'' AFTER `external_draft_url`', 'SELECT ''alloc.external_approval_url exists'' AS message');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fixed_asset_doc_lists_alloc' AND COLUMN_NAME = 'external_status');
SET @ddl := IF(@col = 0, 'ALTER TABLE `fixed_asset_doc_lists_alloc` ADD COLUMN `external_status` VARCHAR(255) NULL COMMENT ''柳讯原始状态'' AFTER `external_approval_url`', 'SELECT ''alloc.external_status exists'' AS message');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'fixed_asset_doc_lists_alloc' AND COLUMN_NAME = 'hold_reason');
SET @ddl := IF(@col = 0, 'ALTER TABLE `fixed_asset_doc_lists_alloc` ADD COLUMN `hold_reason` VARCHAR(255) NULL COMMENT ''占用原因，如 WITHDRAWN'' AFTER `external_status`', 'SELECT ''alloc.hold_reason exists'' AS message');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE
FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_NAME IN ('fixed_asset_doc_lists_inbound', 'fixed_asset_doc_lists_alloc')
  AND COLUMN_NAME IN ('approval_source', 'external_flow_no', 'external_draft_id',
                      'external_draft_url', 'external_approval_url', 'external_status', 'hold_reason')
ORDER BY TABLE_NAME, ORDINAL_POSITION;

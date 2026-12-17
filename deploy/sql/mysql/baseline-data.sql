-- ============================================================
-- EAM-FAMS 生产环境「最小基础数据」
-- 用法：在已执行 schema.sql 的 MySQL 库上执行本文件
-- 说明：
--   1) org/角色/管理员为系统运行所需最小集（根公司 C1、根部门 D1、系统管理员 U1、R1~R8 角色预设）；
--   2) 字典（system_dict_types / system_dict_items）为枚举校验与下拉选项所必需，务必导入；
--   3) 演示口令 updbJghM7dKx8Az3J3QF 为明文，应用首次启动时由 DataInitializer 自动 BCrypt 化；
--      上线前请通过「系统管理 → 用户」修改或设置 fams.security.bootstrap-password 强制重置。
--   4) 客户真实的组织架构（公司/部门/人员）请使用「数据导入」功能批量导入，无需在此手工维护。
-- ============================================================
SET NAMES utf8mb4;

-- 根公司
INSERT INTO `org_companies` (`id`, `code`, `name`, `short_name`, `parent_id`, `type`, `credit_code`, `legal_person`, `contact`, `phone`, `address`, `status`, `sort`, `create_by`, `create_time`, `update_by`, `update_time`, `version`) VALUES
('C1', 'GS-0001', '根公司（请改名为客户实际公司）', '根公司', NULL, '有限责任公司', 'X', '负责人', '联系人', '00000000000', '地址', 'ENABLED', 1, 'seed', '2024-01-05 09:00:00', 'seed', '2024-01-05 09:00:00', 1);

-- 根部门
INSERT INTO `org_departments` (`id`, `code`, `name`, `parent_id`, `company_id`, `leader`, `headcount`, `phone`, `status`, `sort`, `create_by`, `create_time`, `update_by`, `update_time`, `version`) VALUES
('D1', 'BM-0001', '默认部门', NULL, 'C1', '负责人', 1, '00000000000', 'ENABLED', 1, 'seed', '2024-01-06 09:00:00', 'seed', '2024-01-06 09:00:00', 1);

-- 系统管理员账号（口令明文，首启自动加密；role_ids 指向 R1 全权限）
INSERT INTO `org_users` (`id`, `username`, `password`, `password_reset_at`, `name`, `company_id`, `dept_id`, `position`, `role_ids`, `phone`, `email`, `status`, `created_at`, `last_login_at`, `create_by`, `create_time`, `update_by`, `update_time`, `version`) VALUES
('U1', 'admin', 'updbJghM7dKx8Az3J3QF', NULL, '系统管理员', 'C1', 'D1', '系统管理员', '["R1"]', '13800000001', 'admin@localhost', 'ENABLED', '2024-01-05 09:00:00', NULL, 'seed', '2024-01-05 09:00:00', 'seed', '2024-01-05 09:00:00', 1);

-- 角色预设（R1 全权限，R2~R8 为业务角色模板）
INSERT INTO `org_roles` (`id`, `code`, `name`, `org_scope`, `data_scope`, `status`, `sort`, `remark`, `permissions`, `create_by`, `create_time`, `update_by`, `update_time`, `version`) VALUES
('R1', 'ROLE_ADMIN', '系统管理员', 'GROUP', 'ALL', 'ENABLED', 1, '拥有全部模块权限', '["fa:view","fa:add","fa:edit","fa:delete","fa:export","fa:inbound","fa:dispatch","fa:borrow","fa:change","fa:dispose","fa:repair","fa:inventory","fa:depreciation","fa:report","fa:settings","lv:view","lv:edit","lv:export","lv:inbound","lv:requisition","lv:return","lv:report","lv:settings","wm:view","wm:todo","wm:alert","wm:overview","wm:message","org:company","org:dept","org:user","org:role","sys:dict","sys:log","sys:workflow","sys:params","sys:message","sys:template","sys:terminal","sys:import"]', 'seed', '2024-01-05 09:00:00', 'seed', '2024-01-05 09:00:00', 1),
('R2', 'ROLE_ASSET', '资产管理员', 'COMPANY', 'COMPANY', 'ENABLED', 2, '资产台账/入库/派发/处置/盘点/低值出入库', '["fa:view","fa:add","fa:edit","fa:export","fa:inbound","fa:dispatch","fa:borrow","fa:change","fa:dispose","fa:repair","fa:inventory","fa:depreciation","fa:report","fa:settings","lv:view","lv:edit","lv:export","lv:inbound","lv:requisition","lv:return","lv:report","lv:settings","wm:view","wm:todo","wm:alert","wm:overview","wm:message"]', 'seed', '2024-01-05 09:05:00', 'seed', '2024-01-05 09:05:00', 1),
('R3', 'ROLE_USER', '资产使用人', 'DEPT', 'DEPT_ONLY', 'ENABLED', 3, '查看台账，发起借出/变更/报修与低值入库/领用/退库', '["fa:view","fa:borrow","fa:change","fa:repair","lv:view","lv:inbound","lv:requisition","lv:return","wm:view","wm:todo","wm:message"]', 'seed', '2024-01-05 09:10:00', 'seed', '2024-01-05 09:10:00', 1),
('R4', 'ROLE_FINANCE', '财务管理员', 'COMPANY', 'COMPANY', 'ENABLED', 4, '折旧计提/报表/导出；WF8 财务复核审批人', '["fa:view","fa:export","fa:depreciation","fa:report","lv:view","lv:report","sys:log","wm:view","wm:todo","wm:overview","wm:message"]', 'seed', '2024-01-05 09:15:00', 'seed', '2024-01-05 09:15:00', 1),
('R5', 'ROLE_LEADER', '部门主管', 'DEPT', 'DEPT', 'ENABLED', 5, '部门负责人审批，不持有台账编辑与派发/盘点执行权', '["fa:view","fa:report","lv:view","lv:requisition","lv:report","wm:view","wm:todo","wm:alert","wm:message"]', 'seed', '2024-01-05 09:20:00', 'seed', '2024-01-05 09:20:00', 1),
('R6', 'ROLE_AUDITOR', '审计员', 'GROUP', 'ALL', 'ENABLED', 6, '只读内审；盘点流程「审计抽查确认」审批人，需 wm:todo 才能处理待办', '["fa:view","fa:export","fa:report","lv:view","lv:report","sys:log","wm:view","wm:todo","wm:overview","wm:message"]', 'seed', '2024-01-05 09:25:00', 'seed', '2024-01-05 09:25:00', 1),
('R7', 'ROLE_VP', '分管副总', 'GROUP', 'ALL', 'ENABLED', 7, '大额资产处置/维修审批，只做审批与报表查看', '["fa:view","fa:report","lv:view","lv:report","wm:view","wm:todo","wm:overview","wm:message"]', 'seed', '2024-01-05 09:30:00', 'seed', '2024-01-05 09:30:00', 1),
('R8', 'ROLE_WAREHOUSE', '仓管员', 'COMPANY', 'COMPANY', 'ENABLED', 8, '低值出入库与 WF1 仓管验收审批人', '["fa:view","fa:inbound","fa:report","lv:view","lv:inbound","lv:requisition","lv:return","lv:report","wm:view","wm:todo","wm:alert","wm:message"]', 'seed', '2024-01-05 09:35:00', 'seed', '2024-01-05 09:35:00', 1);

-- ===== 以下为数据字典（枚举校验 + 下拉选项所必需）=====
INSERT INTO `system_dict_types` (`code`, `name`, `count`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`) VALUES
('asset_status', '资产状态', 6, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('asset_type', '资产分类', 8, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('enable_status', '启停状态', 2, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('doc_status', '单据状态', 5, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('inbound_status', '入库单状态', 3, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('dispatch_status', '派发退库单状态', 2, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('borrow_status', '借出单状态', 3, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('dispose_status', '处置单状态', 2, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('dispose_type', '处置方式', 4, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('change_type', '资产变更类型', 3, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('purchase_mode', '购置方式', 4, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('low_value_status', '低值物品状态', 3, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('low_value_category', '低值资产类别', 4, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('inventory_result', '盘点结果', 4, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('inventory_item_status', '盘点明细状态', 4, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('inventory_counter_status', '盘点单状态', 2, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('inventory_disposal', '盘点异常处理去向', 3, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('depreciation_method', '折旧方法', 4, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('calc_time', '计提频率', 3, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('business_type', '审批业务', 11, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('approve_mode', '审批模式', 3, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('approve_condition', '审批触发条件', 3, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('approve_result', '审批动作结果', 4, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('message_level', '消息级别', 3, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('device_status', '盘点终端状态', 4, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('device_type', '盘点终端类型', 5, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('device_abnormal_type', '终端异常类型', 6, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('param_type', '参数类型', 2, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('data_scope', '角色数据范围', 5, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1),
('org_scope', '角色组织范围', 3, 'ENABLED', NULL, 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1);

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_asset_status_IDLE', '空闲', 'IDLE', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_status'),
('DI_asset_status_IN_USE', '使用中', 'IN_USE', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_status'),
('DI_asset_status_DISPATCHING', '派发中', 'DISPATCHING', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_status'),
('DI_asset_status_BORROWED', '借出中', 'BORROWED', 4, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_status'),
('DI_asset_status_REPAIRING', '维修中', 'REPAIRING', 5, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_status'),
('DI_asset_status_DISPOSING', '处置中', 'DISPOSING', 6, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_status'),
('DI_asset_status_PENDING_INBOUND', '待入库', 'PENDING_INBOUND', 7, 'ENABLED', '盘点盘盈建账后待入库验收', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_status'),
('DI_asset_status_PENDING_WRITE_OFF', '待核销', 'PENDING_WRITE_OFF', 8, 'ENABLED', '盘点盘亏待处置核销', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_status'),
('DI_asset_status_DISPOSED', '已核销', 'DISPOSED', 9, 'ENABLED', '处置审批完结，账面上注销', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_status');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_asset_type_ELECTRONIC', '电子设备', 'ELECTRONIC', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_type'),
('DI_asset_type_MACHINE', '机械设备', 'MACHINE', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_type'),
('DI_asset_type_VEHICLE', '运输设备', 'VEHICLE', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_type'),
('DI_asset_type_FURNITURE', '办公家具', 'FURNITURE', 4, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_type'),
('DI_asset_type_BUILDING', '房屋建筑物', 'BUILDING', 5, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_type'),
('DI_asset_type_SUPPLIES', '办公用品', 'SUPPLIES', 6, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_type'),
('DI_asset_type_MATERIAL', '材料', 'MATERIAL', 7, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_type'),
('DI_asset_type_OTHER', '其他设备', 'OTHER', 8, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'asset_type');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_enable_status_ENABLED', '启用', 'ENABLED', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'enable_status'),
('DI_enable_status_DISABLED', '停用', 'DISABLED', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'enable_status');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_doc_status_DRAFT', '待提交', 'DRAFT', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'doc_status'),
('DI_doc_status_PROCESSING', '进行中', 'PROCESSING', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'doc_status'),
('DI_doc_status_REJECTED', '已驳回', 'REJECTED', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'doc_status'),
('DI_doc_status_REVOKED', '已撤销', 'REVOKED', 4, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'doc_status'),
('DI_doc_status_DONE', '已完结', 'DONE', 5, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'doc_status');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_inbound_status_PENDING', '待验收', 'PENDING', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inbound_status'),
('DI_inbound_status_ACCEPTED', '已验收', 'ACCEPTED', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inbound_status'),
('DI_inbound_status_STORED', '已入库', 'STORED', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inbound_status');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_dispatch_status_DISPATCHED', '已派发', 'DISPATCHED', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'dispatch_status'),
('DI_dispatch_status_RETURNED', '已退库', 'RETURNED', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'dispatch_status');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_borrow_status_BORROWED', '借出中', 'BORROWED', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'borrow_status'),
('DI_borrow_status_OVERDUE', '逾期', 'OVERDUE', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'borrow_status'),
('DI_borrow_status_RETURNED', '已归还', 'RETURNED', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'borrow_status');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_dispose_status_PROCESSING', '处置中', 'PROCESSING', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'dispose_status'),
('DI_dispose_status_DONE', '已完成', 'DONE', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'dispose_status');

-- 处置方式：报废/变卖/捐赠/转让；旧「调拨/其他」停用但保留，兼容历史单据
INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_dispose_type_SCRAP', '报废', 'SCRAP', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-11-09 09:00:00', 1, 'dispose_type'),
('DI_dispose_type_SALE', '变卖', 'SALE', 2, 'ENABLED', '强制财务与审计参与', 'seed', '2026-01-06 09:00:00', 'seed', '2026-11-09 09:00:00', 1, 'dispose_type'),
('DI_dispose_type_DONATE', '捐赠', 'DONATE', 3, 'ENABLED', '强制财务与审计参与', 'seed', '2026-01-06 09:00:00', 'seed', '2026-11-09 09:00:00', 1, 'dispose_type'),
('DI_dispose_type_TRANSFER_OUT', '转让', 'TRANSFER_OUT', 4, 'ENABLED', '仅集团内独立核算主体，出公司即出账', 'seed', '2026-01-06 09:00:00', 'seed', '2026-11-09 09:00:00', 1, 'dispose_type'),
('DI_dispose_type_TRANSFER', '调拨', 'TRANSFER', 5, 'DISABLED', '已停用：公司内部转移走资产变更-调拨', 'seed', '2026-01-06 09:00:00', 'seed', '2026-11-09 09:00:00', 1, 'dispose_type'),
('DI_dispose_type_OTHER', '其他', 'OTHER', 6, 'DISABLED', '已停用：四类处置方式已收敛', 'seed', '2026-01-06 09:00:00', 'seed', '2026-11-09 09:00:00', 1, 'dispose_type');

-- 资产变更类型：调拨/维修/信息更正
INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_change_type_TRANSFER', '调拨', 'TRANSFER', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-11-09 09:00:00', 1, 'change_type'),
('DI_change_type_REPAIR', '维修', 'REPAIR', 2, 'ENABLED', '引入维修中与修毕验收', 'seed', '2026-01-06 09:00:00', 'seed', '2026-11-09 09:00:00', 1, 'change_type'),
('DI_change_type_CORRECTION', '信息更正', 'CORRECTION', 3, 'ENABLED', '须留更正前后快照', 'seed', '2026-01-06 09:00:00', 'seed', '2026-11-09 09:00:00', 1, 'change_type'),
('DI_change_type_OTHER', '其他', 'OTHER', 4, 'DISABLED', '已停用：三类变更已收敛', 'seed', '2026-01-06 09:00:00', 'seed', '2026-11-09 09:00:00', 1, 'change_type');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_purchase_mode_PURCHASE', '购买', 'PURCHASE', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'purchase_mode'),
('DI_purchase_mode_LEASE', '租赁', 'LEASE', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'purchase_mode'),
('DI_purchase_mode_SELF_BUILD', '自建', 'SELF_BUILD', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'purchase_mode'),
('DI_purchase_mode_DONATION', '受赠', 'DONATION', 4, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'purchase_mode');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_low_value_status_NORMAL', '正常', 'NORMAL', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'low_value_status'),
('DI_low_value_status_LOW_STOCK', '低库存', 'LOW_STOCK', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'low_value_status'),
('DI_low_value_status_DISABLED', '停用', 'DISABLED', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'low_value_status');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_low_value_category_OFFICE', '办公用品', 'OFFICE', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'low_value_category'),
('DI_low_value_category_WATER', '水', 'WATER', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'low_value_category'),
('DI_low_value_category_PPE', '劳保用品', 'PPE', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'low_value_category'),
('DI_low_value_category_PAPER', '纸品', 'PAPER', 4, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'low_value_category');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_inventory_result_UNCHECKED', '未盘点', 'UNCHECKED', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inventory_result'),
('DI_inventory_result_MATCHED', '相符', 'MATCHED', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inventory_result'),
('DI_inventory_result_SURPLUS', '盘盈', 'SURPLUS', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inventory_result'),
('DI_inventory_result_LOSS', '盘亏', 'LOSS', 4, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inventory_result');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_inventory_item_status_UNCHECKED', '未盘', 'UNCHECKED', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inventory_item_status'),
('DI_inventory_item_status_CHECKED', '已盘', 'CHECKED', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inventory_item_status'),
('DI_inventory_item_status_LOSS', '盘亏', 'LOSS', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inventory_item_status'),
('DI_inventory_item_status_ABNORMAL', '异常', 'ABNORMAL', 4, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inventory_item_status');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_inventory_counter_status_COUNTING', '盘点中', 'COUNTING', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inventory_counter_status'),
('DI_inventory_counter_status_DONE', '已完成', 'DONE', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inventory_counter_status');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_inventory_disposal_REPAIR', '转维修单', 'REPAIR', 1, 'ENABLED', '盘点异常生成待审维修单', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inventory_disposal'),
('DI_inventory_disposal_CHANGE', '转变更单', 'CHANGE', 2, 'ENABLED', '盘点异常生成待审资产变更单', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inventory_disposal'),
('DI_inventory_disposal_EXPLAINED', '已说明', 'EXPLAINED', 3, 'ENABLED', '异常已在备注说明，不生成派生单据', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'inventory_disposal');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_depreciation_method_STRAIGHT_LINE', '年限平均法', 'STRAIGHT_LINE', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'depreciation_method'),
('DI_depreciation_method_DOUBLE_DECLINE', '双倍余额递减法', 'DOUBLE_DECLINE', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'depreciation_method'),
('DI_depreciation_method_SUM_YEARS', '年数总和法', 'SUM_YEARS', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'depreciation_method'),
('DI_depreciation_method_WORKLOAD', '工作量法', 'WORKLOAD', 4, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'depreciation_method');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_calc_time_MONTHLY', '按月计提', 'MONTHLY', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'calc_time'),
('DI_calc_time_QUARTERLY', '按季计提', 'QUARTERLY', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'calc_time'),
('DI_calc_time_YEARLY', '按年计提', 'YEARLY', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'calc_time');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_business_type_INBOUND', '入库', 'INBOUND', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'business_type'),
('DI_business_type_REQUISITION', '低值领用', 'REQUISITION', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'business_type'),
('DI_business_type_LV_RETURN', '低值退库', 'LV_RETURN', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'business_type'),
('DI_business_type_RETURN', '退库', 'RETURN', 4, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'business_type'),
('DI_business_type_DISPATCH', '派发', 'DISPATCH', 5, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'business_type'),
('DI_business_type_BORROW', '借出', 'BORROW', 6, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'business_type'),
('DI_business_type_TRANSFER', '调拨', 'TRANSFER', 7, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'business_type'),
('DI_business_type_REPAIR', '维修', 'REPAIR', 8, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'business_type'),
('DI_business_type_DISPOSE', '处置', 'DISPOSE', 9, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'business_type'),
('DI_business_type_INVENTORY', '盘点', 'INVENTORY', 10, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'business_type'),
('DI_business_type_CHANGE', '变更', 'CHANGE', 11, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'business_type');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_approve_mode_ANY', '或签', 'ANY', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'approve_mode'),
('DI_approve_mode_SEQUENCE', '依次', 'SEQUENCE', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'approve_mode'),
('DI_approve_mode_ALL', '会签', 'ALL', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'approve_mode');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_approve_condition_NONE', '无条件', 'NONE', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'approve_condition'),
('DI_approve_condition_AMOUNT_GT', '单据金额大于', 'AMOUNT_GT', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'approve_condition'),
('DI_approve_condition_HAS_DIFF', '存在盘点差异', 'HAS_DIFF', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'approve_condition');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_approve_result_SUBMIT', '提交', 'SUBMIT', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'approve_result'),
('DI_approve_result_AGREE', '通过', 'AGREE', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'approve_result'),
('DI_approve_result_REJECT', '驳回', 'REJECT', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'approve_result'),
('DI_approve_result_REVOKE', '撤销', 'REVOKE', 4, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'approve_result'),
('DI_approve_result_WITHDRAW', '撤回', 'WITHDRAW', 5, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'approve_result'),
('DI_approve_result_VOID', '作废', 'VOID', 6, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'approve_result'),
('DI_approve_result_TERMINATE', '终止', 'TERMINATE', 7, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'approve_result');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_message_level_NORMAL', '普通', 'NORMAL', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'message_level'),
('DI_message_level_IMPORTANT', '重要', 'IMPORTANT', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'message_level'),
('DI_message_level_URGENT', '紧急', 'URGENT', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'message_level');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_device_status_ONLINE', '在线', 'ONLINE', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'device_status'),
('DI_device_status_OFFLINE', '离线', 'OFFLINE', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'device_status'),
('DI_device_status_MAINTENANCE', '维护中', 'MAINTENANCE', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'device_status'),
('DI_device_status_DISABLED', '停用', 'DISABLED', 4, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'device_status');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_device_type_PDA', '手持盘点终端', 'PDA', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'device_type'),
('DI_device_type_SCANNER', '无线扫码枪', 'SCANNER', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'device_type'),
('DI_device_type_TABLET', '盘点平板', 'TABLET', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'device_type'),
('DI_device_type_FIXED', '固定读码器', 'FIXED', 4, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'device_type'),
('DI_device_type_OTHER', '其他', 'OTHER', 5, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'device_type');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_device_abnormal_type_UNAUTHORIZED_BIND', '未授权绑定', 'UNAUTHORIZED_BIND', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'device_abnormal_type'),
('DI_device_abnormal_type_OUT_OF_SCOPE', '越权盘点', 'OUT_OF_SCOPE', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'device_abnormal_type'),
('DI_device_abnormal_type_OFFLINE_UPLOAD', '离线数据未上报', 'OFFLINE_UPLOAD', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'device_abnormal_type'),
('DI_device_abnormal_type_TAMPERED', '设备异常拆装', 'TAMPERED', 4, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'device_abnormal_type'),
('DI_device_abnormal_type_DATA_ABNORMAL', '盘点数据异常', 'DATA_ABNORMAL', 5, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'device_abnormal_type'),
('DI_device_abnormal_type_OTHER', '其他', 'OTHER', 6, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'device_abnormal_type');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_param_type_SYSTEM', '系统内置', 'SYSTEM', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'param_type'),
('DI_param_type_CUSTOM', '自定义', 'CUSTOM', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'param_type');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_data_scope_ALL', '全部数据', 'ALL', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'data_scope'),
('DI_data_scope_COMPANY', '本公司及以下', 'COMPANY', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'data_scope'),
('DI_data_scope_DEPT', '本部门及以下', 'DEPT', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'data_scope'),
('DI_data_scope_DEPT_ONLY', '本部门', 'DEPT_ONLY', 4, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'data_scope'),
('DI_data_scope_SELF', '仅本人', 'SELF', 5, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'data_scope');

INSERT INTO `system_dict_items` (`id`, `label`, `value`, `sort`, `status`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`, `dict_code`) VALUES
('DI_org_scope_GROUP', '全集团', 'GROUP', 1, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'org_scope'),
('DI_org_scope_COMPANY', '本公司', 'COMPANY', 2, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'org_scope'),
('DI_org_scope_DEPT', '本部门', 'DEPT', 3, 'ENABLED', '', 'seed', '2026-01-06 09:00:00', 'seed', '2026-09-12 14:30:21', 1, 'org_scope');

-- 工作流程 (system-workflow-flows)
-- 与 fams-backend/sql/02-seed/00-baseline.sql 保持一致。此前本文件缺少流程 INSERT，
-- 全新部署后所有审批都会报「没有启用的审批流程」，故补齐 11 条。
INSERT INTO `system_workflow_flows` (`id`, `code`, `name`, `biz_type`, `initiator`, `initiator_role_id`, `enabled`, `steps`, `create_by`, `create_time`, `update_by`, `update_time`, `version`) VALUES
('WF1', 'FLOW_INBOUND', '资产入库验收流程', 'INBOUND', '资产管理员', 'R2', 1, '[{"key":"s1","name":"仓管验收","approverRoleId":"R8","approver":"仓管员","mode":"ANY","conditionType":"NONE","conditionValue":0,"condition":"无条件"},{"key":"s2","name":"资产管理员复核","approverRoleId":"R2","approver":"资产管理员","mode":"SEQUENCE","conditionType":"NONE","conditionValue":0,"condition":"无条件"}]', 'seed', '2026-01-06 12:00:00', 'seed', '2026-11-09 09:00:00', 1),
('WF2', 'FLOW_DISPATCH', '资产派发流程', 'DISPATCH', '资产管理员', 'R2', 1, '[{"key":"s1","name":"使用部门确认","approverType":"DEPT_LEADER","approverRoleId":"R5","approver":"部门主管","mode":"ANY","conditionType":"NONE","conditionValue":0,"condition":"无条件"},{"key":"s2","name":"资产管理员登记","approverRoleId":"R2","approver":"资产管理员","mode":"SEQUENCE","conditionType":"NONE","conditionValue":0,"condition":"无条件"}]', 'seed', '2026-01-06 12:05:00', 'seed', '2026-11-09 09:00:00', 1),
('WF3', 'FLOW_RETURN', '资产退库流程', 'RETURN', '资产使用人', 'R3', 1, '[{"key":"s1","name":"部门主管确认","approverType":"DEPT_LEADER","approverRoleId":"R5","approver":"部门主管","mode":"ANY","conditionType":"NONE","conditionValue":0,"condition":"无条件"},{"key":"s2","name":"仓管员验收入库","approverRoleId":"R8","approver":"仓管员","mode":"SEQUENCE","conditionType":"NONE","conditionValue":0,"condition":"无条件"}]', 'seed', '2026-01-06 12:10:00', 'seed', '2026-11-09 09:00:00', 1),
('WF4', 'FLOW_BORROW', '资产借出流程', 'BORROW', '资产使用人', 'R3', 1, '[{"key":"s1","name":"部门主管审批","approverType":"DEPT_LEADER","approverRoleId":"R5","approver":"部门主管","mode":"ANY","conditionType":"NONE","conditionValue":0,"condition":"无条件"},{"key":"s2","name":"资产管理员审核","approverRoleId":"R2","approver":"资产管理员","mode":"SEQUENCE","conditionType":"NONE","conditionValue":0,"condition":"无条件"},{"key":"s3","name":"借用人确认接收","approverType":"DOC_BORROWER","approverRoleId":"R3","approver":"借出借用人","mode":"ANY","conditionType":"HAS_BORROWER","conditionValue":0,"condition":"已登记借用人"}]', 'seed', '2026-01-06 12:15:00', 'seed', '2026-11-09 09:00:00', 1),
('WF5', 'FLOW_TRANSFER', '资产调拨流程', 'TRANSFER', '资产管理员', 'R2', 1, '[{"key":"s1","name":"现任使用人交出确认","approverType":"ASSET_CURRENT_USER","approverRoleId":"R3","approver":"现任资产使用人","mode":"ANY","conditionType":"HAS_ASSET_USER","conditionValue":0,"condition":"存在现任资产使用人"},{"key":"s2","name":"调出部门主管审批","approverType":"DEPT_LEADER","approverRoleId":"R5","approver":"部门主管","mode":"ANY","conditionType":"NONE","conditionValue":0,"condition":"无条件"},{"key":"s3","name":"新使用人接收确认","approverType":"DOC_TARGET_USER","approverRoleId":"R3","approver":"调拨后新使用人","mode":"ANY","conditionType":"NONE","conditionValue":0,"condition":"无条件"},{"key":"s4","name":"大额调拨分管副总审批","approverType":"DEPT_VP","approverRoleId":"R7","approver":"分管副总","mode":"ANY","conditionType":"AMOUNT_GT","conditionValue":200000,"condition":"单据金额大于 200000 元"},{"key":"s5","name":"资产管理员办理调拨","approverRoleId":"R2","approver":"资产管理员","mode":"SEQUENCE","conditionType":"NONE","conditionValue":0,"condition":"无条件"}]', 'seed', '2026-01-06 12:20:00', 'seed', '2026-11-09 09:00:00', 1),
('WF6', 'FLOW_REPAIR', '资产维修流程', 'REPAIR', '资产使用人', 'R3', 1, '[{"key":"s1","name":"部门主管审批","approverType":"DEPT_LEADER","approverRoleId":"R5","approver":"部门主管","mode":"ANY","conditionType":"NONE","conditionValue":0,"condition":"无条件"},{"key":"s2","name":"资产管理员审核","approverRoleId":"R2","approver":"资产管理员","mode":"SEQUENCE","conditionType":"NONE","conditionValue":0,"condition":"无条件"},{"key":"s3","name":"大额维修分管副总审批","approverType":"DEPT_VP","approverRoleId":"R7","approver":"分管副总","mode":"ANY","conditionType":"AMOUNT_GT","conditionValue":50000,"condition":"单据金额大于 50000 元"},{"key":"s4","name":"修毕验收","approverRoleId":"R2","approver":"资产管理员","mode":"ANY","conditionType":"NONE","conditionValue":0,"condition":"维修完成验收后资产回使用中"}]', 'seed', '2026-01-06 12:25:00', 'seed', '2026-11-09 09:00:00', 1),
('WF7', 'FLOW_CHANGE', '资产变更流程', 'CHANGE', '资产使用人', 'R3', 1, '[{"key":"s1","name":"调出部门主管审批","approverType":"DEPT_LEADER","approverRoleId":"R5","approver":"部门主管","mode":"ANY","conditionType":"NONE","conditionValue":0,"condition":"无条件"},{"key":"s2","name":"资产管理员确认","approverRoleId":"R2","approver":"资产管理员","mode":"SEQUENCE","conditionType":"NONE","conditionValue":0,"condition":"无条件"}]', 'seed', '2026-01-06 12:30:00', 'seed', '2026-11-09 09:00:00', 1),
('WF8', 'FLOW_DISPOSE', '资产处置流程', 'DISPOSE', '资产管理员', 'R2', 1, '[{"key":"s1","name":"部门主管审批","approverType":"DEPT_LEADER","approverRoleId":"R5","approver":"部门主管","mode":"ANY","conditionType":"NONE","conditionValue":0,"condition":"无条件"},{"key":"s2","name":"财务管理员复核","approverRoleId":"R4","approver":"财务管理员","mode":"ANY","conditionType":"DISPOSE_FINANCE","conditionValue":50000,"condition":"变卖/捐赠/转让强制参与；报废按金额大于 50000 元"},{"key":"s3","name":"分管副总审批","approverType":"DEPT_VP","approverRoleId":"R7","approver":"分管副总","mode":"ALL","conditionType":"AMOUNT_GT","conditionValue":200000,"condition":"单据金额大于 200000 元"},{"key":"s4","name":"审计员备案","approverRoleId":"R6","approver":"审计员","mode":"ANY","conditionType":"DISPOSE_AUDIT","conditionValue":200000,"condition":"变卖/捐赠/转让强制参与；报废按金额大于 200000 元"}]', 'seed', '2026-01-06 12:35:00', 'seed', '2026-11-09 09:00:00', 1),
('WF9', 'FLOW_INVENTORY', '资产盘点流程', 'INVENTORY', '资产管理员', 'R2', 1, '[{"key":"s1","name":"盘点结果确认","approverRoleId":"R2","approver":"资产管理员","mode":"ANY","conditionType":"NONE","conditionValue":0,"condition":"无条件"},{"key":"s2","name":"盘点差异复核","approverRoleId":"R2","approver":"资产管理员","mode":"ANY","conditionType":"HAS_DIFF","conditionValue":0,"condition":"存在盘点差异"},{"key":"s3","name":"审计抽查确认","approverRoleId":"R6","approver":"审计员","mode":"ANY","conditionType":"HAS_DIFF","conditionValue":0,"condition":"存在盘点差异"}]', 'seed', '2026-01-06 12:40:00', 'seed', '2026-11-09 09:00:00', 1),
('WF10', 'FLOW_LV_REQUISITION', '低值资产领用流程', 'REQUISITION', '资产使用人', 'R3', 1, '[{"key":"s1","name":"部门主管审批","approverType":"DEPT_LEADER","approverRoleId":"R5","approver":"部门主管","mode":"ANY","conditionType":"NONE","conditionValue":0,"condition":"无条件"},{"key":"s2","name":"仓管员出库确认","approverRoleId":"R8","approver":"仓管员","mode":"SEQUENCE","conditionType":"NONE","conditionValue":0,"condition":"无条件"}]', 'seed', '2026-01-06 12:45:00', 'seed', '2026-11-09 09:00:00', 1),
('WF11', 'FLOW_LV_RETURN', '低值资产退库流程', 'LV_RETURN', '资产使用人', 'R3', 1, '[{"key":"s1","name":"部门主管确认","approverType":"DEPT_LEADER","approverRoleId":"R5","approver":"部门主管","mode":"ANY","conditionType":"NONE","conditionValue":0,"condition":"无条件"},{"key":"s2","name":"仓管员验收入库","approverRoleId":"R8","approver":"仓管员","mode":"SEQUENCE","conditionType":"NONE","conditionValue":0,"condition":"无条件"}]', 'seed', '2026-01-06 12:50:00', 'seed', '2026-11-09 09:00:00', 1);

-- 系统参数：期初切换日（管理员在系统设置中指定；留空表示尚未指定）
INSERT INTO `system_params` (`id`, `name`, `key`, `value`, `type`, `remark`, `create_by`, `create_time`, `update_by`, `update_time`, `version`) VALUES
('SP11', '期初数据切换日', 'sys.asset.legacy.cutoff', '', 'CUSTOM', '管理员指定的上线切换日（YYYY-MM-DD）；留空时拒绝期初状态直写', 'seed', '2026-11-09 09:00:00', 'seed', '2026-11-09 09:00:00', 1),
('SP12', '启用内部审批', 'sys.approval.internal.enabled', 'true', 'SYSTEM', '是否启用系统内置审批流；仅内部开=INTERNAL，与柳讯同时开时柳讯优先', 'seed', '2026-12-07 10:00:00', 'seed', '2026-12-11 00:00:00', 1),
('SP13', '启用柳讯审批', 'sys.approval.liuxun.enabled', 'false', 'SYSTEM', '是否启用柳讯审批；开=LIUXUN 优先，两个都关=NONE 无需审批；P1 提交路由未开放', 'seed', '2026-12-07 10:00:00', 'seed', '2026-12-11 00:00:00', 1),
('SP20', '入库单柳讯流程ID', 'sys.liuxun.flow.INBOUND', '254', 'SYSTEM', '入库单草稿 flowId（INBOUND）；admin 在系统参数页可改，留空/非法回退默认 254', 'seed', '2026-12-17 10:00:00', 'seed', '2026-12-17 10:00:00', 1),
('SP21', '入库单柳讯流程版本', 'sys.liuxun.version.INBOUND', '2110', 'SYSTEM', '入库单 draft/save 的 flowVersionId；留空=不传', 'seed', '2026-12-17 10:00:00', 'seed', '2026-12-17 10:00:00', 1),
('SP22', '派发单柳讯流程ID', 'sys.liuxun.flow.DISPATCH', '260', 'SYSTEM', '派发单草稿 flowId（DISPATCH）；留空/非法回退默认 260', 'seed', '2026-12-17 10:00:00', 'seed', '2026-12-17 10:00:00', 1),
('SP23', '派发单柳讯流程版本', 'sys.liuxun.version.DISPATCH', '', 'SYSTEM', '派发单 flowVersionId；留空=不传', 'seed', '2026-12-17 10:00:00', 'seed', '2026-12-17 10:00:00', 1),
('SP24', '退库单柳讯流程ID', 'sys.liuxun.flow.RETURN', '261', 'SYSTEM', '退库单草稿 flowId（RETURN）；留空/非法回退默认 261', 'seed', '2026-12-17 10:00:00', 'seed', '2026-12-17 10:00:00', 1),
('SP25', '退库单柳讯流程版本', 'sys.liuxun.version.RETURN', '', 'SYSTEM', '退库单 flowVersionId；留空=不传', 'seed', '2026-12-17 10:00:00', 'seed', '2026-12-17 10:00:00', 1),
('SP26', '维修单柳讯流程ID', 'sys.liuxun.flow.REPAIR', '262', 'SYSTEM', '维修单草稿 flowId（REPAIR）；留空/非法回退默认 262', 'seed', '2026-12-17 10:00:00', 'seed', '2026-12-17 10:00:00', 1),
('SP27', '维修单柳讯流程版本', 'sys.liuxun.version.REPAIR', '', 'SYSTEM', '维修单 flowVersionId；留空=不传', 'seed', '2026-12-17 10:00:00', 'seed', '2026-12-17 10:00:00', 1),
('SP28', '低值退库柳讯流程ID', 'sys.liuxun.flow.LV_RETURN', '263', 'SYSTEM', '低值退库草稿 flowId（LV_RETURN）；留空/非法回退默认 263', 'seed', '2026-12-17 10:00:00', 'seed', '2026-12-17 10:00:00', 1),
('SP29', '低值退库柳讯流程版本', 'sys.liuxun.version.LV_RETURN', '', 'SYSTEM', '低值退库 flowVersionId；留空=不传', 'seed', '2026-12-17 10:00:00', 'seed', '2026-12-17 10:00:00', 1);


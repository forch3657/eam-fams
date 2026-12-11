/**
 * 业务枚举：编码 -> 中文文案
 *
 * 约定：
 * - 数据层（mock / 后端）一律存储、传输**编码**（如 'IDLE'），不存中文展示词。
 * - 视图展示统一经 labelOf()/optionsOf() 取文案，禁止在视图里硬编码中文状态判断。
 * - 新增枚举请同时登记到 ENUMS，契约校验才能生效。
 * - 枚举文案可被「系统管理 > 数据字典」在线维护（见 ENUM_DICT_META 与 applyDictEnums）。
 */
import { ref } from 'vue'

/** 资产状态（收敛原 assetStatusOptions 与 assetStatusPool 两套值域） */
export const ASSET_STATUS = {
  IDLE: '空闲',
  IN_USE: '使用中',
  // 仅期初导入的历史状态：新流程不再写入，保留是为了兼容存量资产与导入文件
  DISPATCHING: '派发中',
  BORROWED: '借出中',
  REPAIRING: '维修中',
  DISPOSING: '处置中',
  // 盘点闭环：盘盈建账后待入库验收、盘亏待核销、核销完成后留痕
  PENDING_INBOUND: '待入库',
  PENDING_WRITE_OFF: '待核销',
  DISPOSED: '已核销',
  // D3 跨公司转让：转出方账面核销、留存出账依据；受让方自动建新卡
  TRANSFERRED_OUT: '已转出'
}

/**
 * 统一资产分类字典
 * 收敛原「资产 type（电子设备…）」与「单据 category（设备/办公用品/车辆/材料）」两套口径。
 */
export const ASSET_CATEGORY = {
  ELECTRONIC: '电子设备',
  MACHINE: '机械设备',
  VEHICLE: '运输设备',
  FURNITURE: '办公家具',
  BUILDING: '房屋建筑物',
  SUPPLIES: '办公用品',
  MATERIAL: '材料',
  OTHER: '其他设备'
}

/** 购置方式 */
export const PURCHASE_MODE = {
  PURCHASE: '购买',
  LEASE: '租赁',
  SELF_BUILD: '自建',
  DONATION: '受赠'
}

/** 通用启停状态 */
export const ENABLE_STATUS = {
  ENABLED: '启用',
  DISABLED: '停用'
}

/**
 * 通用启停的**存储编码**（与上面枚举的 key 一致）
 * 注意：ENABLE_STATUS.ENABLED 取到的是文案'启用'，做状态判断/默认值时必须用这里的编码常量，
 * 只有展示时才用 labelOf('ENABLE_STATUS', code)。
 */
export const STATUS_ENABLED = 'ENABLED'
export const STATUS_DISABLED = 'DISABLED'

/** 入库单状态 */
export const INBOUND_STATUS = {
  PENDING: '待验收',
  ACCEPTED: '已验收',
  STORED: '已入库'
}

/** 派发/退库单状态 */
export const DISPATCH_STATUS = {
  DISPATCHED: '已派发',
  RETURNED: '已退库'
}

/** 借出单状态 */
export const BORROW_STATUS = {
  BORROWED: '借出中',
  OVERDUE: '逾期',
  RETURNED: '已归还'
}

/** 处置单状态 */
export const DISPOSE_STATUS = {
  PROCESSING: '处置中',
  DONE: '已完成'
}

/**
 * 处置方式（目标口径：报废 / 变卖 / 捐赠 / 转让）。
 * 转让只含集团内独立核算主体之间的权属转移，出公司即出账；
 * 公司内部门之间的变化走「资产变更-调拨」，资产仍在账。
 */
export const DISPOSE_TYPE = {
  SCRAP: '报废',
  SALE: '变卖',
  DONATE: '捐赠',
  TRANSFER_OUT: '转让'
}

/** 资产变更类型：信息更正入口已下架，CORRECTION 仅保留给历史单据的标签展示 */
export const CHANGE_TYPE = {
  TRANSFER: '调拨',
  REPAIR: '维修',
  CORRECTION: '信息更正'
}

/** 单据流转状态（收敛原 docStatusOptions / docStatusPool 同值不同序） */
export const DOC_STATUS = {
  DRAFT: '待提交',
  PROCESSING: '进行中',
  REJECTED: '已驳回',
  REVOKED: '已撤销',
  DONE: '已完结'
}

/** 状态分组（不是枚举文案，无需登记 ENUMS）：终态流程已结束，只作审计留痕 */
export const DOC_TERMINAL_STATUS = ['REVOKED', 'DONE']

/**
 * 在途口径（工作台「我在途」）：我发起后仍需我动作（待提交 / 已驳回），
 * 或仍在他人手里审批（进行中）。终态不计入；withdraw 撤回回 DRAFT 仍算在途。
 */
export const DOC_IN_FLIGHT_STATUS = ['DRAFT', 'PROCESSING', 'REJECTED']

/**
 * 允许用通用表单改写的单据状态：只有草稿与被驳回可改。
 * 与后端 GenericService.assertDocMutable 同源：PROCESSING / REVOKED / DONE 一律拒绝改写，
 * 其中 DONE 仅保留删除给管理员做数据回收（状态机矩阵 P7-03）。
 */
export const DOC_EDITABLE_STATUS = ['DRAFT', 'REJECTED']

/** 低值物品状态 */
export const LOW_VALUE_ITEM_STATUS = {
  NORMAL: '正常',
  LOW_STOCK: '低库存',
  DISABLED: '停用'
}

/**
 * 低值资产类别（字典化）
 * 统一在「系统管理 > 数据字典」的「低值资产类别」中维护，改文案即时作用于全站。
 */
export const LOW_VALUE_CATEGORY = {
  OFFICE: '办公用品',
  WATER: '水',
  PPE: '劳保用品',
  PAPER: '纸品'
}

/** 盘点结果 */
export const INVENTORY_RESULT = {
  UNCHECKED: '未盘点',
  MATCHED: '相符',
  SURPLUS: '盘盈',
  LOSS: '盘亏'
}

/** 盘点明细状态 */
export const INVENTORY_ITEM_STATUS = {
  UNCHECKED: '未盘',
  CHECKED: '已盘',
  LOSS: '盘亏',
  ABNORMAL: '异常'
}

/** 盘点人状态 */
export const INVENTORY_COUNTER_STATUS = {
  COUNTING: '盘点中',
  DONE: '已完成'
}

/**
 * 盘点异常处理去向。
 * 异常没有唯一的落账动作，必须由盘点员给出后续处理方式；
 * 审批完结时后端按此生成维修单 / 变更单，选「已说明」则只留痕。
 */
export const INVENTORY_DISPOSAL = {
  REPAIR: '转维修单',
  CHANGE: '转变更单',
  EXPLAINED: '已说明'
}

/** 折旧方法（收敛「年限平均法」与「直线法」语义重复） */
export const DEPRECIATION_METHOD = {
  STRAIGHT_LINE: '年限平均法',
  DOUBLE_DECLINE: '双倍余额递减法',
  SUM_YEARS: '年数总和法',
  WORKLOAD: '工作量法'
}

/** 计提频率 */
export const CALC_TIME = {
  MONTHLY: '按月计提',
  QUARTERLY: '按季计提',
  YEARLY: '按年计提'
}

/** 审批适用业务（与「系统管理 → 流程配置」的业务类型一一对应） */
export const BUSINESS_TYPE = {
  INBOUND: '入库',
  REQUISITION: '低值领用',
  LV_RETURN: '低值退库',
  RETURN: '退库',
  DISPATCH: '派发',
  BORROW: '借出',
  TRANSFER: '调拨',
  REPAIR: '维修',
  DISPOSE: '处置',
  INVENTORY: '盘点',
  CHANGE: '变更'
}

/** 审批模式 */
export const APPROVE_MODE = {
  ANY: '或签',
  SEQUENCE: '依次',
  ALL: '会签'
}

/** 审批环节触发条件（决定该环节在单据上是否生效） */
export const APPROVE_CONDITION = {
  NONE: '无条件',
  AMOUNT_GT: '单据金额大于',
  HAS_DIFF: '存在盘点差异',
  HAS_ASSET_USER: '存在现任资产使用人',
  HAS_BORROWER: '已登记借用人'
}

/** 审批动作结果 */
export const APPROVE_RESULT = {
  SUBMIT: '提交',
  WITHDRAW: '撤回',
  AGREE: '通过',
  REJECT: '驳回',
  REVOKE: '撤销',
  VOID: '作废',
  TERMINATE: '终止',
  ADD_SIGN: '加签',
  TRANSFER: '转办',
  CC: '抄送'
}

/** 单据审批来源：提交时固化，不随全局配置变化 */
export const APPROVAL_SOURCE = {
  INTERNAL: '内部审批',
  LIUXUN: '柳讯审批',
  NONE: '无需审批'
}

/** 盘点终端状态 */
export const DEVICE_STATUS = {
  ONLINE: '在线',
  OFFLINE: '离线',
  MAINTENANCE: '维护中',
  DISABLED: '停用'
}

/** 盘点终端类型（原收银终端类型，已对齐资产盘点场景） */
export const DEVICE_TYPE = {
  PDA: '手持盘点终端',
  SCANNER: '无线扫码枪',
  TABLET: '盘点平板',
  FIXED: '固定读码器',
  OTHER: '其他'
}

/** 盘点终端异常类型（原违规收款类型，已对齐盘点场景） */
export const DEVICE_ABNORMAL_TYPE = {
  UNAUTHORIZED_BIND: '未授权绑定',
  OUT_OF_SCOPE: '越权盘点',
  OFFLINE_UPLOAD: '离线数据未上报',
  TAMPERED: '设备异常拆装',
  DATA_ABNORMAL: '盘点数据异常',
  OTHER: '其他'
}

/** 消息级别 */
export const MESSAGE_LEVEL = {
  NORMAL: '普通',
  IMPORTANT: '重要',
  URGENT: '紧急'
}

/** 系统参数类型 */
export const PARAM_TYPE = {
  SYSTEM: '系统内置',
  CUSTOM: '自定义'
}

/** 角色数据范围 */
export const DATA_SCOPE = {
  ALL: '全部数据',
  COMPANY: '本公司及以下',
  DEPT: '本部门及以下',
  DEPT_ONLY: '本部门',
  SELF: '仅本人'
}

/** 角色所属组织 */
export const ORG_SCOPE = {
  GROUP: '全集团',
  COMPANY: '本公司',
  DEPT: '本部门'
}

/** 配置适用范围（D2：集团默认 + 公司级覆盖） */
export const CONFIG_SCOPE = {
  GROUP: '集团默认',
  COMPANY: '公司覆盖'
}

/** 枚举注册表：契约校验与 labelOf 依赖它 */
export const ENUMS = {
  ASSET_STATUS,
  ASSET_CATEGORY,
  CONFIG_SCOPE,
  PURCHASE_MODE,
  ENABLE_STATUS,
  INBOUND_STATUS,
  DISPATCH_STATUS,
  BORROW_STATUS,
  DISPOSE_STATUS,
  DISPOSE_TYPE,
  CHANGE_TYPE,
  DOC_STATUS,
  LOW_VALUE_ITEM_STATUS,
  LOW_VALUE_CATEGORY,
  INVENTORY_RESULT,
  INVENTORY_ITEM_STATUS,
  INVENTORY_COUNTER_STATUS,
  INVENTORY_DISPOSAL,
  DEPRECIATION_METHOD,
  CALC_TIME,
  BUSINESS_TYPE,
  APPROVE_MODE,
  APPROVE_CONDITION,
  APPROVE_RESULT,
  APPROVAL_SOURCE,
  DEVICE_STATUS,
  DEVICE_TYPE,
  DEVICE_ABNORMAL_TYPE,
  MESSAGE_LEVEL,
  PARAM_TYPE,
  DATA_SCOPE,
  ORG_SCOPE
}

/**
 * 字典（系统管理 > 数据字典）↔ 枚举 的绑定表。
 *
 * 约定：**数据字典是业务枚举的统一维护入口**。
 * - 每条绑定把一个枚举登记为可在页面上维护的字典类型（code 与字典类型编码一致）；
 * - 应用启动/字典变更后，由 services/dictEnums.js 把字典项灌入运行时覆盖表，
 *   从而"改字典 = 改全站文案"，无需改代码；
 * - 未绑定字典的枚举仍以内置值为准（内置值同时是契约校验的取值范围）。
 */
export const ENUM_DICT_META = [
  { enumName: 'ASSET_STATUS', code: 'asset_status', name: '资产状态' },
  { enumName: 'ASSET_CATEGORY', code: 'asset_type', name: '资产分类' },
  { enumName: 'ENABLE_STATUS', code: 'enable_status', name: '启停状态' },
  { enumName: 'DOC_STATUS', code: 'doc_status', name: '单据状态' },
  { enumName: 'INBOUND_STATUS', code: 'inbound_status', name: '入库单状态' },
  { enumName: 'DISPATCH_STATUS', code: 'dispatch_status', name: '派发退库单状态' },
  { enumName: 'BORROW_STATUS', code: 'borrow_status', name: '借出单状态' },
  { enumName: 'DISPOSE_STATUS', code: 'dispose_status', name: '处置单状态' },
  { enumName: 'DISPOSE_TYPE', code: 'dispose_type', name: '处置方式' },
  { enumName: 'CHANGE_TYPE', code: 'change_type', name: '资产变更类型' },
  { enumName: 'PURCHASE_MODE', code: 'purchase_mode', name: '购置方式' },
  { enumName: 'LOW_VALUE_ITEM_STATUS', code: 'low_value_status', name: '低值物品状态' },
  { enumName: 'LOW_VALUE_CATEGORY', code: 'low_value_category', name: '低值资产类别' },
  { enumName: 'INVENTORY_RESULT', code: 'inventory_result', name: '盘点结果' },
  { enumName: 'INVENTORY_ITEM_STATUS', code: 'inventory_item_status', name: '盘点明细状态' },
  { enumName: 'INVENTORY_COUNTER_STATUS', code: 'inventory_counter_status', name: '盘点单状态' },
  { enumName: 'INVENTORY_DISPOSAL', code: 'inventory_disposal', name: '盘点异常处理去向' },
  { enumName: 'DEPRECIATION_METHOD', code: 'depreciation_method', name: '折旧方法' },
  { enumName: 'CALC_TIME', code: 'calc_time', name: '计提频率' },
  { enumName: 'BUSINESS_TYPE', code: 'business_type', name: '审批业务' },
  { enumName: 'APPROVE_MODE', code: 'approve_mode', name: '审批模式' },
  { enumName: 'APPROVE_CONDITION', code: 'approve_condition', name: '审批触发条件' },
  { enumName: 'APPROVE_RESULT', code: 'approve_result', name: '审批动作结果' },
  { enumName: 'APPROVAL_SOURCE', code: 'approval_source', name: '审批来源' },
  { enumName: 'MESSAGE_LEVEL', code: 'message_level', name: '消息级别' },
  { enumName: 'DEVICE_STATUS', code: 'device_status', name: '盘点终端状态' },
  { enumName: 'DEVICE_TYPE', code: 'device_type', name: '盘点终端类型' },
  { enumName: 'DEVICE_ABNORMAL_TYPE', code: 'device_abnormal_type', name: '终端异常类型' },
  { enumName: 'PARAM_TYPE', code: 'param_type', name: '参数类型' },
  { enumName: 'DATA_SCOPE', code: 'data_scope', name: '角色数据范围' },
  { enumName: 'ORG_SCOPE', code: 'org_scope', name: '角色组织范围' }
]

/** 字典类型编码 → 枚举名 */
export const DICT_CODE_TO_ENUM = ENUM_DICT_META.reduce((m, d) => { m[d.code] = d.enumName; return m }, {})

/**
 * 运行时字典覆盖：{ ASSET_STATUS: { IDLE: '空闲', ... } }，只含"启用"状态的字典项。
 * 由 services/dictEnums.js 在应用启动与字典变更后灌入。
 */
const runtimeEnums = ref({})

/** 灌入字典维护后的枚举文案（数据字典 = 枚举统一维护入口） */
export function applyDictEnums(map) {
  runtimeEnums.value = map && typeof map === 'object' ? map : {}
}

/** 取枚举文案：labelOf('ASSET_STATUS', 'IDLE') -> '空闲'；未知编码原样返回，避免白屏 */
export function labelOf(enumName, code) {
  if (code === undefined || code === null || code === '') return ''
  const override = runtimeEnums.value[enumName]
  if (override && override[code] !== undefined) return override[code]
  const dict = ENUMS[enumName]
  if (!dict) return code
  return dict[code] ?? code
}

/** 取枚举下拉选项：[{ value: 'IDLE', label: '空闲' }]（字典停用的项不再出现在下拉里） */
export function optionsOf(enumName) {
  const override = runtimeEnums.value[enumName]
  if (override) return Object.entries(override).map(([value, label]) => ({ value, label }))
  const dict = ENUMS[enumName]
  if (!dict) return []
  return Object.entries(dict).map(([value, label]) => ({ value, label }))
}

/**
 * 取枚举编码：入参可以是编码，也可以是文案。
 * 写入层统一用它把"中文文案"转成"契约要求的编码"，避免文案直接落库。
 */
export function codeOf(enumName, value, fallback = '') {
  if (value === undefined || value === null || value === '') return fallback
  // 先看字典（文案可能被改成"空闲A"这类），再回退到内置枚举
  const override = runtimeEnums.value[enumName]
  if (override) {
    if (Object.prototype.hasOwnProperty.call(override, value)) return value
    const hit = Object.keys(override).find(k => override[k] === value)
    if (hit) return hit
  }
  const dict = ENUMS[enumName]
  if (!dict) return value
  if (Object.prototype.hasOwnProperty.call(dict, value)) return value
  const hit = Object.keys(dict).find(k => dict[k] === value)
  return hit || value
}

/** 取枚举编码列表 */
export function codesOf(enumName) {
  const override = runtimeEnums.value[enumName]
  if (override) return Object.keys(override)
  const dict = ENUMS[enumName]
  return dict ? Object.keys(dict) : []
}

/**
 * 取契约校验允许的编码集合 = 内置枚举 ∪ 运行时字典项
 *
 * 背景：数据字典是枚举的统一维护入口，用户可在字典页**新增字典项**。
 * 若校验只认内置枚举，新增的编码会被判为非法值，导致业务数据存不进去。
 * 因此字典接管的枚举以"内置 + 字典"为合法取值范围（停用项仍保留在集合内，
 * 避免历史数据因停用而无法编辑）。
 */
export function allowedEnumCodes(enumName) {
  const base = Object.keys(ENUMS[enumName] || {})
  const override = runtimeEnums.value[enumName]
  if (!override) return base
  return [...new Set([...base, ...Object.keys(override)])]
}

export default ENUMS

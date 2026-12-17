/**
 * 审批引擎
 *
 * 审批链完全由「系统管理 → 流程配置」(system-workflow-flows) 驱动：
 * - 流程按业务类型(bizType)与单据类型匹配；
 * - 环节审批人引用**系统角色**(approverRoleId)，持有该角色的启用用户即可审批；
 * - 环节触发条件(conditionType/conditionValue)：金额门槛、存在盘点差异；
 * - 审批方式(mode)：ANY 或签 / SEQUENCE 依次 / ALL 会签。
 *
 * 单据状态机（DOC_STATUS）：
 *   DRAFT 草稿 -> PROCESSING 审批中 -> DONE 已完结
 *                              |--驳回--> REJECTED 已驳回（可修改后重新提交）
 *                              `--撤销--> REVOKED 已撤销
 */
import { dataService, COLLECTION, dataMode } from './index'
import { httpService } from './http'
import { useOrgStore } from '../store/org'
import { useUserStore } from '../store/user'
import { useApprovalStore } from '../store/approval'
import { useFixedAssetStore } from '../store/fixedAsset'
import { APPROVE_RESULT } from '../constants/enums'
import { paramBool, loadSysParams, sysParams } from './sysParams'

/**
 * 审批模式（P1）：内部/柳讯双开关 → INTERNAL / LIUXUN / NONE。
 * 柳讯优先；两个都关=无需审批。参数缺失按历史缺省（内部开、柳讯关）。
 */
export async function approvalSubmitMode() {
  if (!sysParams.loaded.value) await loadSysParams()
  const internalOn = paramBool('sys.approval.internal.enabled', true)
  const liuxunOn = paramBool('sys.approval.liuxun.enabled', false)
  if (liuxunOn) return 'LIUXUN'
  return internalOn ? 'INTERNAL' : 'NONE'
}

/** 只写轨迹、不推进单据状态的协作动作 */
export const COLLAB_ACTIONS = ['addSign', 'transfer', 'cc']

export function isCollabAction(action) {
  return COLLAB_ACTIONS.includes(action)
}

/**
 * P6：单据是否由柳讯审批（审批执行方在柳讯，本地审批动作一律不可用）。
 * 单一判定口径——列表、审批弹窗、工作台都按 approvalSource 判断，
 * 与服务端 ApprovalService.act() 的柳讯来源拒绝逻辑一致。
 */
export function isLiuxunDoc(doc) {
  return String(doc?.approvalSource || '').toUpperCase() === 'LIUXUN'
}

/**
 * 柳讯审批单链接：仅 http/https 可打开，mock:// 与空值不返回（草稿阶段 externalApprovalUrl 为空是正常的）。
 *
 * 柳讯回调推来的 redirect 是裸的 flowdetailfull 地址、不带 authCode，柳讯前端打开时报
 * “缺少授权配置 authCode”；而草稿链接（draft/save 返回的 pageUrl）带 authCode 能正常打开。
 * 打开审批单时从同一单据的草稿链接提取 authCode 补上——复用柳讯自己生成的值，
 * 对所有历史单据（externalDraftUrl 一直在）生效，无需柳讯重推回调，也不改后端结算。
 */
export function liuxunApprovalUrl(doc) {
  let url = String(doc?.externalApprovalUrl || '').trim()
  if (!/^https?:\/\//i.test(url)) return ''
  if (!/[?&]authCode=/i.test(url)) {
    const draftUrl = String(doc?.externalDraftUrl || '')
    const matched = draftUrl.match(/[?&](authCode=[^&#]+)/i)
    if (matched) url += (url.includes('?') ? '&' : '?') + matched[1]
  }
  return url
}

/**
 * 借出归还已不再走免审批登记（action=return 后端已停用）。
 * 由 FixedAssetDocList 生成带 borrowDocId 的退库单草稿走 WF3 审批，
 * 完结时服务端回写借出单归还标记，并把资产从 BORROWED 回写为 IDLE。
 */

/** 单据类型 -> 审批业务类型 */
export const DOC_BIZ_TYPE = {
  inbound: 'INBOUND',
  alloc: 'DISPATCH',
  back: 'RETURN',
  borrow: 'BORROW',
  transfer: 'TRANSFER',
  repair: 'REPAIR',
  change: 'CHANGE',
  dispose: 'DISPOSE',
  inventory: 'INVENTORY',
  requisition: 'REQUISITION',
  return: 'LV_RETURN'
}

/**
 * 业务类型 -> 单据注册表
 *
 * 「业务类型 ↔ 单据集合 ↔ 跳转入口」的唯一定义处：
 * 审批引擎按 bizType 找流程，工作台按 bizType 找单据集合与去处理入口。
 * 各处不再硬编码集合名，避免新增业务类型时漏改。
 * tab/sub 为主页面与子标签页（工作台"去处理"据此深链定位）。
 */
export const BIZ_DOC_REGISTRY = {
  INBOUND: { docKey: 'inbound', collection: 'fixed-asset-doc-lists-inbound', scope: 'fixed-asset', route: '/fixed-assets', tab: 'inbound' },
  DISPATCH: { docKey: 'alloc', collection: 'fixed-asset-doc-lists-alloc', scope: 'fixed-asset', route: '/fixed-assets', tab: 'dispatch', sub: 'alloc' },
  RETURN: { docKey: 'back', collection: 'fixed-asset-doc-lists-back', scope: 'fixed-asset', route: '/fixed-assets', tab: 'dispatch', sub: 'back' },
  BORROW: { docKey: 'borrow', collection: 'fixed-asset-doc-lists-borrow', scope: 'fixed-asset', route: '/fixed-assets', tab: 'borrow' },
  TRANSFER: { docKey: 'transfer', collection: 'fixed-asset-doc-lists-transfer', scope: 'fixed-asset', route: '/fixed-assets', tab: 'dispose', sub: 'transfer' },
  REPAIR: { docKey: 'repair', collection: 'fixed-asset-doc-lists-repair', scope: 'fixed-asset', route: '/fixed-assets', tab: 'dispose', sub: 'repair' },
  CHANGE: { docKey: 'change', collection: 'fixed-asset-doc-lists-change', scope: 'fixed-asset', route: '/fixed-assets', tab: 'change' },
  DISPOSE: { docKey: 'dispose', collection: 'fixed-asset-doc-lists-dispose', scope: 'fixed-asset', route: '/fixed-assets', tab: 'dispose', sub: 'dispose' },
  INVENTORY: { docKey: 'inventory', collection: 'fixed-asset-inventory-docs', scope: 'fixed-asset', route: '/fixed-assets', tab: 'inventory', sub: 'docs' },
  REQUISITION: { docKey: 'requisition', collection: 'low-value-requisition', scope: 'low-value', route: '/low-value-assets', tab: 'requisition' },
  LV_RETURN: { docKey: 'return', collection: 'low-value-return', scope: 'low-value', route: '/low-value-assets', tab: 'return' }
}

/** 全部业务类型（工作台遍历用） */
export const ALL_BIZ_TYPES = Object.keys(BIZ_DOC_REGISTRY)

/** 环节审批方式 -> 中文 */
export const MODE_TEXT = { ANY: '或签', SEQUENCE: '依次', ALL: '会签' }

/** 环节触发条件类型 -> 中文 */
export const CONDITION_TEXT = {
  NONE: '无条件',
  AMOUNT_GT: '单据金额大于',
  HAS_DIFF: '存在盘点差异',
  HAS_ASSET_USER: '存在现任资产使用人（空闲资产跳过）',
  HAS_BORROWER: '已登记借用人（历史单据跳过）',
  DISPOSE_FINANCE: '财务按处置方式强制参与（报废按金额）',
  DISPOSE_AUDIT: '审计按处置方式强制参与（报废按金额）'
}

export { APPROVE_RESULT }

let recordSeq = 0
function nextRecordId() {
  recordSeq += 1
  return 'AP' + Date.now() + String(recordSeq).padStart(3, '0')
}

/** 按名称反查角色（兼容旧数据里只存了审批人名称的环节） */
export function roleIdByName(name, org) {
  if (!name) return ''
  const orgStore = org || useOrgStore()
  const hit = orgStore.roles.find(r => r.name === name || r.code === name)
  return hit ? hit.id : ''
}

/** 环节对应的角色 id */
export function stepRoleId(step, org) {
  if (!step) return ''
  if (step.approverRoleId) return step.approverRoleId
  return roleIdByName(step.approver, org)
}

/**
 * 当前用户是否是某业务类型流程的环节审批人（按角色匹配，与 canApprove 同口径）。
 *
 * <p>用途：审批人必须能读到被审单据，否则就是「盲批」——审计员 R6 只有只读码，
 * 若盘点单读权限只认 fa:inventory，R6 打不开盘点单，审计抽查环节只能绕过界面调接口。
 * 这里按流程配置判定，盘点审批人即可只读打开盘点单核对明细。</p>
 */
export function isApproverOfBiz(bizType, user, org, flows) {
  const me = user || useUserStore().user
  if (!me) return false
  const roleIds = me.roleIds || []
  if (!roleIds.length) return false
  const orgStore = org || useOrgStore()
  return (flows || [])
    .filter(f => f.bizType === bizType)
    .some(f => (f.steps || []).some(s => roleIds.includes(stepRoleId(s, orgStore))))
}

/** 环节审批人类型 -> 中文 */
export const APPROVER_TYPE_TEXT = {
  ROLE: '角色成员',
  DEPT_LEADER: '部门负责人',
  PARENT_DEPT_LEADER: '上级部门负责人',
  DEPT_VP: '分管领导',
  USER: '指定审批人'
}

/** 环节是否按「组织里的人」解析（唯一审批人，与后端 ApproverResolver 对齐） */
export function isPersonScoped(step) {
  const type = (step && step.approverType) || 'ROLE'
  return type === 'DEPT_LEADER' || type === 'PARENT_DEPT_LEADER'
    || type === 'DEPT_VP' || type === 'USER'
}

function deptById(org, deptId) {
  return (org.departments || []).find(d => d.id === deptId) || null
}

function userById(org, id) {
  return (org.users || []).find(u => u.id === id) || null
}

/** 单据归属公司：单据 companyId → 资产 companyId → 创建人公司（与后端 ApproverResolver 对齐） */
export function docCompanyId(doc, org, assets = []) {
  const orgStore = org || useOrgStore()
  if (!doc) return ''
  if (doc.companyId) return doc.companyId
  const asset = (assets || []).find(a => a && a.id === doc.assetId)
  if (asset && asset.companyId) return asset.companyId
  const creator = userById(orgStore, doc.creatorId)
  return (creator && creator.companyId) || ''
}

/** 用户公司是否覆盖单据公司：本公司/下级子公司/显式授权公司（与 RowScopeGuard.isUserCompanyEligible 对齐） */
function userCompanyEligible(user, docCompany) {
  if (!docCompany) return true
  const org = useOrgStore()
  let scope = user.dataScope || ''
  if (!scope) {
    // 数据范围可能在角色上（seed 里用户对象不带 dataScope，角色带）
    for (const rid of user.roleIds || []) {
      const role = (org.roles || []).find(r => r.id === rid)
      if (role?.dataScope) { scope = role.dataScope; break }
      if ((role?.dataScope || '').toUpperCase() === 'ALL') break
    }
  }
  if (scope.toUpperCase() === 'ALL') return true
  if (user.companyId === docCompany) return true
  const extras = Array.isArray(user.scopeCompanyIds)
    ? user.scopeCompanyIds
    : (typeof user.scopeCompanyIds === 'string' ? safeParseArray(user.scopeCompanyIds) : [])
  if (extras.includes(docCompany)) return true
  // 用户公司是单据公司的祖先时可见（集团 → 子公司）
  return isAncestorCompany(user.companyId, docCompany)
}

/** 岗位公司是否覆盖单据公司 */
function companyCovered(posCompany, docCompany) {
  if (!docCompany) return true
  if (!posCompany) return false
  if (posCompany === docCompany) return true
  return isAncestorCompany(posCompany, docCompany)
}

/** ancestorId 是否为 childId 的祖先（含自身），沿 parentId 向上找 */
function isAncestorCompany(ancestorId, childId) {
  if (!ancestorId || !childId) return false
  const companies = (useOrgStore().companies || [])
  let cursor = childId
  const seen = new Set()
  while (cursor && !seen.has(cursor)) {
    if (cursor === ancestorId) return true
    seen.add(cursor)
    const c = companies.find(x => x.id === cursor)
    cursor = c ? (c.parentId || '') : ''
  }
  return false
}

function safeParseArray(json) {
  try { const v = JSON.parse(json); return Array.isArray(v) ? v : [] } catch (e) { return [] }
}

/**
 * 单据归属部门：单据 deptId → 资产 deptId → 创建人所属部门。
 *
 * 固资单据表里没有 dept_id，必须先看资产；后端 ApproverResolver 用的是同一口径。
 */
export function docDeptId(doc, org, assets = []) {
  const orgStore = org || useOrgStore()
  if (!doc) return ''
  if (doc.deptId) return doc.deptId
  const asset = (assets || []).find(a => a && a.id === doc.assetId)
  if (asset && asset.deptId) return asset.deptId
  const creator = userById(orgStore, doc.creatorId)
  return (creator && creator.deptId) || ''
}

/** 分管领导：本部门没配就沿父部门向上找 */
function vpIdOf(org, deptId) {
  let cursor = deptId
  let depth = 0
  while (cursor && depth++ < 12) {
    const dept = deptById(org, cursor)
    if (!dept) return ''
    if (dept.vpId) return dept.vpId
    cursor = dept.parentId || ''
  }
  return ''
}

/**
 * 环节的审批人。
 *
 * - ROLE（缺省）：持有该角色的启用用户；
 * - DEPT_LEADER / PARENT_DEPT_LEADER / DEPT_VP：按单据归属部门解析到**唯一的人**；
 * - USER：环节上指定的固定审批人。
 */
export function stepApprovers(step, org, doc = null, assets = []) {
  const orgStore = org || useOrgStore()
  if (!step) return []
  const type = step.approverType || 'ROLE'
  if (type === 'DEPT_LEADER' || type === 'PARENT_DEPT_LEADER' || type === 'DEPT_VP') {
    const deptId = docDeptId(doc, orgStore, assets)
    if (!deptId) return []
    let target = ''
    if (type === 'DEPT_LEADER') {
      const dept = deptById(orgStore, deptId)
      target = (dept && dept.leaderId) || ''
    } else if (type === 'PARENT_DEPT_LEADER') {
      const dept = deptById(orgStore, (deptById(orgStore, deptId) || {}).parentId || '')
      target = (dept && dept.leaderId) || ''
    } else {
      target = vpIdOf(orgStore, deptId)
    }
    if (!target) return []
    const user = userById(orgStore, target)
    return user && user.status === 'ENABLED' ? [user] : []
  }
  if (type === 'USER') {
    const user = step.approverId ? userById(orgStore, step.approverId) : null
    return user && user.status === 'ENABLED' ? [user] : []
  }
  if (type === 'ASSET_CURRENT_USER' || type === 'DOC_TARGET_USER' || type === 'DOC_BORROWER') {
    // 使用人类环节：调拨现任使用人取服务端快照、调拨接收人 / 借出借用人取单据目标字段
    const field = type === 'ASSET_CURRENT_USER' ? 'beforeUserId'
      : type === 'DOC_TARGET_USER' ? 'toUserId' : 'borrowerId'
    const id = doc?.[field] || ''
    const user = id ? userById(orgStore, id) : null
    return user && user.status === 'ENABLED' ? [user] : []
  }
  const roleId = stepRoleId(step, orgStore)
  if (!roleId) return []
  const docCompany = docCompanyId(doc, orgStore, assets)
  const result = []
  const seen = new Set()
  // 1) 主职角色持有者：按单据公司维度过滤（本公司/下级/授权/全集团）
  for (const u of orgStore.users || []) {
    if (u.status !== 'ENABLED' || !(u.roleIds || []).includes(roleId)) continue
    if (!userCompanyEligible(u, docCompany)) continue
    result.push(u)
    seen.add(u.id)
  }
  // 2) 一人多岗：叠加在单据公司担任该角色岗位的启用用户（与 GenericService.userIdsOfRole 对齐）
  if (docCompany) {
    for (const pos of orgStore.positions || []) {
      if (pos.status && pos.status !== 'ENABLED') continue
      if (!(pos.roleIds || []).includes(roleId)) continue
      if (!companyCovered(pos.companyId, docCompany)) continue
      const uid = pos.userId
      if (!uid || seen.has(uid)) continue
      const user = userById(orgStore, uid)
      if (user && user.status === 'ENABLED') {
        result.push(user)
        seen.add(uid)
      }
    }
  }
  return result
}

/** 环节可审批的账号清单（用于界面提示"该环节由谁审"，传入 records 时按加签/转办后的实际审批人） */
export function stepApproverAccounts(step, org, records = [], doc = null, assets = []) {
  return stepApproversWithRecords(step, org, records, doc, assets).map(u => ({ id: u.id, name: u.name, username: u.username }))
}

/**
 * 环节的实际审批人（含协作改动）：
 * - 基础 = 按环节类型解析出的审批人（角色成员 / 部门负责人 / 分管领导）；
 * - 存在转办时，最后一次转办的目标人替换基础集合；
 * - 转办之后（或从未转办时）的加签目标追加进集合。
 */
export function stepApproversWithRecords(step, org, records = [], doc = null, assets = []) {
  if (!step) return []
  const orgStore = org || useOrgStore()
  const stepRecords = (records || []).filter(r => r.stepKey === step.key)
  const lastTransfer = [...stepRecords].reverse().find(r => r.result === 'TRANSFER' && r.targetUserId)
  const base = lastTransfer
    ? (orgStore.users || []).filter(u => u.id === lastTransfer.targetUserId)
    : stepApprovers(step, orgStore, doc, assets)
  const result = new Map(base.map(u => [u.id, u]))
  const after = lastTransfer ? stepRecords.slice(stepRecords.indexOf(lastTransfer) + 1) : stepRecords
  for (const r of after) {
    if (r.result !== 'ADD_SIGN' || !r.targetUserId) continue
    const user = (orgStore.users || []).find(u => u.id === r.targetUserId)
    if (user) result.set(user.id, user)
  }
  return [...result.values()]
}

/** 环节是否在当前单据上生效（与后端 ApprovalSupport.stepApplies 同口径） */
export function stepApplies(step, ctx = {}) {
  const type = step.conditionType || 'NONE'
  const amountGt = () => {
    const threshold = Number(step.conditionValue != null ? step.conditionValue : (step.amountLimit || 0))
    const amount = Number(ctx.amount)
    return Number.isFinite(amount) && Number.isFinite(threshold) && amount > threshold
  }
  if (type === 'AMOUNT_GT') return amountGt()
  if (type === 'DISPOSE_FINANCE' || type === 'DISPOSE_AUDIT') {
    // 变卖 / 捐赠 / 转让一律强制参与，不设金额门槛；报废沿用金额门槛
    if (['SALE', 'DONATE', 'TRANSFER_OUT'].includes(String(ctx.disposeType || ''))) return true
    return amountGt()
  }
  if (type === 'HAS_DIFF') return !!ctx.hasDiff
  // 调拨「现任使用人交出确认」：空闲资产没有使用人时不生效，避免提交被 fail-closed 拦死
  if (type === 'HAS_ASSET_USER') return !!ctx.hasAssetUser
  // 借出「借用人确认接收」：历史单据没填借用人时不生效
  if (type === 'HAS_BORROWER') return !!ctx.hasBorrower
  return true
}

/** 流程在当前单据上生效的环节 */
export function effectiveSteps(flow, ctx = {}) {
  if (!flow) return []
  return (flow.steps || []).filter(s => stepApplies(s, ctx))
}

/** 取业务类型对应的启用流程 */
export function getFlow(bizType, flows) {
  const list = flows || []
  return list.find(f => f.bizType === bizType && f.enabled !== false) || null
}

/** 单据的审批记录 */
export function approvalsOf(records, docKey, docId) {
  return (records || []).filter(r => r.docKey === docKey && r.docId === docId)
}
/**
 * 当前待审环节
 * - ANY / SEQUENCE：一人通过即进入下一环节
 * - ALL：需该环节全部审批人通过
 * - 只有"通过"记录才算该环节已处理；驳回后重新提交会回到该环节
 */
export function currentStep(steps, approvals, org, doc = null, assets = []) {
  const list = steps || []
  const done = approvals || []
  for (let i = 0; i < list.length; i++) {
    const step = list[i]
    const stepRecords = done.filter(a => a.stepKey === step.key)
    const agreed = stepRecords.filter(a => a.result === 'AGREE')
    if (!agreed.length) return { index: i, step, records: stepRecords }
    if (step.mode === 'ALL') {
      const approvers = stepApproversWithRecords(step, org, stepRecords, doc, assets)
      const passed = new Set(agreed.map(a => a.approverId))
      if (approvers.length && approvers.some(u => !passed.has(u.id))) {
        return { index: i, step, records: stepRecords }
      }
    }
  }
  return null
}

/**
 * 环节状态：已通过 / 已驳回 / 待审批 / 未开始
 */
export function stepState(step, approvals, org, current) {
  const records = (approvals || []).filter(a => a.stepKey === step.key)
  const agreed = records.filter(a => a.result === 'AGREE')
  const rejected = records.filter(a => a.result === 'REJECT')
  if (current && current.step && current.step.key === step.key) {
    return rejected.length ? 'REJECTED' : 'PENDING'
  }
  if (agreed.length) return 'DONE'
  if (rejected.length) return 'REJECTED'
  return 'WAITING'
}

/** 当前登录用户是否可以提交该单据（创建人，或流程发起人角色持有者） */
export function canSubmit(doc, flow, user, org) {
  const orgStore = org || useOrgStore()
  const me = user || useUserStore().user
  if (!me || !doc) return false
  if (doc.creatorId && doc.creatorId === me.id) return true
  const roleId = (flow && flow.initiatorRoleId) || roleIdByName(flow && flow.initiator, orgStore)
  if (roleId && (me.roleIds || []).includes(roleId)) return true
  return false
}

/** 当前登录用户是否可以审批该环节（records 传入后按加签/转办后的实际审批人判定） */
export function canApprove(step, user, org, records = [], doc = null, assets = []) {
  const me = user || useUserStore().user
  if (!me || !step) return false
  return stepApproversWithRecords(step, org, records, doc, assets).some(u => u.id === me.id)
}

/** 环节的展示信息（角色名 / 方式 / 条件） */
export function stepInfo(step, org) {
  const orgStore = org || useOrgStore()
  const role = orgStore.roles.find(r => r.id === stepRoleId(step, orgStore))
  return {
    roleName: role ? role.name : (step.approver || '未指定'),
    modeText: MODE_TEXT[step.mode] || step.mode || '或签',
    conditionText: step.conditionType && step.conditionType !== 'NONE'
      ? (CONDITION_TEXT[step.conditionType] || step.conditionType) +
        (['AMOUNT_GT', 'DISPOSE_FINANCE', 'DISPOSE_AUDIT'].includes(step.conditionType)
          ? ' ' + Number(step.conditionValue || 0) + ' 元' : '')
      : ''
  }
}
/**
 * 执行审批动作
 * @param {object} p
 * @param {object} p.doc          单据（会被更新 status/finishTime）
 * @param {string} p.docKey       单据类型（inbound/dispose/…）
 * @param {string} p.bizType      审批业务类型
 * @param {string} p.action       submit | withdraw | void | approve | reject | terminate | revoke | addSign | transfer | cc
 * @param {string} [p.comment]    审批意见
 * @param {string} [p.targetUserId] 加签 / 转办 / 抄送的目标人员 ID
 * @param {object} [p.ctx]        条件上下文：{ amount, hasDiff }
 * @param {Function} [p.saveDoc]  持久化单据的回调
 * @param {Function} [p.saveApproval] 持久化审批记录的回调（默认直接写集合）
 * @param {Array} [p.flows]       流程集合
 * @param {Array} [p.approvals]   已有审批记录
 */
export async function runApproval(p) {
  const {
    doc, docKey, bizType, action, comment = '', ctx = {},
    saveDoc, saveApproval, flows = [], approvals = [], assets = []
  } = p

  // 后端模式下把整个审批动作交给服务端完成：状态推进 + 轨迹落库在一次请求内原子完成，
  // 避免前端「先写轨迹再改状态」两次写入导致轨迹缺失或重复。
  if (dataMode === 'api') {
    let data
    try {
      data = await httpService.approvalAction(
        { docKey, docId: doc.id, bizType, action, comment, ctx, targetUserId: p.targetUserId })
    } catch (e) {
      // 服务端的 400/403/409（重复提交、越权、审批链缺配置等）必须变成界面上可见的提示。
      // 所有调用点都按 { ok, message } 弹 ElMessage；异常若直接抛出就是「点了没反应」。
      return { ok: false, message: e?.message || '审批操作失败，请稍后重试' }
    }
    if (data?.status) doc.status = data.status
    // P3-A：柳讯草稿创建成功后打开链接；mock:// 仅用于测试，不弹窗。
    if (data?.approvalMode === 'LIUXUN' && typeof window !== 'undefined'
        && /^https?:\/\//i.test(String(data?.pageUrl || ''))) {
      window.open(data.pageUrl, '_blank', 'noopener,noreferrer')
    }
    // 服务端每次动作都会落一条审批轨迹（提交/通过/驳回/撤销/协作），必须强制重拉。
    // 原来只在协作动作刷新：部门主管点「通过」后弹窗仍停在上一环节「待审批」，
    // 用户再点一次就被后端按真实进度拒绝「当前环节需要由仓管员审批」。
    // 固资审批完结会回写台账（入库转空闲、派发转使用中、维修转回使用中、盘点盘亏待核销等），
    // 任何入口审批成功后都要重拉，否则切到台账页还是旧状态、必须刷新网页才看得见。
    await Promise.all([
      useApprovalStore().load(true).catch(() => {}),
      useFixedAssetStore().loadAll().catch(() => {})
    ])
    return {
      ok: true,
      status: data?.status || doc.status,
      message: data?.message || '操作成功',
      approvalMode: data?.approvalMode,
      draftId: data?.draftId,
      instanceCode: data?.instanceCode,
      pageUrl: data?.pageUrl
    }
  }

  const org = useOrgStore()
  const me = useUserStore().user
  if (!doc || !me) return { ok: false, message: '未登录或单据不存在' }
  // 柳讯来源单据的审批执行权在柳讯，本地端点不推进也不撤回。
  if (doc.approvalSource === 'LIUXUN') {
    return { ok: false, message: '该单据由柳讯审批，不能在本系统执行审批动作' }
  }

  const flow = getFlow(bizType, flows)
  if (!flow) return { ok: false, message: '该业务类型没有启用的审批流程，请先在「系统管理 → 流程配置」中配置' }

  const steps = effectiveSteps(flow, ctx)
  const docApprovals = approvalsOf(approvals, docKey, doc.id)
  const cur = currentStep(steps, docApprovals, org, doc, assets)
  const roleNameOf = step => (step ? ((org.roles.find(r => r.id === stepRoleId(step, org)) || {}).name || '') : '')

  const pushRecord = async record => {
    const row = { id: nextRecordId(), ...record }
    if (saveApproval) return saveApproval(row)
    return dataService.create(COLLECTION.docApprovals, row)
  }
  const base = {
    docKey,
    docId: doc.id,
    docCode: doc.code || doc.docNo || '',
    bizType,
    flowId: flow.id,
    flowCode: flow.code,
    approverId: me.id,
    approverName: me.name,
    approverRoleName: roleNameOf(cur && cur.step),
    time: new Date().toISOString()
  }

  if (action === 'submit') {
    // mock 模式与后端 P2 同口径：按全局模式分流，提交时固化 approvalSource。
    const mode = await approvalSubmitMode()
    if (doc.status !== 'DRAFT' && doc.status !== 'REJECTED') {
      return { ok: false, message: '只有草稿或已驳回的单据可以提交审批' }
    }
    if (!canSubmit(doc, flow, me, org)) return { ok: false, message: '只有单据创建人或流程发起人角色可以提交' }

    if (mode === 'NONE') {
      await pushRecord({ ...base, stepKey: '', stepName: '无需审批直接完结', result: 'AGREE', comment })
      const next = {
        ...doc, status: 'DONE', finishTime: new Date().toISOString(),
        creatorId: doc.creatorId || me.id, approvalSource: 'NONE', holdReason: ''
      }
      if (saveDoc) await saveDoc(next)
      return { ok: true, status: 'DONE', message: '无需审批，单据已直接完结' }
    }
    if (mode === 'LIUXUN') {
      if (!['inbound', 'alloc', 'back', 'repair', 'return'].includes(docKey)) {
        return { ok: false, message: '该单据类型尚未接入柳讯审批，请暂用内部审批' }
      }
      const draftId = `MOCK-DRAFT-${Date.now()}`
      const instanceCode = `MOCK-FLOW-${Date.now()}`
      await pushRecord({ ...base, stepKey: '', stepName: '提交至柳讯审批', result: 'SUBMIT', comment })
      const next = {
        ...doc, status: 'PROCESSING', finishTime: '',
        creatorId: doc.creatorId || me.id, approvalSource: 'LIUXUN',
        holdReason: 'DRAFT_READY', externalDraftId: draftId, externalFlowNo: instanceCode,
        externalDraftUrl: `mock://liuxun/draft/${draftId}`, externalStatus: 'DRAFT_CREATED'
      }
      if (saveDoc) await saveDoc(next)
      return {
        ok: true, status: 'PROCESSING', message: '已创建柳讯草稿，请打开链接确认后发送',
        approvalMode: 'LIUXUN', draftId, instanceCode, pageUrl: `mock://liuxun/draft/${draftId}`
      }
    }
    if (!steps.length) return { ok: false, message: '该流程没有可用环节，请检查流程配置' }
    await pushRecord({ ...base, stepKey: '', stepName: '提交申请', result: 'SUBMIT', comment })
    const next = {
      ...doc, status: 'PROCESSING', finishTime: '',
      creatorId: doc.creatorId || me.id, approvalSource: 'INTERNAL', holdReason: ''
    }
    if (saveDoc) await saveDoc(next)
    return { ok: true, status: 'PROCESSING', message: '已提交审批' }
  }

  if (action === 'withdraw') {
    if (doc.status !== 'PROCESSING') return { ok: false, message: '只有审批中的单据可以撤回' }
    if (!canSubmit(doc, flow, me, org)) return { ok: false, message: '只有单据创建人或流程发起人角色可以撤回' }
    if (!comment.trim()) return { ok: false, message: '撤回必须填写意见' }
    await pushRecord({ ...base, stepKey: '', stepName: '撤回申请', result: 'WITHDRAW', comment })
    const next = { ...doc, status: 'DRAFT', finishTime: '' }
    if (saveDoc) await saveDoc(next)
    return { ok: true, status: 'DRAFT', message: '已撤回，单据回到待提交，可再次提交' }
  }

  if (action === 'void') {
    if (!['DRAFT', 'PROCESSING', 'REJECTED'].includes(doc.status)) {
      return { ok: false, message: '只有待提交、审批中或已驳回的单据可以作废' }
    }
    if (!canSubmit(doc, flow, me, org)) return { ok: false, message: '只有单据创建人或流程发起人角色可以作废' }
    if (doc.status !== 'DRAFT' && !comment.trim()) return { ok: false, message: '作废必须填写意见' }
    await pushRecord({ ...base, stepKey: '', stepName: '作废单据', result: 'VOID', comment })
    const next = { ...doc, status: 'REVOKED', finishTime: new Date().toISOString() }
    if (saveDoc) await saveDoc(next)
    return { ok: true, status: 'REVOKED', message: '单据已作废' }
  }

  if (action === 'terminate') {
    if (doc.status !== 'PROCESSING') return { ok: false, message: '只有审批中的单据可以终止' }
    if (!cur || !canApprove(cur.step, me, org, docApprovals, doc, assets)) {
      return { ok: false, message: '只有当前环节的审批人可以终止' }
    }
    if (!comment.trim()) return { ok: false, message: '终止必须填写意见' }
    await pushRecord({
      ...base, stepKey: cur.step.key, stepName: cur.step.name,
      result: 'TERMINATE', comment
    })
    const next = { ...doc, status: 'REVOKED', finishTime: new Date().toISOString() }
    if (saveDoc) await saveDoc(next)
    return { ok: true, status: 'REVOKED', message: '审批已终止，单据作废' }
  }

  // 兼容旧动作：界面已改为「撤回 / 作废」，保留以免影响历史调用与回归用例
  if (action === 'revoke') {
    if (doc.status !== 'PROCESSING') return { ok: false, message: '只有审批中的单据可以撤销' }
    if (!canSubmit(doc, flow, me, org)) return { ok: false, message: '只有单据创建人或流程发起人角色可以撤销' }
    await pushRecord({ ...base, stepKey: '', stepName: '撤销申请', result: 'REVOKE', comment })
    const next = { ...doc, status: 'REVOKED', finishTime: new Date().toISOString() }
    if (saveDoc) await saveDoc(next)
    return { ok: true, status: 'REVOKED', message: '单据已撤销' }
  }

  // 加签 / 转办 / 抄送：只写轨迹，不推进单据状态（与后端 ApprovalService#collaborate 保持一致）
  if (isCollabAction(action)) {
    if (doc.status !== 'PROCESSING') return { ok: false, message: '只有审批中的单据可以加签、转办或抄送' }
    const target = p.targetUserId
    if (!target) return { ok: false, message: '请选择目标人员' }
    if (target === me.id) return { ok: false, message: '目标人员不能是自己' }
    const targetUser = (org.users || []).find(u => u.id === target)
    if (!targetUser) return { ok: false, message: '目标人员不存在' }
    if (targetUser.status !== 'ENABLED') return { ok: false, message: '目标人员已停用，不能接收审批任务' }
    const cc = action === 'cc'
    if (!cur && !cc) return { ok: false, message: '该单据已无待审环节，不能加签或转办' }
    const isApprover = cur ? canApprove(cur.step, me, org, docApprovals, doc, assets) : false
    if (!isApprover && !(cc && doc.creatorId === me.id)) {
      return { ok: false, message: '只有当前环节的审批人可以执行该动作（抄送还允许单据创建人）' }
    }
    if (!cc && canApprove(cur.step, targetUser, org, docApprovals, doc, assets)) {
      return { ok: false, message: '该人员已是当前环节的审批人' }
    }
    const result = action === 'addSign' ? 'ADD_SIGN' : action === 'transfer' ? 'TRANSFER' : 'CC'
    await pushRecord({
      ...base,
      stepKey: cur ? cur.step.key : '',
      stepName: cur ? cur.step.name : '抄送',
      result,
      comment,
      targetUserId: target
    })
    const targetName = targetUser.name || targetUser.username
    return {
      ok: true,
      status: doc.status,
      message: action === 'addSign' ? `已加签给「${targetName}」`
        : action === 'transfer' ? `已转办给「${targetName}」`
        : `已抄送给「${targetName}」`
    }
  }

  if (doc.status !== 'PROCESSING') return { ok: false, message: '只有审批中的单据可以审批' }
  if (!cur) {
    if (saveDoc) await saveDoc({ ...doc, status: 'DONE', finishTime: new Date().toISOString() })
    return { ok: true, status: 'DONE', message: '审批已全部通过' }
  }
  if (!canApprove(cur.step, me, org, docApprovals, doc, assets)) {
    const who = stepApproversWithRecords(cur.step, org, docApprovals, doc, assets).map(u => u.name).join('、')
    return { ok: false, message: '当前环节「' + cur.step.name + '」需要由「' + (who || roleNameOf(cur.step) || cur.step.approver) + '」审批' }
  }

  if (action === 'reject') {
    if (!comment) return { ok: false, message: '驳回必须填写意见' }
    await pushRecord({ ...base, stepKey: cur.step.key, stepName: cur.step.name, result: 'REJECT', comment })
    const next = { ...doc, status: 'REJECTED', finishTime: new Date().toISOString() }
    if (saveDoc) await saveDoc(next)
    return { ok: true, status: 'REJECTED', message: '已驳回' }
  }

  if (action === 'approve') {
    await pushRecord({ ...base, stepKey: cur.step.key, stepName: cur.step.name, result: 'AGREE', comment })
    const after = currentStep(steps, [...docApprovals, { stepKey: cur.step.key, result: 'AGREE', approverId: me.id }], org, doc, assets)
    const done = !after
    const next = { ...doc, status: done ? 'DONE' : 'PROCESSING', finishTime: done ? new Date().toISOString() : '' }
    if (saveDoc) await saveDoc(next)
    return {
      ok: true,
      status: next.status,
      message: done ? '审批已全部通过，单据完结' : ('已通过「' + cur.step.name + '」，等待下一环节审批')
    }
  }

  return { ok: false, message: '不支持的审批动作：' + action }
}

/** 单据的审批进度（供界面展示） */
export function progressOf(doc, docKey, bizType, flows, approvals, org, ctx = {}, assets = []) {
  const flow = getFlow(bizType, flows)
  if (!flow) return { flow: null, steps: [], current: null, records: [] }
  const steps = effectiveSteps(flow, ctx)
  const records = approvalsOf(approvals, docKey, doc.id)
  const cur = currentStep(steps, records, org, doc, assets)
  return { flow, steps, current: cur, records }
}
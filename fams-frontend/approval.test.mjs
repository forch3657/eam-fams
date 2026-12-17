/**
 * 审批链自动化测试
 * 运行：node --experimental-loader ./.test-loader.mjs ./approval.test.mjs
 */
import { createPinia, setActivePinia } from 'pinia'
import { registerAllSeeds } from './src/services/mock/seed/index.js'
import { dataService } from './src/services/index.js'
import { useOrgStore } from './src/store/org.js'
import { useUserStore } from './src/store/user.js'
import { useApprovalStore } from './src/store/approval.js'
import { ENUMS } from './src/constants/enums.js'
import {
  DOC_BIZ_TYPE, getFlow, effectiveSteps, currentStep, stepApprovers, runApproval, canApprove,
  approvalSubmitMode, isLiuxunDoc, liuxunApprovalUrl
} from './src/services/approval.js'
import { loadSysParams } from './src/services/sysParams.js'

let pass = 0
const fails = []
function ok(cond, msg) {
  if (cond) { pass++ } else { fails.push(msg) }
}
function eq(actual, expected, msg) {
  ok(actual === expected, `${msg}（期望 ${expected}，实际 ${actual}）`)
}

setActivePinia(createPinia())
registerAllSeeds()

// Node 环境没有 localStorage / sessionStorage，补一个内存实现
const memStore = () => {
  const m = new Map()
  return {
    getItem: k => (m.has(k) ? m.get(k) : null),
    setItem: (k, v) => m.set(k, String(v)),
    removeItem: k => m.delete(k),
    clear: () => m.clear()
  }
}
globalThis.localStorage = memStore()
globalThis.sessionStorage = memStore()

const org = useOrgStore()
const user = useUserStore()
const approval = useApprovalStore()
await org.loadAll()
await approval.load()

const approvals = []
/** 固资单据本身没有 dept_id，归属部门要由关联资产推导：审批人与工作台待办都依赖它 */
const mockAssets = await dataService.list('fixed-assets')
const saveApproval = async row => {
  approvals.push(row)
  return row
}
/** 引擎把新单据交给回调持久化；测试里直接回写到当前单据对象 */
let currentDoc = null
const saveDoc = async next => { Object.assign(currentDoc, next) }
/** 取某张单据的审批记录 */
const approvalsOfDoc = (docKey, docId) => approvals.filter(a => a.docKey === docKey && a.docId === docId)

async function login(username) {
  const res = await user.login(username, '123456')
  if (!res.ok) throw new Error(`登录失败：${username}`)
  return user.user
}

// ---------------------------------------------------------------- 1. 流程配置完整性
const bizTypes = Object.keys(ENUMS.BUSINESS_TYPE)
for (const bt of bizTypes) {
  const flow = getFlow(bt, approval.flows)
  ok(!!flow, `业务类型 ${bt} 没有启用的审批流程`)
}
eq(Object.keys(DOC_BIZ_TYPE).length, 11, '单据类型到业务类型的映射条数')
eq(Object.keys(ENUMS.BUSINESS_TYPE).length, 11, '审批业务类型条数')

// 纵向审批：部门负责人 / 分管领导按「单据归属部门」解析到唯一的人，
// 因此用生产部（D6）作为探针部门校验每个环节都能解析出审批人。
// 调拨的两类使用人环节按单据字段解析，探针单据需带上快照与目标使用人
const probeDoc = { deptId: 'D6', beforeUserId: 'U3', toUserId: 'U3', borrowerId: 'U3' }
for (const flow of approval.flows) {
  ok(Array.isArray(flow.steps) && flow.steps.length > 0, `流程 ${flow.code} 没有环节`)
  ok(!!flow.initiatorRoleId, `流程 ${flow.code} 未指定发起角色`)
  ok(org.roles.some(r => r.id === flow.initiatorRoleId), `流程 ${flow.code} 的发起角色不存在`)
  for (const s of flow.steps || []) {
    ok(org.roles.some(r => r.id === s.approverRoleId), `流程 ${flow.code} 环节「${s.name}」的审批角色不存在`)
    ok(['ANY', 'SEQUENCE', 'ALL'].includes(s.mode), `流程 ${flow.code} 环节「${s.name}」的审批方式编码非法：${s.mode}`)
    ok(['NONE', 'AMOUNT_GT', 'HAS_DIFF', 'HAS_ASSET_USER', 'HAS_BORROWER'].includes(s.conditionType), `流程 ${flow.code} 环节「${s.name}」的触发条件编码非法`)
    ok(stepApprovers(s, org, probeDoc).length > 0, `流程 ${flow.code} 环节「${s.name}」没有可审批的启用账号`)
  }
}

// ---------------------------------------------------------------- 2. 触发条件
const disposeFlow = getFlow('DISPOSE', approval.flows)
eq(effectiveSteps(disposeFlow, { amount: 1000 }).length, 1, '小金额处置单只生效 1 个环节')
eq(effectiveSteps(disposeFlow, { amount: 385000 }).length, 4, '大金额处置单生效 4 个环节')
const invFlow = getFlow('INVENTORY', approval.flows)
eq(effectiveSteps(invFlow, { hasDiff: false }).length, 1, '无差异盘点单只生效 1 个环节')
eq(effectiveSteps(invFlow, { hasDiff: true }).length, 3, '有差异盘点单生效 3 个环节')

// ---------------------------------------------------------------- 3. 会签：全部通过才推进
const allSteps = [{ key: 'x1', name: '会签环节', approverRoleId: 'R5', mode: 'ALL' }]
const allMembers = stepApprovers(allSteps[0], org)
const oneAgree = [{ stepKey: 'x1', result: 'AGREE', approverId: allMembers[0].id }]
ok(!!currentStep(allSteps, oneAgree, org), '会签只通过 1 人时不应推进')
const allAgree = allMembers.map(u => ({ stepKey: 'x1', result: 'AGREE', approverId: u.id }))
eq(currentStep(allSteps, allAgree, org), null, '会签全部通过后应推进')

// ---------------------------------------------------------------- 4. 完整审批链（处置 4 环节）
// 资产 A05 属生产部 D6：部门负责人=陈刚 U7，分管领导=马文远 U18
const doc = await dataService.create('fixed-asset-doc-lists-dispose', {
  code: 'CZTEST9001',
  name: '自动化测试处置单',
  companyId: 'C1',
  assetId: 'A05',
  creatorId: 'U17',
  createTime: new Date().toISOString(),
  finishTime: '',
  remark: '审批链测试',
  status: 'DRAFT'
})
const ctx = { amount: 385000, hasDiff: false }
currentDoc = doc

await login('asset') // U17 资产管理员（单据创建人 + 流程发起角色）
let res = await runApproval({
  doc, docKey: 'dispose', bizType: 'DISPOSE', action: 'submit', ctx,
  flows: approval.flows, approvals, saveDoc: saveDoc, saveApproval, assets: mockAssets
})
ok(res.ok, '提交审批失败：' + res.message)
eq(doc.status, 'PROCESSING', '提交后单据状态')
eq(approvals.length, 1, '提交后审批记录条数')

// 非当前环节角色不能审批
await login('wangqiang') // U4 资产使用人
res = await runApproval({
  doc, docKey: 'dispose', bizType: 'DISPOSE', action: 'approve', ctx,
  flows: approval.flows, approvals, saveDoc: saveDoc, saveApproval, assets: mockAssets
})
ok(!res.ok, '资产使用人不应能审批处置单')

// 第一环节：归属部门的负责人（纵向审批：别的部门主管不行）
await login('chengang') // U7 生产部负责人
res = await runApproval({
  doc, docKey: 'dispose', bizType: 'DISPOSE', action: 'approve', comment: '同意', ctx,
  flows: approval.flows, approvals, saveDoc: saveDoc, saveApproval, assets: mockAssets
})
ok(res.ok, '部门负责人审批失败：' + res.message)
eq(currentStep(effectiveSteps(disposeFlow, ctx), approvalsOfDoc('dispose', doc.id), org, doc, mockAssets).step.key, 's2', '通过后应进入财务复核')

// 第二环节：财务管理员
await login('lina') // U3 财务管理员
res = await runApproval({
  doc, docKey: 'dispose', bizType: 'DISPOSE', action: 'approve', comment: '金额核对无误', ctx,
  flows: approval.flows, approvals, saveDoc: saveDoc, saveApproval, assets: mockAssets
})
ok(res.ok, '财务复核失败：' + res.message)
eq(currentStep(effectiveSteps(disposeFlow, ctx), approvalsOfDoc('dispose', doc.id), org, doc, mockAssets).step.key, 's3', '通过后应进入分管副总审批')

// 第三环节：分管领导（纵向审批：别的部门分管副总不行）
await login('fuzong') // U18 分管副总
res = await runApproval({
  doc, docKey: 'dispose', bizType: 'DISPOSE', action: 'approve', comment: '同意处置', ctx,
  flows: approval.flows, approvals, saveDoc: saveDoc, saveApproval, assets: mockAssets
})
ok(res.ok, '分管领导审批失败：' + res.message)
eq(currentStep(effectiveSteps(disposeFlow, ctx), approvalsOfDoc('dispose', doc.id), org, doc, mockAssets).step.key, 's4', '通过后应进入审计备案')

// 第四环节：审计员
await login('chenjing') // U13 审计员
res = await runApproval({
  doc, docKey: 'dispose', bizType: 'DISPOSE', action: 'approve', comment: '已备案', ctx,
  flows: approval.flows, approvals, saveDoc: saveDoc, saveApproval, assets: mockAssets
})
ok(res.ok, '审计备案失败：' + res.message)
eq(doc.status, 'DONE', '全部通过后单据应完结')
eq(approvals.length, 5, '完结时的审批记录条数')

// ---------------------------------------------------------------- 5. 驳回 → 重提 → 再驳回
// 资产 A01 属技术部 D1：部门负责人=张伟 U2（纵向审批：只有他本人能批）
const doc2 = await dataService.create('fixed-asset-doc-lists-borrow', {
  code: 'JCTEST9001', name: '自动化测试借出单', companyId: 'C1', assetId: 'A01',
  creatorId: 'U4', createTime: new Date().toISOString(), finishTime: '', remark: '', status: 'DRAFT'
})
const ctx2 = { amount: 8500, hasDiff: false }
currentDoc = doc2
await login('wangqiang') // U4 资产使用人（发起角色 R3）
res = await runApproval({
  doc: doc2, docKey: 'borrow', bizType: 'BORROW', action: 'submit', ctx: ctx2,
  flows: approval.flows, approvals, saveDoc: saveDoc, saveApproval, assets: mockAssets
})
ok(res.ok, '借出单提交失败：' + res.message)

await login('zhangwei')
res = await runApproval({
  doc: doc2, docKey: 'borrow', bizType: 'BORROW', action: 'reject', comment: '归还日期不合理', ctx: ctx2,
  flows: approval.flows, approvals, saveDoc: saveDoc, saveApproval, assets: mockAssets
})
ok(res.ok, '驳回失败：' + res.message)
eq(doc2.status, 'REJECTED', '驳回后单据状态')

// 驳回必须填意见
await login('zhangwei')
res = await runApproval({
  doc: doc2, docKey: 'borrow', bizType: 'BORROW', action: 'reject', comment: '', ctx: ctx2,
  flows: approval.flows, approvals, saveDoc: saveDoc, saveApproval, assets: mockAssets
})
ok(!res.ok, '驳回未填意见时应失败')

// 重新提交 → 应回到被驳回的环节
await login('wangqiang')
res = await runApproval({
  doc: doc2, docKey: 'borrow', bizType: 'BORROW', action: 'submit', ctx: ctx2,
  flows: approval.flows, approvals, saveDoc: saveDoc, saveApproval, assets: mockAssets
})
ok(res.ok, '重新提交失败：' + res.message)
eq(doc2.status, 'PROCESSING', '重新提交后单据状态')
eq(currentStep(effectiveSteps(getFlow('BORROW', approval.flows), ctx2), approvalsOfDoc('borrow', doc2.id), org, doc2, mockAssets).step.key, 's1',
  '重新提交后应回到被驳回的环节')

// ---------------------------------------------------------------- 6. 撤销
await login('wangqiang')
res = await runApproval({
  doc: doc2, docKey: 'borrow', bizType: 'BORROW', action: 'revoke', comment: '不需要了', ctx: ctx2,
  flows: approval.flows, approvals, saveDoc: saveDoc, saveApproval, assets: mockAssets
})
ok(res.ok, '撤销失败：' + res.message)
eq(doc2.status, 'REVOKED', '撤销后单据状态')

// ---------------------------------------------------------------- 7. 未配置流程的业务类型
res = await runApproval({
  doc: { id: 'X1', status: 'DRAFT' }, docKey: 'unknown', bizType: 'UNKNOWN', action: 'submit',
  flows: approval.flows, approvals, saveDoc: saveDoc, saveApproval
})
ok(!res.ok, '未配置流程时提交应失败')

// ---------------------------------------------------------------- 8. canApprove 判定
// 纵向审批：第一个环节是「归属部门负责人」，只有该负责人本人可批
const s1 = disposeFlow.steps[0]
const disposeProbe = { assetId: 'A05' } // 生产部 D6
ok(canApprove(s1, { id: 'U7' }, org, [], disposeProbe, mockAssets), '归属部门负责人应可审批第一环节')
ok(!canApprove(s1, { id: 'U8' }, org, [], disposeProbe, mockAssets), '其他部门主管不应可审批第一环节')
ok(!canApprove(s1, { id: 'U4' }, org, [], disposeProbe, mockAssets), '资产使用人不应可审批第一环节')
ok(!canApprove(s1, { id: 'U16' }, org, [], disposeProbe, mockAssets), '已停用账号不应可审批')

// ---------------------------------------------------------------- 9. 六动作：撤回 / 作废 / 终止
// 独立单据验证 mock 引擎与后端同口径：状态迁移、意见必填、发起人不能终止、终态只读
await login('wangqiang') // U4：单据创建人，不是审批人
const doc3 = await dataService.create('fixed-asset-doc-lists-borrow', {
  code: 'JCTEST9003', name: '六动作测试借出单', companyId: 'C1', assetId: 'A01',
  creatorId: 'U4', createTime: new Date().toISOString(), finishTime: '', remark: '', status: 'DRAFT'
})
currentDoc = doc3
const ctx3 = { amount: 100, hasDiff: false }
const act3 = (action, comment = 'E2E 六动作') => runApproval({
  doc: doc3, docKey: 'borrow', bizType: 'BORROW', action, comment, ctx: ctx3,
  flows: approval.flows, approvals, saveDoc, saveApproval, assets: mockAssets
})

res = await act3('submit')
ok(res.ok, '六动作：提交失败 ' + res.message)
res = await act3('withdraw', '')
ok(!res.ok, '六动作：撤回未填意见应失败')
res = await act3('withdraw')
ok(res.ok, '六动作：撤回失败 ' + res.message)
eq(doc3.status, 'DRAFT', '六动作：撤回后应回到待提交')
ok(approvalsOfDoc('borrow', doc3.id).some(a => a.result === 'WITHDRAW'), '六动作：应留 WITHDRAW 轨迹')
res = await act3('submit')
ok(res.ok, '六动作：撤回后应可再次提交')
res = await act3('terminate')
ok(!res.ok, '六动作：发起人不应能终止')
res = await act3('void', '')
ok(!res.ok, '六动作：作废未填意见应失败')
res = await act3('void')
ok(res.ok, '六动作：作废失败 ' + res.message)
eq(doc3.status, 'REVOKED', '六动作：作废后应为终态')
ok(approvalsOfDoc('borrow', doc3.id).some(a => a.result === 'VOID'), '六动作：应留 VOID 轨迹')
res = await act3('submit')
ok(!res.ok, '六动作：作废后不应能再提交')

// ---------------------------------------------------------------- 审批模式三分支提交路由（P2）
{
  const internalKey = 'sys.approval.internal.enabled'
  const liuxunKey = 'sys.approval.liuxun.enabled'
  const params = await dataService.list('system-params')
  const internalRow = params.find(r => r.key === internalKey)
  const liuxunRow = params.find(r => r.key === liuxunKey)
  ok(!!internalRow && !!liuxunRow, '三分支：两个参数种子都应存在')

  const setMode = async (internal, liuxun) => {
    await dataService.update('system-params', internalRow.id, { value: String(internal) })
    await dataService.update('system-params', liuxunRow.id, { value: String(liuxun) })
    await loadSysParams()
  }
  const freshDoc = async (code, docKey = 'borrow', bizType = 'BORROW') => {
    const doc = await dataService.create(`fixed-asset-doc-lists-${docKey}`, {
      code, name: '审批模式路由测试单', companyId: 'C1', assetId: 'A02',
      creatorId: 'U4', createTime: new Date().toISOString(), finishTime: '', remark: '', status: 'DRAFT'
    })
    currentDoc = doc
    return doc
  }
  const actOn = (doc, docKey, bizType, action = 'submit') => runApproval({
    doc, docKey, bizType, action, comment: '路由测试',
    ctx: { amount: 100, hasDiff: false }, flows: approval.flows, approvals,
    saveDoc, saveApproval, assets: mockAssets
  })

  // 仅内部开 → INTERNAL，走现有 WF，固化来源
  await setMode(true, false)
  eq(await approvalSubmitMode(), 'INTERNAL', '三分支：默认应为 INTERNAL')
  let doc = await freshDoc('JCTEST9005')
  res = await actOn(doc, 'borrow', 'BORROW')
  ok(res.ok && doc.status === 'PROCESSING' && doc.approvalSource === 'INTERNAL', '三分支：内部提交应固化 INTERNAL')
  ok(approvalsOfDoc('borrow', doc.id).some(a => a.result === 'SUBMIT' && a.stepName === '提交申请'), '三分支：内部提交轨迹应保留')

  // 两个都关 → NONE，直接完结并留痕
  await setMode(false, false)
  eq(await approvalSubmitMode(), 'NONE', '三分支：双关应为 NONE')
  doc = await freshDoc('JCTEST9006')
  res = await actOn(doc, 'borrow', 'BORROW')
  ok(res.ok && doc.status === 'DONE' && doc.approvalSource === 'NONE', '三分支：NONE 应直接完结并固化来源')
  ok(approvalsOfDoc('borrow', doc.id).some(a => a.result === 'AGREE' && a.stepName === '无需审批直接完结'), '三分支：NONE 应有免审批轨迹')

  // 柳讯开、内部关 → LIUXUN，只固化来源并锁定，不生成本地审批步骤
  await setMode(false, true)
  eq(await approvalSubmitMode(), 'LIUXUN', '三分支：仅柳讯开应为 LIUXUN')
  doc = await freshDoc('JCTEST9007', 'alloc', 'DISPATCH')
  res = await actOn(doc, 'alloc', 'DISPATCH')
  ok(res.ok && doc.status === 'PROCESSING' && doc.approvalSource === 'LIUXUN', '三分支：柳讯提交应固化来源并锁定')
  eq(doc.holdReason, 'DRAFT_READY', '三分支：柳讯草稿创建后应标记为 DRAFT_READY')
  ok(approvalsOfDoc('alloc', doc.id).some(a => a.stepName === '提交至柳讯审批'), '三分支：柳讯提交轨迹应标明渠道')

  // 同口径（9.1）：mock 分支柳讯提交写回的外部字段集必须与 API 分支（ApprovalService 提交）一致。
  // API 分支写 approvalSource/externalDraftId/externalFlowNo/externalDraftUrl/externalStatus=DRAFT_CREATED/holdReason=DRAFT_READY。
  eq(doc.externalStatus, 'DRAFT_CREATED', '同口径：mock 柳讯提交应写 externalStatus=DRAFT_CREATED')
  ok(String(doc.externalDraftId || '').startsWith('MOCK-DRAFT-'), '同口径：mock 应写 externalDraftId')
  ok(String(doc.externalFlowNo || '').startsWith('MOCK-FLOW-'), '同口径：mock 应写 externalFlowNo')
  eq(doc.externalDraftUrl, `mock://liuxun/draft/${doc.externalDraftId}`, '同口径：mock 应写 externalDraftUrl')
  // 草稿阶段 externalApprovalUrl 为空（审批单地址要等用户在柳讯发起后才有），与 API 分支一致
  ok(!doc.externalApprovalUrl, '同口径：草稿阶段 externalApprovalUrl 应为空')
  // 返回值签名与 API 分支一致：approvalMode/draftId/instanceCode/pageUrl
  eq(res.approvalMode, 'LIUXUN', '同口径：返回 approvalMode=LIUXUN')
  eq(res.draftId, doc.externalDraftId, '同口径：返回 draftId 与写回的 externalDraftId 一致')
  eq(res.instanceCode, doc.externalFlowNo, '同口径：返回 instanceCode 与写回的 externalFlowNo 一致')
  eq(res.pageUrl, doc.externalDraftUrl, '同口径：返回 pageUrl 与写回的 externalDraftUrl 一致')

  // 柳讯来源单据不能再走本地审批动作
  res = await actOn(doc, 'alloc', 'DISPATCH', 'approve')
  ok(!res.ok && res.message.includes('由柳讯审批'), '三分支：柳讯来源单据应拒绝本地审批')

  // 双开 → 柳讯优先；未接入柳讯的单据类型明确拦截
  await setMode(true, true)
  eq(await approvalSubmitMode(), 'LIUXUN', '三分支：双开应柳讯优先')
  doc = await freshDoc('JCTEST9008')
  res = await actOn(doc, 'borrow', 'BORROW')
  ok(!res.ok && res.message.includes('尚未接入柳讯审批'), '三分支：未接入单据类型应明确拦截')
  // 退库单 2026-12-17 接入柳讯审批（flowId=261），不应再被白名单拦截
  doc = await freshDoc('JCTEST9009')
  res = await actOn(doc, 'back', 'RETURN')
  ok(!(res.message && res.message.includes('尚未接入柳讯审批')), '三分支：退库单已接入柳讯审批，不应被拦截')
  // 维修单 2026-12-17 接入柳讯审批（flowId=262），不应再被白名单拦截
  doc = await freshDoc('JCTEST9010')
  res = await actOn(doc, 'repair', 'REPAIR')
  ok(!(res.message && res.message.includes('尚未接入柳讯审批')), '三分支：维修单已接入柳讯审批，不应被拦截')
  // 低值退库单 2026-12-17 接入柳讯审批（flowId=263），docKey=return，不应再被白名单拦截
  doc = await freshDoc('JCTEST9011')
  res = await actOn(doc, 'return', 'LV_RETURN')
  ok(!(res.message && res.message.includes('尚未接入柳讯审批')), '三分支：低值退库单已接入柳讯审批，不应被拦截')

  // 恢复默认，避免影响后续测试
  await setMode(true, false)
  eq(await approvalSubmitMode(), 'INTERNAL', '三分支：恢复后应为 INTERNAL')
}

// ---------------------------------------------------------------- P6：柳讯来源展示判定
{
  ok(isLiuxunDoc({ approvalSource: 'LIUXUN' }), 'P6：LIUXUN 来源应判定为柳讯审批')
  ok(isLiuxunDoc({ approvalSource: 'liuxun' }), 'P6：来源编码大小写不敏感')
  ok(!isLiuxunDoc({ approvalSource: 'INTERNAL' }), 'P6：内部来源不应判定为柳讯')
  ok(!isLiuxunDoc({}), 'P6：无来源字段不应判定为柳讯')
  eq(liuxunApprovalUrl({ externalApprovalUrl: 'https://liuxun.example/sheet?id=1' }),
    'https://liuxun.example/sheet?id=1', 'P6：http 审批单链接应可打开')
  eq(liuxunApprovalUrl({ externalApprovalUrl: 'mock://liuxun/draft/1' }), '',
    'P6：mock:// 草稿链接不应打开')
  eq(liuxunApprovalUrl({}), '', 'P6：草稿阶段无审批单链接应返回空')
  // 柳讯回调 redirect 为裸地址（无 authCode）：从草稿链接补全，避免前端报“缺少授权配置 authCode”
  const draft = 'http://172.21.21.118:8080/FlowWeb/#/user-center/createflow?flowId=260&source=hr&authCode=LIUXUN_KEY&draftId=499'
  eq(liuxunApprovalUrl({
    externalApprovalUrl: 'http://172.21.21.118:8080/FlowWeb/#/user-center/flowdetailfull?flowVersionId=2154&flowInstanceId=2121&nodeInstanceId=9613',
    externalDraftUrl: draft
  }), 'http://172.21.21.118:8080/FlowWeb/#/user-center/flowdetailfull?flowVersionId=2154&flowInstanceId=2121&nodeInstanceId=9613&authCode=LIUXUN_KEY',
    'P6：裸审批链接应从草稿链接补全 authCode')
  eq(liuxunApprovalUrl({
    externalApprovalUrl: 'https://liuxun.example/sheet?id=1&authCode=ALREADY',
    externalDraftUrl: draft
  }), 'https://liuxun.example/sheet?id=1&authCode=ALREADY',
    'P6：审批链接已有 authCode 不应覆盖')
  eq(liuxunApprovalUrl({
    externalApprovalUrl: 'https://liuxun.example/sheet?id=1',
    externalDraftUrl: 'https://liuxun.example/draft?flowId=260'
  }), 'https://liuxun.example/sheet?id=1',
    'P6：草稿链接无 authCode 时保持原样')
}

// ---------------------------------------------------------------- 输出
console.log(`\n审批链测试：通过 ${pass} 项，失败 ${fails.length} 项`)
if (fails.length) {
  fails.forEach(f => console.log('  ✗ ' + f))
  process.exit(1)
}
console.log('全部通过 ✅')

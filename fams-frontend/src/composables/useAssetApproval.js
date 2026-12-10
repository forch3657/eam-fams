import { computed, ref } from 'vue'
import { dataService, COLLECTION } from '../services'
import {
  BIZ_DOC_REGISTRY, getFlow, effectiveSteps, approvalsOf, currentStep,
  canSubmit, canApprove, runApproval
} from '../services/approval'
import { DOC_IN_FLIGHT_STATUS } from '../constants/enums'
import { useApprovalStore } from '../store/approval'
import { useFixedAssetStore } from '../store/fixedAsset'
import { useOrgStore } from '../store/org'
import { useUserStore } from '../store/user'

/**
 * 资产台账行级审批入口：按资产找出关联的在途单据，并提供与业务页签
 * （FixedAssetDocList）完全同源的判定与审批动作。
 *
 * 设计要点：
 * - 单据维度的数据来自 8 类 fixed-asset-doc-lists-* 集合，按 assetId 反查；
 * - 只列在途（DRAFT/PROCESSING/REJECTED），终态单据不出现在这里；
 * - 判定复用 getFlow/effectiveSteps/currentStep/canSubmit/canApprove，
 *   不再实现第二套状态机；审批统一走 runApproval（API 模式服务端原子推进）。
 */
export function useAssetApproval() {
  const approvalStore = useApprovalStore()
  const assetStore = useFixedAssetStore()
  const orgStore = useOrgStore()
  const userStore = useUserStore()

  const docs = ref([])
  const loaded = ref(false)

  async function load(force = false) {
    if (loaded.value && !force) return docs.value
    const bizTypes = Object.keys(BIZ_DOC_REGISTRY).filter(bt => BIZ_DOC_REGISTRY[bt].scope === 'fixed-asset')
    const results = await Promise.all(bizTypes.map(async bizType => {
      try {
        const rows = await dataService.list(BIZ_DOC_REGISTRY[bizType].collection)
        return (rows || []).map(row => ({ ...row, _docKey: BIZ_DOC_REGISTRY[bizType].docKey, _bizType: bizType }))
      } catch {
        // 无权限 / 集合不存在：按空处理，不能因为一类单据失败就整页无审批入口
        return []
      }
    }))
    docs.value = results.flat()
    loaded.value = true
    return docs.value
  }

  /** 某资产关联的在途单据（按创建时间倒序） */
  function inFlightOf(assetId) {
    if (!assetId) return []
    return docs.value
      .filter(d => d.assetId === assetId && DOC_IN_FLIGHT_STATUS.includes(d.status))
      .sort((a, b) => String(b.createTime || '').localeCompare(String(a.createTime || '')))
  }

  function flowOf(doc) {
    return doc ? getFlow(doc._bizType, approvalStore.flows) : null
  }

  function ctxOf(doc) {
    const asset = assetStore.assets.find(a => a.id === doc?.assetId)
    return {
      amount: Number(asset?.original || doc?.amount || 0),
      hasDiff: false,
      disposeType: doc?.disposeType || '',
      hasAssetUser: !!doc?.beforeUserId || !!asset?.userId,
      hasBorrower: !!doc?.borrowerId
    }
  }

  function currentOf(doc) {
    const flow = flowOf(doc)
    if (!flow) return null
    const steps = effectiveSteps(flow, ctxOf(doc))
    const records = approvalsOf(approvalStore.approvals, doc._docKey, doc.id)
    return currentStep(steps, records, orgStore, doc, assetStore.assets)
  }

  /** 当前用户可提交该单据（草稿 / 已驳回） */
  function canSubmitDoc(doc) {
    const flow = flowOf(doc)
    if (!flow || (doc.status !== 'DRAFT' && doc.status !== 'REJECTED')) return false
    return canSubmit(doc, flow, userStore.user, orgStore)
  }

  /** 当前用户可审批该单据当前环节 */
  function canApproveDoc(doc) {
    if (doc.status !== 'PROCESSING') return false
    const cur = currentOf(doc)
    if (!cur) return false
    return canApprove(cur.step, userStore.user, orgStore, cur.records, doc, assetStore.assets)
  }

  /** 发起人可撤销进行中的单据 */
  function canRevokeDoc(doc) {
    const flow = flowOf(doc)
    if (!flow || doc.status !== 'PROCESSING') return false
    return canSubmit(doc, flow, userStore.user, orgStore)
  }

  /** 是否有任意可执行动作，决定资产行是否显示审批入口 */
  function hasAction(assetId) {
    return inFlightOf(assetId).some(d => canSubmitDoc(d) || canApproveDoc(d) || canRevokeDoc(d))
  }

  /** 执行审批动作；forceReload 用于单据列表刷新回调（由调用方传入） */
  async function run(doc, action, comment = '', targetUserId = '', forceReload) {
    if (!approvalStore.loaded) await approvalStore.load().catch(() => {})
    const res = await runApproval({
      doc,
      docKey: doc._docKey,
      bizType: doc._bizType,
      action,
      comment,
      targetUserId,
      ctx: ctxOf(doc),
      flows: approvalStore.flows,
      approvals: approvalStore.approvals,
      assets: assetStore.assets,
      saveDoc: async next => {
        Object.assign(doc, next)
        if (typeof forceReload === 'function') await forceReload()
      },
      saveApproval: row => approvalStore.addApproval(row)
    })
    if (res.ok) await load(true)
    return res
  }

  return {
    load, loaded, inFlightOf, ctxOf,
    canSubmitDoc, canApproveDoc, canRevokeDoc, hasAction, run
  }
}

export default useAssetApproval

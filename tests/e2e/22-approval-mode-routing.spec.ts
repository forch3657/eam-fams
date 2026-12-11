import { expect, test, type Page } from '@playwright/test'
import { loginViaApi, seedSession, type Session } from './fixtures/auth'
import { apiList, apiPost, withApi } from './fixtures/p5'
import { pickOrgUnit, uniqueSuffix } from './fixtures/data'
import { shot, waitSettled } from './fixtures/artifacts'

/**
 * P1/P2 审批模式三分支回归：
 * - 设置页四种开关组合均可保存；
 * - INTERNAL/NONE/LIUXUN 提交行为与本地审批隔离；
 * - 设置页表格做 Playwright 图像快照回归。
 *
 * 数据约束：只创建 E2E_AMR_ 前缀资产/单据；系统参数在 afterAll 恢复。
 */

let admin: Session
let org: { companyId: string; deptId: string }
const originalParams: Record<string, string> = {}
const createdDocs: Array<{ id: string; code: string }> = []
const createdAssets: string[] = []

const INTERNAL_KEY = 'sys.approval.internal.enabled'
const LIUXUN_KEY = 'sys.approval.liuxun.enabled'

test.beforeAll(async () => {
  admin = await loginViaApi()
  org = await pickOrgUnit(admin)
  const rows = await apiList(admin, 'system-params')
  for (const row of rows) {
    if (row.key === INTERNAL_KEY || row.key === LIUXUN_KEY) {
      originalParams[String(row.key)] = String(row.value)
    }
  }
  expect(originalParams[INTERNAL_KEY], '缺少内部审批开关种子').toBeTruthy()
  expect(originalParams[LIUXUN_KEY], '缺少柳讯审批开关种子').toBeTruthy()
})

test.afterAll(async () => {
  // 先恢复全局参数，避免把运行中的生产栈留在非默认模式
  await setModeApi(
    originalParams[INTERNAL_KEY] !== 'false',
    originalParams[LIUXUN_KEY] === 'true'
  )
  // 只回收本用例新建的 E2E_ 数据，不清库、不碰真实数据
  for (const doc of createdDocs) {
    await withApi(admin, async api => {
      await api.delete(`/api/fixed-asset-doc-lists-inbound/${doc.id}`).catch(() => null)
    })
  }
  for (const id of createdAssets) {
    await withApi(admin, async api => {
      await api.delete(`/api/fixed-assets/${id}`).catch(() => null)
    })
  }
})

async function setModeApi(internal: boolean, liuxun: boolean) {
  const rows = await apiList(admin, 'system-params')
  await withApi(admin, async api => {
    for (const row of rows) {
      if (row.key !== INTERNAL_KEY && row.key !== LIUXUN_KEY) continue
      const value = row.key === INTERNAL_KEY ? String(internal) : String(liuxun)
      await api.put(`/api/system-params/${row.id}`, { data: { ...row, value } })
    }
  })
}

async function setParamViaUi(page: Page, key: string, value: string, label: string) {
  await page.getByPlaceholder('参数键名').fill(key)
  await page.getByRole('button', { name: '查询' }).click()
  await waitSettled(page)
  const row = page.locator('.el-table__row').filter({ hasText: key }).first()
  await expect(row, `${label} 参数行应可见`).toBeVisible()
  await row.getByRole('button', { name: '编辑' }).click()
  const dialog = page.locator('.el-dialog:visible').last()
  await expect(dialog).toBeVisible()
  const valueField = dialog.locator('.el-form-item').filter({ hasText: '参数值' })
  if (key === INTERNAL_KEY || key === LIUXUN_KEY) {
    const select = valueField.locator('.el-select')
    await expect(select, `${label} 参数值应为 true/false 下拉`).toBeVisible()
    await select.click()
    const option = value === 'true' ? 'true（启用）' : 'false（停用）'
    await page.locator('.el-select-dropdown:visible .el-select-dropdown__item')
      .filter({ hasText: option }).first().click()
  } else {
    await valueField.locator('input').fill(value)
  }
  await dialog.getByRole('button', { name: '保存' }).click()
  await expect(page.locator('.el-message--success').last()).toBeVisible()
  await expect(row.locator('td').nth(2), `${label} 保存后表格值应更新`).toHaveText(value)
}

async function createFixture(tag: string) {
  const suffix = uniqueSuffix()
  const asset = await apiPost(admin, 'fixed-assets', {
    code: `E2E_AMR_GD_${tag}_${suffix}`,
    name: `E2E_AMR_审批模式资产_${tag}`,
    category: 'ELECTRONIC',
    companyId: org.companyId,
    deptId: org.deptId,
    status: 'PENDING_INBOUND',
    original: 1000,
    net: 1000,
    amount: 1000
  })
  createdAssets.push(String(asset.id))
  const doc = await apiPost(admin, 'fixed-asset-doc-lists-inbound', {
    code: `E2E_AMR_RK_${tag}_${suffix}`,
    name: `E2E_AMR_${tag} 入库单`,
    companyId: org.companyId,
    assetId: asset.id,
    creatorId: admin.user.id,
    status: 'DRAFT'
  })
  createdDocs.push({ id: String(doc.id), code: String(doc.code) })
  return { asset, doc, code: String(doc.code), id: String(doc.id) }
}

async function submitFromUi(page: Page, code: string, testInfo: Parameters<typeof shot>[1]) {
  await seedSession(page.context(), admin)
  await page.goto('/fixed-assets?tab=inbound')
  await waitSettled(page)
  const docList = page.locator('.doc-list:visible').first()
  await expect(docList).toBeVisible()
  await docList.getByPlaceholder('请输入单据编号').fill(code)
  await docList.getByRole('button', { name: '查询' }).click()
  await waitSettled(page)
  const row = page.locator('.el-table__row').filter({ hasText: code }).first()
  await expect(row, `单据 ${code} 应在入库列表可见`).toBeVisible()
  await shot(page, testInfo, 1, '提交前草稿行')
  // 当前单据列表把审批动作收进「审批」下拉，不再平铺“提交”按钮
  await row.locator('button').filter({ hasText: '审批' }).first().click()
  await page.locator('.el-dropdown-menu__item:visible')
    .filter({ hasText: /^提交$/ }).first().click()
  return row
}

async function docSnapshot(id: string) {
  return withApi(admin, async api => {
    const res = await api.get(`/api/fixed-asset-doc-lists-inbound/${id}`)
    return (await res.json()).data as Record<string, any>
  })
}

test('[AMR-01] 系统参数四种开关组合均可保存，设置页图像快照稳定', async ({ page }, testInfo) => {
  await seedSession(page.context(), admin)
  await page.goto('/system/params')
  await waitSettled(page)

  // 双关 = NONE：P1 前会被设置页拦截，现在应可保存
  await setParamViaUi(page, INTERNAL_KEY, 'false', '内部审批')
  await setParamViaUi(page, LIUXUN_KEY, 'false', '柳讯审批')
  await page.getByPlaceholder('参数键名').fill(LIUXUN_KEY)
  await page.getByRole('button', { name: '查询' }).click()
  await waitSettled(page)
  await shot(page, testInfo, 1, '双关保存后的系统参数')
  const table = page.locator('.el-table').first()
  const row = page.locator('.el-table__row').filter({ hasText: LIUXUN_KEY }).first()
  await expect(table).toHaveScreenshot('approval-mode-none.png', {
    mask: [row.locator('td').nth(5), row.locator('td').nth(6)]
  })

  // 双开 = 柳讯优先：同样应可保存
  await setParamViaUi(page, INTERNAL_KEY, 'true', '内部审批')
  await setParamViaUi(page, LIUXUN_KEY, 'true', '柳讯审批')
  await page.getByPlaceholder('参数键名').fill(LIUXUN_KEY)
  await page.getByRole('button', { name: '查询' }).click()
  await waitSettled(page)
  await shot(page, testInfo, 2, '双开保存后的系统参数')
  await expect(table).toHaveScreenshot('approval-mode-both-on.png', {
    mask: [row.locator('td').nth(5), row.locator('td').nth(6)]
  })

  await setModeApi(true, false)
})

test('[AMR-05] 审批开关参数值为 true/false 下拉，视觉快照稳定', async ({ page }) => {
  await seedSession(page.context(), admin)
  await page.goto('/system/params')
  await waitSettled(page)
  await page.getByPlaceholder('参数键名').fill(INTERNAL_KEY)
  await page.getByRole('button', { name: '查询' }).click()
  await waitSettled(page)
  const row = page.locator('.el-table__row').filter({ hasText: INTERNAL_KEY }).first()
  await expect(row).toBeVisible()
  await row.getByRole('button', { name: '编辑' }).click()
  const dialog = page.locator('.el-dialog:visible').last()
  const valueField = dialog.locator('.el-form-item').filter({ hasText: '参数值' })
  await expect(valueField.locator('.el-select')).toBeVisible()
  await expect(valueField).toHaveScreenshot('approval-switch-value-select.png')
  await dialog.getByRole('button', { name: '取消' }).click()
})

test('[AMR-02] NONE 模式提交即完结并落账', async ({ page }, testInfo) => {
  await setModeApi(false, false)
  const fixture = await createFixture('none')
  const row = await submitFromUi(page, fixture.code, testInfo)
  await expect(page.locator('.el-message--success').last()).toContainText('无需审批')
  await expect(row).toContainText('已完结')
  await shot(page, testInfo, 2, 'NONE 提交后完结行')

  const saved = await docSnapshot(fixture.id)
  expect(saved.status).toBe('DONE')
  expect(saved.approvalSource).toBe('NONE')
  const asset = await withApi(admin, async api =>
    (await api.get(`/api/fixed-assets/${fixture.asset.id}`)).json().then(r => r.data)
  )
  expect(asset.status).toBe('IDLE')
})

test('[AMR-03] LIUXUN 模式固化来源并拒绝本地审批', async ({ page }, testInfo) => {
  await setModeApi(false, true)
  const fixture = await createFixture('liuxun')
  const row = await submitFromUi(page, fixture.code, testInfo)
  await expect(page.locator('.el-message--success').last()).toContainText('柳讯')
  await expect(row).toContainText('进行中')
  await shot(page, testInfo, 2, '柳讯提交后占用行')

  const saved = await docSnapshot(fixture.id)
  expect(saved.status).toBe('PROCESSING')
  expect(saved.approvalSource).toBe('LIUXUN')
  expect(saved.holdReason).toBe('DRAFT_READY')
  expect(saved.externalDraftId).toBeTruthy()
  expect(saved.externalFlowNo).toBeTruthy()
  expect(saved.externalDraftUrl).toMatch(/^mock:\/\//)
  expect(saved.externalStatus).toBe('DRAFT_CREATED')

  const denied = await withApi(admin, async api => {
    const res = await api.post('/api/approvals/action', {
      data: { docKey: 'inbound', docId: fixture.id, bizType: 'INBOUND', action: 'approve' }
    })
    return { status: res.status(), message: String((await res.json()).message || '') }
  })
  expect(denied.status).toBe(403)
  expect(denied.message).toContain('由柳讯审批')
})

test('[AMR-04] 双开模式柳讯优先', async ({ page }, testInfo) => {
  await setModeApi(true, true)
  const fixture = await createFixture('both')
  const row = await submitFromUi(page, fixture.code, testInfo)
  await expect(page.locator('.el-message--success').last()).toContainText('柳讯')
  await expect(row).toContainText('进行中')
  await shot(page, testInfo, 2, '双开按柳讯提交')

  const saved = await docSnapshot(fixture.id)
  expect(saved.approvalSource).toBe('LIUXUN')
})

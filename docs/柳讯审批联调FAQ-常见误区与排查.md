# 柳讯审批联调 FAQ（常见误区与排查）

> 整理日期：2026-12-17。来源：入库、派发、退库、维修四种单据真实联调中反复出现的"看着像 bug、其实是设计"的点，以及踩过的坑。
> 定位：本文只讲**易错点与排查口径**；配置值为准见各单据「配置说明（发柳讯）」，完整口径见《联调准备梳理报告》，事件码表见 `LiuxunCallbackEvent.java`。

---

## 一、状态流转类（最容易误判为 bug）

### Q1：单据办结了，资产没"建卡"，是不是漏了？
**不是。** 除入库外，所有单据的审批都是**结算已有资产，不建新卡**——资产卡在入库时已建，派发/退库/维修只是改变既有资产的状态或归属。日志 `出站草稿结算命中，不建卡` 是正常口径。
- 入库是唯一会建卡的例外，且仅限"柳讯侧主动发起→入站直落"路径；我方发起的入库草稿同样是结算已有资产。
- 相关核心不变量见 `.codebuddy/rules/core-invariants.md`。

### Q2：维修单办结后资产显示"使用中"而不是"维修中"，对吗？
**对，这正是正确的。** 维修的状态时间线：

| 时点 | 资产状态 | 触发 |
|---|---|---|
| 提交送修 | → `REPAIRING`（维修中） | 提交即转（`ApprovalService:394`），非等领导批 |
| 审批进行中（含某领导已批、流程未完结） | 保持 `REPAIRING` | 中间节点我方不结算 |
| 最终办结 | → `IN_USE`（使用中） | 柳讯 `FLOW_COMPLETED` 回调（`LiuxunCallbackSettlementService:494`） |

- "领导批完但还没办结"仍是维修中——**办结以柳讯最终回调为准，不是任一节点通过**。
- 中途撤回/驳回/作废会转回 `IN_USE`，避免资产锁死在 `REPAIRING`（`ApprovalService:395-398`）。

### Q3：退库办结后资产没退回"空闲"，界面还显示"使用中"？
**先查数据库，大概率是页面没刷新。** 退库结算是清空使用人转 `IDLE`。联调中多次出现"库里已 IDLE、界面仍显示使用中"，根因是台账页只在进入时加载一次，异步回调改库后停留页面看不到。
- 现已在固定资产台账、低值资产台账、单据列表、工作台四个展示页加了刷新按钮 + 30 秒轮询；**刷新页面或等一个轮询周期**即为最新。
- 排查顺序：先 `SELECT status,user_id FROM fixed_assets WHERE code=...`，再查回调日志，最后才怀疑前端。

### Q4：取消办结 / 作废会让资产"再次结算"吗？
**不会，是回滚。** 只有 `FLOW_COMPLETED`（status=5）结算台账、推进 DONE；取消办结/作废/终止只推进状态与轨迹，**按办结时快照精确回滚资产**（状态、使用人、部门），不重新结算。快照存不下来时走"无快照仅留痕"分支，资产状态回不去——这正是此前修复的 `LocalDateTime` 序列化 bug 的危害。

---

## 二、回调类

### Q5：办结回调到了，但单据没落账、资产没动？
**第一嫌疑：回调缺 `Authorization` 签名头。** 派发首次联调即因此被 401 拒绝（`验签失败: 缺少 Authorization 或前缀不是 token`、`auth=null`）。回调端点强制验签，柳讯推送模板必须带：
```
Authorization: token {毫秒时间戳};assetsv;{signature}
signature = Base64URLSafe_NoPadding(HMAC-SHA1(secret, timestamp + "assetsv" + "/api/liuxun/flow-callback" + "POST"))
```
- 签名用 `deploy/.secrets/liuxun-approval-push-secret`（不是 clientSecret），时间戳 ±5 分钟，查询参数不参与签名。
- 排查：日志里该流程号若有 `收到推送 ... auth=null` 或 `验签失败`，即柳讯漏配签名头，让其补上重推即可（幂等键 `instanceCode`，本地未结算时会正常落账）。

### Q6：`instanceCode`、`draftId`、`localDocCode`、`assetCode` 分别是什么？别混。
| 字段 | 含义 | 来源/用途 |
|---|---|---|
| `instanceCode` | 柳讯**审批单号**（流程实例编号） | `draft/save` 返回，写本地 `externalFlowNo`，**主关联键 + 幂等键** |
| `draftId` | 草稿主键 | 用于更新草稿，不是关联键；草稿链接里 `draftId=xxx` |
| `localDocCode` | 本地单据编号（如 `FP...`/`WX...`/`TK...`） | 回调由柳讯带上、我方读，二级关联兜底 |
| `assetCode` | 资产编码 | `items[].assetCode` 回传，用于结算定位已有资产 |

- 回调三级关联：`instanceCode`→`externalFlowNo`（主）→ `localDocCode`→单据 `code` → `items[].assetCode`→资产编码。
- `flowSerialNumber` 是 V1（柳讯主动发起）编号，与 V2 `instanceCode` 是两个版本的编号，回调兼容但**优先 `instanceCode`**，不得混用为新接入方式。

### Q7：回调里 `localDocCode` 传的是单号名称（如"柳讯派发001"），不是 `FP...`，会关联失败吗？
**不会。** 主关联键是 `instanceCode`，只要它正确就能命中；`localDocCode`/`assetCode` 是兜底。但按对接规范 `localDocCode` 应是本地单号，建议让柳讯配成 `FP...`/`WX...` 等，以免 `instanceCode` 缺失时兜底失败。

### Q8：进度事件（节点进入/退出）推过来了会误结算吗？
**不会。** 回调按 `eventType` 主判、`status` 辅判：只有 `FLOW_COMPLETED` 结算；progress / unknown 忽略。但**建议柳讯进度类事件不要推到我方回调端点**，避免无谓请求和日志噪音。

---

## 三、审批单链接类

### Q9：点"查看柳讯审批单"报"缺少授权配置 authCode"？
**根因：柳讯回调推来的 `redirect` 是裸 `flowdetailfull` 地址、不带 `authCode`。** 草稿链接（`createflow?...&authCode=...`）带、能打开；办结/取消办结/作废后存的裸地址打不开。
- 已修复：`liuxunApprovalUrl()` 打开时若审批 URL 无 `authCode`，从同一单据 `externalDraftUrl` 提取补上（复用柳讯自生成值，已有不覆盖）。对全部历史单据/状态生效，无需柳讯重推回调。
- 若补上后柳讯仍报错（换成别的提示），说明审批详情页还需其它参数，需柳讯按实际回告。

---

## 四、联调准备类（接入新单据的易漏点）

### Q10：新单据 formJson 到位后，是不是登记起草映射就能联调了？
**不够，必须同步放行三处白名单。** 退库单首测踩过：单据建成"待提交"后点提交，报"该单据类型尚未接入柳讯审批，请暂用内部审批"。根因是柳讯审批白名单只放行了入库/派发。接入新单据要改全：

1. 起草映射：`LiuxunDraftSubmissionService` 注册 `FormMapping.xxxDoc()` + 明细行方法 + `buildPayload` 分流 + P22/P23 单测；
2. **后端白名单**：`ApprovalService.supportsLiuxun()` 加 collection 常量；
3. **前端 mock 分流白名单**：`approval.js` 加 docKey；
4. **前端确认即提交白名单**：`FixedAssetDocList.vue` 加 docKey。

漏任一处都会卡在提交。完整步骤见《柳讯审批功能全面复测方案》第六节 SOP。

### Q11：各单据的 formJson 都一样吗？明细列能照抄吗？
**不能照抄，逐张核对。** 柳讯会复用模板但明细列可能不同：
- 派发 / 退库：明细 **6 列**（单号、资产编码、资产名称、领用人手机号、使用部门、备注）；
- 维修：明细 **4 列**（单号、资产编码、资产名称、备注），**没有手机号/使用部门列**。

按 formJson 实际列写明细行方法，不要复用会多写字段的方法（通用引擎会静默丢弃未声明字段，造成"草稿建成但字段落不上"的假象）。字段以各单据《配置说明》的 formJson 落点章节为准。

### Q12：实际领用人手机号在草稿里是空的，谁的问题？
**先看我方有没有传。** 明细列 `dataFieldName=receiverId` 的值来自建单时的 `doc.receiverId`；前端 `extraFields()` / 默认填充若没带该字段，柳讯收到的就是空串、如实回显（`items[].receiverId=""`）。退库/维修当前未传 `receiverId`，故该列为空；派发因有"默认填当前用户"优化所以有值。注意：**结算不依赖该字段**（派发落使用人取本地单据 `doc.receiverId`，退库清空使用人，维修只改状态），空值不影响落账，只影响表单展示与审计追溯。

### Q16：柳讯换了新的 flowId / flowVersionId，还要改代码重建吗？
**不用，admin 在系统参数页改即可、即时生效。** 创建草稿时实时读 `system-params`，按 `sys.liuxun.flow.{DOCTYPE}` / `sys.liuxun.version.{DOCTYPE}` 覆盖默认值（doctype 如 INBOUND/DISPATCH/RETURN/REPAIR/LV_RETURN）。留空/非法回退默认（254/260/261/262/263）；version 留空=不传、填数字=指定。注意：**只有 flowId/version 可配**——formJson 的字段/控件映射仍硬编码在 `FormMapping`，新增单据类型仍要走 SOP 登记映射+白名单+单测。

### Q17：低值退库联调，为什么草稿物品编码取不到、或提交被"超出可退范围"拦下？
**低值退库和固定资产单据是两套体系，别套用固资口径。**
- **物品来源**：低值退库 doc 没有 `assetId`，物品来自 `low-value-items`（doc 字段 `itemId`），起草时按 `itemId` 查 `low-value-items.code` 填 formJson 的"低值物品编码"列；物品名称/数量取 doc 快照（`itemName`/`quantity`）。formJson 明细 7 列（比派发多"资产数量" `lxdYcxEOCg`）。
- **库存结算**：审批中不动库存，办结回调靠 `updateQuietly` 在 status→DONE 时自动 `stock += quantity`，作废反向扣回。
- **可退量校验**：退库数量不得超过"已领未退"（`ReturnLimitHook`：DONE 领用−DONE 退库−审批中退库）。**测试/联调前必须先有一张已办结（DONE）的领用单产生可退量**，否则直接报"退库数量超出可退范围，当前可退 0"——这是数据前置，不是 bug。

---

## 五、前端展示类

### Q13：每次改完前端都要手动刷新才看到新功能？会一直弹"系统已更新"吗？
- **首次**：构建号变化会提示一次"系统已更新，请刷新"，刷新后消失，这是正常的版本提示机制。
- **一直弹不消失**：曾因 `vite build` 被中断导致 `index.html` 的 `app-build` 与 `version.txt` 版本不一致（页面 build 号永远对不上服务端 version）；重新完整构建、两文件写回同一版本即恢复。
- **数据旧状态**：属于 Q3 的刷新问题，四个展示页已有轮询+刷新按钮。

### Q14：柳讯来源单据为什么不能再本地审批（提交/通过/作废）？
**设计如此。** 柳讯来源单据（`approvalSource=LIUXUN`）的审批执行权在柳讯，本地只保留只读查看与审批单链接，本地审批动作一律被拒（前端隐藏按钮、后端 `act()` 拒绝）。作废请到柳讯侧操作，由回调 `FLOW_VOIDED` 同步我方状态与回滚。内部审批单据仍走本地审批链。

### Q15：环境标识 / mock 数据在生产怎么显示？
mock 模式显示"演示数据"；生产界面隐藏"后端接口"等调试标识（项目核心不变量）。生产构建走 `LIUXUN_MOCK=false`，不要看到调试标识就以为是 mock。

---

## 六、排查速查（按顺序）

遇到"状态不对/没落账"，按此顺序排查，避免瞎猜：

1. **数据库真值**：`SELECT status,approval_source,external_flow_no,external_status,hold_reason,finish_time FROM <单据表> WHERE code=...`；资产 `SELECT status,user_id,dept_id FROM fixed_assets WHERE code=...`。
2. **回调日志**：`grep <instanceCode> fams-backend/logs/fams.log`——看 `收到推送 ... auth=`（验签）、`结算完成`/`事件处理完成`（落账）、有无 `验签失败`/`未命中`。
3. **审批模式**：`system_params` 里 `sys.approval.liuxun.enabled`（模式开关只影响新提交，存量按 `approvalSource` 走完）。
4. **前端刷新**：先刷新页面/等轮询，再判断是不是显示问题。
5. **仍不对**：带截图（柳讯侧 + 我方列表）和回调报文原文，按 `instanceCode` 定位。

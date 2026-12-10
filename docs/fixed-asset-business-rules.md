# 固定资产业务规范（目标口径）与现状对照

> 状态：**业务规范（2026-11-09 用户已裁决全部核心口径：第 1~6 项 + 归还载体 + 期初切换日取法；2026-12-10 用户裁决变更 6a：新增资产必须经 WF1 审批后才入库）**。本文定义「业务应该怎样」，不是当前系统已实现的行为。
> 依据：2026-11-09 用户口径（资产变更 = 调拨 + 维修 + 信息更正；资产处置 = 报废 / 变卖 / 捐赠 / 转让，转让只含集团内独立核算主体；变卖 / 捐赠 / 转让强制财务 + 审计参与；维修引入 `REPAIRING` 与修毕验收；借出归还升级为仓管验收的审批型动作；归还单即退库单并关联借出单；期初切换日由管理员指定）+ **2026-12-10 口径变更 6a：新增资产由「登记即空闲」改为「建账待入库 + WF1 验收入库」，资产编号改由服务端统一生成** + 生产库 `system_workflow_flows` / `system_dict_items` + 代码核对。
> 已裁决项见 §7.1；第 6 项的概念边界与期初过渡见 §7.2；仍待确认的衍生口径见 §7.3。
> 现状权威说明另见 `README.md` §盘点闭环、`docs/dept-approval.md`、`docs/qa/escaped-defects.md`。
> **本文只落盘口径，不含代码改动；第 6 节是改造清单，按已裁决口径排期。**

---

## 1. 总则：符合常理的六条底线

1. **单据驱动、账实一致**：资产**业务状态的流转**（派发 / 借出 / 归还 / 维修 / 处置 / 核销 / 入库）只允许由已完结（`DONE`）的业务单据或审批动作改变，不允许在台账上手工直改状态来"造闭环"。唯一的主数据例外是**期初导入**＝上线切换日前的历史数据整体例外，标注来源留痕、不倒补单据（见 §7.2）。**新增资产（2026-12-10 口径变更 6a）**：界面新增先建账为 `PENDING_INBOUND`，自动生成入库单并提交 WF1，仓管验收 + 资产管理员复核均通过后由服务端结算为 `IDLE`、写入库日期；不再直接落 `IDLE`。盘盈 / 账外资产同样经 WF1 入库验收。
2. **变更 ≠ 处置**：资产变更是「在册继续使用」，改变的是使用部门/使用人/地点/状态，不改变资产的存在与权属；资产处置是「退出台账」，改变的是资产是否在册。两者不能共用同一分类字典。
3. **串行与互斥**：一次业务动作必须有明确的前置资产状态；资产处于借出/维修/待核销/已核销时，不得再发起与之冲突的动作。审批中的单据锁住该资产，不允许并发改单。
4. **发起、审批、验收分离**：发起人不自批；涉及实物进出的动作必须有第二人验收（仓管/资产管理员）；涉及金额或资产退出的动作必须有财务/审计/分管领导按额度参与。
5. **全程留痕**：每次动作落单据、落审批轨迹、落操作人/时间；归还、验收、核销这类"闭环动作"也必须留痕，不能只改一个布尔字段。
6. **分类口径唯一**：一个业务概念只在一处定义（枚举 + 字典 + 单据字段），前后端由契约导出，不允许多套同义词并存。

---

## 2. 业务分类（用户 2026-11-09 确认）

### 2.1 资产变更（在册、继续使用）

| 子类型 | 定义 | 影响字段 | 状态变化 | 不改变 |
|---|---|---|---|---|
| 调拨 `TRANSFER` | 公司内部跨部门/跨公司/跨地点/换使用人的资产转移 | `deptId`、`userId`、`companyId`、`location` | 可短暂置「调拨中」，完结后回到 `IDLE` 或 `IN_USE` | 资产在册、原值、折旧、权属 |
| 维修 `REPAIR` | 送修、维修中、修毕验收回用；可带维修费用与供应商 | `repairStatus`、维修记录、费用 | `IN_USE/BORROWED → REPAIRING → IN_USE` | 资产在册、使用人、部门 |
| 信息更正 `CORRECTION` | 更正名称、分类、原值、购置信息、存放地点等台账字段 | 对应台账字段 + 更正前后值 | 不变 | 资产在册、状态、使用人 |

- **三类都属于「资产变更」大类**（用户 2026-11-09 确认），共用一张变更单与一条变更流程，靠 `changeType` 区分子类型，而不是多张互不相干的单据。
- 信息更正必须走审批并留「更正前 → 更正后」快照，不允许直接编辑台账字段绕过留痕；是否重算折旧基数见 §7.3。

### 2.2 资产处置（退出台账）

| 子类型 | 定义 | 完结结果 | 关键要素 |
|---|---|---|---|
| 报废 `SCRAP` | 达到使用年限或毁损，无残值/有残值回收 | 台账 `DISPOSED`，保留行留痕 | 报废原因、技术鉴定、残值 |
| 变卖 `SALE` | 有偿出售给外部单位 | 台账 `DISPOSED` | 评估价、成交价、受让方、收款凭证 |
| 捐赠 `DONATE` | 无偿转出给外部单位 | 台账 `DISPOSED` | 受赠方、捐赠协议、审批依据 |
| 转让 `TRANSFER_OUT` | **集团内独立核算主体之间**的权属转移；一旦出公司即出账 | 台账 `DISPOSED` | 受让主体、转让价/无偿、权属凭证、出账依据 |

- 四种方式共用一张处置单与一条处置流程（WF8），靠 `disposeType` 区分；都要经过「待核销 → 已核销」，台账**保留行**用于审计，不物理删除。
- **变卖 / 捐赠 / 转让一律强制财务 R4 + 审计 R6 参与，不设金额门槛**（用户 2026-11-09 确认）；报废沿用现有按金额加环节的规则。
- **转让 vs 调拨的边界**：调拨是公司**内部**使用部门变化，资产仍在账；转让**只含集团内独立核算主体之间**的权属转移，且在「出公司」这一刻出账，以资产 `companyId` 是否变化判定。这是最容易被混淆的一对概念。

### 2.3 现状分类错配（必须改）

| 字典 | 生产库当前取值 | 目标取值 | 差距 |
|---|---|---|---|
| `change_type`（资产变更类型） | `TRANSFER` 调拨、`REPAIR` 维修、`OTHER` 其他 | `TRANSFER` 调拨、`REPAIR` 维修、`CORRECTION` 信息更正 | 需停用 `OTHER`、新增 `CORRECTION` |
| `dispose_type`（处置方式） | `SCRAP` 报废、`SALE` 变卖、`TRANSFER` **调拨**、`OTHER` 其他 | `SCRAP` 报废、`SALE` 变卖、`DONATE` 捐赠、`TRANSFER_OUT` 转让 | **把调拨错放处置；缺捐赠、转让；`TRANSFER_OUT` 仅限集团内独立核算主体** |

枚举源：`fams-frontend/src/constants/enums.js:90-102`（`DISPOSE_TYPE` / `CHANGE_TYPE`），导出契约 `fams-backend/src/main/resources/contract/enums.json:53-63`，生产库字典 `system_dict_items`（`dict_code = dispose_type / change_type`）。按项目约定，**契约由前端 schema 导出，只改后端字典会被下次导出抹掉**，改造时必须同时改 `enums.js` → `export:contract` → 字典迁移脚本。

---

## 3. 全生命周期（目标顺序）

统一约定：所有业务单据 `DRAFT → PROCESSING → DONE`；**只有 `DONE` 才允许回写台账**；审批中该资产被锁定。期初导入属主数据动作，不生成业务单据；**新增资产自 2026-12-10 起不再直接建 `IDLE` 卡，必须经 WF1 验收入库**。

### 阶段 0 · 建账（主数据）

| 入口 | 性质 | 单据 | 台账结果 |
|---|---|---|---|
| 新增资产（2026-12-10 变更） | 建账待入库 | 自动生成 `DRAFT` 入库单并提交 WF1 | 先落 `PENDING_INBOUND`，WF1 验收通过后 `IDLE` |
| 期初导入 | 上线切换日前的历史数据例外 | 无（历史例外） | 允许直接写状态，标 `sourceTag=期初导入` + 批次号并告警 |
| 盘点盘盈 / 账外资产 | **实际资产入库** | 自动生成 `DRAFT` 入库单 | `PENDING_INBOUND` → WF1 验收后 `IDLE` |

**概念边界（用户 2026-11-09 确认，2026-12-10 变更）**：原口径「新增是登记、入库是实际资产入库，不强制串行」已废止。现口径：**新增资产即建账待入库，入库是新增动作的必经后续环节**，两者合并为「新增 → WF1 验收 → 可用」一条链。资产编号由服务端按 `sys.asset.code.prefix` + 年份 + 全表最大序号统一生成，界面不指定。期初导入仍保留历史例外（不倒补单据、标来源留痕）。

期初过渡口径（已裁决，见 §7.2）：以**管理员指定的上线切换日**为界，切换日前导入的资产整体视作期初数据，直接承认其状态合法、**不倒补入库单**，仅以 `sourceTag=期初导入` + 导入批次号留痕并在报表/审计中单列；切换日后关闭该口子，此后新增一律走「新增资产 → WF1 验收入库」。期初资产后续可正常派发 / 借出 / 变更 / 处置，不需要补建历史验收单；已核销的期初资产直接留在 `DISPOSED`，不进入盘点可用数。

### 阶段 1 · 入库验收（WF1，实际资产入库）

- 定位：**新增资产、盘盈 / 账外资产的实物入库统一走 WF1**；新增资产由界面新增动作自动建 `DRAFT` 入库单并提交，盘盈 / 账外由盘点流程派生。
- 发起：资产管理员 R2；前置：资产为 `PENDING_INBOUND`。
- 审批：仓管验收 R8 → 资产管理员复核 R2（归口职能，按角色池判定，不套用部门纵向审批，见 `docs/dept-approval.md`）。
- 完结：`IDLE`（空闲）+ 写入库日期；验收不通过退回 `DRAFT`。
- 关键：入库单必须关联到具体资产（`assetId` 必填），否则无法形成实物闭环；资产下拉应只列 `PENDING_INBOUND`，避免对已 `IDLE` 资产发起无效入库单。
- 配置前提：WF1 的 R8 仓管、R2 资产管理员角色须有在用成员，否则提交时按缺配置返回 400 并点名环节。

### 阶段 2 · 领用与借出

| 动作 | 发起 | 前置状态 | 审批链 | 完结后台账 | 后续 |
|---|---|---|---|---|---|
| 派发 WF2 | R2 | `IDLE` | 使用部门主管 → 资产管理员登记 | `IN_USE` + `userId`=**实际领用人**、`deptId`=领用部门 | 可借出/变更/退库 |
| 借出 WF4 | R3 | `IN_USE` | 部门主管 → 资产管理员审核 | `BORROWED`（保留 `userId/deptId`） | 归还退库 / 逾期预警 |
| 退库 WF3（普通退库 / **借出归还**） | R3 / 借用人 | `IN_USE` 或 `BORROWED` | 部门主管确认 → **仓管验收 R8** | `IDLE` + `userId=null`；归还型同时回写借出单 `returned` 等字段 | 可重新派发 WF2 |

- **借出归还不再独立成单**：归还就是**关联原借出单的退库单**（WF3），不新建归还单、不新建流程。复用 WF3 已有「部门主管确认 → 仓管验收入库」审批链，天然满足「归还升级为仓管验收的审批型动作」。
- 退库单新增可空字段 `borrowDocId`：**非空即归还型**，须指向 `DONE` 且未归还的借出单；用于前置校验、防重复归还、以及资产详情里「借出 → 归还退库」的闭环轨迹。普通退库该字段为空。暂不新增 `sourceType` 枚举，按 `borrowDocId` 是否为空即可区分与筛选。
- **口径后果**：归还后资产**回仓库**（`IDLE`、清空 `userId`），不再回原使用人 `IN_USE`；如需继续使用须重新派发 WF2。这与当前 `registerBorrowReturn`（`BORROWED → IN_USE`）不同，是本次裁决带来的实质变化。
- 借出应有预计归还日与逾期状态；当前没有到期日字段（见第 5 节）。

### 阶段 3 · 在用期间

| 动作 | 发起 | 前置 | 审批链 | 完结后台账 |
|---|---|---|---|---|
| 变更-调拨 WF5 | R2 | `IDLE` / `IN_USE` | 调出部门主管 → 资产管理员 →〔大额〕分管副总 | 更新 `deptId/userId/location`，状态回到可用 |
| 变更-维修 WF6 | R3 | `IN_USE` / `BORROWED` | 部门主管 → 资产管理员 →〔大额〕分管副总 | `REPAIRING` → 修毕验收 → `IN_USE` |
| 盘点 WF9 | R2 | 计划 + 盘点单明细全登记 | 盘点结果确认 R2 →〔有差异〕差异复核 R2 → 审计抽查 R6 | 盘盈建账/入库、盘亏待核销+处置、异常转维修/变更 |

盘点闭环细则沿用 `README.md:195-215`：差异由服务端判定，派生单据独立事务，计划与盘点单靠 remark 关联。

### 阶段 4 · 退出（处置 WF8）

- 发起：资产管理员 R2；前置：资产 `PENDING_WRITE_OFF`（待核销）或经审批允许直接申请。
- 审批：部门主管 →〔>5万〕财务 R4 →〔>20万〕分管副总 `ALL` + 审计 R6 备案；**变卖 / 捐赠 / 转让三类一律强制财务 R4 + 审计 R6 参与，不按金额豁免**（已确认）；报废沿用金额门槛。
- 判定「出公司」：以资产 `companyId` 是否变化为准；集团内独立核算主体之间的转移走转让（出账），公司内部门之间走调拨（在册）。
- 完结：`DISPOSED`（已核销），台账保留留痕；同时停折旧、写处置方式与凭证号。
- 禁止：已核销资产再被派发/借出/变更/盘点计入可用数量。

### 阶段 5 · 横切

折旧（按月计提、处置当月停提）、报表（分类/位置/部门/使用人统计 + 下钻明细）、资产详情「操作记录」只展示真实单据、审计日志。

---

## 4. 状态机（目标）

### 4.1 资产状态

| 状态 | 含义 | 可由谁写入 |
|---|---|---|
| `PENDING_INBOUND` 待入库 | 已建账、待实物验收入库 | 新增资产建账 / 盘盈建账 / 账外资产登记 |
| `IDLE` 空闲 | 在库可用 | WF1 入库 / WF3 退库（含借出归还） |
| `IN_USE` 使用中 | 已派发到使用人 | WF2 派发 / 维修完成 |
| `BORROWED` 借出中 | 临时借出 | WF4 借出 |
| `REPAIRING` 维修中 | 送修未回 | 变更-维修 |
| `PENDING_WRITE_OFF` 待核销 | 已批准待处置 | 盘点盘亏 / 处置申请 |
| `DISPOSED` 已核销 | 退出台账，留痕 | WF8 处置 |

「调拨中」建议作为单据级状态而非资产状态，避免与 `REPAIRING` 等并列膨胀。

### 4.2 状态转换（只允许下列路径）

```
新增资产(建账) → PENDING_INBOUND --WF1(入库验收)--> IDLE
盘盈/账外 → PENDING_INBOUND --WF1(实物入库)--> IDLE
IDLE --WF2--> IN_USE --WF3(普通退库)--> IDLE
IN_USE --WF4--> BORROWED --WF3(归还退库,仓管验收)--> IDLE
IN_USE / BORROWED --维修--> REPAIRING --验收--> IN_USE
任意可用态 --调拨--> 更新归属字段，状态不变
任意可用态 --盘点盘亏--> PENDING_WRITE_OFF --WF8--> DISPOSED
```

### 4.3 互斥规则（目标）

1. `BORROWED` 不得再借出、派发；其退库只能走关联该借出单的归还型退库单；`REPAIRING` 不得派发/借出。
2. `PENDING_WRITE_OFF` / `DISPOSED` 不得发起任何在册业务。
3. 同一资产同一时刻只允许一张 `PROCESSING` 单据（借出/维修/调拨/处置互斥）。
4. 审批中（`PROCESSING`）资产锁定，改单/删单被 409 拒绝。
5. 归还型退库单必须关联 `DONE` 且未归还的借出单，一张借出单只允许一张有效归还退库单；`returned` 由退库单 `DONE` 时回写，不允许手工改。

### 4.4 单据状态

`DRAFT → PROCESSING → DONE`；`REJECTED` 可修改后重提交；`REVOKED` 为终态禁止改删。注意 `APPROVE_RESULT`（SUBMIT/AGREE/REJECT/WITHDRAW/VOID/TERMINATE/REVOKE/ADD_SIGN/TRANSFER/CC）是**轨迹结果码**，不是单据状态，不可混用。

---

## 5. 现状差距清单（2026-11-09 核对）

| # | 目标 | 现状 | 依据 |
|---|---|---|---|
| 1 | ~~新增登记与实物入库分设，不强制串行~~（**2026-12-10 已变更：强制走 WF1，见 §7.1 第 6a 项**） | 历史现状（2026-11-09）：手工新增直接写台账、默认 `IDLE`，不生成入库单；WF1 是独立手工单据。**现已改造**：新增先建 `PENDING_INBOUND` 卡 + 入库单 + 提交 WF1，服务端生成资产编号 | `FixedAssetManagement.vue:2870+`；`store/fixedAsset.js:30+`；`GenericService.java:create` |
| 2 | WF1 只处理 `PENDING_INBOUND` 资产 | **已符合**：仅当资产为 `PENDING_INBOUND` 才回写 `IDLE`；但资产下拉未过滤，允许对普通 `IDLE` 资产发起无效入库单，需补前端过滤 | `ApprovalService.java:514-522`；`FixedAssetDocList.vue:203` |
| 3 | 处置四类方式（报废/变卖/捐赠/转让，转让只含集团内独立核算主体），后三类强制财务+审计 | `dispose_type` 为 报废/变卖/**调拨**/其他；WF8 仅在 >5万 / >20万 时才加财务 / 审计 | `enums.js:90-95`；生产库 `system_dict_items` |
| 4 | 变更是「调拨 + 维修 + 信息更正」三类大类 | `change`/`transfer`/`repair` 是三张表三条流程，都挂在「资产处置」页签的子签里；无信息更正类型 | `ApprovalSupport.java:36-48`；`FixedAssetManagement.vue:115-131` |
| 5 | 变更完结更新归属 / 状态（调拨改归属、维修 `REPAIRING`→验收→`IN_USE`、信息更正留快照） | WF5/WF6/WF7 DONE **完全不改台账**（`default: break`） | `ApprovalService.java:529-530` |
| 6 | 状态前置校验与互斥 | 全链路无校验：资产下拉全量、`assetId` 可空、`syncAssetLedger` 无条件写入 | `FixedAssetDocList.vue:203`；`ApprovalService.java:502-513` |
| 7 | 派发的 `userId` = 实际领用人 | 取**单据创建人**；`deptId` 任何流程都不更新 | `ApprovalService.java:503-506` |
| 8 | 借出有到期日与逾期 | 借出单无到期日字段，逾期预警无数据源 | `WORKBENCH_PLAN.md:33,167` |
| 9 | 借出归还 = 关联借出单的退库单（WF3，仓管验收）+ 轨迹留痕，归还后资产回仓库 `IDLE` | `action=return` 免审批、不写轨迹，仅写 `returned` 等 4 字段，资产回 `IN_USE` 保留使用人 | `ApprovalService.java:110-113,329-372` |
| 10 | 退库单可关联借出单（`borrowDocId`） | `back` 走 8 类单据共用动态契约模板，只有 `code/name/assetId/...`，无关联字段 | `schema.js:888-921` |
| 11 | 处置完结即核销 | 仅 `PENDING_WRITE_OFF → DISPOSED`，普通处置单不改状态 | `ApprovalService.java:523-528` |
| 12 | 单据状态与轨迹码分离 | 分离正确，但行内「撤销」=`revoke`(REVOKED)、弹窗「撤回」=`withdraw`(DRAFT)，易混 | `FixedAssetDocList.vue:69`；`DocApprovalDialog.vue:81` |
| 13 | 金额条件严格生效 | `AMOUNT_GT` 在 `ctx.amount` 为 null 时 fail-open；`SEQUENCE` 实际等价 `ANY` | `ApprovalSupport.java:124-173` |
| 14 | 期初导入保留历史例外，加切换日硬边界与批次号 | 可直写 `BORROWED/REPAIRING/DISPOSING`，告警但放行，仅标 `sourceTag=期初导入`（缺切换日边界与批次号） | `FixedAssetImportService.java:285-302`；`10-asset-source-tag.sql` |
| 15 | 流程基线一致 | 四处 seeds 不同步：`deploy/sql/mysql/baseline-data.sql` 无流程 INSERT，`db-baseline/e2e-baseline.sql` 缺 `approverType` | `04-maintenance/03-flow-approver-type.sql` |
| 16 | 数据范围统一 | 盘点计划/盘点单、报表、设置、折旧集合不在 `DATA_SCOPED_PREFIXES`，DEPT/DEPT_ONLY 不过滤 | `GenericService.java:526-532` |
| 17 | 假状态不产生 | `DISPATCHING/REPAIRING/DISPOSING` 只来自导入/mock，无流程写入 | `enums.js:13-24`；`mock/seed/asset.js` |

---

## 6. 落地改造清单（按已裁决口径同步）

> 口径前提：**WF1 保持独立手工单据，不改为新增登记的强制环节**；**归还复用 WF3 退库单，不新建归还单与流程**；期初导入按 §7.2 保留历史例外并由管理员指定切换日。§5 第 1、2 项已判定为「已符合」，不在改造范围内。

1. **枚举/字典/状态**（`enums.js` → `export:contract` → 字典迁移，三处同源）：
   - `CHANGE_TYPE` = `TRANSFER` 调拨 / `REPAIR` 维修 / `CORRECTION` 信息更正，停用 `OTHER`；
   - `DISPOSE_TYPE` = `SCRAP` 报废 / `SALE` 变卖 / `DONATE` 捐赠 / `TRANSFER_OUT` 转让，停用把调拨当处置的 `TRANSFER`；
   - `ASSET_STATUS` 增加 `REPAIRING`（维修中），清理只由导入/mock 产生的 `DISPATCHING` / `DISPOSING` 假状态；
   - 迁移脚本需幂等，同步 `db/seed.sql`、`02-seed/00-baseline.sql`、`deploy/sql/mysql/baseline-data.sql`、`db-baseline/e2e-baseline.sql`。
2. **契约/单据字段**：
   - **把 `back` 从共用动态契约模板拆为独立静态契约**（`schema.js:888-921` 的模板被 8 类单据共用，直接加字段会连带 8 张表），新增可空 `borrowDocId`（关联 `fixed-asset-doc-lists-borrow`）；非空即归还型，暂不新增枚举；
   - 变更单以 `changeType` 三类驱动表单：调拨要新部门/使用人/地点，维修要供应商/费用/预计完成日 + 修毕验收人，信息更正要「更正前 → 更正后」快照；盘点异常去向落到对应变更子类型；
   - 处置单 `disposeType` 四类必填，补受让方、凭证号、金额、出账依据；`SALE/DONATE/TRANSFER_OUT` 强制带财务 R4 + 审计 R6 环节，不允许金额豁免；
   - 借出单补预计归还日；`export:contract` 重新导出 + 幂等建表迁移（`borrowDocId` 列 + 索引）。
3. **流程配置**：
   - WF5/WF6/WF7 收敛为一条变更主流程，按 `changeType` 走不同环节；WF6 增加「修毕验收」环节，`REPAIRING → IN_USE` 由验收动作写入；
   - WF8 四类方式统一入口，财务/审计改为按方式强制（不只按金额）；
   - **归还复用 WF3，不新建「借出归还验收」流程**；WF3 资产下拉放行 `BORROWED` 状态，归还型强制带 `borrowDocId`；
   - **WF1 不改为强制环节**，保持仅处理 `PENDING_INBOUND` 资产，补「入库单资产下拉只列待入库资产」的约束；同步四处 seeds + 迁移脚本。
4. **后端**（`ApprovalService` / `ApprovalSupport` / `FixedAssetImportService`）：
   - **删除 `action=return` 短路与 `registerBorrowReturn`**（`ApprovalService.java:110-113,329-372`），归还统一走 WF3 审批；
   - `RETURN` 分支 DONE 时按 `borrowDocId` 回写借出单 `returned/returnDate/returnBy`，并校验前置（借出单 `DONE`、未归还、`assetId` 一致）与防重复；台账 `IDLE + userId=null` 沿用现有回写，无需改；
   - 新增资产状态前置校验与互斥锁，`assetId` 必填、资产下拉按状态过滤；
   - `syncAssetLedger` 补 `TRANSFER`（更新归属）、`REPAIR`（`REPAIRING`）、`CORRECTION`（快照留痕）与修毕验收回用；当前 WF5/WF6/WF7 `default: break` 完全不改台账必须消除；
   - 派发 `userId` 取实际领用人并写 `deptId`；
   - `AMOUNT_GT` 改 fail-closed，`SEQUENCE` 语义修正；
   - 期初导入：按 §7.2 读取管理员指定的切换日、加硬边界与导入批次号，`sourceTag=期初导入` 不得被日常新增复用，切换日后禁止再走期初口子。
5. **前端**：
   - 「资产变更」页签收纳调拨 / 维修 / 信息更正三个子签（从「资产处置」迁出）；处置页按四类方式渲染表单；
   - 借出列表「归还登记」按钮改为「发起归还退库」，自动带出原借出单并生成 `DRAFT` 退库单；`canReturnRow` 改为校验「存在 `DONE` 且未归还的借出单」；退库表单按 `borrowDocId` 是否为空渲染归还信息；
   - 借出增加预计归还日与逾期标识；资产详情「操作记录」把归还退库单挂到对应借出记录下形成闭环；
   - 资产下拉按状态过滤；台账状态不可手工直改；报表/盘点按 §7.3 口径处理已核销资产；
   - ~~区分「新增资产登记」与「入库验收」两个入口的文案说明，避免用户以为新增后必须再入库~~（**2026-12-10 已变更**：新增即建账待入库并自动生成入库单提交 WF1，文案已改为说明「审批通过后可用」）。
6. **回归用例**：`15-doc-state-machine`、`17-dept-approval-chain`(P9-05)、`19-real-org-flow`(FZ-02)、`P5InventoryDepreciationTest.borrowReturnRestoresAssetStatus` 需整体改写——**归还断言由 `BORROWED → IN_USE` 改为 `BORROWED → IDLE` 且 `userId` 清空**；补状态互斥、四类处置、三类变更回写、`REPAIRING`/修毕验收、归还型退库单（含重复归还 409）、财务+审计强制参与、期初切换日边界用例。**2026-12-10 变更**：新增资产改为 `PENDING_INBOUND → WF1 → IDLE`，已补 `P22AssetCodeTest` 覆盖服务端编号生成；用户裁决由助手实际执行 8 部门全量真实组织回归（`npm run e2e:real-org`）与受影响 E2E，结论见 `docs/e2e/real-org-verification.md` §9。
7. **文档**：`README.md` §盘点闭环/§数据闭环/§数据可见范围、`docs/dept-approval.md`、`docs/qa/escaped-defects.md`、`docs/e2e/*` 同步口径。

> 提醒：以上任一项都是口径变更，不是「补一个漏掉的判断」；尤其第 4 项会改变现有已通过用例的预期结果。

---

## 7. 口径裁决记录

### 7.1 已裁决（2026-11-09）

其中 7、8 为同日追加裁决（原列 §7.3 的两项待确认）。

| # | 事项 | 用户裁决 |
|---|---|---|
| 1 | 资产变更子类型 | 调拨、维修两类之外，**增加「信息更正」第三类**；三类共用一张变更单 / 一条流程 |
| 2 | 转让边界 | **只含集团内独立核算主体之间**的权属转移，出公司即出账；公司内部门间变化走调拨、资产仍在账；以 `companyId` 是否变化判定 |
| 3 | 财务/审计参与 | **变卖 / 捐赠 / 转让一律强制财务 R4 + 审计 R6 参与，不设金额门槛**；报废沿用现有按金额加环节的规则 |
| 4 | 维修 | 引入 `REPAIRING` 状态与「修毕验收」环节 |
| 5 | 借出归还 | 由免审批登记**升级为审批型动作（仓管验收 R8）**，须留单据与审批轨迹 |
| 6a | 新增资产是否强制走 WF1 | **2026-12-10 变更：强制走 WF1**。新增资产先建账为 `PENDING_INBOUND`，自动生成入库单并提交 WF1；仓管 R8 + 资产管理员 R2 审批通过后服务端结算为 `IDLE`。原「登记不强制 WF1」口径已废止；资产编号由服务端统一生成。期初导入仍保留历史例外（见 6b） |
| 6b | 期初导入历史数据过渡 | **保留历史例外**：不倒补单据，标 `sourceTag=期初导入` + 批次号，设上线切换日硬边界 |
| 7 | 归还审批的载体 | **新建的「归还单」就是退库单 WF3**，退库单通过 `borrowDocId` 关联原借出单；不新建独立归还单、不新建流程 |
| 8 | 期初切换日取法 | **管理员手工指定**（系统设置），不取系统上线日 |

### 7.1b 追加裁决（2026-11-10）：业务发起人以台账使用人为准

用户裁决：「台账使用人本人可发起自己名下资产业务本来就该是这样的，只是实现不完整；正常肯定是资产使用人发起相关的流程。」

| 项 | 口径 |
| --- | --- |
| 判定依据 | `fixed_assets.userId == 当前登录人`，**不依赖角色是否持有 `fa:*` 发起权限码**；权限码描述角色职责，台账 `userId` 才是业务上的资产使用人 |
| 可发起范围 | 流程定义 `initiator_role_id = R3` 的四类：WF3 退库 / WF4 借出 / WF6 维修 / WF7 信息更正 |
| 不可越权 | WF1 入库 / WF2 派发 / WF5 调拨 / WF8 处置仍由资产管理员办理；他人名下资产一律 403；批量写与清空集合不走本规则 |
| 单据维护 | 只能改删本人创建的单据；服务端新增时强制 `creatorId` 为登录人，PUT 时新旧 `assetId` 都须属本人，且以库中旧单据为准不采信伪造 payload |
| 前端 | 台账行级「发起业务」入口按同一口径渲染；仅凭此授权登录时资产下拉只列本人名下资产 |

实现：`AssetOwnerPolicy` 与 `GenericController.require` 在权限码之外叠加授权；
`constants/assetActions.js` 的 `OWNER_INITIATED_DOC_KEYS` / `DOC_WRITE_CODES` 为前后端同源口径。
回归：`[P1-35]`（授权与越权边界）、`[P1-36]`（本人单据可提交、他人单据不可改删）、`[P1-37]`（页面入口与下拉）。

### 7.1c 追加裁决（2026-11-10）：派发单带「使用部门」

用户裁决：「派发单加『使用部门』字段、并默认从领用人账号的部门自动带出」。

| 项 | 口径 |
| --- | --- |
| 字段 | `fixed-asset-doc-lists-alloc.deptId`（`→org-departments`，选填）；只在派发单上加，不扩散到其它 7 类单据 |
| 默认值 | 登录接口返回的 `user` 不带 `deptId`，按当前登录人 id 从 `org-users` 主数据取 `deptId`——实际领用人按既有口径沿用单据创建人（`receiverId → userId → creatorId` 回退）；允许手工调整 |
| 完结回写 | WF2 `DONE` 时 `ApprovalService.syncAssetLedger` 的 `patchIfPresent(doc, assetId, "deptId")` 把部门写入 `fixed_assets.dept_id`；留空则不回写 |
| 未裁决部分 | 「实际领用人取表单字段还是审批链里的使用部门负责人」仍属 §7.3 第 2 项，本轮不改领用人来源、不新增领用人字段 |

实现：`schema.js` 动态模板只对 `alloc` 声明 `deptId`（契约单一真源，导出 `resources.json`）；
`14-alloc-dept.sql` 补 `dept_id` 列，三份基线 schema 同步；`FixedAssetDocList` 表单默认值与 `extraFields` 同源。
`RowCodec` 只保留契约声明的列，因此 DDL 与契约导出必须与后端重启一起生效。

### 7.1d 追加裁决（2026-11-10）：盘点盘盈「送审前置阻断」与完结删除收紧

用户裁决：「盘盈数量上限取 99」「完结盘点单的删除，只能系统管理员有」「按推荐的送审前置阻断」。

背景：`PD20261104001` 已完结，盘亏在台账正常出现「待核销」+ DRAFT 处置单（**属设计口径，不是缺陷**），但盘盈既没有 `PENDING_INBOUND` 资产也没有 `RK` 草稿入库单。根因是该盘盈明细存的是中文分类名 / 中文部门名、`qty` / `price` 空，且关联了台账已有资产 `GD20260068`；完结时 `createIndependent(ASSETS, ...)` 被契约的枚举 / 引用校验拒绝，异常被 `catch` 后只记 `log.warn`；盘亏走 `patchField` 绕过规则，所以只看到盘亏落地。

| 项 | 口径 |
| --- | --- |
| 盘亏 | `PENDING_WRITE_OFF` + DRAFT 处置单 → WF8 通过后 `DISPOSED` 留痕，保持现状 |
| 盘盈数量 | 单条明细 `qty` 为 1~99 的整数（逐件建台账 + 每件一张入库单）；前端 `el-input-number :max=99` 与后端 `MAX_SURPLUS_QTY=99` 同源，非法值不再静默兜底成 1 |
| 送审前置阻断 | `ApprovalService.act` 的 `submit` + `INVENTORY` 分支预检每条 `SURPLUS` 明细：名称、分类枚举码（`EnumCatalog` 白名单）、数量、金额、位置、部门 / 使用人主数据 id；缺项返 400 并点名到明细项，不进入审批 |
| 完结不阻断 | 派生（建账 / 入库单）仍走 `REQUIRES_NEW` 独立事务，失败只回滚自身、不抛异常推翻终审结论，避免终审 500 把单据卡在审批中 |
| 失败显性化 | 完结时任一盘盈件建账失败，把失败件数与根因追加到盘点单 `remark`（VARCHAR(255)，保留原备注前缀以维护「由盘点计划 xxx 生成」关联标记）；列表「备注」列可见，管理员据此手工补建台账与入库单 |
| 完结删除 | `fixed-asset-inventory-docs` 的 `DONE` / `REVOKED` 删除仅系统管理员 `R1`；前端按 `roleIds` 隐藏删除按钮并二次校验，后端 `GenericService.assertDocMutable` 返 403。其它 7 类固资单据的 DONE 删除保持（E2E 清理依赖） |

历史单 `PD20261104001` **不做自动补录**：明细关联的是台账已有资产且缺建账要素，凭空造一条「客用电梯」会形成重复台账。已在该单备注留痕，由业务核实是否应按「登记账外资产」重新盘点。

### 7.1e 追加裁决（2026-11-11）：信息更正（WF7 / `change`）下架

用户裁决：「资产变更的信息更正没有必要，已经在固定资产的操作那边可以修改。把信息更正删除。」

**口径**：台账字段（名称 / 分类 / 原值 / 存放地点等）直接在固定资产列表的「修改」里改，不再另开信息更正审批单留更正前后快照。「资产变更」页签从此只收纳**调拨、维修**两类。

**已下架（用户可见入口）**：

- 「固定资产 → 资产变更 → 信息更正」子页签；
- 台账行级「发起业务」下拉里的「信息更正」动作（`ASSET_ACTION_DEFS`）；
- `BG` 单号前缀、深链 `?tab=change&sub=change`（旧链接一律回落到「维修」，避免渲染不存在的面板）、`FixedAssetDocList` 的变更类型 / 更正前后快照表单；
- E2E `[RP-05]` 断言改为「信息更正子签不可见」。

**刻意保留（不做破坏性删除）**：

- `fixed-asset-doc-lists-change` 契约 / 数据表、WF7 流程、`CHANGE_TYPE.CORRECTION` 字典与 `fa:change` 权限码：生产库已有历史单据与可能在途的审批，删契约会让历史数据读不出来、删流程会让在途单卡死；
- `BIZ_DOC_REGISTRY.CHANGE` 与 `OWNER_INITIATED_DOC_KEYS.change`：工作台仍要能处理历史在途单，且后者与后端 `AssetOwnerPolicy` 同源；
- 资产详情「资产变更」操作记录：`assetRecordData.change` 仍按 `assetId` 聚合历史单据，留痕不抹。

**遗留决策点（本轮未擅自改动）**：

1. 盘点异常去向 `INVENTORY_DISPOSAL.CHANGE`「转变更单」仍会派生 `fixed-asset-doc-lists-change` 单据，而该单据已无业务页签。是否停用该去向（只留「转维修单 / 已说明」），需用户裁决；停用会牵动运行期字典、后端白名单与 `18-inventory-flow` E2E。
2. 历史在途信息更正单：建议先在工作台走完审批或由管理员作废，再考虑清理 `fixed-asset-doc-lists-change` 表与 WF7 流程配置。
3. `README.md` / `docs/e2e/*` 中的「三类变更」是当时的分析记录，本轮未逐条改写，口径以本节为准。

### 7.1f 追加裁决（2026-11-11）：调拨单据闭环与 WF5 审批链优化

用户裁决：「调拨不用跨公司」「三个目标字段中新使用人必填」「保留调出前快照」「空闲资产可以派发、不能调拨，报提示即可」「大额分管副总前移到办理调拨之前做事前批准」「正常也要经手当前资产使用人和调拨后的资产使用人」。

**字段口径**（`fixed-asset-doc-lists-transfer` 拆为独立静态契约，6 个新列见 `sql/04-maintenance/15-transfer-fields.sql`）：

- `toDeptId` / `toUserId` / `toLocation`：目标归属，`toUserId` 必填且须为在职账号；**不回写** `companyId`（跨公司走转让处置）；
- `beforeDeptId` / `beforeUserId` / `beforeLocation`：提交时由服务端 `ApprovalService.snapshotTransferSource` 按台账生成，客户端不得伪造；既用于审计留痕，也供 `ASSET_CURRENT_USER` 审批人解析，审批期间资产被改不换审批人；
- 目标字段统一 `to*` 前缀，避免 `ApproverResolver.deptIdOf` 的「单据 `deptId` 优先」把「调出部门主管」解析成「调入部门主管」。

**空闲资产**：`validateAssetPrecondition` 的 `TRANSFER` 分支只允许 `IN_USE` / `PENDING_WRITE_OFF`，`IDLE` 返回「空闲资产不能调拨，请先办理『派发领用』确定使用人」；前端 `FixedAssetDocList` 同步提示。

**WF5 新审批链**（生产库迁移 `sql/04-maintenance/16-wf5-transfer-chain.sql`）：

`R2 发起 →〔有使用人〕现任使用人交出确认（ASSET_CURRENT_USER + HAS_ASSET_USER）→ 调出部门主管（DEPT_LEADER）→ 新使用人接收确认（DOC_TARGET_USER）→〔>20 万〕分管副总（DEPT_VP）→ 资产管理员办理调拨（R2，DONE 回写台账）`。

新增 `ASSET_CURRENT_USER` / `DOC_TARGET_USER` 两类唯一审批人与 `HAS_ASSET_USER` 触发条件；空闲资产因条件不成立跳过交出确认，避免提交被 fail-closed 预解析拦死。分管副总由原来的末环节「事后备案」前移为事前批准，详见 `docs/dept-approval.md`。

**回归**：新增 `P13TransferApprovalTest`（后端）与前端 `approval.test.mjs` 断言同步；`mvn test` 137 项、前端 4 组单测全绿，jacoco 门禁通过。

### 7.1g 追加裁决（2026-11-11）：派发 / 借出术语与责任人口径

用户裁决：「归还后维持现状（回 `IDLE`、清空 `userId`）」「配置管理前置（预算 / 配置标准 / 调剂优先）不做」，其余 1～3 条按建议执行。

| 项 | 口径 |
| --- | --- |
| 术语统一 | 「分配」子页签、行级「派发领用」、mock 种子「新员工入职设备分配」全部收敛为**「派发」**；`alloc` / WF2 / `fa:dispatch` 等技术 key 不变，避免破坏深链与契约 |
| 派发 `receiverId` | 派发单新增**实际领用人**（必填、在职账号），选人自动带出其所属部门；WF2 `DONE` 时台账 `userId` **只认 `receiverId`**，不再用 `creatorId`（资产管理员）兜底；`userId` 字段仅兼容历史单据，缺失时不写使用人并记 warn |
| 借出三要素 | 借出单新增 `borrowerId`（必填）/ `borrowerDeptId` / `borrowPurpose`；借出仍只是临时转移占有，台账 `userId` / `deptId` 保持原责任人不变（`BORROW` 分支只改状态） |
| WF4 新环节 | 追加 `s3 借用人确认接收`（`DOC_BORROWER` + `HAS_BORROWER`）；历史单据 / 未填借用人的存量用例该环节不生效，审批链退回两环节，`unresolvedStepNames` 不会把它们拦成 400 |
| 归还 | **维持现状**：`BORROWED → IDLE` + 清空 `userId`，继续使用须重新派发 WF2 |
| 配置管理前置 | **不做**：预算、配置标准、调剂优先属于采购 / 预算系统职责，本系统只管派发执行 |

审批人可见性另见 `docs/dept-approval.md`：`DEPT_ONLY` 的审批人（`R3`）通过 `GenericService.approverNeedsUnscopedDocs` 放行固资单据列表的数据范围过滤，否则「别人提交、当前环节点名到本人」的待办恒空。

### 7.2 已裁决：登记 / 入库语义边界、期初过渡与归还载体（2026-11-09）

**6a 口径变更（2026-12-10 用户裁决）**：原「新增是登记、入库是实际资产入库，不强制串行」口径**已废止**。现口径：新增资产即建账待入库，入库是新增动作的必经后续环节，二者合并为一条链：

| 动作 | 性质 | 是否产生单据 | 台账结果 |
|---|---|---|---|
| 新增资产 | 建账待入库 | 自动生成入库单并提交 WF1，`DRAFT → … → DONE` | 先落 `PENDING_INBOUND`，WF1 通过后 `IDLE` |
| WF1 入库验收 | 实际资产入库（实物验收） | 同上 | `PENDING_INBOUND → IDLE` |

落地要点：界面新增不再直接建 `IDLE` 卡；资产编号由服务端按 `sys.asset.code.prefix` + 年份 + 全表最大序号统一生成，前端不指定、不按可见列表推算；新增动作顺序为「建卡 `PENDING_INBOUND` → 建入库单 `DRAFT` → 提交 WF1」，审批通过后由服务端 `syncAssetLedger(INBOUND)` 统一结算为 `IDLE` 并写入库日期。WF1 仍须 `assetId` 必填并经仓管验收，审批人按归口角色池（R8 / R2）判定，不套部门纵向审批。内部审批与柳讯审批的对接兼容口径另行复盘，本次只落地内部审批入库。

**6b 期初导入过渡（保留历史例外）**：

| 项 | 口径 |
|---|---|
| 适用范围 | 仅上线切换日前导入的历史资产；低值资产期初库存同理（直写 `stock`、不生成入库单） |
| 状态 | 直接承认导入的状态合法，含 `BORROWED` / `REPAIRING` / `DISPATCHING` / `DISPOSING`，告警但放行 |
| 留痕 | `sourceTag=期初导入` + 导入批次号；报表/审计单列，**不批量补录 `DONE` 入库单、不造假单据** |
| 硬边界 | 切换日由**管理员在系统设置中手工指定**，一经生效不得随意回改（指定/变更写操作日志）；此后关闭期初口子，新增一律走「新增资产 → WF1 验收入库」；`sourceTag=期初导入` 不得被日常新增复用 |
| 后续业务 | 期初资产正常派发 / 借出 / 变更 / 处置，无需补建历史验收单；已核销的留在 `DISPOSED`，不进入盘点可用数 |

**7 归还载体（用户追加裁决）**：归还单即退库单，退库单关联借出单。代码核对结论：二者合并可复用 WF3 已有审批链，但会带来一处实质变化——**归还后资产回仓库 `IDLE`、清空 `userId`，不再回原使用人 `IN_USE`**；如需继续使用须重新派发 WF2。`back` 目前走 8 类单据共用的动态契约模板，须拆为独立静态契约后再加 `borrowDocId`。

### 7.3 仍待确认的衍生口径（**待裁决，保留现状**）

以下四项本次不擅自决断、不扩大范围，系统维持既有行为；裁决后须同步 §3 / §4、迁移脚本与回归用例：

1. 维修期间（`REPAIRING`）是否允许盘点计入？
2. 派发「实际领用人」取表单字段还是审批链里的使用部门负责人？`deptId` 是否随领用部门更新？
   （当前 `syncAssetLedger` 按 `receiverId → userId → creatorId` 回退，缺失时落单据创建人。）
   **`deptId 随领用部门更新` 一项已于 2026-11-10 裁决落地，见 §7.1c；此处只剩「实际领用人来源」待裁决。**
3. 已核销资产是否仍出现在盘点范围与报表中（建议：盘点排除、报表单列「已核销」）？
4. 信息更正是否重算折旧基数？（当前更正前后快照随单据落库，台账状态 / 使用人 / 折旧基数均不变。）

---

## 8. 附：目标口径落地速查（生产库 2026-11-09 改造后）

### 8.1 流程与单据映射

| 流程 | 名称 | bizType | docKey / 集合 | 发起人 | 审批环节 | DONE 后台账 |
|---|---|---|---|---|---|---|
| WF1 | 资产入库验收 | INBOUND | `inbound` | R2 | 仓管 R8 → 资产管理员 R2 | 条件：`PENDING_INBOUND → IDLE` |
| WF2 | 资产派发 | DISPATCH | `alloc` | R2 | 使用部门主管 → R2 | `IN_USE` + `userId`=实际领用人（§7.3 未裁决时回退创建人） |
| WF3 | 资产退库（含借出归还） | RETURN | `back` | R3 | 部门主管确认 → 仓管验收 R8 | `IDLE` + `userId=null`；归还型回写借出单 `returned/returnBy/returnDate` |
| WF4 | 资产借出 | BORROW | `borrow` | R3 | 部门主管 → 资产管理员 R2 | `BORROWED` |
| WF5 | 变更-调拨 | TRANSFER | `transfer` | R2 | 调出主管 → R2 →〔>20万〕分管副总 | 更新 `deptId/userId/location`，状态保持可用 |
| WF6 | 变更-维修 | REPAIR | `repair` | R3 | 部门主管 → R2 →〔>5万〕分管副总 → **修毕验收 R2** | 提交即 `REPAIRING`，修毕验收完结回 `IN_USE` |
| WF7 | 变更-信息更正 | CHANGE | `change` | R3 | 调出主管 → R2 | 前后快照随单据落库，状态 / 使用人不变 |
| WF8 | 资产处置 | DISPOSE | `dispose` | R2 | 主管 →〔变卖/捐赠/转让 或 >5万〕财务 R4 →〔>20万〕分管副总 `ALL` →〔变卖/捐赠/转让 或 >20万〕审计 R6 | 条件：`PENDING_WRITE_OFF → DISPOSED` |
| WF9 | 资产盘点 | INVENTORY | `inventory` | R2 | 结果确认 R2 →〔差异〕复核 R2 → 审计 R6 | 派生单据 + 盘盈/盘亏落账 |
| WF10 | 低值领用 | REQUISITION | 低值 | R3 | 主管 → 仓管 R8 | 库存结算 |
| WF11 | 低值退库 | LV_RETURN | 低值 | R3 | 主管 → 仓管 R8 | 库存结算 |

**已落地**：`action=return` 免审批归还登记已删除（调用返回 400），归还并入 WF3 退库单；
`back` 拆为独立静态契约并新增可空 `borrowDocId`；`ApprovalService.submit` 前置校验
`assetId` 必填、状态合法、同资产只允许一张 `PROCESSING` 单据、归还型关联合法且防重复；
`effectiveCtx` 由服务端按单据事实覆盖 `disposeType / amount / hasDiff`，`AMOUNT_GT` 改 fail-closed。

**兼容性保留**：枚举 `ASSET_STATUS` 仍保留 `DISPATCHING / DISPOSING` 两个历史码，仅用于
期初导入存量数据的展示兼容（§6b 历史例外，不得改写存量）；它们不在 §4.1 状态机内，
也不属于任何业务的前置允许状态，日常新增/流转不可写入。

### 8.2 权限码（15 个）

`fa:view / fa:add / fa:edit / fa:delete / fa:export / fa:inbound / fa:dispatch / fa:borrow / fa:change / fa:dispose / fa:repair / fa:inventory / fa:depreciation / fa:report / fa:settings`，定义于 `fams-frontend/src/config/permissions.js:18-32`。

### 8.3 数据范围（三层，2026-11-09 起）

领导班子 `ROLE_LEADERSHIP` = `ALL` 看全部；R5 部门主管 = `DEPT` 看本部门全部；R3 资产使用人 = `DEPT_ONLY`，固定资产按 `userId`、单据按 `creatorId` 只看本人。见 `README.md` §7 与 `GenericService.scopedRaw`。

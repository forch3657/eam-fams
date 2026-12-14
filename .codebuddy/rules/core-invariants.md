---
description: 资产/经营管理系统核心不变量：契约单一真源、业务动作定性、服务端结算、在途/终态、审批与库存口径
alwaysApply: true
enabled: true
---

# 核心不变量（EAM-FAMS）

## 契约单一真源
- 机器可读真源：`fams-frontend/src/services/contract/schema.js`
- 产物：`fams-backend/src/main/resources/contract/resources.json`、`fams-frontend/docs/API_CONTRACT.md`、权限/字典 seed
- 只改真源，再执行 `npm --prefix fams-frontend run export:contract`，逐项核对 diff；禁止手改产物（下次导出会抹掉，通用引擎静默丢弃未声明字段）。
- 设计演进优先加可选字段，不改字段语义、不复用枚举码。

## 业务动作先定性
- 区分「主数据登记/期初导入」与「业务状态流转」；只有后者必须由已完结单据驱动。
- 不要给登记动作硬加审批，也不要把不同性质的动作串成一条审批链。

## 服务端结算
- 状态、库存、差异、单号由服务端结算；客户端只提交意图，不提交结论。
- 金额用数值，时间 ISO 8601，枚举只传编码，外键只存主键 id。
- 更新必须带 `version` 乐观锁；冲突返回 409。

## 在途与终态
- `DOC_IN_FLIGHT_STATUS` 只算待提交/进行中/已驳回；已撤销是终态，只留痕、不计数。
- 终态单据是审计凭证：不删、不改，可查看详情。

## 审批与权限
- 按单据归属公司/部门解析负责人、分管领导；缺配置返回 400，越权返回 403 且点名到人。
- 权限码、路由、按钮、服务端校验必须一致；mock 与 api 两套实现同一签名、同一业务口径。
- 顶栏公司视角含下级子树；页面公司筛选仅本级，两者可叠加。
- 一人多岗：当前岗位定权限/范围；审批按单据归属公司点人；导入同账号多行=多岗位。

## 库存与派生
- 低值资产：草稿不扣库存、提交预占、审批通过才结算；退库不得超过已领用。
- 派生单据放在独立事务（如 `REQUIRES_NEW`），不要留在审批主事务里。

## 环境标识
- mock 显示「演示数据」；生产界面隐藏「后端接口」等调试标识。

## 柳讯审批对接
- 模式切换只影响新提交；存量单据提交时固化 `approvalSource`，之后各走各流程，不随模式改写。
- 关联键 `instanceCode`（V2 我方发起草稿）优先于 `flowSerialNumber`（V1 柳讯主动发起留档）；两者兼容但不得混用为新接入方式。
- 回调按 `eventType` 主判、`status` 辅判；**只有 `FLOW_COMPLETED`(status=5) 才结算台账并推进 DONE**；progress/unknown 忽略，撤回保留预占，驳回/作废/终止/取消办结只推进状态与轨迹不结算；幂等按关联键。
- 办结前资产快照入 `operation-logs`；回滚只恢复本流程自身副作用；低值库存联动走 `updateQuietly`，不得绕过库存规则直改 stock。
- 密钥明文只存 `deploy/.secrets/`，环境变量注入，不写仓库/文档；`mock://` 草稿链接禁止打开，只放行 http/https。
- 各单据类型独立 `flowId`/`flowVersionId`，不复用入站 `254`，`docType` 不替代流程定义；未回告的接口/字段不得硬编码占位。

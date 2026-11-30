# EAM-FAMS 项目总览

固定资产 + 低值耗材经营管理系统。工作区由前端、后端、E2E 三组工程组成。`fams-frontend` 与 `fams-backend` 必须保持同级目录且目录名固定：契约导出脚本和一键构建脚本按此路径定位，改名会导致产物写错位置。

## 技术栈

- 前端：Vue 3 + Vite + Pinia + Element Plus，源码在 `fams-frontend/src`
- 后端：JDK 1.8 / Spring Boot 2.7.18 / Spring Security + JWT / MyBatis-Plus 3.5.3.2 / MySQL 8；本地联调可用 H2 内存库
- 测试：后端 JUnit + JaCoCo，前端 Node 测试，E2E 用 Playwright（根目录 `package.json`）
- 部署：根目录 PowerShell 脚本 + nginx；产物为 `fams-frontend/dist` 与 `fams-backend/target/*.jar`

## 目录速查

```text
EAM-FAMS/
├── fams-frontend/            # Vue3 前端
│   ├── src/services/contract/schema.js   # 契约机器可读真源
│   ├── docs/API_CONTRACT.md              # 导出的接口契约文档
│   └── tools/export-contract.mjs         # 契约导出脚本
├── fams-backend/             # Spring Boot 后端
│   ├── src/main/resources/contract/      # 导出的契约产物，禁止手改
│   └── src/main/resources/db/            # H2 schema + seed
├── docs/                     # 业务规则、审批、部署、审计、柳讯对接文档
├── skills/contract-driven-enterprise-app/  # 项目开发规约与 preflight 门禁
├── scripts/                  # 数据库、证书、发布辅助脚本
├── tests/e2e/                # Playwright 用例
├── .codebuddy/
│   ├── agents/               # 自定义子代理
│   └── rules/                # 项目规则
├── start-dev.bat / start-dev.ps1           # H2 联调
├── start-dev-mysql.bat / start-dev-mysql.ps1  # MySQL 联调
├── stop-prod.ps1 / build-prod.ps1 / start-prod.ps1  # 生产栈
└── stop-dev.bat / stop-prod.bat            # 快速停止
```

## 常用命令

| 目的 | 命令 |
|---|---|
| 本地 H2 联调 | `start-dev.bat`（逻辑在 `start-dev.ps1`）；停止用 `stop-dev.bat` |
| 本地 MySQL 联调 | `start-dev-mysql.bat`，需先按 `docs/deployment.md` 建库灌 baseline |
| 前端单测 | `npm --prefix fams-frontend test` |
| 前端构建 | `npm --prefix fams-frontend run build` |
| 契约导出 | `npm --prefix fams-frontend run export:contract` |
| 权限漂移检查 | `npm --prefix fams-frontend run check:perm` |
| 页面检查 | `npm --prefix fams-frontend run check:pages` |
| 后端测试 | `mvn -f fams-backend/pom.xml test` |
| 后端打包 | `mvn -f fams-backend/pom.xml clean package` |
| 发布前静态门禁 | `node skills/contract-driven-enterprise-app/scripts/preflight.mjs --root .` |
| 生产重建 | `stop-prod.ps1` → `build-prod.ps1` → `start-prod.ps1` |
| E2E | 根目录 `npm run e2e:*`，仅在用户明确要求时运行 |

禁止 `mvn package -DskipTests`：历史上正是它掩盖了口令加密相关测试红灯。只跑 `mvn test` / `npm run build` 不会产出新 jar/dist；运行中的 jar 会锁住 `target`，必须先停服务再打包。

## 必须遵守的约定

1. **契约单一真源**：字段、枚举、权限码只改 `fams-frontend/src/services/contract/schema.js` 等真源，再执行 `npm --prefix fams-frontend run export:contract` 并核对 diff。禁止手改 `fams-backend/src/main/resources/contract/` 下的产物，下次导出会抹掉，且通用引擎静默丢弃未声明字段。
2. **业务动作先定性**：区分「主数据登记/期初导入」与「业务状态流转」；只有后者必须由已完结单据驱动，不要给登记动作硬加审批。
3. **服务端结算**：状态、库存、差异、单号由服务端算，客户端只提交意图；更新带 `version` 乐观锁，冲突返回 409。
4. **在途与终态**：`DOC_IN_FLIGHT_STATUS` 只算待提交/进行中/已驳回；已撤销是终态，只留痕不计数，终态单据不删不改。
5. **审批与权限**：按单据归属公司/部门解析负责人与分管领导；缺配置返回 400、越权返回 403 且点名到人。权限码、路由、按钮、服务端校验一致；mock 与 api 两套实现同一签名、同一业务口径。顶栏公司视角含下级子树，页面公司筛选仅本级。
6. **库存与派生**：低值资产草稿不扣库存、提交预占、审批通过才结算；退库不得超过已领用。派生单据放独立事务，不要留在审批主事务里。
7. **数据库**：`dev`/`prod` 不自动建表；改表结构要同步三处 schema（`deploy/sql/mysql/schema.sql`、`fams-backend/src/main/resources/db/schema.sql`、`fams-backend/sql/01-schema/00-schema.sql`）。应用账号只有 DML，DDL 走管理员账号在受控流程执行。任何口令、JWT 密钥、管理员凭据都不得写入仓库或文档。
8. **测试触发权**：日常改动不启动自动化浏览器 E2E，由用户手动点测；确需验证时用有头浏览器做最小范围。涉及视频/图形/WebGL/摄像头解码时请用户正常启动应用手动测，不用无头模式或 `--disable-gpu`、`--virtual-time-budget`。E2E 数据只用 `E2E_` 前缀，禁止自动清库，禁止建独立测试库。
9. **改动后重建**：涉及已部署产物（前端源码/后端代码）的改动，完成后可主动执行 `stop-prod.ps1` → `build-prod.ps1` → `start-prod.ps1`，站点会短暂不可用。柳讯网关 Origin 变更必须同步 `start-prod.ps1` 白名单。
10. **环境与编码**：mock 显示「演示数据」，生产界面隐藏「后端接口」等调试标识。新建源码/文档后核对 UTF-8 头字节，出现 UTF-16LE（fffe）要转成 UTF-8；`.ps1` 必须 ASCII-only；导入 CSV 必须 UTF-8 BOM 且禁止用 Excel 另存。不要运行 `npm --prefix fams-frontend run export:db`（一人多岗导入口径特殊）。

## 自定义智能体与规则

- 子代理：`.codebuddy/agents/contract-guard.md`（契约漂移审查）、`.codebuddy/agents/domain-auditor.md`（业务规则审查）。在「标准」模式下点名委派，第一次使用务必明确点名。
- 手动智能体：`.codebuddy/manual-agents/requirements-advisor.md`（需求分析助手）。新版由设置页管理；若选择器里未出现，按同名重建并复制该文件正文。
- 规则：`.codebuddy/rules/core-invariants.md`（每次对话加载）、`.codebuddy/rules/quality-gates.md`（构建/测试/发布约定，按需加载）。
- 技能：`skills/contract-driven-enterprise-app/SKILL.md`，按任务类型读取 `references/` 下的资料。
- 完整用法见 `docs/agent-usage-guide.md`。新增或修改规则/智能体后要新开对话才生效。

## 详细文档入口

- 本地联调、数据导入、账号与启动流程：`README.md`
- 智能体使用说明：`docs/agent-usage-guide.md`
- 部署、建库、权限、故障排查：`docs/deployment.md`
- 固定资产业务规则：`docs/fixed-asset-business-rules.md`
- 部门纵向审批：`docs/dept-approval.md`
- 设计系统与响应式：`docs/design-system.md`、`docs/responsive-adaptation.md`
- 生产审计报告：`docs/production-audit-report.md`
- 柳讯开放能力平台对接：`docs/柳讯开放能力平台对接工作文档.md`
- 开发规约与踩坑清单：`skills/contract-driven-enterprise-app/SKILL.md` 及 `references/gotchas.md`

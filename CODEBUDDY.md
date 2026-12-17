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

业务与技术硬约束的**唯一详细真源**是 `.codebuddy/rules/core-invariants.md`（每次对话加载）与 `.codebuddy/rules/quality-gates.md`（按需加载）。本文件只留速查索引与操作性红线，避免多处维护同一份口径而漂移；要查完整判定规则请读上述规则文件。

速查索引（契约单一真源 → 业务动作先定性 → 服务端结算/乐观锁 409 → 在途与终态 → 审批与权限 → 库存与派生 → 柳讯审批 → 环境标识；测试触发权 → 构建/发布 → 编码 → 数据库，分别见两份规则文件）。

操作性红线（不便归入不变量、在此保留一份）：

- 改表结构必须同步三处 schema：`deploy/sql/mysql/schema.sql`、`fams-backend/src/main/resources/db/schema.sql`、`fams-backend/sql/01-schema/00-schema.sql`；`dev`/`prod` 不自动建表，应用账号只有 DML，DDL 走管理员账号受控执行；任何口令、JWT 密钥、管理员凭据都不得写入仓库或文档。
- 禁止 `mvn package -DskipTests`（历史上掩盖过口令加密测试红灯）；不要运行 `npm --prefix fams-frontend run export:db`（一人多岗导入口径特殊）。
- 涉及已部署产物的改动，完成后可主动执行 `stop-prod.ps1` → `build-prod.ps1` → `start-prod.ps1`，站点会短暂不可用；柳讯网关 Origin 变更必须同步 `start-prod.ps1` 白名单。

## 自定义智能体与规则

- 子代理：`.codebuddy/agents/contract-guard.md`（契约漂移审查）、`.codebuddy/agents/domain-auditor.md`（业务规则审查）。在「标准」模式下点名委派，第一次使用务必明确点名。
- 手动智能体：`requirements-advisor`（需求分析助手）。真源正文在 `.codebuddy/manual-agents/requirements-advisor.md`，设置页插件版与缓存副本须与之一致（四处已统一）。若选择器里未出现，按同名重建并复制该真源正文。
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
- 柳讯审批联调 FAQ（常见误区与排查）：`docs/柳讯审批联调FAQ-常见误区与排查.md`
- 开发规约与踩坑清单：`skills/contract-driven-enterprise-app/SKILL.md` 及 `references/gotchas.md`

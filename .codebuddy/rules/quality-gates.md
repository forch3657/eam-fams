---
description: 构建、测试、发布与本地环境约定；涉及 E2E、生产重建、编码格式、柳讯 CORS、数据库权限时参考
alwaysApply: false
enabled: true
---

# 质量门禁与本地环境

## 测试触发权
- 日常改动不启动自动化浏览器 E2E，由用户手动点测。
- 确需界面验证时，用有头浏览器做最小范围；涉及视频/图形/WebGL/摄像头解码时请用户正常启动应用手动测，不用无头模式或 `--disable-gpu`、`--virtual-time-budget`（已知有内核蓝屏风险）。
- E2E 数据只用 `E2E_` 前缀，测试自己还原；禁止自动清库、禁止建独立测试库。

## 测试分层（单测全量 vs 针对性）
- **日常改动**：按改动范围跑针对性测试即可（如改柳讯落账只跑 `mvn -f fams-backend/pom.xml test -Dtest=P21LiuxunCallbackTest`），不强制全量。
- **要求全量 / 给客户试用前 / 发布前**：必须跑全量——后端 `mvn -f fams-backend/pom.xml test` + 前端 `npm --prefix fams-frontend test` + `node skills/contract-driven-enterprise-app/scripts/preflight.mjs --root .`，再走 `stop-prod.ps1 → build-prod.ps1 → start-prod.ps1` 重建。
- **JaCoCo 全局覆盖率门禁是必要约束，不得跳过**：后端 JaCoCo `check` 绑定在 `test` 阶段、`haltOnFailure=true`（BUNDLE 行覆盖 ≥75%，`com.fams.security` ≥70%，`com.fams.engine` 另有阈值），`mvn package` 也会强制校验。卡的就是"局部测试让整体覆盖率掉下去"的情况。
- **局部测试遇到 JaCoCo 假红灯**：`-Dtest=单类` 时覆盖率必然不足、check 会失败，这是预期现象，不是代码问题；以测试结果为准，发布前仍以全量通过的门禁结果为准。日常局部跑可用 `-Djacoco.skip=true` 关掉门禁避免误判，但**全量/发布时严禁带此参数**。

## 构建与发布
- 唯一构建入口：根目录 `build-prod.ps1`；改完前后端代码后可主动执行 `stop-prod.ps1` → `build-prod.ps1` → `start-prod.ps1`，站点会短暂不可用。
- 只跑 `mvn test` / `npm run build` 不会产出新 jar/dist；运行中的 jar 会锁住 `target`，必须先停服务再打包。
- 发布前可执行 `node skills/contract-driven-enterprise-app/scripts/preflight.mjs --root <项目根>`（只读启发式检查）。
- 柳讯开放平台网关 Origin 变更必须同步 `start-prod.ps1` 的白名单，否则手机柳讯登录 403。

## 编码与文件
- 新建源码/文档后核对 UTF-8 头字节，出现 UTF-16LE（fffe）需转成 UTF-8。
- `.ps1` 必须 ASCII-only；导入 CSV 必须 UTF-8 BOM，禁止用 Excel 另存（会转 GBK 丢行导致表头乱码）。
- 不要运行 `npm run export:db`（一人多岗导入口径特殊）。

## 数据库
- 应用账号 fams 只有 DML；DDL 需管理员账号在受控流程中执行，凭据不得写入仓库。

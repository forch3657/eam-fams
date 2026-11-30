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

# EAM-FAMS 本地联调与上线流程

固定资产管理 + 低值耗材管理系统。前后端分离：Spring Boot 后端 + Vue3 前端（Element Plus）。

---

## 1. 本地联调（H2 内存库）

### 启动 / 停止

双击 `start-dev.bat` 即可一键启动（bat 仅做中文提示与执行策略绕过，实际逻辑在 `start-dev.ps1`）。它会开两个独立窗口：

| 服务 | 地址 | 说明 |
|---|---|---|
| 后端 | http://localhost:8080 | `mvn spring-boot:run`，H2 内存库，自动建表 + 灌演示数据 |
| 前端 | http://localhost:5174 | `npm run dev`（Vite） |

- **登录账号**：本地 H2 演示库使用 seed 演示账号；切到 MySQL / 生产形态后使用真实组织架构账号（登录账号为本人手机号），完整清单见第 4 节。初始口令由管理员单独下发，**不在文档、登录页或生产产物中记录明文**
- **停止**：双击 `stop-dev.bat`（按监听端口 8080/5174 精准结束，不会误杀其他 java/node），或直接关掉那两个窗口

> 脚本会自动定位 `.workbuddy` 下的预装 Node，无需手动配 PATH。
> 首次启动 Maven 会下载依赖（约 1 分钟），之后很快。

### H2 联调要点

- **H2 是内存库**：每次重启后端，数据都会从 `db/schema.sql` + `db/seed.sql` 重建。因此任何对这两份脚本的改动（建表、灌数）**必须重启后端**才会生效。
- 前端用 vite 热更新，改完前端代码**刷新浏览器**（建议 Ctrl+F5）即可，无需重启。
- 后端启动日志若报 SQL 编码/字段类型相关错误，先确认 `application-h2.yml` 里 `spring.sql.init.encoding: utf-8` 已配置（否则中文数据会整体乱码）。

### 后端联调验证（可选）

不依赖浏览器，直接调接口确认后端健康：

```powershell
# 登录（引导口令由环境变量提供，不写入文档）
$body = @{username='admin';password=$env:FAMS_BOOTSTRAP_PASSWORD} | ConvertTo-Json
$r = Invoke-RestMethod -Uri http://localhost:8080/api/auth/login -Method POST -ContentType 'application/json' -Body $body
$token = $r.data.token
# 带 token 取数据
Invoke-RestMethod -Uri "http://localhost:8080/api/fixed-assets?pageSize=3" -Headers @{Authorization="Bearer $token"}
```

---

### 用 MySQL 联调（一键切 MySQL）

上面是 H2 内存库联调；如果你想直接连本机真实 MySQL 调试，用另一套脚本即可，无需改任何配置：

双击 **`start-dev-mysql.bat`**（逻辑在 `start-dev-mysql.ps1`）。它会：

1. 检查本机 MySQL 服务（`MySQL80`）是否已监听 `3306`；未启动则自动拉起（需管理员权限，失败会提示你手动启动）。
2. 启动后端 **`mvn spring-boot:run -Dspring-boot.run.profiles=dev`**（dev = MySQL 模式）与前端 `npm run dev`，同样开两个独立窗口。

| 项 | 值 |
|---|---|
| 数据库地址 | `jdbc:mysql://127.0.0.1:3306/fams` |
| 数据库名 | `fams` |
| 用户名 | `fams`（专用最小权限账号，仅授权 `fams.*`） |
| 密码 | `ZgM8Zg9PKm2CYyeYzdNs`（在 `application-dev.yml` 中为默认值；`fams` 仅有 DML，DDL 另用管理员账号，见 `docs/deployment.md` 第 1、3 节） |
| 连接参数 | `useUnicode=true&characterEncoding=utf8&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai`（适配 MySQL 8 的 `caching_sha2_password`） |

> ⚠️ **前置条件**：`start-dev-mysql.bat` **不会自动建库建表**。必须先按下面第 2 节把 `fams` 库建好、灌入 schema+数据，否则后端起不来（Hikari 连不上 / 表不存在）。
>
> 切换回 H2 联调：停掉服务（双击 `stop-dev.bat`），再双击 `start-dev.bat` 即可。两套脚本共用 `stop-dev.bat`（按 8080/5174 端口精准结束）。
>
> 改数据库密码：直接改 `fams-backend/src/main/resources/application-dev.yml` 里的 `password: ${DB_PASSWORD:ZgM8Zg9PKm2CYyeYzdNs}` 默认值，**不要用** `mvn -DDB_PASSWORD=xxx`——`spring-boot:run` 会 fork 新 JVM，命令行 `-D` 不一定透传，导致仍用默认值。

---

## 2. 建库 / 迁移 / 账号权限

> 完整操作手册见 **[docs/deployment.md](docs/deployment.md)**：账号与最小权限、首次建库、DDL 迁移流程、故障排查、交接清单。本节只保留上线必读要点。

1. **先上 SQL 再测**：`dev` / `prod` 的 `spring.sql.init.mode` 均为 `never`，后端**不会自动建表**。首次初始化按顺序执行：
   - `deploy/sql/mysql/schema.sql` —— 建表（39 张，含 `DROP TABLE IF EXISTS`，**重复执行会清空业务数据**）
   - `deploy/sql/mysql/baseline-data.sql` —— 根公司 `C1`、根部门 `D1`、管理员 `U1`、角色 `R1~R8` 与**全部数据字典**（不可省略）
   - 演示数据（仅测试环境）：`fams-backend/src/main/resources/db/seed.sql`

   管理员引导口令取自 `fams.security.bootstrap-password`（不在文档中记录），应用首次启动时由 `DataInitializer` 迁移为 BCrypt 并要求首登修改；真实业务账号的初始口令由管理员单独下发。

2. **改表结构三处 schema 必须同步**：`deploy/sql/mysql/schema.sql`、`fams-backend/src/main/resources/db/schema.sql`（H2）、`fams-backend/sql/01-schema/00-schema.sql`。

3. **DDL 不能用应用账号**：`fams` 只有 `fams.*` 的 DML + EXECUTE，`ALTER TABLE` 会报 `ERROR 1142`；管理员账号、口令存放与执行命令见 `docs/deployment.md` 第 1、3 节。

4. **`enabled` 列必须保持 `BOOLEAN`**（折旧方案、流程配置、消息模板）：改回 `TINYINT(1)` 会让前端 `el-switch` 严格比较 `true` 失败，启停开关「看似没启用」并反复弹回。

5. **profile**：本地联调双击 `start-dev-mysql.bat`（已带 `-Dspring-boot.run.profiles=dev`）；正式部署改 `application.yml` 的默认激活 profile。连接串与口令见 `docs/deployment.md` 第 2.5 节。

### 批量导入客户真实数据

上面的 baseline 只含"系统能跑起来"的最小集。**客户的公司 / 部门 / 人员 / 资产等真实业务数据，请统一通过「数据导入」（系统管理 → 数据导入）批量灌入**，不要手工写 SQL：

- **权限**：菜单与页面需要 `sys:import`；某个资源能否导入，由<u>该资源的写权限</u>决定（能新增单条即可批量导入）。`R1 系统管理员`已内置该权限，其它角色在「角色管理」勾选即可。

  > 升级部署提示：既有库若要补授该权限，可执行
  > `UPDATE org_roles SET permissions = REPLACE(permissions, ']', ',"sys:import"]') WHERE id='R1' AND permissions NOT LIKE '%sys:import%';`
  > （更推荐直接在「角色管理」界面勾选，避免手工改 JSON 出错。）

- **组织架构：一张表导入（默认推荐）**
  `系统管理 → 数据导入` 默认进入「组织架构导入」，客户只维护**一张中文表**，一次上传即可建好公司 / 部门 / 人员：

  | 公司名称 | 公司编码 | 部门名称 | 上级部门 | 姓名 | 登录账号 | 初始口令 | 岗位 | 手机 | 邮箱 | 角色 | 状态 |
  |---|---|---|---|---|---|---|---|---|---|---|---|

  - **行粒度决定建什么**：只填 `公司名称` → 只建公司；再加 `部门名称` → 建公司 + 部门；再加 `姓名 / 登录账号 / 初始口令` → 建公司 + 部门 + 人员。
  - **无需填写任何内部主键**：公司按「名称（或编码）」匹配，部门按「公司 + 部门名称」匹配，同一公司/部门出现多行只创建一次（幂等复用）。
  - **自动编码**：`公司编码` 留空生成 `GS-0001` 形式；部门编码统一自动生成 `BM-0001` 形式，均保证唯一。
  - **上级部门**可任意顺序出现（后端按层级多趟处理），但必须在本文件或系统中已存在于**同一公司**；留空为一级部门。
  - **角色**可填编码（`ROLE_ADMIN`）或名称（`系统管理员`），多个用 `|` 分隔；**状态**默认 `ENABLED`，也可填 `启用/停用`。
  - **登录账号全局唯一**：重复即判该行失败，**绝不覆盖已有账号的口令**。
  - **口令合规**：沿用系统口令策略（≥8 位、含字母/数字/符号中两类、不得与账号相同），落库自动 BCrypt。
  - **结果分级报告**：新建公司 / 复用公司 / 新建部门 / 复用部门 / 新建用户，失败行带**真实表格行号**。
  - 接口：`GET /api/data-import/org-template`、`POST /api/data-import/org-upload?abortOnError=`。该模式会同时写公司/部门/用户三张表，因此需要 `org:company`、`org:dept`、`org:user` 三项写权限。

- **低值资产：一张台账表导入**
  同一页面切到「低值资产导入」，**一行 = 一个低值物品**，只写 `low-value-items`：

  | 物品类别 | 物品名称 | 规格型号 | 单位 | 物品单价 | 期初库存 | 安全库存 | 存放位置 | 状态 | 物品编码 |
  |---|---|---|---|---|---|---|---|---|---|

  - **期初库存直接写入台账**（`stock` 字段），**不生成入库单** → 「入库管理」「出入库汇总」中看不到这批期初数量；后续补货请走「入库管理 → 新增入库」。
  - **类别 / 状态**可填中文（办公用品、正常）或编码（`OFFICE`、`NORMAL`）。
  - **物品编码**留空时按系统参数 `sys.lowvalue.code.prefix` + 年份 + 4 位序号生成 `DZ20260001` 形式。
  - **复用幂等**：按「编码优先，其次 名称+规格+单位」匹配已有物品；重复导入只标记复用，**不重复累加库存、不覆盖单价/状态**。
  - **存放位置**按名称匹配，不存在时**自动建档**（结果报告 `新建存放位置` 数量）。
  - **同文件去重**：同一物品在文件中出现多行直接报错（追加库存应走入库单据）。
  - **领用 / 退库不在本表范围**：它们是审批单据（草稿 → 审批中预占 → 通过扣减），请走业务流程。
  - 接口：`GET /api/data-import/low-value-template`、`POST /api/data-import/low-value-upload?abortOnError=`，需要 `low-value-items` 的写权限（`lv:edit`）。

- **固定资产：一张台账表导入**
  同一页面切到「固定资产导入」，**一行 = 一张资产卡片**，只写 `fixed-assets`：

  | 资产名称 | 资产分类 | 资产编号 | 品牌 | 规格型号 | 所属公司 | 使用部门 | 使用人 | 存放地点 | 购置日期 | 购置金额 | 资产原值 | 净值 | 购置方式 | 状态 | 是否计提折旧 |
  |---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|

  - **一物一码**：同名同型号可以有多台，请一行填一台；只按 `资产编号` 判重，**编号已存在只复用、不覆盖**（重复导入不会重复建卡）。
  - **无需填写内部主键**：`所属公司` 按公司名称、`使用部门` 按「公司+部门名称」、`使用人` 按姓名或登录账号匹配；同名部门/同名人员会提示改填公司/登录账号。
  - **资产编号**留空时按系统参数 `sys.asset.code.prefix` + 年份 + 4 位序号生成 `GD20260001` 形式。
  - **枚举可填中文**：分类（电子设备/机械设备/运输设备/办公家具/房屋建筑物/办公用品/材料/其他设备）、状态（空闲/使用中/派发中/借出中/维修中/处置中）、购置方式（购买/租赁/自建/受赠）。
  - **金额口径**：`资产原值` 留空取 `购置金额`，`净值` 留空取 `资产原值`；租赁默认 36 个月。
  - **存放地点**按名称匹配，不存在时**自动建档**（结果报告 `新建存放地点` 数量）。
  - **入库 / 派发 / 借出 / 维修 / 调拨 / 处置**属于业务单据，不在本表范围。
  - 接口：`GET /api/data-import/fixed-asset-template`、`POST /api/data-import/fixed-asset-upload?abortOnError=`，需要 `fixed-assets` 的写权限（`fa:edit`）。

- **按资源导入（高级模式）**：字典等其它数据仍按资源分别导入，用法见下。
  - **用法**：选择资源 → 下载模板 → **在示例行下方追加数据** → 上传导入。
    模板共三行：第 1 行为字段名（表头，导入解析依赖此行，不要改）；第 2/3 行为「说明 / 示例」，以 `#` 开头，**导入时自动跳过，无需删除**。
    说明行已标注每个字段的**类型 / 必填 / 唯一 / 枚举可选值 / 引用目标主键**（例如 `status` 会写明「可选值 ENABLED/DISABLED」），示例行给出可直接照抄的取值样式。
  - **两种校验模式**（两种导入方式共用）：
    - *整批校验*（默认，推荐）：任一行不合法则**整批拒绝、不落库**，并逐行给出行号与失败原因；
    - *跳过错误行*：合法行照常写入，失败行单独记录（结果标记 `PARTIAL`）。
  - **支持格式**：`.csv`、`.xlsx`、`.xls`。日期建议写 `yyyy-MM-dd` 或 `yyyy-MM-dd HH:mm:ss`；枚举列填**字典值**（如 `ENABLED`），引用列填**目标记录主键**（如 `companyId` 填 `C1`）。
  - **推荐顺序**：组织架构用上面的单表模式一次导完；资产等业务数据再按资源导入（引用列会校验目标记录是否存在，先建被引用方才能通过校验）。
  - **实现要点**：两种模式复用同一套解析（`ImportFileParser`）与落库链路（`RowCodec` 类型转换 / `RuleEngine` 必填·唯一·引用校验 / `GenericService.create`），因此密码加密、审计戳、业务钩子、库存联动等规则全部生效，不会绕开任何校验。

- **危险操作：数据重置（首次上线前清空演示数据）**
  `系统管理 → 数据导入` 页底部的「危险操作 · 数据重置」，按范围一次性清空业务数据，**不可恢复**，仅有 `ROLE_ADMIN` 可执行。

  | 范围 | 清空内容（按依赖顺序） |
  |---|---|
  | `fixed-asset` | 8 类单据 → 审批记录 → 盘点单/计划 → 折旧报表与明细 → 固定资产台账 → 固定资产存放地点 |
  | `low-value` | 退库单 → 领用单 → 入库单 → 低值物品 → 低值存放位置 |
  | `org` | 其余用户 → 部门 → 公司（**保留当前登录账号**，并把其公司/部门归属置空）→ 站内消息 |
  | `all` | 以上三项 + 站内消息 + 操作日志 |

  - **站内消息**：用户被清空后消息失去接收者，因此 `org` 与 `all` 会一并清空「我的消息 / 消息中心」并让顶栏未读数归零；**消息模板保留**。
  - **操作日志**：只在 `all` 时清空（单独清某个模块不会抹掉审计痕迹）。清空后正常访问页面仍会产生新的日志，这是预期行为。
  - **不清空**：角色、系统参数、字典、流程模板、消息模板、折旧方案/规则、资产分类、位置候选项等通用基础配置。
  - **阻断规则**：单独清空 `org` 时，若固定资产或低值领用/退库单仍有数据（引用了公司/部门/人员），预览会返回 `blockers` 并禁止执行；需先清对应模块，或直接选 `all`。
  - **双重确认**：先调预览看条数，再输入「清空」两个字提交；整批在一个事务内完成，任一步失败整体回滚。
  - 接口：`GET /api/data-import/reset/preview?scope=`、`POST /api/data-import/reset?scope=&confirm=清空`。

---

## 3. 冒烟回归清单（MySQL 部署后必做）

切到 MySQL 后，JDBC 的 `tinyint/bool` 映射与 H2 可能有差异，至少跑一遍以下回归：

- [ ] **登录**：`admin` 与各公司真实账号（研究院 / 至臻 / 新视 / 数源）均能登录，顶栏显示的公司名与账号所属公司一致，无「未登录或登录已失效」横幅
- [ ] **组织架构单表导入**：`系统管理 → 数据导入`（默认「组织架构导入」）下载模板 → 在示例行下方追加一行「公司 + 部门 + 人员」→ 导入成功，组织架构树可见该公司/部门/人员；同一文件重复导入不产生重复公司/部门，人员行提示「登录账号已存在」
- [ ] **低值资产单表导入**：切到「低值资产导入」下载模板 → 追加一行（含不存在的存放位置）→ 导入后低值台账可见该物品、库存等于填写的期初库存、存放位置自动出现；重复导入库存不翻倍，且「入库管理」中没有生成单据
- [ ] **固定资产单表导入**：切到「固定资产导入」下载模板 → 追加一行（填公司/部门/使用人）→ 导入后资产台账可见该卡片、公司/部门/使用人解析正确、存放地点自动出现；重复导入同一编号只提示复用，不新增卡片
- [ ] **数据重置**：页底「危险操作」先点「清空固定资产」看预览条数与提示 → 未输入「清空」时确认按钮不可点 → 单独点「清空组织架构」时若有资产/领用单据应出现阻断提示 → 输入「清空」执行后对应台账为空、登录账号仍在（其公司/部门为空，需重新指定）→ 全量清空后「我的消息」未读归零、「操作日志」只剩清空后的新记录
- [ ] **中文显示**：资产名、用户名、品牌、预警文案等中文正常（无「鑱旀兂」类乱码）
- [ ] **折旧方案启停**：`固定资产 → 资产管理 → 折旧管理`，拨动「启用」开关 → 提示「已启用/已停用」，**刷新页面后状态保持**（验证 `BOOLEAN` 在 MySQL 下也生效）
- [ ] **领用 / 退库代申请**：`新增领用 / 新增退库` 打开后默认预填「本人 + 本部门」；先选部门、领用人下拉自动过滤该部门人员；可改选他人代申请
- [ ] **审批流**：抽查一张单据提交审批 → 审批人能看到并处理
- [ ] **盘点异常去向**：盘点清单把某行标为「异常」但不选处理去向 → 送审 400；选「转维修单」并走完审批 → 维修列表出现待审草案
- [ ] **分批保存**：盘点清单只登记一部分 → 保存成功、刷新仍在；剩余未盘时送审被拦
- [ ] **盘点报表**：计划行「报表下载」的 CSV 末尾有「差异汇总 / 合计」区块
- [ ] **借出归还退库**：已完结且未归还的借出单点「发起归还退库」→ 生成关联原借出单（`borrowDocId`）的 `DRAFT` 退库单 → 走 WF3「部门主管确认 → 仓管验收入库」→ 资产由「借出中」回仓库「空闲」、清空使用人；旧「归还登记」免审批入口返回 400，重复归还返回 409
- [ ] **维修与修毕验收**：维修单提交后资产变「维修中」，WF6 走完末环节「修毕验收」后回「使用中」
- [ ] **期初导入告警**：管理员先在系统设置指定切换日（否则拒绝期初状态直写），固定资产导入一行状态「借出中」→ 结果区出现**告警**明细（不是失败明细），资产标注「期初导入」+ 批次号
- [ ] **真实组织回归**：`npm run e2e:real-org` 全绿 → 按 `docs/e2e/sql/real-org-check.sql` 复核残留为 0、46 台资产仍全部「使用中」、`PD20261104001` 仍为草稿 → 核对报告见 `docs/e2e/real-org-verification.md`

### 盘点闭环口径（盘盈 / 盘亏 / 异常）

盘点单审批完结（`WF9`：盘点结果确认 → 差异复核 → 审计抽查）后，结论按明细自动落地：

| 差异 | 台账 | 派生单据 | 后续 |
| --- | --- | --- | --- |
| 盘盈（账外资产） | 按登记件数建账，状态 `PENDING_INBOUND`（待入库） | 每件一张入库单（`DRAFT`） | 走 WF1 入库验收（仓管 → 资产管理员）通过后转 `IDLE`（空闲）并补入库日期 |
| 盘亏 | 原资产置 `PENDING_WRITE_OFF`（待核销） | 一张处置单（`DRAFT`） | 处置审批通过后转 `DISPOSED`（已核销），台账保留记录留痕 |
| 异常（`ABNORMAL`） | 状态不变 | 按处理去向生成 1 张维修单 / 变更单（`DRAFT`）；「已说明」不生成单据 | 由管理员在「固定资产 → 资产变更」的维修 / 信息更正子签里继续走 WF6 / WF7 |

- 异常明细必须选**处理去向**（`REPAIR` 转维修单 / `CHANGE` 转变更单 / `EXPLAINED` 已说明），
  未选去向送审返回 400；前端「盘点清单」的「处理去向」列负责收集，字典 `inventory_disposal`。
- 盘盈明细必须带齐建账要素：名称、分类（**枚举码**，如 `FURNITURE`）、数量、金额、存放位置。
  前端「登记账外资产（盘盈）」弹窗负责收集；分类落中文名会被台账枚举校验拒绝（422）。
- 派生单据走独立事务：入库单 / 处置单 / 维修单 / 变更单生成失败只记 warn，不推翻盘点结论。
- **分批保存**：可先保存已登记部分、下次接着盘；送审仍由后端要求全部明细登记完毕
  （`pendingCheckCount`）且异常已选去向，不会绕过审批；盘点员进度按「已登记数 / 本人分派数」计算。
- **盘点报表**：计划行「报表下载」在 13 列明细后追加差异汇总（盘盈/盘亏/异常清单、合计、盘点单号、期间）。
- **WF9 保留角色池**：盘点单跨公司部门，「归属部门」维度不成立，是纵向审批的明确例外，见 `docs/dept-approval.md`。
- 字典与迁移：资产状态三项见 `07-inventory-closure.sql`，异常去向见 `08-inventory-disposal.sql`
  （均在 `fams-backend/sql/04-maintenance/`，幂等，root 执行）。

### 数据闭环补充（归还退库 / 三类变更 / 四类处置 / 期初导入）

| 场景 | 行为 | 入口 |
| --- | --- | --- |
| 借出归还 = 退库（WF3） | 归还不再独立成单：从 `DONE` 且未归还的借出单「发起归还退库」，生成带 `borrowDocId` 的 `DRAFT` 退库单，经「部门主管确认 → 仓管验收入库」完结；资产 `BORROWED → IDLE`、`userId=null`，借出单回写 `returned / returnBy / returnDate`；继续使用须重新派发 WF2。旧免审批 `action=return` 返回 400，重复归还 / 关联非 `DONE` 借出单返回 409 | 「固定资产 → 借出使用」列表「发起归还退库」 |
| 资产变更三类 | 调拨 `TRANSFER` / 维修 `REPAIR` / 信息更正 `CORRECTION` 共用一张变更单；维修提交即 `REPAIRING`，WF6 末环节「修毕验收」完结后回 `IN_USE`；信息更正留 `beforeSnapshot / afterSnapshot`，台账状态与使用人不变 | 「固定资产 → 资产变更」三个子签 |
| 资产处置四类 | 报废 / 变卖 / 捐赠 / 转让；变卖 / 捐赠 / 转让强制财务 R4 + 审计 R6 参与（服务端按单据 `disposeType` 判定，不采信客户端 `ctx`），报废沿用金额门槛；转让限集团内独立核算主体、出公司即出账，单据留受让方 / 凭证号 / 出账依据 | 「固定资产 → 资产处置」单据表单 |
| 期初导入状态 | 仅管理员指定的上线切换日（`SP11` / `sys.asset.legacy.cutoff`）之前可导入历史状态；未指定或已过切换日拒绝期初状态直写（硬边界）。导入「借出中/维修中/派发中/处置中」时**告警但放行**（BUG-003 口径：期初允许无单据、状态以台账为准），结果区单独列告警明细，资产写 `sourceTag=期初导入` + 批次号，**不倒补单据** | 「系统管理 → 数据导入」导入结果 |

**台账行级入口（期初数据闭环）**：固定资产列表与资产详情提供「发起业务」下拉，按资产状态与权限列出可办动作（退库 / 维修送修 / 信息更正 / 调拨 / 处置 / 借出 / 派发 / 入库验收），点击后自动切到对应页签／子签、预选资产并打开新增单据弹窗。**期初导入、无前置单据、无来源标记的 `IN_USE` 资产同样适用**：服务端只校验资产状态与审批互斥，不要求先有历史入库／派发／借出单。动作映射与单据资产下拉共用 `constants/assetActions.js` 单一真源；动态子签的 `FixedAssetDocList` 必须带 `:key` 随子签重建，否则 `useCollection` 会复用初始集合把退库单写进派发单（BUG-035）。

**使用人本人授权**（业务本义，原实现只按角色权限码拦截导致缺环）：台账 `userId` 才是资产使用人，权限码只描述角色职责。服务端 `AssetOwnerPolicy` 在权限码之外放行「本人名下资产」的四类单据——退库 / 借出 / 维修 / 信息更正（依据 `system_workflow_flows.initiator_role_id = R3`，即 WF3/WF4/WF6/WF7）；新增时强制 `creatorId` 为登录人，修改 / 删除限本人创建且新旧资产均属本人；入库 / 派发 / 调拨 / 处置仍由资产管理员办理。前端 `constants/assetActions.js` 的 `OWNER_INITIATED_DOC_KEYS` 与服务端同源，仅凭此授权登录时资产下拉只列自己名下资产。

契约与迁移：`back` / `borrow` / `dispose` / `change` 已从 8 类单据共用的动态模板拆为独立静态契约，
扩展字段只落各自那张表；迁移脚本 `fams-backend/sql/04-maintenance/13-fixed-asset-business-rules.sql`
（加列 + 索引、字典启停、WF6 / WF8 环节、期初切换日参数，幂等、单事务、root 执行）。
后端 `contract/*.json` 由 `npm run export:contract` 生成，**禁止手改**；历史迁移另见
`09-borrow-return.sql`、`10-asset-source-tag.sql`。

### 盘点终端边界（本期）

`系统管理 → 盘点终端`（`TerminalManage.vue`）目前只覆盖**设备登记、在线状态、人工异常登记**，
后端 `system-terminal-*` 也只是通用 CRUD 表：**没有**扫码录入、离线数据上传、异常回写盘点明细，
也不与盘点单 / 盘点计划关联。本期不接终端链路，盘点执行仍在「固定资产 → 盘点清单」界面完成。
若要接扫码/离线/异常回写，需单独定终端侧数据协议与冲突合并口径。

---

## 4. 测试账号清单（真实组织架构）

> 当前 MySQL / 生产形态使用的是**真实组织架构账号**，不再是 seed 中的 19 个演示账号。账号来源：`数据录入准备/org-structure-fzidt.csv` 与 `org_users` 表；登录账号为本人手机号，完整名单在「系统管理 → 用户管理」中查看。
> **不在文档、登录页或生产产物中记录明文口令与完整手机号**：初始口令由管理员单独下发并要求首登修改（S-01/S-02 整改口径）。下表账号均为脱敏展示，仅用于说明角色与范围。

### 公司层级与账号分布（2026-11-16 只读核对）

| 编码 | 公司 | 层级 | 启用部门 | 启用账号 |
|---|---|---|---:|---:|
| GS-0005 | 福州新区开发投资集团有限公司 | 一级（集团） | 0 | 0 |
| GS-0001 | 福州数据技术研究院有限公司 | 二级 | 13 | 81 |
| GS-0002 | 福州至臻医疗科技有限公司 | 三级（研究院子公司） | 5 | 11 |
| GS-0003 | 福州新视智能科技有限公司 | 三级（研究院子公司） | 5 | 4 |
| GS-0004 | 福州数源科技有限公司 | 三级（研究院子公司） | 6 | 42 |

> 合计 138 个启用账号、29 个启用部门。集团层暂无账号，集团视角由 `admin` 或显式授权账号使用；公司层级由「公司管理 → 上级公司」维护。

### 代表测试账号（脱敏）

| 公司 | 姓名 | 登录账号 | 角色 | 部门 | 生效数据范围 |
|---|---|---|---|---|---|
| 研究院 | 系统管理员 | `admin` | R1 + R2 | — | ALL |
| 研究院 | 郭晓雅 | `185****9119` | R7 + 领导班子 | 公司领导 | ALL |
| 研究院 | 程乔楠 | `159****8864` | R5 | 综合管理部（党群工作部） | DEPT |
| 研究院 | 石顺中 | `186****6605` | R5 | 产品研发一部 | DEPT |
| 研究院 | 田有隆 | `136****0487` | R5 | 产品研发一部 | DEPT |
| 研究院 | 陈学知 | `130****4128` | R3 | 产品研发一部 | DEPT_ONLY |
| 研究院 | 李弥贤 | `135****1971` | R4 | 财务资金部 | COMPANY |
| 研究院 | 陈铃 | `181****8615` | R3 + R8 + R2 | 综合管理部（党群工作部） | COMPANY |
| 研究院 | 陈容源 | `157****1336` | R3 + R6 | 综合管理部（党群工作部） | ALL |
| 至臻 | 陈妍 | `182****5689` | R4 | 财务资金部 | COMPANY |
| 至臻 | 葛封才 | `189****8376` | R5 | 市场营销部 | DEPT |
| 至臻 | 何领朝 | `132****3891` | R3 | 产品研发部 | DEPT_ONLY |
| 新视 | 付云杰 | `177****9091` | R5 | 研发部 | DEPT |
| 新视 | 陈由至 | `137****8257` | R3 | 研发部 | DEPT_ONLY |
| 数源 | 林佳怡 | `158****1163` | R3 | 数据运营中心 | DEPT_ONLY |
| 数源 | 陈晓雯 | `136****7797` | R3 | 人事行政部 | DEPT_ONLY |

> 多角色按「最宽松」生效（如 `R3+R6` 取 `ALL`，`R3+R8+R2` 取 `COMPANY`）；`R7` 角色当前为 `DISABLED`，领导班子账号通过 `ROLE_LEADERSHIP` 生效，详见第 5 节。
> 当前生产库停用账号为 **0**；需验证「停用账号登录失败」时，在「用户管理」临时停用一个测试账号，验证后恢复。
> 2026-11-16 已点测：研究院、新视、至臻账号登录正常，顶栏显示的公司名与账号所属公司一致。

---

## 5. 权限码说明

权限体系分两层：

- **菜单/路由级**：左侧菜单与路由用 `meta.permission` 控制可见性（如 `fa:view` 控制「资产管理」菜单）。
- **按钮/操作级**：页面内操作按钮用 `v-if="can('xxx')"` 控制（如 `fa:depreciation` 控制折旧管理编辑按钮）。

权限码在 `fams-frontend/src/config/permissions.js` 的 `PERMISSION_TREE` 中定义，角色在「组织架构 → 角色管理」勾选叶子节点即生效。

### 权限码总表（模块 → 码 → 说明）

| 模块 | 权限码 | 说明 |
|---|---|---|
| 工作台 | `wm:view` | 工作台访问 |
| | `wm:todo` | 我的待办 |
| | `wm:alert` | 预警中心 |
| | `wm:overview` | 概览看板 |
| | `wm:message` | 我的消息 |
| 固定资产 | `fa:view` | 资产台账 / 基础设置查看 |
| | `fa:add` | 资产新增 |
| | `fa:edit` | 资产编辑 |
| | `fa:delete` | 资产删除 |
| | `fa:export` | 台账导出 |
| | `fa:inbound` | 入库 / 验收 |
| | `fa:dispatch` | 派发 / 退库 |
| | `fa:borrow` | 借出使用 |
| | `fa:change` | 资产变更 |
| | `fa:dispose` | 资产处置 |
| | `fa:inventory` | 资产盘点 |
| | `fa:depreciation` | 折旧管理 |
| | `fa:report` | 资产报表 |
| 低值资产 | `lv:view` | 库存台账 / 基础设置查看 |
| | `lv:edit` | 物品维护 |
| | `lv:export` | 台账导出 |
| | `lv:inbound` | 入库办理 |
| | `lv:requisition` | 领用办理 |
| | `lv:return` | 退库办理 |
| | `lv:report` | 资产报表 |
| 组织架构 | `org:company` | 公司管理 |
| | `org:dept` | 部门管理 |
| | `org:user` | 用户管理 |
| | `org:role` | 角色管理 |
| 系统管理 | `sys:dict` | 数据字典 |
| | `sys:log` | 操作日志 |
| | `sys:workflow` | 流程配置 |
| | `sys:params` | 系统参数 |
| | `sys:message` | 消息中心 |
| | `sys:template` | 消息模板 |
| | `sys:terminal` | 盘点终端 |

### 角色 → 关键权限映射（与生产库 `org_roles` 对齐，2026-11-16 核对）

| 角色 | 编码 · 状态 | 组织范围 | 数据范围 | 职责摘要（具体权限码以 `org_roles.permissions` 为准） |
|---|---|---|---|---|
| R1 系统管理员 | `ROLE_ADMIN` / 启用（1 人） | GROUP | ALL | 全部模块与系统配置 |
| R2 资产管理员 | `ROLE_ASSET` / 启用（3 人，含 `admin` 兼任） | COMPANY | COMPANY | 资产台账维护、出入库办理（**无删除**） |
| R3 资产使用人 | `ROLE_USER` / 启用（106 人） | DEPT | DEPT_ONLY | 台账查看、借出/变更/报修发起、低值领用退库（**无低值编辑**） |
| R4 财务管理员 | `ROLE_FINANCE` / 启用（4 人） | COMPANY | COMPANY | 财务复核、折旧与报表、操作日志 |
| R5 部门主管 | `ROLE_LEADER` / 启用（21 人） | DEPT | DEPT | 部门审批与查看（**无 `fa:add` / `fa:edit`**） |
| R6 审计员 | `ROLE_AUDITOR` / 启用（1 人） | GROUP | ALL | 审计只读、盘点「审计抽查确认」 |
| R7 分管副总 | `ROLE_VP` / **停用**（10 人仍挂该角色） | GROUP | ALL | 停用角色不再授权；审批由领导班子角色承接 |
| R8 仓管员 | `ROLE_WAREHOUSE` / 启用（2 人） | COMPANY | COMPANY | 仓管出入库办理、低值台账查看 |
| 领导班子 | `ROLE_LEADERSHIP` / 启用（7 人） | COMPANY | ALL | 工作台待办、各类报表查看与导出 |

> 人数按 `org_users.role_ids` 包含统计，含多角色账号，因此各角色人数之和大于账号总数。
> **权限码不在文档中罗列**：2026-11-16 核对生产库发现旧文档写「R5 有 `fa:edit`」与实际不符（R5 无 `fa:add` / `fa:edit`），已改为职责摘要；具体权限码以「角色管理」页配置为准。
> **数据范围**：`ALL`=全集团可见；`COMPANY`=本公司及以下（D1 起按公司层级展开）；`DEPT`=本部门及子部门；`DEPT_ONLY`=仅本人名下资产与本人经办单据。多角色取最宽松值。
> **当前状态（2026-11-16，D1 改造中）**：行级过滤已由 `RowScopeGuard` 收敛为统一断言，覆盖 list/page/get 与全部写入路径；菜单/按钮权限与行级范围同时受控。第 7 节实现口径与验收表在 D1 门禁 1 放行前仍按「目标行为」看待，详见 `docs/group-multicompany-plan.md`。

---

## 6. 账号 / 权限测试用例

部署或改动权限逻辑后，按下列矩阵抽样验证（H2 与 MySQL 通用）：

| 测试账号（角色 / 范围 / 公司） | 登录后预期 | 关键验证点 |
|---|---|---|
| `admin`（R1+R2 / ALL / 研究院） | 左侧菜单全开，含「系统管理」全部项 | 折旧方案开关可改并持久化；可维护角色权限 |
| 陈铃（R3+R8+R2 / COMPANY / 研究院） | 资产管理 + 低值出入库 | 看不到「系统管理」菜单；多角色按 COMPANY 生效 |
| 李弥贤（R4 / COMPANY / 研究院） | 「折旧管理 / 资产报表 / 操作日志」等财务相关 | 无 `fa:add`，「新增资产」按钮不可见 |
| 陈学知（R3 / DEPT_ONLY / 研究院·产品研发一部） | 固定资产台账查看 + 低值领用/退库 | 新增领用默认预填本人；可改选他人代申请；左侧无财务/系统菜单 |
| 程乔楠 / 石顺中（R5 / DEPT / 研究院） | 本部门资产编辑、派发、盘点 | 数据范围限定本部门（D1 起含子部门）；可见「预警中心」 |
| 陈容源（R3+R6 / ALL / 研究院） | 全部只读 | 新增/编辑/删除按钮均隐藏；可见「概览看板」 |
| 郭晓雅（R7+领导班子 / ALL / 研究院） | 处置与大额审批相关 | `R7` 角色停用不影响领导班子审批链 |
| 至臻 陈妍（R4 / COMPANY / 至臻） | 顶栏显示「福州至臻医疗科技有限公司」 | 台账只见至臻数据；公司名与账号归属一致 |
| 新视 付云杰（R5 / DEPT / 新视） | 顶栏显示「福州新视智能科技有限公司」 | 只看本部门数据 |
| 停用账号验证 | **登录失败** | 在「用户管理」临时停用一个测试账号，提示「账号已停用」，验证后恢复（当前库无停用账号） |
| 用陈学知测试代申请 | 改「领用部门」→ 领用人下拉自动过滤该部门人员 | 选非本部门的人被阻断；换部门后已选人清空 |

> 提示：第 3 节「冒烟回归清单」中的「领用 / 退库代申请」可用陈学知账号走通；「折旧方案启停」可用 `admin` 或李弥贤走通。完整账号见「系统管理 → 用户管理」，口令由管理员单独下发。

---

## 7. 数据范围过滤（跨公司 / 跨部门）—— 已实现

> **结论（2026-11-02，2026-11-09 修订）**：行级隔离已落地。`UserPrincipal` 携带 `dataScope`（多角色取最宽松：`ALL > COMPANY > DEPT > DEPT_ONLY > SELF`），`GenericService.list/page` 对业务集合强制注入过滤条件，并覆盖调用方传入的同名字段（无法用 query 参数绕过）。

### 实现口径

- `SELF` → `create_by = 当前登录账号`；`DEPT` → `dept_id = 本人部门`（看本部门全部）；`DEPT_ONLY` → 固定资产按 `user_id = 本人`、单据按 `creator_id = 本人`（只看本人）；`COMPANY` → `company_id = 本人公司`；`ALL` / 未配置 → 不过滤。
- 三层可见范围：**领导班子** `ALL`（看全部）、**部门主管** `DEPT`（看本部门全部）、**资产使用人** `DEPT_ONLY`（看本人）；固定资产与低值资产的台账/单据/报表统计统一适用。
- 固定资产报表「部门统计」「使用人统计」、低值资产报表「部门领用统计」「使用人领用统计」都支持点击行下钻明细；明细取自同一批已被后端过滤的数据，因此不同角色看到的下钻明细自动与其数据范围一致，无需前端二次判断。
- 受约束集合：`fixed-assets`、`fixed-asset-doc-lists-*`、`low-value-items`、`low-value-inbound` / `low-value-requisition` / `low-value-return`。
- **降级规则**：集合缺少对应列时（如单据没有 `deptId`）不做过滤，而不是退化为 `createBy`——否则审批人会把「本部门可见」误收紧成「只看自己创建」，工作台待办会变空（P3-14 回归时暴露）。`low-value-items` 是物品目录主数据、无归属列，个人仍可查看（否则连领用物品都选不到），但入库/领用/退库单据只看本人经办。
- 已知边界：`DEPT` 按 `deptId` 精确匹配，不含子部门（当前部门树两层以内）；`get/{id}` 详情接口未做范围校验；跨公司隔离需真实多公司数据再验证。

> **改造中（2026-11-16）**：集团化多公司四阶段计划（D1~D4）已启动，目标是统一行级断言、按公司层级展开可见范围、覆盖 `get` 与全部写入路径；详见 `docs/group-multicompany-plan.md` 与 `docs/qa/stage-gates.md`。**本节结论在 D1 门禁 1 通过前仍然有效，不得据此宣称跨公司隔离已实现**；门禁通过后再同步修订本节实现口径、预期行为与验收表执行状态。

### 预期行为

| 数据范围 | 含义 | 过滤字段 |
|---|---|---|
| `ALL` / `GROUP` | 全部可见 | 不过滤 |
| `COMPANY` | 仅本公司 | `company_id` |
| `DEPT` | 本人所在部门全部 | `dept_id` |
| `DEPT_ONLY` | 仅本人名下 / 本人经办 | 固定资产 `user_id`、单据 `creator_id` |

### 验收测试用例（实现后据此回归）

| 测试账号（角色 / 范围 / 所属） | 操作 | 预期结果 |
|---|---|---|
| 陈铃（R2+R8+R3 / COMPANY / 研究院） | 资产管理台账 | 只看到研究院及其下级公司资产，看不到未授权公司数据 |
| 陈学知（R3 / DEPT_ONLY / 研究院·产品研发一部） | 固定资产台账、部门统计下钻 | 只看到本人名下资产；同部门他人资产不可见 |
| 程乔楠（R5 / DEPT / 研究院·综合管理部） | 固定资产台账、部门统计下钻 | 看本部门及子部门全部，跨部门不可见 |
| 领导班子（ROLE_LEADERSHIP / ALL / 研究院） | 两类报表 + 下钻明细 | 全部部门、全部使用人的统计与明细可见 |
| `admin`（R1 / ALL / 研究院） | 任意台账 + 导出 | 全公司全部门可见、可导出 |
| 陈容源（R3+R6 / ALL / 研究院） | 资产报表导出 | 全量数据可导出 |
| 至臻 陈妍（R4 / COMPANY / 至臻） | 登录 + 台账 | 顶栏公司名为至臻；看不到研究院 / 新视 / 数源数据 |
| 新视 付云杰（R5 / DEPT / 新视） | 登录 + 台账 | 顶栏公司名为新视；只看本部门数据 |
| 数源 林佳怡（R3 / DEPT_ONLY / 数源） | 登录 + 台账 | 顶栏公司名为数源；只看本人名下资产 |

> 以上用例即多公司隔离的目标行为。2026-11-16 已点测研究院、新视、至臻账号登录与公司名显示正常；其余条目（按 id 越权 403、跨公司数据不可见、下钻与导出）在 D1 门禁 1 放行前仍需补验收，记录见 `docs/qa/stage-gates.md`。

---

## 8. 生产部署（本机企业级形态）

> 把系统跑成「类生产」形态：后端打 jar（`prod` profile）+ 前端静态化 + nginx 做 HTTPS 反向代理。与第 1 节的 dev 联调（H2 / vite dev）区分开。本机单公司演示可用；真正的多公司、等保、备份、审计见第 7 节与后续规划。

### 拓扑

```
浏览器 https://localhost
        │
        ▼
   nginx (:443, HTTPS)  ── /api 反代 ──▶  后端 jar (:8080, prod profile)
        │
        └── 静态托管前端 dist/
后端 jar(prod)  ──▶  MySQL(fams)，专用账号 fams@127.0.0.1（仅授权 fams.*）
```

### 凭据（部署时请改掉默认值）

| 项 | 默认值 | 说明 |
|---|---|---|
| 应用登录口令 | 不写入仓库 | 真实账号初始口令由管理员单独下发并强制首登修改；`admin` 引导口令取自 `fams.security.bootstrap-password`；登录页不再公示账号与口令 |
| 数据库账号 | `fams` @ `127.0.0.1` | 仅授权 `fams.*` 的 DML，最小权限（`root@127.0.0.1` 已收回） |
| 数据库口令 | 不写入仓库 | prod 由 `start-prod.ps1` 从 `deploy/.secrets/db-password`（git 忽略）注入 `DB_PASSWORD`，`application-prod.yml` 仅保留占位符；dev 默认值见 `application-dev.yml` |
| MySQL 管理员（仅 DDL） | 不写入仓库 | 本机 `root@localhost`，口令由密码管理器 / `MYSQL_ADMIN_PWD` 提供；生产换专属 DBA 账号 |
| JWT 密钥 | 不写入仓库 | 由 `start-prod.ps1` 生成到 `deploy/.secrets/jwt-secret`（git 忽略）并经环境变量 `JWT_SECRET` 注入；HS256 要求 ≥32 字符 |

### 一键启动 / 停止

- `start-prod.bat`：自动确保 `MySQL80` 服务运行 → 启动后端 jar（`prod`）→ 启动 nginx（HTTPS）。
- `stop-prod.bat`：停 nginx + 后端 jar。
- **首次部署前置**：先按第 2 节建好 `fams` 库（脚本不会自动建库）。
- 桌面点测走 `http://localhost/`（80 端口明文入口，保持不变）。
- 手机扫码盘点必须走 `https://<本机内网IP>/`：`getUserMedia` 只在安全上下文可用。
  证书由 `scripts/gen-lan-cert.cjs <内网IP>` 生成，443 server 使用完整链 `deploy/certs/lan-chain.crt`（叶子 + CA）+ `lan-server.key`（SAN = 内网 IP + `localhost` + `127.0.0.1`），签发者是本地 CA `fams-ca.crt`。
  手机先用 `http://<本机内网IP>/fams-ca.crt` 下载并在系统里**安装且信任**该根证书（iOS 还需在「设置 → 通用 → 关于本机 → 证书信任设置」打开完全信任），之后地址栏应显示安全锁、摄像头才可用。正式对外前仍须换 CA 签发证书。
- 换内网 IP 时重跑 `node scripts/gen-lan-cert.cjs <新IP>` 并重启 nginx；脚本依赖 `node-forge`，首次使用先执行 `npm install --prefix scripts/.cert-tools --no-save node-forge`（本机 Node 不在 PATH 时需用 `.workbuddy` 预装路径）。`deploy/certs/*.key` 与 `scripts/.cert-tools/` 已加入 `.gitignore`，私钥绝不入库。

### 构建与关键目录

- 前端：`fams-frontend` 下 `.env.development`（dev 直连 8080）/ `.env.production`（`/api` 同源走 nginx）；`npm run build` 产物在 `dist/`。
- 后端：统一用根目录 `build-prod.ps1` 构建（**先跑全量测试，通过后才产出 jar**），产物 `fams-backend/target/fams-backend-1.0.0-SNAPSHOT.jar`；`prod` profile 在 `application-prod.yml`（外部化 `JWT_SECRET`、CORS 收紧到 `https://localhost`、关 `sql.init`）。**禁止 `mvn package -DskipTests`**：历史上正是它把 9 个测试类的红灯藏了很久（详见第 9 节）。改了 `application-prod.yml` 后必须重新构建（jar 在构建时把配置打进去）。
- nginx：`deploy/nginx/conf/nginx.conf`；桌面 80 明文入口 + 手机 443 HTTPS 入口并存，不做跳转。
  现用证书 `deploy/certs/lan-chain.crt`（**完整链 = 叶子 `lan-server.crt` + CA `fams-ca.crt`**）+ `lan-server.key`（自签，SAN = 内网 IP + `localhost` + `127.0.0.1`，由 `fams-ca.crt` 签发，服务器证书有效期 365 天）。**必须发完整链**：只发叶子证书时 Android 会判定链不完整，即使装了 CA 地址栏仍红叉。`gen-lan-cert.cjs` 已自动生成 `lan-chain.crt`。仓库里原有的 `localhost.crt` / `localhost.key` 是历史遗留，已不再被 nginx 引用。

### 扫码盘点（手机）

- 入口：固定资产 → 资产盘点 → 盘点单列表 →「扫码盘点」，或直接访问 `https://<内网IP>/scan`（需 `fa:inventory` 权限）。
- 只有**草稿 / 已驳回**且分派给当前账号的盘点单可扫码登记；审批中与已完结的明细只读。系统管理员 R1 走维护通道可盘任意未送审单据。
- 点一次「开始盘点」后摄像头常驻，识别到标签即逐条提交，直到「结束盘点」；同一标签停在镜头前不会重复上报。
- 二维码内容升级为短码 `FAMS|1|<资产编号>`（`FixedAssetManagement.vue` 的下载/详情二维码已统一），解码兼容旧版 5 行纯文本标签与扫码枪输入的 URL。历史标签无需重印。
- 后端 `POST /api/inventory-scan/{docId}/record` 按 `assetNo` 只改一条明细，携带 `version` 走乐观锁、`clientScanId` 保证幂等，多人扫同一单不会互相覆盖；盘盈/盘亏/异常原因与异常去向的校验与「盘点清单」保存同源。
- 无摄像头或权限被拒时，页面保留「扫码枪 / 手动输入」入口，回车提交、不跳页可连续录。

#### 手机首次配置清单（安卓实战踩通，2026-11-19）

摄像头扫码的前置条件是「安全上下文 + 信任自签 CA + 浏览器摄像头权限」，三缺一不可。团队其他手机首次使用按下面顺序做一遍：

1. **进引导页**：盘点单列表点「扫码盘点」，http 下会自动进 `/cert-guide`（含证书下载按钮与自动检测）。不要在地址栏手输证书地址。
2. **装 CA 证书**：点引导页的下载按钮拿到 `fams-ca.crt`，打开安装时类型必须选 **「CA 证书」**；不要选「VPN 和应用用户证书」或「WLAN 证书」。
   - 注意：装好后系统「设置 → 安全 → 用户凭据」里会显示 `fams local ca`、标注「用于 VPN 和应用」并带 `user:` 前缀——**这是 Android 对用户 CA 的统一显示，不代表装错**，点进详情显示「包含 1 个 CA 证书」即正确。
3. **重启手机**（关键）：Flyme 等国产 ROM 装完 CA 后**必须重启**才会真正信任，否则地址栏仍红叉。重启后打开 `https://<内网IP>/`，地址栏红叉变成锁/无警告才算证书生效。
4. **浏览器允许摄像头**：Chrome → 设置 → 网站设置 → 摄像头 → 把 `https://<内网IP>` 设为「允许」。若授权弹窗被系统的「气泡 / 叠加层」拦截（Flyme 提示"网站无法请求您授权，请关闭气泡或叠加层"），先划掉所有通知、关闭悬浮球，再直接到设置里手动授权。
5. 回到扫码页点「开始盘点」，出现取景框和绿色「正在连续识别」即全部打通。

排障备忘：
- 装了 CA 仍是红叉 → ① 确认服务器发的是完整链 `lan-chain.crt`（可用 `tls.connect` 检查链长应为 2）；② 确认手机时间是当天（时间偏差会导致证书校验失败）；③ 重启手机。
- 地址栏 https 无红叉但点开始报"权限被拒绝" → 走第 4 步手动授权，与证书无关。
- `chrome://net-internals/#hsts` 在手机 Chrome 上通常打不开，**不要用它清 HSTS**；改清浏览数据 + 重启浏览器。
- 实在过不了证书这关（个别 ROM 完全不认用户 CA）→ 直接用页面底部「扫码枪 / 手动输入」，回车提交、不跳页可连续录，功能等价。
- 换内网 IP 后证书要重签、手机要重装新 CA 并重启。

### dev 联调 vs 生产形态

| 维度 | dev 联调 | 生产形态 |
|---|---|---|
| 后端 | `mvn spring-boot:run`（h2 / dev profile） | `java -jar`（prod profile） |
| 前端 | `npm run dev`（vite :5174） | `npm run build` 静态化由 nginx 托管 |
| 数据库 | H2 内存 / MySQL（专用 fams 账号） | MySQL（专用 fams 账号） |
| 协议 | http | http（桌面）+ https（手机扫码，自签证书） |
| 启动脚本 | `start-dev.bat` / `start-dev-mysql.bat` | `start-prod.bat` |

> 本机生产形态已端到端冒烟通过（HTTPS 登录、中文无乱码、折旧方案启停持久化、领用默认本人+部门过滤代申请、前端资源加载）。数据范围隔离已于 2026-11-02 落地（见第 7 节）。后续未覆盖项（按落地顺序）：审批协作（加签/转办/抄送，见 `docs/e2e/test-plan-p1-p5.md` 的 P3-D3）、折旧合规口径、审计日志。

---

## 9. 测试体系与发布门禁

### 分层现状

| 层次 | 位置 | 数量 | 说明 |
|---|---|---|---|
| 接口/集成测试 | `fams-backend/src/test/java/com/fams/p0..p23`、`engine` 等 | 266 用例 | `@SpringBootTest + MockMvc + H2`，覆盖骨架、鉴权、通用引擎、审批、低值库存、折旧、系统管理、口令安全、**盘点闭环**与数据导入 |
| 前端单元测试 | `fams-frontend/*.test.mjs` | 5 组 | 自研 runner（`npm run test`），验证 auth / 审批 / 低值 / 工作台 / 组织树的 store 与数据层 |
| E2E 端到端 | `tests/e2e/*.spec.ts` | 24 个 spec / 209 用例 | Playwright Test Runner，针对真实生产栈 `https://localhost` 验证关键点击流；按项目规约日常不跑、由用户手动点测；盘点专项见 `docs/e2e/test-plan-p1-p5.md` 第 8 节 |
| 覆盖率度量 | jacoco | 整体行覆盖 76.39% | `bundle` ≥ 75%、`security` ≥ 70%、`engine` ≥ 78% 才允许构建通过（当前 76.39% / 78.06% / 83.18%） |

> 关于快照测试：本系统**不引入** UI/响应快照。Element Plus 表格 + 中文数据 + 时间戳会让快照频繁抖动、维护成本高；
> 真正需要防的是业务规则回归（口令加密、响应脱敏、权限码、库存/状态流转），这些用行为断言更可靠。

### 怎么跑

```bash
# 1) 后端接口/集成测试（含覆盖率门禁）
cd fams-backend && mvn test

# 2) 前端单元测试
cd fams-frontend && npm run test

# 3) E2E（需生产栈在跑：start-prod.ps1）
npm run e2e                      # 根目录下
npm run e2e -- --headed          # 需要看界面时
npm run e2e:report               # 查看 HTML 报告
npm run e2e:p10                  # 只跑盘点专项（tests/e2e/18-inventory-flow.spec.ts）
npm run e2e:real-org             # 真实组织回归（tests/e2e/19-real-org-flow.spec.ts，8 部门真人审批链）
npm run e2e:perm-audit           # 全角色权限审计（tests/e2e/20-role-permission-audit.spec.ts，6 条，生产库 org_roles 逐项比对 + 真账号界面复核）
npm run e2e:approval-feedback    # 审批反馈专项（tests/e2e/21-approval-feedback.spec.ts，9 条，真账号验六动作、按钮矩阵、库存幂等与界面状态一致性）
```

E2E 可通过环境变量切换目标，便于在 CI 的非 nginx 环境下运行：

```bash
E2E_BASE_URL=http://localhost:5174 npm run test:e2e   # 走 vite dev（/api 由 vite 代理）
E2E_CHANNEL=msedge npm run test:e2e                   # 本机未下载 chromium 时复用 Edge/Chrome
```

### 夜间数据形态回归（生产库只读副本）

```powershell
# 前置：build-prod.ps1 已产出 jar 与 dist；mysql/mysqldump 可用
$env:MYSQL_ADMIN_PWD='******'   # 不设则用本机默认管理员口令；应用账号只有 DML，建副本库必须管理员
npm run e2e:nightly             # 克隆 fams -> fams_nightly，起 18080/4173，跑 L4，自动停栈
```

- **不碰生产库**：`mysqldump --single-transaction` 只读快照，回归产生的数据全部落在 `fams_nightly`；生产栈（80/8080）保持在线。
- **覆盖**：12 权限矩阵、13 主操作巡检、14 人设旅程、16 期初台账闭环，共 22 条。
- **产出**：`e2e-artifacts/nightly/<runId>/report.md`（失败数、flaky、未预期 4xx、权限矩阵覆盖率、角色旅程覆盖率、逃逸缺陷回灌率），同目录留有 `playwright.json` 原始结果与快照。
- **无人值守**：用 Windows 计划任务每天触发，失败时脚本退出码非 0，可在任务历史里直接看到。

```powershell
schtasks /Create /TN "FAMS-Nightly-E2E" /SC DAILY /ST 02:30 ^
  /TR "powershell -ExecutionPolicy Bypass -File F:\work\EAM-FAMS\scripts\e2e\nightly-clone.ps1"
```

### 门禁规则

- **`build-prod.ps1` 是唯一发布构建入口**：后端 `mvn clean package`（跑测试，不过不产 jar）→ 前端 `npm run test` → `npm run build`，任何一环失败即中止。
- **禁止 `-DskipTests`**：第 1 阶段改掉种子弱口令后，9 个测试类（50 个用例）全部变红，因为长期用 `-DskipTests` 打包而无人发现。恢复跑测试后顺手揪出两个真实缺陷：
  1. 通用引擎 `create` 对 `org-users` 的口令未走 `PasswordPolicy` + BCrypt → **新增用户口令明文落库**；
  2. 对外响应剔除 `password` 后，`DataInitializer` 靠 `list()` 读口令迁移的逻辑被饿死 → **全新部署口令保持明文且无法登录**。
  这两类问题如今由 `P7PasswordSecurityTest` 专门守卫。
- **CI**：`.github/workflows/ci.yml`，三条 job 串行把关——后端测试+覆盖率、前端测试+构建、Playwright E2E。
- **口令只允许一处定义**：后端测试用 `com.fams.TestAccounts`（对齐 `db/seed.sql`），E2E 用 `E2E_PASSWORD` 环境变量，避免再次出现"改了种子忘了改测试"。
- **缺陷必须回灌**：手工发现的缺陷当天登记到 `docs/qa/escaped-defects.md`，并补一条 `[BUG-xxx]` 用例（真实角色 + 完整 UI 路径 + 负向断言）。只修代码不写用例视为未完成。
- **默认拒绝**：E2E 的 `installGuards` 不再接受整页 403 放行；确有预期的 4xx 必须精确到「方法 + URL」并写明原因。

### 踩过的坑（写用例时注意）

- token 存在 **`sessionStorage`**，`storageState` 无法跨 context 还原，所以 E2E 每个用例都在 `beforeEach` 里真实 UI 登录。
- Element Plus 的 `el-select` 选中值渲染在 `span`，`inputValue()` 恒为空，必须读 `.el-select` 的 `innerText`。
- 登录按钮文案是「登 录」（中间有空格），用正则 `/登\s*录/`。
- E2E 不要开 `video`（依赖 ffmpeg 二进制），用 `trace` + 失败截图足够。
- 折旧启停是写操作，`smoke.spec.ts` 的 `afterAll` 强制校验必须还原到原始状态，杜绝测试数据残留。

### CI E2E 拓扑的坑（第一次 CI 跑挂后定位的四个）

CI 的 E2E 不用 nginx/MySQL：后端 `h2` profile + 前端 vite dev（`/api` 同源代理），Playwright 打 `http://localhost:5174`。第一次上线时 E2E job 挂了（3m10s），排查出四个独立问题，都已修复并写死在 workflow 里：

1. **后端必须用 `h2` profile**，不要用 `test` profile + `-Dspring-boot.run.useTestClasspath=true` —— 后者在 CI 下不生效，导致 H2 没有 schema/seed（空库），启动即 `Table "ORG_USERS" not found`，健康检查卡满 180s 超时（这正是 3m10s 的来源）。`application-h2.yml` 在主资源里，自动建表灌种子，源码/jar 启动都可用。
2. **经 vite 代理后，后端看到的是跨域请求**：浏览器 `Origin: http://localhost:5174`、但代理把 Host 改成 `127.0.0.1:8080`，后端按跨域处理；若 CORS 不放行该 Origin，登录接口直接 403。`application-h2.yml` 已放行 `localhost:5174` 与 `127.0.0.1:5174`。因此 vite 不要绑 `127.0.0.1`（会制造 Origin 不匹配）。
3. **vite 加 `--port 5174 --strictPort`**：端口被占时 vite 默认会静默换端口（日志里 "Port 5174 is in use, trying another one"），等待循环就会白等；strictPort 让它直接失败，日志立刻可见。
4. **`login()` 必须直接 `goto('/login')`**：走 `/` 会经历 SPA 客户端重定向，瞬间 `isVisible()` 判定会误判为未登录而跳过填表，所有用例 31s 超时。

另外两条断言层面的经验：dev 模式浏览器自动请求 `favicon.ico` 缺失会报控制台错误（prod/nginx 不报），`afterEach` 需过滤 `Failed to load resource` 且不含 `/api/` 的消息；种子里存在**没有在职成员的部门**，切换过去后 `el-select` 显示「无数据」是合法状态，断言必须兼容（优先选有成员的部门来验证过滤语义）。

## 目录结构

```
EAM-FAMS/
├── start-dev.bat / start-dev.ps1   # 一键启动（H2 联调）
├── stop-dev.bat                    # 停止服务
├── docs/                           # 部署手册 deployment.md、e2e 测试文档
├── fams-backend/
│   ├── src/main/resources/
│   │   ├── db/                     # H2 联调用 schema.sql + seed.sql
│   │   ├── sql/                    # 生产用 SQL：01-schema / 02-seed / 03-demo
│   │   ├── application-h2.yml      # H2 profile（sql.init.mode=always, encoding=utf-8）
│   │   ├── application-dev.yml     # MySQL profile（sql.init.mode=never）
│   │   └── application.yml         # 默认 profile 切换开关
└── fams-frontend/                  # Vue3 + Vite
```

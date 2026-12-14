# CodeBuddy 智能体使用说明（EAM-FAMS）

本文说明本项目里「工作模式」「智能体」「规则/技能」的区别，以及如何用它们完成日常开发。

## 1. 先分清三层概念

| 层 | 名称 | 作用 | 本项目位置 |
|---|---|---|---|
| 主对话工作模式 | 标准 / 计划 / 仅回答 | 决定这一轮对话 AI 能改文件、先规划还是只回答 | 输入框底部模式选择器 |
| CLI / Web UI 主 Agent | 标准 `cli` / PTC / 极简 / 创造 | PTC 用 JavaScript 在沙箱里批量编排工具调用，适合多步骤、确定性的批量任务 | `codebuddy --agent ptc` 或 Web UI 模式 chip |
| 自定义智能体 | `agentic` 子代理 / `manual` 手动智能体 | 把一类任务交给专门助手，或让当前对话持续扮演某个专业角色 | `.codebuddy/agents/`、`.codebuddy/manual-agents/` |
| 长期约束与流程 | Rules / Skills | Rules 约束行为，Skills 复用流程与资料 | `.codebuddy/rules/`、`skills/contract-driven-enterprise-app/` |

关键区别：

- **agentic 子代理**：由主 Agent 委派一件事，独立完成并返回结果，主对话保留最终结论。适合「审一遍契约」。
- **manual 手动智能体**：你在模式选择器里选中它，整个对话都按这个角色走。适合「持续帮我厘清需求」。
- agentic 子代理通常**不继承主对话完整历史**，交接时要重写关键约束，不能只说「按刚才的要求」。

每个自定义智能体还有一个**调用方式**设置，决定它怎么被启用，这一点很重要：

- **手动指定**：会出现在输入框底部的智能体选择器里（「标准 / 计划 / 仅回答 / PTC」下面那个列表），需要你主动点选才生效。本项目的 `requirements-advisor` 就是手动指定，所以能在对话框里被选中。
- **自动**：不出现在选择器里，由主对话根据 Description 判断，在对话过程中自动委派处理。

因此，某个智能体在选择器里找不到时，先检查它是不是被设成了「自动」；「自动」的智能体不在对话框里出现，但仍可在对话中被调用。

## 2. 本项目已配置的智能体

| 名称 | 模式 | 文件 | 什么时候用 |
|---|---|---|---|
| `contract-guard` | `agentic` | `.codebuddy/agents/contract-guard.md` | 改字段/枚举/权限码后、导出契约前、重建前，检查真源与产物是否漂移 |
| `domain-auditor` | `agentic` | `.codebuddy/agents/domain-auditor.md` | 改审批链、状态机、库存、盘点、派生单据时，检查是否符合已裁决口径 |
| `requirements-advisor` | `manual` | `.codebuddy/manual-agents/requirements-advisor.md` | 需求还模糊时，持续澄清目标用户、场景、边界与验收标准 |

配套的长期约束：

- `.codebuddy/rules/core-invariants.md`：每次对话都加载的核心不变量。
- `.codebuddy/rules/quality-gates.md`：测试、构建、发布、编码约定，按需加载。
- `skills/contract-driven-enterprise-app/SKILL.md`：项目开发规约与踩坑清单。

新增或修改规则、智能体文件后，**要新开对话**才会生效。

## 3. 怎么选：决策表

| 你的处境 | 用什么 |
|---|---|
| 改一个字段、修一个明确报错 | 标准模式，直接做 |
| 跨文件、新功能、方向还没想清楚、返工成本高 | 计划模式：先调研出计划，确认后再执行 |
| 只想问原理、排错思路、方案对比 | 仅回答模式 |
| 批量扫描几十个文件、日志过滤、多源汇总，步骤确定且中间结果很大 | PTC（CLI / Web UI），让程序批量调工具，只回传摘要 |
| 怀疑契约产物被手改，或导出前想核对 | 点名 `contract-guard` 子代理 |
| 改审批/库存/状态机/盘点，担心口径跑偏 | 点名 `domain-auditor` 子代理 |
| 需求还在讨论，不想直接落代码 | 选中 `requirements-advisor` 手动智能体 |
| 全员都要遵守的红线 | 写进 `.codebuddy/rules/`，不要只放在某次对话里 |
| 一套固定流程反复用 | 封装成 Skill |

一句话判断：**中间结果必须让模型看到吗？** 不必 → PTC；必须 → 标准。方向不确定 → 计划；只要答案 → 仅回答。

## 4. 调用方法与模板

### 4.1 agentic 子代理：在主对话里点名

主对话先选「标准」模式，然后明确点名，并说清四件事：**检查什么、重点是什么、不能做什么、返回什么**。

契约审查：

```text
请用 contract-guard 子代理检查这次新增字段是否只改了
fams-frontend/src/services/contract/schema.js，
不要修改任何文件，返回字段/枚举/权限码差异清单和修复建议。
```

业务规则审查：

```text
请用 domain-auditor 子代理审查 fams-backend 这次审批改动，
重点看在途/终态口径、归属公司点人、派生单据事务。
只返回证据与风险，不要修改文件，也不要跑测试或启动服务。
```

子代理返回后，由主 Agent 决定是否采纳；第一次使用建议一直显式点名，不要只依赖 Description 自动触发。

### 4.2 manual 手动智能体：切换当前对话角色

在输入框的模式选择器里找到自定义智能体 `requirements-advisor` 并选中，再发消息：

```text
我想把「低值资产领用后差旅报销关联」做成一个功能，先帮我把需求澄清清楚。
```

它会逐轮提问，最后给出需求范围、不做事项、验收标准和待确认清单。确认前不会写代码、不会改文件。

> 新版文档说明 manual 智能体由设置页管理，保存在 `.codebuddy/manual-agents/`。要让它出现在上面的选择器里，调用方式必须设为「手动指定」；设成「自动」的智能体不会出现在对话框，而是由主对话在对话中按需调用。本仓已按该目录放入配置文件，正文真源是 `.codebuddy/manual-agents/requirements-advisor.md`（设置页插件版与缓存副本已与之一致，改正文时四处要同步）；若重启后模式选择器里没出现，先在设置页确认调用方式是「手动指定」，再新开对话；若仍没有，请在「设置 → 智能体 → 创建 Agent → manual」按同名重建一次，System Prompt 直接复制该真源正文即可。

### 4.3 计划模式：先对齐再执行

```text
先不要改代码。请按计划模式梳理这次审批链改造：
涉及哪些文件、状态机怎么变、验收标准是什么。我确认后再实施。
```

## 5. 创建或修改智能体

1. 打开 CodeBuddy 设置 → **智能体** → Agent 管理 → **创建 Agent**。
2. 选作用范围：
   - **项目 Agent**：团队共享，存到 `<项目根>/.codebuddy/agents/`；
   - **用户 Agent**：个人跨项目复用，存到 `~/.codebuddy/agents/`。
   同名时项目级优先。
3. 选模式：`agentic` 或 `manual`；并设置**调用方式**：
   - **手动指定** → 智能体出现在对话框底部的选择器里，由你点选启用；
   - **自动** → 不出现在选择器里，由主对话在对话过程中按需调用。
4. 填写：
   - **Name**：小写字母 + 连字符，如 `contract-guard`；
   - **Description**：写「什么时候用」，这是自动委派依据；
   - **System Prompt**：写角色、步骤、边界、输出格式；
   - **Tools**：先给最小白名单（`Read`/`Grep`/`Glob`），需要 git diff 再考虑 `Bash`；
   - **Model**：`inherit`、`lite`、`reasoning` 或具体模型。
5. 保存后新开对话再验证。

文件位置与关键字段：

```text
.codebuddy/agents/<name>.md          # agentic 子代理
.codebuddy/manual-agents/<name>.md   # manual 手动智能体
```

agentic 文件示例：

```markdown
---
name: example-reviewer
description: 审查指定代码，只返回问题与建议，不修改文件。
tools:
  - Read
  - Grep
  - Glob
model: inherit
---

你是只读审查助手。输出每项问题包含文件:行号、证据、影响、建议。
```

常用高级字段（手工编辑 YAML 时可用）：`disallowedTools`、`permissionMode`、`skills`、`mcpServers`、`maxTurns`、`background`、`memory`、`disable-model-invocation`。工具白名单不是硬沙箱，真正限制仍来自会话权限与安全策略。

## 6. 配合规则与技能

- 想让所有对话都遵守的约定 → `.codebuddy/rules/core-invariants.md`。
- 只在构建/E2E/发布时需要的约定 → `@quality-gates`，或让 AI 按需读取。
- 一整套开发流程与踩坑清单 → `skills/contract-driven-enterprise-app/SKILL.md`，按任务类型读 `references/` 下对应文档。
- 不要把 Rules、Skills、Subagent 混为一谈：Rules 管约束，Skills 管流程资料，Subagent 管独立子任务。

## 7. 常见问题

| 现象 | 处理 |
|---|---|
| 建了子代理但没被自动调用 | 主对话选「标准」，第一次明确点名；检查 Description 是否具体、文件是否在正确目录、YAML 是否合法 |
| 子代理好像不知道前面说了什么 | 普通子代理不继承完整历史，把关键约束重写进任务 |
| manual 智能体没出现在选择器 | 先在设置页确认调用方式是「手动指定」（设成「自动」的不会出现在对话框，而是在对话中由主对话调用）；再新开对话；若仍没有，按设置页流程用同名重建 |
| 创建了多个代理反而更慢 | 每个代理都有模型调用和上下文开销，只在边界清晰的任务上拆分 |
| 多个代理同时改文件 | 先划清修改范围，避免冲突 |
| 规则改了没生效 | 新开对话；检查 `enabled` 是否为 `true`；按需规则要通过 `@` 引用 |

## 8. 安全与验证边界

- 日常改动不启动自动化浏览器 E2E，由用户手动点测；确需验证时用有头浏览器做最小范围。
- 涉及视频、图形、WebGL、摄像头解码时，请用户正常启动应用手动测，不用无头模式或 `--disable-gpu`、`--virtual-time-budget`。
- E2E 数据只用 `E2E_` 前缀，禁止自动清库。
- 契约字段、枚举、权限码只改真源，不手改 `fams-backend/src/main/resources/contract/` 下产物。
- 口令、JWT 密钥、管理员凭据不得写入仓库或提示词。
- 涉及已部署产物的改动，完成后可主动执行 `stop-prod.ps1` → `build-prod.ps1` → `start-prod.ps1`，站点会短暂不可用。

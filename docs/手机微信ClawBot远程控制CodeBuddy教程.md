# 手机微信 ClawBot 远程控制 CodeBuddy CLI 教程（Windows 11）

本文记录一套在 Windows 11 上已经实测成功的方案：手机上通过微信 ClawBot 给电脑上的 **CodeBuddy CLI** 发消息，CodeBuddy 在本机读写文件、执行命令，并把结果回复到微信。

本教程针对的是 **CodeBuddy Code CLI**，不是 WorkBuddy 客户端。官方文档页面里有时会出现 “WorkBuddy Code CLI” 字样，这是当前文档命名混用；本机实际安装和启动命令是 `codebuddy`。

---

## 0. 先记住这条最有用的命令

如果 CodeBuddy CLI 已经安装好，且当前终端在任意目录，直接执行：

```powershell
& "$env:LOCALAPPDATA\codebuddy\bin\codebuddy.exe" --remote-control wechat
```

这条命令会启动 CodeBuddy CLI 并进入微信远程控制绑定/连接流程。

如果 CLI 已经加入 PATH，也可以简写：

```powershell
codebuddy --remote-control wechat
```

成功后，**这个终端窗口不要关闭**。手机微信 ClawBot 的所有消息都会进入这个 CLI 会话。

---

## 1. 这套方案到底是什么

| 角色 | 作用 |
|---|---|
| 手机微信 ClawBot | 遥控器，用来发消息、看结果、回复 `y/n/a` 权限确认 |
| CodeBuddy CLI | 真正干活的 AI 执行端，运行在你的电脑上 |
| CodeBuddy 内置终端 / Windows Terminal | 推荐运行 CLI 的终端环境 |
| 开始菜单里的 Windows PowerShell | 老式终端，能用但不推荐，交互体验差 |

一句话：

> 手机只负责发指令，真正的文件访问、命令执行、代码修改都发生在你的电脑上。

---

## 2. 环境前提

### 2.1 电脑端

- 系统：Windows 11
- CodeBuddy CLI：建议 v2.190.0 或更新版本
- 推荐终端：
  - 首选：CodeBuddy IDE 内置终端
  - 次选：Windows Terminal（`wt`）
  - 不推荐：开始菜单里的老式 Windows PowerShell 控制台

### 2.2 手机端

官方前提是：

- 微信 iOS `8.0.70` 及以上
- 微信中已启用 ClawBot 插件

启用路径：

```text
微信 → 我 → 设置 → 插件 → ClawBot → 启用
```

安卓端以微信里是否看得到并能启用 ClawBot 插件为准；如果找不到插件入口，可能无法使用这条通道。

---

## 3. 为什么开始菜单里的 PowerShell 交互不好

这不是你电脑坏，也不是 CodeBuddy 有两套版本。要分清两个概念：

### 3.1 Shell 版本

Win11 上常见的 PowerShell 有两个：

| 名称 | 命令 | 说明 |
|---|---|---|
| Windows PowerShell 5.1 | `powershell.exe` | Win11 自带，比较老 |
| PowerShell 7 | `pwsh.exe` | 可选安装，体验更好 |

### 3.2 终端宿主

PowerShell 是“壳”，终端窗口是“宿主”。同样的 PowerShell，在不同窗口里体验差别很大：

| 终端宿主 | 体验 |
|---|---|
| CodeBuddy IDE 内置终端 | 推荐，CLI 菜单、颜色、上下键、复制粘贴都比较顺 |
| Windows Terminal | 推荐，`Win + R` 输入 `wt` 打开 |
| 开始菜单里的 Windows PowerShell | 传统控制台，TUI 菜单、字符二维码、选择模式体验较差 |

你之前看到的标题“选择 管理员: Windows PowerShell”，说明老控制台进入了文本选择模式。这个时候上下键、回车、鼠标点击会很别扭。

处理办法：

1. 按 `Esc` 退出选择模式。
2. 不要继续用这个窗口折腾。
3. 改用 CodeBuddy 内置终端或 Windows Terminal。

### 3.3 怎么检查自己有几个 PowerShell

在任意 PowerShell 里执行：

```powershell
$PSVersionTable.PSVersion.ToString()
$PSVersionTable.PSEdition
(Get-Process -Id $PID).Path
Get-Command powershell,pwsh,wt -ErrorAction SilentlyContinue | Select-Object Name,Source
```

常见结果解释：

```text
5.1.x
Desktop
C:\Windows\System32\WindowsPowerShell\v1.0\powershell.exe
```

表示老版 Windows PowerShell 5.1。

```text
7.x.x
Core
pwsh.exe
```

表示 PowerShell 7。

如果两边都显示 `5.1`，那说明问题不是版本，而是终端窗口不同。

---

## 4. 推荐打开终端的方式

### 4.1 首选：CodeBuddy IDE 内置终端

在 CodeBuddy IDE 里打开终端面板，然后执行：

```powershell
cd f:\work\EAM-FAMS
& "$env:LOCALAPPDATA\codebuddy\bin\codebuddy.exe" --remote-control wechat
```

如果已经可以用短命令，也可以：

```powershell
codebuddy --remote-control wechat
```

优点：

- TUI 菜单显示正常
- 上下键选择正常
- 复制完整链接比较方便
- 和 CodeBuddy IDE 集成更好

### 4.2 次选：Windows Terminal

按：

```text
Win + R → 输入 wt → 回车
```

打开 Windows Terminal，然后选择 PowerShell 标签页，执行：

```powershell
cd f:\work\EAM-FAMS
& "$env:LOCALAPPDATA\codebuddy\bin\codebuddy.exe" --remote-control wechat
```

### 4.3 不推荐：开始菜单里的 Windows PowerShell

如果不得不用，先按 `Esc` 退出“选择”模式，再执行同样命令。但字符二维码、完整链接复制和菜单交互都可能不顺。

---

## 5. 安装 CodeBuddy CLI

### 5.1 检查是否已安装

```powershell
codebuddy --version
```

如果显示版本号，说明已安装。

如果提示找不到命令，用完整路径检查：

```powershell
& "$env:LOCALAPPDATA\codebuddy\bin\codebuddy.exe" --version
```

如果完整路径也不存在，继续安装。

### 5.2 推荐安装方式：原生安装器

在 PowerShell 中执行：

```powershell
irm https://www.codebuddy.cn/cli/install.ps1 | iex
```

如果上面地址不可用，可试官方备用地址：

```powershell
irm https://copilot.tencent.com/cli/install.ps1 | iex
```

安装成功后一般显示类似：

```text
CodeBuddy Code 2.190.0 installed successfully
Location: C:\Users\你的用户名\AppData\Local\codebuddy\bin\codebuddy.exe
```

验证：

```powershell
& "$env:LOCALAPPDATA\codebuddy\bin\codebuddy.exe" --version
```

### 5.3 npm 安装方式

如果本机 Node.js/npm 正常，也可以：

```powershell
npm install -g @tencent-ai/codebuddy-code
```

验证：

```powershell
codebuddy --version
```

如果 npm 报 `ENOTEMPTY`、残留目录之类的错误，不建议新手手工删全局目录，直接改用上面的原生安装器，并用完整路径启动即可。

### 5.4 PATH 不生效怎么办

安装器更新 PATH 后，当前窗口可能识别不了 `codebuddy`。最直接的办法是用完整路径：

```powershell
& "$env:LOCALAPPDATA\codebuddy\bin\codebuddy.exe" --version
```

也可以临时刷新当前窗口 PATH：

```powershell
$env:Path = [Environment]::GetEnvironmentVariable('Path','Machine') + ';' + [Environment]::GetEnvironmentVariable('Path','User')
```

这只对当前窗口有效。新开窗口如果仍不识别 `codebuddy`，继续用完整路径最稳。

---

## 6. 首次登录 CodeBuddy CLI

启动：

```powershell
& "$env:LOCALAPPDATA\codebuddy\bin\codebuddy.exe"
```

首次使用会出现登录方式选择：

```text
Select login method:
› Log in via Chinese Site
  Log in via International Site
  Log in via Enterprise Domain
  Log in via iOA (Tencent only)
```

操作：

1. 用方向键选择：

```text
Log in via Chinese Site
```

2. 按 `Enter`。
3. 浏览器会自动打开登录页。
4. 完成登录。
5. 回到终端，看到类似 `>` 提示符，说明已进入 CLI。

可选：设置中文回复：

```text
/config
```

把 Language 设为简体中文。

---

## 7. 绑定手机微信 ClawBot

### 7.1 在 CLI 中启动微信远程控制

推荐一步到位：

```text
/remote-control wechat
```

如果没有自动进入微信绑定，输入：

```text
/remote-control
```

然后会出现菜单。

### 7.2 菜单怎么选

你可能看到类似菜单：

```text
Remote Control

› WeCom Global Default (for bots without their own setting)
  WeChat (scanning...) [disconnected]

› Add WeCom Bot
› Add WeChat Account
× Cancel
```

选择规则：

| 菜单项 | 要不要选 | 说明 |
|---|---|---|
| `WeCom Global Default` | 不要选 | WeCom 是企业微信 |
| `Add WeCom Bot` | 不要选 | 添加企业微信机器人 |
| `Scan QR (WeCom creates the bot)` | 不要选 | 企业微信扫码 |
| `Enter Bot ID and Secret` | 不要选 | 企业微信机器人配置 |
| `WeChat (scanning...) [disconnected]` | 可尝试 | 已有微信连接但断开/扫描中 |
| `Add WeChat Account` | 推荐 | 添加或重新绑定个人微信 ClawBot |

如果你要的是**个人微信 ClawBot**，优先选：

```text
Add WeChat Account
```

不要选任何带 `WeCom` 的项。

### 7.3 出现二维码后怎么做

终端会显示字符二维码，以及类似：

```text
Or open: https://liteapp.qq.com/...&bot_type=3
Scan the QR code with WeChat
```

字符二维码经常扫不出来，不是你的问题。更稳的是用链接。

正确操作：

1. 复制 `Or open:` 后面的**完整链接**。
2. 必须包含最后这段：

```text
&bot_type=3
```

3. 把链接发到手机微信的「文件传输助手」。
4. 在手机微信里点开链接。
5. 按页面提示确认绑定。

### 7.4 不要在 Edge 里打开这个链接

如果把链接粘贴到 Edge，可能只看到：

```text
https://liteapp.qq.com
```

并提示：

```text
ERR_CONNECTION_CLOSED
```

常见原因：

1. 链接没复制完整，只剩域名。
2. 链接需要在微信内置环境打开。

正确做法是：**完整链接 + 手机微信打开**。

### 7.5 判断绑定成功

绑定成功后，微信 ClawBot 会话里可以直接发消息给电脑上的 CodeBuddy CLI。

可以在微信里发：

```text
显示当前目录及文件列表
```

CodeBuddy 可能回复：

```text
我想运行 pwd && ls -la 可以吗？
(y=允许 | n=拒绝 | a=总是允许)
```

回复：

```text
y
```

如果收到类似：

```text
当前工作目录：F:\work\EAM-FAMS
```

说明手机 → CodeBuddy CLI → 手机这条链已经完全打通。

---

## 8. 权限确认怎么回复

| 回复 | 含义 | 建议 |
|---|---|---|
| `y` | 只允许这一次 | 最常用，推荐 |
| `n` | 拒绝执行 | 不确定时先拒绝 |
| `a` | 总是允许同类操作 | 谨慎使用，尤其涉及删除、重启、生产脚本时 |

手机远程场景下，你看不到电脑屏幕上的全部细节，所以：

- 陌生命令先问清楚。
- 删除、覆盖、重建、发布类操作不要随手 `a`。
- 涉及生产站点重启时，先确认业务是否允许短暂停机。

---

## 9. 日常怎么用

### 9.1 可以让它做这些

在微信 ClawBot 里直接发自然语言：

```text
看一下 git status
```

```text
显示当前目录结构
```

```text
打开 fams-frontend/src，解释一下项目结构
```

```text
帮我跑前端单测
```

```text
帮我跑后端测试
```

```text
改完以后执行前端构建验证
```

### 9.2 本项目的特别提醒

在 `f:\work\EAM-FAMS` 这个项目里：

- 不要让它自动跑浏览器 E2E，浏览器点测由用户手动完成。
- 不要让它自动清库。
- 涉及生产重建时，站点会短暂不可用：

```text
stop-prod.ps1 → build-prod.ps1 → start-prod.ps1
```

执行前要确认是否允许停机。

---

## 10. 常用管理命令

在电脑上的 CodeBuddy CLI 里执行：

```text
/remote-control wechat status
```

查看状态。

```text
/remote-control wechat stop
```

断开微信远程控制。

```text
/remote-control wechat start
```

用已保存凭证重新连接。

如果微信账号绑定坏了，重新执行：

```text
/remote-control
```

选择：

```text
Add WeChat Account
```

凭证位置：

```text
%USERPROFILE%\.codebuddy\channels\wechat\credentials.json
```

不要删除或分享这个文件。

---

## 11. 常见问题排查

### 11.1 PowerShell 里输入 `/remote-control` 报 CommandNotFound

原因：`/remote-control` 是 CodeBuddy CLI 内部命令，不是 PowerShell 命令。

正确流程：

```powershell
& "$env:LOCALAPPDATA\codebuddy\bin\codebuddy.exe"
```

进入 CLI 后，在 `>` 后输入：

```text
/remote-control
```

### 11.2 `codebuddy` 找不到

用完整路径：

```powershell
& "$env:LOCALAPPDATA\codebuddy\bin\codebuddy.exe" --version
```

如果完整路径存在，就一直用完整路径启动。

### 11.3 扫码扫不出来

字符二维码经常扫不出来。用 `Or open:` 后面的完整链接，发到手机微信文件传输助手，在微信里打开。

### 11.4 Edge 打不开 liteapp.qq.com

原因通常是：

- 只复制了 `https://liteapp.qq.com`，缺后面 `/...&bot_type=3`
- 用浏览器打开，而不是微信内置打开

解决：复制完整链接，手机微信里打开。

### 11.5 选到了 WeCom 菜单

WeCom 是企业微信，不是个人微信 ClawBot。

回到上一级，选：

```text
Add WeChat Account
```

### 11.6 微信能连上，但过一会儿没反应

检查电脑上的 CodeBuddy CLI 终端是否还开着。终端关闭，远程控制就断开。

重新打开：

```powershell
& "$env:LOCALAPPDATA\codebuddy\bin\codebuddy.exe" --remote-control wechat
```

### 11.7 出现 PROGRAM BLOCKED BY SECURITY POLICY / reg.exe

这一般是 CodeBuddy 后台工具进程的安全策略拦截，不是 Windows 系统文件坏了。

不要删除：

```text
C:\Windows\System32\reg.exe
```

如果确实要放行，在 CodeBuddy 里找：

```text
设置 → 安全中心 → 命令安全 → 程序黑名单
```

程序黑名单里填的是程序名，不是完整路径：

```text
reg.exe
```

或：

```text
reg
```

如果设置页搜索不到，点开左侧的「安全中心」找；如果仍没有，说明当前版本或组织策略不开放该项。这种情况下，直接用你自己的 CodeBuddy 内置终端或 Windows Terminal 执行，通常不受这个后台工具进程拦截影响。

---

## 12. 安全建议

1. 不要把二维码链接发给别人，链接里有临时绑定凭证。
2. 只绑定自己的微信账号。
3. 手机远程执行 `y/n/a` 时，不要对删除、覆盖、重建、发布类操作随手按 `a`。
4. 不要把口令、JWT 密钥、管理员账号写进仓库或聊天。
5. 不要让多个 CodeBuddy CLI 会话同时绑定同一个微信通道，容易消息串线。
6. 离开电脑前，建议执行：

```text
/remote-control wechat stop
```

---

## 13. 命令速查表

```powershell
# 检查版本
& "$env:LOCALAPPDATA\codebuddy\bin\codebuddy.exe" --version

# 启动 CLI
& "$env:LOCALAPPDATA\codebuddy\bin\codebuddy.exe"

# 启动并进入微信远程控制
& "$env:LOCALAPPDATA\codebuddy\bin\codebuddy.exe" --remote-control wechat

# 临时刷新当前 PowerShell PATH
$env:Path = [Environment]::GetEnvironmentVariable('Path','Machine') + ';' + [Environment]::GetEnvironmentVariable('Path','User')
```

CodeBuddy CLI 内部命令：

```text
/remote-control
/remote-control wechat
/remote-control wechat status
/remote-control wechat stop
/remote-control wechat start
```

微信 ClawBot 测试消息：

```text
显示当前目录及文件列表
```

权限确认：

```text
y
```

---

## 14. 参考资料

- CodeBuddy CLI 快速入门：<https://www.codebuddy.cn/docs/cli/quickstart>
- CodeBuddy Channels（微信 ClawBot）：<https://www.codebuddy.cn/docs/cli/channels>
- CodeBuddy Remote Control：<https://www.codebuddy.cn/docs/cli/remote-control>
- CodeBuddy 安全中心：<https://www.codebuddy.ai/docs/zh/ide/User-guide/Security-Center>

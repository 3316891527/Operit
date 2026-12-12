# <img src="app/src/main/assets/logo.svg" width="40" height="40" align="absmiddle" alt=""> Operit Kong

[下载 APK](https://github.com/3316891527/Operit-Kong-patch/releases/latest/download/app-kong.apk) · [发行记录](https://github.com/3316891527/Operit-Kong-patch/releases) · [English](README.md)

Operit Kong 是一款开源的 Android AI 聊天应用。可以接入自己选择的模型，用来问问题、读材料、写作或进行角色对话。遇到需要查资料、处理文件或分工的任务时，也可以从聊天里调用工具、绑定项目工作区或派发子代理，再回到同一条对话里查看结果。

[快速开始](#快速开始) · [主要功能](#主要功能) · [数据与权限](#数据与权限) · [文档与贡献](#文档与贡献)

## 快速开始

1. 下载 `app-kong.apk`，在运行 Android 8.0（API 26）或更高版本的 64 位 ARM 设备（`arm64-v8a`）上安装。
2. 打开「设置 → 模型与参数配置」，添加一个模型配置。使用云服务时，选择提供方，按需填写接口地址和 API Key，再选择模型。已有本地模型文件时，可以在这里配置 MNN 或 llama.cpp。
3. 新建聊天，选中刚配置的模型并发送第一条消息。日常文字聊天使用标准权限即可。需要录音、访问文件或操作设备时，再授予相应权限。

### 升级与数据迁移

已安装 Kong 发行包时，可用同签名的完整 APK 覆盖升级。跨基础版本升级需要安装完整 APK。从上游 Operit 迁入时，先在原应用导出备份，再安装 Kong、导入并核对数据。Kong 的正式包与上游 Operit 可以分别安装。

在「设置 → 关于 → Beta 计划」中，可以选择是否在应用内检查版本号带 `+N` 的补丁版。发行页提供完整 APK，有增量包时会注明对应的旧版本。[安装、升级与迁移说明](ci/distribution/updates/releases/2.0.0.md#安装与升级说明)

## 主要功能

### 多模态聊天与语音

除了输入文字，还可以把图片、音频、视频、文档和工作区文件带进对话。例如，发一张笔记照片请模型解释某段内容，或者围绕一份文档逐段提问。附件的处理方式取决于模型与配置。回复支持 Markdown，可展示代码、表格及受支持的 Mermaid 图表。

会话可以按文件夹和角色整理，也可以归档。从历史消息创建对话分支，就能沿着另一条思路继续聊。长对话可按模型配置触发总结，保留后续交流需要的上下文。模型回复时，可以先把下一条消息和附件放进队列，也可以用「引导当前轮」在当前任务能接收输入时补充要求。

可以用语音转文字、录制可播放的语音条，或在聊天中发起语音通话。语音识别和朗读可配置本地或在线服务，唤醒有自己的设置。使用其他应用时，也可以通过已授权的悬浮窗快速打开聊天。

### 云端与本地模型

模型配置支持 OpenAI Chat Completions、OpenAI Responses、Anthropic Claude、Google Gemini 以及兼容端点。可以保留多套配置、分组管理、测试连接，也可为同一配置设置 API Key 池。

在设备上运行模型时，可以选用 MNN，或用 llama.cpp 加载 GGUF 模型。已有 Ollama 或 LM Studio 服务时，也能将 Kong 配成它们的聊天客户端。端侧推理需要为模型文件和运行时留出存储及内存。

聊天、总结和记忆检索等功能可以分别指定适用的模型，子代理也有独立的模型池。用量面板可按模型、配置或单次请求查看 Token 用量、首字延迟及按费率计算的费用。

### 角色、群聊与长期记忆

角色卡可以设置提示词、头像、发言和模型配置，绑定相应的记忆空间与扩展。支持导入和导出 Tavern JSON 或 PNG 角色卡，也可以用多个角色开启群聊。日常助理、语言练习和故事对话可以各用一套角色配置。

可以为日常聊天和长期项目分别建立记忆空间。记忆工作台提供列表与图谱视图，可搜索和编辑条目、整理它们之间的关系，也可以导入文档作为资料。为角色绑定记忆空间后，后续对话可以检索其中的相关记忆。

### 子代理协作

为子代理配置提示词和候选模型后，主代理可以拆分任务，选择每个子代理能看到多少对话背景，并在报告返回后汇总结果。例如，请一个子代理梳理需求，另一个查看项目文件，再由主代理汇总建议。

在聊天的任务树里可以查看子代理的上下级关系、进度、工具记录、报告和独立子会话。执行期间可以补充要求或停止任务，也可以从已有记录继续工作。子代理和功能模型的配置入口都在「模型与参数配置」。

### 聊天内的原生表单与 A2UI

A2UI 是内置的聊天交互能力。模型可以在消息里创建原生卡片，用表单收集输入，用表格、图表或进度条呈现任务数据。例如制定复习计划时，可以在同一张表单里选择科目和每天的时长，再提交给等待中的任务，由它接着生成安排。执行中的任务还可以更新卡片里的数据。[A2UI 控件与示例](docs/agent/a2ui.md#常用控件显示)

### 工作台、文件与 Ubuntu 终端

工作台把项目工作区、文件浏览器、编辑器、终端和浏览器会话放在一起。可以打开已有目录，也可以用 Web 或 Python 等模板创建项目。文件浏览器能预览网页、Markdown、表格和 SQLite 库结构，文本编辑器提供代码高亮。

把聊天绑定到项目后，可以引用文件给模型补充背景。「文件变更」能查看工作区的 Git 差异，「对话产出」则汇集应用在这条会话里记录的文件操作。两处都可以按路径筛选，逐段对比内容，再打开文件继续编辑。[工作区变更审阅](docs/doc-src/dev-core/workspace-changes.md)

应用内的 Ubuntu 用户空间可按需安装，用于 Git、Python、Node.js 等命令行工作，也可通过 SSH 使用远程环境。终端支持多会话，耗时命令可按任务 ID 查看输出或取消。

### 内置工具、浏览器与 Android 自动化

内置工具可以搜索资料、读取网页、处理文件和媒体。可以从聊天里查看已执行的工具与返回结果。内置浏览器也能独立用于日常浏览，授权后，浏览器工具可读取页面并进行点击、输入和滚动。

设备操作由 Android 的实际授权决定。Kong 提供标准、管理员和 Root 权限模式。管理员模式可分别使用已授权的无障碍服务与 Shizuku。满足设备和权限条件时，PhoneAgent 可以根据屏幕上的控件执行操作，使用者也可以接管。[AI 工具权限说明](docs/doc-src/feature-protocol/tool_permissions.md)

### 主题工作室

在主题工作室可以一边调整颜色、字体、消息气泡和背景，一边预览聊天、导航与常用控件在浅色和深色模式下的效果。也可以通过 JSON 和 JavaScript 源码配置素材及随外观模式变化的样式。主题可按角色保存，完整工程可以通过 `.oktheme` 文件交换。[主题制作手册](docs/doc-src/feature-protocol/theme_authoring_guide.md)

### 扩展、工作流与外部接入

扩展市场集中管理插件、ToolPkg、Skills 和 MCP。ToolPkg 可以提供工具、界面、模型提供方或运行时扩展，MCP 可以接入本地或远程工具服务。可以根据需要安装和配置扩展，再为聊天或角色选用。[ToolPkg 开发文档](plugins/docs/toolpkg_developer_documentation/index.md) · [脚本开发指南](docs/SCRIPT_DEV_GUIDE.md)

可视化工作流可以把触发条件、数据处理和工具调用连起来，供重复执行。可以手动运行、定时触发，或通过 Tasker 和 Android Intent 接入。需要从其他设备访问时，也可以从应用终端管理 Web Chat 与 HTTP 接口。[Intent 触发说明](docs/doc-src/feature-protocol/workflow_intent_trigger.md) · [Web Chat 与 HTTP 接入](docs/doc-src/feature-protocol/web_chat_cli.md)

## 数据与权限

聊天、角色、记忆和模型配置保存在设备上。使用云模型时，完成请求所需的对话内容和附件会发送给所配置的服务。扩展、搜索、在线语音和绘图也会按各自的配置连接对应服务。通过局域网访问 Web Chat 时使用服务的 Bearer Token 登录。

对话工具可设置允许、每次询问或禁止，并为单个工具配置例外。麦克风、存储、无障碍等设备能力由系统授权管理。

「数据与备份」提供备份、恢复和聊天管理。聊天可导出为 Markdown、HTML 等格式，供阅读或分享。要连同主对话保留子代理任务树，请用原生 JSON 聊天导出。迁移正在使用的图片、字体等素材时，可以使用文件快照。[数据迁移说明](ci/distribution/updates/releases/2.0.0.md#安装与升级说明)

## 文档与贡献

可从本仓库构建 Android 应用、反馈问题或提交改动。日常开发 PR 提交到 `dev`。[Android 编译指南](docs/doc-src/dev-core/BUILDING.md) · [贡献指南](docs/doc-src/dev-core/CONTRIBUTING.md) · [问题反馈](https://github.com/3316891527/Operit/issues)

Kong 的安装包与版本记录托管在发行仓库，Ubuntu、离线语音等固定资源按需从资源仓库获取。[Kong 发行记录](https://github.com/3316891527/Operit-Kong-patch/releases) · [Kong 离线资源](https://github.com/3316891527/Operit-Kong-resources/releases)

各版本的功能和行为变化见发行说明，应用更新渠道和增量协议也有单独的开发文档。[2.0.0 变更总览](ci/distribution/updates/releases/2.0.0.md) · [发行与更新协议](ci/distribution/updates/README.md)

## 项目来源与许可证

Operit Kong 源自 Operit 的 Android 版，在此基础上继续开发并独立发行。感谢为 Operit 和 Kong 提供代码、文档和反馈的贡献者。[Operit 上游项目](https://github.com/AAswordman/Operit)

主体代码采用 GNU LGPL v3。工具、示例和第三方组件适用各自的许可证说明。[LICENSE](LICENSE)

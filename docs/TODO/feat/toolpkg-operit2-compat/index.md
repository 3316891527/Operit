---
title: Kong 适配 Operit2 插件 API
fork: https://github.com/3316891527/Operit
status: in-progress
---

# Kong 适配 Operit2 插件 API

Operit2 的插件使用 `api_version: "2.0.0"`。Kong 和 Operit2 的 ToolPkg 归档和 JS 执行方式相近，公开接口在参数、返回值、权限和生命周期上存在差异。目标是在 Android 上使用按上游 SDK 构建的插件原包，并保留既有 Kong 插件的 API 契约。

契约以 [Operit2 `70439c78` 的生成声明](https://github.com/AAswordman/Operit2/tree/70439c78e782232ca217c8275f695026a9622d18/plugins/types) 及对应宿主实现为基准。后续同步以该快照为起点记录接口变化。

## 接入原则

- 按 ToolPkg API 版本开放 v2 独有接口。签名和主要行为相近的共用入口沿用 Kong 宿主实现。
- 依赖加载、跨包 API、工作流、聊天及其他运行模型差异记录在[待定宿主设计](host_design_decisions.md)，经确认后进入实现。

## 已实现的适配

- [版本分派和共有服务](01_runtime_and_shared_services.md)覆盖归档入口、执行上下文、文件参数和结果，并用同一宿主的网络能力验证 v2 调用。
- [文件与网络接口](02_shared_files_and_network.md)扩充文件修改、搜索、打开、分享及普通 HTTP 和网页读取，覆盖消息调试转储的 Hook 与文件调用链路。
- [v2 剪贴板写入](03_v2_clipboard.md)接入 `Tools.System.setClipboardText`。
- [v2 媒体注册](04_v2_media.md)接入 `Tools.Media.register` 和 `Tools.Media.registerFromPath`。
- [v2 常用接口](05_v2_ordinary_interfaces.md)接入共用浏览器、系统、UI、聊天工具及 v2 聊天元数据和二进制加密方法。
- [v2 聊天排序](06_v2_chat_reorder.md)通过现有聊天仓库修改普通对话的显示顺序。
- [v2 语音查询与宿主边界](07_v2_tts_and_host_boundaries.md)接入当前 TTS 配置 ID 查询，并记录剩余接口。
- [市场抽样与接口自检](08_market_and_selftest.md)记录已验证的发行代码路径、市场需求和可安装自检包。
- [市场包导入兼容](09_market_import_compatibility.md)覆盖依赖说明、页面默认导出及解析错误。
- [设置页的副作用与主题](10_compose_effects_and_theme.md)覆盖 Deepy 的配置页渲染及订阅生命周期。
- [二代插件供应商设置](11_ai_provider_settings.md)覆盖 Zen 的公共访问、默认端点和端点选项。
- [设置页控件与市场复验](12_compose_controls_and_retest.md)覆盖 `Slider`、`ScrollArea` 和第二轮真机反馈。
- 逐项记录已实现的方法和平台边界。验收以实际参数、结果和错误为准，结合原格式插件导入检查和 v1/v2 同机执行回归。

## 后续清单

[当前剩余接口](07_v2_tts_and_host_boundaries.md#后续接口)与[待定宿主设计](host_design_decisions.md)一同记录。

- [ ] 核对 `ToolPkg` 注册、资源与依赖，包括 `registerApi`、`callDependency`、公开方法授权和调用方身份。
- [ ] 核对 `RuntimeContext`、`PluginConfig`、`SoftwareSettings` 与宿主环境，明确插件及子包配置归属。
- [ ] 扩充 `Files`、`Net`、`System`、`UI`、`toolCall`，涵盖 VFS 挂载、WebSocket、终端会话、流、取消和错误契约。
- [ ] 对齐 `Chat` 的调用请求、记录与续跑、附件、定时任务、取消和消息事件，对接 `Models`、`Tts`、`Stt`、`Catalog`。
- [ ] 核对聊天与提示词 Hook、AI Provider 和 Compose DSL 的事件类型和生命周期，验证页面、导航、小部件和悬浮窗。
- [ ] 设计 `Storage` 的插件隔离、事务和监听，明确本机数据与 Space 同步数据的边界。
- [ ] 分别核对 Wasm、Edge 设备接口和外部语言 SDK 的 Android 宿主条件。
- [ ] 用工具型、会话型、界面型及声明依赖的上游原包验证加载和运行，并记录各版插件的实测覆盖。

Kong 自定义主题由应用自身的主题功能管理。二代 Compose DSL 读取当前生效的主题快照。

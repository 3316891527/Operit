# Operit2 插件兼容的待定宿主设计

对照 Operit2 `70439c78`。签名和主要行为接近的共用接口沿用 Kong 实现。v2 独有接口以 `2.0.0` 入口增量接入。两边的运行模型差异较大的接口，按下面的待定项逐个评审。[Operit2 SDK](https://github.com/AAswordman/Operit2/tree/70439c78e782232ca217c8275f695026a9622d18/plugins/types)

## 1. 插件依赖与启用顺序

- Operit2 用 `requires` 声明必需依赖和版本范围。A 依赖 B 时，B 排在 A 前。缺失、禁用、版本不匹配或循环依赖会影响 A 的可执行性，目录保留对应诊断。`optional_requires` 允许在提供者可用时调用其公开接口，必需依赖决定这条加载顺序。[依赖解析](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/core/crates/plugin/sdk/src/toolpkg/ToolPkgManager.rs#L541)
- 待定。Kong 的插件管理是否接入依赖图，以及缺依赖时采用安装引导、启用提示或自动处理。还需确定依赖升级、停用和卸载时的联动规则。
- 上游的 `com.operit.character_cards` 和 `com.operit.workflow` 随应用提供，`com.operit.waifu` 位于外部包目录。缺少必需依赖时静默忽略 `requires` 会把错误推迟到插件注册或公开 API 调用，固定包名跳过也需要核对提供者的版本和方法。
- `requires` 例外的评估范围是内置工作流和角色卡。兼容方式取决于 Kong 能提供的公开方法、版本范围和 `callDependency` 的授权规则。

## 2. 跨包公开 API 与能力目录

- Operit2 通过 manifest 的 `public_api` 发布 TypeScript 客户端，提供者用 `registerApi` 注册方法，消费者用 `callDependency` 调用。宿主检查双方启用状态、依赖声明、版本范围及方法是否公开。Kong 的 ToolPkg IPC 已有包内上下文通信入口，跨包公开方法需要独立确定调用方和授权。[调用校验](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/core/crates/tool/services/src/tools/ToolJsRuntime.rs#L498)
- 待定。公开方法的授权、取消和生命周期如何接入 Kong。`Catalog.readToolSources()` 也需要约定内置工具、插件、Skill 和 MCP 的可见范围。[Catalog 声明](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/plugins/types/catalog.d.ts)

## 3. 工作流提供者与模板

- Operit2 的 `com.operit.workflow` 是内置发行的 ToolPkg。它注册工作流读写和触发 API，以及 UI、定时事件和 `workflow_templates` manifest 扩展。上游 `template_try` 要求工作流插件的版本至少为 `0.2.0`，并随包提供工作流模板。[工作流注册](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/plugins/packages/buildin/workflow/src/main.ts#L16) · [模板包 manifest](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/plugins/packages/external/template_try/manifest.json#L6)
- 接入 Kong 原生工作流。由原生引擎提供相应的公开方法和模板导入，需要定义提供者身份与版本，以及节点、触发器、执行记录的映射。现有原生入口见 `WorkflowRepository`、`WorkflowExecutor` 和 `StandardWorkflowTools`。
- 运行上游工作流插件。支持其依赖、UI、存储及 Host Event，再明确两套调度器、数据与导航入口的归属。
- 优先兼容模板导入。明确可转换的节点和触发器，并给无法转换的字段返回诊断。跨包运行调用另作决定。

## 4. 聊天提交与续跑

- Operit2 的 `Chat.submit/continue` 涵盖参与者、附件、持久化和续跑。接口需要对齐聊天与消息 ID、续跑目标、发送队列和取消结果。[聊天声明](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/plugins/types/chat.d.ts)
- 待定。哪些请求能绑定到 Kong 的现有聊天执行入口，哪些需要补充持久状态。消息失败或用户取消后，插件如何观察结果。

## 5. 跨运行上下文与扩展事件

- `RuntimeContext.withContext` 在指定的 main、UI 或 Provider 上下文运行函数，UI 路由还可指定具体 `targetContextKey`。Host Event 和 manifest 扩展涉及运行优先级、事件来源及插件停用后的清理。[运行上下文声明](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/plugins/types/runtime-context.d.ts) · [Manifest 扩展派发](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/core/crates/runtime/application/src/plugins/toolpkg/ToolPkgManifestExtensionBridge.rs)
- 待定。复用哪些 Kong 运行时和事件总线。需要明确目标身份、注册阶段、等待取消、异常传播和重入语义。

## 6. 界面与悬浮窗

- 对齐 Compose DSL 导航、页面复用和窗口生命周期。Operit2 v2 的悬浮窗提供 `set(id, content | null)` 和 `capabilities().scope`。Kong `1.1.0` 的系统悬浮窗在 PR #320，权限与 UI 生命周期需要在四版本集成构建中验证。[上游窗口声明](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/plugins/types/toolpkg.d.ts#L4570) · [PR #320](https://github.com/3316891527/Operit/pull/320)
- 待定。v2 是否同时提供应用内窗口与系统窗口，以及 `scope` 怎样表达实际可用范围。自定义主题由 Kong 的现有主题功能管理。

## 7. 插件配置与持久存储

- `PluginConfig.use/flush` 管理插件配置目录中的 JSON，赋值会调度保存。`Storage` 另含事务、变更观察、偏好迁移和 Space 合并语义。[插件配置声明](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/plugins/types/plugin-config.d.ts) · [存储声明](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/plugins/types/storage.d.ts)
- 待定。主包、子包及页面之间的配置归属，退出时尚待写入的数据如何处理，以及哪些数据进入本机存储和 Space 同步。

## 8. 模型、语音和软件设置

- 模型与语音配置需要对齐选择器、配置 ID 和返回结构。上游 `Tts.Config` 包含 `apiKey` 与请求头，`SoftwareSettings` 可访问指定插件的环境变量。[Tts 声明](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/plugins/types/tts.d.ts#L26) · [软件设置声明](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/plugins/types/software_settings.d.ts)
- 待定。向插件公开配置摘要、宿主服务和完整配置的权限边界，以及跨插件环境变量的授权。

## 9. 平台资源与外部运行能力

- VFS 挂载、图像与音视频池、终端和 WebSocket 都依赖资源所有者与关闭时机。Wasm、Edge 与外部语言 SDK 还需要明确 Android 上可用的运行方式。[文件声明](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/plugins/types/files.d.ts) · [媒体声明](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/plugins/types/media.d.ts)
- 待定。虚拟路径映射到哪些 Android 存储位置，流、会话和媒体句柄何时释放，以及哪些平台能力需先提供能力查询。
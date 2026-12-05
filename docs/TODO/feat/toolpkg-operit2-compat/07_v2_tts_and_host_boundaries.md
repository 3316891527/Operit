# v2 语音配置查询与宿主契约

依据 Operit2 `70439c78` 的 SDK 声明和宿主执行路径。此阶段接入现有 Android 工具可以提供同等行为的能力。[固定快照](https://github.com/AAswordman/Operit2/tree/70439c78e782232ca217c8275f695026a9622d18)

## TTS 当前配置

`Tools.Tts.getCurrentConfigId()` 和 `tools.Tts.getCurrentConfigId()` 返回 `{ configId }`。调用通过 Kong 的 `get_speech_services_config` 工具进入原有执行路径，使用当前 TTS 配置的只读投影。宿主在同一 DataStore 快照中确认配置列表和选择的身份。投影在读取 STT 配置和组装完整语音设置之前返回。当前配置缺失或无法读取时，Promise 以操作错误拒绝。[上游工具路由](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/core/crates/tool/services/src/tools/defaultTool/standard/StandardTtsTools.rs)

## 后续接口

- **终端。** `closeIfIdle` 要在同一关闭操作中协调进行中的命令、已登记任务和核心队列。Kong 的工具层管理托管任务，终端核心在会话锁中管理运行与排队命令。条件关闭需要覆盖任务登记到核心入队之间的窗口。`exec` 和 `execStreaming` 的上游等待超时保留命令，Kong 的旧执行超时会取消命令。`run`、`wait` 和流式方法还需要按会话观察命令结果。`info`、`create`、`screen`、`open` 和 `hiddenExec` 涉及终端类型、配置、平台及回执。[关闭与执行路由](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/core/crates/tool/services/src/tools/defaultTool/standard/StandardTerminalStreaming.rs)
- **模型与语音。** `Models.listSummaries` 要返回实际供应商端点、模型能力及定价。Kong 的自定义端点可包含认证信息，模型定价支持按配置覆盖与动态规则。需要先确定公开端点的授权边界，以及 SDK 静态结构能够准确表达的价格。`Tts.listConfigs` 涉及凭据，`Tts.setCurrentConfigId` 涉及应用级选择与已有语音服务设置的同步。合成、播放、取消与 STT 转写还需对齐音频格式、服务与任务生命周期。[模型摘要](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/core/crates/runtime/application/src/data/preferences/ModelConfigManager.rs) · [语音声明](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/plugins/types/tts.d.ts)
- **浏览器与网络。** `startBrowser`、`stopBrowser` 和五个 userscript 方法属于固定快照中的预留声明。`browserRunCode` 的执行环境与回执和 Kong WebView 有差异。`webSocket` 需要按 JS 引擎管理连接、队列与释放。[浏览器契约](../../../../plugins/docs/toolpkg_developer_documentation/04_modules/network.md#toolpkg-api-200-浏览器与-websocket-边界)
- **聊天执行。** `cancel`、`agentStatus`、`createNew`、`promoteToRoot` 和 `stopService` 涉及身份、执行状态、父子聊天及服务生命周期。发送、续跑、定时、附件和消息事件需要核对运行状态及持久化。[聊天排序与其余候选](06_v2_chat_reorder.md)
- **界面、资源和运行上下文。** `UI.getPageInfo` 允许指定窗口，Kong 当前 UI 快照来自焦点页面。窗口枚举、切换和 `runSubAgent` 需要对齐窗口身份及会话。`ToolPkg.getConfigDir` 和 `readResource` 有共用宿主入口，本地数据目录、Space 数据目录与 `getCallerParticipantId` 需要定义独立的归属。配置、存储、跨上下文事件和外部运行能力按宿主设计核对。[待定宿主设计](host_design_decisions.md)
- **依赖与跨包调用。** `requires`、`optional_requires`、`public_api`、工作流和角色卡安排在宿主接口之后。[依赖与调用设计](host_design_decisions.md#1-插件依赖与启用顺序)

## 验证

Ubuntu 上用 Node `v24.22.2` 运行 `toolpkg_operit2_compat`、`workspace_change_context` 和 `web_visit_blocking`，共 37 项通过。新增用例检查 TTS 配置 ID 的工具路由、字段、旧设置调用和错误传播，以及聊天排序和 v1 浏览器代码入口。回归使用实际 JS 构建脚本与宿主替身。真实 QuickJS 和 Room 的排序用例已写入 Android 测试，设备执行待验收。

[DONE]

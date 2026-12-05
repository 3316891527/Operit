# v2 常用接口

以 Operit2 `70439c78` 的 32 份公开 SDK 声明和对应宿主实现为基准。签名与行为可映射到 Android 宿主的方法按 `2.0.0` 接入，调用参数和回执沿用已存在的实现。

## 接入范围

- `Tools.Net` 接入常用浏览器操作、浏览器文件选择及 `uploadFile`。上传路径使用 v2 Android 文件根。
- `Tools.System` 接入设备与应用管理、系统设置、位置、通知、蓝牙、音乐，以及终端的 `close` 和 `input`。
- `Tools.UI` 接入基础控件和手势操作。`clickElement` 的 `bounds` 与 `index` 重载按 v2 参数转发。
- `Tools.Chat` 接入服务启动、查询、切换、改标题和删除。`updatePinned`、`updateLocked`、`updateGroup` 按当前调用的 API 版本和目标聊天 ID 写入 Kong 的普通对话记录。
- `CryptoJS.binary` 接入随机字节、二进制 MD5、AES-128-ECB 加密和解密。

## 剩余接口

以下为第五批交付时的候选。最新实现范围和宿主差异见[第六批宿主核对](07_v2_tts_and_host_boundaries.md#后续接口)。

- **插件、依赖与目录。** `requires`、`optional_requires`、`public_api`、`registerApi`、`callDependency`、跨包资源、工作流和角色卡提供者，以及 `Catalog` 和 `getToolCatalog` 的可见范围。
- **聊天执行与记录。** `sendMessage`、流式发送、`call`、`cancel`、定时消息、续跑、附件、扩展数据和参与者身份涉及执行队列与持久状态。`createNew`、`agentStatus`、`reorder`、`promoteToRoot`、`stopService` 涉及分支、运行状态、排序或服务生命周期。
- **浏览器、网络与终端。** `startBrowser`、`stopBrowser`、userscript、`browserRunCode` 涉及 WebView 会话与运行能力。`webSocket` 涉及连接句柄和清理。终端创建、会话查询和执行涉及类型、配置、回执及流的取消。
- **界面、事件与运行上下文。** `getPageInfo`、`listWindows`、`focusWindow` 和 `runSubAgent` 需核对目标窗口与自动化会话。Compose DSL、悬浮窗、插件 Hook、AI Provider、`RuntimeContext.withContext` 涉及各宿主生命周期。
- **配置、存储与平台能力。** `PluginConfig`、`Storage`、`SoftwareSettings`、本地与 Space 数据目录需定义包归属和访问权限。VFS、Wasm、Edge 和外部 SDK 需明确 Android 平台支持方式。
- **模型与语音。** `Models.listSummaries`、`Tts`、`Stt` 需对齐配置身份、模型能力、凭据范围及语音请求和结果。

详细决策记录见[待定宿主设计](host_design_decisions.md)。

## 验证

33 项 Node 回归和 9 项独立 JVM 回归通过，覆盖旧版分派、异步归属、上传参数、聊天元数据和二进制加密向量。Android 设备上的四版本集成和 Operit2 插件原包导入运行待验收。

[DONE]

# 第九阶段：单机二代宿主缺口

基线 `cd5ba7b22`，对照 `e5b7d9ac2` 的 2.0.0、2.0.1。按入口与实际消费点验收，不用空实现、返回常量或登记成功代替业务结果。

- 运行时：13 个全局接口与本地路由。验证调用结束后的 IPC、同名包隔离、配置并发与失败、真实二进制回执。
- 聊天：9 项。区分修订与当前消息、准备与投递、定时与立即执行、模型流与聊天流；观察和取消要能释放。
- 扩展：4 项登记的消费端及权限请求列举、答复。遵守调用者身份和原生授权，避免权限回调递归。
- 设备和显示：单机窗口枚举与聚焦、保存、MediaStage、7 个浮窗操作。媒体只在用户授权和活跃窗口范围内执行。

角色卡、工作流及其他二代内置包的 `public_api` 不属于本轮。后续用统一依赖解析、保留包身份和原生业务提供者，不能用假包占位。多设备、WebView 的十个返回差异不计入本表。保留 Debug 门禁。

## 接线清单与边界

| SDK 入口 | 数量 | 业务消费和限制 |
| --- | ---: | --- |
| `RuntimeContext.register`、`RuntimeContext.withContext`、`withContext` | 3 | 通过同包 IPC 向目标实例传递环境与函数。回调绑定初始运行时和实例键，不允许跨包借用主实例。目标函数需有可序列化源码，UI 目标需在运行。 |
| `PluginConfig.use`、`PluginConfig.flush` | 2 | 默认 `config.json` 和具名文件位于本包配置挂载。模块共享当前调用内的加载任务和代理，顶层赋值与删除合并写入，显式刷新及正常调用结束等待写队列。同名文件并发写不提供跨引擎字段合并。 |
| `AbortController`、`console.verbose`、`getCallerParticipantId`、`getToolCatalog` | 4 | 取消原因、单次事件、分级日志及当前注册工具与可解析参数。参与者仅取宿主事件实际携带的标识；没有标识时返回 `undefined`，不把角色卡名当参与者。 |
| `CryptoJS.binary.randomHex`、`md5`、`encryptAesEcb`、`decryptAesEcb` | 4 | 依二代现有二进制协议处理 Base64 和十六进制；随机数长度 1–64 字节。使用平台标准库，仅用于已有协议互通。 |
| `ToolPkg.route` | 1 | 本机方法、异步生成器、接收者与提前取消；不注册远程 Binding。 |
| `Tools.Chat.getMessageRevision`、`reorder`、`promoteToRoot` | 3 | Room 指定时间戳与答案索引，读取不切换当前答案；重排只交换选中记录的位置。提升分支不复制历史。拒绝子代理会话写入。 |
| `Tools.Chat.deliverPrepared`、`scheduleMessage`、`listScheduledMessages`、`cancelScheduledMessage` | 4 | 对已到期正文按时间戳去重，区分通知与入库。按包隔离任务；支持事先准备文本或经目标聊天非持久轮次生成回复；WorkManager 只接收标识，实际触发时间受 Android 后台限制。每包最多 1024 条记录，非精确闹钟。 |
| `Tools.Chat.sendMessageStreaming`、`watchExtensions` | 2 | 真实轮次分块构造部件快照，定稿后再读提交记录。支持普通 `submit/execute` 纯文本；引用、附件、指定参与者、续接、仅记录、工具边界拆分与取消终态未实现完整等价。扩展观察仅返回本包会话级数据，支持父会话筛选。 |
| `ToolPkg.registerCoreCommand`、`registerManifestExtension`、`registerMessageStreamTransform` | 3 | 核心命令通过 `execute_cli_command` 现有参数数组执行，内置名称优先且拒绝冲突，选择器只交付结构。清单仅向匹配的已启用声明依赖派发。展示规则以批次预编译，只投影聊天时间线 AI Markdown 文本节点和思考块，不改落盘或工具参数；不等价于逐字符跨节点匹配。 |
| `ToolPkg.registerToolPermissionHook`、`ToolPkg.toolPermissions.list`、`respond` | 3 | 仅已启用且注册审批的包，在打开完整页面或首次列举时经过独立原生授权；只发布带归属的聊天询问。答复检查聊天与请求标识，单次消费；会话许可匹配同一聊天及相同工具参数，禁用呈现者撤销。原生确认不撤除。 |
| `Tools.UI.listWindows`、`focusWindow` | 2 | 可见范围是应用任务和本包浮窗。清除选择或关闭本包其余浮窗不影响其他插件；不提供全设备任意窗口控制。 |
| `ctx.saveFile`、`ctx.UI.MediaStage` | 2 | 使用系统新建文档选择器返回 URI，取消后不写文件；媒体舞台支持参与者、当前头像、内容区和受控相机预览。 |
| `ToolPkg.ui.floatingWindows.record`、`recordingLevel`、`recordingHasSpeech`、`finishRecording`、`cancelRecording`、`setFullscreen`、`captureCameraFrame` | 7 | 窗口所属包与可见性检查。录音需前台确认，单声道 16 kHz PCM16 WAV，最长 20 秒，语音判断为音量阈值。隐藏或关闭丢弃录音、停止预览。相机只在用户点选后启用，帧为当前包临时文件。全屏切换保留会话；不支持 `applicationOnly`。 |

## 浮窗媒体分层

- 窗口宿主管理可见性。隐藏或关闭时，在同一次主线程操作内撤销预览和录音；重新显示不会自动开启摄像头。
- 媒体层负责原生同意、系统权限、预览会话和相机资源。一次授权只对应发起操作的窗口与舞台，失效的请求和旧画面不可复用。
- Compose 通过已有渲染入口接收窗口的相机会话，负责预览纹理、可见区域取帧与按钮。普通嵌入渲染不获得窗口相机，服务层不引用应用 UI 内部的状态容器。

## 复验

- 脚本：`node --test ci/test/toolpkg_business.test.cjs ci/test/toolpkg_contract.test.cjs ci/test/toolpkg_sdk_inventory.test.cjs ci/test/workspace_change_context.test.cjs tools/toolpkg/tests/ui-registration.test.mjs`。独立 UI 与主脚本上下文夹具覆盖首帧结束后跨引擎往返、冷启动登记、原页面目标键和包隔离，不加载社区脚本。
- JVM：`./gradlew :app:testDebugUnitTest --tests '*ToolPkg*' --tests '*ChatToolApprovalsTest' --tests '*PlatformCommandExecutorTest'`。关注清单字段保留、旧包升级、权限重复与越界答复、显示规则非法输入、配置异常写、WAV 回读、窗口隐藏与关闭。
- 真机：在 Debug 包中尝试小鲸鱼设置页启停、具名配置修改后重开、审批或语音窗口关闭后确认不再采集。生成和定时消息需要单独用临时会话复核。隔离测试不替代完整 Android 构建或插件可用性结论。

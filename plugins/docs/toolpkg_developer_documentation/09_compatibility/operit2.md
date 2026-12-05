---
title: Operit2 插件兼容
---

# Operit2 插件兼容

Kong `2.0.0+3` 起接受声明 ToolPkg API `2.0.0` 的插件包。接口以 [Operit2 SDK `70439c78`](https://github.com/AAswordman/Operit2/tree/70439c78e782232ca217c8275f695026a9622d18/plugins/types) 为准。市场中的 API 版本判断用于确认插件可加载，实际运行取决于插件使用的接口和宿主权限。

`manifest.json` 的 `api_version` 填写 `2.0.0`，`main` 指向包内的编译产物，例如 `dist/main.js`。包内模块可以通过 `Tools` 或 `tools` 使用下列接口。

## Android 上可用的工具

- `Tools.Files` 可读取文本、分段和二进制内容，列出目录、判断存在和查询文件信息。写入接口支持 `write`、`writeBinary`、`mkdir`、`deleteFile`、`copy`、`move`。另有 `zip`、`unzip`、`download`。
- `Files.apply`、`create` 和 `edit` 复用宿主文件修改工具，返回 `FileApplyResultData`。`open` 和 `share` 将文件交给 Android 处理。
- `Files.find` 接受 `max_depth`、`use_path_pattern` 和 `case_insensitive`。`Files.grep` 接受 `file_pattern`、`case_insensitive`、`context_lines` 和 `max_results`。两者通过前两个参数指定搜索路径和模式。
- 文件接口接收 `/sdcard`、`/storage/emulated/0` 和 `/data` 下的绝对路径，由现有 Android 文件工具检查访问权限。
- `Files.write` 的操作回执位于 `result.operation`，直接写入时 `aiDiffInstructions` 为空字符串。压缩时第三个参数为 `include_root_directory`，下载时第三个参数可传 HTTP 请求头。
- `Tools.Net.http`、`httpGet` 和 `httpPost` 通过宿主发送普通 HTTP 请求。对象正文按 JSON 序列化，字符串正文按 UTF-8 原样发送，并使用调用方指定的 `Content-Type`。默认正文类型为 `application/json; charset=utf-8`。
- 普通 HTTP 返回 `statusCode`、文本 `content` 和原始字节的 `contentBase64`。`responseType` 和 `validateStatus` 遵循所对照的 Operit2 快照，均返回同一结果结构，业务代码可按 `statusCode` 判断结果。Kong 的 `url` 字段对应请求地址。
- `Tools.Net.visit` 提取页面内容。可传 URL，也可传 `visit_key` 与从 1 开始的 `link_number` 访问已提取的链接。
- `Tools.Net` 可调用 `browserNavigate`、`browserNavigateBack`、`browserClose`、`browserCloseAll`。`browserDialog` 的 `get` 查询当前对话框，`accept` 可提交提示框文本，`dismiss` 取消当前对话框。
- `Tools.System.setClipboardText(text)` 将非空字符串写入 Android 系统剪贴板，返回宿主确认文本。

## 媒体注册

- `Tools.Media.register({ type, base64, mimeType? })` 支持 `image`、`audio` 和 `video`，接收裸 Base64 或 data URL。音频和视频的 MIME 分别以 `audio/` 和 `video/` 开头，非空显式 MIME 优先于 data URL 中的 MIME。
- `Tools.Media.registerFromPath({ type, path })` 使用 `/sdcard`、`/storage/emulated/0` 或 `/data` 下当前应用可读的普通文件。支持的音频扩展名为 `mp3`、`wav`、`m4a`、`aac`、`flac`、`ogg`、`opus`，视频为 `mp4`、`mkv`、`mov`、`webm`、`avi`、`m4v`。
- 两个方法返回 `id`、`mimeType` 和可放入插件结果的 `link`。图片另有 `width` 和 `height`，取入池后实际使用的尺寸。Kong 媒体输入上限为 20 MiB。

## 浏览器、系统与聊天

- `Tools.Net` 支持浏览器点击、拖拽、悬停、表单填写、选择项、文本输入、键盘、等待、快照、截图、标签页、视口调整、控制台、网络请求和页面求值。由 Android WebView 执行。
- `Tools.Net.uploadFile(options)` 发送 multipart 请求。`browserFileUpload({ paths })` 向浏览器文件选择器提交文件，省略 `paths` 取消选择。两个方法的文件路径遵循 Android 文件接口的本机路径约束。
- `Tools.System` 支持设备和应用信息、系统设置、定位、通知、蓝牙和音乐播放。终端支持 `close` 和 `input`。各项操作使用 Kong 已有的 Android 权限和服务。
- `Tools.UI` 支持 `tap`、`longPress`、`pressKey`、`swipe`、`setText` 和 `clickElement`。
- `Tools.Chat` 支持 `startService`、`listAll`、`listChats`、`findChat`、`switchTo`、`updateTitle`、`deleteChat`、`getMessages` 和 `getMessagesRange`。`updatePinned`、`updateLocked` 和 `updateGroup` 更新已经存在的普通对话。分组可以传 `null` 移到根目录，成功时返回空字符串。

- `Tools.Chat.reorder(chatIds)` 按数组位置更新普通对话的显示顺序，从 0 开始，保留原文件夹、分组及其他元数据。重复、不存在或属于子代理的 ID 会使整个批次失败。成功返回空字符串。
- `Tools.Tts.getCurrentConfigId()` 返回 `{ configId }`，即应用当前使用的 TTS 配置 ID。当前选择的配置缺失或无法读取时，调用返回错误。

浏览器会话和 WebSocket 的平台差异见[浏览器契约](../04_modules/network.md#toolpkg-api-200-浏览器与-websocket-边界)。

## 二进制加密

`CryptoJS.binary` 提供 `randomHex(length)`、`md5(base64)`、`encryptAesEcb(base64, keyHex)` 和 `decryptAesEcb(base64, keyHex)`。哈希和 AES 使用标准 Base64 表示的字节数据。随机长度为 1 到 64 字节，AES 接受 32 个十六进制字符组成的 AES-128 密钥，按上游协议处理 PKCS#7 填充。

其他接口和原包验证进度记录在仓库中的兼容计划。主题配置使用 Kong 的自定义主题功能。
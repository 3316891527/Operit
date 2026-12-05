# v2 媒体注册

## 原本状况

Operit2 的 `Tools.Media` 将图片、音频或视频注册到宿主媒体池，返回可写入插件结果的媒体链接。Kong 已有媒体池与链接消费逻辑，ToolPkg API v2 需要对应的注册入口和结构化回执。

## 接入范围

- `Tools.Media.register({ type, base64, mimeType? })` 接收裸 Base64 或 data URL。非空的显式 MIME 优先于 data URL 中的 MIME。
- `Tools.Media.registerFromPath({ type, path })` 接收 Android 文件根下当前进程可读的普通文件。宿主检查解析后的路径，读取大小受上限约束。音频和视频按 Operit2 的扩展名表识别 MIME。
- 注册在 IO 线程执行。媒体输入上限为 20 MiB，图片按 Kong 媒体池规则缩放和编码，返回已注册图片的 MIME 与尺寸。
- 回执含 `id`、`mimeType`、`link`，图片额外返回 `width`、`height`。链接可由 Kong 的聊天媒体解析器识别。两个入口均要求活跃的 `2.0.0` 调用。

## 验证

Node 回归覆盖 API 版本隔离、异步回执、参数错误和会话清理，共通过 26 项相关检查。独立 JVM 通过 6 项输入回归，覆盖 Base64 与 MIME、Android 路径约束及文件大小边界。

`ToolPkgMediaRegistrationAndroidTest` 通过 QuickJS 调用两个注册方法，再从聊天媒体解析器读取回执对应的媒体。该用例和上游插件原包待 Android 设备验收。

[DONE]

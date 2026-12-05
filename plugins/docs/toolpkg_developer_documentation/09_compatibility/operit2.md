---
title: Operit2 插件兼容
---

# Operit2 插件兼容

Kong `2.0.0+3` 起接受声明 ToolPkg API `2.0.0` 的插件包。接口以 [Operit2 SDK `70439c78`](https://github.com/AAswordman/Operit2/tree/70439c78e782232ca217c8275f695026a9622d18/plugins/types) 为准。市场中的 API 版本判断用于确认插件可加载，实际运行取决于插件使用的接口和宿主权限。

`manifest.json` 的 `api_version` 填写 `2.0.0`，`main` 指向包内的编译产物，例如 `dist/main.js`。包内模块可以通过 `Tools` 或 `tools` 使用下列接口。

## Android 上首批可用的工具

- `Tools.Files` 可读取文本、分段和二进制内容，列出目录、判断存在和查询文件信息。写入接口支持 `write`、`writeBinary`、`mkdir`、`deleteFile`、`copy`、`move`。另有 `zip`、`unzip`、`download`。
- 上述文件接口接收 `/sdcard`、`/storage/emulated/0` 和 `/data` 下的绝对路径，由现有 Android 文件工具检查访问权限。未适配的虚拟挂载会报错。
- `Files.write` 的操作回执位于 `result.operation`。直接写入不生成差异，`aiDiffInstructions` 为空字符串。压缩时第三个参数为 `include_root_directory`，下载时第三个参数可传 HTTP 请求头。
- `Tools.Net` 可调用 `browserNavigate`、`browserNavigateBack`、`browserClose`、`browserCloseAll`。`browserDialog` 的 `get` 查询当前对话框，`accept` 可提交提示框文本，`dismiss` 取消当前对话框。

这是 v2 SDK 的首批覆盖范围。依赖其他接口的插件可参照源码中的兼容计划判断进度。`Theme` 位于适配范围之外，自定义主题使用 Kong 的主题功能。
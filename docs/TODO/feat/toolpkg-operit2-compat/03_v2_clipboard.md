# v2 剪贴板写入

## 原本状况

Operit2 在 `Tools.System` 提供 `setClipboardText(text)`。Android 通过 `ClipboardManager` 写入系统剪贴板。[上游 System 声明](https://github.com/AAswordman/Operit2/blob/70439c78e782232ca217c8275f695026a9622d18/plugins/types/system.d.ts)

## 实现与验收

- 通过 ToolPkg API `2.0.0` 的 `Tools.System` 接入写入方法，由宿主校验当前调用版本及非空文本。
- Node 运行时回归覆盖 `1.0.0`、`1.0.1`、`1.1.0` 和 `2.0.0` 的方法分派、异步恢复后的调用 ID、文本及宿主错误传递。
- `node --test ci/test/toolpkg_operit2_compat.test.cjs ci/test/web_visit_blocking.test.cjs` 通过 22 项。Android 实机剪贴板写入待验证。

[DONE]
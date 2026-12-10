---
repo: https://github.com/3316891527/Operit
branch: ci/release-2.0.0-plus7
version: 2.0.0+7
versionCode: 95
---

# 2.0.0+7 发行准备

将 #363–#372 汇入 `dev`，#321 的 OP2 接口继续由独立 PR 跟踪。

更新 Android 版本和发行说明，通过发布同步 PR 将 `dev` 同步到 `main`。签名发行从同步提交运行 `:app:verifyCiPreviewRelease` 和 Android 回归任务，以 `v2.0.0+6` 生成增量包。

首次签名运行取消后，补入 OpenAI Responses 请求体的有界 UTF‑8 写出与 Markdown 独立编译修复。前者核对 Android JSON 字节、固定请求长度、大字段的写出缓冲及断写后的重发；后者用应用同版本 Jsoup 执行锚点与折叠块回归。

公开发行和附件以 [Operit-Kong-patch](https://github.com/3316891527/Operit-Kong-patch/releases) 为准。

[发布流程](../../../../ci/distribution/updates/README.md) · [更新说明](../../../../ci/distribution/updates/releases/2.0.0+7.md)

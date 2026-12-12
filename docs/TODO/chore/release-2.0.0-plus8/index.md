---
repo: https://github.com/3316891527/Operit
branch: ci/release-2.0.0-plus8
version: 2.0.0+8
versionCode: 96
---

# 2.0.0+8 发行准备

将 #377–#383 合入 `dev`，不包含 #321 的 Operit2 接口。Astra 上传处理接入拆分后的 OpenAI 请求执行器，保留取消处理和流式请求计长。

通过发布同步 PR 将 `dev` 同步到 `main`，从同步提交运行 `:app:verifyCiPreviewRelease`，以 `v2.0.0+7` 为增量基线。公开发行和附件以 [Operit-Kong-patch](https://github.com/3316891527/Operit-Kong-patch/releases) 为准。

[发布流程](../../../../ci/distribution/updates/README.md) · [更新说明](../../../../ci/distribution/updates/releases/2.0.0+8.md)

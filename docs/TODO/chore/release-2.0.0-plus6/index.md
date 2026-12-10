---
repo: https://github.com/3316891527/Operit
branch: ci/release-2.0.0-plus6
version: 2.0.0+6
versionCode: 94
---

# 2.0.0+6 发行准备

- 将 #348–#360 合入 `dev`。OP2 接口由 #321 独立跟踪。
- 将 Android 版本升至 `2.0.0+6`，versionCode 升至 `94`，更新仓内发布说明。
- 通过发布同步 PR 将 `dev` 同步到 `main`。发行构建从 `main` 运行 `:app:verifyCiPreviewRelease`，以 `v2.0.0+5` 的已公开 APK 生成并验证增量包。
- 发版记录以 Build 工作流和发行仓库实际公开的附件为准。

[发布流程](../../../../ci/distribution/updates/README.md) · [更新说明](../../../../ci/distribution/updates/releases/2.0.0+6.md)

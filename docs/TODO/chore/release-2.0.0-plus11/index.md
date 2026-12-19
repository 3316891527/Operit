---
repo: https://github.com/3316891527/Operit
branch: ci/release-2.0.0-plus11
version: 2.0.0+11
versionCode: 99
---

# 2.0.0+11 发行准备

本次包含 #402 的 Astra 持久推理兼容与请求详情、#404 的长工具回合内存和显示修复、#405 的工作区文件打开与管理、#406 的主题设置和工作室 GIF。未合并的 #403、#321 不在本次范围内。

四项变更已合入 `dev`，逐项校验合并树及九种语言资源。通过发布同步 PR 将 `dev` 合入 `main`，以 `v2.0.0+10`（98）为增量基线，使用 `:app:verifyCiPreviewRelease` 验证签名和生成增量包。版本产物以[发行仓库](https://github.com/3316891527/Operit-Kong-patch/releases)公开附件为准。

[发布流程](../../../../ci/distribution/updates/README.md) · [更新说明](../../../../ci/distribution/updates/releases/2.0.0+11.md)

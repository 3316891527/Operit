---
fork: https://github.com/3316891527/Operit
branch: fix/sandbox-file-preview
base: dev
---
# 沙箱附件链接预览

内嵌图片已经能读取本机终端输出，点击同一来源的普通 Markdown 附件却被识别为外链。聊天和文档中的附件应直接在应用内预览，不能交给系统解析 `sandbox:`。

[受限读取与预览](01-preview.md) 只处理本机输出目录中的单个文件。不改变工作区权限、网页打开方式、远端下载或编辑器保存行为。独立提交到 dev。

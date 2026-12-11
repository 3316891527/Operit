# Operit Kong

[下载 APK](https://github.com/3316891527/Operit-Kong-patch/releases/latest/download/app-kong.apk) · [发行记录](https://github.com/3316891527/Operit-Kong-patch/releases) · [English](README.md)

Operit Kong 是一个开源的 Android AI 工作台。可以把任务分给多个子代理，在聊天里填写表单，也能查看对话改动了哪些项目文件。Kong 有自己的 Android 安装包和更新渠道。

## 在 Kong 里能做什么

### 让多个子代理分担任务

可以为子代理配置提示词和可用模型。主代理负责分派任务、选择传给子代理的对话背景并收集报告。在任务树里能看到进度、工具记录和独立子会话，也可以补充要求、停止任务或继续已有工作。

回复期间，可以把下一条消息连同附件放进待发送队列。需要补充当前任务时，可用「引导当前轮」，在这轮能接收新输入时把要求交给 AI。

### 在聊天里填写表单

原生 A2UI 卡片能显示表单、选项、表格、图表和进度。任务等待填写时，直接在聊天里提交结果。任务运行期间，卡片也能随数据更新。

### 在手机上处理项目文件

工作台可以浏览和编辑文件，也能打开终端与浏览器会话。把聊天绑定到项目后，可以回看文件变更并逐段审阅差异。工作区可预览带锚点和折叠块的 Markdown、受支持的 Mermaid 图表、CSV 和 TSV 表格、SQLite 库结构、字体和 `.oktheme` 主题包。终端长命令可以按任务 ID 查询或取消。

### 给角色制作自己的主题

主题工作室能预览聊天、导航和常用控件，调整配色、字体、背景和组件样式。可以在设计界面调整属性，也可以直接编辑 JSON 和 JavaScript。不同角色可保存各自的主题，整个主题工程可通过 `.oktheme` 分享。[主题制作手册](docs/doc-src/feature-protocol/theme_authoring_guide.md)

### 管理模型、用量和记忆

给聊天、总结等功能分别分配模型，在用量面板查看单次请求的 Token、费用和首字延迟。用不同的记忆空间整理记忆条目和关系。通过原生 JSON 导出，可以连同主对话一起保留子代理任务树。

## 安装与更新

1. 在 Android 8.0 或更高版本的 64 位 ARM 设备（`arm64-v8a`）上安装 `app-kong.apk`。
2. 打开「模型与参数配置」添加模型。可连接云端提供方、自定义兼容端点，也可配置 MNN 或 GGUF 本地推理。
3. 根据要使用的工具授予所需权限。应用提供普通、管理员和 Root 三种权限模式。

已安装 Kong 正式发行版时，可以下载完整 APK 覆盖升级。从上游 Operit 迁入时，请先在原应用导出备份，再到 Kong 导入并核对。「设置 → 关于 → Beta 计划」决定应用内的更新检查是否包含 `+N` 补丁版。[安装与迁移说明](ci/distribution/updates/releases/2.0.0.md#安装与升级说明)

## 构建与贡献

- 从本仓库构建 Android 应用。[编译指南](docs/doc-src/dev-core/BUILDING.md)
- 在本仓库反馈问题，开发 PR 提交到 `dev`。[问题反馈](https://github.com/3316891527/Operit/issues) · [贡献指南](docs/doc-src/dev-core/CONTRIBUTING.md)
- 为 Kong 编写扩展。[ToolPkg 格式](docs/TOOLPKG_FORMAT_GUIDE.md) · [脚本开发](docs/SCRIPT_DEV_GUIDE.md)
- 查看随 Kong 2.0.0 交付的完整功能变化。[2.0.0 变更总览](ci/distribution/updates/releases/2.0.0.md)

## 项目来源与许可证

Kong 源自 Operit 的 Android 版。感谢上游项目和所有为 Operit、Kong 提供代码、文档及反馈的贡献者。[Operit 上游项目](https://github.com/AAswordman/Operit)

主体代码采用 GNU LGPL v3。工具、示例和第三方组件以各自的许可证为准。[LICENSE](LICENSE)

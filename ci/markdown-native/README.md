# Markdown 核心检查

该目录验证生产 Kotlin 全文语法和 C++ 原生流解析器，不启动 Android 应用。

## 执行

准备 Gradle 8.13 的 lib 目录、JDK、Python 3.11 或更高版本、curl、sha256sum 和 g++ 后，在仓库根目录运行。Kotlin 检查按应用版本目录从主工程使用的阿里云 Central 镜像下载 Jsoup 并校验 `jsoup.sha256`，用于编译和执行显式锚点、折叠块的解析用例。升级 Jsoup 时同步更新校验文件。

```sh
bash ci/markdown-native/run-core.sh /path/to/gradle-8.13/lib
bash ci/markdown-native/run-stream.sh
```

Kotlin 检查直接编译生产类型枚举与稳定片段边界分类函数，覆盖新增类型的块级、行内语义和 JNI 序号兼容性；同时覆盖任务前缀、表格对齐与竖线、链接标题、资源地址、引用式语法、Setext 标题、目录、脚注、嵌套容器和受保护范围。C++ 检查调用实际生产解析器，检查转义、公式、样式、链接、图片、列表、引用和代码保护在各个分片位置的结果。

输出只保存在临时目录并在退出时删除。Android Tests 的核心作业执行这两项检查和既有 Mermaid 核心检查。CI 单独缓存 Gradle 官方发行 ZIP 和 Jsoup JAR，不缓存解压后的工具或编译产物。Gradle 版本和摘要取自 Wrapper 配置，Jsoup 版本取自版本目录；缓存命中也必须通过校验。脚本第二个参数可指定已创建的归档目录，省略时只使用临时目录。

这些检查不证明 Compose 视觉效果、设备字体、媒体加载和手势已经验收。编辑器初始位置的设备回归位于 WorkspaceEditorInitialLineTest。新增语法范围与设备验收记录见 [Markdown 扩展检查与验收](../../docs/TODO/feat/markdown-mermaid-preview/06-extension-validation.md)。
# 文件与网络接口

## 原本状况

Operit2 首批适配已有 Android 文件读写和浏览器会话。上游插件还通过 `Tools.Net.http` 请求日常服务，文件工具则需要搜索、应用修改和交给宿主打开或分享。

## 实施

- 让 v1 与 v2 的 HTTP、网页读取工具共用现有参数转换和宿主路由，保留每次调用的上下文。
- 复用 Android 的文件创建、编辑、搜索、打开和分享工具，在 v2 文件入口解析路径及选项。
- 用 Operit2 的消息调试转储源码验证注册和运行时 Hook，向宿主提交测试数据并核对文件内容。

## 验收

- 覆盖 JSON 请求体、字符串请求体、二进制响应、HTTP 状态、网页按链接编号访问，以及宿主错误传递。
- 覆盖文件路径边界、查询参数和文件操作回执。
- 分别记录本地运行时、Android CI 和设备验证结果。

## 本地验证

- `node --test ci/test/toolpkg_operit2_compat.test.cjs ci/test/web_visit_blocking.test.cjs` 通过 20 项，覆盖 HTTP 参数、状态和回执、网页链接编号、文件路径、搜索选项及旧版调用。
- 独立 JVM 运行 `StandardHttpToolsTest`，通过 3 项 MockWebServer 测试，验证 JSON、UTF-8 字符串、显式媒体类型、空请求体和非 2xx 二进制回执。
- 以 Operit2 `70439c78` 的 `debug_msg_dump` 原样源码生成 `dist/main.js`，在 Node 运行仓库的脚本执行与注册桥，使用宿主替身和合成消息覆盖注册、配置路径、`after_prepare_history`、`onPromptFinalize` 与两次写入。
- Android CI 和设备上的原包导入、文件权限、应用打开与分享、网页读取待验收。HTTP 重定向结果的 `url` 在 Kong 中对应原始请求地址，最终地址的对齐留待后续处理。

[DONE]

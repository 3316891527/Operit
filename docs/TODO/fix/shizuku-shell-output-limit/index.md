---
fork: https://github.com/3316891527/Operit
branch: fix/shizuku-shell-output-limit
base: d99bc3b92d683e6fecd3b0634e7fb7758a25bd55
---

# Shizuku 一次性 Shell 输出上限

设备崩溃栈指向 `drainDescriptor()` 中的 `StringBuilder.append()`。原实现累积一次性命令的全部 stdout 和 stderr，普通 Shell 的 256 KiB 输出配额只传给了 Root 路径。设备当时距离 Java 堆上限约 520 KiB，触发命令与此前堆占用来源待确认。

## 输出规则

- 普通 Shell 工具调用对 stdout 和 stderr 各保留末尾 256 KiB 原始数据，超限时附加截断提示。
- 显式请求更大缓冲区的调用可使用该 stdout 配额，stderr 最多保留 256 KiB。工作区通过 16 MiB 配额接收 10 MiB 文本的 Base64 和结束标记。
- Shizuku 内部一次性命令的 stdout 上限为 16 MiB。超限时释放缓存并继续消费管道，返回失败、空 stdout、捕获上限说明和实际命令退出码。
- 读取时按需分配 8 KiB 分块。结果按 UTF-8 连续解码，解码期间逐块释放原始字节，并保留 Shizuku 输出的尾部空白。Root 独立执行复用缓冲区，结算时去除输出尾部空白。

## 验证

`ShellOutputBufferTest` 与 `IsolatedShellCommandTest` 共 26 项，在 OpenJDK 17、Kotlin 2.2.21、协程 1.10.2 下使用 `java -ea -Xmx32m` 全部通过。覆盖环形分块顺序、跨块 UTF-8、截断、取消和 Root 进程生命周期。

宿主验证编译了生产执行器、Shizuku 13.1.5 AIDL 和 Android 测试替身。32 MiB 堆下原版在 `drainDescriptor()` 重现 OOM，修复版读完两路各约 32 MiB 的合成输出并保留各 256 KiB，内部超限时也读到 EOF 后报告失败。模拟工作区负载的约 13.5 MiB ASCII 输出在 36 MiB 堆下完整返回，16 MiB 带非 ASCII 结束标记的输出在 72 MiB 堆下完整返回。生成最终 `String` 仍消耗与结果长度相关的堆空间，后者在 64 MiB 宿主堆下分配失败。设备 ART 的内存峰值待复验。

实现和宿主回归 [DONE]。全量 Debug 构建与 Android JVM 回归由 CI 验证，设备复验待安装修复版。

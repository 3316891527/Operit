---
fork: https://github.com/3316891527/Operit
---

# 多进程崩溃记录中的工具调用与列表预取

12 月 9 至 10 日的 crash buffer 中有 33 条 Java fatal，涉及 20 个不同 PID。31 条直接报告 OOM，另一条调度异常的 cause 也是 OOM。3 份 Binder SIGABRT 属于已经记录 Java OOM 的进程。其余一条落在 Compose 列表预取的 `PausedCompositionImpl.resume()`。缓冲区没有记录每个进程的应用版本或堆对象留存链。

## 实施范围

- 对照 `dev` 的 `d99bc3b9`，限制普通和流式工具从请求到交付占用的并发资源，回收失败调用的 JS 回调。
- 在当前 Compose 1.10.4 中选择整项预组合。上游修正了可暂停预组合清理覆盖原始异常的问题。[AndroidX 变更](https://github.com/androidx/androidx/commit/6f06c54731)
- 核对同一进程多线程进入致命异常处理的路径，验证报告生成过程中再次抛错时的进程退出。
- 在同一 Android 构建中验证上述改动和此前的 QuickJS 分配计数、周期定时器修复。[PR #364](https://github.com/3316891527/Operit/pull/364)

## 对照与处置

- 通报含 19 个出现 OOM 的 PID。分配失败均报告 512 MiB 的 Java 堆上限，申请从 16 到 32,784 字节。文件枚举、协程恢复和 SSE 等堆栈指向当时申请内存的位置。3 份原生终止记录与此前同 PID 的 OOM 时间相隔约 1 至 10 分钟。
- 异步工具原本逐次创建 `Thread`，最终结果可在 JS 繁忙时排队。普通和流式工具现共享进程级的 32 个名额，覆盖解析、阻塞工具执行及最终结果交付。额度也容纳已有 27 项并发下载用例。超出容量的调用立即通过原生桥拒绝，JS 同步清除该调用登记的回调。引擎销毁时，所属工作随作用域取消，可中断的原生操作收到中断。
- Compose BOM `2026.02.01` 的 Foundation 和 Runtime 均为 `1.10.4`。`PausedCompositionImpl.resume()` 的 `finally` 可以覆盖组合内容抛出的原始异常。进程启动时选择 Foundation 的整项预取路径，内置列表与聊天自带的列表共用该设置。复杂列表项的预组合工作集中到一帧，滚动流畅度列入原机复验。升级依赖时重新检验该开关。
- 致命异常处理原先在标记、格式化和启动报告页全部返回后才执行退出。现在由首个线程生成报告，在 `finally` 执行退出。报告阶段本身抛错也能执行退出流程。

## 验证记录

- Linux ARM64、OpenJDK 17、Kotlin 2.2.21 和协程 1.10.2。6 项定向 JVM 回归通过，涵盖跨引擎容量、最终回调占位、27 项并发、引擎关闭中断、任务异常及并发崩溃处理。崩溃报告页用测试常量替身，退出回调由测试记录。
- `node --test ci/test/workspace_change_context.test.cjs` 共 6 项通过。同组用例在 `d99bc3b9` 的脚本上有 3 项失败，覆盖普通、流式原生派发异常和参数序列化异常。
- 固定 QuickJS/JNI 与调度器，仅替换打包的工具调用脚本。通过反射拒绝普通和流式调用各一次，原脚本剩余 3 个全局回调，修订后两个 Promise 均收到容量错误且登记数为 0。Linux 使用 Android 线程 ID 替身。
- 已核对 Foundation 1.10.4 发布 AAR 的字节码分支，关闭该标志后走 `performFullComposition`。Android 用例 `LazyPrefetchAndroidTest` 检查启动标志和来回滚动后的可见项，设备执行待补。
- 组合候选需在报告设备按原插件、权限、个人唤醒及日常负载运行约两小时，覆盖本次 tombstone 记录的最长约 89 分钟进程寿命。如再触发，按新时间戳与 PID 对齐应用日志、crash buffer 和 Java 堆留存数据。

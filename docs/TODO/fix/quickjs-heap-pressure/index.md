---
repo: https://github.com/3316891527/Operit
branch: fix/quickjs-heap-pressure
---

# QuickJS 内存计数、Java 代理回收与周期定时器

第三方应用日志中，两次分配失败经同一 ToolPkg 的定时回调进入 `Scanner.next()`，分别发生在正则匹配准备字符串和扩充字符缓冲区时。稍后文件输出流构造器申请 32 字节失败。崩溃页另报语音推理创建结果对象时申请 24 字节失败，Java 堆上限为 512 MiB。设备上的堆占用分布和 Scanner 的输入来源待核实。

## Java 代理的回收

宿主分配器先前只更新自己的当前与峰值字节数。QuickJS 用 `JSMallocState.malloc_size` 决定何时运行循环 GC，并在回收时处理弱引用和 `FinalizationRegistry`。旧实现让这个计数停在零，脚本已放开的代理可以一直占用 Java 注册表中的强引用。

分配与释放现在同步更新 QuickJS 的字节数和分配数。扩缩容只在成功后更新字节差额。宿主的峰值与限额使用同一份实际可用分配字节计数。[QuickJS 的 GC 触发条件](https://github.com/bellard/quickjs/blob/1febd3c32a91a246a452428b33020a4a5ebc2c21/quickjs.c#L1820)

## 定时器积压

脚本线程接收固定周期通知时，每次到期都可以再排入一个 Java 任务。零延时单次任务也可能在 `ScheduledFuture` 登记前结束，表中随后留下一项已完成的任务。

每个周期定时器在排队或执行同步回调时只保留一次通知，回调和本批 Promise 作业结束后可以接收下一次到期通知。单次定时器在回调前移除登记。取消、替换和关闭校验登记对象，独立定时器各自调度。此行为允许繁忙期间跳过过期的周期通知，已发起的异步 Promise 任务遵循原有调度。

## 验证

- Linux ARM64、OpenJDK 17、生产 JNI 与 Java 桥，QuickJS `1febd3c32a91`。固定脚本与调度器，只替换原生分配器。脚本保留 1 个可读 Scanner，另外 24 个临时 Scanner 使用后关闭并放开引用。后续普通 JS 对象分配结束后，旧分配器仍登记 25 个；修复版只登记 1 个，并能继续读取其内容。释放最后一个代理并再次分配后，设备回归用例在 Linux JNI 上验证登记数回到 0。
- 定时回调另以 262,144 字符的合成输入逐次读取 24 次。两版均读回完整内容。仅结束读取时，终结回调尚未发生；后续正常分配触发回收。临时代理的释放取决于解释器的回收时机。
- `QuickJsBridgeHeapTest` 的 3 项用例在 Linux 上直接加载 JNI。基线在分配计数和 Scanner 留存两项失败，修复版 3 项通过。第 3 项验证实例配额拒绝超额缓冲后仍能读取旧缓冲并成功执行小分配。Linux 回放用替身提供 Android 线程 ID 和日志接口。
- 使用相同的可控时钟暂停运行队列，同一计时器到期 1,000 次，旧版排入 1,000 项，修复版排入 1 项，恢复后下一周期可投递。QuickJS 模块的 15 项 JVM 回归通过，覆盖取消、重用 ID、关闭、抛错，以及已有的 Promise 和 JSON 行为。
- Android 可通过 `:quickjs:testDebugUnitTest` 和 `:app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=com.ai.assistance.operit.core.tools.javascript.QuickJsBridgeHeapTest` 运行对应回归。报告设备上应使用同一插件版本与唤醒配置，对照相近运行时长的 Java 堆变化和崩溃记录。

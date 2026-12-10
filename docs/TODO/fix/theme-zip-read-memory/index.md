---
fork: https://github.com/3316891527/Operit
branch: fix/theme-zip-read-memory
---

# 减少主题脚本 ZIP 读取分配

现场的 `ThemeScriptHost` 加载一项素材时在 `ByteArrayOutputStream.toByteArray()` 申请 1,209,792 字节失败。旧实现让可扩容的中间缓冲和素材数组同时占用堆空间。

使用 ZIP 条目解压大小分配单个结果数组。分配前检查条目和整包预算，读完时核对实际长度。使用实际压缩包和合成内存对照验证读取行为。

## 验证结果

- Linux OpenJDK 17 上的 27 项 JUnit 用例通过。覆盖未压缩和 Deflate 条目、逐字节还原、仅读清单以及条目和整包的解压预算。
- 对同一个含 1,209,792 字节素材的合成主题包，用 `ThreadMXBean` 统计生产 `read()` 每次调用的线程分配量。两轮测量均从约 5.42 MiB 降至 1.40 MiB，减少约 74%。每轮先预热 24 次，再测量 40 次。该对照统计累计分配字节，Android 设备上的堆占用需要单独测量。

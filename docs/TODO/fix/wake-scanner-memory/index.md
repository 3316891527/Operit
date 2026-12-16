---
repo: https://github.com/3316891527/Operit
branch: fix/wake-scanner-memory
---

# 个人化唤醒与 Java 桥扫描缓冲的内存开销

两份报告分别在 `frameSignal` 创建一帧、`Scanner.makeSpace` 扩大字符缓冲时分配失败。二者均接近 512 MiB 堆上限。堆栈只能确定申请失败的位置，不能说明此前的堆占用或两次故障是否相关。

- [复用唤醒分帧缓冲，保持模板兼容](01-wake.md)
- [约束 Java 桥扫描窗口，验证错误和关闭行为](02-scanner.md)

仅调整这两条分配路径，不调整唤醒阈值、匹配器、工具包脚本、句柄协议或应用堆上限。

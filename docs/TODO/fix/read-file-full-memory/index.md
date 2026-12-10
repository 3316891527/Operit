---
fork: https://github.com/3316891527/Operit
branch: fix/read-file-full-memory
---

# Android 本地全文读取的内存占用

`read_file_full` 的 Android 本地普通文本路径先取样，再把文件交给 `readText()`。取样中的长度查询出现在 Java 堆不足 1% 时记录的 OOM 堆栈。全文解码还会扩大字符累积缓冲，长文件需要多份字符空间。

改为从同一文件描述符取样和解码。解码器按固定大小写入字符块，最后合并为结果字符串。`FileContentData.size` 取该描述符读取到末尾的字节偏移。`text_only` 仍使用相同的文本检测规则。

回归覆盖空文件、二进制样本、UTF-8 跨取样及分块边界、畸形 UTF-8、取消后重读，以及全文等于单块长度。真机对照使用合成文本和相同的 Java 堆参数，记录读取结果、分配量和耗时。原现场 OOM 仍待复测。
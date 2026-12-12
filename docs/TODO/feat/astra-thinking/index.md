---
fork: https://github.com/3316891527/Operit
branch: feat/astra-thinking
---
# GPT-6.3 Astra 思考预设

为 OpenAI Chat 与 Responses 单独匹配 GPT-6.3 Astra，保留 6.2 及更早规则。只处理档位、请求注入和未编辑的内置配置迁移；不改全模态、订阅模型目录或后台任务。

## 验证

Kotlin 2.0.21 独立编译预设、编辑器、映射与指纹匹配逻辑，JUnit 4.13.2 运行 AstraThinkingTest，5 项通过。覆盖四类提供商、固定档与持续推理互斥、工具保留和去重、编辑保存、旧型号及旧内置指纹。未运行 Android DataStore 迁移或真实 API 长任务。

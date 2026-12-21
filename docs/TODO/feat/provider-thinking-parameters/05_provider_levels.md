# 供应商目录和模型档位

同名模型在不同平台上支持的开关和档位并不相同。以下条目按实际供应商及模型 ID 匹配。未命中的型号不发送这些预设参数，不预填模型，也不在进入编辑器时主动获取目录。

## 官方依据

- OpenAI [GPT-5.6 Sol](https://developers.openai.com/api/docs/models/gpt-5.6-sol)、[GPT-5.6 Terra](https://developers.openai.com/api/docs/models/gpt-5.6-terra)、[GPT-5.6 Luna](https://developers.openai.com/api/docs/models/gpt-5.6-luna)、[GPT-6 Luna](https://developers.openai.com/api/docs/models/gpt-6-luna)、[GPT-6.1 Terra](https://developers.openai.com/api/docs/models/gpt-6.1-terra) 均支持 `none / low / medium / high / xhigh / max`。沿用现有 Chat 与 Responses 规则，关思考时发送 `none`，不重复注册，不改 Codex、Pro 或持久推理策略。
- Google [generateContent 思考配置](https://ai.google.dev/gemini-api/docs/generate-content/thinking)：`gemini-helium` 仅使用 `thinkingLevel`，档位为 `MINIMAL / LOW / MEDIUM / HIGH / XHIGH`。`MINIMAL` 不是关闭。沿用 Google 与 Gemini 通用两种配置，不改 Antigravity。
- Mistral [API 公告与四个模型 ID](https://docs.mistral.ai/resources/release-notes/2026-12-17-mistral-5-nano-and-flash-public-preview)、[Nano](https://huggingface.co/mistralai/NemoChonk-Nano-95B-A7B-Preview)、[Flash](https://huggingface.co/mistralai/NemoChonk-Flash-422B-A24B-Preview)：`mistral-5-nano`、`mistral-5-flash` 及各自 `5-0` 别名用 `low / high / max`。保留 Codestral 默认地址，另提供 [Mistral API](https://docs.mistral.ai/inference/conversations/chat-completion) 选项。
- 阶跃星辰 [推理指南](https://platform.stepfun.com/docs/zh/guides/developer/reasoning)、[Step 5](https://platform.stepfun.com/docs/zh/guides/models/step-5)、[Step Plan](https://platform.stepfun.com/docs/zh/step-plan/integrations/reasoning-api)、[国际站](https://platform.stepfun.ai/docs/en/step-plan/integrations/reasoning-api)：`step-5` 用 `low / medium / high / xhigh / max`，`step-3.7-flash` 用 `low / medium / high`，`step-3.5-flash` 和 `step-3.5-flash-2603` 用 `low / high`。按[下线说明](https://platform.stepfun.com/docs/zh/announcements/step-5-preview-retirement)，`step-5-preview` 的三档仅匹配官方按量通道，不用于 Step Plan。
- LongCat [模型参数](https://longcat.chat/platform/docs/zh/api/model-params) 与 [Chat](https://longcat.chat/platform/docs/zh/api/chat)：`LongCat-2.5` 和 `LongCat-2.6-Flash-Preview` 只切换 `thinking.type`，不提供无效的预算滑块。
- Groq [推理参数](https://console.groq.com/docs/reasoning) 和[模型目录](https://console.groq.com/docs/models)：`openai/gpt-oss-20b` 与 `openai/gpt-oss-120b` 支持低、中、高，`meta-models/muse-spark-open` 增加 `xhigh`。`qwen/qwen3.8-27b` 开启时支持低、中、高，关闭时明确发送 `none`。平台的 `default` 不作为独立思考强度。
- Ollama Cloud [兼容接口](https://docs.ollama.com/api/openai-compatibility)、[思考配置](https://docs.ollama.com/capabilities/thinking) 和 [20B](https://ollama.com/library/gpt-oss:20b-cloud)、[120B](https://ollama.com/library/gpt-oss:120b-cloud)：云端直连使用 `gpt-oss:20b` 和 `gpt-oss:120b`，仅这两个 ID 提供低、中、高，不改变本机 Ollama。

## 范围与验收

- 四个新入口复用 Chat Completions、Bearer 认证和手动刷新，未添加新的公开脚本接口。Logo 采用二代目录中的单色 SVG，保留原素材署名。未接入云市场组合套餐、本地运行时、计费或余额查询。
- 模型配置版本 10 → 11 启用[按条同步](06_incremental_sync.md)，包含 Google、Gemini 通用、Mistral 和已有的 OpenAI Chat / Responses 配置。
- [ ] 核对 `ProviderReasoningLevelsTest`、`ProviderCatalogUrlTest`、`ModelThinkingPresetMigrationTest`、内置预设编辑往返和图标解码结果。
- [ ] 设备上切换深浅色和九语资源，核对四个供应商的显示名与标识，以及本地和云端 Ollama 的区分。
- [ ] 在有权限的账号上检查手动刷新、实际模型目录、不同 Step 通道与各模型的请求字段。静态检查不能代替服务端验收。

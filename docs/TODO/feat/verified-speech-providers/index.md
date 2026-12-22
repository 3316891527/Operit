# 云端朗读适配契约

核对来源：[二代目录固定版本](https://github.com/AAswordman/Operit2/blob/d2da85e42a7c5b316d6ade5c39a610d4e5f463f6/core/crates/foundation/model/src/TtsCatalog.rs) 和同版本的 `HttpVoiceProvider.rs`。只按已核对的合成子集独立适配，不搬运通用模板、模型枚举或二代授权信息。模型与音色由配置填写，示例不作为默认值。

| 官方说明 | 请求与响应 | 差异与约束 |
|---|---|---|
| [ElevenLabs](https://elevenlabs.io/docs/api-reference/text-to-speech/convert) | POST `/v1/text-to-speech/{voice_id}`，`xi-api-key`，`text`、`model_id`，MP3 二进制 | 路径逐段编码。未使用未核实的语速参数和音色查询。 |
| [Deepgram](https://developers.deepgram.com/reference/text-to-speech/speak-request) | POST `/v1/speak`，`Token`，查询参数 `model`，JSON `text` | 显式指定 MP3，不能用二代的 wav 文件后缀推断实际编码。音色包含在模型中。 |
| [Azure Speech](https://learn.microsoft.com/en-us/azure/ai-services/speech-service/rest-text-to-speech) | 地域主机、SSML、订阅密钥、输出格式与应用名头，MP3 二进制 | 区域填 `eastus` 形式，语言填 `en-US` 形式；文本与属性均转义。不开放任意目标主机。 |
| [Inworld](https://docs.inworld.ai/api-reference/ttsAPI/texttospeech/synthesize-speech) | POST `/tts/v1/voice`，`Basic` 加控制台提供的编码值，`voiceId`、`modelId` 和 `audioConfig`，解码 `audioContent` | 单段不超过 2000 个 UTF-16 单元，语速限制在 0.5–1.5。 |

暂不接入：[Fish Audio](https://docs.fish.audio/api-reference/endpoint/openapi-v1/text-to-speech) 当前示例将模型放在请求头，二代此版本写在正文；[Google Cloud](https://cloud.google.com/text-to-speech/docs/reference/rest/v1/text/synthesize) 文档标注授权范围，未确认二代 API Key 模板在目标项目可用。其余条目不视作已验证。

验证：请求构造与解码回归源码不访问外网。未使用真实账号进行付费合成。旧应用不能识别新枚举，降级前须移除新类型档案。

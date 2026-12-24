# 朗读和识别接入

DeepSeek 不走 OpenAI 音频协议。朗读和识别分别建立云端档案，使用官方 HTTPS 地址和各自的 API Key。切换到其他服务时，不在服务间传递密钥。没有新增模型查询或自动调用。

## 朗读

[语音合成指南](https://api-docs.deepseek.com/zh-cn/guides/tts/) · [HTTP 契约](https://api-docs.deepseek.com/zh-cn/api/tts/)

- `DEEPSEEK_TTS` 使用 `POST /v1/tools/tts`。提交 `text`、`voice_id`、`format=pcm` 和 `filter_markdown=true`。海星 `stella` 为默认值，可改为暗潮 `tide`。不发送模型、语速、音调或语言。
- 使用现有队列分句预取。单次上限为 10,000 计费字符，JSON 不超过 64 KiB。逐块写入 24 kHz 单声道 PCM16，成功后回填 WAV 头，按序播放。网络中断、已知长度不符、空流和不完整采样视为失败，不重发或续传。不是 WebSocket 双向流式合成。

## 识别

[语音识别指南](https://api-docs.deepseek.com/zh-cn/guides/asr/) · [HTTP 契约](https://api-docs.deepseek.com/zh-cn/api/asr/)

- `DEEPSEEK_STT` 使用 `POST /v1/tools/asr`。只提交 `multipart/form-data` 的 `file`，读取 JSON 字符串 `text`。服务自动判断语言；每次提交不超过 120 秒和 8 MiB。
- OpenAI 和 DeepSeek 共用 16 kHz 单声道 PCM16 WAV 录音，协议分别负责校验、请求和解析。设置页在录音结束时提交；聊天听写按现有停顿与分段策略依次提交，不表示服务端支持实时识别。后台唤醒仍使用本地 NCNN。
- 语音设置工具沿用既有字段，切入或切出 DeepSeek 时清空原服务连接参数。语音档案仍按原格式保存，新类型不受旧版支持，降级前需删除对应档案。

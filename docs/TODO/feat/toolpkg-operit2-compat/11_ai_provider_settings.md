# 二代插件供应商设置

宿主从二代供应商声明读取 `authMethods`、`defaultEndpoint` 和 `endpointOptions`。切换到声明设置的插件供应商时采用插件默认端点，端点选项出现在模型配置页。已保存的自定义端点仍可编辑，也可从选项中重新选择默认端点。

仅声明 `none` 的供应商使用公共访问。表单省略密钥与密钥池，插件调用配置中的密钥为空。声明 `api_key` 的供应商继续提供密钥输入。新选供应商时重新填写该供应商的密钥。

使用 Zen Free `0.1.4` 验证默认地址 `https://opencode.ai`，原包的模型请求发往 `https://opencode.ai/inference/v1/models`。真机验收覆盖供应商切换、保存后重新打开、模型列表和一个声明 `api_key` 的对照供应商。

[DONE]

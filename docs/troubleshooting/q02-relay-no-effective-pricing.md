# Q：中转站模型报「no effective pricing」怎么办？

## A

- **现象**：通过中转站（new-api / one-api 类网关）调用部分模型时返回 `Current group has no effective pricing for model <模型名>`
- **根因**：该模型在中转站已被撤下/失效，或当前 API key 所属**用户组**未为该模型配置**有效定价**——**与客户端无关**
- **处理**：在中转站后台确认模型是否仍上架；换用仍有效的模型 id；或为该 key 组绑定模型定价

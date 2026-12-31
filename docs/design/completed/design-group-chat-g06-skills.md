# G06 群技能

日期：2026-12-03。基线：`ad0e4c8c0c`、`94da8247ac`。实现提交：`ddec4bb72a`。本批实现群技能只读使用；独立群工作区见 [下一批记录](design-group-chat-g06-workspace.md)。

## 设计与边界

群与成员分别选择已安装技能，取交集才提供 `group_use_skill`。默认无授权，不继承助手私聊技能；入队冻结许可上限，执行前与文件读取后重新检查实时授权。每层最多 16 个技能。

授权包含名称及整个公开文件包的 SHA-256 指纹，覆盖 `SKILL.md` 和参考文件。更新内容后需要重新授权，新成员不继承原成员许可。读取使用同一次快照中的字节，避免校验后再读取变化文件。最多 128 个文件、256 个文件/目录节点、总计 4 MiB、单文件 256 KiB；隐藏文件不公开，符号链接及非 UTF-8 文本读取被拒绝。

模型只能读取该包的相对文件，不能指定磁盘目录或另一技能。技能是指导内容，不授予任何工具、安装、脚本执行、MCP、工作区或历史读取权限；不在系统提示中展开全部技能指令。读取结果仅留在实际发言成员的工具历史，其他成员只接收公开回复正文。

群聊不使用私聊 `/技能` 快捷指令，界面提示转到群授权入口；导入/历史消息上的 `InvokedSkill` 注解在群请求投影时剥离，防止隐含指令传播给未授权成员。用户主动粘贴的普通正文仍属于公开对话。

配置随会话持久化，新会话归档导入清空群和成员技能许可。技能包仍由现有技能管理/备份维护；在另一设备上需有相同内容才能读取，不根据同名自动授权新版本。没有新增 Room 迁移，也不修改助手全局 `enabledSkills`。

## 验证

485 项群聊、技能、MCP、队列、压缩、工厂及归档 JVM 测试通过，含不可变快照、参考文件变化、包体限制、路径/隐藏文件拒绝、撤权和注解隔离。实体机 PJX110 / Android 15 使用隔离包 `app.androidrik.rikkahub.nativeverification.debug`，真实 SkillManager、Room、ChatService 与页面，模型接口为设备 loopback fixture，无线上模型或用户密钥。主用例 9.854 秒通过：真实界面双层授权、公开参考文件读取、乙无工具/不见甲工具结果、私聊技能隔离、模型响应期间撤权与修改参考文件后读取失败、符号链接拒绝及导入清空许可。

证据目录 `build/group-chat-g06-skills/`，包括 `unit.log`、`jvm-summary.json`、`native-build.log`、`device.log`、`mcp-regression.log`、输入审计与隔离包 `files/group-g06-skills/` 下的持久化快照及捕获请求。复现入口为 `scripts/verification/build_group_chat_g06_skills_host.py` 和 `GroupSkillDeviceTest#groupSkillPermissionsReferencesUpdatesAndPrivateIsolation`。

未覆盖线上模型、超大技能库性能、非文本参考资源、人工 TalkBack、Release/R8 或跨设备实际技能文件传输。归档新会话授权重置由 JVM 和实体机路径覆盖；未专门重跑包含技能文件的整库备份恢复，不将配置引用持久化等同于技能文件已跨设备同步。

两批最终设备结果见 [综合验收记录](../verification/group-chat-g06-skills-workspace-device-acceptance-2026-12-03.md)。

# 多助手群聊真机与真实接口验收

2026-12-01。设备 PJX110，序列号 `6c841f95`，Android 15。

更换设备后的本地接口补验另见 [Xiaomi 群聊、记忆与跟进验收](group-memory-xiaomi-device-acceptance-2026-12-01.md)，不覆盖本页原始证据。

## 真机检查

使用隔离应用 `app.androidrik.rikkahub.nativeverification.debug`，运行真实 Application、Koin、Room、
RouteActivity 和完整 ChatPage。合成验收助手、私聊记录、记忆与群聊均写入隔离包。

| 场景 | 结果 |
| --- | --- |
| 顶栏更多菜单创建两助手群聊，输入群名 | 通过；初始群记录为空，不继承预设开场或私聊 |
| 点名甲，随后点名乙评价甲的公开建议 | 通过；两条回复分别保留成员身份 |
| 依次回复 | 通过；甲、乙各发言一次，后者读取前者公开正文 |
| “让 TA 发言” | 通过；不增加虚构用户消息 |
| 乙被选中时重生成甲的旧回复 | 通过；新候选仍属于甲，后续记录保留 |
| 下一位尚未出字时停止 | 通过；不再修改上一位已完成的回复 |
| 甲流式输出时点击真实停止按钮 | 通过；部分正文保留，不向乙派发请求 |
| 续写刚停止的甲消息 | 通过；正文增长，消息 ID 和发言者保持一致 |
| Activity 重建、Room 往返 | 通过；配置、成员身份与消息记录保留 |
| 强制停止进程后重新启动验收 | 通过；完整群配置与消息逐项相等 |
| 成员 sheet 上移排序并保存 | 通过；顺序更新，当前选中成员与历史不变 |
| Markdown、HTML 导出 | 通过；同时包含甲、乙的发言者名称 |
| 改名后查看旧消息、删除成员后请求发言 | 通过；旧名称快照保留，缺失成员拒绝生成，不回退给其他助手 |

本地接口完整流程 `19.68s`，真实接口完整流程 `39.02s`，最终冷启动/排序检查 `5.304s`，各一次 instrumentation 测试通过。
计时来自日志，用于记录本次运行，不代表稳定性能指标。

## 真实接口检查

只读现有普通 Debug 应用中的官方 `api.deepseek.com` 配置，使用其已配置的 `deepseek-flash`，保持现有 OpenAI 兼容协议路径。
两位独立助手共用同一模型，甲流式输出，乙非流式输出，用于验证“模型相同也不混淆发言者”。

真实密钥只存在于电脑转发进程内。转发器仅监听 loopback，隔离应用通过 `adb reverse` 访问并使用假 token。
转发目标固定为原配置的官方来源。测试只发送合成读书活动讨论；私聊记忆、私聊历史、预设开场均放置合成隔离标记。
检测到私有标记或工具字段时，转发器会在访问真实接口前拒绝请求。

最终真实接口运行发出 9 个请求，均收到 HTTP 200；发言请求次序为 `A B A B B A A A A`。
末尾两个 A 分别为停止探针和续写，其间没有 B 请求。所有请求均未出现私有标记、工具，
也没有把其他成员引用包成系统提醒。乙的回复实际引用甲的 ALPHA 建议。

源普通 Debug 应用的设置文件在完整验收前后 SHA256 一致。没有导入用户私聊或记忆到隔离包，转发配置文件和端口映射在运行结束后移除。

## 本轮修复

初次真实接口运行暴露：甲已完成、乙尚未出字时停止，旧逻辑按会话末尾追加中断提示，误标甲，且当前回复 ID 曾沿用甲的 ID。
现在在群成员生成前创建一次独立占位并登记该 ID；停止只标注实际存在的当前群回复。
取消尚无内容的群回复时清除空候选，不报虚假的空回复错误。新增 JVM 和真机交接用例覆盖此路径。

真机自动化同时触发 IME 自动滚动从测试 snapshot 通知线程执行布局的异常。滚动现已明确切换到 Main dispatcher。
流式停止用例推进测试时钟并通过 Android 实际触摸事件点击可见停止图标，避免同步点击等待整段输出结束。

## 回归与交付

- 相关 JVM：app 140 项、ai 159 项，合计 299 项通过，其中群聊专门用例 14 项。
- 输入框审计 A/A' 命中 0，15 项审计自测通过；`git diff --check` 通过。
- 普通 Debug APK 不含验收 instrumentation，应用 ID `app.androidrik.rikkahub.debug`。
- 已安装普通 Debug APK 并成功冷启动，Android 返回 `Status: ok`。
- 安装包 `build/group-chat/Neomix-group-chat-debug.apk`，SHA256：
  `c106844c7ae36eaf4f2f7752195e86aa3222eeb3f50e006e7c2ca812ac4f3d43`。

证据位于 `build/group-chat/fixture/`、`build/group-chat/live/`：instrumentation 日志、请求元数据摘要、
合成会话、导出文本、页面截图，以及 `cold-restart.log`、`restart-passed`。
普通构建与回归日志为 `build/group-chat/device-final-regression.log`。

本次未覆盖跨提供商组合、真实 MCP/工作区工具、群聊记忆、压缩，以及图片导出的实际生成；这些不是本轮通过范围。
首版群聊工具、记忆和压缩仍关闭。

## 复现

构建宿主：`python scripts/verification/build_group_chat_host.py`。
本地接口：`python scripts/verification/run_group_chat_device.py --serial 6c841f95 --fixture`。
真实接口：同一命令去掉 `--fixture`，需要源 Debug 应用已有上述官方模型配置。
冷启动：对隔离包 force-stop 后，运行 `GroupChatDeviceAcceptanceTest#verifyColdRestartAndMemberOrder`，instrumentation 参数 `mode=live`。
所有宿主构建需设置已有 Java 21 和 Gradle 缓存；宿主测试完应无 init script 重建普通 Debug 包，避免分发验收 APK。

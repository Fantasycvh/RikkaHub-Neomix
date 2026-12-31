# G02 生成参数与 G04 多成员点名验收

日期：2026-12-02。实施前基线：`48f8581a19`。
语义、兼容与决策见 [实施记录](../completed/design-group-chat-g02-g04.md)。本记录不替代旧版真实提供商验收。

## 环境

- 当前实体机：PJX110 / Android 15，ADB `6c841f95`。
- 验收包：`app.androidrik.rikkahub.nativeverification.debug`，先核对 APK metadata 后安装。
- 真实 Application、Room、ChatService、RouteActivity 和聊天页面；合成三成员与提供商配置。
- HTTP/SSE 由设备内 `127.0.0.1` 夹具提供，不访问日常应用数据、不读取密钥、不调用外部模型接口。
- 测试修改的隔离包设置在 `finally` 恢复；完成后结束隔离应用进程。

## 结果

| 项目 | 结果 |
| --- | --- |
| JVM | 275 项群聊、压缩、队列及会话配置单测通过，0 失败/错误/跳过；包含 9 项新增覆盖 |
| 普通构建 | arm64 Debug 构建通过，正常应用 ID、无测试 instrumentation 校验通过 |
| G02 表单 | 沿用状态禁用编辑、本群指定温度与输出上限、top-p 显式默认、非法输出上限禁存；保存只改群 A，群 B 与助手全局不变 |
| G02 实际请求 | 捕获温度 `0.35`、上限 `1024` 且不含 top-p；显式默认时三个参数均不发送；继承请求仍发送助手值 |
| 预算和预览 | 上限 `1024` 对应 16K 模型的 `14976` 输入预算；统一提示词预览可执行；JVM 验证默认回复余量与冻结预算 |
| G04 页面与请求 | 从真实面板选择 C→A，三人名单与参数编辑所选 A 不变；仅 C、A 发言，B 未被派发；空选择不能应用 |
| 排队期间改选 | 当前 C→A，待发 B→A，生成中在界面改为仅 C，再修改助手全局及群内数值；前两轮仍依次 C、A、B、A，待发 B 保留 `0.6/0.9/512`，A 保留 `0.35/null/1024`；下一条仅派发 C |
| 重试、续写、回退 | C 被选中时仍可让 A 单独发言并重试/续写；三项参数用 A 当前群配置；注入 503 后备用模型沿用 A 身份及 `0.2/1.0/768` |
| 停止与失败 | A→C 轮次中停止 A、或 A 请求失败，均无 C 请求 |
| 归档、重建 | JSON 归档导入并实际落库后群配置相等；Activity 重建后顺序保留 |
| 进程冷启动 | force-stop 后独立用例通过（5.942 秒）；群配置与消息树逐项相等，真实页面仍显示 C→A。主用例 23.282 秒 |
| 输入审计 | A=0、A'=0，未新增豁免；15 项审计自测通过 |
| 普通装机 | 普通 Debug 更新安装成功，RouteActivity 冷启动约 1.307 秒且处于前台；安装包 SHA-256 与主机产物一致 |

主用例捕获 16 次本地请求（包含 2 次注入 503）；发言者序列：
`A A C A C A B A C A A A A A A A`。包括流式 A/C 与非流式 B；未发送工具 schema。
已查看参数表单、C→A 排序面板及 Activity 重建后的群页面截图。
表单模式切换使用真实无障碍点击动作，文本经 Compose 自动化注入；这不等于人工中文 IME 逐字输入或完整 TalkBack 验收。

冷启动快照在停止路径的请求元数据收尾完成后采集，避免把收尾前的 `memoryContext=null` 与最终落盘的 `off` 混比。
合成提供商设置明确用 `List<ProviderSetting>` 序列化，保留冷启动加载所需的类型标识。

## 复现

```powershell
$env:GRADLE_USER_HOME = '<work>\gradle-home'
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.12.8-hotspot'
python -B scripts/verification/build_group_chat_g04_host.py
# 安装前核对 output-metadata.json 中的隔离应用 ID。
adb -s 6c841f95 install --no-streaming -r app/build/outputs/apk/debug/app-arm64-v8a-debug.apk
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupChatSelectionDeviceTest#generationParametersAndCustomRecipientsRemainScopedAndFrozen app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s 6c841f95 shell am force-stop app.androidrik.rikkahub.nativeverification.debug
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupChatSelectionDeviceTest#coldRestartPreservesParametersAndRecipientOrder app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --tests '*Group*Test' --tests '*Compress*Test' --tests '*MessageQueue*Test' --tests '*UpstreamConversationConfigTest' --offline --max-workers=2 --console=plain
```

隔离包证据目录为 `files/group-g02-g04/`，主机副本在 `build/group-chat-g02-g04/device/group-g02-g04/`。
构建、设备日志、JVM 汇总、审计日志和普通 APK 在 `build/group-chat-g02-g04/`。
普通 APK：`Neomix-group-g02-g04-debug.apk`，SHA-256：
`61454358a725d64de2a09ee7c8114754bcb5b8f99baa55e18d6b6d56ca8c1be3`。

## 边界

- 本轮没有外部模型接口请求，不扩大到原生 Google/Anthropic 协议或模型接受参数的线上验证；部分模型可能限制温度/top-p。
- 新参数/顺序验证了 JVM 序列化与真机 JSON 导入落库；没有重跑 ZIP 附件、备份或 LAN 双 peer 专项，也未验证旧客户端往返。
- 队列仍为进程内队列，冷启动验证的是已落库的配置和历史，不是待发消息跨进程恢复。
- 不含 Release/R8、其他 ROM、大字体、8 人长列表性能或人工 TalkBack 专项；也不包含群记忆、工具和主持模式。

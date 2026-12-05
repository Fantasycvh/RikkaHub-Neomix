# 坏节点拓扑真机验收（2026-12-05）

结果：PJX110 真机上 6 项 instrumentation 测试通过；强制停止进程后，冷启动复验 1 项通过，重新读取的 6 个会话快照均符合预期。

## 环境与隔离

- 设备：PJX110，Android 15，arm64-v8a，ADB serial `6c841f95`。
- 验收包：`app.androidrik.rikkahub.topologyverification.debug`，`1.0.28-beta.27`（331）。
- 使用真实 `RikkaHubApp`、Koin、Room、Requery SQLite、`ConversationRepository`、`ChatService` 和 `RouteActivity`。
- 安装前核对 APK metadata 和 aapt2 的 application ID；安装后读取设备 APK 的 SHA-256，与本地产物一致。
- 日常 Release/Debug 包的版本和最后更新时间在验收前后相同；未安装覆盖或清理这些包。
- APK SHA-256：`2d580e16b91098ca7fba0752bcd2bb3f1e086e6901925c5faffacf9ecb6db71e`。

## 场景与结果

| 场景 | 验证内容 | 结果 |
| --- | --- | --- |
| JSON 损坏祖先 | 真实数据库写入非法 JSON；激活路径跳过坏节点，生产聊天页可见激活叶子，语义树不含旁支 | 通过 |
| 激活路径全损坏后继续发送 | 初始上下文为空；真实 `ChatService.sendMessage(answer=false)` 挂到缺失叶子，新聊天内容不混入旁支；原始坏行正文保持不变 | 通过 |
| 导出、导入、落库重载 | 缺失根和缺失叶子随 JSON 导出，ID 重映射后插入真实 Room；空正文占位恢复为拓扑信息，正文不显示占位；同时覆盖有可读正文和空路径 | 通过 |
| 超大行游标隔离 | 同一 Requery 驱动读取真实 10 MiB 消息行，仅给验收查询指定 2 MiB CursorWindow；真实数据库异常触发缩页及坏行隔离，随后补回拓扑；导入后重载正确 | 通过 |
| LAN 协议往返及接收落库 | 本机生成和读取 LAN 对象，执行真实 `applyLanConversation`；拓扑和激活路径保持一致，落库重载后重新捕获对象哈希一致 | 通过 |
| 持久化快照读取 | 全套用例生成的 6 个会话重新从数据库读取，正文和缺失节点数量一致 | 通过 |
| 强制停止后的冷启动 | `am force-stop` 后重新启动 instrumentation，只运行 `zVerifyColdRestart`，再次检查全部 6 个会话 | 通过 |

## 验收范围

- 聊天 UI 使用实际 `RouteActivity`，保存了“坏祖先”和“空路径继续发送”两张截图。
- 继续发送采用“不请求回答”，未调用外部 LLM。
- LAN 覆盖本机协议、对象哈希、接收和持久化；未进行双机发现或跨设备网络传输。
- 应用的默认游标窗口为 32 MiB；超大行场景使用独立的 2 MiB 验收游标，未修改全局窗口或生产配置，也未伪造异常。
- LAN 时间戳夹具按数据库的毫秒精度构造，避免将 `Instant` 纳秒截断误判为协议差异。
- 本次只新增验收用例、构建辅助脚本及记录，未进一步修改生产逻辑。原暂存内容保持不变。

## 复现与证据

验收用例：`app/src/androidTest/java/app/androidrik/rikkahub/data/repository/ConversationTopologyDeviceTest.kt`。

设置本地 `JAVA_HOME`、`GRADLE_USER_HOME` 后运行：

```powershell
python scripts/verification/build_conversation_topology_host.py
# 核对 app/build/outputs/apk/debug/output-metadata.json 中的隔离 applicationId 后安装 APK
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.data.repository.ConversationTopologyDeviceTest app.androidrik.rikkahub.topologyverification.debug/androidx.test.runner.AndroidJUnitRunner
adb -s 6c841f95 shell am force-stop app.androidrik.rikkahub.topologyverification.debug
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.data.repository.ConversationTopologyDeviceTest#zVerifyColdRestart app.androidrik.rikkahub.topologyverification.debug/androidx.test.runner.AndroidJUnitRunner
```

本次产物保存在 `build/topology-device-host/`：

- `device-tests.log`：`OK (6 tests)`。
- `cold-restart.log`：`OK (1 test)`。
- `cold-restart-result.txt`：`PASS 6 persisted conversation snapshots`。
- `corrupt-ancestor-chat.png`、`continued-empty-path-chat.png`：实际聊天页面截图。
- `daily-packages-before.txt`、`daily-packages-after.txt`：日常包版本及更新时间基线。
- `apk-sha256.txt`、`TopologyVerification-debug.apk`：已核对安装一致性的 APK。

隔离验收包保留在设备上，测试数据均位于该包的独立目录。

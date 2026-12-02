# 侧栏聊天 / 群聊页签验收

日期：2026-12-02。实现前基线：`30185e041d`；本记录对应侧栏聊天 / 群聊页签实现与验收。

## 交互

- 侧栏列表顶部常驻「聊天｜群聊」；当前私聊助手绑定工作区时显示第三项「文件」。
- 群聊直接在侧栏内显示，移除原侧栏的独立跳转按钮。现有「群聊列表」独立页面继续复用同一列表内容。
- 群列表保留新建、搜索、成员筛选、置顶、详情编辑。窄侧栏用「更多」菜单承载行操作，并标记当前群。
- 群查询、筛选与滚动位置由独立 VM 保留，不复用私聊文件夹锚点；隐藏私聊列表时暂停其定位/视口恢复逻辑。
- 群页签隐藏私聊助手选择器；打开群不改变当前私聊助手。页签用单一状态控制，选中项和内容保持一致。
- 搜索框在列表外的常驻节点中使用本地编辑态，单向去抖同步并在退出时补写；没有数据库迁移。

## 验证

| 项目 | 结果 |
| --- | --- |
| 普通构建 | arm64 Debug 通过；应用 ID 和无测试 instrumentation 校验通过 |
| JVM | 61 项群聊、滚动锚点及定位相关单测通过，0 失败/错误/跳过 |
| PJX110 / Android 15 | 隔离包真实页面测试通过：双/三页签、搜索与滚动保留、文件切换、助手归属、新建和置顶 |
| 动态绑定 | 解绑工作区后文件页签移除，群聊选中状态保持 |
| 原群入口回归 | G01 创建者删除保护、独立群列表导航与详情编辑用例通过 |
| 输入审计 | A=0、A'=0，未新增豁免；15 项审计自测通过 |
| 普通应用 | 更新安装通过，RouteActivity 冷启动及前台活动检查通过 |

设备测试使用 `app.androidrik.rikkahub.nativeverification.debug`，配置在 `finally` 恢复；正常 Debug 配置前后哈希一致。
已检查双页签和带文件页签的截图。此次为单实体机竖屏验收。

## 复现与产物

```powershell
$env:GRADLE_USER_HOME = 'F:\build\gradle-home'
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.12.8-hotspot'
python -B scripts/verification/build_group_drawer_tabs_host.py
adb -s 6c841f95 shell am instrument -w -r -e class app.androidrik.rikkahub.ui.pages.chat.GroupDrawerTabsDeviceTest#switchListsRetainsGroupStateAndPrivateOwnership app.androidrik.rikkahub.nativeverification.debug/androidx.test.runner.AndroidJUnitRunner
.\gradlew.bat :app:assembleDebug :app:testDebugUnitTest --tests '*Group*Test' --tests '*ConversationScrollAnchorTest' --tests '*ConversationLocateIndexTest' --offline --max-workers=2 --console=plain
```

设备运行前需先校验并安装构建的隔离宿主。证据位于 `build/group-drawer-tabs/`：
`native-build.log`、`native-host.apk`、`device.log`、`device-run.log`、`group-regression.log`、
`drawer.png`、`drawer-files.png`、`source-profile.json`、`final-build.log`、`jvm-summary.json`、
`ime-audit.log`、`ime-audit-tests.log` 和 `normal-startup.log`。

普通包：`Neomix-group-drawer-tabs-debug.apk`。
SHA-256：`74414796b35ab48f167bde15b5d0b1ddac23a2d5742c57d0fb6f44768b905f6f`。

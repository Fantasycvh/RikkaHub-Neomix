# Phone Use 虚拟屏保活（前台服务 + 看门狗）设计稿

日期：2026-11-23。状态：**已实现**（`89b52d053e`：`PhoneUseDisplayForegroundService` + 看门狗；2026-12-05 按代码复核回填）。关联：[虚拟屏真机验证记录](../verification/phoneuse-virtual-screen-2026-11-23.md)。

## 一、问题

虚拟屏的存活链有三层：**Shizuku server（shell uid 独立进程）→ UserService（`phone_use_display` 独立进程）
→ 本应用进程（owner binder / 预览帧消费 / 悬浮 UI）**。前两层不是我们的进程，管不了；能加固的是第三层：

1. 应用进程被系统回收（ColorOS 后台管控、低内存）→ owner binder 死亡、预览断流、观察窗失效；
   极端情况下虚拟屏留成孤儿（-11-23 实测应用崩溃后 Display 存活）。
2. Shizuku 进程死亡时当前静默收尾——用户只看到预览消失，不知道**为什么**。

GKD 的「保活」保的是它自己的无障碍服务（常驻通知 + 伴生无障碍 + 保活悬浮窗），与 Shizuku server
无关，不能照搬；其中仅「前台服务 + 常驻通知抬高进程优先级」这一项适用（GKD FAQ 同样只建议
常驻通知/自启动/关省电）。

## 二、方案

### P1：前台服务 + 常驻通知（跟随虚拟屏生命周期，非用户偏好）

新增 `PhoneUseDisplayForegroundService`（main 源集，`phoneuse` 包），仿本仓
`service/KeepAliveService.kt` 的成熟模式：

| 项 | 决策 |
| --- | --- |
| 生命周期 | `PhoneUseDisplayExperiment.start()` 成功（attach + 观察窗弹出）后启动；`close()` 内停止（所有关闭路径统一走 close，天然幂等） |
| 通知 | 新通道 `phone_use_display`，IMPORTANCE_LOW（无声、无 heads-up），ongoing + onlyAlertOnce；标题「虚拟屏运行中」，正文「AI 正在虚拟屏上操作 · 点击返回应用」 |
| 交互 | contentIntent → `RouteActivity`（沿用 KeepAliveService 的显式类名，不依赖 launcher 解析）；action「停止虚拟屏」→ 服务内 `PhoneUseVirtualDisplays.current.value?.close()` 后 `stopSelf(startId)` |
| Manifest | `exported=false`、`foregroundServiceType="specialUse"` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE="phone_use_display"`、`stopWithTask="false"`（划掉最近任务不销毁） |
| 启停竞态 | 严格照抄 KeepAliveService 注释的 `startId` 语义：`startForegroundService()` 启动的每次 start 必须履约一次 `startForeground()`，退出只允许 `stopSelf(startId)`，禁止裸 `stopSelf()`（ForegroundServiceDidNotStartInTimeException 历史坑） |
| 重启语义 | `START_NOT_STICKY`——进程死亡后 Display 已随 UserService/owner 消亡，重整服务只会留孤儿通知 |
| 通知权限 | 13+ 未授权时不 gating：FGS 照常运行（通知不显示），虚拟屏功能不受影响 |
| 不做的 | 不挂 WifiLock（虚拟屏走 binder + ImageReader，不经网络）；不复用 KeepAliveService 的用户开关——显示生命周期是客观状态，不是偏好 |

收益：① 应用进程 oom_adj 提升；② 隐私透明性——系统通知栏可见「AI 正在操作虚拟屏」，点开即回应用。

### P2：看门狗 + 关闭原因可见化

现状：`serverDied`（`Shizuku.OnBinderDeadListener → close()`）已覆盖 Shizuku 死亡主路径；
`deviceMonitor` 只轮询设备状态（亮屏/解锁/Display ON）。补充：

1. `deviceMonitor` 每 2s（现有 500ms tick 每 4 次）追加 `Shizuku.pingBinder()` 兜底——监听器丢失/
   延迟场景下也能在 2s 内收尾。
2. `close(reason)` 引入关闭原因（UserStop / DeviceLocked / A11yDisconnected / ShizukuDied /
   DisplayRemoved / AppInitiated…）：
   - 非用户主动、非锁屏的原因（典型：ShizukuDied）→ 发一次性通知「虚拟屏已关闭：Shizuku 已停止，
     可从 Shizuku 重新启动后重试」，autoCancel，点击回应用；
   - 用户主动路径保持静默。
3. 清理路径确认：`close()` 中 FGS 停止放最前（无论后续 binder 调用是否抛错）；服务 ACTION_STOP 内
   调 close 时自身 `stopSelf(startId)` 兜底，两路均幂等。

### 边界与竞态清单（实施时逐条对照）

- 关闭来源全集：Stop 按钮 / 通知 action / 悬浮窗 dismiss / 锁屏灭屏 / 无障碍解绑 / Shizuku 死 /
  Display removed / 启动失败回滚——全部经 `close()`，FGS 与观察窗在同一出口收尾
- `close()` 中 binder 调用已 `runCatching`；FGS 停止不依赖 binder
- 服务被系统先杀（先于 Display 关闭）：`START_NOT_STICKY` 不重整；`close()` 幂等，后续任何路径再停无副作用

## 三、验证计划（debug + release 各跑一遍）

| 用例 | 预期 |
| --- | --- |
| Start 虚拟屏 | 通知出现（低优先级、无提示音、ongoing），点通知回应用 |
| Stop / 通知「停止」action / 悬浮窗 dismiss | 屏关、观察窗收、通知消失 |
| 锁屏 | 屏自动关（deviceMonitor），通知消失，无「已关闭」提示（静默路径） |
| kill shizuku_server（su） | ≤2s 屏关 + FGS 停 + 「虚拟屏已关闭：Shizuku 已停止」通知，无崩溃 |
| 无障碍服务解绑 | 屏关、通知消失 |
| 划掉最近任务（stopWithTask=false） | 服务与屏存活（ColorOS 行为待实测，若不成立如实记录） |
| 强杀 App 进程 | 通知随进程消失、不重整；重进应用无孤儿状态 |

## 四、明确不做

- 伴生无障碍 / 保活悬浮窗（GKD 那套针对它自己的 a11y，不适用）
- 代用户重启 Shizuku server（无 root 不可行；有 root 也应由 Shizuku 管理器操作）
- 息屏/后台常驻保活（虚拟屏只应在用户操作期存在；跨轮钉屏属主功能而非保活）

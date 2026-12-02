# 全面代码评审与持续迭代实施记录 · 2026-12-02

> [文档导航](../../README.md) / [历史与验证记录](../README.md)

## 1. 范围、方法与基线

本次以本地提交 `665f305` 为基线，通过 Orca 多 Agent 编排持续调度 **Codex 6.2 Astra (`gpt-6.2-astra`, `effort: high`)** 对全仓做多轮深度评审，重点覆盖客户端 App 代码（`shared`、`androidApp`、`desktopApp`、`iosApp`），并同步覆盖协议会话核心（`packages/robot-core`）与 Python 直控包（`src/hanppie`）。评审围绕架构设计、状态归属、跨平台 `shared-first` 边界、并发与安全、UI/`DESIGN.md` 合规性、可维护性与严重缺陷展开，遵循 [AGENTS.md](../../../AGENTS.md) 消融原则，不做只为文件行数或形式美观的拆分。

### 基线检查（`665f305`）

| 门禁 | 基线结果 | 说明 |
| --- | --- | --- |
| Python `ruff format/check` + `pytest` | 通过（41 passed，覆盖率 80.55%） | 静态 `__all__` 导出齐全，但尚未纳入严格静态类型检查 |
| Kotlin `:packages:robot-core:desktopTest` + `:desktopApp:classes` | 通过 | — |
| Kotlin `:shared:jvmTest` | **失败（794 中 10 项失败）** | `665f305` 与 `e1806cb` 调整后存在 1 项真实组件语义回归（`WorkbenchIconButton` 禁用态仍注册 `OnClick`，致 `ScriptAudioReorderUiTest` 6 项失败）以及 4 项滞后测试断言（设置“恢复默认”归位至“通用”、脚本页顶部简化、扩展组件版本行遵循“失败才显示重试按钮”） |

---

## 2. 第一轮 Codex 6.2 Astra High 全面评审汇总

第一轮并行派发 4 个只读评审 worker（Orca Run `run_13ed3e950225`），共检出 **25 项 P1** 与 **20 项 P2**（不含细枝末节），归并去重后形成 4 个实施波次：

### 2.1 应用核心架构、状态归属与跨平台边界（`ARCH-1` ~ `ARCH-13`）

| ID | 级别 | 领域 | 问题摘要与关键位置 | 处理计划 |
| --- | --- | --- | --- | --- |
| `ARCH-1` | P1 | 安全/状态 | 断连标为 `ScriptRunPhase.UNKNOWN` 后，同机重连 `connectTarget` 用新 `ConsoleState` 抹掉运行状态，重新开放脚本执行并隐藏未知运行停止入口（`ConsoleModel.kt`、`ConsoleState.kt`） | 波次 1：按机器人身份保留未决运行，同机重连延续 `UNKNOWN` 至可信终态或显式恢复 |
| `ARCH-2` | P1 | 架构/生命周期 | `pauseConnection()` 取消模型根 `scope` 全部子任务，永久杀死 `RobotAlbumController` 缩略图消费者与 SD 卡失效订阅（`ConsoleModel.kt`、`RobotAlbumController.kt`） | 波次 1：分离模型根 `scope` 与单次连接 `connectionScope`，暂停仅取消连接级任务 |
| `ARCH-3` | P1 | 跨平台/视频 | Android 解码器仅在释放时更新 `VideoFrameCache`，共享层却用缓存时间戳判断画面新鲜度，导致正常播放视频时目标跟踪/机械臂准入失效（`RobotVideo.android.kt`、`VideoFrameCache.kt`、`ConsoleModel.kt`、`RemotePage.kt`） | 波次 2：共享层基于会话代次与单调时钟追踪实时帧到达时间，缓存快照仅作限时过渡 |
| `ARCH-4` | P1 | 并发/竞态 | 旧会话裸回调（`receive`、`connectionLost`、媒体 sink）在连接切换/重连窗口可污染新连接或解绑当前控制器（`ConsoleModel.kt`） | 波次 1：用连接代次（revision）串行提交与失效并绑定全部会话回调 |
| `ARCH-5` | P1 | 内存/实时性 | 桌面实时解码为每帧分配独立像素数组并投递无界 UI 协程队列，UI 慢时可耗尽堆并在延迟执行时误刷新鲜时间戳（`DesktopMedia.kt`、`RobotVideo.desktop.kt`） | 波次 2：显示支路单槽位只保留最新帧并携带解码完成单调时间 |
| `ARCH-6` | P1 | Android 生命周期 | Android 系统文件选择器可能触发 `ON_STOP` 断线，返回后上传/下载失败或误绑定新会话（`WorkbenchViewModel.kt`、`AndroidWorkbench.kt`、`RobotFilesController.kt`） | 波次 1：绑定目标会话代次；下载先落应用缓存再调系统保存器，上传保留选择上下文 |
| `ARCH-7` / `UI-1` | P1 | UI/故障恢复 | 驾驶舱首次进入无首帧时无限等待且遮罩吞掉触摸，桌面/iOS 缺少退出入口；脚本可能执行中时首页仍允许发起进入（`RobotExperience.kt`、`DevicePage.kt`、`RemotePage.kt`） | 波次 2：首页共享遥控准入判断；入场等待全程提供可触达退出、限时超时及视频失败恢复 |
| `ARCH-8` | P1 | 安全/凭据 | 切换模型供应商或环境变量覆盖端点时继承旧 `apiKey`，测试/拉取目录可将旧密钥发往新主机（`DesktopWorkbench.kt`、`SettingsContent.kt`） | 波次 1：目标供应商或端点来源变更时清空继承密钥 |
| `ARCH-9` | P1 | 跨平台/安全 | 移动端仅在 `ON_STOP` 撤销前台状态，窗口短暂失活（如来电/权限弹窗/分屏失焦）期间已有驾驶输入或对讲可能延续（`AndroidWorkbench.kt`、`IosWorkbench.kt`、`RemotePage.kt`） | 波次 1：提供独立窗口激活信号，失活立即停驱动与对讲但保留视频 |
| `ARCH-10` | P2 | 并发/状态 | `ConsoleModel` 对完整 `ConsoleState` 做单次 CAS 抢占 `busy`，高频遥测更新会误触发操作争用（`ConsoleModel.kt`） | 波次 1：抽离独立原子操作占位状态，`busy` 从占位状态派生 |
| `ARCH-11` | P2 | Android/性能 | `RobotVideo.android.kt` 在 `DisposableEffect.onDispose`（UI 线程）同步 `join` 解码线程并收尾录像封装，可卡顿 2 秒以上 | 波次 2：UI 线程立即失效代次与回调，线程回收与录像封装迁至后台作用域 |
| `ARCH-12` | P2 | 内存/健壮性 | `WorkbenchViewModel.importScriptAudio` 先 `readByteArray()` 整文件读入内存再检查 50 MiB 上限 | 波次 1：传入流打开函数并在 `ScriptAudioLibrary` 内做流式上限校验 |
| `ARCH-13` / `UI-2` | P1 | 跨平台/响应式 | iOS `Info.plist` 全局锁横屏且 `RemoteOrientation` 为空，非操控页面无法按 `DESIGN.md` 支持竖屏 | 波次 2：放开常规方向，由 iOS 宿主随驾驶舱状态切换/恢复方向约束 |

### 2.2 UI 设计与 `DESIGN.md` 合规性（`UI-1` ~ `UI-9`）

| ID | 级别 | 类别 | 问题摘要与关键位置 | 处理计划 |
| --- | --- | --- | --- | --- |
| `UI-1` | P1 | Bug | 见 `ARCH-7`（驾驶舱入场无首帧卡死与脚本运行态入口冲突） | 波次 2 |
| `UI-2` | P1 | Responsive | 见 `ARCH-13`（iOS 全局锁横屏） | 波次 2 |
| `UI-3` | P1 | Bug | 配网等待期间可继续编辑 SSID/口令致二维码与已提交凭据漂移，且失败无原因展示（`ConnectionGuidePage.kt`、`Console.kt`、`ConsoleModel.kt`） | 波次 2：冻结提交快照二维码、展示等待进度与取消，失败展示原因与单重试入口 |
| `UI-4` | P2 | DESIGN.md | `VideoFrameCache` 过渡图无过期时限且桌面标注“实时视频”（`RobotExperience.kt`、`VideoFrameCache.kt`、`RobotVideo.desktop.kt`） | 波次 2：按会话与单调时钟年龄筛选过期缓存并修正标签语义 |
| `UI-5` | P2 | Compose | `ScriptPage` 只要消息非空就强制展开日志，用户点击收起无效且收起图标触控仅 28dp（`ScriptPage.kt`、`ScriptConsolePanel.kt`） | 波次 2：单一展开状态，新运行/首次输出自动展开一次，之后尊重用户收起并保证 48dp 热区 |
| `UI-6` | P2 | Bug | 窄屏媒体详情页顶栏返回与系统返回直接跳出媒体库而非返回列表（`RobotAlbumPage.kt`、`Console.kt`） | 波次 2：窄屏单栏详情统一拦截返回先清选择再退路由 |
| `UI-7` | P2 | Bug | 首次本地媒体列表读取失败同时呈现“没有媒体”和短暂 toast，消失后与空库混淆（`RobotAlbumController.kt`、`RobotAlbumPage.kt`） | 波次 2：区分列表读取失败（持久内联错误+重试）与空目录及删除提示 |
| `UI-8` | P2 | A11y | 浅色主题小号正文使用品牌橙对比度 2.61:1 / 3.05:1，低于 WCAG AA 4.5:1（`HanppieDesignTokens.kt`、`AboutSettingsContent.kt`、`RobotFilesPage.kt`） | 波次 2：使用满足 AA 对比度的语义前景色，并在 `DesignUiTest` 增加对比度数值断言 |
| `UI-9` | P2 | 测试 | 视觉回归截图测试覆盖写入 PNG 但缺乏几何防重叠与稳定验证 | 波次 2：增强关键布局不重叠与对比度/可折叠/详情返回断言 |

### 2.3 Agent 运行时、对话与语音（`AGENT-1` ~ `AGENT-12`）

| ID | 级别 | 类别 | 问题摘要与关键位置 | 处理计划 |
| --- | --- | --- | --- | --- |
| `AGENT-1` | P1 | Safety | 全局停止脚本先阻塞等待聊天 `NonCancellable` 落盘，且 `state.busy` 可隐藏/阻塞停止入口（`ConsoleModel.kt`、`ConsoleState.kt`、`ChatAgent.kt`） | 波次 1：设备停止独立于聊天持久化收尾，优先发送停机命令 |
| `AGENT-2` | P1 | Bug | `SessionRepository` 投影失败后下次写入推进 checkpoint 会永久掩盖缺失事件；重复 `eventId` 重复投影 | 波次 3：写事务按游标追平日志尾并幂等复用已有 `eventId` |
| `AGENT-3` | P1 | Bug | `ChatAgent` 首次创建会话失败或取消时提前返回绕过 `finally`，残留 `activeJob` 致对话永久不可用 | 波次 3：统一作业与阶段清理，补齐失败/取消后再次发送的真实回归测试 |
| `AGENT-4` | P1 | Security | 原始供应商异常消息/堆栈进入日志、数据库与界面，可能泄密认证头/密钥/请求体 | 波次 3：统一安全错误脱敏出口，用虚构密钥验证日志/DB/UI 三端不泄露 |
| `AGENT-5` | P1 | Safety | `HanppieAgentStrategy` 多工具响应执行完整个批次后才检查终止型副作用工具 | 波次 3：分发和持久化前拒绝含终止工具的多调用响应 |
| `AGENT-6` | P1 | Security | `ChatMarkdown` 通过联网 Coil 自动请求模型生成的任意远程图片 URL | 波次 3：默认禁用自动远程图片加载，呈现安全占位/显式链接 |
| `AGENT-7` | P2 | Bug | 中断的多工具轮次可向后续请求发送孤立工具结果，且未按 `runId` 隔离 call ID | 波次 3：按 `runId` 与完整助手轮次整体纳入或排除 `completedContext` |
| `AGENT-8` | P2 | UX | 历史对话菜单一击永久删除全部记录无确认 | 波次 3：复用确认弹窗展示会话名与不可恢复提示 |
| `AGENT-9` | P2 | UX | 全局运行锁阻止用户在等待回复/审批时查阅其他历史对话 | 波次 3：分离当前浏览会话与活动运行会话，保持单 run 并发约束 |
| `AGENT-10` | P2 | Bug | 语音识别进行中切换会话时最终文本写入新会话草稿 | 波次 3：绑定发起会话，切换时取消并丢弃过期回调 |
| `AGENT-11` | P2 | UX | 重启或取消后未开始执行的审批卡片仍显示“进行中” | 波次 3：将已拒绝/取消且未开始决定投影为终态 |
| `AGENT-12` | P2 | Bug | `CUSTOM` 供应商拉取模型目录丢弃自定义 base URL 路径前缀 | 波次 3：在自定义 base URL 基础上拼接 `/models` 并明确测试范围文案 |

### 2.4 机器人核心与 Python 包（`CORE-1` ~ `CORE-11`）

| ID | 级别 | 类别 | 问题摘要与关键位置 | 处理计划 |
| --- | --- | --- | --- | --- |
| `CORE-1` | P1 | Safety | Python `connection.py` 显式目标 IP 可被其他机器人广播改写，接收分发未校验对端与外层会话 | 波次 4：固定显式目标、统一校验对端与外层会话并将设备地址纳入 ACK 关联 |
| `CORE-2` | P1 | Safety | Python 未获握手应答即报连接成功，无收包超时，发送异常杀死循环却保留 `connected`/`armed` | 波次 4：握手确认才连接、跟踪有效收包超时、统一异常/失联撤权归零清理 |
| `CORE-3` | P1 | Safety | Python 轮速直控无租约归零，云台租约到期只删队列不发零速 | 波次 4：轮速与云台均维护截止时间与零速命令并在到期/disarm/关闭时实发 |
| `CORE-4` | P1 | Concurrency | Kotlin `AppSession.kt` 对讲上传持 `txLock` 睡眠 217–625 ms，阻塞 20 ms 操控 tick 与 `halt`/`safetyStop` | 波次 4：独立串行化对讲，`txLock` 仅保护单包发送，改用可取消 `delay` |
| `CORE-5` | P1 | Concurrency | Python 用户回调在唯一收包与控制线程同步执行，阻塞或回调内 `request` 会死锁并停摆归零 | 波次 4：将用户回调移至有界分发线程 |
| `CORE-6` | P1 | Safety | Kotlin `AppSession.kt`/`LabController.kt` 未统一遥控与 Lab 上传/启动的模式所有权 | 波次 4：在 `AppSession` 统一模式准入互斥 |
| `CORE-7` | P1 | Safety | Python 运动租约未拦截 `NaN`/`Inf` 或无上限租约 | 波次 4：强制有限且有上限的运动租约校验 |
| `CORE-8` | P2 | Concurrency | Kotlin 相机拍照/录像未与电源和维护共享 `storageAccess` 锁 | 波次 4：共享 `storageAccess` 并在取锁后复核状态 |
| `CORE-9` | P2 | Bug | Kotlin `AppSession` `powerTransition` 在派发前异常/取消时可永久卡住 | 波次 4：区分准备阶段与已派发阶段，派发前异常还原标志 |
| `CORE-10` | P2 | Protocol | Python 序号分配、组包、发包与接收窗口更新未在同一 `RLock` 下原子执行 | 波次 4：统一纳入 `RLock` 临界区 |
| `CORE-11` | P2 | Compliance | Python 缺少严格静态类型检查门禁与完整媒体函数标注 | 波次 4：补全类型标注并在工具链纳入严格类型检查 |

---

## 3. 分波次迭代实施与验证记录

> 以下按实施波次持续更新改动摘要、涉及文件与验证证据。

### 波次 1 ~ 波次 10 实施与复审收敛历程

本轮评审采用“Codex 6.2 Astra High 多维深审 → 按波次修复并补齐回归测试 → 全平台/模拟器验证 → 下一轮对抗复审”的闭环流程，共完成 **7 轮 Codex 6.2 Astra High 独立评审** 与 **10 个实施波次**，直至最终取得 **`P0: 0, P1: 0`（SIGN-OFF GRANTED）** 签收。

```mermaid
flowchart LR
    R1["Round 1 (4 workers)<br/>25 P1, 20 P2"] --> W15["Waves 1-5<br/>基线 + 核心/UI/Agent/Core 修复"]
    W15 --> R2["Round 2 (4 workers)<br/>45 项二阶并发与边界缺陷"]
    R2 --> W67["Waves 6-7<br/>协议/锁/生命周期/媒体二次加固"]
    W67 --> R3["Round 3 (4 workers)<br/>深层交错竞态与恢复路径"]
    R3 --> W8["Wave 8<br/>跨模块一致性与 Android 模拟器实测"]
    W8 --> R4["Round 4 (4 workers)<br/>0 P0, 15 P1"]
    R4 --> W9["Wave 9<br/>收口 15 项残余边界 P1"]
    W9 --> R5["Round 5 (Sign-off)<br/>0 P0, 7 P1, 2 P2"]
    R5 --> W10["Wave 10<br/>7 项微竞态 + 相机状态修复"]
    W10 --> R6["Round 6 (Sign-off)<br/>0 P0, 1 P1, 0 P2"]
    R6 --> W10B["Wave 10b<br/>Python enter_control_mode 代次隔离"]
    W10B --> R7["Round 7 (Final Sign-off)<br/>0 P0, 0 P1 · SIGN-OFF GRANTED"]
```

#### 波次 1（基线测试修复 + 核心架构与状态归属）
- **基线回归**：修复 `WorkbenchIconButton` 在 `enabled = false` 时仍绑定 `OnClick` 语义的问题（`WorkbenchIcon.kt`），并同步 4 项界面改版后的测试预期（`ConsoleUiTest.kt`、`ConfirmationDialogsUiTest.kt`、`RobotExtensionUiTest.kt`），`:shared:jvmTest` 全绿恢复。
- **生命周期与代次隔离（`ARCH-1`、`ARCH-2`、`ARCH-4`、`ARCH-10`、`ARCH-12`、`AGENT-1`）**：
  - `ConsoleModel` 拆分为模型根 `scope` 与单连接 `connectionScope`，暂停连接不再杀死相册缩略图/本地持久化任务；新增单调 `connectionRevision` 绑定所有会话回调，抽离独立原子操作占位状态替代整状态 CAS 抢占 `busy`。
  - 按机器人身份保留 `ScriptRunPhase.UNKNOWN`，同机重连延续未决状态并保留停止入口；停止机器人优先直接发送停机指令，不阻塞等待聊天持久化。
  - `WorkbenchViewModel.importScriptAudio` 改为流式上限校验（50 MiB），消除整文件先读内存。
- **跨平台窗口与凭据安全（`ARCH-6`、`ARCH-8`、`ARCH-9`、`ARCH-14`）**：
  - 引入独立 `windowActive` 信号（Android/iOS/Desktop），短暂失活即撤销驾驶输入与对讲但保留视频。
  - 切换模型供应商或环境变量覆盖端点时清空继承 `apiKey`，防止密钥泄漏至新主机。
  - 修复 Android/JVM 同路径重复创建 `Preferences DataStore` 导致的进程崩溃（`JvmWorkbenchStorage.kt`、`WorkbenchStorage.ios.kt`），改为按规范路径维持单实例；Android 文件选择器往返按目标会话代次校验并在断连恢复后支持安全续传。

#### 波次 2（UI、`DESIGN.md` 合规性与跨平台视频管线）
- **实时视频新鲜度与跨平台解码（`ARCH-3`、`ARCH-5`、`ARCH-11`、`UI-4`）**：
  - 共享层基于会话代次与单调时钟追踪实时帧到达时间（750 ms 新鲜度阈值），`VideoFrameCache` 仅按 `(ip, sessionRevision)` 作限时过渡，不再授予操控权限。
  - Desktop 与 iOS 视频显示支路改为单槽位最新帧合并并传递真实解码完成单调时间（`RobotVideo.desktop.kt`、`VideoPipeline.swift`、`RobotVideo.ios.kt`）；Android `RobotVideo.android.kt` 在 `onDispose` 立即失效代次，把 MediaCodec 与录像收尾迁移到后台线程，并隔离录像写入异常。
- **驾驶舱入场、方向约束与可发现性（`ARCH-7`/`UI-1`、`ARCH-13`/`UI-2`、`UI-3`、`UI-5`~`UI-9`）**：
  - 首页与驾驶舱共享遥控准入判定；入场等待全程提供可触达退出按钮、8 秒首帧超时与视频失败重试，视频全屏遮挡后暂停 Filament 3D 渲染降低功耗（`RobotExperience.kt`、`RobotScene.kt`）。
  - iOS `Info.plist` 放开常规方向以遵循 `DESIGN.md`，仅在进入驾驶舱时由 `HanppieApp.swift` / `IosWorkbench.kt` 锁定横屏并在退出时恢复。
  - 路由器配网提交后冻结凭据快照与二维码，展示等待进度/取消与失败原因（`ConnectionGuidePage.kt`）；修复脚本日志收起与 48dp 热区、窄屏相册详情返回、本地相册加载失败与空目录区分、浅色主题 WCAG AA 对比度语义色（`HanppieDesignTokens.kt`），并补齐 `DesignUiTest` 与 `UiReviewRegressionTest`。

#### 波次 3（Agent 运行时、事件源与安全防线）
- **事件源与会话恢复（`AGENT-2`、`AGENT-3`、`AGENT-5`、`AGENT-7`、`AGENT-11`）**：
  - `SessionRepository` 写事务先追平日志尾并幂等复用已有 `eventId`，避免投影失败后永久缺口。
  - `HanppieAgentStrategy` 在执行与持久化前整体拒绝含终止型副作用工具的多工具批次；`completedContext` 按 `runId` 与完整助手轮次原子纳入。
  - `ChatAgent` 统一首次建话与运行阶段清理；将已拒绝/取消且未执行的审批卡片投影为终态。
- **安全脱敏与交互体验（`AGENT-4`、`AGENT-6`、`AGENT-8`~`AGENT-10`、`AGENT-12`）**：
  - 新增 `ProviderErrorSanitizer`：对供应商异常执行允许清单脱敏，目录拉取仅记录 origin，阻断原始头/密钥/请求体进入日志、DB 与 UI；移除冗余 `coil-network-ktor3` 依赖，在 `ChatMarkdown` 禁用自动拉取模型生成的远程图片 URL。
  - 历史对话删除增加确认弹窗；解耦当前浏览会话与活动运行会话，支持等待回复/审批期间查阅历史；语音识别绑定发起会话，切换时取消并丢弃过期回调；`CUSTOM` 供应商保留自定义 base URL 路径前缀拼接 `/models`。

#### 波次 4 ~ 波次 5（`robot-core` 协议会话与 Python 直控安全重构）
- **Kotlin `robot-core`（`CORE-4`、`CORE-6`、`CORE-8`、`CORE-9`）**：
  - 对讲上传移出 `txLock` 串行化并改用可取消 `delay`，消除 217–625 ms 阻塞操控 tick 与急停的问题。
  - `AppSession` 引入统一 `modeMutex` 与 `storageAccess` 互斥遥控、Lab、相机、电源和维护任务；修复 `powerTransition` 派发前异常卡死问题。
- **Python `src/hanppie`（`CORE-1`~`CORE-3`、`CORE-5`、`CORE-7`、`CORE-10`、`CORE-11`）**：
  - 显式目标 IP 不再被无关广播覆写；握手必须收到确认应答才置连接成功；引入 500 ms 有效收包新鲜度与失联自动撤权归零。
  - 底盘、四轮直控与云台统一使用有限且有上限的运动租约与持久零速停止义务；收包与发送统一受 `RLock` 保护；用户回调移至独立有界分发线程防止死锁。
  - 补全 `src/hanppie` 与 `tests` 严格类型标注，接入 `ty` 与 `mypy --strict` 校验并保持静态 `__all__` 规范。

#### 波次 6 ~ 波次 9（第 2 ~ 4 轮深审收敛：消除二阶竞态、隐式残留与跨端边界）
- **Round 2（45 项二阶缺陷）→ Waves 6–7**：
  - 架构：`ConsoleModel` 增加设备连接/文件恢复串行门控与 `verifiedMac` 核对；`RobotFilesController` 修复跨重连误恢复与下载缓冲清理；`RobotExperience` 完善离线/无帧 ticker 清理与切页释放。
  - Agent：引入进程级 `.runtime-owner.lock`（`JvmAgentRuntimeStorage.kt`）阻断多实例并发写入同一数据目录；在 `NonClosingPromptExecutor` 边界包装异常为安全异常，在 `ToolExecutionFeature` 拦截并隔离已注册 Koog 工具异常（不打印原始 `Tool.Args` 或脚本源码）；引入原子 `(sessionId, draftGeneration)` 校验防止草稿跨会话错发。
  - Core：`AppSession` 增加外层包对端 IP/端口、头 XOR 与长度/负载区间校验；将 video/audio/frame/log 回调迁移至有界离环协程分发；引入 `controlEpoch` 与 `remoteWorkModeActive` 防止并发 `enterRemote`/`close` 残留遥控模式；`LabController` 增加 `stopGateLock` 与归属校验。
  - Android 实机/模拟器验证：启动 `Medium_Phone`（Android 17 / API 37）模拟器运行 `:androidApp:connectedDebugAndroidTest`，修复 `PhoneUiTest` / `PhoneChatUiTest` / `PhoneSettingsUiTest` 与新架构行为对齐并全部通过（6/6）。
- **Round 3 → Wave 8 & Round 4（0 P0, 15 P1）→ Wave 9**：
  - 收口剩余 15 项边界 P1：包括 `RemotePage` 键盘持续发射与焦点/忙碌态竞态、视频首帧新鲜度在真实渲染层清理的测试隔离、iOS `VideoPipeline.swift` 单槽位时钟传递与 Swift 模拟器类型检查通过、Python 首次发包失败不安装周期续发及离线连接同步撤权、Koog 工具元数据传递与失败类型契约等。
  - 新增四大专项回归测试套件：`ConsoleArchitectureRegressionTest.kt`、`UiReviewRegressionTest.kt`、`AgentReviewRegressionTest.kt`、`CoreReviewRegressionTest.kt`。

#### 波次 10 & 波次 10b（第 5 ~ 7 轮签收复审与最终 0 P0 / 0 P1 收口）
- **Round 5 签收审阅（`0 P0, 7 P1, 2 P2`）→ Wave 10**：
  1. `R5-ARCH P1`（`ConsoleModel.kt`）：手动 `connect(ip, appId)` 显式传 `robot = null`，杜绝复用失败发现缓存的旧 MAC 恢复文件上传。
  2. `R5-AGENT P1-3`（`ChatAgent.kt`）：`installManageJob` 拒绝替换任何未完成任务（含尚未启动的 `LAZY` 作业），`manage()` 以每任务原子 `releasedPhase` 保障 `ChatPhase.MANAGING` 仅释放一次。
  3. `R5-CORE P1-3`（`src/hanppie/robot.py`）：`enter_control_mode()` / `exit_control_mode()` 在 `_tx_lock` 内统一维护 `MODE_REMOTE`/`MODE_NORMAL` 保活与 `_mode_generation`。
  4. `R5-CORE P1-5`（`connection.py`、`AppSession.kt`）：两端统一 Channel 1 严格长度校验（仅接受 `len == 28` 或 `len >= 34 && 34 + u16(32) == len`，拒绝 29..33）。
  5. `R5-CORE P1-6`（`AppSession.kt`）：`enterRemote()` 在入口、每轮初始化与最终提交复核 `!closed.load()`，`close()` 在 `txLock` 下复核工作模式复位条件。
  6. `R5-CORE P1-7`（`AppSession.kt`）：`sendNeutral(forceActuatorStop = true)` 绕过常规子系统 tick，直接以三个独立 `runCatching` 发送控制/底盘/云台停止包。
  7. `R5-CORE P1-8`（`LabController.kt`）：本地 `startRequested == true` 时 `stopRun` 要求同时匹配 `guid` 与 `sign`。
  8. `R5-CORE P2`（`RobotCameraService.kt`）：`setRecording(false)` 清除 `storageWriteAwaitingIdle` 前检查 `!deviceStorageBusy`，不覆盖设备忙碌遥测。
- **Round 6 签收审阅（`0 P0, 1 P1, 0 P2`）→ Wave 10b**：
  - 8/9 项一次性验证通过；Codex 精准捕获唯一残余微竞态：被取代的 `enter_control_mode()` 在异常分支仍可能在更新的 `enter_control_mode()` 完成前把保活改回 `MODE_NORMAL`。
  - 修复（`src/hanppie/robot.py`）：每次 `enter_control_mode()` 在 `_tx_lock` 内递增分配独立 `start_mode_gen`，提交与 `except BaseException` 均核对代次归属（仅当仍为当前代次且未进入控制模式时才回退 `MODE_NORMAL`），同步在 `_handle_sync_disconnected()` 恢复 `MODE_NORMAL`；并在 `tests/test_robot.py` 增加确定性多线程并发回归测试。
- **Round 7 最终签收审阅（`0 P0, 0 P1` · `SIGN-OFF GRANTED`）**：
  - Codex 6.2 Astra High 独立复验 `CORE P1-3` 的全部四种并发/异常/断连场景与 Python/JVM/上游边界，正式签发 **`SIGN-OFF GRANTED`**；并随手收口新回归测试中的 1 行参数类型注解诊断。

---

## 4. 保留的已定产品与测试契约

以下经测试保护的既有契约在本轮评审中明确保留，未擅自更改：
- **`STOP_UNCONFIRMED` 释放 `canRun`（`ConsoleStateTest.kt`）**：S1 固件对脚本停止无可靠完成确认 ACK，发送真实停机命令后进入 `STOP_UNCONFIRMED` 并允许用户显式重新运行或重试停止，属于已测试的产品契约。
- **上游 `src/robomaster/` 边界**：全程零改动（`git status --porcelain --untracked-files=all -- src/robomaster` 为空）。
- **多语言与功能范围**：仅维护中英文（`values/strings.xml` 与 `values-zh/strings.xml` 保持 1,744 / 1,744 完全对齐）；未引入多机对战或鼠标云台入口。

---

## 5. 全分层验证证据与边界

所有检查均在 Wave 10b 最终代码上重新执行并全绿通过：

| 验证层级 | 执行命令 | 结果 |
| --- | --- | --- |
| Python 格式与静态检查 | `uv run ruff format --check . && uv run ruff check . && uvx ty check src/hanppie && uv run --with mypy mypy --strict --python-version 3.10 --follow-imports=silent --ignore-missing-imports src/hanppie tests` | **通过**（22 文件格式通过；`ruff`/`ty` 0 错；`mypy --strict` 21/21 源文件 0 错） |
| Python 单元测试与覆盖率 | `uv run pytest -q` | **通过**（52 passed，0 failed，总覆盖率 **80.92%** ≥ 70% 门禁） |
| Kotlin `robot-core` 单元测试 | `./gradlew :packages:robot-core:desktopTest --no-daemon` | **通过**（431 total：426 passed，0 failed，5 opt-in 实机用例 skipped） |
| Kotlin `shared` JVM/UI 回归测试 | `./gradlew :shared:jvmTest --no-daemon` | **通过**（836 total：825 passed，0 failed，11 opt-in 实机用例 skipped） |
| 桌面端编译 | `./gradlew :desktopApp:classes --no-daemon` | **通过** |
| Android 构建与静态检查 | `./gradlew :androidApp:assembleDebug :androidApp:lintDebug --no-daemon` | **通过**（0 lint error） |
| Android 模拟器 UI 仪器测试 | `./gradlew :androidApp:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.notClass=cn.elonzh.hanppie.RobotLiveUiTest --no-daemon`（`Medium_Phone` Android 17 / API 37） | **通过**（6/6 passed，0 failed） |
| iOS Swift 媒体类型检查 | `xcrun --sdk iphonesimulator swiftc -typecheck -target arm64-apple-ios17.0-simulator iosApp/Sources/Media/VideoPipeline.swift iosApp/Sources/Media/OpusAudio.swift` | **通过**（0 error） |
| 全仓 pre-commit 门禁 | `uv run prek run --all-files --show-diff-on-failure` | **通过**（最终步骤复核） |
| 上游 fork 完整性检查 | `git status --porcelain --untracked-files=all -- src/robomaster` | **通过**（输出为空） |

### 明确未验证边界
- **真机硬件（RoboMaster S1 / EP）**：本轮会话无连接实机，所有 UDP 握手、50Hz 遥控制动、Lab 部署、相机变焦/SD 拍录、枪管冷却与无线切换均为离线回环/模拟连接验证，不替代真机物理动作验收。
- **iOS 真机/模拟器 UI 运行**：已完成 iOS Swift 媒体层 Simulator `swiftc -typecheck` 验证，但未在 Xcode 真机或 iOS 模拟器上执行完整 XCUI 界面与横竖屏切换运行测试。
- **桌面/移动端真实声学与大模型服务**：语音识别权限、麦克风/扬声器声学效果及外部云端模型鉴权均在离线模拟边界内验证。

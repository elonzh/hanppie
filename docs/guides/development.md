# Hanppie 开发指南

> [文档导航](../README.md)

这里提供源码运行、构建和测试入口。实现与能力边界见[技术架构](../architecture/hanppie.md)，工程约定见 [AGENTS.md](../../AGENTS.md)。

## 环境

```bash
git clone https://github.com/elonzh/hanppie.git
cd hanppie
git lfs pull
```

- Kotlin 客户端需要 JDK 25；仓库自带 Gradle Wrapper。
- Android SDK 安装 `platforms;android-37.1` 与 Build Tools 36.1.0，在不提交的 `local.properties` 中设置 `sdk.dir`。
- iOS 需要 macOS、完整 Xcode 与 Git LFS。
- Python 工具链使用 Python 3.10 与 [uv](https://docs.astral.sh/uv/)；[Task](https://taskfile.dev/) 提供快捷命令。

## 桌面

```bash
./gradlew :desktopApp:run
./gradlew :desktopApp:createDistributable
```

Windows 使用 `gradlew.bat`。分发程序位于 `desktopApp/build/compose/binaries/main/app/`，包含 Java 运行时和 FFmpeg，不需要 Python 或系统 FFmpeg。首次运行或打包时，Gradle 从 Maven Central 获取当前平台的 FFmpeg，之后使用本地依赖缓存；应用运行时无需下载。

桌面源码运行（包括 IDE 的 Compose Hot Reload `hotRun`）、测试和打包使用同一份 FFmpeg 资源。排障时可用
`HANPPIE_FFMPEG` 指定其他可执行文件路径；自定义版本需要支持 H.264、libx264、Opus、libopus、AAC
及现有媒体命令参数。分发来源与许可证见[第三方说明](../../third-party/ffmpeg/NOTICE.md)。

### 虚拟机器人

桌面版启动时加上 `--simulate` 即可进入虚拟机器人模式。Windows 默认安装后，按 Win + R，输入 `"%ProgramFiles%\Hanppie\Hanppie.exe" --simulate` 并回车。若修改过安装位置，替换为实际路径。使用源码时在仓库根目录运行 `task desktop:demo`。主窗口标题会显示“虚拟机器人”，旁边会打开独立的仿真控制台。待设备页显示电量后点“开始操控”。在主窗口按 **F8** 可隐藏或重新打开控制台，关闭控制台不会中止仿真。

| 启动命令 | 可复现的情景 |
| --- | --- |
| `task desktop:demo` | 默认场景，电量 86% |
| `task desktop:demo SCENE=low-battery` | 电量 8%，可进入对话询问“还剩多少电量？” |
| `task desktop:demo SCENE=full-card` | 虚拟 SD 卡已满，可演练清空后再拍摄 |
| `task desktop:demo SCENE=disconnect` | 仿真时间经过 10 秒后断线一次，重置可重新计时 |

**复现一次驾驶中的故障**

1. 选择“标准”，暂停后点俯视图设置起点。每格 1 米，箭头表示车头，扇形表示相机的水平视野。恢复运行或点“开始录制”，切回主窗口用键盘或摇杆驾驶。切到控制台时，手动操控会停止。
2. 在“设备与故障”中调整电量、切换 200 毫秒操控延迟或中断图传。再次点同一故障可恢复。要测试重连，点“立即断线”，等主窗口显示断开后点控制台的“连接”。
3. 点“结束录制”，或通过断线自动结束。点“回放”可从录制起点重新运行，选择 0.5×、1×、2×，或暂停后点“单步”逐步检查。回放时手动驾驶和状态修改受限，正常播完会暂停，录到的断线会再次触发。
4. 想重新试驾时点“继续”或“重置”。重置会恢复当前预设的起点、时钟和设备状态，保留上次录制、设备设置和虚拟卡文件。断线后需要重新连接。

控制台只保留最近一次有效录制，最长 5 分钟仿真时间，重启后仍可回放。它记录操控及仿真状态变化，菜单点击、文件操作和相机视频不在其中。录制产品操作时用系统录屏捕获窗口，应用内录像只保存相机画面。

默认拍摄到本机。要演练卡满和恢复，在“设置 → 音视频 → 拍摄存储位置”选择“机器人 SD 卡”，再到同一页的“机器人 SD 卡”查看容量和格式化。格式化只清空当前演示进程的虚拟卡。

没有 Task 时，给 `:desktopApp:run` 设置环境变量 `HANPPIE_DEMO=showcase`，或换成表中的场景名。也可用 `./gradlew -PhanppieDemo=true :desktopApp:createDistributable` 生成可直接打开的 **Hanppie Demo**。正常连接实机请退出演示，清除自行设置的 `HANPPIE_DEMO` 后启动常规版。

重启会重置虚拟设备，已下载的文件、脚本、对话和操控录制 `last-drive.json` 保留在独立的演示数据目录中。时间、运动与回放的模拟范围见[架构说明](../architecture/hanppie.md#桌面虚拟机器人)。

## Android

```bash
./gradlew :androidApp:assembleDebug :androidApp:lintDebug
adb -s <设备ID> install -r androidApp/build/outputs/apk/debug/androidApp-debug.apk
```

模拟器保留默认 NAT/DHCP 配置。遇到 `No route to host` 时，检查 macOS 的本地网络权限，并用现有 SDK 冷启动模拟器，保留应用数据：

```bash
"$ANDROID_HOME/emulator/emulator" -list-avds
"$ANDROID_HOME/emulator/emulator" -avd <设备名称> -no-snapshot-load
```

`ANDROID_HOME` 应指向项目使用的同一套 SDK。手动指定机器人 IPv4/AppID 的入口位于应用“诊断”页。

## iOS

打开 `iosApp/Hanppie.xcodeproj`，选择 `Hanppie` scheme 和目标设备。设置自己的 Apple Team、Bundle ID，以及包含 multicast 能力的描述文件后运行。最低 iOS 18.5；常规工作台支持竖屏与横屏，操控驾驶舱锁定横屏全屏。

生成未签名归档：

```bash
xcodebuild -project iosApp/Hanppie.xcodeproj -scheme Hanppie \
  -destination 'generic/platform=iOS' -archivePath build/Hanppie.xcarchive \
  CODE_SIGNING_ALLOWED=NO archive
```

未签名归档不能直接安装。连接时允许“本地网络”；直连模式先在系统 Wi-Fi 设置中加入机器人热点。麦克风与照片权限按对应操作申请。

## Python

```bash
uv sync
```

原生直控通过 `hanppie.Robot` 使用 App 协议。机械动作要求显式进入控制模式、arm 和短租约，结束时归零并关闭连接：

```python
import time

from hanppie import Robot

robot = Robot(robot_ip="192.168.1.100", appid="0123abcd")
try:
    robot.initialize()
    robot.enter_control_mode()
    robot.set_led(red=0, green=255, blue=0)

    # 确认地面与射界安全后才允许机械动作。
    robot.arm()
    robot.chassis.drive_speed(x=0.1, lease_seconds=0.25)
    time.sleep(0.4)
finally:
    robot.disarm()
    robot.close()
```

仓库内的 DJI SDK fork 保留 `from robomaster import robot` 导入接口，来源见 [UPSTREAM.md](../../src/robomaster/UPSTREAM.md)。依赖约束以 [`pyproject.toml`](../../pyproject.toml) 与 [`uv.lock`](../../uv.lock) 为准。

## 验证

按修改影响面选择检查，不必每次运行全部平台：

| 范围 | 命令 |
| --- | --- |
| Python 格式、lint 与类型检查 | `task lint` |
| Python 离线测试 | `task test` |
| Kotlin 协议与共享界面 | `task kotlin:test` |
| Android 构建与 lint | `task android:check` |
| Android UI | `task android:test`，需要已连接的设备或模拟器 |
| iOS 原生与 UI | `scripts/release/ios-tests.sh`，需要 iOS 18.5+ 模拟器运行时 |
| Python 分发包 | `task build` |
| 仓库 hooks | `task prek` |

客户端 UI 先完成桌面实现与验证，再按 [AGENTS.md](../../AGENTS.md) 的要求开展 Android 验证。

桌面运行可通过 `HANPPIE_LLM_PROVIDER`、`HANPPIE_LLM_ENDPOINT`、`HANPPIE_LLM_MODEL`、`HANPPIE_LLM_API_KEY` 注入配置。真实模型测试使用测试默认供应商，需显式设置 `HANPPIE_LLM_LIVE_TEST=1` 与 `HANPPIE_LLM_API_KEY`，可用 `HANPPIE_LLM_MODEL` 覆盖模型：

```bash
./gradlew :shared:jvmTest --tests '*ChatAgentLiveTest' --rerun-tasks
```

实机测试使用 `HANPPIE_TEST_ROBOT_IP`、`HANPPIE_TEST_APPID`。`HANPPIE_TEST_ALLOW_LAB=1` 允许覆盖机内 Lab 槽位；`HANPPIE_TEST_ALLOW_REMOTE=1` 允许短时机械与红外操作。只在目标和动作范围已明确授权时启用，并关闭其他控制会话：

```bash
./gradlew :packages:robot-core:desktopTest --tests '*HardwareIntegrationTest' --rerun-tasks
./gradlew :shared:jvmTest --tests '*DesktopLiveTest' --rerun-tasks
```

API Key、设备标识与原始实机日志不得提交。离线测试、平台构建、UI 运行、设备响应与物理动作是不同的验证层级，结论与日期化证据按[技术架构](../architecture/hanppie.md)的规则记录。

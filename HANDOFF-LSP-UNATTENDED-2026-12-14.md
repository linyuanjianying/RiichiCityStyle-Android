> 早期原型记录，保留当时的故障与计划。当前进度见[换机说明](HANDOFF.md)和[第 6 版任务清单](HANDOFF-LSP-V6-2026-12-14.md)。下文行号及旧设备路径可能已经变化。

# 一番街 LSP 无人值守移植交接

2026-12-14 · 工作区 `/root/workspace` · 目标工程 `RiichiCityStyle-Android`

**交付目标是可在麻雀一番街游戏内使用的 LSP 模块 `dev.riichistyle.inject`。** 用户要求移植雀魂项目的无人值守等功能，排除源项目的皮肤解锁及清单，保留目标项目原有装扮功能。优先让模块独立运行，避免要求用户另装管理器。

**当前只有未提交的原型源码。** 最近一次回归在重连断言处退出，尚未生成包含本轮改动的模块 APK，也没有真机对局结果。接手先看第 2 节，按第 3 节分开复测。管理器第 25 版的离线验收结果仅适用于 `dev.riichistyle.manager`。

## 1. 工程位置与已有工作

- 目标仓库 `/root/workspace/RiichiCityStyle-Android`，分支 `main`，此前核对的基线为 `2d2791f`。下文以 `lsp/`、`app/`、`build/` 开头的路径均相对该仓库。
- 参考仓库 `/root/workspace/lsp-majsoul-unlock`，此前核对的提交为 `eef9fbd`。先读[源项目无人值守说明](<lsp-majsoul-unlock/README.md#L102-L111>)、[自动续场](<lsp-majsoul-unlock/docs/auto-rematch.md>)及[断线重试策略](<lsp-majsoul-unlock/hook-probe/src/main/java/com/yefeng/majmax/hookprobe/manager/UnattendedRecovery.kt>)。
- 用户提供的[一番街 APK](</storage/emulated/0/AI 工作站/麻雀一番街_2.2.8.3.apk>)已做静态核对。版本 `2.2.8.3`，版本码 `315`，包名 `com.riichicity.happywoods`，入口 `com.happywoods.riichicity.GameMainActivity`。包内含 Unity、IL2CPP 和 ToLua 相关库。手机应用列表曾显示游戏、旧模块和管理器，未确认实际安装版本或模块启用状态。
- 本次核对 `git diff --check -- lsp build.sh` 未报告格式错误。该命令不覆盖未跟踪文件。`build.sh` 已有管理器阶段改动，`ModuleEntry.java` 有本轮修改。下表其余新增类及两项 Java 测试仍未跟踪，交接工程时必须一并保存。

| 文件 | 已写入的逻辑 | 验证边界 |
| --- | --- | --- |
| [ModuleEntry](<lsp/src/dev/riichistyle/inject/ModuleEntry.java#L55-L93>) | 在目标进程注册 Activity 生命周期回调，保留原有装扮流程 | 未验证游戏内实际加载 |
| [TableWindow](<lsp/src/dev/riichistyle/inject/TableWindow.java>) | 主窗口把手、停止按钮、SurfaceView 取帧、后台识别、过期回调检查和触摸尝试 | 未验证坐标、触摸接收和手动接管 |
| [TablePanel](<lsp/src/dev/riichistyle/inject/TablePanel.java>) | 仅识别、操作选项、三四麻切换、延迟、定时停止、标记和牌面校准 | 开关、持久化和窗口生命周期尚需联调 |
| [TableVision](<lsp/src/dev/riichistyle/inject/TableVision.java>) | 局部 RGB 特征匹配，按游戏版本、人数、分辨率保存校准数据 | 依赖手工校准，缺真实对局样本和误识别统计 |
| [TurnGate](<lsp/src/dev/riichistyle/inject/TurnGate.java>) | 稳定帧、等待时间、重复操作抑制、手动接管、重连退避和到期停止 | 重连测试失败，接管逻辑有待修正 |
| [TablePolicy](<lsp/src/dev/riichistyle/manager/TablePolicy.java>) | 从模块 APK 读取 Akagi 三麻或四麻权重，尝试对 14 张门清手牌选择切牌 | 前 13 张需已排序。当前没有完整牌河、对手及场况输入，模型尚未随模块打包验证 |

## 2. 接手优先处理的问题

### P0 · 已实际失败的重连测试

最近一次串行命令在 [TurnGateTest 第 43 行](<lsp/tests/java/dev/riichistyle/inject/TurnGateTest.java#L40-L48>) 抛出 `AssertionError`，退出码 1。测试依次传入 `10025`、`20024`、`30024` 毫秒，并期待第三次返回重连动作。[TurnGate.observe](<lsp/src/dev/riichistyle/inject/TurnGate.java#L47-L85>) 在间隔超过 1500 毫秒时重置候选和稳定帧。每次采样都被当成新画面的首帧，无法进入预期的重连状态。此前反复挪动断言时间没有解决这个问题。

- [ ] 用模拟单调时钟按约 330 毫秒连续送帧，明确从哪一帧开始计时。验证首次等待 10 秒，后续 30、60、120 秒退避和上限，到期前不触发，到期后只触发一次。无需真实等待几十秒。
- [ ] 单独测试采样中断、画面消失、重连成功、用户停止和定时到期。当前长间隔分支只重置稳定帧及候选，需确认 `lostAt` 是否也应重置，避免把缺帧时间当成持续断线。
- [ ] 对“已尝试”与“游戏确认成功”分别记录结果。重连按钮识别、连接恢复、完整局面恢复是三个验收点。

### P0 · 静态核对发现的问题，尚未通过实测确认

- [ ] **手动接管标识重复。** [TableWindow 第 220 行](<lsp/src/dev/riichistyle/inject/TableWindow.java#L215-L223>) 保存的 `frame.key` 已含类型前缀，[第 95 行](<lsp/src/dev/riichistyle/inject/TableWindow.java#L92-L99>) 又拼了一次，可能导致同一局面被当作新局面。统一传递原始键，补测从窗口到门控的完整调用链。现有单元测试直接传 `next.key`，绕开了这个问题。
- [ ] **手指仍按住时的保护。** `holding` 在轮询或回调中被清除，需验证长按、拖动、多指和取消时不会重新触发操作。连续三帧没有匹配标记也可能解除锁定，应区分真实回合切换与短暂遮挡。
- [ ] **画面测试期望与实现相反。** [TableVisionTest 第 23–40 行](<lsp/tests/java/dev/riichistyle/inject/TableVisionTest.java#L23-L40>) 同时放入 `DRAW`、`WIN`、`PASS`，却期望得到 `DRAW`。[识别器](<lsp/src/dev/riichistyle/inject/TableVision.java#L123-L147>) 会拒绝摸牌与其他标记同时命中。将正常摸牌、冲突、仅和牌与跳过、部分匹配、未知牌及无关画面分成独立样例。断言具体牌值和位置，不能只检查数组长度。
- [ ] **局结算与下一场混用。** [面板第 58 行](<lsp/src/dev/riichistyle/inject/TablePanel.java#L54-L61>) 只按 `ROUND` 决定续场开关能否勾选，[门控](<lsp/src/dev/riichistyle/inject/TurnGate.java#L42-L46>) 却让 `ROUND` 与 `NEXT` 共用 `rematch`。对照源项目分别定义局内结算、整场结束和主动开新场。覆盖只校准其中一项、同时校准及中途关闭。
- [ ] **停止与恢复语义不一致。** 启动时会保存操作选项，`halt()` 又会清除，首次定位画面和失焦也可能进入停止路径。核对冷启动、回前台、旋转、只读预览及手动停止。用户明确关闭后不得自行重启。计时结束目前只关操作，定时退出游戏另列待办。

## 3. 可复现的检查步骤

早期版本曾使用 Android SDK 35 和 Xposed API 82 通过 Java 编译。之后门控和窗口又有改动。最近一次命令在第一项测试失败后提前退出，画面测试未执行，最终 Android 编译也未执行。下面是建议复测命令，本次整理文档没有重跑。

在目标工程根目录打开 Bash，先各自运行两个纯 JVM 测试，避免第一项失败掩盖第二项结果。

```bash
set -eu
pwd
git status --short --branch --untracked-files=all -- lsp build.sh
git diff --check -- lsp build.sh
mkdir -p build
out=$(mktemp -d build/lsp-check-XXXXXX)
src=lsp/src/dev/riichistyle/inject
tests=lsp/tests/java/dev/riichistyle/inject
javac --release 8 -encoding UTF-8 -d "$out" \
  "$src"/{TurnGate,TableVision}.java "$tests"/{TurnGateTest,TableVisionTest}.java
failed=0
for suite in TurnGateTest TableVisionTest; do
  if java -cp "$out" "dev.riichistyle.inject.$suite"; then
    printf '%s PASS\n' "$suite"
  else
    printf '%s FAIL\n' "$suite"
    failed=1
  fi
done
test "$failed" -eq 0
```

完整 Android Java 编译单独运行。之前未执行到的串行命令仅带了 JVM 测试用 JSON 库，缺少 Android 和 Xposed 编译依赖。下面使用早期编译成功时的依赖组合。

```bash
set -eu
out=$(mktemp -d build/lsp-android-XXXXXX)
j=app/src/main/java/dev/riichistyle/manager
sdk=${ANDROID_HOME:-/workspace/android-sdk}
javac --release 8 -encoding UTF-8 \
  -cp "$sdk/platforms/android-35/android.jar:libs/api-82.jar" -d "$out" \
  "$j"/{Hand,Akagi,Replay,ResponseOptions,WaitScore}.java \
  lsp/src/dev/riichistyle/{manager,inject}/*.java
```

## 4. P1 · 独立构建与交付

- [ ] [现有构建脚本](<build.sh#L95-L202>) 默认先构建管理器，LSP 部分只编译 `inject/*.java` 和生成的资源类。增加可独立执行的模块构建入口，包含上面的 Java 依赖和回归测试。`MANAGER_ONLY=1` 会跳过 LSP。
- [ ] 按当前原型的设计，将 `app/src/main/assets/akagi/` 下三麻、四麻权重和相应许可声明纳入模块。核对 APK 内 `assets/akagi/akagi3p.safetensors`、`assets/akagi/akagi4p.safetensors` 的路径和摘要。用打包后的文件测试两种人数切换、非法手牌、赤五、缺失权重和加载失败，确认异常时停止操作。
- [ ] 运行原有 Lua 和 C++ 测试。检查 DEX、原生库 ABI、Xposed 入口、作用域、签名和对齐。现有原生构建面向 ARM64，未验证其他架构。环境曾使用 JDK 21、SDK 35、NDK r27c、Java 8 兼容编译。
- [ ] [模块清单](<lsp/AndroidManifest.xml#L1-L8>) 仍是 `0.1.3-lsp.1`，版本码 1。新版本交付前同步更新版本码、版本名、模块常量、状态页、说明和输出名。保留[旧模块基线](<build/run-WHVjWY/RiichiCityInject-0.1.3-lsp.1.apk>)，核对签名兼容性。
- [ ] 验收后交付独立模块 APK、对应源码归档、SHA-256 清单和实测记录。手机交付目录为 `/sdcard/Download/DSH-Go/`。保留所有旧版文件，遇到同名冲突先核对。私钥不得进入源码包。没有用户授权不推送、不发布、不向 Telegram 发送文件。

## 5. P2 · 真实功能与设备验收

当前方案依赖画面校准和坐标点击。没有完整的牌局事件流、合法动作列表或执行确认。不能据此认定源项目的无人值守已经移植完成。

1. **只读验收**。经用户授权后在目标版本确认模块加载、前台窗口、取帧和校准存取。检查同一 Activity 内的登录、支付、未知弹窗和遮挡，单靠 Activity 类名不能区分这些页面。仅识别和校准期间应为零触摸输出。
2. **三麻和四麻局面**。分别验证座位、庄家首打、手牌、赤五、牌河、副露、宝牌、点数、场风、局数和本场。确认输入完整、轮到本人且操作合法后才能执行。缺少真实样本时把识别准确率标为未知。
3. **完整动作**。补齐立直、手切与摸切、吃碰杠及组合选择、荣和、自摸、拔北、九种九牌、跳过，覆盖振听、食替和补牌。加入动作确认、过期撤销、手动接管和下一操作窗口恢复。现有 `WIN`、`PASS` 仅是画面标记。
4. **持续运行**。验证局结算、收益、下一场、断线重试、重进后完整局面同步和撤销旧任务。验证停止按钮、倒计时、失焦、旋转、多窗口、崩溃、ANR、发热与耗电。只在允许自动操作的练习环境中测试，先做单步核对，再测连续操作。
5. **结果记录**。按客户端版本、模块版本、设备、分辨率、人数和场景分别记录通过、失败、跳过与未测。签名验证和真机覆盖安装分开记录。

## 6. 其余移植任务

- [ ] 对照源项目完善游戏内控制、调节、状态页，牌面提示、推荐面板、可拖动把手、操作随机性 0–10 级、模型切换和自检。管理器已有的 Akagi、Mortal 离线能力需单独评估模块集成与许可。
- [ ] 游戏内昵称、表情、区服信息、相关设置，图片重载、恢复原图、大小头像及 Spine 动画。排除源项目的皮肤解锁与清单。
- [ ] 虚拟屏、定时退出游戏、应用内 LSPatch 打包、应用内 Telegram 验证、运行状态和日志、多语言覆盖。
- [ ] 管理器的真机覆盖升级、手工验收、真实 Mortal 权重和可选 PyTorch 张量往返仍单独待验。远程 CI 及真实投递也未验证。详见[管理器历史交接](<HANDOFF-2026-12-14.md>)和[第 25 版验收记录](<docs/acceptance/manager-25-acceptance.md>)。

**保留现场。** 工作树中的新文件可能未被 Git 跟踪。不要执行 `git reset --hard` 或 `git clean`，不要用旧源码包覆盖工程，保留本机 `build/local.p12`、离线缓存和历史交付件。下次汇报分开说明源码、自动测试、模块构建和真实设备四项进度。

# 换机接手指南 · 2026-12-14

从 `main` 的仓库根目录继续开发。这里已合并 LSP 第 6 版和管理器第 25 版。此前交接文档提到的 `build/assistant-6/` 独立工作副本、未跟踪源码和旧设备绝对路径均属于合并前现场。新设备直接克隆即可取得两套项目源码。

## 当前进度与下一步

1. 先看[第 6 版交接清单](HANDOFF-LSP-V6-2026-12-14.md)和[模块说明](lsp/README.md)。用户确认第 5 版启动正常，第 6 版截图显示游戏内助手已加载，三麻练习桌上已勾选部分功能，但仍是“已录 0 种牌 / 待校准”。优先解决免校准读取与只读推荐。真实识别率、操作确认和完整无人值守仍未验收。游戏内原生装扮继续暂停，旧版原生崩溃未定位到具体函数。
2. 管理器进度见[管理器交接](HANDOFF-2026-12-14.md)、[验收清单](docs/acceptance/manager-25-acceptance.md)和[功能对照](PORT.md)。第 25 版完成历史离线验收，尚需真机升级和手工回归。它与 LSP 分开构建、分开验收。
3. 用户要求自行操作手机和测试。接手人仅离线开发、构建及分析用户主动提供的材料。请勿读屏、代为安装、启动或操作手机应用。对局验证仅限允许的练习环境。提交源码与对外发布、发送渠道消息分别授权。

## 新设备准备

```bash
git clone git@github.com:linyuanjianying/RiichiCityStyle-Android.git
cd RiichiCityStyle-Android
git status --short --branch
git log -3 --oneline
```

新设备需要单独配置仓库访问权限。原设备 SSH 身份不随仓库迁移。参考项目 [lsp-majsoul-unlock](https://github.com/linyuanjianying/lsp-majsoul-unlock) 的历史版本为 `eef9fbd17a308cb5c335e62776d1a3167767edaf`，当前工程构建无需克隆参考仓库。不要移植源项目皮肤解锁清单。

- 准备 Linux、Bash、Git、JDK 21、Python 3、g++、Clang、LLD、zipalign、Android SDK 35、Build Tools 35.0.0、NDK r27c（27.2.12479018）。将 `ANDROID_HOME` 和 `ANDROID_NDK_HOME` 设置为新机实际路径。ARM64 Linux 如使用 x86_64 SDK，需要兼容运行环境。旧机使用 QEMU 运行 aapt2。
- 管理器还需 Rust 1.94.0 和 `aarch64-linux-android` 目标。通用版还需 `armv7-linux-androideabi`、`i686-linux-android`、`x86_64-linux-android`。首次构建可能需联网下载 Cargo 依赖。计分对照需要 Python `mahjong==1.4.0`。详见[管理器构建工作流](.github/workflows/manager.yml)。
- 仓库包含构建依赖、两套 Akagi 权重、离线引擎、测试夹具和许可。真实 Mortal 训练权重、用户自选模型、游戏数据、校准配置、SDK/NDK、Rust 缓存、历史 APK、原始设备日志及签名私钥均不随 Git 迁移。

## 验证与构建

在仓库根目录执行。两个 `ONLY` 选项互斥。默认 `bash build.sh` 会构建两者。

```bash
bash -n build.sh
bash tools/verify-manager-25.sh --quick
python3 -B tests/test_verify_manager.py
python3 -B tools/test_github_release.py
python3 -B tools/test_publish_telegram_apks.py
LSP_ONLY=1 bash build.sh
MANAGER_ONLY=1 bash build.sh
```

产物位于每次新建的 `build/run-*/`。模块构建包含窗口异常、退出原因、门控、合成画面、选择组合、模型和签名包检查。管理器快检只覆盖头像和更新相关的两组 JVM 测试。旧设备验收脚本在不加 `--quick` 时还依赖旧包、缓存和旧设备导出目录。不要在空白设备上假设这些文件存在。

## 覆盖升级前必须另行保留的资料

若需要为旧安装生成可覆盖升级的 APK，请在清除旧设备前，通过个人控制的加密渠道单独备份原仓库的 `build/local.p12`。不要上传 Git、粘贴到对话或放入源码归档。新设备首次测试构建可能自动生成同名的独立测试密钥，请分开保管。仅有旧 APK、证书或摘要无法恢复原签名私钥。

升级验证还需要原签名 APK。可单独保留第 6 版模块及管理器第 25 版的 ARM64 和通用 APK，按[历史发布摘要](docs/acceptance/)核对。模块单独构建支持 `LSP_SIGNING_STORE` 与 `LSP_BASELINE_APK`，管理器单独构建支持 `MANAGER_SIGNING_STORE`。缺少旧包时构建日志可能显示跳过升级检查。发布时应核对证书与版本码，并保留旧版数据。

## 可恢复的基线

| 提交 | 对应内容 |
|---|---|
| `23df11d842a4a889a58d8f14dd20f9f00bf9d2ec` | 管理器第 25 版原始源码清单的 199 项，含当时共用构建脚本。 |
| `47f46202adb8bf40c9759beb684ab2a1173a7ecd` | 第 6 版 LSP 归档的 61 项和管理器源码。两份原归档的共用文件中仅 `build.sh` 内容不同。 |

如需核对历史发布，可用 `git worktree add --detach ../manager-25-source 23df11d` 在新目录还原当时版本。日常开发使用 `main`。迁移后的仓库首页和忽略规则已更新，重新生成的源码 ZIP 摘要可能变化。历史清单用于核对当时交付件。另保留[早期故障清单](HANDOFF-LSP-UNATTENDED-2026-12-14.md)与[第 6 版验收记录](docs/acceptance/RiichiCityInject-0.1.3-lsp.6-acceptance.md)。

# 一番街助手构建说明

当前唯一 Android 目标是 `dev.riichistyle.inject`。从仓库根目录执行 `bash build.sh` 即可运行测试并组装 ARM64 包。原有 `LSP_ONLY=1 bash build.sh` 命令仍可用。输出路径为 `build/run-*/RiichiCityInject-*.apk`。

## 构建环境

Linux 主机需提供 JDK 21、Android SDK 35、Build Tools 35.0.0、NDK r27c、Python 3、g++ 和带 `aarch64-linux-android` 标准库的 Rust 工具链。CI 使用 Rust 1.94.0。可通过 `ANDROID_HOME` 和 `ANDROID_NDK_HOME` 指定 SDK 和 NDK。ARM64 主机还需要本机 Clang、LLD 和兼容的 aapt2 运行环境。

`python3 tools/package_lsp.py /tmp/lsp-source.zip` 可创建独立源码包，目标文件需尚不存在。解压后从 `RiichiCityStyle-Android/` 执行同一构建命令。APK 验收由 `tools/verify_lsp.py` 在构建末尾执行。

## 兼容性

- Java 模型和牌谱代码放在 `lsp/src/dev/riichistyle/manager/`。其类名与 JNI 绑定有关。
- 两套 Akagi 权重放在 `lsp/assets/akagi/`，包内路径保持 `assets/akagi/`。
- 新工作区默认生成本地测试签名。需要检查覆盖升级时，可通过 `LSP_BASELINE_APK` 指定旧 APK，使用 `LSP_SIGNING_STORE` 指向原签名库。不要提交个人签名库。GitHub Actions 产物的临时签名不能保证覆盖已有安装。
- 构建与离线测试不覆盖游戏内真机兼容性。模块当前的验收范围见 [LSP 说明](lsp/README.md)。`HANDOFF-LSP-*` 与 `docs/acceptance/` 保存早期版本记录，旧路径和任务状态仅供追溯。

# 一番街助手 · Android LSP

仓库仅维护 [LSP 模块](lsp/README.md)，应用包名 `dev.riichistyle.inject`。当前版本 `0.1.3-lsp.36`，支持 Android 8.0 及以上 ARM64 设备。模块可独立构建和运行。

## 构建与检查

在仓库根目录运行 `bash build.sh`。依赖和签名说明见[构建说明](HANDOFF.md)。测试及验收通过后，脚本会输出 `build/run-*/RiichiCityInject-*.apk` 的 SHA-256。GitHub Actions 从源码压缩包重新构建，产物使用临时测试签名。

## 目录

- `lsp/` 包含模块源码、资源、模型、许可和回归测试。`src/dev/riichistyle/manager/` 是模型与牌谱相关的 Java 命名空间，和原生接口保持一致。
- `offline-engine/` 包含 Rust 引擎与 JNI 桥接代码。
- `examples/` 包含三麻和四麻示例牌谱。
- `tools/` 包含源码打包、APK 验收和可选的模型转换工具。

项目与游戏官方无隶属关系。上游署名及许可信息见 [NOTICE](NOTICE) 和 [组件许可](lsp/licenses/)。
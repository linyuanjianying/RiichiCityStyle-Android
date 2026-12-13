# RiichiCityStyle Android 管理端

基于 [RiichiCityStyle v0.1.3](https://github.com/btlstar/RiichiCityStyle/tree/v0.1.3) 管理流程的 Java 原生移植。当前版本 0.1.3-android.4，最低 Android 8.0，目标 Android 15。与上游项目及游戏官方无隶属关系。

## 第四版使用方法

- 大厅管理可以复制、切换、重命名和删除大厅。各页分别记住角色、造型、背景和大厅音乐。切换大厅保留牌桌、身份和独立对局设置。同一角色在大厅与对局共用最新造型。
- 在方案页点「选用 / 局部」，可以套用完整方案，或仅替换大厅、角色、对局、身份、牌桌、特效与音乐、所有装扮中的一组。未保存的槽位会在所选组内恢复默认。选用前可先预览。
- 在方案页点「随机池」选择各组候选，再点「抽取搭配」。清空一组候选可让该组保持原样。独立对局角色、称号和头像框单列。造型池只对抽到的大厅角色生效。每个档案有独立的随机池。
- 角色页可关联个人立绘与语音。装扮页先选具体条目，再关联图片或音乐。搭配预览将角色、背景或桌布、牌背和牌面组合展示，其他条目以文字列出。没有图片时显示文字和示意牌。预览不会模拟游戏特效或动画。

## 单独运行 Lua

源码根目录里的 [offline.lua](offline.lua) 是独立会话入口。仅需 Java 和随包的 LuaJ，在解压后的工程根目录执行以下命令即可测试，无需 Android SDK。

```sh
java -cp libs/luaj-jse-3.0.1.jar lua tests/offline_test.lua
```

```lua
local lib = dofile('offline.lua')
local s = lib.new()
s:select('一色清美','Beach Date'):equip('头像','跟随角色'):save('夏日')
s:page('第二页'):select('三宅环奈','Lucid Dream')
s:apply('夏日','portrait')
print(s:view().match.head)
```

独立会话使用内存保存状态，提供目录、角色、星标、装扮、分页、套装、单项抽取及显示结果。安卓端使用同一套核心规则，另由 Java 负责档案持久化、文件授权和界面。独立入口不加载安卓档案，也不需要游戏文件。

## 本地 Lua 规则

角色页顶部显示大厅和对局搭配。点“跟随大厅”可选择独立的对局角色或造型。两边选同一角色时，共用该角色的最新造型。装扮页的“对局身份”可单独设置称号、头像框或恢复跟随大厅。跟随角色的头像始终采用大厅造型。保存方案时会同时保存对局选择与跟随状态。

管理器只运行安装包内的 [wardrobe.lua](app/src/main/assets/wardrobe.lua)，通过 LuaJ 3.0.1 执行，采用本地目录名称。脚本改编自[上游本地装扮规则](https://github.com/btlstar/RiichiCityStyle/blob/v0.1.3/local_cosmetics.lua)，不含游戏交互、物品权限变更或注入。导入的档案按文本处理。源码包包含构建所需的 LuaJ 依赖和许可。

第二版、第三版档案可直接读取。旧搭配会作为第一个大厅，第二版对局默认跟随大厅。首次保存升级为第四版格式，旧版本无法读取。如果要保留回退选项，请在覆盖安装前分别导出旧档案。

## 操作

- 角色页支持中英文搜索、星标、切换造型和自定义角色。选择会自动保存。角色与造型可关联本机图片和音频，所有档案共用同一造型的媒体关联。关联只保存系统文档授权，移动原文件后可能需要重新关联。
- 装扮页提供 18 类搭配，可以自定义条目。头像可以跟随当前角色与造型。方案页可以保存、覆盖、选用、重命名、删除，也可以从星标或全部角色中随机搭配。
- 档案页使用本机昵称区分不同账号，不读取游戏账号。导入导出使用本应用的 UTF-8 格式，单次导出一个档案。导入会创建新档案，不带媒体文件或游戏数据。全部配置合计上限 1 MiB。卸载前请分别导出需要保留的档案。
- 目录来自[游戏官网](https://www.mahjong-jp.com/characters)和 [Steam 公告](https://store.steampowered.com/news/app/1954420)，收录 48 位角色、118 条造型和 421 条装扮。名称由公开资料整理，可能不完整，部分为英文。公告编号与部分公开视频编号附在目录里，链接交由外部应用打开。

## 客户端与备份

1. 从页面下方进入“客户端状态与文件备份”，读取 Google Play 版麻雀一番街的安装版本。使用其他渠道客户端时可能无法识别。点击“查看状态”可刷新。
2. 点击“选择资源文件”，在系统文件选择器中指定自己有权访问的单个文件。应用读取并显示大小、SHA-256 和备份匹配状态。无法选择系统保护的目录。Windows 原始资源指纹只用于参考，不代表 Android 兼容性。
3. 点击“备份当前文件”。备份前后会核对内容，同一来源的相同内容只保留一份，变更后可以另存新版本。应用只保留最近选择的源文件的读取授权。部分文件提供方可能需要再次授权。
4. 通过“查看备份 / 还原副本”选择历史记录，校验通过后使用系统选择器另存为副本。请保留足够存储空间。卸载或清除应用数据将移除内部备份，重要文件请先导出。

## LSP 注入模块（一番街本机注入）

工程下的 `lsp/` 目录提供独立的 LSPosed / LSPatch 注入模块（包名 `dev.riichistyle.inject`，产物 `RiichiCityInject-0.1.3-lsp.1.apk`），用于在 Android 端麻雀一番街（`com.riichicity.happywoods`）进程内挂载上游 v0.1.3 的 [local_cosmetics.lua](lsp/assets/local_cosmetics.lua)（装扮核心 v14）：

1. 安装 `RiichiCityInject-0.1.3-lsp.1.apk`。
2. 在 **LSPosed** 中启用「一番街本机注入」并勾选作用域「麻雀一番街」（`com.riichicity.happywoods`），或使用 **LSPatch** 将该模块嵌入一番街 APK。
3. 强行停止并重新启动麻雀一番街。
4. 在游戏原有的角色、造型、背包和装扮方案界面直接选用全部角色、造型、头像、头像框、称号、桌布、牌背、立直棒与对局特效。本地选择按游戏账号保存在客户端 `PlayerPrefs` 中，仅本机视角可见，不改动服务器拥有物、抽卡、货币或真实契约进度，也不改写磁盘上的客户端资源包。

模块采用双通道内存注入（`libriichiinject.so`，`arm64-v8a`）：
- 通过 `dl_iterate_phdr` 跨 Android linker namespace 解析并内联 Hook Lua 运行时加载入口（`luaL_loadbufferx` / `luaL_loadbuffer` / `toluaL_loadbuffer` / `xluaL_loadbuffer` / `luaL_loadstring`）。
- 同时通过 IL2CPP 运行时 API 解析并内联 Hook `UnityEngine.TextAsset::get_text` 与 `get_bytes`，在客户端读取 `lua_network` 脚本（含 `this.MjGamePost` 与 `BroadcastHandle` / `OnRecvMsg`）时按上游 `build.py` 规则在内存中完成挂载。

## 移植范围

- 原版桌面窗口和目录识别改用 Android 原生界面、PackageManager 和系统文档选择器。识别包名 com.riichicity.happywoods。
- 原版文件状态检查、备份、恢复流程改为面向已授权文件。还原仅另存副本，不覆盖游戏文件。Android 备份格式独立，不读取 Windows 恢复记录。
- 管理端本体不包含直接改写游戏安装目录的权限；游戏内本机装扮由配套的独立 LSP 模块 `dev.riichistyle.inject` 在内存解码层完成注入，管理端的“客户端与备份”页面可检测并一键跳转打开注入模块。

## 构建和验证

在工程根目录执行以下命令。需要 Linux、JDK 17 或 21、Python 3、g++、clang/lld、Android SDK Platform 35、Build Tools 35.0.0、Android NDK r27c 和 zipalign。在本机 ARM64 Ubuntu 中使用 qemu-x86_64 运行 SDK 中的 aapt2.real。标准 x86_64 SDK 直接使用 aapt2。

```sh
export ANDROID_HOME=/path/to/android-sdk
export ANDROID_NDK_HOME=/path/to/android-ndk
bash build.sh
```

脚本依次执行管理端 Java/Lua 单元测试、构建管理端 APK（`RiichiCityStyle-0.1.3-android.4.apk`），再执行 LSP 注入模块的 Lua 载荷测试与 C++ 原生单元测试（补丁核心、ELF 符号解析、AArch64 内联 Hook），最后交叉编译 `libriichiinject.so` 并打包签名 `RiichiCityInject-0.1.3-lsp.1.apk`。输出位于 build/run-*/。本机构建测试签名存放在 build/local.p12，请勿公开分发密钥。源码包不含签名私钥，换环境后生成的新签名无法直接覆盖已安装版本。准备卸载前请先导出备份。

测试范围涵盖完整性、去重、来源隔离、恢复和损坏拦截，不含真机界面或游戏客户端兼容性测试。

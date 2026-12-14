# 一番街管理器的本地发布工具

工具基于 lsp-majsoul-unlock 的 tools/publish_telegram_apks.py（eef9fbd）改写，按 GPL v3 提供，许可见同目录 COPYING。改动包括本地附件校验、显式频道选择、SQLite 投递记录和人工核对。它与 Android 应用分开交付，不随应用安装。不会自动扫描 GitHub、创建 Release、定时运行或沿用原项目频道。

## 离线验收

第 22 版起直接解压管理器源码包，在 RiichiCityStyle-Android 根目录运行。第 21 版另需将配套工具包解压到同一父目录。使用 Python 3.12、JDK 17 或 21、Android SDK Build Tools 35.0.0。ANDROID_HOME 指向 SDK，默认 /workspace/android-sdk。ARM64 Ubuntu 沿用项目的 qemu-x86_64 和 aapt2.real 配置。

```sh
python3 -B tools/test_publish_telegram_apks.py -v
python3 -B tools/publish_telegram_apks.py "$RELEASE_DIR" --previous "$OLD_APK"
```

RELEASE_DIR 是本地交付目录，包含当前版本 ARM64 和通用 APK、管理器源码 ZIP 及版本化 SHA256SUMS.txt。OLD_APK 是可信的较早版本。预览可以省略 --previous，此时只比较同批签名。校验器检查应用身份、组件、架构、资源、两包 DEX、源码清单、摘要和可选的升级路径。源码校验要求当前工程与发布时一致。其他版本的文件可以共存。默认预览无需 Telegram 依赖、频道或凭据。

## 可选投递

仅在确有分发授权时操作。该工具只投递两个 APK，正文附各自的 SHA-256 和源码链接。请自行确认接收方可通过该链接获取这一版的完整对应源码和许可。程序只检查链接格式和文件名，不验证可访问性。私有仓库链接通常不能供外部接收方下载。工具不上传源码、不处理游戏 APK。

在线模式使用 Telethon 1.46.0。由操作者在本机安全配置 TELEGRAM_RELEASE_API_ID、TELEGRAM_RELEASE_API_HASH、TELEGRAM_RELEASE_BOT_TOKEN，设置 TELEGRAM_RELEASE_ENABLED=true。请勿把这些值写入仓库或交付包。CHANNEL 是带 @ 的公开频道名，CHANNEL_ID 是该频道的带 -100 前缀的完整数值 ID。没有默认投递频道。

```sh
python3 -B tools/publish_telegram_apks.py --check-bot \
  --channel "$CHANNEL" --channel-id "$CHANNEL_ID"
```

此命令联网核对频道 ID、类型和机器人发帖权限，不发送消息。仅当需要真正发布时，才执行下一条命令。SOURCE_URL 需为指向当前版本源码 ZIP 的 HTTPS 链接。

```sh
python3 -B tools/publish_telegram_apks.py "$RELEASE_DIR" --publish \
  --previous "$OLD_APK" --source-url "$SOURCE_URL" \
  --channel "$CHANNEL" --channel-id "$CHANNEL_ID"
```

## 发送中断

记录保存在本机 ~/.local/state/riichistyle/telegram.sqlite3。可用 --ledger 指定固定的私有路径。同一频道 ID 和附件摘要仅在共用这份记录时去重。更换主机或丢失数据库会失去历史。发送前记录 pending，收到匹配的回执后标为 sent。超时、进程中断或回执不明会保留 pending。请先确认没有投递进程在运行，再到目标频道核对文件名和摘要。

已确认送达时，用下列命令登记。只有确认未送达时才将 --confirmed-sent 改为 --confirmed-unsent。两种操作均只更新本地数据库，不会发送文件。之后重新运行发布命令会跳过已确认文件。无法确认时保留 pending。

```sh
python3 -B tools/publish_telegram_apks.py --confirmed-sent "$SHA256" \
  --channel "$CHANNEL" --channel-id "$CHANNEL_ID"
```

## GitHub Release 工作流

仓库中的 `.github/workflows/telegram-release.yml` 处理已经发布的正式版。默认不开启投递。可在默认分支上手动选择 `preview`，用 GitHub 提供的仓库权限下载并验证附件，不接触 Telegram。私有仓库同样可以预览。此模式需要访问 GitHub，与前文的本地离线预览不同。

1. 当前正式版标签须为 `v` 加默认分支管理器版本。上传本机发布脚本生成的四份文件，保留原名。工作流逐项检查 GitHub 提供的文件尺寸和 SHA-256，校验源码与默认分支清单，并核对两份 APK 的升级签名。普通 CI 临时签名包无法替代原签名包。
2. 通过仓库变量 `MANAGER_PREVIOUS_TAG` 指定较早的正式版标签，通过 `MANAGER_PREVIOUS_SHA256` 固定该版本 ARM64 安装包的可信摘要（64 位小写十六进制）。较早版本的 ARM64 APK 也须在对应 Release 中。附件缺少 GitHub 摘要时停止。
3. 如需联网检查频道，在仓库 Secrets 配置上文的三个 Telegram 凭据，仓库变量 `TELEGRAM_RELEASE_CHANNEL` 和 `TELEGRAM_RELEASE_CHANNEL_ID` 对应公开频道名和编号。设置 `TELEGRAM_RELEASE_ENABLED=true` 后可选 `check-bot`，只检查频道与发帖权限。
4. 远程 `publish` 仅允许公开仓库，发送两份管理器 APK 并附对应源码链接。如需发布正式版时自动触发，还要显式设置 `TELEGRAM_AUTO_PUBLISH=true`。没有定时任务。由 GitHub 默认工作流令牌创建的 Release 可能不触发后续工作流，此时可以手动选择操作。
5. 远程流程串行执行，使用标签所指提交的状态记录，按频道 ID 与文件摘要区分附件。`success` 跳过，`pending` 停止并等待人工核对。核实后手动选择 `confirmed-sent` 或 `confirmed-unsent`，在 `receipt` 填写该版 APK 的 SHA-256。后者将状态记为 `failure`，允许下次显式发布时补发。两项核对操作均不发送文件。移动标签或改用本机数据库会改变去重范围，避免通过两套流程发送同一版。

本机可执行 `python3 -B tools/test_github_release.py -v` 运行模拟测试。当前验收覆盖真实本地附件和模拟投递。尚未验证真实 Telegram 频道或远程 CI。

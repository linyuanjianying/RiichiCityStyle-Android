package dev.riichistyle.manager;

import android.app.Activity;
import android.content.*;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.*;
import java.io.File;

public final class ReleaseActivity extends Activity {
    private ManagerAppearance ui;
    private ReleaseClient job;
    private TextView status;
    private EditText prefix;
    private LinearLayout box;
    private File ready;
    private String readyDigestSnapshot;
    private long digestRevision, pendingDigestRevision=-1, readyDigestRevision=-1;
    private static final int PICK_UPDATE = 31;
    private String pendingDigest;
    private EditText digestInput;
    private boolean overLimit, handedToInstaller;
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (digestInput == null) return;
        boolean invalid = overLimit || digestInput.length() > ReleaseInfo.MAX_DIGEST_INPUT;
        state.putBoolean("update_digest_over_limit", invalid);
        if (!invalid) state.putString("update_digest", digestInput.getText().toString());
        state.putBoolean("reselect_local", pendingDigest != null || readyDigestSnapshot != null);
    }

    private String digestLimitMessage() {
        return ui.t("摘要超过 4096 个字符，请重新输入。", "摘要超過 4096 個字元，請重新輸入。",
                "Digest exceeds 4096 characters. Enter it again.", "4096 文字以内でハッシュを再入力してください。");
    }

    private String reselectMessage() {
        return ui.t("本地校验已失效，请重新选择 APK 并验证。", "本機驗證已失效，請重新選擇 APK 並驗證。",
                "Local verification expired. Choose the APK again.", "検証が無効になりました。APK を再選択してください。");
    }

    private boolean validInput() {
        if (!overLimit && digestInput.length() <= ReleaseInfo.MAX_DIGEST_INPUT) return true;
        digestInput.setError(digestLimitMessage());
        status.setText(digestLimitMessage());
        return false;
    }

    private boolean matchesDigest(String snapshot, long revision) {
        return !overLimit && digestInput.length() <= ReleaseInfo.MAX_DIGEST_INPUT
                && ReleaseInfo.matchesLocalSnapshot(snapshot, digestInput.getText().toString(), revision, digestRevision);
    }

    public static void checkOnLaunch(Activity a) {
        SharedPreferences p = a.getSharedPreferences("updates", 0);
        long now = System.currentTimeMillis();
        if (!p.getBoolean("auto", false) || now - p.getLong("last", 0) < 21600000L) return;
        p.edit().putLong("last", now).apply();
        new Thread(() -> {
            try {
                ReleaseInfo r = new ReleaseClient().latest();
                boolean newer = r.code > ReleaseClient.installed(a);
                AuditActivity.record(a, "UPDATE", newer ? "AUTO_NEW_VERSION" : "AUTO_UP_TO_DATE", false);
                if (newer) a.runOnUiThread(() -> {
                    if (a.hasWindowFocus() && !a.isFinishing() && !a.isDestroyed() && p.getBoolean("auto", false)) {
                        ManagerAppearance ui = new ManagerAppearance(a);
                        ui.dialog(a).setMessage(ui.t("管理器有新版本：", "管理器有新版本：",
                                        "Manager update available: ", "マネージャーの新しいバージョンがあります：") + r.version)
                                .setPositiveButton(ui.t("查看", "查看", "View", "詳細を見る"),
                                        (d,w) -> a.startActivity(new Intent(a, ReleaseActivity.class)))
                                .setNegativeButton(ui.t("稍后", "稍後", "Later", "あとで"), null).show();
                    }
                });
            } catch (Exception ignored) { AuditActivity.record(a, "UPDATE", "AUTO_CHECK_FAILED", true); }
        }).start();
    }

    private Button installButton;
    private void setReady(File file) {
        if (ready != null && ready != file && !handedToInstaller) ready.delete();
        ready = file;
        handedToInstaller = false;
        readyDigestSnapshot = file == null ? null : pendingDigest;
        readyDigestRevision = readyDigestSnapshot == null ? -1 : pendingDigestRevision;
        installButton.setEnabled(file != null);
        installButton.setAlpha(file == null ? 0.5f : 1f);
    }

    private Button button(String label, Runnable action) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(ui.accent);
        b.setBackgroundTintList(ColorStateList.valueOf(ui.tint));
        b.setOnClickListener(v -> action.run());
        box.addView(b);
        return b;
    }

    @Override protected void onCreate(Bundle state) {
        ui = new ManagerAppearance(this);
        setTheme(ui.theme());
        super.onCreate(state);
        ui.applyWindow(this);
        setTitle(ui.t("管理器更新", "管理器更新", "Manager updates", "マネージャーの更新"));
        SharedPreferences p = getSharedPreferences("updates", 0);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(ui.bg);
        scroll.setFitsSystemWindows(true);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        scroll.addView(box);
        setContentView(scroll);
        TextView heading = new TextView(this);
        heading.setText(getTitle());
        heading.setTextSize(22);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setTextColor(ui.ink);
        heading.setPadding(0, 0, 0, pad / 2);
        box.addView(heading);
        CheckBox auto = new CheckBox(this);
        auto.setTextColor(ui.ink);
        auto.setButtonTintList(ColorStateList.valueOf(ui.accent));
        auto.setText(ui.t("启动时联网检查 GitHub（每 6 小时最多一次）", "啟動時連線至 GitHub 檢查更新（每 6 小時最多一次）",
                "Check GitHub on startup (at most once every 6 hours)", "起動時に GitHub で更新を確認（6 時間に 1 回まで）"));
        auto.setChecked(p.getBoolean("auto", false));
        auto.setOnCheckedChangeListener((v,b) -> p.edit().putBoolean("auto", b).apply());
        box.addView(auto);
        prefix = new EditText(this);
        prefix.setSingleLine();
        prefix.setTextColor(ui.ink);
        prefix.setHintTextColor(ui.muted);
        prefix.setBackgroundTintList(ColorStateList.valueOf(ui.accent));
        prefix.setHint(ui.t("HTTPS 加速前缀，留空直连", "HTTPS 加速前綴，留空直連",
                "HTTPS proxy prefix (blank for direct)", "HTTPS プロキシの接頭辞（空欄で直接接続）"));
        prefix.setText(p.getString("proxy", ""));
        box.addView(prefix);
        digestInput = new EditText(this);
        digestInput.setSingleLine(false);digestInput.setMinLines(2);digestInput.setMaxLines(4);
        digestInput.setTextColor(ui.ink);digestInput.setHintTextColor(ui.muted);
        digestInput.setHint(ui.t("可信 SHA-256 或 SHA256SUMS 内容（可留空手动核对）",
                "可信 SHA-256 或 SHA256SUMS 內容（可留空手動核對）",
                "Trusted SHA-256 or SHA256SUMS text (blank for manual comparison)",
                "信頼できる SHA-256 または SHA256SUMS の内容（空欄なら手動照合）"));
        digestInput.setSaveEnabled(false);
        if (state != null) {
            String saved = state.getString("update_digest", "");
            overLimit = state.getBoolean("update_digest_over_limit") || saved.length() > ReleaseInfo.MAX_DIGEST_INPUT;
            if (!overLimit) digestInput.setText(saved);
        }
        digestInput.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){
                digestRevision++;
                overLimit = s.length() > ReleaseInfo.MAX_DIGEST_INPUT;
                boolean local = pendingDigest != null || readyDigestSnapshot != null;
                if (pendingDigest != null) stopJob();
                if (readyDigestSnapshot != null) setReady(null);
                if (local) status.setText(reselectMessage());
            }
            public void afterTextChanged(android.text.Editable e){
                digestInput.setError(overLimit ? digestLimitMessage() : null);
            }
        });
        box.addView(digestInput);
        button(ui.t("清空摘要，手动核对", "清空摘要，手動核對", "Clear digest for manual comparison", "ハッシュを消して手動照合"),
                () -> digestInput.setText(""));
        button(ui.t("选择下载线路", "選擇下載線路", "Choose download route", "ダウンロード経路を選択"),
                () -> ui.dialog(this).setTitle(ui.t("加速服务会收到公开 APK 链接", "加速服務會收到公開的 APK 連結",
                                "Proxies receive the public APK URL", "プロキシに公開 APK の URL が送信されます"))
                        .setItems(new String[]{directRoute(), "gh-proxy.com", "gh.llkk.cc", "ghfast.top", "gh-proxy.org", "cors.isteed.cc"},
                                (d,i) -> prefix.setText(ROUTES[i])).show());
        button(ui.t("检查最新正式版", "檢查最新正式版", "Check for a stable release", "最新の正式版を確認"), () -> start(0));
        button(ui.t("测速并自动选线", "測速並自動選線", "Find the fastest route", "速度を測定して経路を自動選択"),
                () -> ui.dialog(this).setTitle(ui.t("比较下载速度", "比較下載速度", "Compare download speeds", "ダウンロード速度を比較"))
                        .setMessage(ui.t("将依次测试直连、5 条第三方预设线路及填写的自定义线路。每条最多读取 256 KiB。保存最快的可用线路？",
                                "將依序測試直連、5 條第三方預設線路及填寫的自訂線路。每條最多讀取 256 KiB。要儲存最快的可用線路嗎？",
                                "Test the direct connection, 5 third-party proxies and any custom route in turn, reading up to 256 KiB per route. Save the fastest available route?",
                                "直接接続、登録済みの外部プロキシ 5 件、入力した経路を順にテストします。各経路で最大 256 KiB を読み込みます。利用可能な最速の経路を保存しますか？"))
                        .setPositiveButton(ui.t("开始", "開始", "Start", "開始"), (d,i) -> start(3))
                        .setNegativeButton(ui.t("取消", "取消", "Cancel", "キャンセル"), null).show());
        button(ui.t("测速并保存线路", "測速並儲存線路", "Test and save this route", "この経路の速度を測定して保存"), () -> start(1));
        button(ui.t("下载并验证新版", "下載並驗證新版", "Download and verify update", "更新版をダウンロードして検証"), () -> start(2));
        button(ui.t("选择本地管理器 APK 并验证", "選擇本機管理器 APK 並驗證", "Choose and verify a local manager APK", "端末のマネージャー APK を選んで検証"), this::pickUpdate);
        button(ui.t("取消任务", "取消工作", "Cancel task", "処理をキャンセル"), this::stopJob);
        installButton = button(installLabel(), this::install);
        setReady(null);
        status = new TextView(this);
        status.setBackgroundColor(ui.card);
        status.setTextColor(ui.ink);
        status.setPadding(pad, pad, pad, pad);
        status.setText(ui.t("仅更新管理器。发布信息直连 GitHub。测速和下载会将完整 APK 链接追加到加速前缀，请仅使用可信服务。测速最多读取 256 KiB。",
                "僅更新管理器。直接從 GitHub 取得發行資訊。測速和下載會將完整 APK 連結附加到加速前綴，請僅使用可信任的服務。測速最多讀取 256 KiB。",
                "Only the manager is updated. Release details come directly from GitHub. Speed tests and downloads append the full APK URL to the proxy prefix. Use only trusted services. Each test reads up to 256 KiB.",
                "更新対象はマネージャーのみです。リリース情報は GitHub から直接取得します。速度測定とダウンロードではプロキシの接頭辞に APK の完全な URL を追加します。信頼できるサービスのみを使用してください。測定ごとに最大 256 KiB を読み込みます。"));
        status.setTextIsSelectable(true);
        box.addView(status);
        if (overLimit) validInput();
        else if (state != null && state.getBoolean("reselect_local")) status.setText(reselectMessage());
    }

    private void pickUpdate() {
        if (job != null || !validInput()) return;
        setReady(null);
        status.setText(ui.t("请选择可信的管理器 APK，最大 256 MiB。", "請選擇可信的管理器 APK，最大 256 MiB。",
                "Choose a trusted manager APK up to 256 MiB.", "信頼できる管理用 APK（256 MiB 以下）を選んでください。"));
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{ReleaseProvider.MIME, "application/octet-stream"})
                .putExtra(Intent.EXTRA_LOCAL_ONLY, true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { startActivityForResult(pick, PICK_UPDATE); }
        catch (ActivityNotFoundException | SecurityException e) {
            status.setText(ui.t("无法打开文件选择器。", "無法開啟檔案選擇器。", "Cannot open the file picker.", "ファイル選択画面を開けません。"));
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_UPDATE || job != null) return;
        setReady(null);
        if (result != RESULT_OK) {
            status.setText(ui.t("已取消选择", "已取消選擇", "Selection cancelled", "選択をキャンセルしました"));
            return;
        }
        final Uri uri = data == null ? null : data.getData();
        final String failure = ui.t("验证失败。请选择同签名、版本更高的管理器 APK（最大 256 MiB）。",
                "驗證失敗。請選擇相同簽章、版本更高的管理器 APK（最大 256 MiB）。",
                "Verification failed. Choose a newer manager APK signed with the same certificate (up to 256 MiB).",
                "検証できませんでした。同じ署名の新しい管理用 APK（256 MiB 以下）を選んでください。");
        if (uri == null || !"content".equals(uri.getScheme()) || data.getClipData() != null &&
                (data.getClipData().getItemCount() != 1 || !uri.equals(data.getClipData().getItemAt(0).getUri()))) {
            status.setText(failure);
            return;
        }
        if (!validInput()) return;
        final String expectedDigest = digestInput.getText().toString();
        pendingDigest = expectedDigest;
        pendingDigestRevision = digestRevision;
        final ReleaseClient client = job = new ReleaseClient();
        status.setText(ui.t("正在验证本地安装包…", "正在驗證本機安裝包…", "Verifying local APK…", "端末の APK を検証中…"));
        final String verified = ui.t("包名、升级版本和签名检查通过。请核对下方摘要，再点「系统确认安装」。",
                "套件名稱、升級版本和簽章檢查通過。請核對下方摘要，再點「系統確認安裝」。",
                "Package, upgrade version and signer checked. Compare the digest before confirming installation.",
                "パッケージ名、更新バージョン、署名を確認しました。ハッシュを照合してからインストールしてください。");
        new Thread(() -> {
            try {
                ReleaseClient.LocalUpdate update = client.importUpdate(getApplicationContext(), uri, expectedDigest);
                String resultText = update.digestMatched
                        ? ui.t("包名、版本、签名及 SHA-256 匹配。", "套件名稱、版本、簽章及 SHA-256 相符。",
                                "Package, version, signer and SHA-256 verified.", "パッケージ名、バージョン、署名、SHA-256 を確認しました。")
                        : verified;
                finishJob(client, resultText + "\n" + update.version + "\nSHA-256\n" + update.digest, update.file, null);
            } catch (ReleaseClient.DigestMismatch invalid) {
                finishJob(client, ui.t("摘要不符或清单无效，请核对后重新选择 APK。", "摘要不符或清單無效，請核對後重新選擇 APK。",
                        "Digest mismatch or invalid manifest. Check it and choose the APK again.",
                        "ハッシュが一致しないか、一覧が無効です。確認後に APK を再選択してください。"), null, null);
            } catch (Exception | OutOfMemoryError e) {
                finishJob(client, failure, null, null);
            }
        }, "LocalManagerUpdate").start();
    }

    private String directRoute() {
        return ui.t("GitHub 直连", "GitHub 直連", "Direct to GitHub", "GitHub に直接接続");
    }

    private String installLabel() {
        return ui.t("系统确认安装", "系統確認安裝", "Confirm in system installer", "システムでインストールを確認");
    }

    private static final String[] ROUTES={"", "https://gh-proxy.com/", "https://gh.llkk.cc/",
        "https://ghfast.top/", "https://gh-proxy.org/", "https://cors.isteed.cc/"};

    private long testSpeed(ReleaseClient client, ReleaseInfo info, String route) throws Exception {
        runOnUiThread(() -> {
            if (job == client) status.setText(ui.t("正在测速", "正在測速", "Testing speed", "速度を測定中")
                    + " · " + (route.isEmpty() ? directRoute() : route));
        });
        return client.speed(info, route);
    }

    private void compare(ReleaseClient client, ReleaseInfo info, String custom) throws Exception {
        java.util.Set<String> routes=new java.util.LinkedHashSet<>(java.util.Arrays.asList(ROUTES));
        routes.add(custom);
        StringBuilder report=new StringBuilder();
        long best=-1;
        String chosen=null;
        for(String candidate:routes){
            if(client.cancelled)return;
            String name = candidate.isEmpty() ? directRoute() : candidate;
            try {
                long speed = testSpeed(client, info, candidate);
                report.append(name).append("  ").append(speed).append(" KiB/s\n");
                if(speed>best){best=speed;chosen=candidate;}
            } catch (Exception ignored) {
                report.append(name).append("  ").append(ui.t("不可用", "無法使用", "Unavailable", "利用不可")).append('\n');
            }
        }
        if (chosen == null) throw new java.io.IOException();
        report.append(ui.t("已选择：", "已選擇：", "Selected: ", "選択した経路："))
                .append(chosen.isEmpty() ? directRoute() : chosen);
        finishJob(client, report.toString(), null, chosen);
    }

    private void start(int mode) {
        if (job != null) return;
        pendingDigest=null;
        setReady(null);
        String proxy;
        try { proxy = mode == 0 ? "" : ReleaseInfo.prefix(prefix.getText().toString().trim()); }
        catch (Exception ignored) {
            status.setText(ui.t("加速前缀无效，请填写不含账号或参数的 HTTPS 地址。", "加速前綴無效，請輸入不含帳號或參數的 HTTPS 網址。",
                    "Invalid proxy prefix. Enter an HTTPS URL without credentials or query parameters.",
                    "プロキシの接頭辞が無効です。認証情報やクエリのない HTTPS URL を入力してください。"));
            return;
        }
        ReleaseClient client = job = new ReleaseClient();
        status.setText(ui.t("正在检查正式版…", "正在檢查正式版…", "Checking for a stable release…", "正式版を確認中…"));
        new Thread(() -> {
            boolean checked = false;
            try {
                ReleaseInfo r = client.latest();
                long code = ReleaseClient.installed(this);
                checked = true;
                boolean newer = r.code > code;
                String label = ui.t("本机版本号 ", "本機版本號 ", "Installed build ", "インストール済みのビルド番号 ")
                        + code + " · " + r.version + " · " + r.size + ui.t(" 字节", " 位元組", " bytes", " バイト") + "\n";
                if (mode == 3) compare(client,r,proxy);
                else if (mode == 1) {
                    finishJob(client, label + testSpeed(client, r, proxy) + " KiB/s" + ui.t("（含连接耗时）", "（含連線時間）",
                            " (including connection time)", "（接続時間を含む）"), null, proxy);
                } else if (mode == 2 && newer) {
                    ReleaseClient.Download downloaded = client.download(this, r, proxy, n -> runOnUiThread(() -> {
                        if (job == client) status.setText(label + (n == 100
                                ? ui.t("校验中…", "驗證中…", "Verifying…", "検証中…")
                                : ui.t("下载 ", "下載 ", "Downloading ", "ダウンロード中 ") + n + "%"));
                    }));
                    finishJob(client, label + String.format(ui.t("验证通过，请点击「%s」。", "驗證通過，請點選「%s」。",
                            "Verified. Tap “%s”.", "検証が完了しました。「%s」をタップしてください。"), installLabel()), downloaded.file, downloaded.route);
                } else finishJob(client, label + (newer
                        ? ui.t("可下载新版", "可下載新版", "An update is available to download.", "更新版をダウンロードできます。")
                        : ui.t("无需更新", "無需更新", "No update needed.", "更新は不要です。")), null, null);
                if (!client.cancelled) AuditActivity.record(this, "UPDATE", (mode == 1 || mode == 3) ? "PROBE_OK"
                        : mode == 2 && newer ? "APK_VERIFIED" : newer ? "NEW_VERSION" : "UP_TO_DATE", false);
            } catch (Exception ignored) {
                if (!client.cancelled) AuditActivity.record(this, "UPDATE", (mode == 1 || mode == 3) ? "PROBE_FAILED"
                        : mode == 2 ? "DOWNLOAD_OR_VERIFY_FAILED" : "CHECK_FAILED", true);
                finishJob(client, failureMessage(checked ? mode : 0), null, null);
            }
        }).start();
    }

    private String failureMessage(int mode) {
        switch (mode) {
            case 1:
                return ui.t("测速失败，已保留原设置。请检查网络或换一条线路。", "測速失敗，已保留原設定。請檢查網路或更換線路。",
                        "Speed test failed. Your settings are unchanged. Check your connection or try another route.",
                        "速度測定に失敗しました。設定は変更されていません。接続を確認するか、別の経路をお試しください。");
            case 2:
                return ui.t("下载或验证失败，未安装更新。请检查网络并使用可信线路重试。", "下載或驗證失敗，未安裝更新。請檢查網路並使用可信任的線路重試。",
                        "Download or verification failed. No update was installed. Check your connection and retry using a trusted route.",
                        "ダウンロードまたは検証に失敗したため、更新はインストールされていません。接続を確認し、信頼できる経路でお試しください。");
            case 3:
                return ui.t("没有可用线路，已保留原设置。", "沒有可用的線路，已保留原設定。",
                        "No route is available. Your settings are unchanged.", "利用できる経路がありません。設定は変更されていません。");
            default:
                return ui.t("无法检查 GitHub 正式版。请检查网络或稍后重试。", "無法檢查 GitHub 正式版。請檢查網路或稍後重試。",
                        "Couldn’t check for a stable release on GitHub. Check your connection or try again later.",
                        "GitHub で正式版を確認できませんでした。接続を確認するか、しばらくしてからお試しください。");
        }
    }

    private void finishJob(ReleaseClient client, String message, File file, String proxy) {
        runOnUiThread(() -> {
            if (job != client || isFinishing() || isDestroyed()) {
                // Each client owns a distinct staged file, never a newer job's file.
                if (file != null) file.delete();
                return;
            }
            if (pendingDigest != null && !matchesDigest(pendingDigest, pendingDigestRevision)) {
                if (file != null) file.delete();
                stopJob();
                status.setText(reselectMessage());
                return;
            }
            setReady(file);
            job = null;
            pendingDigest = null;
            pendingDigestRevision = -1;
            if (proxy != null) {
                prefix.setText(proxy);
                getSharedPreferences("updates", 0).edit().putString("proxy", proxy).apply();
            }
            status.setText(message);
        });
    }

    private void stopJob() {
        if (job == null) return;
        job.cancel();
        job = null;
        pendingDigest = null;
        pendingDigestRevision = -1;
        status.setText(ui.t("已取消", "已取消", "Cancelled", "キャンセルしました"));
    }
    @Override protected void onDestroy() {
        stopJob();
        if (ready != null) setReady(null);
        super.onDestroy();
    }

    @Override protected void onResume() {
        super.onResume();
        if (ready != null) checkReady();
    }

    private boolean checkReady() {
        if (readyDigestSnapshot != null && !matchesDigest(readyDigestSnapshot, readyDigestRevision)) {
            setReady(null);
            status.setText(reselectMessage());
            return false;
        }
        if (ready != null && ready.isFile()) return true;
        setReady(null);
        status.setText(ui.t("安装包已失效，请重新选择或下载并验证。", "安裝包已失效，請重新選擇或下載並驗證。",
                "The APK is no longer available. Choose or download it again for verification.",
                "APK が見つかりません。再選択またはダウンロードして検証してください。"));
        return false;
    }

    private void install() {
        if (job != null || !checkReady()) return;
        try {
            if (!getPackageManager().canRequestPackageInstalls()) {
                status.setText(String.format(ui.t("允许安装后，返回此页再点击「%s」。", "允許安裝後，返回此頁再點選「%s」。",
                        "Allow installation from this source, return here and tap “%s” again.",
                        "この提供元からのインストールを許可し、この画面に戻ってもう一度「%s」をタップしてください。"), installLabel()));
                startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
                AuditActivity.record(this, "UPDATE", "INSTALL_SETTINGS_OPENED", false);
            } else {
                startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(ReleaseProvider.BASE + ready.getName()), ReleaseProvider.MIME)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
                handedToInstaller = true;
                AuditActivity.record(this, "UPDATE", "INSTALL_REQUESTED", false);
            }
        } catch (Exception ignored) {
            AuditActivity.record(this, "UPDATE", "INSTALL_REQUEST_FAILED", true);
            status.setText(ui.t("无法打开系统安装界面，请检查安装权限后重试。", "無法開啟系統安裝畫面，請檢查安裝權限後重試。",
                    "Couldn’t open the system installer. Check install permissions and try again.",
                    "システムのインストール画面を開けませんでした。インストール権限を確認してから再度お試しください。"));
        }
    }
}

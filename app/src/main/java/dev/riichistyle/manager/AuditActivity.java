package dev.riichistyle.manager;

import android.app.Activity;
import android.content.*;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.*;
import android.text.*;
import android.view.View;
import android.widget.*;
import java.io.*;

public final class AuditActivity extends Activity {
    // Keep selection indices tied to the fixed audit codes, independent of display language.
    private static final String[] GROUPS = {"", "MANAGER", "STUDY", "UPDATE", "PORTRAIT"};
    private ManagerAppearance ui;
    private static final int SAVE = 14;
    private Spinner category;
    private CheckBox errors;
    private EditText query;
    private TextView summary, events;
    private String filtered;
    private byte[] pending;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("manager_diagnostics", MODE_PRIVATE);
    }

    /** Use fixed event codes only. Never pass user data, paths, URLs or exception text. */
    public static synchronized void record(Context c, String category, String event, boolean error) {
        try {
            SharedPreferences p = prefs(c);
            String rows = p.getString("rows", "");
            String updated = AuditLog.add(rows, System.currentTimeMillis(), category, event, error);
            if (!updated.equals(rows)) p.edit().putString("rows", updated).apply();
        } catch (RuntimeException ignored) { /* Diagnostics are best effort. */ }
    }

    private String version(String name) {
        try {
            PackageInfo info = getPackageManager().getPackageInfo(name, 0);
            long code = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
            String label = info.versionName;
            return ui.t("已安装", "已安裝", "Installed", "インストール済み")
                    + (label != null && label.matches("[a-zA-Z0-9._+-]{1,48}") ? " " + label : "") + " (" + code + ")";
        } catch (Exception e) {
            return ui.t("未安装或不可见", "未安裝或無法偵測", "Not installed or not visible", "未インストールまたは検出不可");
        }
    }

    private Button button(String label, boolean primary) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(label);
        button.setTextColor(primary ? ui.bg : ui.ink);
        button.setBackgroundTintList(ColorStateList.valueOf(primary ? ui.accent : ui.card));
        return button;
    }

    @Override protected void onCreate(Bundle state) {
        ui = new ManagerAppearance(this);
        setTheme(ui.theme());
        super.onCreate(state);
        ui.applyWindow(this);
        setTitle(ui.t("管理器诊断", "管理器診斷", "Manager diagnostics", "マネージャーの診断"));
        ScrollView root = new ScrollView(this);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(ui.bg);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(16 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);
        root.addView(box);
        setContentView(root);
        TextView heading = new TextView(this);
        heading.setText(getTitle());
        heading.setTextSize(24);
        heading.setTextColor(ui.accent);
        heading.setPadding(0, 0, 0, pad);
        box.addView(heading);
        summary = new TextView(this);
        summary.setTextColor(ui.ink);
        box.addView(summary);
        TextView hint = new TextView(this);
        hint.setTextColor(ui.muted);
        hint.setPadding(0, 0, 0, pad);
        hint.setText(ui.t("本机仅保留最近 200 条事件，时间精确到分钟（UTC）。ZIP 包含上方版本与安装状态及筛选结果，请检查后自行分享。",
                "本機僅保留最近 200 筆事件，時間精確到分鐘（UTC）。ZIP 包含上方版本、安裝狀態及篩選結果，請檢查後自行分享。",
                "Only the latest 200 events are kept on this device, timed to the minute (UTC). The ZIP includes the versions and installation status above and the filtered events. Review it before sharing.",
                "この端末には直近の 200 件のみを分単位（UTC）で記録します。ZIP には上記のバージョンとインストール状況、絞り込み結果が含まれます。共有前に内容をご確認ください。"));
        box.addView(hint);
        String[] labels = {ui.t("全部类别", "全部類別", "All categories", "すべてのカテゴリ"),
                ui.t("管理器", "管理器", "Manager", "マネージャー") + " · " + GROUPS[1],
                ui.t("离线复盘", "離線複盤", "Offline review", "オフライン検討") + " · " + GROUPS[2],
                ui.t("更新", "更新", "Updates", "更新") + " · " + GROUPS[3],
                ui.t("图片 MOD", "圖片 MOD", "Portraits", "画像 MOD") + " · " + GROUPS[4]};
        category = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, labels);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        category.setAdapter(adapter);
        box.addView(category);
        errors = new CheckBox(this);
        errors.setTextColor(ui.ink);
        errors.setButtonTintList(ColorStateList.valueOf(ui.accent));
        errors.setText(ui.t("仅错误", "僅錯誤", "Errors only", "エラーのみ"));
        box.addView(errors);
        query = new EditText(this);
        query.setTextColor(ui.ink);
        query.setHintTextColor(ui.muted);
        query.setBackgroundTintList(ColorStateList.valueOf(ui.accent));
        query.setSingleLine();
        query.setHint(ui.t("搜索分类、事件码或时间", "搜尋類別、事件碼或時間", "Search category, code or time", "カテゴリ・イベントコード・時刻で検索"));
        query.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        query.setFilters(new InputFilter[]{new InputFilter.LengthFilter(64)});
        box.addView(query);
        Button export = button(ui.t("导出所示诊断 ZIP", "匯出所示診斷 ZIP", "Export shown diagnostics as ZIP", "表示中の診断結果を ZIP で保存"), true);
        export.setOnClickListener(v -> export());
        box.addView(export);
        String cancel = ui.t("取消", "取消", "Cancel", "キャンセル");
        String confirm = ui.t("清除", "清除", "Clear", "削除");
        Button clearGroup = button(ui.t("清除所选类别日志", "清除所選類別的記錄", "Clear selected category", "選択したカテゴリのログを削除"), false);
        clearGroup.setOnClickListener(v -> {
            int index = category.getSelectedItemPosition();
            if (index <= 0) {
                notifyResult(ui.t("请先选择一个具体类别", "請先選擇一個特定類別", "Select a specific category first.", "先にカテゴリを 1 つ選んでください。"));
                return;
            }
            String group = GROUPS[index];
            String label = labels[index];
            ui.dialog(this).setTitle(ui.t("清除「" + label + "」的全部记录？", "清除「" + label + "」的全部記錄？",
                    "Clear all entries in “" + label + "”?", "「" + label + "」のログをすべて削除しますか？"))
                .setMessage(ui.t("包括搜索和仅错误筛选隐藏的记录。其他类别和已导出的文件会保留。此操作无法撤销。",
                        "包含搜尋及僅錯誤篩選所隱藏的記錄。其他類別與已匯出的檔案會保留。此操作無法復原。",
                        "This includes entries hidden by search or the errors-only filter. Other categories and exported files will be kept. This cannot be undone.",
                        "検索や「エラーのみ」で非表示のログも削除します。他のカテゴリと保存済みのファイルは残ります。この操作は取り消せません。"))
                .setNegativeButton(cancel, null).setPositiveButton(confirm, (d,w) -> {
                    synchronized (AuditActivity.class) {
                        SharedPreferences p = prefs(this);
                        p.edit().putString("rows", AuditLog.without(p.getString("rows", ""), group)).apply();
                    }
                    refresh();
                }).show();
        });
        box.addView(clearGroup);
        Button clear = button(ui.t("清除全部日志", "清除全部記錄", "Clear all logs", "すべてのログを削除"), false);
        clear.setOnClickListener(v -> ui.dialog(this).setTitle(ui.t("清除全部诊断日志？", "清除全部診斷記錄？",
                "Clear all diagnostic logs?", "すべての診断ログを削除しますか？"))
                .setMessage(ui.t("包括未显示的类别。无法撤销，已导出的文件不受影响。",
                        "包含未顯示的類別。此操作無法復原，已匯出的檔案不受影響。",
                        "This includes hidden categories. This cannot be undone. Exported files will be kept.",
                        "非表示のカテゴリも含まれます。この操作は取り消せません。保存済みのファイルは残ります。"))
                .setNegativeButton(cancel, null).setPositiveButton(confirm, (d,w) -> {
                    synchronized (AuditActivity.class) { prefs(this).edit().remove("rows").apply(); }
                    refresh();
                }).show());
        box.addView(clear);
        events = new TextView(this);
        events.setTextColor(ui.ink);
        events.setPadding(0, pad, 0, 0);
        events.setTextIsSelectable(true);
        box.addView(events);
        if (state != null) {
            pending = state.getByteArray("zip");
            category.setSelection(state.getInt("category"));
            errors.setChecked(state.getBoolean("errors"));
            query.setText(state.getString("query"));
        } else {
            errors.setChecked(getIntent().getBooleanExtra("errors", false));
        }
        category.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> p, View v, int i, long id) { refresh(); }
            public void onNothingSelected(AdapterView<?> p) { }
        });
        errors.setOnCheckedChangeListener((v,b) -> refresh());
        query.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            public void onTextChanged(CharSequence s, int start, int before, int count) { }
            public void afterTextChanged(Editable e) { refresh(); }
        });
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putByteArray("zip", pending);
        state.putInt("category", category.getSelectedItemPosition());
        state.putBoolean("errors", errors.isChecked());
        state.putString("query", query.getText().toString());
    }

    @Override protected void onResume() {
        super.onResume();
        summary.setText("Android API " + Build.VERSION.SDK_INT + "\n"
                + ui.t("管理器", "管理器", "Manager", "マネージャー") + " · " + version(getPackageName()) + "\n"
                + ui.t("一番街客户端", "一番街用戶端", "Riichi City client", "麻雀一番街") + " · "
                + version("com.riichicity.happywoods") + "\n");
        refresh();
    }

    private void refresh() {
        int index = category.getSelectedItemPosition();
        filtered = AuditLog.filter(prefs(this).getString("rows", ""), index > 0 ? GROUPS[index] : "",
                errors.isChecked(), query.getText().toString());
        events.setText(filtered.isEmpty() ? ui.t("暂无匹配事件", "沒有符合的事件", "No matching events", "該当するイベントはありません") : filtered);
    }

    private void export() {
        try {
            pending = AuditLog.archive(summary.getText().toString(), filtered);
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("application/zip").putExtra(Intent.EXTRA_TITLE, "RiichiStyle-diagnostics.zip"), SAVE);
        } catch (Exception e) {
            pending = null;
            notifyResult(ui.t("无法创建诊断 ZIP，请检查文件选择器", "無法建立診斷 ZIP，請檢查檔案選擇器",
                    "Could not create the diagnostics ZIP. Check the file picker.", "診断 ZIP を作成できません。ファイル選択アプリをご確認ください。"));
        }
    }

    private void notifyResult(String text) {
        Toast.makeText(getApplicationContext(), text, Toast.LENGTH_LONG).show();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != SAVE) return;
        byte[] zip = pending;
        pending = null;
        if (result != RESULT_OK) return;
        Uri uri = data == null ? null : data.getData();
        if (zip == null || uri == null || !"content".equals(uri.getScheme())) {
            notifyResult(ui.t("导出未完成，请重新选择文件", "匯出未完成，請重新選擇檔案",
                    "Export incomplete. Select the file again.", "保存が完了していません。ファイルを選び直してください。"));
            return;
        }
        new Thread(() -> {
            try (OutputStream stream = getContentResolver().openOutputStream(uri, "wt")) {
                if (stream == null) throw new IOException();
                stream.write(zip);
            } catch (Exception e) {
                runOnUiThread(() -> notifyResult(ui.t("写入失败，请检查可用空间和文件权限", "寫入失敗，請檢查可用空間和檔案權限",
                        "Write failed. Check free space and file permissions.", "書き込みに失敗しました。空き容量とファイルの権限をご確認ください。")));
                return;
            }
            runOnUiThread(() -> notifyResult(ui.t("诊断 ZIP 已导出", "診斷 ZIP 已匯出", "Diagnostics ZIP exported.", "診断 ZIP を保存しました。")));
        }).start();
    }
}

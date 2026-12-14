package dev.riichistyle.manager;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.widget.*;

/** Receives one temporary document grant. Never forwards the sender's intent or extras. */
public final class ReplayShareActivity extends Activity {
    private ManagerAppearance ui;
    private Spinner format, seat;
    private CheckBox responses;

    @SuppressWarnings("deprecation")
    private Uri document(Intent intent) {
        if (!ReplayShare.accepts(intent.getType())) return null;
        boolean send = Intent.ACTION_SEND.equals(intent.getAction());
        if (!send && !Intent.ACTION_VIEW.equals(intent.getAction())) return null;
        Object stream = intent.getParcelableExtra(Intent.EXTRA_STREAM);
        if (intent.hasExtra(Intent.EXTRA_STREAM) && !(stream instanceof Uri)) return null;
        ClipData clip = intent.getClipData();
        int count = clip == null ? -1 : clip.getItemCount();
        Uri file = ReplayShare.singleFile((intent.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0,
                intent.getData(), (Uri)stream, count, count == 1 ? clip.getItemAt(0).getUri() : null);
        if (file == null || !"content".equals(file.getScheme()) || file.getAuthority() == null
                || file.getAuthority().isEmpty() || (getPackageName()+".updates").equals(file.getAuthority())) return null;
        return checkUriPermission(file, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION)
                == PackageManager.PERMISSION_GRANTED ? file : null;
    }

    private Spinner choice(LinearLayout form,String label,String[] values,int selected) {
        TextView title = new TextView(this);
        title.setText(label); title.setTextColor(ui.ink); title.setTextSize(16);
        form.addView(title);
        Spinner spinner = new Spinner(this);
        spinner.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,values));
        spinner.setSelection(selected); spinner.setContentDescription(label);
        form.addView(spinner,-1,Math.round(56*getResources().getDisplayMetrics().density));
        return spinner;
    }

    @Override protected void onCreate(Bundle saved) {
        ui = new ManagerAppearance(this); setTheme(ui.theme()); super.onCreate(saved); ui.applyWindow(this);
        Uri received;
        try { received = document(getIntent()); } catch (RuntimeException invalid) { received = null; }
        if (received == null) {
            Toast.makeText(this,ui.t("请分享一个可读取的 JSONL 牌谱文件，暂不支持网址。","請分享一個可讀取的 JSONL 牌譜檔案，暫不支援網址。","Share a single readable JSONL replay file. Links are unsupported.","読み取り可能な JSONL 牌譜ファイルを 1 件共有してください。URL は未対応です。"),Toast.LENGTH_LONG).show();
            finish(); return;
        }
        final Uri file = received;
        ScrollView scroll = new ScrollView(this); scroll.setFitsSystemWindows(true);
        LinearLayout form = new LinearLayout(this); form.setOrientation(LinearLayout.VERTICAL);
        int pad = Math.round(20*getResources().getDisplayMetrics().density);
        form.setPadding(pad,pad,pad,pad); scroll.addView(form); setContentView(scroll);
        TextView heading = new TextView(this); heading.setTextSize(24); heading.setTextColor(ui.ink);
        heading.setText(ui.t("打开共享牌谱","開啟共享牌譜","Open shared replay","共有された牌譜を開く")); form.addView(heading);
        TextView hint = new TextView(this); hint.setTextColor(ui.muted); hint.setPadding(0,pad,0,pad);
        hint.setText(ui.t("确认后在本机读取单个文件，最多 8 MiB。一番街以首局庄家为座位 0，MJAI 按牌谱顺序。","確認後在本機讀取單一檔案，最多 8 MiB。一番街以首局莊家為座位 0，MJAI 依牌譜順序。","Read one file locally after confirmation, up to 8 MiB. Seat 0 is the first dealer for Riichi City. MJAI uses replay order.","確認後に端末で 1 ファイルを読み込みます。上限 8 MiB。一番街は起家が 0、MJAI は牌譜順です。")); form.addView(hint);
        format = choice(form,ui.t("格式","格式","Format","形式"),new String[]{"MJAI · JSONL",ui.t("一番街 · 已解码事件","一番街 · 已解碼事件","Riichi City · decoded events","一番街・デコード済みイベント")},saved==null?1:saved.getInt("format"));
        seat = choice(form,ui.t("本人座位","本人座位","Your seat","自分の席"),new String[]{"0","1","2","3"},saved==null?0:saved.getInt("seat"));
        responses = new CheckBox(this); responses.setChecked(saved!=null && saved.getBoolean("responses"));
        responses.setText(ui.t("加入他家弃牌时的响应复盘","加入他家棄牌時的回應複盤","Include responses to opponents’ discards","他家の打牌への応答も検討"));form.addView(responses);
        Button open = new Button(this); open.setText(ui.t("导入复盘","匯入複盤","Import replay","牌譜を読み込む")); form.addView(open);
        open.setOnClickListener(view -> {
            int code = ReplayShare.selection(format.getSelectedItemPosition()==1,seat.getSelectedItemPosition(),responses.isChecked());
            Intent next = new Intent(this,StudyActivity.class).setData(file)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION).putExtra("shared_replay",code);
            try { startActivity(next); finish(); }
            catch (RuntimeException e) { Toast.makeText(this,ui.t("无法打开牌谱","無法開啟牌譜","Unable to open replay","牌譜を開けません"),Toast.LENGTH_LONG).show(); }
        });
        Button cancel = new Button(this); cancel.setText(android.R.string.cancel); cancel.setOnClickListener(v -> finish()); form.addView(cancel);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (format != null) {
            out.putInt("format",format.getSelectedItemPosition());out.putInt("seat",seat.getSelectedItemPosition());
            out.putBoolean("responses",responses.isChecked());
        }
    }
}

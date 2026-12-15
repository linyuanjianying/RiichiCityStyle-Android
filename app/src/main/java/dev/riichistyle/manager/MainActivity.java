package dev.riichistyle.manager;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.*;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.text.format.Formatter;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.DateFormat;
import java.util.*;
import java.util.concurrent.*;
import static android.view.ViewGroup.LayoutParams.*;

public final class MainActivity extends Activity {
    private static final String GAME = "com.riichicity.happywoods";
    private static final String INJECT_PKG = "dev.riichistyle.inject";
    // Source resource fingerprint from the upstream v0.1.3 Windows build.
    private static final String WINDOWS_SHA = "487f9f573f323089f6339bf1bb257105d2e7cd376f1b67ade8b2a0988d757990";
    private static final int PICK = 1, EXPORT = 2;
    private static final int INK=0xff153b34, MUTED=0xff516b65, GREEN=0xff116756, PALE=0xffe3f2eb, PAPER=0xfff4f5ef;
    private static final ExecutorService WORK = Executors.newSingleThreadExecutor();
    private final List<Button> actions = new ArrayList<>();
    private BackupStore store;
    private SharedPreferences prefs;
    private Uri source;
    private TextView version, file, detail, message, count, badge, injectNote;
    private Button save, history, openInject;
    private ProgressBar progress;
    private BackupStore.Fingerprint checked;
    private String filename, pendingId;
    private List<BackupStore.Entry> entries = Collections.emptyList();
    private boolean busy;
    private long jobGeneration;

    private int dp(int n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private GradientDrawable surface(int color, int radius) {
        GradientDrawable d = new GradientDrawable(); d.setColor(color); d.setCornerRadius(dp(radius)); return d;
    }
    private <T extends View> T add(LinearLayout parent, T v, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        p.topMargin = dp(top); parent.addView(v, p); return v;
    }
    private LinearLayout card(LinearLayout parent, int bg) {
        LinearLayout box = new LinearLayout(this); box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18),dp(17),dp(18),dp(18)); box.setBackground(surface(bg,20)); return add(parent,box,14);
    }
    private TextView text(LinearLayout parent, String value, int size, int color, int top, boolean strong) {
        TextView v = new TextView(this); v.setText(value); v.setTextSize(size); v.setTextColor(color);
        v.setLineSpacing(dp(2),1); if(strong) v.setTypeface(Typeface.DEFAULT_BOLD); return add(parent,v,top);
    }
    private Button button(LinearLayout box, String title, boolean primary, Runnable onClick) {
        Button b = new Button(this); b.setText(title); b.setAllCaps(false); b.setTextSize(15); b.setMinHeight(dp(48));
        b.setTextColor(primary ? Color.WHITE : GREEN); b.setPadding(dp(8),dp(10),dp(8),dp(10));
        b.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x29126655),surface(primary ? GREEN : PALE,13),null));
        b.setOnClickListener(v -> onClick.run()); actions.add(b); return add(box,b,10);
    }
    private void layout() {
        ScrollView scroll = new ScrollView(this); scroll.setBackgroundColor(PAPER); scroll.setFillViewport(true);
        LinearLayout body = new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        body.setPadding(dp(18),dp(18),dp(18),dp(26));
        scroll.setOnApplyWindowInsetsListener((v,w) -> {
            v.setPadding(w.getSystemWindowInsetLeft(), w.getSystemWindowInsetTop(), w.getSystemWindowInsetRight(), w.getSystemWindowInsetBottom()); return w;
        });
        text(body,"RIICHI CITY STYLE    /    ANDROID",12,GREEN,6,true).setLetterSpacing(.11f);
        TextView title = text(body,"客户端与备份",26,INK,6,true);
        button(body,"‹ 返回",false,this::finish);
        Drawable icon = getDrawable(R.drawable.tile); icon.setBounds(0,0,dp(36),dp(36));
        title.setCompoundDrawables(null,null,icon,null); title.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout status = card(body,INK);
        text(status,"麻雀一番街   ·   Google Play 版",13,0xffb7dfcf,0,true);
        version = text(status,"正在读取版本…",21,Color.WHITE,5,true);
        badge = text(status,"",14,0xffe2f7ed,8,false);
        LinearLayout resources = card(body,Color.WHITE);
        text(resources,"客户端资源",18,INK,0,true);
        file = text(resources,"尚未选择文件",15,INK,8,false);
        detail = text(resources,"",13,MUTED,4,false); detail.setTextIsSelectable(true);
        button(resources,"选择资源文件",true,this::pick);
        button(resources,"查看状态",false,this::refresh);
        progress = add(resources, new ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal),6);
        progress.setIndeterminate(true);
        message = text(resources,"",13,GREEN,5,false); message.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LinearLayout installBox = card(body,Color.WHITE);
        text(installBox,"本地装扮 · LSP 注入",18,INK,0,true);
        injectNote = text(installBox,"正在检测「一番街本机注入」模块…",14,MUTED,5,false);
        openInject = button(installBox,"打开一番街本机注入模块",false,this::launchInject);
        LinearLayout backup = card(body,Color.WHITE);
        text(backup,"备份与还原",18,INK,0,true);
        count = text(backup,"",14,MUTED,5,false);
        save = button(backup,"备份当前文件",true,this::backup);
        history = button(backup,"查看备份 / 还原副本",false,this::showHistory);
        text(backup,"备份保存在本应用内，卸载时会清除。还原会另存为新文件，保留原件。",13,MUTED,12,false);
        text(body,"RiichiCityStyle   ·   0.1.3-android.25",12,MUTED,20,false).setGravity(Gravity.CENTER);
        setContentView(scroll);
    }
    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        store = new BackupStore(getFilesDir().toPath().resolve("backups"));
        prefs = getSharedPreferences("manager",MODE_PRIVATE);
        String last = prefs.getString("source",null);
        if(last != null) source=Uri.parse(last);
        if(state!=null) pendingId=state.getString("export");
        layout(); refresh();
    }
    @Override protected void onSaveInstanceState(Bundle out) {
        out.putString("export",pendingId); super.onSaveInstanceState(out);
    }
    private String gameVersion() {
        try {
            PackageInfo p = getPackageManager().getPackageInfo(GAME,0);
            long code = Build.VERSION.SDK_INT>=28 ? p.getLongVersionCode() : p.versionCode;
            return "版本 " + p.versionName + "  (" + code + ")";
        } catch (PackageManager.NameNotFoundException e) { return "未检测到此版本"; }
    }
    private String injectVersion() {
        try {
            PackageInfo p = getPackageManager().getPackageInfo(INJECT_PKG,0);
            long code = Build.VERSION.SDK_INT>=28 ? p.getLongVersionCode() : p.versionCode;
            return p.versionName + " (" + code + ")";
        } catch (PackageManager.NameNotFoundException e) { return null; }
    }
    private void launchInject() {
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(INJECT_PKG);
            if(intent!=null) startActivity(intent);
            else dialog("尚未安装注入模块","请先安装配套的「一番街本机注入」(RiichiCityInject.apk)，并在 LSPosed 或 LSPatch 中对麻雀一番街启用。");
        } catch (RuntimeException e) {
            dialog("无法打开注入模块",e.getMessage());
        }
    }
    private void enable(Button b,boolean ok) { b.setEnabled(ok); b.setAlpha(ok ? 1f : .46f); }
    private void update(boolean running,String note) {
        busy=running;
        for(Button b:actions) enable(b,!running);
        enable(save,!busy && checked!=null); enable(history,!busy && !entries.isEmpty());
        count.setText("已保留 " + entries.size() + " 份备份");
        progress.setVisibility(busy ? View.VISIBLE : View.GONE);
        message.setText(note);
    }
    private interface Job { Runnable work() throws Exception; }
    private void run(String label, Job job) {
        long token=++jobGeneration;
        update(true,label);
        WORK.execute(() -> {
            try {
                Runnable success = job.work();
                runOnUiThread(() -> { if(token==jobGeneration && !isDestroyed() && !isFinishing()) success.run(); });
            } catch (Exception ex) {
                String why = ex instanceof SecurityException ? "读取授权已失效，请重新选择文件" :
                    ex instanceof FileNotFoundException ? "找不到文件，请重新选择" :
                    ex.getMessage()==null ? "请检查文件和剩余空间" : ex.getMessage();
                runOnUiThread(() -> { if(token==jobGeneration && !isDestroyed() && !isFinishing()) {
                    update(false,"操作未完成"); dialog("操作未完成",why);
                }});
            }
        });
    }
    private void dialog(String title,String body) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(body).setPositiveButton("知道了",null).show();
    }
    private String nameOf(Uri uri) {
        try(Cursor c=getContentResolver().query(uri,new String[]{OpenableColumns.DISPLAY_NAME},null,null,null)) {
            if(c!=null && c.moveToFirst() && !c.isNull(0)) return c.getString(0);
        } catch(RuntimeException ignored) { }
        return "资源文件";
    }
    private void refresh() {
        final Uri selected = source;
        checked=null; file.setText(selected==null ? "尚未选择文件" : "读取文件中…");
        detail.setText("通过系统文件选择器授权读取单个文件。");
        badge.setText("安卓资源兼容性待验证");
        run("正在查看状态…",() -> {
            String client = gameVersion();
            String lsp = injectVersion();
            List<BackupStore.Entry> copies = store.list();
            String name = selected == null ? null : nameOf(selected);
            BackupStore.Fingerprint fp=null;
            String note="可选择文件进行 SHA-256 校验和备份。";
            if(selected!=null) {
                try(InputStream in=getContentResolver().openInputStream(selected)) {
                    fp=BackupStore.inspect(in,null);
                    note=WINDOWS_SHA.equals(fp.sha) ? "与上游 Windows 原始资源一致。安卓兼容性待验证。" : "与上游 Windows 原始资源不同。安卓兼容性待验证。";
                } catch (IOException | RuntimeException e) { note="文件不可读或为空，请重新选择。"; }
            }
            final String result=note;
            final BackupStore.Fingerprint current=fp;
            boolean found=false, prior=false;
            if(current!=null) for(BackupStore.Entry entry:copies) {
                if(entry.source.equals(selected.toString())) prior=true;
                if(BackupStore.same(entry,selected.toString(),current)) {
                    try { BackupStore.verify(entry); found=true; break; } catch(IOException damaged) { }
                }
            }
            final String summary=found ? "已有相同备份，校验通过" : prior ? "当前内容没有匹配的有效备份" : "当前文件尚未备份";
            return () -> {
                entries=copies; version.setText(client); filename=name; checked=current;
                if(lsp!=null) {
                    injectNote.setText("已安装「一番街本机注入」v"+lsp+"。在 LSPosed 或 LSPatch 中勾选麻雀一番街即可在游戏内启用本机装扮覆盖。");
                    openInject.setText("打开一番街本机注入模块");
                } else {
                    injectNote.setText("未检测到「一番街本机注入」模块 (dev.riichistyle.inject)。安装配套 LSP 模块后可在游戏内启用本机装扮。");
                    openInject.setText("查看 LSP 注入说明");
                }
                if(name!=null) file.setText(name);
                if(current!=null) {
                    detail.setText(Formatter.formatFileSize(this,current.size)+"   ·   SHA-256\n"+current.sha);
                    badge.setText(summary);
                }
                update(false,result);
            };
        });
    }
    private void backup() {
        if(checked==null || source==null) return;
        final String name=filename; final Uri uri=source; final BackupStore.Fingerprint fp=checked;
        run("正在备份并校验…",() -> {
            try(InputStream in=getContentResolver().openInputStream(uri)) {
                store.save(in,uri.toString(),name,gameVersion(),fp);
            }
            List<BackupStore.Entry> copies=store.list();
            return () -> { entries=copies; badge.setText("已有相同备份，校验通过"); update(false,"备份已校验。相同文件只保留一份。");
                Toast.makeText(this,"备份已校验",Toast.LENGTH_SHORT).show(); };
        });
    }
    private void showHistory() {
        List<BackupStore.Entry> list=entries; String[] rows=new String[list.size()];
        for(int i=0;i<rows.length;i++) {
            BackupStore.Entry e=list.get(i);
            rows[i]=e.name+"\n"+DateFormat.getDateTimeInstance(DateFormat.SHORT,DateFormat.SHORT).format(new Date(e.time))+"  ·  "+e.sha.substring(0,8);
        }
        new AlertDialog.Builder(this).setTitle("备份记录").setItems(rows,(d,i) -> preview(list.get(i))).setNegativeButton("关闭",null).show();
    }
    private void preview(BackupStore.Entry e) {
        run("正在校验备份…",() -> {
            BackupStore.verify(e);
            return () -> {
                update(false,"所选备份校验通过");
                new AlertDialog.Builder(this).setTitle(e.name).setMessage("SHA-256 校验通过\n"+e.sha+"\n\n"+e.version+"\n"+Formatter.formatFileSize(this,e.size)+"\n\n另存为完整副本，不会自动写入游戏目录。")
                    .setNegativeButton("返回",(d,i) -> showHistory()).setPositiveButton("还原为副本",(d,i) -> {
                        pendingId=e.dir.getFileName().toString();
                        startPicker(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,"还原-"+e.name),EXPORT);
                    }).show();
            };
        });
    }
    private void startPicker(Intent intent,int code) {
        try { startActivityForResult(intent,code); }
        catch(ActivityNotFoundException e) { dialog("无法选择文件","请启用系统文件选择器。"); }
    }
    private void pick() {
        startPicker(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION),PICK);
    }
    @Override protected void onActivityResult(int request,int result,Intent data) {
        super.onActivityResult(request,result,data);
        if(result!=RESULT_OK || data==null || data.getData()==null) return;
        Uri uri=data.getData();
        if(!"content".equals(uri.getScheme())) { dialog("无法访问","请通过系统文件选择器选择文档。"); return; }
        if(request==PICK) {
            try { getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION); }
            catch(SecurityException ignored) { }
            if(source!=null && !uri.equals(source) && !getSharedPreferences("local-media",MODE_PRIVATE).getAll().containsValue(source.toString())) {
                try { getContentResolver().releasePersistableUriPermission(source,Intent.FLAG_GRANT_READ_URI_PERMISSION); }
                catch(SecurityException ignored) { }
            }
            source=uri; prefs.edit().putString("source",uri.toString()).apply(); refresh();
        } else if(request==EXPORT && pendingId!=null) {
            String id=pendingId; pendingId=null;
            run("正在还原副本…",() -> {
                List<BackupStore.Entry> all=store.list();
                for(BackupStore.Entry item:all) if(item.source.equals(uri.toString())) throw new IOException("请选择新文件");
                for(BackupStore.Entry item:all) if(item.dir.getFileName().toString().equals(id)) {
                    BackupStore.restore(item,uri.toString(),() -> getContentResolver().openOutputStream(uri,"wt"));
                    return () -> { update(false,"副本已另存"); dialog("副本已另存","备份已导出到所选位置。原文件未改动。"); };
                }
                throw new IOException("找不到这份备份");
            });
        }
    }
}

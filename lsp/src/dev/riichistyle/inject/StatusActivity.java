package dev.riichistyle.inject;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.ContentValues;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.OutputStream;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import dev.riichistyle.manager.ModelStore;
import dev.riichistyle.manager.TablePolicy;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/**
 * Status & guide screen matching the RiichiCityStyle-Android visual theme.
 */
public final class StatusActivity extends Activity {

    private static final int INK = 0xff1d2b27;
    private static final int MUTED = 0xff4e6058;
    private static final int GREEN = 0xff0b6b4a;
    private static final int PALE = 0xffddefe5;
    private static final int PAPER = 0xfff4f1e8;

    private TextView gameStatusView;
    private TextView bridgeStatusView;
    private TextView payloadStatusView;
    private TextView modelStatusView;
    private TextView modelSelectionStatusView;
    private final java.util.concurrent.ExecutorService modelExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private TextView embedStatusView;
    private Button embedInstallButton;
    private volatile File embeddedApk;
    private volatile Uri embeddedUri;
    private volatile boolean embedding;
    private boolean checkingModels;
    private static native String nativeSelfCheck();

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable surface(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private <T extends View> T add(LinearLayout parent, T v, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        p.topMargin = dp(top);
        parent.addView(v, p);
        return v;
    }

    private LinearLayout card(LinearLayout parent, int bg) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(17), dp(18), dp(18));
        box.setBackground(surface(bg, 20));
        return add(parent, box, 14);
    }

    private TextView text(LinearLayout parent, String value, int size, int color, int top, boolean strong) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setLineSpacing(dp(2), 1f);
        if (strong) v.setTypeface(Typeface.DEFAULT_BOLD);
        return add(parent, v, top);
    }

    private Button button(LinearLayout box, String title, boolean primary, final Runnable onClick) {
        Button b = new Button(this);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setMinHeight(dp(48));
        b.setTextColor(primary ? Color.WHITE : GREEN);
        b.setPadding(dp(8), dp(10), dp(8), dp(10));
        b.setBackground(new RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x29126655),
                surface(primary ? GREEN : PALE, 13),
                null));
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onClick.run();
            }
        });
        return add(box, b, 10);
    }

    private final java.util.concurrent.ExecutorService reader=java.util.concurrent.Executors.newSingleThreadExecutor();
    private int generation;
    private void recordMessage(String message){android.widget.Toast.makeText(this,message,android.widget.Toast.LENGTH_LONG).show();}
    private FileRack fileRack;
    private final class FileRack implements Runnable {
        final android.net.Uri uri;
        final dev.riichistyle.manager.RackDocument document;
        final android.app.AlertDialog dialog;
        final TextView output, caption;
        final Button refresh;
        final android.widget.CheckBox follow;
        boolean busy;
        int checks;
        FileRack(android.net.Uri uri,int seat){
            this.uri=uri;
            document=new dev.riichistyle.manager.RackDocument(seat);
            ScrollView scroll=new ScrollView(StatusActivity.this);
            LinearLayout box=new LinearLayout(StatusActivity.this);
            box.setOrientation(LinearLayout.VERTICAL);box.setBackgroundColor(PAPER);
            box.setPadding(dp(18),0,dp(18),dp(16));scroll.addView(box);
            caption=text(box,"读取所选文件…",13,MUTED,12,false);
            output=text(box,"",17,INK,12,false);output.setTextIsSelectable(true);
            refresh=button(box,"重新读取",true,this);
            follow=add(box,new android.widget.CheckBox(StatusActivity.this),8);
            follow.setText("每 5 秒检查新增记录");follow.setTextColor(INK);follow.setMinHeight(dp(48));
            follow.setOnCheckedChangeListener((v,on)->{
                output.removeCallbacks(this);
                if(on && !busy)run();
            });
            text(box,"仅显示文件末尾的局面。关闭窗口或切到后台会停止检查。",13,MUTED,4,false);
            dialog=new android.app.AlertDialog.Builder(StatusActivity.this).setTitle("结构化牌值 · 文件只读")
                .setView(scroll).setNegativeButton("关闭",null).setOnDismissListener(d->stop()).create();
        }
        void stop(){
            output.removeCallbacks(this);
            if(fileRack==this)fileRack=null;
            if(dialog.isShowing())dialog.dismiss();
        }
        public void run(){
            if(fileRack!=this || busy || !dialog.isShowing() || isFinishing())return;
            output.removeCallbacks(this);busy=true;refresh.setEnabled(false);
            caption.setText("正在核对文件…");
            output.setText("");
            reader.execute(()->{
                String value;boolean retry=true;
                try(InputStream in=getContentResolver().openInputStream(uri)){
                    value=document.read(in);
                }catch(dev.riichistyle.manager.RackDocument.Changed e){
                    retry=false;value="之前的记录发生改变。请关闭后重新选择文件。";
                }catch(dev.riichistyle.manager.RackDocument.TooLarge e){
                    retry=false;value="文件超过 8 MiB，请按对局拆分后重新选择。";
                }catch(SecurityException | java.io.FileNotFoundException e){
                    retry=false;value="文档已移除或无法访问，请重新选择。";
                }catch(OutOfMemoryError | StackOverflowError e){
                    retry=false;value="无法处理此文件，请选择较小的牌谱。";
                }catch(Exception e){value="记录不完整或格式、座位不符。请等写入完成或重新选择。";}
                final String result=value;final boolean available=retry;
                runOnUiThread(()->{
                    if(fileRack!=this || !dialog.isShowing() || isFinishing())return;
                    busy=false;refresh.setEnabled(available);output.setText(result);
                    caption.setText(available?"已检查 "+(++checks)+" 次 · 仅来自所选牌谱":"已停止读取");
                    if(!available){follow.setChecked(false);follow.setEnabled(false);}
                    else if(follow.isChecked())output.postDelayed(this,5000);
                });
            });
        }
    }
    @Override protected void onPause(){if(fileRack!=null)fileRack.stop();super.onPause();}
    @Override protected void onDestroy(){if(fileRack!=null)fileRack.stop();generation++;reader.shutdownNow();modelExecutor.shutdown();super.onDestroy();}
    private void refreshModelStatus() {
        if (modelSelectionStatusView == null) return;
        modelSelectionStatusView.setText("三麻 · " + ModelStore.status(getApplicationContext(), 3)
                + "\n四麻 · " + ModelStore.status(getApplicationContext(), 4));
    }

    private void pickModel(int players) {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(intent, players == 3 ? 760 : 761);
        } catch (android.content.ActivityNotFoundException failure) {
            recordMessage("未找到文件选择器");
        }
    }

    private void toggleModel(final int players, final boolean custom) {
        try {
            if (custom) ModelStore.useCustom(getApplicationContext(), players);
            else ModelStore.useBuiltIn(getApplicationContext(), players);
            refreshModelStatus();
            recordMessage((players == 3 ? "三麻 · " : "四麻 · ")
                    + (custom ? "已启用自定义模型" : "已切换为内置 Akagi"));
        } catch (Exception failure) {
            recordMessage(failure.getMessage() == null ? "无法切换模型" : failure.getMessage());
        }
    }

    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if (request == 760 || request == 761) {
            final int players = request == 760 ? 3 : 4;
            if (result != RESULT_OK || data == null || data.getData() == null) {
                recordMessage("已取消模型导入");
                return;
            }
            final android.net.Uri uri = data.getData();
            if (!"content".equals(uri.getScheme())) {
                recordMessage("请选择本地模型文档");
                return;
            }
            recordMessage("正在校验模型…");
            modelExecutor.execute(() -> {
                String outcome;
                try {
                    String status = ModelStore.install(getApplicationContext(), players, uri);
                    outcome = "导入并启用成功 · " + (players == 3 ? "三麻" : "四麻") + " · " + status;
                } catch (Throwable failure) {
                    String reason = failure.getMessage();
                    if (reason == null || reason.isEmpty()) reason = failure.getClass().getSimpleName();
                    outcome = "模型导入失败 · " + reason;
                }
                final String message = outcome;
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    refreshModelStatus();
                    recordMessage(message);
                });
            });
            return;
        }
        boolean rack=request>=720 && request<=723;
        if((!rack && (request<710 || request>713)) || result!=RESULT_OK || data==null || data.getData()==null)return;
        android.net.Uri uri=data.getData();
        if(!"content".equals(uri.getScheme())){recordMessage("请选择本地文档");return;}
        final int token=++generation;
        if(rack){
            if(fileRack!=null)fileRack.stop();
            fileRack=new FileRack(uri,request-720);
            fileRack.dialog.show();fileRack.run();return;
        }
        recordMessage("正在读取牌谱…");
        reader.execute(()->{
            try(InputStream in=getContentResolver().openInputStream(uri)){
                dev.riichistyle.manager.RecordView book=new dev.riichistyle.manager.RecordView(in,request-710,getApplicationInfo().sourceDir);
                runOnUiThread(()->{if(token==generation && !isFinishing())showRecord(book);});
            }catch(Exception | OutOfMemoryError e){runOnUiThread(()->{if(token==generation)recordMessage("读取失败，请核对首局座位、文件格式和牌谱完整性");});}
        });
    }
    private void showRecord(dev.riichistyle.manager.RecordView book){
        ScrollView scroll=new ScrollView(this);
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(18),0,dp(18),dp(12));scroll.addView(box);
        TextView output=text(box,"",16,INK,12,false);output.setTextIsSelectable(true);
        class Pages {
            int index;
            Button prev,next;
            void display(int i){
                index=i;int token=++generation;
                prev.setEnabled(false);next.setEnabled(false);output.setText("正在分析…");
                reader.execute(()->{
                    String value;
                    try{value=book.page(i);}catch(RuntimeException | OutOfMemoryError e){value="本巡无法分析";}
                    final String page=value;
                    runOnUiThread(()->{if(token!=generation || isFinishing())return;
                        output.setText(page);prev.setEnabled(i>0);next.setEnabled(i+1<book.size());scroll.scrollTo(0,0);});
                });
            }
        }
        Pages pages=new Pages();
        pages.prev=button(box,"上一巡",false,()->pages.display(pages.index-1));
        pages.next=button(box,"下一巡",true,()->pages.display(pages.index+1));
        new android.app.AlertDialog.Builder(this).setTitle("离线复盘").setView(scroll).setNegativeButton("关闭",null).setOnDismissListener(d->generation++).show();
        pages.display(0);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAPER);
        scroll.setFillViewport(true);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        body.setPadding(dp(18), dp(18), dp(18), dp(26));
        scroll.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets w) {
                v.setPadding(
                        w.getSystemWindowInsetLeft(),
                        w.getSystemWindowInsetTop(),
                        w.getSystemWindowInsetRight(),
                        w.getSystemWindowInsetBottom());
                return w;
            }
        });

        text(body, "RIICHI CITY   /   ASSISTANT", 12, GREEN, 6, true).setLetterSpacing(.11f);
        text(body, "一番街助手", 26, INK, 6, true);

        LinearLayout statusCard = card(body, 0xff003822);
        text(statusCard, "模块状态   ·   " + ModuleInfo.MODULE_VERSION, 13, 0xffb7dfcf, 0, true);
        gameStatusView = text(statusCard, "正在检查一番街安装状态…", 20, Color.WHITE, 6, true);
        bridgeStatusView = text(statusCard, "", 13, 0xffe2f7ed, 8, false);
        payloadStatusView = text(statusCard, "", 13, 0xffb7dfcf, 4, false);

        modelStatusView = text(statusCard, "", 13, 0xffe2f7ed, 6, false);
        text(statusCard, "游戏内原生装扮暂停。首页模型自检使用固定手牌。", 12, 0xffb7dfcf, 8, false);
        LinearLayout modelCard = card(body, Color.WHITE);
        text(modelCard, "三麻 / 四麻模型", 18, INK, 0, true);
        modelSelectionStatusView = text(modelCard, "", 13, MUTED, 6, false);
        button(modelCard, "导入三麻模型", false, () -> pickModel(3));
        button(modelCard, "导入四麻模型", false, () -> pickModel(4));
        button(modelCard, "启用三麻自定义", false, () -> toggleModel(3, true));
        button(modelCard, "三麻使用内置", false, () -> toggleModel(3, false));
        button(modelCard, "启用四麻自定义", false, () -> toggleModel(4, true));
        button(modelCard, "四麻使用内置", false, () -> toggleModel(4, false));
        text(modelCard, "支持 Akagi（safetensors/ONNX）与 Mortal（ONNX/PTH），单文件上限 300 MiB，自动识别格式并校验。导入与选择只在本模块内进行，游戏启动后自动同步当前启用的模型。", 12, MUTED, 6, false);
        refreshModelStatus();

        LinearLayout actionCard = card(body, Color.WHITE);
        text(actionCard, "手牌与复盘", 18, INK, 0, true);
        button(actionCard,"读取牌谱手牌",true,()->
            new android.app.AlertDialog.Builder(this).setTitle("本人座位 · 按首局选择")
                .setItems(new String[]{"东","南","西","北（四麻）"},(dialog,seat)->{
                    try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),720+seat);}
                    catch(android.content.ActivityNotFoundException e){recordMessage("未找到文件选择器");}
                }).show());
        text(actionCard,"支持一番街和 MJAI 的 JSONL 文件，最大 8 MiB。",14,MUTED,6,false);
        button(actionCard, "逐巡复盘", false, () ->
            new android.app.AlertDialog.Builder(this).setTitle("本人座位 · 起庄为东，按首局选择")
                .setItems(new String[]{"东","南","西","北（四麻）"}, (dialog,seat) -> {
                    try { startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 710+seat); }
                    catch(android.content.ActivityNotFoundException e){recordMessage("未找到文件选择器");}
                }).show());
        text(actionCard,"逐巡复盘仅支持一番街事件文件。",14,MUTED,6,false);
        button(actionCard, "手动试算", false, this::showTrial);
        LinearLayout quick = card(body, Color.WHITE);
        text(quick, "快速操作", 18, INK, 0, true);
        button(quick, "启动麻雀一番街", true, new Runnable() {
            @Override
            public void run() {
                launchPackage(ModuleInfo.TARGET_PACKAGE);
            }
        });
        button(quick, "打开装扮管理（可选）", false, new Runnable() {
            @Override
            public void run() {
                launchPackage("dev.riichistyle.manager");
            }
        });
        button(quick, "刷新模块自检", false, new Runnable() {
            @Override
            public void run() {
                refreshStatus();
            }
        });

        LinearLayout embedCard = card(body, Color.WHITE);
        text(embedCard, "LSPatch 嵌入（实验性）", 18, INK, 0, true);
        embedStatusView = text(embedCard, ModuleEmbedder.inspect(this) + " · " + ModuleEmbedder.ready(this), 14, MUTED, 6, false);
        button(embedCard, "生成嵌入 APK", true, this::startEmbedding);
        embedInstallButton = button(embedCard, "安装生成的 APK", false, this::installEmbedded);
        embedInstallButton.setEnabled(false);
        text(embedCard, "将当前模块嵌入已安装的一番街 APK，用于无 Root 的 LSPatch 方案。生成文件保存在 Download/RiichiCityStyle/；安装前可能需卸载原版游戏（会清除本机数据）。生成时请保持页面打开并预留约 2GB 空间。", 12, MUTED, 6, false);

        LinearLayout guideCard = card(body, Color.WHITE);
        text(guideCard, "游戏内助手", 18, INK, 0, true);
        text(guideCard, "在 LSPosed 中启用模块并选择麻雀一番街，重启游戏。进入允许使用助手的练习桌，点屏幕侧边的把手打开菜单，开启「出牌提示」或「无人值守」；三麻/四麻牌桌与对应模型会自动识别。「自动下一局」会按所选场次在结算后自动回大厅并开始段位匹配。", 14, MUTED, 8, false);
        setContentView(scroll);
        refreshStatus();
    }

    private void updateEmbed(final String message) {
        runOnUiThread(() -> { if (embedStatusView != null) embedStatusView.setText(message); });
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) for (File child : children) deleteTree(child);
        }
        file.delete();
    }

    private static void copyFile(File from, File to) throws Exception {
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[1024 * 1024];
            int count;
            while ((count = in.read(buffer)) > 0) out.write(buffer, 0, count);
        }
    }

    private Uri saveToDownloads(File file) throws Exception {
        if (Build.VERSION.SDK_INT < 29) return null;
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, "RiichiCityStyle-embedded.apk");
        values.put(MediaStore.MediaColumns.MIME_TYPE, "application/vnd.android.package-archive");
        values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/RiichiCityStyle");
        Uri uri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
        if (uri == null) return null;
        try (InputStream in = new FileInputStream(file); OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null) return null;
            byte[] buffer = new byte[1024 * 1024];
            int count;
            while ((count = in.read(buffer)) > 0) out.write(buffer, 0, count);
        }
        return uri;
    }

    private void startEmbedding() {
        if (embedding) return;
        embedding = true;
        embedStatusView.setText("检查嵌入环境…");
        embedInstallButton.setEnabled(false);
        new Thread(() -> {
            File work = null;
            try {
                String ready = ModuleEmbedder.ready(this);
                if (!ready.contains("已就绪")) throw new Exception(ready);
                PackageInfo info = getPackageManager().getPackageInfo(ModuleEmbedder.TARGET_PACKAGE, 0);
                ApplicationInfo app = info.applicationInfo;
                if (app.splitSourceDirs != null && app.splitSourceDirs.length > 0) throw new Exception("不支持分包 APK");
                File source = new File(app.sourceDir);
                File module = new File(getApplicationInfo().sourceDir);
                File root = new File(getFilesDir(), "embedding");
                deleteTree(root);
                if (!root.mkdirs()) throw new Exception("无法创建嵌入工作目录");
                work = new File(root, "work");
                if (!work.mkdirs()) throw new Exception("无法创建嵌入工作目录");
                long required = source.length() * 2L + module.length() * 2L + 64L * 1024 * 1024;
                if (root.getUsableSpace() < required) throw new Exception("存储空间不足");
                updateEmbed("读取并解包目标 APK…");
                ModuleEmbedder.Inputs inputs = ModuleEmbedder.prepareInputs(source, module, work);
                ModuleEmbedder.checkAbi(inputs.original, module);
                updateEmbed("正在嵌入模块（游戏 APK 较大，请耐心等待）…");
                File patched = ModuleEmbedder.patch(inputs.original, inputs.modules,
                        new File(work, "patched"), ModuleEmbedder.TARGET_PACKAGE,
                        phase -> updateEmbed("阶段 · " + phase));
                updateEmbed("校验完成，正在保存…");
                File dest = new File(root, "RiichiCityStyle-embedded.apk");
                if (dest.exists()) dest.delete();
                copyFile(patched, dest);
                deleteTree(work);
                work = null;
                embeddedApk = dest;
                Uri uri = saveToDownloads(dest);
                embeddedUri = uri;
                final String message = "生成成功 · " + ((dest.length() + 1024 * 1024 - 1) / (1024 * 1024))
                        + " MiB\n保存位置: Download/RiichiCityStyle/RiichiCityStyle-embedded.apk"
                        + (uri == null ? "\n（系统下载目录写入失败，文件保留在本机私有目录）" : "");
                runOnUiThread(() -> {
                    embedding = false;
                    embedInstallButton.setEnabled(true);
                    embedStatusView.setText(message);
                    recordMessage("嵌入 APK 已生成，可在下载目录查看");
                });
            } catch (Throwable failure) {
                final String reason = ModuleEmbedder.contextLabel(failure);
                if (work != null) deleteTree(work);
                runOnUiThread(() -> {
                    embedding = false;
                    embedStatusView.setText("嵌入失败: " + reason);
                    recordMessage("嵌入失败: " + reason);
                });
            }
        }, "riichi-embed").start();
    }

    private void installEmbedded() {
        Uri uri = embeddedUri;
        if (uri == null) { recordMessage("请先生成嵌入 APK"); return; }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
        } catch (Exception failure) {
            recordMessage("无法打开安装器，请在下载目录手动安装");
        }
    }

    private void showTrial() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), 0, dp(20), dp(12));
        text(box, "前 13 张按万、筒、条、字排序，摸牌放最后。每张用空格分开，例如一万、二条、西风、赤五筒。", 14, MUTED, 4, false);
        android.widget.EditText hand = new android.widget.EditText(this);
        hand.setHint("一万 九万 一筒 二筒 三筒 赤五筒 六筒 七筒 一条 二条 三条 北风 白板 红中");
        hand.setMaxLines(4);
        hand.setTextColor(INK);
        hand.setHintTextColor(MUTED);
        hand.setSaveEnabled(false);
        add(box, hand, 10);
        TextView result = text(box, "", 15, GREEN, 8, true);
        result.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.WHITE);
        scroll.addView(box);
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setTitle("我的手牌 · 本机试算").setView(scroll).setNegativeButton("关闭", null).create();
        Button[] buttons = new Button[2];
        final String path = getApplicationInfo().sourceDir;
        for (int i = 0; i < 2; i++) {
            final int count = 3 + i;
            buttons[i] = button(box, count == 3 ? "三麻试算" : "四麻试算", i == 0, () -> {
                String input = hand.getText().toString();
                for (Button b : buttons) b.setEnabled(false);
                hand.setEnabled(false);
                result.setText("正在试算…");
                new Thread(() -> {
                    String report = dev.riichistyle.manager.HandTrial.evaluate(new TablePolicy(path), count, input);
                    runOnUiThread(() -> {
                        if (!dialog.isShowing() || isFinishing() || isDestroyed()) return;
                        for (Button b : buttons) b.setEnabled(true);
                        hand.setEnabled(true);
                        result.setText(report);
                    });
                }, "hand-trial").start();
            });
        }
        dialog.show();
    }

    private void refreshStatus() {
        gameStatusView.setText(readGameVersion());
        payloadStatusView.setText(checkPayloadAsset());
        bridgeStatusView.setText(checkNativeBridge());
        if (checkingModels) return;
        checkingModels = true;
        modelStatusView.setText("正在检查三麻和四麻模型…");
        final String apk = getApplicationInfo().sourceDir;
        new Thread(() -> {
            TablePolicy policy = new TablePolicy(apk);
            String report = checkModel(policy, 3) + "\n" + checkModel(policy, 4);
            runOnUiThread(() -> {
                checkingModels = false;
                if (!isFinishing() && !isDestroyed()) modelStatusView.setText(report);
            });
        }, "model-self-test").start();
    }

    private static String checkModel(TablePolicy policy, int count) {
        String label = count == 3 ? "三麻" : "四麻";
        try {
            String[] hand = "1m 9m 1p 2p 3p 0p 6p 7p 1s 2s 3s 4z 5z 7z".split(" ");
            int index = policy.choose(count, hand);
            if (index != (count == 3 ? 13 : 11)) return label + "模型自检失败 · 样例结果异常";
            return label + "模型自检通过 · 示例切" + TablePolicy.tileName(hand[index]);
        } catch (Exception | LinkageError | OutOfMemoryError failure) {
            return label + "模型自检失败 · " + failure.getClass().getSimpleName();
        }
    }

    private String readGameVersion() {
        try {
            PackageInfo p = getPackageManager().getPackageInfo(ModuleInfo.TARGET_PACKAGE, 0);
            long code = Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
            return "已安装麻雀一番街  v" + p.versionName + " (" + code + ")";
        } catch (PackageManager.NameNotFoundException e) {
            return "未检测到麻雀一番街 (" + ModuleInfo.TARGET_PACKAGE + ")";
        }
    }

    private String checkPayloadAsset() {
        InputStream in = null;
        try {
            in = getAssets().open("local_cosmetics.lua");
            int total = 0;
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) total += n;
            return "装扮核心脚本：local_cosmetics.lua (v14 · " + total + " 字节)";
        } catch (Throwable t) {
            return "装扮核心脚本读取失败：" + t.getMessage();
        } finally {
            if (in != null) {
                try { in.close(); } catch (Throwable ignored) { }
            }
        }
    }

    private String checkNativeBridge() {
        try {
            System.loadLibrary("riichiinject");
            String check = nativeSelfCheck();
            return check != null && check.startsWith("ok|")
                    ? "原生库本机自检通过" : "原生库本机自检失败 · 样例异常";
        } catch (Throwable t) {
            return "原生注入桥自检异常：" + t.getClass().getSimpleName() + " - " + t.getMessage();
        }
    }

    private void launchPackage(String pkg) {
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(pkg);
            if (intent != null) {
                startActivity(intent);
            }
        } catch (Throwable ignored) {
        }
    }
}

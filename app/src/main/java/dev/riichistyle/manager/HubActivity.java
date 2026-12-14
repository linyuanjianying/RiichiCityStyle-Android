package dev.riichistyle.manager;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.content.res.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Launcher and shared language and theme preferences. */
public final class HubActivity extends Activity {
    private static final String[] LANG={"","简体中文","繁體中文","English","日本語"};
    private static final String[] DOCUMENTS={"akagi/LICENSE.txt","akagi/NOTICE","ort/LICENSE","ort/ThirdPartyNotices.txt","LUAJ-LICENSE.txt",
        "mortal/Mortal-LICENSE.txt","mortal/NOTICE-Mortal","mortal/LICENSE","mortal/NOTICE","mortal/PORT-NOTICE.txt"};
    private static final String[] TITLES={"Akagi · License","Akagi · Notice","ONNX Runtime · License","ONNX Runtime · Third-party notices","LuaJ · License",
        "Mortal · AGPL v3","Mortal · Notice","mortal-sp · License","mortal-sp · Notice","Android · Source & licenses"};
    private SharedPreferences settings;
    private int lang,mode,bg,card,ink,muted,accent,tint;
    private boolean dark;
    private LinearLayout packages;
    private ScrollView scroll;
    private final HubState state=new HubState();
    private final java.util.concurrent.ExecutorService reader=java.util.concurrent.Executors.newSingleThreadExecutor();
    private TextView preview, overlayStatus;
    private final Runnable overlayObserver=this::refreshOverlay;
    private Switch showHints,hideGrip;
    private final SharedPreferences.OnSharedPreferenceChangeListener hintsChanged=(p,key)->{
        if(hideGrip!=null && (key==null || StudyOverlay.HIDE_HANDLE.equals(key)))
            hideGrip.setChecked(StudyOverlay.hideHandle(p));
        if(showHints!=null && (key==null || StudyOverlay.HINTS.equals(key)))
            showHints.setChecked(p.getBoolean(StudyOverlay.HINTS,true));
    };
    private String timerTitle(){return t("定时关闭复盘窗口","定時關閉複盤視窗","Review window timer","検討ウィンドウのタイマー");}
    private void timerDialog(){
        OverlayState.TimerControl.Snapshot snapshot=StudyOverlay.clockControl.snapshot();
        if(snapshot==null){
            Toast.makeText(this,t("请先在复盘页显示悬浮窗","請先在複盤頁顯示浮動視窗","Show the overlay from Review first.","先に検討画面からオーバーレイを表示してください。"),Toast.LENGTH_LONG).show();
            return;
        }
        AlertDialog.Builder builder=dialog().setTitle(timerTitle()).setNegativeButton(android.R.string.cancel,null);
        if(snapshot.running){
            builder.setMessage(t("取消当前倒计时？窗口将继续显示。","取消目前倒數計時？視窗將繼續顯示。","Cancel the timer and keep the window open?","タイマーを解除して表示を続けますか？"))
                .setPositiveButton(t("取消定时","取消定時","Cancel timer","解除"),(d,i)->changeTimer(snapshot,0,0)).show();
            return;
        }
        LinearLayout row=box(true);row.setGravity(Gravity.CENTER);row.setPadding(dp(12),0,dp(12),0);
        NumberPicker hours=new NumberPicker(this),minutes=new NumberPicker(this);
        hours.setMaxValue(99);hours.setValue(snapshot.hours);
        minutes.setMaxValue(59);minutes.setValue(snapshot.minutes);
        String h=t("小时","小時","h","時間"),m=t("分钟","分鐘","min","分");
        hours.setContentDescription(h);minutes.setContentDescription(m);
        row.addView(hours);row.addView(text(h,ink,14,false));row.addView(minutes);row.addView(text(m,ink,14,false));
        AlertDialog picker=builder.setView(row).setPositiveButton(t("开始计时","開始計時","Start","開始"),null).show();
        picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            hours.clearFocus();minutes.clearFocus();
            if(hours.getValue()+minutes.getValue()==0){
                Toast.makeText(this,t("请设置至少 1 分钟","請設定至少 1 分鐘","Choose at least one minute.","1分以上に設定してください。"),Toast.LENGTH_SHORT).show();return;
            }
            picker.dismiss();changeTimer(snapshot,hours.getValue(),minutes.getValue());
        });
    }
    private void changeTimer(OverlayState.TimerControl.Snapshot snapshot,int hours,int minutes){
        if(!StudyOverlay.clockControl.apply(snapshot,SystemClock.elapsedRealtime(),hours,minutes))
            Toast.makeText(this,t("窗口或倒计时已变化，请重新打开设置。","視窗或倒數計時已變更，請重新開啟設定。","Window or timer changed. Reopen settings.","状態が変わりました。設定を開き直してください。"),Toast.LENGTH_LONG).show();
    }
    private void refreshOverlay(){
        if(overlayStatus==null)return;
        String permission=android.provider.Settings.canDrawOverlays(this)?t("已授权","已授權","Allowed","許可済み"):t("未授权","未授權","Not allowed","未許可");
        String status=StudyOverlay.isShowing()?t("运行中","執行中","Running","実行中"):t("未运行","未執行","Stopped","停止中");
        if(StudyOverlay.isHidden())status=OverlayText.HIDDEN.get(lang);
        OverlayState.TimerControl.Snapshot timer=StudyOverlay.clockControl.snapshot();
        if(timer!=null && timer.running)status+="\n"+timerTitle()+"  ·  "+timer.remaining(SystemClock.elapsedRealtime());
        overlayStatus.setText(t("悬浮窗权限","浮動視窗權限","Overlay permission","重ねて表示する権限")+"  ·  "+permission+"\n"+
            t("复盘窗口","複盤視窗","Review overlay","検討ウィンドウ")+"  ·  "+status);
    }
    private int generation;
    private static final int FULL=-1, WRAP=-2;

    private String t(String cn,String tw,String en,String ja){
        switch(lang){case 1:return cn;case 2:return tw;case 4:return ja;default:return en;}
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private String follow(){return t("跟随系统","跟隨系統","System default","システム設定");}
    private String[] themes(){return new String[]{follow(),t("浅色","淺色","Light","ライト"),t("深色","深色","Dark","ダーク")};}
    private void palette(){
        ManagerAppearance shared=new ManagerAppearance(this);
        lang=shared.lang;mode=shared.mode;dark=shared.dark;
        bg=shared.bg;card=shared.card;ink=shared.ink;muted=shared.muted;
        accent=shared.accent;tint=shared.tint;
        shared.applyWindow(this);
        Window window=getWindow();
        if(Build.VERSION.SDK_INT>=30)window.setDecorFitsSystemWindows(false);
    }
    private GradientDrawable surface(int color,int radius){
        GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;
    }
    private LinearLayout box(boolean row){
        LinearLayout v=new LinearLayout(this);v.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        if(row)v.setGravity(Gravity.CENTER_VERTICAL);return v;
    }
    private void add(LinearLayout parent,View view,int gap){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(FULL,WRAP);p.topMargin=dp(gap);parent.addView(view,p);
    }
    private TextView text(String value,int color,int size,boolean bold){
        TextView v=new TextView(this);v.setText(value);v.setTextColor(color);v.setTextSize(size);
        v.setLineSpacing(dp(2),1);v.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        if(bold)v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        return v;
    }
    private void section(LinearLayout parent,String title){
        TextView v=text(title,muted,14,true);v.setPadding(dp(5),0,0,0);add(parent,v,22);
    }
    private void item(LinearLayout parent,String badge,String title,String detail,Runnable task){
        LinearLayout row=box(true);row.setPadding(dp(15),dp(13),dp(15),dp(13));
        row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3048BFA2),surface(card,18),null));
        row.setMinimumHeight(dp(54));row.setFocusable(true);row.setOnClickListener(v->task.run());
        if(badge!=null){
            TextView mark=text(badge,accent,14,true);mark.setBackground(surface(tint,12));
            mark.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);mark.setGravity(Gravity.CENTER);
            mark.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);row.addView(mark,dp(40),dp(40));
        }
        LinearLayout content=box(false);content.setPadding(badge==null?0:dp(14),0,dp(10),0);
        add(content,text(title,ink,16,true),0);
        if(detail!=null)add(content,text(detail,muted,13,false),3);
        row.addView(content,new LinearLayout.LayoutParams(0,WRAP,1));
        TextView arrow=text("›",accent,23,false);arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);row.addView(arrow);
        add(parent,row,9);
    }
    private AlertDialog.Builder dialog(){
        return new AlertDialog.Builder(this,dark?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert);
    }
    private void choose(String label,String key,String[] options){
        dialog().setTitle(label).setSingleChoiceItems(options,settings.getInt(key,0),(d,i)->{
            d.dismiss();settings.edit().putInt(key,i).apply();state.snapshot(scroll.getScrollY());render();
        }).show();
    }
    private void appearance(LinearLayout parent){
        String language=t("界面语言","介面語言","Interface language","表示言語");
        String theme=t("界面主题","介面主題","Interface theme","表示テーマ");
        String[] choices=LANG.clone();choices[0]=follow();
        item(parent,null,language,choices[settings.getInt("language",0)],()->choose(language+" / Language","language",choices));
        item(parent,null,theme,themes()[mode],()->choose(theme,"mode",themes()));
    }
    private void header(LinearLayout parent,boolean setup){
        LinearLayout hero=box(false);hero.setPadding(dp(20),dp(20),dp(20),dp(22));
        GradientDrawable gradient=new GradientDrawable(GradientDrawable.Orientation.TL_BR,new int[]{0xFF103D38,0xFF166C57});
        gradient.setCornerRadius(dp(24));hero.setBackground(gradient);
        LinearLayout brand=box(true);ImageView icon=new ImageView(this);icon.setImageResource(R.drawable.tile);brand.addView(icon,dp(42),dp(42));
        TextView name=text("RIICHI  STYLE",0xFFC6EBDB,14,true);name.setLetterSpacing(.12f);name.setPadding(dp(12),0,0,0);brand.addView(name);hero.addView(brand);
        String heading=setup?t("欢迎使用","歡迎使用","Welcome","ようこそ"):t("我的工作台","我的工作臺","My workspace","マイページ");
        setTitle(heading);add(hero,text(heading,Color.WHITE,26,true),20);
        add(hero,text(setup?t("选择界面语言和主题。分析报告和部分页面仍使用简体中文。","選擇介面語言和主題。分析報告和部分頁面仍使用簡體中文。","Choose a language and theme. Reports and some screens are still in Simplified Chinese.","表示言語とテーマを選びます。解析結果と一部の画面は簡体字中国語で表示されます。"):
            t("个人装扮与离线复盘","個人裝扮與離線複盤","Personal styles and offline review","着せ替えとオフライン牌譜検討"),0xFFDAF6EB,15,false),6);
        add(parent,hero,0);
    }
    private void navigate(LinearLayout parent,String num,String title,String sub,String page){
        Intent intent=new Intent().setClassName(this,getPackageName()+"."+page);
        if(page.equals("StudyActivity"))intent.putExtra("players",state.players);
        if(intent.resolveActivityInfo(getPackageManager(),0)==null)return;
        item(parent,num,title,sub,()->{
            try{startActivity(intent);}catch(ActivityNotFoundException|SecurityException e){error();}
        });
    }
    private void error(){Toast.makeText(this,t("无法打开","無法開啟","Unable to open","開けませんでした"),Toast.LENGTH_SHORT).show();}
    private void routes(LinearLayout p){
        navigate(p,"01",t("装扮工作室","裝扮工作室","Wardrobe","着せ替え"),t("角色、造型和搭配方案","角色、造型與搭配方案","Characters, outfits and presets","キャラクター・衣装・コーデ"),"StyleActivity");
        navigate(p,"02",t("图片 MOD","圖片 MOD","Portraits","画像 MOD"),t("导入本地立绘与头像","匯入本機立繪與頭像","Import local portraits and avatars","立ち絵とアイコンを読み込む"),"PortraitActivity");
        navigate(p,"03",t("离线复盘","離線複盤","Offline review","オフライン検討"),t("Akagi 分析、MJAI 牌谱与模型导入","Akagi 分析、MJAI 牌譜與模型匯入","Akagi analysis, MJAI logs and model import","Akagi 解析・MJAI 牌譜とモデルの読み込み"),"StudyActivity");
        navigate(p,"04",t("备份与恢复","備份與還原","Backup and restore","バックアップと復元"),null,"MainActivity");
    }
    private void installed(String title,String pkg){
        String value;
        try{
            PackageInfo info=getPackageManager().getPackageInfo(pkg,0);
            long code=Build.VERSION.SDK_INT>=28?info.getLongVersionCode():info.versionCode;
            boolean enabled=info.applicationInfo!=null && info.applicationInfo.enabled;
            value=(enabled?t("已安装","已安裝","Installed","インストール済み"):t("已停用","已停用","Disabled","無効"))
                +"  ·  "+(info.versionName==null?"":info.versionName)+" ("+code+")";
        }catch(PackageManager.NameNotFoundException|SecurityException e){value=t("未检测到","未偵測到","Not detected","未検出");}
        add(packages,text(title,ink,15,true),9);add(packages,text(value,muted,13,false),2);
    }
    private static final String CLIENT="com.riichicity.happywoods";
    private void launchClient(){
        try{
            Intent launch=getPackageManager().getLaunchIntentForPackage(CLIENT);
            if(launch!=null && launch.getComponent()!=null && CLIENT.equals(launch.getComponent().getPackageName())){
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                startActivity(launch);
                return;
            }
        }catch(ActivityNotFoundException|SecurityException ignored){}
        Toast.makeText(this,t("无法打开一番街，请检查客户端是否已安装并启用。","無法開啟一番街，請確認用戶端已安裝並啟用。",
            "Cannot open Riichi City. Check that it is installed and enabled.","麻雀一番街を開けません。インストール済みで有効か確認してください。"),Toast.LENGTH_LONG).show();
    }
    private void refresh(){
        if(packages==null)return;
        packages.removeAllViews();
        installed(t("管理器","管理器","Manager","マネージャー"),getPackageName());
        installed(t("一番街客户端","一番街用戶端","Riichi City client","麻雀一番街"),CLIENT);
        installed(t("独立模块","獨立模組","Companion module","追加モジュール"),"dev.riichistyle.inject");
    }
    private void licenses(){
        dialog().setTitle(t("开源许可与声明","開源授權與聲明","Licenses and notices","ライセンスと表記"))
            .setItems(TITLES,(d,i)->readDocument(i)).show();
    }
    private void readDocument(int index){
        new Thread(()->{
            List<String> parts=new ArrayList<>();
            try(BufferedReader reader=new BufferedReader(new InputStreamReader(getAssets().open(DOCUMENTS[index]),StandardCharsets.UTF_8))){
                StringBuilder block=new StringBuilder();String line;
                while((line=reader.readLine())!=null){
                    block.append(line).append('\n');
                    if(block.length()>=3000){parts.add(block.toString());block.setLength(0);}
                }
                if(block.length()>0)parts.add(block.toString());
            }catch(IOException e){runOnUiThread(this::error);return;}
            runOnUiThread(()->{
                if(isFinishing() || isDestroyed())return;
                ListView list=new ListView(this);list.setDivider(null);list.setBackgroundColor(card);
                list.setAdapter(new ArrayAdapter<String>(this,android.R.layout.simple_list_item_1,parts){
                    @Override public View getView(int pos,View old,ViewGroup parent){
                        TextView v=old==null?text("",ink,13,false):(TextView)old;
                        v.setPadding(dp(18),0,dp(18),0);v.setText(getItem(pos));return v;
                    }
                });
                dialog().setTitle(TITLES[index]).setView(list).setPositiveButton(t("关闭","關閉","Close","閉じる"),null).show();
            });
        }).start();
    }
    private String[] tabNames(){
        return new String[]{t("概览","概覽","Home","概要"),t("助手","助手","Assistant","アシスト"),
            t("日志","記錄","Logs","ログ"),t("设置","設定","Settings","設定")};
    }
    private TextView chip(String name,boolean selected,Runnable onClick){
        TextView v=text(name,selected?accent:muted,14,selected);
        v.setTextAlignment(View.TEXT_ALIGNMENT_CENTER);v.setGravity(Gravity.CENTER);
        v.setPadding(dp(4),dp(10),dp(4),dp(10));v.setMinimumHeight(dp(48));
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x3048BFA2),surface(selected?tint:card,14),null));
        v.setSelected(selected);v.setFocusable(true);v.setOnClickListener(view->onClick.run());return v;
    }
    private void switchTab(int destination){
        state.switchTo(destination,scroll.getScrollY());
        render();
    }
    private View navigation(boolean rail){
        LinearLayout nav=box(!rail);nav.setPadding(dp(6),dp(8),dp(6),dp(8));nav.setBackgroundColor(card);
        String[] names=tabNames();
        for(int i=0;i<names.length;i++){
            final int destination=i;
            TextView entry=chip(names[i],state.tab==i,()->switchTab(destination));
            if(!rail)entry.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            nav.addView(entry,rail?new LinearLayout.LayoutParams(FULL,WRAP):new LinearLayout.LayoutParams(0,dp(56),1));
        }
        if(!rail)return nav;
        ScrollView side=new ScrollView(this);side.setBackgroundColor(card);side.addView(nav);return side;
    }
    private void tabHeader(LinearLayout parent){
        LinearLayout row=box(true);String title=tabNames()[state.tab];setTitle(title);
        row.addView(text(title,ink,25,true),new LinearLayout.LayoutParams(0,WRAP,1));
        String[] choices=LANG.clone();choices[0]=follow();
        TextView language=chip(LANG[lang],false,()->choose("Language / 语言","language",choices));
        language.setPadding(dp(12),dp(8),dp(12),dp(8));row.addView(language);add(parent,row,0);
    }
    private void selectFilter(LinearLayout parent,String a,String b,boolean second){
        LinearLayout row=box(true);
        for(int i=0;i<2;i++){
            final boolean choice=i==1;
            TextView v=chip(choice?b:a,choice==second,()->{
                if(choice==second)return;
                if(state.tab==HubState.ASSISTANT)state.players=choice?3:4;else state.errors=choice;
                state.snapshot(scroll.getScrollY());render();
            });
            LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(0,WRAP,1);if(choice)p.leftMargin=dp(8);row.addView(v,p);
        }
        add(parent,row,12);
    }
    private void previewBox(LinearLayout parent){
        preview=text(t("读取中…","讀取中…","Loading…","読み込み中…"),ink,14,false);
        preview.setPadding(dp(16),dp(14),dp(16),dp(14));preview.setBackground(surface(card,18));
        preview.setMinLines(state.tab==HubState.LOGS?5:3);preview.setTextIsSelectable(true);add(parent,preview,12);
    }
    private void loadPreview(){loadPreview(true);}
    private void loadPreview(boolean restoreScroll){
        if(preview==null)return;
        final int request=++generation,players=state.players,tab=state.tab;
        final boolean errors=state.errors;
        final String empty=t("暂无匹配记录","暫無相符記錄","No matching entries","該当する記録はありません");
        final String unavailable=t("读取失败","讀取失敗","Unavailable","読み込めませんでした");
        final ManagerAppearance ui=new ManagerAppearance(this);
        reader.execute(()->{
            String value;
            try{
                if(tab==HubState.LOGS){
                    String rows=getSharedPreferences("manager_diagnostics",MODE_PRIVATE).getString("rows","");
                    String filtered=AuditLog.filter(rows,"",errors,"");
                    String[] lines=filtered.split("\n",13);
                    value=filtered.isEmpty()?empty:String.join("\n",Arrays.copyOf(lines,Math.min(12,lines.length)));
                }else{
                    value=ui.modelStatus(this,players);
                }
            }catch(RuntimeException e){value=unavailable;}
            final String content=value;
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing()||request!=generation||preview==null)return;
                preview.setText(content);
                if(restoreScroll)restorePosition();
            });
        });
    }
    private void restorePosition(){
        ScrollView current=scroll;int y=state.y();
        current.post(()->{if(scroll==current)current.scrollTo(0,y);});
    }
    private boolean modelBusy;
    private String checkLabel(ModelCheck.Status status){
        switch(status){
            case PASS:return t("通过","通過","Passed","成功");
            case ABSENT:return t("未导入","未匯入","Not imported","未読込");
            case TIMEOUT:return t("推理超时","推理逾時","Timed out","タイムアウト");
            case MEMORY:return t("内存不足","記憶體不足","Out of memory","メモリ不足");
            case RUNTIME:return t("设备或推理库不支持","裝置或推理庫不支援","Runtime unavailable","実行環境が未対応です");
            case OUTPUT:return t("输出无效","輸出無效","Invalid output","出力が無効です");
            default:return t("加载或推理失败","載入或推理失敗","Load or inference failed","読込または推論に失敗しました");
        }
    }
    private String playerTitle(int n){return n==3?t("三麻","三麻","3 players","三人麻雀"):t("四麻","四麻","4 players","四人麻雀");}
    private void showChecks(int n,ModelCheck.Result[] results){
        String[] names={t("内置 Akagi","內建 Akagi","Built-in Akagi","内蔵 Akagi"),
                t("自定义 Akagi","自訂 Akagi","Custom Akagi","カスタム Akagi"),"Mortal"};
        StringBuilder message=new StringBuilder(t("固定样例 · 非当前牌局","固定範例 · 非目前牌局","Sample only · not a live game","サンプル局面での検証です"));
        for(int i=0;i<results.length;i++){
            ModelCheck.Result r=results[i];
            message.append("\n\n").append(names[i]).append("\n").append(checkLabel(r.status));
            if(r.status!=ModelCheck.Status.ABSENT)message.append("  ·  ").append(r.millis).append(" ms");
        }
        dialog().setTitle(playerTitle(n)+" · "+t("模型自检","模型自檢","Model check","モデル自己診断"))
            .setMessage(message).setPositiveButton(android.R.string.ok,null).show();
    }
    private void chooseModels(int n,boolean[] present,boolean[] active){
        if(!present[0]&&!present[1]){
            Toast.makeText(this,t("正在使用内置 Akagi。可在助手页导入模型。","正在使用內建 Akagi。可在助手頁匯入模型。","Using built-in Akagi. Import a model on the Assistant tab.","内蔵 Akagi を使用中です。アシスタント画面でモデルを読み込めます。"),Toast.LENGTH_LONG).show();return;
        }
        String[] labels={t("使用自定义 Akagi","使用自訂 Akagi","Use custom Akagi","カスタム Akagi を使用"),
                t("显示 Mortal 对照","顯示 Mortal 對照","Show Mortal comparison","Mortal の比較を表示")};
        int[] slots=present[0]&&present[1]?new int[]{0,1}:new int[]{present[0]?0:1};
        String[] items=new String[slots.length];boolean[] values=new boolean[slots.length];
        for(int i=0;i<slots.length;i++){items[i]=labels[slots[i]];values[i]=active[slots[i]];}
        dialog().setTitle(playerTitle(n)+" · "+t("选择模型","選擇模型","Select models","モデル選択"))
            .setMultiChoiceItems(items,values,(d,i,checked)->values[i]=checked)
            .setNegativeButton(android.R.string.cancel,null)
            .setPositiveButton(android.R.string.ok,(d,w)->{
                StudyActivity.WORK.execute(()->{
                    for(int i=0;i<slots.length;i++)PolicyStore.select(this,n,slots[i]==1,values[i]);
                    runOnUiThread(()->{if(isResumedPage && state.tab==HubState.ASSISTANT && state.players==n)loadPreview(false);});
                });
            }).show();
    }
    private void modelAction(boolean test){
        if(modelBusy || imports.pending!=null)return;
        modelBusy=true;
        final int n=state.players;
        final TextView target=preview;
        if(test)Toast.makeText(this,t("正在自检…","正在自檢…","Checking models…","診断中…"),Toast.LENGTH_SHORT).show();
        StudyActivity.WORK.execute(()->{
            Runnable result;
            try{
                File a=PolicyStore.slot(this,n),m=MortalReview.slot(getNoBackupFilesDir(),n);
                if(test){
                    ModelCheck.Result[] checks=ModelCheck.run(n,()->getAssets().open("akagi/akagi"+n+"p.safetensors"),a,m);
                    boolean failed=false;
                    for(ModelCheck.Result check:checks)failed|=check.failed();
                    AuditActivity.record(this,"STUDY",failed?"MODEL_CHECK_FAILED":"MODEL_CHECK_OK",failed);
                    result=()->showChecks(n,checks);
                }else{
                    boolean[] present={a.isFile(),m.isFile()};
                    boolean[] active={PolicyStore.enabled(this,n,false),PolicyStore.enabled(this,n,true)};
                    result=()->chooseModels(n,present,active);
                }
            }catch(Exception|LinkageError|OutOfMemoryError failure){
                result=()->Toast.makeText(this,t("无法检查模型","無法檢查模型","Cannot check models","モデルを確認できません"),Toast.LENGTH_LONG).show();
            }
            final Runnable apply=result;
            runOnUiThread(()->{
                modelBusy=false;
                if(isResumedPage && !isFinishing() && !isDestroyed() && preview==target && state.players==n)apply.run();
            });
        });
    }
    // Accessed on the main thread. The worker only holds the application context.
    private static final HubState.Imports imports=new HubState.Imports();
    private final Runnable importObserver=this::refreshImport;
    private TextView importStatus;
    private String slotName(HubState.ModelSlot slot){
        return playerTitle(slot.players)+(slot.mortal?" · Mortal":" · Akagi");
    }
    private void refreshImport(){
        HubState.Imports.Job done=imports.take();
        if(done!=null){
            String message=done.success?t("已导入并启用","已匯入並啟用","Imported and enabled","読み込み、有効にしました"):
                t("导入失败，请检查人数、文件和导入日志","匯入失敗，請檢查人數、檔案和匯入紀錄","Import failed. Check player count, file and import log.","読み込み失敗。人数、ファイルとログを確認してください。");
            Toast.makeText(this,slotName(done.slot)+" · "+message,Toast.LENGTH_LONG).show();
            if(isResumedPage)loadPreview(false);
        }
        renderImportStatus();
    }
    private void renderImportStatus(){
        if(state.tab!=HubState.ASSISTANT || importStatus==null)return;
        HubState.Imports.Job job=imports.pending;
        importStatus.setText(job==null?t("可在复盘页移除副本。","可在複盤頁移除副本。","Remove copies in Review.","検討画面でコピーを削除できます。"):
            slotName(job.slot)+" · "+t("正在导入并试算…","正在匯入並試算…","Importing and testing…","読み込み・試算中…"));
    }
    private void pickModel(boolean mortal){
        if(modelBusy || imports.pending!=null)return;
        HubState.ModelSlot slot=HubState.ModelSlot.forPlayers(state.players,mortal);
        String formats=mortal?"ONNX / PTH / PT ≤ 300 MiB":"ONNX ≤ 300 MiB · safetensors ≤ 32 MiB";
        dialog().setTitle(slotName(slot)).setMessage(formats+"\n\n"+t(
            "仅选择可信文件。固定样例试算通过后，将替换并启用此人数的模型。",
            "僅選擇可信檔案。固定範例試算通過後，將替換並啟用此人數的模型。",
            "Choose a trusted file. A successful sample run replaces and enables this model for the selected player count.",
            "信頼できるファイルを選んでください。試算に成功すると、この人数のモデルを置き換えて有効にします。"))
            .setNegativeButton(android.R.string.cancel,null).setPositiveButton(android.R.string.ok,(d,w)->{
                try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                        .addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),slot.request);}
                catch(ActivityNotFoundException|SecurityException e){error();}
            }).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        HubState.ModelSlot slot=HubState.ModelSlot.fromRequest(request);
        if(slot==null || result!=RESULT_OK)return;
        android.net.Uri uri=data==null?null:data.getData();
        ClipData clip=data==null?null:data.getClipData();
        if(uri==null || !"content".equals(uri.getScheme()) || uri.getAuthority()==null ||
                (clip!=null && (clip.getItemCount()!=1 || !uri.equals(clip.getItemAt(0).getUri())))){
            error();return;
        }
        HubState.Imports.Job job=imports.begin(slot);
        if(job==null){error();return;}
        Context app=getApplicationContext();
        StudyActivity.WORK.execute(()->installModel(app,uri,job));
    }
    private static void installModel(Context app,android.net.Uri uri,HubState.Imports.Job job){
        HubState.ModelSlot slot=job.slot;
        boolean ok=false;
        try{
            ImportTrace.track(slot.mortal?ImportTrace.Engine.MORTAL:ImportTrace.Engine.AKAGI,slot.players,
                (event,failed)->AuditActivity.record(app,"STUDY",event,failed),trace->{
                    if(slot.mortal){
                        Replay sample=ModelCheck.sample(slot.players);
                        MortalReview.install(app.getNoBackupFilesDir(),app.getContentResolver().openInputStream(uri),sample,trace);
                        PolicyStore.select(app,slot.players,true,true);
                    }else PolicyStore.install(app,slot.players,uri,trace);
                });
            ok=true;
        }catch(Exception|LinkageError|OutOfMemoryError ignored){ /* ImportTrace records the failing stage. */ }
        final boolean success=ok;
        new Handler(Looper.getMainLooper()).post(()->imports.finish(job,success));
    }
    private void assistant(LinearLayout primary,LinearLayout secondary){
        item(primary,"▶",t("进入离线复盘","進入離線複盤","Open review","牌譜検討を開く"),
            t("手动输入或导入本地牌谱","手動輸入或匯入本機牌譜","Enter a hand or import a local replay","手入力または牌譜の読み込み"),
            ()->startActivity(new Intent(this,StudyActivity.class).putExtra("players",state.players)));
        section(primary,t("策略模型","策略模型","Policy models","推論モデル"));
        selectFilter(primary,t("四麻","四麻","4 players","四人麻雀"),t("三麻","三麻","3 players","三人麻雀"),state.players==3);
        previewBox(primary);
        item(primary,null,t("选择模型","選擇模型","Select models","モデル選択"),
                t("切换时保留已导入的副本","切換時保留已匯入的副本","Switch without removing files","ファイルを残したまま切り替え"),()->modelAction(false));
        item(primary,null,t("本地模型自检","本機模型自檢","Local model check","モデル自己診断"),
                t("使用固定样例，包含已暂停的模型","使用固定範例，包含已暫停的模型","Uses a sample, including paused models","サンプルで一時停止中のモデルも確認"),()->modelAction(true));
        item(primary,null,t("导入 Akagi","匯入 Akagi","Import Akagi","Akagi を読み込む"),
                playerTitle(state.players)+" · ONNX / safetensors",()->pickModel(false));
        item(primary,null,t("导入 Mortal","匯入 Mortal","Import Mortal","Mortal を読み込む"),
                playerTitle(state.players)+" · ONNX / PTH / PT",()->pickModel(true));
        importStatus=text("",muted,14,false);
        importStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        add(primary,importStatus,12);renderImportStatus();
        section(secondary,t("复盘窗口","複盤視窗","Review overlay","検討ウィンドウ"));
        overlayStatus=text("",ink,15,false);add(secondary,overlayStatus,10);refreshOverlay();
        SharedPreferences windowPrefs=StudyOverlay.preferences(this);
        showHints=new Switch(this);
        showHints.setText(t("推荐与番点","推薦與番點","Hints and scoring","候補と翻"));
        showHints.setTextColor(ink);showHints.setMinHeight(dp(48));
        showHints.setChecked(windowPrefs.getBoolean(StudyOverlay.HINTS,true));
        showHints.setOnCheckedChangeListener((button,on)->{
            if(on!=windowPrefs.getBoolean(StudyOverlay.HINTS,true))windowPrefs.edit().putBoolean(StudyOverlay.HINTS,on).apply();
        });
        add(secondary,showHints,10);
        add(secondary,text(t("关闭后悬浮窗只显示实战记录，复盘页保留完整分析。","關閉後浮動視窗只顯示實戰記錄，複盤頁保留完整分析。","When off, the overlay shows only the record. Review keeps the full analysis.","オフにすると検討ウィンドウには実戦の記録だけを表示します。検討画面には解析結果が残ります。"),muted,14,false),4);
        hideGrip=new Switch(this);hideGrip.setText(OverlayText.HIDE_HANDLE.get(lang));
        hideGrip.setTextColor(ink);hideGrip.setMinHeight(dp(48));hideGrip.setSaveEnabled(false);
        StudyOverlay.bindHandle(hideGrip,windowPrefs);
        add(secondary,hideGrip,10);
        add(secondary,text(OverlayText.HANDLE_HELP.get(lang),muted,14,false),4);
        item(secondary,null,timerTitle(),t("设置或取消倒计时，到期只关闭复盘窗口。","設定或取消倒數計時，到期只關閉複盤視窗。",
                "Set or cancel a timer. Only the review window closes.","タイマーを設定・解除します。終了時は検討ウィンドウだけを閉じます。"),this::timerDialog);
        item(secondary,null,t("停止复盘悬浮窗","停止複盤浮動視窗","Stop review overlay","検討ウィンドウを停止"),null,()->StudyOverlay.stop(this));
    }
    private void logs(LinearLayout primary){
        selectFilter(primary,t("全部","全部","All","すべて"),t("仅错误","僅錯誤","Errors only","エラーのみ"),state.errors);
        item(primary,null,t("搜索、导出与清理","搜尋、匯出與清除","Search, export and clear","検索・書き出し・削除"),null,
            ()->startActivity(new Intent(this,AuditActivity.class).putExtra("errors",state.errors)));
        section(primary,t("最近 12 条 · UTC","最近 12 筆 · UTC","Latest 12 entries · UTC","直近 12 件 · UTC"));previewBox(primary);
    }
    private void render(){
        palette();packages=null;preview=null;overlayStatus=null;showHints=null;importStatus=null;generation++;
        hideGrip=null;
        boolean setup=!settings.getBoolean("ready",false);
        int span=getResources().getConfiguration().screenWidthDp;
        boolean rail=!setup && HubState.rail(span);
        boolean wide=rail && span>=880 && state.tab!=HubState.LOGS;
        LinearLayout shell=box(rail);shell.setGravity(Gravity.TOP);shell.setBackgroundColor(bg);
        if(rail)shell.addView(navigation(true),dp(124),FULL);
        scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(bg);
        if(Build.VERSION.SDK_INT>=30)shell.setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
            v.setPadding(bars.left,bars.top,bars.right,bars.bottom);return insets;
        });
        shell.addView(scroll,rail?new LinearLayout.LayoutParams(0,FULL,1):new LinearLayout.LayoutParams(FULL,0,1));
        if(!setup&&!rail)shell.addView(navigation(false),FULL,WRAP);
        LinearLayout root=box(wide);root.setGravity(Gravity.TOP);
        int margin=Math.max(dp(16),dp(Math.max(0,span-(rail?124:0)-(wide?1080:600)))/2);
        root.setPadding(margin,dp(18),margin,dp(36));scroll.addView(root,new ScrollView.LayoutParams(FULL,WRAP));
        LinearLayout primary=box(false),secondary=wide?box(false):primary;
        if(wide){
            root.addView(primary,new LinearLayout.LayoutParams(0,WRAP,55));secondary.setPadding(dp(24),0,0,0);
            root.addView(secondary,new LinearLayout.LayoutParams(0,WRAP,45));
        }else root.addView(primary,FULL,WRAP);
        if(setup)header(primary,true);else tabHeader(primary);
        if(setup){
            appearance(primary);
            add(primary,text(t("复盘使用手动输入或导入的牌谱，在本机离线分析。悬浮窗权限可在使用时选择。","複盤使用手動輸入或匯入的牌譜，在本機離線分析。浮動視窗權限可在使用時選擇。","Reviews run offline with your input or imported logs. Overlay permission is optional and requested when used.","手入力や読み込んだ牌譜を端末内で解析します。重ねて表示する権限は必要なときに選べます。"),muted,14,false),20);
            item(primary,"✓",t("进入首页","進入首頁","Continue to Home","ホームへ"),null,()->{
                settings.edit().putBoolean("ready",true).apply();state.switchTo(HubState.HOME,0);render();
            });
        }else if(state.tab==HubState.HOME){
            header(primary,false);
            routes(primary);
            section(secondary,t("复盘就绪检查","複盤就緒檢查","Review readiness","検討の準備状況"));
            overlayStatus=text("",ink,14,false);add(secondary,overlayStatus,9);refreshOverlay();
            add(secondary,text(t("实时牌局未接入。可直接输入手牌或导入已解码的牌谱，无需安装游戏或授予悬浮窗权限。",
                "即時牌局未接入。可直接輸入手牌或匯入已解碼的牌譜，無需安裝遊戲或授予浮動視窗權限。",
                "Live game data is unavailable. You can enter a hand or import decoded logs without the game or overlay permission.",
                "対局データの自動取得には未対応です。ゲームのインストールや重ねて表示する権限がなくても、手入力と牌譜の読み込みができます。"),muted,14,false),8);
            item(secondary,null,t("查看模型与窗口设置","查看模型與視窗設定","Models and overlay settings","モデルとウィンドウの設定"),
                t("可单独自检三麻和四麻模型","可分別自檢三麻和四麻模型","Test 3-player and 4-player models separately","三麻・四麻のモデルを個別に診断"),()->switchTab(HubState.ASSISTANT));
            section(secondary,t("设备与版本","裝置與版本","Device and versions","端末とバージョン"));
            LinearLayout device=box(false);device.setBackground(surface(card,18));device.setPadding(dp(18),dp(6),dp(18),dp(16));
            add(device,text("Android "+Build.VERSION.RELEASE+"   ·   API "+Build.VERSION.SDK_INT,accent,14,true),8);
            packages=box(false);device.addView(packages);add(secondary,device,9);refresh();
            item(secondary,null,t("打开一番街","開啟一番街","Open Riichi City","麻雀一番街を開く"),
                t("通过系统打开客户端，不自动读取牌局。","透過系統開啟用戶端，不自動讀取牌局。",
                  "Launch the client without reading game data.","対局データを読み取らずにアプリを起動します。"),this::launchClient);
        }else if(state.tab==HubState.ASSISTANT){
            assistant(primary,secondary);
        }else if(state.tab==HubState.LOGS){
            logs(primary);
        }else{
            section(primary,t("外观","外觀","Appearance","外観"));
            appearance(primary);
            section(primary,t("更新与下载","更新與下載","Updates and downloads","更新とダウンロード"));
            navigate(primary,null,t("管理器更新","管理器更新","Manager updates","マネージャーの更新"),null,"ReleaseActivity");
            section(secondary,t("高级工具","進階工具","Advanced tools","高度なツール"));
            navigate(secondary,null,t("备份与恢复","備份與還原","Backup and restore","バックアップと復元"),null,"MainActivity");
            section(secondary,t("关于","關於","About","このアプリについて"));
            item(secondary,null,t("开源许可与声明","開源授權與聲明","Licenses and notices","ライセンスと表記"),"Akagi  ·  Mortal  ·  ONNX Runtime  ·  LuaJ",this::licenses);
        }
        setContentView(shell);shell.requestApplyInsets();
        restorePosition();
        if(isResumedPage)loadPreview();
    }
    private boolean isResumedPage;
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);settings=getSharedPreferences("hub",MODE_PRIVATE);
        if(saved!=null)state.restore(saved.getIntArray("navigation"));
        render();
        if(saved==null){
            AuditActivity.record(this,"MANAGER","OPEN",false);
            ReleaseActivity.checkOnLaunch(this);
        }
    }
    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);out.putIntArray("navigation",state.snapshot(scroll.getScrollY()));
    }
    @Override protected void onResume(){
        super.onResume();
        // Consume any result from the picker before the single preview load below.
        imports.attach(importObserver);
        isResumedPage=true;
        StudyOverlay.observe(overlayObserver);
        SharedPreferences windowPrefs=StudyOverlay.preferences(this);
        windowPrefs.registerOnSharedPreferenceChangeListener(hintsChanged);
        hintsChanged.onSharedPreferenceChanged(windowPrefs,null);
        refreshOverlay();refresh();loadPreview();
    }
    @Override protected void onPause(){
        imports.detach(importObserver);
        StudyOverlay.preferences(this).unregisterOnSharedPreferenceChangeListener(hintsChanged);
        StudyOverlay.removeObserver(overlayObserver);
        isResumedPage=false;generation++;state.snapshot(scroll.getScrollY());super.onPause();
    }
    @Override protected void onDestroy(){generation++;reader.shutdownNow();super.onDestroy();}
    @Override public void onBackPressed(){
        if(state.tab==HubState.HOME)super.onBackPressed();else switchTab(HubState.HOME);
    }
}

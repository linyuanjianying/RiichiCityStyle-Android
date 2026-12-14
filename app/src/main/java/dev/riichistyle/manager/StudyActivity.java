package dev.riichistyle.manager;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import android.text.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

/** Explicit local imports only. No background observation of the client. */
public final class StudyActivity extends Activity {
    // Native replay and its state tables need more stack than some ART pools provide.
    static final ExecutorService WORK=Executors.newSingleThreadExecutor(
        task->new Thread(null,task,"OfflineReview",8L*1024*1024));
    private ManagerAppearance ui;
    private final List<View> controls=new ArrayList<>();
    private final Akagi[] engines=new Akagi[5];
    private List<Replay> log=Collections.emptyList();
    private int index,players=4;
    private EditText tiles,seen,markers;
    private TextView status,output,position,model,mode;
    private LinearLayout nav, documentTools;
    private TextView documentStatus;
    private static final class Source {
        final Uri uri;
        final ReplayDocument document;
        final OpponentNames names;
        Source(Uri uri,ReplayDocument document){this(uri,document,new OpponentNames());}
        Source(Uri uri,ReplayDocument document,OpponentNames names){
            this.uri=uri;this.document=document;this.names=names;
        }
    }
    private Source source;
    private String result="", recordOnly="";
    private boolean busy;
    private SharedPreferences prefs;
    private String modeLabel(int n){
        return n==4?ui.t("四麻","四麻","4 players","四人麻雀"):ui.t("三麻","三麻","3 players","三人麻雀");
    }
    private String manualHint(){
        return ui.t("手动输入 · 最后一张视为摸牌","手動輸入 · 最後一張視為摸牌",
                "Manual entry · The last tile is the draw","手入力 · 最後の牌をツモ牌として扱います");
    }
    private String ready(){return ui.t("待分析","待分析","Ready to analyze","解析待ち");}
    private String complete(){return ui.t("分析完成","分析完成","Analysis complete","解析完了");}
    private String cancel(){return ui.t("取消","取消","Cancel","キャンセル");}
    private String documentNotice(String notice,boolean pending){
        return pending?notice+ui.t(" · 末行未写完，稍后再读"," · 末行尚未寫完，請稍後再讀取",
                " · Last line incomplete. Check again later."," · 最終行は書き込み中です。後でもう一度読み込んでください。"):notice;
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private GradientDrawable bg(int c){GradientDrawable g=new GradientDrawable();g.setColor(c);g.setCornerRadius(dp(15));return g;}
    private LinearLayout box(LinearLayout parent,boolean row){
        LinearLayout v=new LinearLayout(this);v.setOrientation(row?0:1);
        if(!row){v.setBackground(bg(ui.card));v.setPadding(dp(14),dp(12),dp(14),dp(12));}
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.topMargin=dp(10);parent.addView(v,p);return v;
    }
    private TextView label(LinearLayout p,String value,int size,int color){
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);t.setLineSpacing(dp(3),1);
        if(size>=17)t.setTypeface(Typeface.DEFAULT_BOLD);t.setPadding(0,dp(3),0,dp(4));p.addView(t,-1,-2);return t;
    }
    private TextView button(LinearLayout p,String title,boolean primary,Runnable task){
        TextView t=new TextView(this);t.setText(title);t.setTextSize(14);t.setGravity(Gravity.CENTER);t.setMinHeight(dp(48));
        t.setTextColor(primary?ui.card:ui.accent);t.setBackground(bg(primary?ui.accent:ui.tint));t.setPadding(dp(4),dp(6),dp(4),dp(6));
        t.setFocusable(true);t.setOnClickListener(v->{stopPlayback();task.run();});controls.add(t);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);if(p.getChildCount()>0)lp.leftMargin=dp(6);p.addView(t,lp);return t;
    }
    private EditText input(LinearLayout p,String hint){
        EditText t=new EditText(this);t.setHint(hint);t.setTextSize(15);t.setSingleLine();t.setFilters(new InputFilter[]{new InputFilter.LengthFilter(512)});
        t.setTextColor(ui.ink);t.setHintTextColor(ui.muted);
        t.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);p.addView(t,-1,-2);controls.add(t);
        t.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(Editable s){if(!busy)clearResult();}
        });return t;
    }
    private Switch syncWindow;
    private Object windowSession;
    private final Runnable windowObserver=this::checkWindow;
    private void disconnectWindow(){
        windowSession=null;
        if(syncWindow!=null)syncWindow.setChecked(false);
    }
    private void checkWindow(){
        if(syncWindow==null)return;
        Object active=StudyOverlay.reports.connect(SystemClock.elapsedRealtime());
        if(windowSession!=active)disconnectWindow();
        syncWindow.setEnabled(windowSession!=null || (!busy && currentReview!=null && active!=null));
    }
    private void syncReport(){
        if(windowSession==null)return;
        long now=SystemClock.elapsedRealtime();
        try{
            OverlayState.Report pair=currentReview==null?null:new OverlayState.Report(result,recordOnly);
            if(!StudyOverlay.reports.send(windowSession,now,pair))disconnectWindow();
        }catch(IllegalArgumentException e){
            StudyOverlay.reports.send(windowSession,now,null);
            disconnectWindow();
            Toast.makeText(this,OverlayText.INVALID.get(ui.lang),Toast.LENGTH_LONG).show();
        }
    }
    private Review currentReview;
    private String comparisonText="";
    private void clearResult(){
        boolean hadReview=currentReview!=null;
        currentReview=null;
        comparisonText=result=recordOnly="";
        output.setText("");status.setText(ready());
        if(hadReview)syncReport();
        checkWindow();updatePracticeControls();
    }
    private void renderOutput(){
        if(currentReview==null)return;
        boolean enabled=StudyOverlay.preferences(this).getBoolean(StudyOverlay.COLOR_CUTS,false);
        output.setText(StudyOverlay.styledReport(comparisonText+currentReview.text,enabled,ui.dark));
    }
    private void displayReview(Review review,String comparison){
        currentReview=review;
        comparisonText=comparison;
        result=comparison+review.overlayText;
        recordOnly=review.recordOnly;
        renderOutput();
        status.setText(complete());
        syncReport();
        checkWindow();
        updatePracticeControls();
        practiceTurn();
    }
    private void lock(boolean value){
        busy=value;
        checkWindow();
        followSwitch.setEnabled(!value || follow.active());
        for(View v:controls)v.setEnabled(!value);
        for(EditText t:new EditText[]{tiles,seen,markers})t.setEnabled(!value && source==null);
        updatePracticeControls();
    }
    private Uri pendingUri;
    private int pendingCode;
    private void finishTask() {
        if (busy || pendingUri==null || isDestroyed() || isFinishing()) return;
        Uri uri=pendingUri;pendingUri=null;
        Object revision=pendingRevision;pendingRevision=null;
        importDocument(pendingCode,uri,revision);
    }
    private interface Task { Runnable work() throws Exception; }
    private void run(String event,Task task){
        if(busy)return;
        lock(true);status.setText(ui.t("正在处理…","正在處理…","Processing…","処理中…"));
        WORK.execute(()->{
            try{
                Runnable apply=task.work();String line=modelStatus(players);
                AuditActivity.record(this,"STUDY",event+"_OK",false);
                runOnUiThread(()->{if(isDestroyed()||isFinishing())return;
                    if ("REPLAY_IMPORT".equals(event)) {readingShared=false;readingReplay=null;readingRevision=null;}
                    model.setText(line);lock(false);apply.run();finishTask();});
            }catch(Exception|LinkageError|OutOfMemoryError e){
                AuditActivity.record(this,"STUDY",event+"_FAILED",true);
                runOnUiThread(()->{if(isDestroyed()||isFinishing())return;
                    if ("REPLAY_IMPORT".equals(event)) {readingShared=false;readingReplay=null;readingRevision=null;}
                    stopPlayback();lock(false);String reason=e instanceof OutOfMemoryError?
                            ui.t("可用内存不足","可用記憶體不足","Not enough memory","メモリが不足しています"):e.getMessage();
                    if(reason==null)reason=ui.t("请检查文件、人数和输入格式","請檢查檔案、人數和輸入格式",
                            "Check the file, player count and input format","ファイル、人数、入力形式を確認してください");
                    String error=ui.t("处理失败 · ","處理失敗 · ","Failed · ","処理失敗 · ")+reason.substring(0,Math.min(160,reason.length()));
                    status.setText(error);Toast.makeText(this,error,Toast.LENGTH_LONG).show();finishTask();});
            }
        });
    }
    private String policyStatus(int n){return ui.akagiStatus(this,n);}
    private String modelStatus(int n){return modeLabel(n)+"  ·  "+ui.modelStatus(this,n);}
    private void refresh(){
        mode.setText(modeLabel(players)+" ▾");
        nav.setVisibility(log.isEmpty()?View.GONE:View.VISIBLE);
        documentTools.setVisibility(source==null?View.GONE:View.VISIBLE);
        documentStatus.setVisibility(source==null?View.GONE:View.VISIBLE);
        followSwitch.setVisibility(source==null?View.GONE:View.VISIBLE);
        practiceBox.setVisibility(source==null?View.GONE:View.VISIBLE);
        lock(false);
        final int n=players;WORK.execute(()->{String m=modelStatus(n);runOnUiThread(()->{
            if(!isDestroyed()&&players==n)model.setText(m);});});
    }
    private void manual(){disconnectWindow();stopFollowing();source=null;log=Collections.emptyList();index=0;position.setText(manualHint());refresh();clearResult();}
    private String frameTitle(Replay r){
        if(ui.lang==1)return r.title;
        // Keep Replay's tile notation (including red fives) in the action label.
        String action=r.title.substring(r.title.lastIndexOf('·')+1).trim()
                .replace("下家打出",ui.t("下家打出","下家打出","Right player discarded ","下家の打牌 "))
                .replace("上家打出",ui.t("上家打出","上家打出","Left player discarded ","上家の打牌 "))
                .replace("对家打出",ui.t("对家打出","對家打出","Player across discarded ","対面の打牌 "))
                .replace("摸",ui.t("摸","摸","Drew ","ツモ "))
                .replace("吃",ui.t("吃","吃","After chi ","チー "))
                .replace("碰",ui.t("碰","碰","After pon ","ポン "))
                .replace("后",ui.t("后","後","","後"));
        String wind=String.valueOf(ui.t("东南西北","東南西北","ESWN","東南西北").charAt(r.roundWind));
        return wind+r.kyoku+ui.t("局 · ","局 · "," · ","局 · ")+r.honba
                +ui.t("本场 · 第","本場 · 第"," honba · Turn ","本場 · ")+r.turn
                +ui.t("巡 · ","巡 · "," · ","巡目 · ")+action;
    }
    private void sample(){manual();tiles.setText(players==4?"123456m234p067s1z9p":"19m123456p234s11z9s");seen.setText("");markers.setText("2z");}
    private void choose(int i){
        if(i<0||i>=log.size())return;
        if(i!=log.size()-1)stopFollowing();
        index=i;Replay r=log.get(i);players=r.players;
        position.setText((i+1)+" / "+log.size()+"  ·  "+frameTitle(r));tiles.setText(r.hand);seen.setText(r.seen);markers.setText(r.dora);refresh();analyze();
    }
    private String[] seats(){
        String left=ui.t("上家","上家","Left","上家"),right=ui.t("下家","下家","Right","下家");
        return players==3?new String[]{left,right}:new String[]{left,ui.t("对家","對家","Opposite","対面"),right};
    }
    private int nameMode(){
        return (source==null?new OpponentNames():source.names).mode(prefs.getAll(),players);
    }
    private String[] aliases(Replay frame,boolean overlay){
        String[] preset={ui.t("领头的羊","領頭的羊","Lead Ram","先導する羊"),
                ui.t("镇山的虎","鎮山的虎","Mountain Tiger","山の主の虎"),
                ui.t("远见的鹰","遠見的鷹","Keen-eyed Eagle","千里眼の鷹")};
        return OpponentNames.resolve(nameMode(),seats(),preset,OpponentNames.custom(prefs.getAll(),players),frame,overlay);
    }
    private void rename(){
        String[] options={ui.t("座位称呼（匿名）","座位稱呼（匿名）","Seat labels (anonymous)","席名（匿名）"),
                ui.t("预设","預設","Preset","プリセット"),ui.t("自定义…","自訂…","Custom…","カスタム…"),
                ui.t("牌谱原名（仅本次）","牌譜原名（僅本次）","Replay names (this file only)","牌譜の名前（今回のみ）")};
        ui.dialog(this).setTitle(modeLabel(players)+" · "+ui.t("复盘称呼","複盤稱呼","Opponent names","対戦相手の呼び名"))
            .setSingleChoiceItems(source==null?Arrays.copyOf(options,3):options,nameMode(),(dialog,choice)->{
                dialog.dismiss();
                if(choice==OpponentNames.CUSTOM){editNames();return;}
                if(choice==OpponentNames.ORIGINAL){
                    ui.dialog(this).setTitle(options[choice]).setMessage(ui.t(
                        "在应用内显示本次打开的牌谱中的对手昵称？缺名时和悬浮窗中使用座位称呼。",
                        "在應用程式內顯示本次開啟的牌譜中的對手暱稱？缺名時和浮動視窗中使用座位稱呼。",
                        "Show opponent names from this replay in the app? Missing names and overlay names use seat labels.",
                        "この牌譜の相手の名前をアプリ内に表示しますか？名前がない場合とオーバーレイでは席名を使います。"))
                        .setNegativeButton(cancel(),null).setPositiveButton(android.R.string.ok,(d,w)->saveNames(choice,null)).show();
                }else saveNames(choice,null);
            }).setNegativeButton(cancel(),null).show();
    }
    private void editNames(){
        String[] labels=seats(),values=OpponentNames.custom(prefs.getAll(),players);
        ScrollView scroll=new ScrollView(this);
        LinearLayout form=new LinearLayout(this);form.setOrientation(1);form.setPadding(dp(20),0,dp(20),0);scroll.addView(form);
        EditText[] edits=new EditText[players-1];
        for(int i=0;i<edits.length;i++){
            label(form,labels[i],14,ui.muted);
            EditText e=edits[i]=new EditText(this);e.setSingleLine();e.setHint(labels[i]);e.setText(values[i]);
            e.setTextColor(ui.ink);e.setHintTextColor(ui.muted);
            e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});form.addView(e);
        }
        ui.dialog(this).setTitle(ui.t("留空使用座位称呼","留空使用座位稱呼","Leave blank for seat labels","空欄には席名を使用"))
            .setView(scroll).setPositiveButton(ui.t("保存","儲存","Save","保存"),(d,w)->{
                for(int i=0;i<edits.length;i++)values[i]=Replay.displayName(edits[i].getText().toString());
                saveNames(OpponentNames.CUSTOM,values);
            }).setNegativeButton(cancel(),null).show();
    }
    private void saveNames(int choice,String[] custom){
        if(source!=null)source.names.useOriginals(players,choice==OpponentNames.ORIGINAL);
        if(choice!=OpponentNames.ORIGINAL){
            SharedPreferences.Editor edit=prefs.edit().putInt(OpponentNames.modeKey(players),choice);
            if(custom!=null)for(int i=0;i<custom.length;i++)edit.putString(OpponentNames.key(players,i),custom[i]);
            edit.apply();
        }
        if(!log.isEmpty() && currentReview!=null){
            Replay frame=log.get(index);
            displayReview(currentReview.withNames(aliases(frame,false),aliases(frame,true)),comparisonText);
        }
    }
    private boolean waitingForDraw(){
        return source!=null && source.document.awaitingDraw && (follow.active() || log.isEmpty());
    }
    private void showWaitingForDraw(){
        clearResult();
        status.setText(follow.active()?ui.t("等待本人摸牌的牌值，补齐后自动分析","等待本人摸牌的牌值，補齊後自動分析",
                "Waiting for your drawn tile. Analysis will resume automatically.","自分のツモ牌が判明すると自動で解析します。"):
                ui.t("尚未记录本人摸牌的牌值，请读取新增记录或开启跟随","尚未記錄本人摸牌的牌值，請讀取新增記錄或開啟跟隨",
                "Draw not recorded yet. Load new records or enable file following.","ツモ牌が未記録です。新着を読み込むか、追従を有効にしてください。"));
    }
    private void analyze(){
        if(waitingForDraw()){showWaitingForDraw();return;}
        final int n=players;String hand=tiles.getText().toString(),visible=seen.getText().toString(),dora=markers.getText().toString();
        Replay r=log.isEmpty()?null:log.get(index);
        String[] names=aliases(r,false),windowNames=aliases(r,true);
        clearResult();
        run("ANALYZE",()->{
            Hand h=r==null?new Hand(n,hand,visible,dora):new Hand(r);
            if(engines[n]==null)try(InputStream in=getAssets().open("akagi/akagi"+n+"p.safetensors")){engines[n]=new Akagi(n,in);}
            Akagi net=engines[n];Review review=new Review(h,r,net,x->PolicyStore.infer(this,net,x),PolicyStore.status(this,n),names,windowNames);
            if(review.fallback)AuditActivity.record(this,"STUDY","MODEL_FALLBACK",true);
            String comparison=MortalReview.comparison(getNoBackupFilesDir(),r,PolicyStore.enabled(this,n,true));
            return ()->displayReview(review,comparison);
        });
    }
    private void showDocument(Source next,int selected,String notice){
        if(source==null || source.names!=next.names)disconnectWindow();
        source=next;
        log=next.document.frames;
        documentStatus.setText(documentNotice(notice,next.document.pending));
        if(log.isEmpty()){
            index=0;
            players=next.document.drawPlayers;
            tiles.setText("");seen.setText("");markers.setText("");
            position.setText(ui.t("尚无完整局面","尚無完整局面","No complete position yet","まだ局面がありません"));
            refresh();showWaitingForDraw();return;
        }
        choose(Math.min(Math.max(selected,0),log.size()-1));
    }
    private final Handler followHandler=new Handler(Looper.getMainLooper());
    private final ReplayDocument.Follow follow=new ReplayDocument.Follow();
    private final Runnable poll=this::pollDocument;
    private final Random practiceRandom=new Random();
    private ReplayDocument.Playback playback;
    private Runnable nextTurn;
    private Switch playSwitch;
    private TextView practiceLine,practiceSettings;
    private LinearLayout practiceBox;

    private void updatePracticeControls(){
        if(playSwitch==null)return;
        boolean active=playback.active();
        playSwitch.setChecked(active);
        playSwitch.setEnabled(active || (!busy && currentReview!=null && index+1<log.size()));
        practiceSettings.setEnabled(!busy);
        practiceSettings.setText(ui.t("练习设置","練習設定","Practice settings","練習設定")+" · Lv."+playback.level+" · "
                +seconds(playback.minimum)+"–"+seconds(playback.maximum));
    }
    private static String seconds(int ticks){return (ticks/10)+"."+(ticks%10)+" s";}
    private void stopPlayback(){
        if(playback==null)return;
        playback.stop();
        if(nextTurn!=null){followHandler.removeCallbacks(nextTurn);nextTurn=null;}
        if(practiceLine!=null)practiceLine.setText("");
        updatePracticeControls();
    }
    private void practiceTurn(){
        if(!playback.active() || nextTurn!=null || currentReview==null || source==null || busy)return;
        String pick=currentReview.drill(playback.level,practiceRandom);
        String note=pick.isEmpty()?ui.t("本巡保留原建议","本巡保留原建議","Original recommendation retained","元の候補を維持"):
                ui.t("练习候选 · ","練習候選 · ","Practice pick · ","練習候補 · ")+pick;
        Object ticket=playback.queue(source.document,index);
        if(ticket==null){
            updatePracticeControls();
            practiceLine.setText(note+ui.t(" · 已到末巡"," · 已到末巡"," · End of replay"," · 最終局面"));
            return;
        }
        int millis=playback.delayMillis(practiceRandom);
        practiceLine.setText(note+" · "+seconds(millis/100));
        nextTurn=()->{
            nextTurn=null;
            if(busy || source==null || !hasWindowFocus() || isFinishing() || isDestroyed()){
                stopPlayback();return;
            }
            int next=playback.advance(ticket,source.document,index);
            if(next<0){stopPlayback();return;}
            practiceLine.setText("");
            choose(next);
        };
        followHandler.postDelayed(nextTurn,millis);
    }
    private SeekBar practiceSlider(LinearLayout form,String name,int value,int maximum){
        TextView caption=label(form,"",14,ui.ink);
        SeekBar bar=new SeekBar(this);bar.setMax(maximum);bar.setMinimumHeight(dp(48));
        bar.setContentDescription(name);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
            public void onProgressChanged(SeekBar b,int n,boolean user){
                caption.setText(name+" · "+(maximum==10?Integer.toString(n):seconds(n)));
            }
        });
        caption.setText(name+" · "+(maximum==10?Integer.toString(value):seconds(value)));
        bar.setProgress(value);form.addView(bar,-1,-2);return bar;
    }
    private void configurePractice(){
        ScrollView scroll=new ScrollView(this);
        LinearLayout form=new LinearLayout(this);form.setOrientation(LinearLayout.VERTICAL);
        form.setBackgroundColor(ui.card);form.setPadding(dp(18),dp(10),dp(18),dp(12));scroll.addView(form);
        label(form,ui.t("只播放当前牌谱，不操作游戏。0 级沿用首选，10 级从可切手牌中随机抽选。特殊动作优先时保留原建议。",
            "只播放目前牌譜，不操作遊戲。0 級沿用首選，10 級從可切手牌中隨機抽選。特殊動作優先時保留原建議。",
            "Playback only. Level 0 keeps the top discard. Level 10 samples from legal tiles. Special actions keep their ranking.",
            "牌譜再生のみ。レベル0は第一候補、10は切れる牌から無作為に選びます。特殊な行動が優先される場合は変更しません。"),14,ui.muted);
        SeekBar level=practiceSlider(form,ui.t("切牌随机性","切牌隨機性","Discard randomness","打牌のランダム性"),playback.level,10);
        SeekBar min=practiceSlider(form,ui.t("最短停留","最短停留","Minimum delay","最短間隔"),playback.minimum,50);
        SeekBar max=practiceSlider(form,ui.t("最长停留","最長停留","Maximum delay","最長間隔"),playback.maximum,50);
        AlertDialog dialog=ui.dialog(this).setTitle(ui.t("逐巡练习","逐巡練習","Replay practice","牌譜練習"))
                .setView(scroll).setNegativeButton(cancel(),null).setPositiveButton(android.R.string.ok,null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            if(min.getProgress()>max.getProgress()){
                Toast.makeText(this,ui.t("最短时间不能超过最长时间","最短時間不能超過最長時間","Minimum exceeds maximum","最短間隔が最長間隔を超えています"),Toast.LENGTH_SHORT).show();return;
            }
            playback=new ReplayDocument.Playback(level.getProgress(),min.getProgress(),max.getProgress());
            prefs.edit().putInt("drill_level",playback.level).putInt("drill_min",playback.minimum).putInt("drill_max",playback.maximum).apply();
            updatePracticeControls();dialog.dismiss();
        });
    }
    private void practiceControls(LinearLayout entry){
        try{playback=new ReplayDocument.Playback(prefs.getInt("drill_level",0),prefs.getInt("drill_min",20),prefs.getInt("drill_max",50));}
        catch(IllegalArgumentException invalid){playback=new ReplayDocument.Playback(0,20,50);}
        practiceBox=box(entry,false);
        playSwitch=new Switch(this);playSwitch.setTextColor(ui.ink);playSwitch.setMinHeight(dp(48));playSwitch.setSaveEnabled(false);
        playSwitch.setText(ui.t("自动逐巡练习 · 仅当前牌谱","自動逐巡練習 · 僅目前牌譜","Auto-advance this replay","この牌譜を自動再生"));
        practiceBox.addView(playSwitch,-1,-2);
        practiceSettings=button(box(practiceBox,true),"",false,this::configurePractice);
        practiceLine=label(practiceBox,"",15,ui.accent);
        playSwitch.setOnCheckedChangeListener((button,on)->{
            if(!on){if(playback.active())stopPlayback();return;}
            if(busy || currentReview==null || source==null || !playback.start(source.document,index)){
                updatePracticeControls();return;
            }
            stopFollowing();practiceTurn();
        });
        updatePracticeControls();
    }
    private Switch followSwitch;
    private android.database.ContentObserver fileObserver;
    private void startFollowing(){
        stopPlayback();
        final long session=follow.start();
        final Uri selected=source.uri;
        android.database.ContentObserver observer=new android.database.ContentObserver(followHandler){
            @Override public void onChange(boolean selfChange){
                if(fileObserver==this && follow.changed(session))schedulePoll();
            }
            @Override public void onChange(boolean selfChange,Uri changed){
                if(changed==null || selected.equals(changed))onChange(selfChange);
            }
        };
        try{
            getContentResolver().registerContentObserver(selected,false,observer);
            fileObserver=observer;
        }catch(RuntimeException unavailable){
            // Some document providers allow reading but do not support observers.
            fileObserver=null;
        }
        if(!log.isEmpty() && index!=log.size()-1)choose(log.size()-1);
        else if(waitingForDraw())showWaitingForDraw();
        else if(currentReview==null)analyze();
        showFollowMode();
        schedulePoll();
    }
    private void showFollowMode(){
        if(followSwitch==null)return;
        if(!follow.active())followSwitch.setText(ui.t("跟随牌谱文件 · 回看或离开即停止","跟隨牌譜檔案 · 回看或離開即停止",
                "Follow file until you go back a turn or leave Review","牌譜に追従 · 前の巡目に戻るか画面を離れると停止"));
        else if(fileObserver==null)followSwitch.setText(ui.t("跟随中 · 每 5 秒检查","跟隨中 · 每 5 秒檢查",
                "Following · Check every 5 s","追従中 · 5秒ごとに確認"));
        else followSwitch.setText(ui.t("跟随中 · 接收变更通知，每 5 秒检查","跟隨中 · 接收變更通知，每 5 秒檢查",
                "Following · File notifications and 5 s checks","追従中 · 変更通知と5秒ごとの確認"));
    }
    private void schedulePoll(){
        followHandler.removeCallbacks(poll);
        if(follow.active())followHandler.postDelayed(poll,follow.delay());
    }
    private void stopFollowing(){
        boolean wasWaiting=follow.active() && waitingForDraw();
        follow.stop();
        if(wasWaiting && !busy){
            if(log.isEmpty())showWaitingForDraw();
            else status.setText(ui.t("已停止跟随，可分析所选历史巡次","已停止跟隨，可分析所選歷史巡次",
                    "Following stopped. Analyze the selected earlier turn.","追従を停止しました。選択した巡目を解析できます。"));
        }
        followHandler.removeCallbacks(poll);
        android.database.ContentObserver observer=fileObserver;
        fileObserver=null;
        if(observer!=null)try{getContentResolver().unregisterContentObserver(observer);}
        catch(RuntimeException ignored){ /* The session has already been invalidated. */ }
        if(followSwitch!=null){followSwitch.setChecked(false);followSwitch.setEnabled(!busy);showFollowMode();}
    }
    @Override protected void onResume(){
        super.onResume();StudyOverlay.observe(windowObserver);checkWindow();
    }
    @Override protected void onPause(){
        stopPlayback();StudyOverlay.removeObserver(windowObserver);disconnectWindow();stopFollowing();super.onPause();
    }
    private void pollDocument(){
        if(!follow.active() || source==null)return;
        if(busy || !hasWindowFocus()){schedulePoll();return;}
        final Source previous=source;
        final long ticket=follow.begin();
        if(ticket<0)return;
        WORK.execute(()->{
            if(!follow.valid(ticket))return;
            ReplayDocument read=null;
            try(InputStream in=getContentResolver().openInputStream(previous.uri)){
                if(follow.valid(ticket))read=previous.document.refresh(in);
            }catch(Exception|OutOfMemoryError e){read=null;}
            final ReplayDocument updated=read;
            runOnUiThread(()->{
                if(!follow.finish(ticket) || isFinishing() || isDestroyed())return;
                if(busy || previous!=source || !hasWindowFocus()){schedulePoll();return;}
                if(updated==null){
                    stopFollowing();
                    documentStatus.setText(ui.t("跟随已停止，原复盘已保留。请手动读取查看原因。","跟隨已停止，原複盤已保留。請手動讀取查看原因。",
                            "Following stopped. Review kept. Load manually for details.","追従を停止しました。検討は保持されています。手動で読み込んで原因を確認してください。"));
                    return;
                }
                if(updated!=previous.document){
                    String notice=ui.t("已检查新增记录","已檢查新增記錄","Checked for new records","追記を確認しました");
                    Source next=new Source(previous.uri,updated,previous.names);
                    if(updated.latestChanged(previous.document))showDocument(next,updated.frames.size()-1,notice);
                    else{
                        source=next;log=updated.frames;
                        documentStatus.setText(documentNotice(notice,updated.pending));
                    }
                }
                schedulePoll();
            });
        });
    }
    private void refreshDocument(){
        stopFollowing();
        final Source previous=source;
        if(previous==null||busy)return;
        final int selected=index;
        run("REPLAY_REFRESH",()->{
            ReplayDocument updated;
            try(InputStream in=getContentResolver().openInputStream(previous.uri)){
                updated=previous.document.refresh(in);
            }
            int added=updated.frames.size()-previous.document.frames.size();
            String notice=added>0?String.format(Locale.ROOT,ui.t("新增 %d 个局面，已保留当前巡次","新增 %d 個局面，已保留目前巡次",
                    "New positions: %d. Current turn kept.","局面を%d件追加しました。現在の巡目を維持しています。"),added):
                updated.frames==previous.document.frames?ui.t("暂无新增记录","暫無新增記錄","No new records","新しい記録はありません"):
                    ui.t("已更新记录，局面数未变","已更新記錄，局面數未變","Log updated. Position count unchanged.","記録を更新しました。局面数に変更はありません。");
            Source next=new Source(previous.uri,updated,previous.names);
            return ()->{
                if(updated.frames==previous.document.frames){
                    source=next;
                    documentStatus.setText(documentNotice(notice,updated.pending));
                    if(waitingForDraw())showWaitingForDraw();
                    else status.setText(result.isEmpty()?ready():complete());
                }else showDocument(next,selected,notice);
            };
        });
    }
    private void recordImport(String event, boolean error){
        AuditActivity.record(this,"STUDY",event,error);
    }
    // Keep only the report revision across the picker, never the right to publish again.
    private int pickerCode=-1, readingCode;
    private Object pickerRevision, pendingRevision, readingRevision;
    private Uri readingReplay;
    private static final class Retained {
        final Source source;
        final Object pickerRevision, pendingRevision;
        final int pickerCode, pendingCode;
        final Uri pendingUri;
        final boolean shared;
        Retained(StudyActivity a){
            source=a.source;
            pickerCode=a.pickerCode;pickerRevision=a.pickerRevision;
            // A read-only replay import may be restarted after rotation. Never replay a model install.
            boolean reading=a.readingReplay!=null;
            pendingUri=reading?a.readingReplay:a.pendingUri;
            pendingCode=reading?a.readingCode:a.pendingCode;
            pendingRevision=reading?a.readingRevision:a.pendingRevision;
            shared=a.readingShared;
        }
    }
    private void pick(int code){
        if(pickerCode!=-1 || pendingUri!=null || busy)return;
        pickerCode=code;
        pickerRevision=ReplayShare.isReplay(code)?StudyOverlay.reports.capture(windowSession,SystemClock.elapsedRealtime()):null;
        try{startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE),code);}
        catch(ActivityNotFoundException|SecurityException e){
            pickerCode=-1;pickerRevision=null;
            status.setText(ui.t("未找到文件选择器","找不到檔案選擇器","No file picker found","ファイル選択アプリが見つかりません"));
        }
    }
    private void replay(){
        CheckBox responses=new CheckBox(this);responses.setTextColor(ui.ink);
        responses.setText(ui.t("加入他家弃牌时的响应复盘","加入他家棄牌時的回應複盤",
                "Include decisions on opponents’ discards","他家の打牌に対する判断も検討する"));
        String[] formats={"MJAI · JSONL",ui.t("一番街 · 已解码事件 JSONL","一番街 · 已解碼事件 JSONL",
                "Riichi City · Decoded events (JSONL)","一番街 · デコード済みイベント JSONL")};
        String[] seats={ui.t("0   第一位","0   第一位","0   First seat","0   1人目"),
                ui.t("1   第二位","1   第二位","1   Second seat","1   2人目"),
                ui.t("2   第三位","2   第三位","2   Third seat","2   3人目"),
                ui.t("3   第四位","3   第四位","3   Fourth seat","3   4人目")};
        ui.dialog(this).setTitle(ui.t("选择本地牌谱格式","選擇本機牌譜格式","Choose a local log format","端末の牌譜形式を選択")).setView(responses)
            .setItems(formats,(d,format)->ui.dialog(this)
                .setTitle(format==0?ui.t("本人座位 · 按牌谱顺序","本人座位 · 按牌譜順序","Your seat · In log order","自分の席 · 牌譜の順番"):
                    ui.t("本人座位 · 首局庄家为 0，依座次顺延","本人座位 · 首局莊家為 0，依座次順延",
                            "Your seat · Count from the first dealer (0) in turn order","自分の席 · 起家を0として順番に数えます"))
                .setItems(seats,(dialog,seat)->pick(ReplayShare.selection(format==1,seat,responses.isChecked()))).show()).show();
    }
    @Override protected void onActivityResult(int code,int resultCode,Intent data){
        super.onActivityResult(code,resultCode,data);
        if(code<0 || code!=pickerCode)return;
        Object revision=pickerRevision;
        pickerCode=-1;pickerRevision=null;
        if(resultCode!=RESULT_OK || data==null)return;
        Uri uri=data.getData();ClipData clip=data.getClipData();
        if(uri==null || !"content".equals(uri.getScheme()) || TextUtils.isEmpty(uri.getAuthority())
                || (clip!=null && (clip.getItemCount()!=1 || !uri.equals(clip.getItemAt(0).getUri()))))return;
        pendingUri=uri;pendingCode=code;pendingRevision=revision;
        finishTask();
    }
    private void importDocument(int code,Uri uri,Object revision){
        stopPlayback();stopFollowing();
        if(code==30){
            if(log.isEmpty()){Toast.makeText(this,ui.t("请重新选择牌谱局面后导入","請重新選擇牌譜局面後匯入",
                    "Select a log position again before importing.","牌譜の局面を選び直してから読み込んでください。"),Toast.LENGTH_LONG).show();return;}
            Replay frame=log.get(index);
            run("MORTAL_IMPORT",()->{
                ImportTrace.track(ImportTrace.Engine.MORTAL,frame.players,this::recordImport,trace->{
                    MortalReview.install(getNoBackupFilesDir(),getContentResolver().openInputStream(uri),frame,trace);
                    PolicyStore.select(this,frame.players,true,true);
                });
                return this::analyze;
            });
        }else if(code==3||code==4){players=code;refresh();run("MODEL_IMPORT",()->{
            ImportTrace.track(ImportTrace.Engine.AKAGI,code,this::recordImport,
                    trace->PolicyStore.install(this,code,uri,trace));
            String text=policyStatus(code);
            return ()->{clearResult();status.setText(ui.t("已启用 ","已啟用 ","Enabled · ","有効化しました · ")+text);};});}
        else if(ReplayShare.isReplay(code)){
            readingReplay=uri;readingCode=code;readingRevision=revision;
            run("REPLAY_IMPORT",()->{
                try(InputStream in=getContentResolver().openInputStream(uri)){
                    ReplayDocument imported=ReplayShare.open(in,code);
                    return ()->{
                        StudyOverlay.reports.clearIfUnchanged(revision,SystemClock.elapsedRealtime());
                        showDocument(new Source(uri,imported),0,String.format(Locale.ROOT,
                                ui.t("已导入 %d 个局面","已匯入 %d 個局面","Positions imported: %d","局面を%d件読み込みました"),imported.frames.size()));
                    };
                }
            });
        }
    }
    @Override protected void onCreate(Bundle state){
        ui=new ManagerAppearance(this);setTheme(ui.theme());
        super.onCreate(state);ui.applyWindow(this);prefs=getSharedPreferences("review",0);
        String title=ui.t("离线复盘","離線複盤","Offline review","オフライン検討");setTitle(title);
        if(state==null && getIntent().getIntExtra("players",4)==3)players=3;
        ScrollView scroll=new ScrollView(this);scroll.setBackgroundColor(ui.bg);scroll.setFitsSystemWindows(true);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setPadding(dp(16),dp(18),dp(16),dp(36));scroll.addView(root);
        label(root,title,25,ui.ink);
        label(root,ui.t("本机离线分析。听牌后可比较默听与立直的理论番点，未判断立直资格和特殊场况。",
                "在本機離線分析。聽牌後可比較默聽與立直的理論番數與點數，未判斷立直資格和特殊場況。",
                "Analysis runs offline on this device. In tenpai, compare theoretical han and points with and without riichi. Riichi eligibility and special situations are not checked.",
                "端末内でオフライン解析します。聴牌時はダマとリーチの理論上の翻数・点数を比較できます。リーチの可否や特殊な場況は判定しません。"),14,ui.muted);
        LinearLayout entry=box(root,false),row=box(entry,true);
        mode=button(row,modeLabel(players),false,()->ui.dialog(this).setItems(new String[]{modeLabel(4),modeLabel(3)},(d,i)->{players=4-i;manual();}).show());
        button(row,ui.t("导入牌谱","匯入牌譜","Import log","牌譜読込"),true,this::replay);
        button(row,ui.t("手动编辑","手動編輯","Edit hand","手入力"),false,this::manual);
        position=label(entry,manualHint(),15,ui.accent);
        nav=box(entry,true);
        button(nav,ui.t("上一巡","上一巡","Previous","前の巡目"),false,()->choose(index-1));
        button(nav,ui.t("跳转","跳轉","Jump to","移動"),false,()->{
            String[] options=new String[log.size()];for(int i=0;i<options.length;i++)options[i]=(i+1)+" · "+frameTitle(log.get(i));
            ui.dialog(this).setSingleChoiceItems(options,index,(d,i)->{d.dismiss();choose(i);}).show();});
        button(nav,ui.t("下一巡","下一巡","Next","次の巡目"),false,()->choose(index+1));
        documentTools=box(entry,true);
        button(documentTools,ui.t("读取新增记录","讀取新增記錄","Load new records","新着を読み込む"),false,this::refreshDocument);
        button(documentTools,ui.t("跳到最新","跳到最新","Go to latest","最新の局面へ"),false,()->choose(log.size()-1));
        followSwitch=new Switch(this);
        followSwitch.setTextColor(ui.ink);followSwitch.setMinHeight(dp(48));
        followSwitch.setSaveEnabled(false);
        showFollowMode();
        followSwitch.setOnCheckedChangeListener((button,on)->{
            if(on && source!=null && !busy)startFollowing();
            else if(follow.active() || on)stopFollowing();
        });
        entry.addView(followSwitch,-1,-2);
        practiceControls(entry);
        documentStatus=label(entry,"",13,ui.muted);
        tiles=input(entry,ui.t("手牌 · 13 或 14 张，副露每组减 3 张","手牌 · 13 或 14 張，每組副露減 3 張",
                "Hand · 13 or 14 tiles, minus 3 per meld","手牌 · 13～14枚、副露ごとに3枚減"));
        seen=input(entry,ui.t("其他可见牌 · 牌河与副露去重，可留空","其他可見牌 · 牌河與副露去重，可留空",
                "Other visible tiles · Optional","他の見える牌 · 河と副露の重複を除く（任意）"));
        markers=input(entry,ui.t("宝牌指示牌 · 可留空","寶牌指示牌 · 可留空","Dora indicators · Optional","ドラ表示牌 · 任意"));
        label(entry,ui.t("万 m、筒 p、索 s、字 z，赤五用 0。1–7z 依次为东南西北白发中。手动模式默认东一局庄家，未录入的牌河与副露按空处理。",
                "萬 m、筒 p、索 s、字 z，赤五用 0。1–7z 依序為東南西北白發中。手動模式預設為東一局莊家，未輸入的牌河與副露視為空白。",
                "m = characters, p = dots, s = bamboo, z = honors. Use 0 for red fives. 1–7z: East, South, West, North, White, Green, Red. Count tiles in both discards and melds only once. Manual entry assumes you are dealer in East 1. Omitted discards and melds are treated as empty.",
                "萬子 m、筒子 p、索子 s、字牌 z。赤五は0、1～7zは順に東南西北白發中です。手入力では東1局の親とし、未入力の河と副露はないものとして扱います。"),13,ui.muted);
        row=box(entry,true);
        button(row,ui.t("填入示例","填入範例","Use example","入力例を使う"),false,this::sample);
        button(row,ui.t("分析手牌","分析手牌","Analyze hand","手牌を解析"),true,this::analyze);
        LinearLayout results=box(root,false);status=label(results,ready(),17,ui.ink);status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        row=box(results,true);
        button(row,ui.t("显示悬浮窗","顯示浮動視窗","Show overlay","オーバーレイを表示"),false,()->StudyOverlay.show(this,result,recordOnly));
        button(row,ui.t("停止悬浮窗","停止浮動視窗","Stop overlay","オーバーレイを停止"),false,()->StudyOverlay.stop(this));
        label(results,ui.t("悬浮窗默认持续显示。可在窗口的「控制」页设置定时关闭。","浮動視窗預設持續顯示。可在視窗的「控制」頁設定定時關閉。",
                "The overlay stays open by default. Set a timer in its Controls tab to close it automatically.",
                "オーバーレイは初期設定では常時表示されます。「操作」タブで自動終了タイマーを設定できます。"),13,ui.muted);
        syncWindow=new Switch(this);
        syncWindow.setTextColor(ui.ink);syncWindow.setMinHeight(dp(48));syncWindow.setSaveEnabled(false);
        syncWindow.setText(ui.t("同步到当前复盘悬浮窗","同步至目前的複盤浮動視窗","Sync to the open review overlay","表示中の検討ウィンドウに同期"));
        syncWindow.setOnCheckedChangeListener((button,on)->{
            if(on && !busy && currentReview!=null){
                windowSession=StudyOverlay.reports.connect(SystemClock.elapsedRealtime());
                if(windowSession==null)disconnectWindow();else syncReport();
            }else disconnectWindow();
            checkWindow();
        });
        results.addView(syncWindow,-1,-2);
        label(results,ui.t("先显示悬浮窗，再开启同步。翻巡和重新分析会更新窗口，离开复盘页后停止同步。",
            "先顯示浮動視窗，再開啟同步。切換巡次與重新分析會更新視窗，離開複盤頁後停止同步。",
            "Show the overlay first. Sync updates it as you review turns or analyze again. Leaving Review stops sync.",
            "先にウィンドウを表示してください。巡目の移動や再解析で表示を更新し、検討画面を離れると同期を停止します。"),13,ui.muted);
        SharedPreferences windowPrefs=StudyOverlay.preferences(this);
        Switch colorCuts=new Switch(this);
        colorCuts.setTextColor(ui.ink);colorCuts.setMinHeight(dp(48));colorCuts.setSaveEnabled(false);
        colorCuts.setText(ui.t("高亮牌河中的摸切牌（含复盘悬浮窗）","醒目顯示牌河中的摸切牌（含複盤浮動視窗）",
                "Highlight draw discards in rivers and the review overlay","河のツモ切りを強調表示（検討ウィンドウにも適用）"));
        colorCuts.setChecked(windowPrefs.getBoolean(StudyOverlay.COLOR_CUTS,false));
        colorCuts.setOnCheckedChangeListener((button,on)->{
            windowPrefs.edit().putBoolean(StudyOverlay.COLOR_CUTS,on).apply();
            renderOutput();
        });
        results.addView(colorCuts,-1,-2);
        output=label(results,"",15,ui.ink);output.setTextIsSelectable(true);
        LinearLayout settings=box(root,false);model=label(settings,ui.t("策略模型","策略模型","Policy model","方策モデル"),17,ui.ink);
        label(settings,ui.t("仅导入可信的 Akagi safetensors（最多 32 MiB）或 ONNX（最多 300 MiB）。试算通过后替换当前人数的旧模型。",
                "僅匯入可信的 Akagi safetensors（最多 32 MiB）或 ONNX（最多 300 MiB）。通過試算後替換目前人數的舊模型。",
                "Import only trusted Akagi safetensors (up to 32 MiB) or ONNX files (up to 300 MiB). A successful test replaces the model for this player count.",
                "信頼できる Akagi の safetensors（32 MiB以下）または ONNX（300 MiB以下）のみ読み込んでください。試算に成功すると、選択中の人数のモデルを置き換えます。"),13,ui.muted);
        row=box(settings,true);
        button(row,ui.t("导入模型","匯入模型","Import model","モデル読込"),false,()->pick(players));
        button(row,ui.t("移除自定义副本","移除自訂副本","Remove custom copy","カスタム版を削除"),false,()->ui.dialog(this)
            .setMessage(ui.t("移除当前人数的自定义副本？原始文件保留。","移除目前人數的自訂副本？原始檔案會保留。",
                    "Remove the custom model for this player count? The original file will be kept.","選択中の人数のカスタムモデルを削除しますか？元のファイルは残ります。"))
            .setNegativeButton(cancel(),null).setPositiveButton(ui.t("移除","移除","Remove","削除"),(d,i)->run("MODEL_RESET",()->{PolicyStore.reset(this,players);return this::clearResult;})).show());
        label(settings,ui.t("Mortal 对照 · 实验性","Mortal 對照 · 實驗性","Mortal comparison · Experimental","Mortal との比較 · 試験機能"),17,ui.ink);
        label(settings,ui.t("先导入牌谱，选本人摸牌的局面试算。仅导入可信的 ONNX（300 MiB 内）或 Mortal ZIP 检查点（300 MiB 内）。试算成功后替换当前人数的 Mortal 副本，保留 Akagi。",
                "先匯入牌譜，選擇自己摸牌的局面試算。僅匯入可信的 ONNX（300 MiB 以內）或 Mortal ZIP 檢查點（300 MiB 以內）。試算成功後會替換目前人數的 Mortal 副本，保留 Akagi。",
                "Import a log and select one of your draws for a test run. Use only trusted ONNX files (up to 300 MiB) or Mortal ZIP checkpoints (up to 300 MiB). A successful test replaces the Mortal copy for this player count and keeps Akagi.",
                "先に牌譜を読み込み、自分がツモった局面を選んで試算します。信頼できる ONNX（300 MiB以下）または Mortal の ZIP チェックポイント（300 MiB以下）のみ読み込んでください。試算に成功すると、選択中の人数の Mortal のコピーを置き換え、Akagi は保持します。"),13,ui.muted);
        row=box(settings,true);
        button(row,ui.t("导入 Mortal","匯入 Mortal","Import Mortal","Mortal 読込"),false,()->{
            if(log.isEmpty()||log.get(index).response()||log.get(index).afterCall){
                Toast.makeText(this,ui.t("请先导入牌谱并选择本人摸牌的局面","請先匯入牌譜並選擇自己摸牌的局面",
                        "Import a log and select one of your draws first.","先に牌譜を読み込み、自分がツモった局面を選んでください。"),Toast.LENGTH_LONG).show();return;
            }
            pick(30);
        });
        button(row,ui.t("停用并移除","停用並移除","Disable and remove","無効にして削除"),false,()->ui.dialog(this)
            .setMessage(ui.t("移除当前人数的 Mortal 副本？原文件保留。","移除目前人數的 Mortal 副本？原始檔案會保留。",
                    "Remove the Mortal copy for this player count? The original file will be kept.","選択中の人数の Mortal のコピーを削除しますか？元のファイルは残ります。"))
            .setNegativeButton(cancel(),null).setPositiveButton(ui.t("移除","移除","Remove","削除"),(d,i)->run("MORTAL_RESET",()->{
                MortalReview.reset(getNoBackupFilesDir(),players);return this::clearResult;})).show());
        button(box(settings,true),ui.t("更改复盘中对手的称呼","更改複盤中對手的稱呼","Change opponent names in reviews","検討時の対戦相手の呼び名を変更"),false,this::rename);
        setContentView(scroll);
        if(state!=null){
            players=state.getInt("n",4);
            Object old=getLastNonConfigurationInstance();
            if(old instanceof Retained){
                Retained retained=(Retained)old;
                pickerCode=retained.pickerCode;pickerRevision=retained.pickerRevision;
                pendingUri=retained.pendingUri;pendingCode=retained.pendingCode;pendingRevision=retained.pendingRevision;
                readingShared=retained.shared;
                if(retained.source!=null){
                    showDocument(retained.source,state.getInt("index"),ui.t("已恢复复盘位置","已還原複盤位置","Review position restored","検討位置を復元しました"));
                    finishTask();return;
                }
            }else{
                pickerCode=state.getInt("picker_code",-1);
                if(ReplayShare.isReplay(state.getInt("document_code",-1))){
                    pendingUri=state.getParcelable("pending_document");pendingCode=state.getInt("document_code");
                }
            }
            tiles.setText(state.getString("tiles"));seen.setText(state.getString("seen"));markers.setText(state.getString("markers"));
        }
        refresh();finishTask();
        int shared=getIntent().getIntExtra("shared_replay",-1);
        Uri file=getIntent().getData();
        if(ReplayShare.shouldOpen(shared,state!=null,state!=null && state.getBoolean("retry_shared"))
                && file!=null && "content".equals(file.getScheme()) && !busy){
            readingShared=true;
            importDocument(shared,file,null);
        }
    }
    private boolean readingShared;
    @Override public Object onRetainNonConfigurationInstance(){return new Retained(this);}
    @Override protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putInt("n",players);b.putInt("index",index);
        b.putBoolean("retry_shared",readingShared);b.putInt("picker_code",pickerCode);
        if(pendingUri!=null && ReplayShare.isReplay(pendingCode)){
            b.putParcelable("pending_document",pendingUri);b.putInt("document_code",pendingCode);
        }
        if(source==null){b.putString("tiles",tiles.getText().toString());b.putString("seen",seen.getText().toString());b.putString("markers",markers.getText().toString());}
    }
}

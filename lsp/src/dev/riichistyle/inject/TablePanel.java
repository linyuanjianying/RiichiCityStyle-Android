package dev.riichistyle.inject;

import android.app.*;
import android.graphics.*;
import android.os.SystemClock;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import dev.riichistyle.inject.TableWindow.Session;
import dev.riichistyle.inject.TurnGate.Kind;
import java.util.Locale;
import dev.riichistyle.inject.ActionPlan.Option;

/** Controls live in the foreground game window. Opening this panel disarms the session. */
final class TablePanel {
    private final Session s;
    private final Activity a;
    private LinearLayout body;
    private CheckBox single,exit;
    private TextView selection;
    private Button start;
    private Spinner timer;
    private static final int[] TIMES={0,5,15,30,60,120};
    private int low,high;
    TablePanel(Session session){s=session;a=s.host;low=s.low;high=s.high;}
    private TextView label(String text){
        TextView v=new TextView(a);v.setText(text);v.setTextSize(14);v.setTextColor(0xffe1f5ee);v.setPadding(0,s.dp(6),0,s.dp(4));body.addView(v);return v;
    }
    private Button button(String text,Runnable run){
        Button b=new Button(a);b.setText(text);b.setAllCaps(false);b.setMinHeight(s.dp(48));b.setOnClickListener(v->run.run());body.addView(b);return b;
    }
    private CheckBox option(String text){
        CheckBox box=new CheckBox(a);box.setText(text);box.setTextColor(Color.WHITE);box.setMinHeight(s.dp(48));body.addView(box);return box;
    }
    private void refreshSelection(){
        ActionPlan plan=new ActionPlan(s.vision,s.draft);
        selection.setText(plan.summary+(s.draft.contains(Option.PLAY)?"\n"+s.vision.readiness():""));
        start.setText(s.draft.isEmpty()?"选择要启动的功能":plan.empty()?"去校准已选功能":single.isChecked()?"单步启动已就绪项":"连续启动已就绪项");
    }
    private void requestStart(){
        if(s.busy){s.tell("正在处理，请稍后再启动");return;}
        if(s.draft.isEmpty()){s.tell("请先勾选要用的功能");return;}
        ActionPlan plan=new ActionPlan(s.vision,s.draft);
        if(plan.empty()){calibrationMenu(true);return;}
        if(exit.isChecked() && timer.getSelectedItemPosition()==0){s.tell("请先选择停止时间");return;}
        s.minutes=TIMES[timer.getSelectedItemPosition()];s.prefs.edit().putInt("minutes",s.minutes).apply();
        launch(false);
    }
    private void calibrationMenu(boolean selectedOnly){
        java.util.List<String> names=new java.util.ArrayList<>();
        java.util.List<Runnable> actions=new java.util.ArrayList<>();
        if(!selectedOnly || s.draft.contains(Option.PLAY)){
            names.add("切牌快速校准 · 一次定格");actions.add(this::quick);
            if(s.vision.draw!=0){names.add("补录手牌 / 只读试算");actions.add(this::learn);}
        }
        for(Option opt:Option.values())if(!selectedOnly || s.draft.contains(opt)){
            for(Kind k:opt.kinds){
                names.add((s.vision.markers.containsKey(k)?"重录":"校准")+" · "+k.title+"双标记");
                actions.add(()->freeze(k));
            }
        }
        final AlertDialog main=s.dialog;
        main.dismiss();
        s.dialog=new AlertDialog.Builder(a).setTitle("在对应练习画面中选一项")
            .setItems(names.toArray(new String[0]),(d,i)->actions.get(i).run())
            .setNegativeButton("返回助手",(d,i)->s.ui.post(()->{if(!s.closed)s.menu();})).show();
    }
    private String delay(){return String.format(Locale.ROOT,"操作延迟  %.1f – %.1f 秒",low/10f,high/10f);}
    private void sliders(){
        TextView title=label(delay());SeekBar min=new SeekBar(a),max=new SeekBar(a);
        for(SeekBar bar:new SeekBar[]{min,max}){
            bar.setMax(50);bar.setProgress(bar==min?low:high);bar.setContentDescription(bar==min?"最小延迟":"最大延迟");
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onStartTrackingTouch(SeekBar b){} public void onStopTrackingTouch(SeekBar b){}
                public void onProgressChanged(SeekBar b,int value,boolean user){
                    if(!user)return;
                    if(b==min){low=value;high=Math.max(high,low);max.setProgress(high);}
                    else{high=value;low=Math.min(low,high);min.setProgress(low);}
                    title.setText(delay());s.low=low;s.high=high;s.prefs.edit().putInt("low",low).putInt("high",high).apply();
                }
            });body.addView(bar,-1,s.dp(42));
        }
    }
    void open(String previous){
        ScrollView scroll=new ScrollView(a);body=new LinearLayout(a);body.setOrientation(LinearLayout.VERTICAL);
        int pad=s.dp(18);body.setPadding(pad,0,pad,pad);scroll.addView(body);
        body.setBackgroundColor(0xff142d2b);
        scroll.setBackgroundColor(0xff142d2b);
        TableVision v=s.vision;
        label("已停止 · "+s.players+" 麻 · "+s.bounds.width()+" × "+s.bounds.height()+" · 已录 "+v.tiles.size()+" 种牌");
        label("限允许自动操作的练习局。可先勾选，未校准的动作不会执行。");
        for(Option opt:Option.values()){
            CheckBox box=option(opt.title+"  ·  "+opt.available(v));
            box.setChecked(s.draft.contains(opt));
            box.setOnCheckedChangeListener((b,on)->{
                if(on)s.draft.add(opt);else s.draft.remove(opt);
                refreshSelection();
            });
        }
        selection=label("");selection.setTextIsSelectable(true);selection.setTextColor(0xffffdf94);
        single=option("单步核对 · 尝试一次即停止");single.setChecked(true);
        single.setOnCheckedChangeListener((b,on)->refreshSelection());
        start=button("启动",this::requestStart);
        button("切牌快速校准 · 一次定格",this::quick);
        button("校准和牌、跳过、结算、下一场或重连",()->calibrationMenu(false));
        if(v.draw!=0)button("补录牌面或只读试算",this::learn);
        button("仅识别 · 模型首选，不操作",()->launch(true));
        label("最近取帧 · "+s.frameReport+"\n上次结果 · "+previous+"\n"+s.attempt).setTextIsSelectable(true);
        label("最近一次手牌建议\n"+s.recommendation).setTextIsSelectable(true);
        TextView model=label(s.modelReport);
        button("自检 Akagi 三麻与四麻模型",()->s.selfTest(model));
        button("当前 "+s.players+" 麻  ·  切换为 "+(7-s.players)+" 麻",()->{
            s.dialog.dismiss();s.players=7-s.players;s.prefs.edit().putInt("players",s.players).apply();s.load();s.menu();
        });
        button("启动诊断 · 查看最近退出",()->{s.dialog.dismiss();s.dialog=ExitHistory.show(a,s.worker);});
        label("开面板、离开前台或失焦即停止。登录和支付页面请保持停止。只支持自动理牌、单击出牌的 14 张门清手牌。");
        sliders();
        TextView level=label("训练随机性  "+s.randomness+" / 10  ·  0 保留模型选择");
        SeekBar variation=new SeekBar(a);variation.setMax(10);variation.setProgress(s.randomness);
        variation.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar bar){} public void onStopTrackingTouch(SeekBar bar){}
            public void onProgressChanged(SeekBar bar,int n,boolean user){
                if(!user)return;s.randomness=n;s.prefs.edit().putInt("randomness",n).apply();
                level.setText("训练随机性  "+n+" / 10  ·  "+n*10+"% 概率随机切牌");
            }
        });body.addView(variation,-1,s.dp(42));
        String[] labels={"不限时","5 分钟","15 分钟","30 分钟","60 分钟","120 分钟"};
        timer=new Spinner(a);timer.setAdapter(new ArrayAdapter<>(a,android.R.layout.simple_spinner_dropdown_item,labels));
        for(int i=0;i<TIMES.length;i++)if(TIMES[i]==s.minutes)timer.setSelection(i);
        label("定时停止  ·  默认只关自动操作");body.addView(timer,-1,s.dp(48));
        exit=option("计时结束时同时关闭前台游戏窗口");
        refreshSelection();
        label("分项校准 · 定格时游戏仍在运行。只保存特征，记录后需重新点启动。");
        button("单独校准第 1、13 张和摸牌位置",()->freeze(null));
        label("特殊动作只作提示，命中后暂停。可将特定弹窗或界面录为禁止操作画面。");
        for(Kind k:Kind.values())button((v.markers.containsKey(k)?"✓ ":"＋ ")+(k.readOnly()?"仅提示 · ":"")+k.title+"双标记",()->freeze(k));
        button("清除这组校准…",()->{
            s.dialog.dismiss();s.dialog=new AlertDialog.Builder(a).setMessage("清除当前版本、人数和分辨率的全部标记和牌面？")
                .setNegativeButton("取消",null).setPositiveButton("清除",(d,i)->{s.vision=new TableVision(v.width);s.save();}).show();
        });
        label("本次前台记录 · 离开后清空\n"+String.join("\n",s.history)).setTextIsSelectable(true);
        s.dialog=new AlertDialog.Builder(a).setTitle("一番街助手  ·  "+ModuleInfo.MODULE_VERSION).setView(scroll).setNegativeButton("关闭",null).show();
    }
    private void afterDismiss(Runnable action){
        final int token=s.epoch;s.dialog.dismiss();
        s.ui.postDelayed(()->{
            if(s.closed || token!=s.epoch)return;
            if(!s.ready() || !s.locate() || token!=s.epoch){s.tell("游戏画面变化，请重新打开助手");return;}
            action.run();
        },350);
    }
    private void launch(boolean preview){
        final TableVision config=s.vision;
        final ActionPlan plan=preview?null:new ActionPlan(config,s.draft);
        afterDismiss(()->{
            if(s.vision!=config || (!preview && plan.empty())){s.tell("配置变化，请重新核对");return;}
            if(!preview && (a.isInMultiWindowMode() || a.isInPictureInPictureMode() || !s.watch())){
                s.halt("无法跟踪触摸或窗口非全屏");s.tell(s.last);return;
            }
            s.epoch++;s.gate.stop();s.running=null;s.preview=preview;
            s.frameReport="等待首次取帧";s.recommendation="本次尚无手牌建议";
            if(!preview){
                plan.arm(s.gate);s.running=plan;
                s.gate.deadline=s.minutes==0?0:SystemClock.elapsedRealtime()+60000L*s.minutes;
                s.single=single.isChecked();s.exitOnTimer=exit.isChecked();
            }
            s.record(preview?"仅识别":s.single?"单步核对":"连续模式");
            s.stop.setVisibility(View.VISIBLE);s.handle.setText(preview?"试读":"运行");s.last=preview?"仅识别":"已启动";
            s.startPolling();
        });
    }
    private void quick(){ freeze(null,true); }
    private void freeze(Kind kind){ freeze(kind,false); }
    private void freeze(Kind kind,boolean quick){
        afterDismiss(()->s.capture(im->{
            String[] steps=quick?new String[]{"第 1 张中心","第 13 张中心","摸牌中心","本家回合独有图案","另一处仅本家回合出现的图案"}:kind==null?new String[]{"第 1 张中心","第 13 张中心","摸牌中心"}:
                new String[]{kind==Kind.DRAW?"本家回合专属图案":kind==Kind.PAUSE?"禁止操作画面特征图案":kind.title+"按钮中心","另一处仅此时出现的固定图案"};
            int[] points=new int[steps.length];int[] index={0};
            FrameLayout stage=new FrameLayout(a);stage.setBackgroundColor(Color.BLACK);
            ImageView view=new ImageView(a);view.setImageBitmap(s.frozen);view.setScaleType(ImageView.ScaleType.FIT_CENTER);
            stage.addView(view,-1,-1);TextView prompt=s.chip("点击"+steps[0]+"  ·  点此取消",0xdd173f38);
            stage.addView(prompt,new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.CENTER_HORIZONTAL));
            prompt.setOnClickListener(b->s.releaseFreeze());
            view.setOnTouchListener((b,e)->{
                if(e.getActionMasked()!=MotionEvent.ACTION_UP || index[0]>=steps.length)return true;
                Matrix inverse=new Matrix();if(!view.getImageMatrix().invert(inverse))return true;
                float[] pos={e.getX(),e.getY()};inverse.mapPoints(pos);
                if(pos[0]<0 || pos[0]>=im.w || pos[1]<0 || pos[1]>=540)return true;
                points[index[0]]=im.point((int)pos[0],(int)pos[1]);index[0]++;
                if(index[0]<steps.length){prompt.setText("点击"+steps[index[0]]+"  ·  点此取消");return true;}
                if(quick){
                    try{
                        TableVision staged=s.vision.quickDraft(im,points);
                        view.setImageDrawable(null);
                        stage.setVisibility(View.INVISIBLE);
                        editHand(im,staged);
                    }catch(IllegalArgumentException invalid){s.tell(invalid.getMessage());s.releaseFreeze();}
                    return true;
                }
                try{
                    if(kind==null)s.vision.layout(points[0],points[1],points[2]);
                    else s.vision.mark(kind,im,points[0],points[1]);
                    s.save();
                }catch(IllegalArgumentException invalid){s.tell(invalid.getMessage());}
                finally{s.releaseFreeze();}
                return true;
            });
            s.overlay.addView(stage,-1,-1);
        }));
    }
    private void learn(){
        afterDismiss(()->s.capture(im->editHand(im,s.vision)));
    }
    private void editHand(TableVision.Image im,TableVision draft){
            try{
                EditText input=new EditText(a);input.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
                String captured=String.join(" ",draft.readHand(im));
                input.setText(captured);input.selectAll();
                LinearLayout group=new LinearLayout(a);group.setOrientation(LinearLayout.VERTICAL);
                ImageView row=new ImageView(a);row.setAdjustViewBounds(true);
                int y=Math.max(0,draft.first/im.w-60);
                row.setImageBitmap(Bitmap.createBitmap(s.frozen,0,y,im.w,Math.min(120,540-y)));
                group.addView(row,-1,-2);group.addView(input,-1,-2);
                TextView result=new TextView(a);result.setTextIsSelectable(true);
                result.setText("试算不会保存牌面或触摸牌桌。点击记录才会保存。");group.addView(result,-1,-2);
                ScrollView scroll=new ScrollView(a);scroll.addView(group);
                AlertDialog dialog=s.dialog=new AlertDialog.Builder(a).setTitle(s.players+" 麻 · 从左到右填 14 张，空格分开")
                    .setMessage("万筒索字用 m p s z，赤五用 0，字牌按东南西北白发中。例 1m 0p 3s 7z，未知用 -。")
                    .setView(scroll).setNegativeButton("取消",null).setNeutralButton("只读试算",null).setPositiveButton("记录",null).show();
                Button trial=dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
                trial.setOnClickListener(b->{
                    if(s.busy){s.tell("正在处理，请稍后");return;}
                    final String text=input.getText().toString();final int count=s.players;
                    final String source=text.equals(captured)?"取帧识别":"手工修正";
                    trial.setEnabled(false);s.busy=true;result.setText("正在试算…");
                    s.worker.execute(()->{
                        String report=dev.riichistyle.manager.HandTrial.evaluate(s.policy,count,text);
                        s.ui.post(()->{
                            s.busy=false;
                            if(s.closed || !dialog.isShowing())return;
                            trial.setEnabled(true);
                            result.setText(text.equals(input.getText().toString())?source+" · "+report:"输入已变化，请重新试算");
                            scroll.post(()->scroll.fullScroll(View.FOCUS_DOWN));
                        });
                    });
                });
                dialog.setOnDismissListener(d->{row.setImageDrawable(null);s.releaseFreeze();});
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(b->{
                    try{
                        if(s.closed || !dialog.isShowing())return;
                        String faces=input.getText().toString().replace('，',' ').replace(',',' ').replace('、',' ').replace('　',' ');
                        draft.learn(im,faces);s.vision=draft;s.save();dialog.dismiss();
                    }
                    catch(IllegalArgumentException invalid){input.setError(invalid.getMessage());}
                });
            }catch(RuntimeException | OutOfMemoryError failure){s.releaseFreeze();s.tell("请重新校准牌位");}
    }
}

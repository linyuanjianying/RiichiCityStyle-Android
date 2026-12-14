package dev.riichistyle.manager;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.*;
import android.widget.*;

/** Displays a user-supplied review. Only presentation preferences survive the service. */
public final class StudyOverlay extends Service {
    private static final String CHANNEL="study_review", STOP="dev.riichistyle.manager.STOP_REVIEW";
    private static final int[] WIDTH={240,300,360,420};
    static final String HIDE_HANDLE="hide_folded_handle";
    private static final String OPACITY_PERCENT="opacity_percent";
    private static boolean hidden;
    static boolean isHidden(){return hidden;}
    static boolean hideHandle(SharedPreferences p){return Boolean.TRUE.equals(p.getAll().get(HIDE_HANDLE));}
    static void bindHandle(Switch control,SharedPreferences p){
        control.setChecked(hideHandle(p));
        control.setOnCheckedChangeListener((v,on)->{
            if(on!=hideHandle(p))p.edit().putBoolean(HIDE_HANDLE,on).apply();
        });
    }
    private Switch hideGrip;
    private SeekBar opacityBar;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private WindowManager windows;
    private WindowManager.LayoutParams params;
    private LinearLayout panel, tools;
    private ScrollView scroll;
    private TextView grip, body, width, opacity, timer, hour, minute, start, cancel, details;
    private final TextView[] tabs=new TextView[4];
    private final ScrollView[] pages=new ScrollView[4];
    private final GradientDrawable background=new GradientDrawable();
    private OverlayState state;
    private int page;
    private OverlayState.Axis horizontal, vertical;
    private Context windowContext;
    private SharedPreferences prefs;
    private int wi, ai;
    private boolean folded, attached;
    // Main thread only. Activity and service run in the same application process.
    private static final OverlayState.Visibility visibility=new OverlayState.Visibility();
    static boolean isShowing(){return visibility.isShowing();}
    static void observe(Runnable observer){visibility.observe(observer);}
    static void removeObserver(Runnable observer){visibility.remove(observer);}
    private static void publish(boolean visible){visibility.publish(visible);}
    static final OverlayState.TimerControl clockControl=new OverlayState.TimerControl();
    private final java.util.List<TextView> steps=new java.util.ArrayList<>();
    private void timerChanged(){
        prefs.edit().putInt("hours",state.hours()).putInt("minutes",state.minutes()).apply();
        refreshClock();
        visibility.changed();
    }

    private static void message(Context c,String text){
        Toast.makeText(c.getApplicationContext(),text,Toast.LENGTH_LONG).show();
    }

    static final String HINTS="show_hints", COLOR_CUTS="color_draw_discards";
    static CharSequence styledReport(String text,boolean highlight,boolean dark){
        if(!highlight || text.isEmpty())return text;
        android.text.SpannableString styled=new android.text.SpannableString(text);
        Review.highlightedCuts(text,index -> styled.setSpan(
                new android.text.style.ForegroundColorSpan(dark?0xFFFFD080:0xFF984100),
                index,index+3,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE));
        return styled;
    }
    static SharedPreferences preferences(Context c){return c.getSharedPreferences("study-window",MODE_PRIVATE);}
    private OverlayState.Report report;
    private Switch hints;
    private int lang;
    private SharedPreferences appearance;
    private final java.util.Map<TextView,OverlayText> captions=new java.util.LinkedHashMap<>();
    private final java.util.Map<View,OverlayText> descriptions=new java.util.LinkedHashMap<>();
    private final SharedPreferences.OnSharedPreferenceChangeListener languageChanged=(p,key)->{
        if(key==null || "language".equals(key))refreshLanguage();
    };
    @Override public void onCreate(){
        super.onCreate();
        appearance=getSharedPreferences("hub",MODE_PRIVATE);
        lang=new ManagerAppearance(this).lang;
        appearance.registerOnSharedPreferenceChangeListener(languageChanged);
    }
    private void caption(TextView view,OverlayText key){
        captions.put(view,key);
        view.setText(key.get(lang));
    }
    private void refreshLanguage(){
        int next=new ManagerAppearance(this).lang;
        if(next==lang)return;
        lang=next;
        if(!attached)return;
        captions.forEach((view,key)->view.setText(key.get(lang)));
        descriptions.forEach((view,key)->view.setContentDescription(key.get(lang)));
        if(report==null)body.setText(OverlayText.EMPTY.get(lang));
        renderTime();
        renderWindowLabels();
        try{foreground();}catch(RuntimeException ignored){/* Keep the active window if notification refresh fails. */}
    }
    private void renderWindowLabels(){
        grip.setText((folded?OverlayText.EXPAND:OverlayText.GRIP).get(lang));
        width.setText(OverlayText.WIDTH.get(lang)+"  "+WIDTH[wi]+" dp");
        opacity.setText(OverlayText.OPACITY.get(lang)+"  "+ai+"%");
    }
    private final SharedPreferences.OnSharedPreferenceChangeListener changes=(p,key)->{
        if((key==null || HIDE_HANDLE.equals(key)) && hideGrip!=null){
            hideGrip.setChecked(hideHandle(p));
            if(attached && folded)layout(true);
        }
        if(COLOR_CUTS.equals(key))renderBody();
        else if(HINTS.equals(key) || key==null)renderReport();
    };
    static final OverlayState.ReportLink reports=new OverlayState.ReportLink();
    private void receiveReport(OverlayState.Report next){
        report=next;
        renderReport();
    }
    private void renderBody(){
        if(body==null)return;
        String text=report==null?OverlayText.EMPTY.get(lang):report.display(prefs.getBoolean(HINTS,true));
        body.setText(styledReport(text,prefs.getBoolean(COLOR_CUTS,false),true));
    }
    private void renderReport(){
        if(hints==null)return;
        hints.setChecked(prefs.getBoolean(HINTS,true));
        renderBody();
        scroll.scrollTo(0,0);
        updateStatus(SystemClock.elapsedRealtime());
    }
    public static void show(Activity activity,String text,String record){
        if(activity.isFinishing() || activity.isDestroyed())return;
        ManagerAppearance ui=new ManagerAppearance(activity);
        if(text==null || text.trim().isEmpty()){
            message(activity,OverlayText.EMPTY.get(ui.lang));return;
        }
        try{
            if(!Settings.canDrawOverlays(activity)){
                ui.dialog(activity).setTitle(OverlayText.PERMIT.get(ui.lang))
                    .setMessage(OverlayText.EXPLAIN.get(ui.lang))
                    .setNegativeButton(ui.t("取消","取消","Cancel","キャンセル"),null).setPositiveButton(OverlayText.SETTINGS.get(ui.lang),(d,i)->{
                        try{
                            activity.startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:"+activity.getPackageName())));
                        }catch(RuntimeException e){
                            message(activity,OverlayText.SPECIAL.get(ui.lang));
                        }
                    }).show();
                return;
            }
            if(record==null || record.trim().isEmpty() || text.length()>16384 || record.length()>16384){
                message(activity,OverlayText.INVALID.get(ui.lang));return;
            }
            activity.startForegroundService(new Intent(activity,StudyOverlay.class)
                    .putExtra("review",text).putExtra("record",record));
        }catch(RuntimeException e){message(activity,OverlayText.FAILED.get(ui.lang));}
    }

    public static void stop(Context context){
        try{context.stopService(new Intent(context,StudyOverlay.class));}
        catch(RuntimeException e){message(context,OverlayText.STOP_HELP.get(new ManagerAppearance(context).lang));}
    }

    private void foreground(){
        NotificationManager manager=getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL,OverlayText.CHANNEL.get(lang),NotificationManager.IMPORTANCE_LOW));
        PendingIntent end=PendingIntent.getService(this,0,new Intent(this,StudyOverlay.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder n=new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.tile)
            .setContentTitle(OverlayText.CHANNEL.get(lang))
            .setContentText((hidden?OverlayText.HIDDEN_NOTICE:OverlayText.NOTIFICATION).get(lang))
            .setContentIntent(end).setOnlyAlertOnce(true).setOngoing(true)
            .addAction(new Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(this,R.drawable.tile),OverlayText.STOP.get(lang),end).build());
        if(Build.VERSION.SDK_INT>=31)n.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if(attached){
            if(manager.areNotificationsEnabled())manager.notify(3791,n.build());
            return;
        }
        if(Build.VERSION.SDK_INT>=34)startForeground(3791,n.build(),ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(3791,n.build());
        if(!manager.areNotificationsEnabled())message(this,OverlayText.NO_NOTIFICATIONS.get(lang));
    }

    @Override public IBinder onBind(Intent intent){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        if(intent==null || STOP.equals(intent.getAction()) || !intent.hasExtra("review")){
            stopSelf();return START_NOT_STICKY;
        }
        try{
            if(!attached)foreground();
            if(!Settings.canDrawOverlays(this))throw new SecurityException();
            if(!attached)build();
            if(state.expired(SystemClock.elapsedRealtime())){stopSelf();return START_NOT_STICKY;}
            report=new OverlayState.Report(intent.getStringExtra("review"),intent.getStringExtra("record"));
            renderReport();
            folded=false;
            showPage(0);
            layout(true);
            reports.attach(state,this::receiveReport);
            if(!attached){windows.addView(panel,params);attached=true;clockControl.attach(state,this::timerChanged);publish(true);}
            else visibility.changed();
            refreshClock();
        }catch(RuntimeException e){fail();}
        return START_NOT_STICKY;
    }

    private void fail(){
        stopSelf();
        message(this,OverlayText.FAILED.get(lang));
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView control(LinearLayout row,int weight,Runnable click){
        TextView v=new TextView(this);
        v.setTextColor(0xFFB2ECE2);v.setGravity(Gravity.CENTER);v.setTextSize(13);
        v.setSingleLine();v.setEllipsize(android.text.TextUtils.TruncateAt.END);v.setOnClickListener(view->click.run());
        row.addView(v,new LinearLayout.LayoutParams(0,dp(48),weight));return v;
    }
    private void build(){
        windowContext=this;
        if(Build.VERSION.SDK_INT>=30){
            android.hardware.display.DisplayManager displays=getSystemService(android.hardware.display.DisplayManager.class);
            Display display=displays.getDisplay(Display.DEFAULT_DISPLAY);
            if(display!=null)windowContext=createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,null);
        }
        windows=windowContext.getSystemService(WindowManager.class);
        prefs=getSharedPreferences("study-window",MODE_PRIVATE);
        wi=OverlayState.clamp(prefs.getInt("width",1),0,WIDTH.length-1);
        java.util.Map<String,?> saved=prefs.getAll();
        ai=OverlayState.opacity(saved.get(OPACITY_PERCENT),saved.get("opacity"));
        state=new OverlayState(prefs.getInt("hours",0),prefs.getInt("minutes",30),
            prefs.getBoolean("right",true),prefs.getInt("vertical",180));
        params=new WindowManager.LayoutParams(dp(300),dp(240),WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_SECURE,PixelFormat.TRANSLUCENT);
        params.gravity=Gravity.TOP|Gravity.LEFT;params.y=dp(90);
        panel=new LinearLayout(this);panel.setOrientation(LinearLayout.VERTICAL);
        background.setCornerRadius(dp(15));panel.setBackground(background);
        panel.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        LinearLayout row=new LinearLayout(this);panel.addView(row);
        grip=control(row,3,()->{folded=!folded;layout(true);});
        grip.setOnTouchListener(new View.OnTouchListener(){
            float x,y;int left,top;boolean moved;
            public boolean onTouch(View v,MotionEvent e){
                int dx=Math.round(e.getRawX()-x),dy=Math.round(e.getRawY()-y);
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        x=e.getRawX();y=e.getRawY();left=params.x;top=params.y;moved=false;break;
                    case MotionEvent.ACTION_MOVE:
                        if(Math.abs(dx)+Math.abs(dy)>dp(6))moved=true;
                        if(moved){params.x=left+dx;params.y=top+dy;layout(false);}break;
                    case MotionEvent.ACTION_UP:
                        if(!moved){v.performClick();break;}
                        state.dock(params.x-horizontal.start,params.y-vertical.start,
                                horizontal.travel(params.width),vertical.travel(params.height));
                        prefs.edit().putBoolean("right",state.right).putInt("vertical",state.vertical).apply();
                        layout(true);break;
                    case MotionEvent.ACTION_CANCEL:layout(true);break;
                }
                return true;
            }
        });
        TextView close=control(row,1,this::stopSelf);caption(close,OverlayText.STOP);close.setTextColor(0xFFFFBDB3);
        tools=row(panel);
        OverlayText[] names={OverlayText.REPORT,OverlayText.CONTROLS,OverlayText.ADJUST,OverlayText.STATUS};
        for(int i=0;i<4;i++){
            final int selected=i;
            tabs[i]=control(tools,1,()->showPage(selected));caption(tabs[i],names[i]);
            pages[i]=new ScrollView(this);
            panel.addView(pages[i],new LinearLayout.LayoutParams(-1,0,1));
        }
        scroll=pages[0];body=label(column(0),"",15);
        LinearLayout controls=column(1);
        hints=new Switch(this);
        caption(hints,OverlayText.HINTS);
        hints.setTextColor(0xFFFFFFFF);
        hints.setMinHeight(dp(48));
        hints.setPadding(dp(14),0,dp(14),0);
        hints.setChecked(prefs.getBoolean(HINTS,true));
        hints.setOnCheckedChangeListener((button,enabled)->{
            if(enabled!=prefs.getBoolean(HINTS,true))prefs.edit().putBoolean(HINTS,enabled).apply();
        });
        controls.addView(hints,-1,-2);
        prefs.registerOnSharedPreferenceChangeListener(changes);
        caption(label(controls,"",13),OverlayText.HINT_HELP);
        caption(label(controls,"",16),OverlayText.TIMER);
        timer=label(controls,"",14);
        hour=stepper(controls,true);minute=stepper(controls,false);
        LinearLayout actions=row(controls);
        start=control(actions,1,()->{
            if(!state.start(SystemClock.elapsedRealtime())){message(this,OverlayText.MINIMUM.get(lang));return;}
            timerChanged();
        });
        cancel=control(actions,1,()->{if(state.cancel(SystemClock.elapsedRealtime(),state.revision()))timerChanged();});caption(cancel,OverlayText.CANCEL_TIMER);
        caption(label(controls,"",13),OverlayText.TIMER_HELP);
        LinearLayout adjust=column(2);
        caption(label(adjust,"",16),OverlayText.APPEARANCE);
        width=control(row(adjust),1,()->{wi=(wi+1)%WIDTH.length;save();});
        opacity=label(adjust,"",14);
        opacityBar=new SeekBar(this);
        opacityBar.setMin(OverlayState.MIN_OPACITY);opacityBar.setMax(OverlayState.MAX_OPACITY);
        opacityBar.setProgress(ai);opacityBar.setMinimumHeight(dp(48));
        descriptions.put(opacityBar,OverlayText.OPACITY);
        opacityBar.setContentDescription(OverlayText.OPACITY.get(lang));
        opacityBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            private boolean dragging;
            public void onStartTrackingTouch(SeekBar bar){dragging=true;}
            public void onProgressChanged(SeekBar bar,int value,boolean user){
                if(!user || ai==value)return;
                ai=value;paintBackground();renderWindowLabels();
                if(!dragging)saveOpacity();
            }
            public void onStopTrackingTouch(SeekBar bar){dragging=false;saveOpacity();}
        });
        adjust.addView(opacityBar,-1,-2);
        hideGrip=new Switch(this);hideGrip.setMinHeight(dp(48));hideGrip.setPadding(dp(14),0,dp(14),0);
        hideGrip.setTextColor(0xFFFFFFFF);caption(hideGrip,OverlayText.HIDE_HANDLE);
        bindHandle(hideGrip,prefs);adjust.addView(hideGrip,-1,-2);
        caption(label(adjust,"",13),OverlayText.HANDLE_HELP);
        caption(control(row(adjust),1,()->{
            wi=1;ai=OverlayState.MAX_OPACITY;opacityBar.setProgress(ai);
            state.right=true;state.vertical=180;hideGrip.setChecked(false);save();
        }),OverlayText.RESET);
        caption(label(adjust,"",13),OverlayText.DRAG_HELP);
        LinearLayout status=column(3);
        caption(label(status,"",16),OverlayText.WINDOW_STATUS);details=label(status,"",15);
        caption(label(status,"",13),OverlayText.REPORT_HELP);
        renderTime();
    }
    private LinearLayout row(LinearLayout parent){
        LinearLayout line=new LinearLayout(this);parent.addView(line,-1,-2);return line;
    }
    private LinearLayout column(int i){
        LinearLayout col=new LinearLayout(this);col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0,0,0,dp(10));pages[i].addView(col);return col;
    }
    private TextView label(LinearLayout col,String text,int size){
        TextView v=new TextView(this);v.setTextSize(size);v.setTextColor(0xFFFFFFFF);
        v.setPadding(dp(14),dp(6),dp(14),dp(6));v.setLineSpacing(dp(3),1f);
        v.setText(text);col.addView(v,-1,-2);return v;
    }
    private TextView stepper(LinearLayout col,boolean hours){
        LinearLayout r=row(col);
        for(int delta:new int[]{-1,1}){
            TextView button=control(r,1,()->adjustTime(hours,delta));
            steps.add(button);
            button.setText(delta<0?"−":"＋");button.setTextSize(19);
            OverlayText action=hours?(delta<0?OverlayText.LESS_H:OverlayText.MORE_H)
                    :(delta<0?OverlayText.LESS_M:OverlayText.MORE_M);
            descriptions.put(button,action);
            button.setContentDescription(action.get(lang));
            button.setOnLongClickListener(v->{adjustTime(hours,delta*(hours?10:5));return true;});
        }
        TextView v=new TextView(this);v.setGravity(Gravity.CENTER);v.setTextColor(0xFFFFFFFF);
        r.addView(v,1,new LinearLayout.LayoutParams(0,dp(48),2));return v;
    }
    private void adjustTime(boolean hours,int delta){
        state.adjust(hours,delta);
        prefs.edit().putInt("hours",state.hours()).putInt("minutes",state.minutes()).apply();renderTime();
    }
    private void renderTime(){
        hour.setText(state.hours()+" "+OverlayText.HOURS.get(lang));
        minute.setText(state.minutes()+" "+OverlayText.MINUTES.get(lang));
        for(TextView step:steps){step.setEnabled(!state.active());step.setAlpha(step.isEnabled()?1f:0.45f);}
        start.setText((state.active()?OverlayText.RUNNING:OverlayText.START).get(lang));
        start.setEnabled(!state.active() && state.duration()>0);start.setAlpha(start.isEnabled()?1f:0.45f);
        cancel.setEnabled(state.active());cancel.setAlpha(cancel.isEnabled()?1f:0.45f);
        updateStatus(SystemClock.elapsedRealtime());
    }
    private void showPage(int index){
        page=index;
        for(int i=0;i<tabs.length;i++){
            tabs[i].setSelected(i==index);
            tabs[i].setBackgroundColor(i==index?0xFF24675F:0x00000000);
            tabs[i].setTextColor(i==index?0xFFFFFFFF:0xFFB2ECE2);
            pages[i].setVisibility(!folded && i==page?View.VISIBLE:View.GONE);
        }
        updateStatus(SystemClock.elapsedRealtime());
    }
    private void paintBackground(){
        background.setColor(OverlayState.backgroundColor(ai));
    }
    private void saveOpacity(){
        prefs.edit().putInt(OPACITY_PERCENT,ai).apply();
    }
    private void save(){
        prefs.edit().putInt("width",wi).putInt(OPACITY_PERCENT,ai).putBoolean("right",state.right)
            .putInt("vertical",state.vertical).apply();layout(true);
    }
    private static int cornerRadius(WindowInsets insets,int position){
        android.view.RoundedCorner corner=insets.getRoundedCorner(position);
        return corner==null?0:corner.getRadius();
    }
    private void measureArea(){
        if(Build.VERSION.SDK_INT<30){
            DisplayMetrics m=getResources().getDisplayMetrics();
            horizontal=new OverlayState.Axis(m.widthPixels,0,0,0,0,dp(4));
            vertical=new OverlayState.Axis(m.heightPixels,0,dp(48),0,0,dp(8));
            return;
        }
        WindowMetrics metrics=windows.getCurrentWindowMetrics();
        WindowInsets insets=metrics.getWindowInsets();
        int fit=WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout();
        params.setFitInsetsTypes(fit);
        params.setFitInsetsIgnoringVisibility(true);
        android.graphics.Insets bars=insets.getInsetsIgnoringVisibility(fit);
        android.graphics.Insets gestures=insets.getInsetsIgnoringVisibility(WindowInsets.Type.systemGestures());
        int top=gestures.top,bottom=gestures.bottom;
        if(Build.VERSION.SDK_INT>=31){
            // Reserving the top and bottom arcs keeps all four corners clear on either dock side.
            top=Math.max(top,Math.max(cornerRadius(insets,android.view.RoundedCorner.POSITION_TOP_LEFT),
                    cornerRadius(insets,android.view.RoundedCorner.POSITION_TOP_RIGHT)));
            bottom=Math.max(bottom,Math.max(cornerRadius(insets,android.view.RoundedCorner.POSITION_BOTTOM_LEFT),
                    cornerRadius(insets,android.view.RoundedCorner.POSITION_BOTTOM_RIGHT)));
        }
        horizontal=new OverlayState.Axis(metrics.getBounds().width(),bars.left,bars.right,gestures.left,gestures.right,dp(4));
        vertical=new OverlayState.Axis(metrics.getBounds().height(),bars.top,bars.bottom,top,bottom,dp(8));
    }
    private void layout(boolean snap){
        if(snap || horizontal==null)measureArea();
        int w=horizontal.length,h=vertical.length;
        params.width=Math.min(w,dp(folded?200:WIDTH[wi]));
        params.height=Math.min(h,folded?dp(48):Math.min(dp(414),Math.max(dp(224),h*3/4)));
        params.x=snap?horizontal.start+(state.right?horizontal.travel(params.width):0):horizontal.constrain(params.x,params.width);
        params.y=snap?vertical.start+state.y(vertical.travel(params.height)):vertical.constrain(params.y,params.height);
        paintBackground();
        if(snap){
            boolean conceal=OverlayState.hidden(folded,hideGrip.isChecked());
            panel.setVisibility(conceal?View.GONE:View.VISIBLE);
            if(conceal)params.flags|=WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            else params.flags&=~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
            if(hidden!=conceal){
                hidden=conceal;
                if(attached){
                    visibility.changed();
                    try{foreground();}catch(RuntimeException ignored){ /* Still recoverable from Assistant. */ }
                }
            }
            renderWindowLabels();
            tools.setVisibility(folded?View.GONE:View.VISIBLE);
            pages[page].setVisibility(folded?View.GONE:View.VISIBLE);
            updateStatus(SystemClock.elapsedRealtime());
        }
        if(attached)try{windows.updateViewLayout(panel,params);}catch(RuntimeException e){fail();}
    }
    private void updateStatus(long now){
        String remaining=OverlayText.remaining(lang,state,now);
        timer.setText(remaining);
        details.setText(remaining+"\n"+OverlayText.DOCK.get(lang)+"  "+(state.right?OverlayText.RIGHT:OverlayText.LEFT).get(lang)
            +"\n"+OverlayText.WIDTH.get(lang)+"  "+Math.round(params.width/getResources().getDisplayMetrics().density)
            +" dp\n"+OverlayText.OPACITY.get(lang)+"  "+ai+"%\n"+OverlayText.LENGTH.get(lang)+"  "+body.length()+" "+OverlayText.CHARS.get(lang));
    }
    private void refreshClock(){
        renderTime();handler.removeCallbacks(tick);tick.run();
    }
    private final Runnable tick=new Runnable(){
        public void run(){
            long now=SystemClock.elapsedRealtime();
            try{
                if(state.expired(now)||!Settings.canDrawOverlays(StudyOverlay.this)){stopSelf();return;}
                if(!folded && (page==1 || page==3))updateStatus(now);
                if(state.active())visibility.changed();
                handler.postDelayed(this,state.active()?1+(state.left(now)-1)%1000:10000L);
            }catch(RuntimeException e){fail();}
        }
    };
    @Override public void onConfigurationChanged(Configuration config){
        super.onConfigurationChanged(config);refreshLanguage();if(attached)layout(true);
    }
    @Override public void onDestroy(){
        handler.removeCallbacks(tick);
        if(appearance!=null)appearance.unregisterOnSharedPreferenceChangeListener(languageChanged);
        if(prefs!=null)prefs.unregisterOnSharedPreferenceChangeListener(changes);
        report=null;
        hidden=false;
        if(hideGrip!=null)hideGrip.setOnCheckedChangeListener(null);
        if(opacityBar!=null)opacityBar.setOnSeekBarChangeListener(null);
        if(hints!=null)hints.setOnCheckedChangeListener(null);
        if(attached)try{windows.removeViewImmediate(panel);}catch(RuntimeException ignored){}finally{attached=false;}
        reports.detach(state);
        clockControl.detach(state);
        publish(false);
        stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();
    }
}

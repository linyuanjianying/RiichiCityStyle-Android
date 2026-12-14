package dev.riichistyle.inject;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.util.AtomicFile;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.Random;
import java.util.concurrent.*;
import dev.riichistyle.manager.TablePolicy;
import dev.riichistyle.inject.TurnGate.Kind;
import dev.riichistyle.inject.TurnGate.Frame;

/** One foreground session per GameMainActivity. No overlay permission or background service. */
final class TableWindow implements Application.ActivityLifecycleCallbacks {
    private static final String GAME="com.happywoods.riichicity.GameMainActivity";
    private final String apk;
    private Session active;
    TableWindow(String apk){this.apk=apk;}
    public void onActivityCreated(Activity a,Bundle b){}
    public void onActivityStarted(Activity a){}
    public void onActivityStopped(Activity a){onActivityPaused(a);}
    public void onActivityDestroyed(Activity a){onActivityPaused(a);}
    public void onActivitySaveInstanceState(Activity a,Bundle b){}
    public void onActivityResumed(Activity a){
        if(!GAME.equals(a.getClass().getName()) || !ModuleEntry.TARGET_PACKAGE.equals(a.getPackageName()))return;
        closeActive();
        if(a.isFinishing() || a.isDestroyed())return;
        try{
            active=new Session(a,apk);
            active.attach();
        }catch(RuntimeException | LinkageError e){
            android.util.Log.e("RiichiInject","assistant attach failed",e);
            closeActive();
        }
    }
    private void closeActive(){
        Session previous=active;
        active=null; // Release ownership before any cleanup that could re-enter the lifecycle.
        if(previous!=null)cleanup("session",previous::close);
    }
    private static void cleanup(String part,Runnable action){
        try{action.run();}
        catch(RuntimeException | LinkageError e){android.util.Log.e("RiichiInject","assistant cleanup: "+part,e);}
    }
    public void onActivityPaused(Activity a){
        if(active!=null && active.host==a)closeActive();
    }
    private static SurfaceView surface(View v){
        if(!v.isShown())return null;
        if(v instanceof SurfaceView && v.getWidth()>=v.getHeight() && v.getHeight()>0
                && ((SurfaceView)v).getHolder().getSurface().isValid())return (SurfaceView)v;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;SurfaceView best=null;
            for(int i=0;i<group.getChildCount();i++){
                SurfaceView child=surface(group.getChildAt(i));
                if(child!=null && (best==null || child.getWidth()*child.getHeight()>best.getWidth()*best.getHeight()))best=child;
            }
            return best;
        }
        return null;
    }
    static final class Session implements ViewTreeObserver.OnWindowFocusChangeListener {
        final Activity host;
        final ViewGroup root;
        final Handler ui=new Handler(Looper.getMainLooper());
        final ExecutorService worker=Executors.newSingleThreadExecutor();
        final TurnGate gate=new TurnGate(new Random());
        final TablePolicy policy;
        final SharedPreferences prefs;
        final FrameLayout overlay;
        final LinearLayout rail;
        final TextView handle,stop;
        final Runnable tick=this::poll;
        final Rect bounds=new Rect();
        final String version;
        TableVision vision;
        SurfaceView game;
        AlertDialog dialog;
        Bitmap frozen;
        boolean closed,busy,preview,editing,single,exitOnTimer;
        int epoch,players,low,high,minutes,randomness;
        Window.Callback original,observer;
        String attempt="尚未尝试";
        final java.util.EnumSet<ActionPlan.Option> draft=java.util.EnumSet.noneOf(ActionPlan.Option.class);
        ActionPlan running;
        String recommendation="尚无手牌推荐";
        String modelReport="游戏内模型尚未自检",frameReport="尚未取帧";
        final Random random=new Random();
        final java.util.ArrayDeque<String> history=new java.util.ArrayDeque<>();
        String last="未启动";
        Session(Activity host,String apk){
            this.host=host;policy=new TablePolicy(apk);
            View content=host.findViewById(android.R.id.content);
            if(!(content instanceof ViewGroup))throw new IllegalStateException("Activity content unavailable");
            root=(ViewGroup)content;
            prefs=host.getSharedPreferences("riichistyle.table.v1",Context.MODE_PRIVATE);
            players=prefs.getInt("players",4)==3?3:4;
            low=Math.min(50,Math.max(0,prefs.getInt("low",20)));
            high=Math.min(50,Math.max(low,prefs.getInt("high",50)));
            minutes=Math.max(0,Math.min(720,prefs.getInt("minutes",30)));
            // Settings survive, permission to operate lasts only for this foreground session.
            randomness=Math.max(0,Math.min(10,prefs.getInt("randomness",0)));
            String code;
            try{code=String.valueOf(host.getPackageManager().getPackageInfo(host.getPackageName(),0).versionCode);}
            catch(Exception missing){code="unknown";}
            version=code;
            overlay=new FrameLayout(host);
            rail=new LinearLayout(host);rail.setOrientation(LinearLayout.VERTICAL);
            handle=chip("助手",0xe617544a);stop=chip("停止",0xf0a53129);
            handle.setOnClickListener(v->menu());stop.setOnClickListener(v->halt("已停止"));
            draggable();
            stop.setVisibility(View.GONE);
            rail.addView(handle);rail.addView(stop);
            rail.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{
                FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)v.getLayoutParams();
                if(overlay.getWidth()==0 || overlay.getHeight()==0)return;
                int x=Math.max(0,Math.min(lp.leftMargin,overlay.getWidth()-v.getWidth()));
                int y=Math.max(0,Math.min(lp.topMargin,overlay.getHeight()-v.getHeight()));
                if(x!=lp.leftMargin || y!=lp.topMargin){lp.leftMargin=x;lp.topMargin=y;v.setLayoutParams(lp);}
            });
            FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(-2,-2,Gravity.CENTER_VERTICAL|Gravity.LEFT);
            p.leftMargin=dp(12);overlay.addView(rail,p);
        }
        int dp(int n){return Math.round(host.getResources().getDisplayMetrics().density*n);}
        TextView chip(String text,int color){
            TextView v=new TextView(host);v.setText(text);v.setTextSize(13);v.setTextColor(Color.WHITE);
            v.setGravity(Gravity.CENTER);v.setPadding(dp(7),dp(4),dp(7),dp(4));v.setMinWidth(dp(48));v.setMinHeight(dp(48));
            v.setBackgroundColor(color);return v;
        }
        void draggable(){
            handle.setOnTouchListener(new View.OnTouchListener(){
                float startX,startY;int left,top;boolean moved;
                public boolean onTouch(View v,MotionEvent e){
                    int action=e.getActionMasked();
                    if(action==MotionEvent.ACTION_DOWN){
                        startX=e.getRawX();startY=e.getRawY();left=rail.getLeft();top=rail.getTop();moved=false;
                    }else if(action==MotionEvent.ACTION_MOVE){
                        int dx=Math.round(e.getRawX()-startX),dy=Math.round(e.getRawY()-startY);
                        if(!moved && Math.abs(dx)+Math.abs(dy)<dp(8))return true;
                        moved=true;
                        FrameLayout.LayoutParams p=(FrameLayout.LayoutParams)rail.getLayoutParams();
                        p.gravity=Gravity.LEFT|Gravity.TOP;
                        p.leftMargin=Math.max(0,Math.min(overlay.getWidth()-rail.getWidth(),left+dx));
                        p.topMargin=Math.max(0,Math.min(overlay.getHeight()-rail.getHeight(),top+dy));
                        rail.setLayoutParams(p);
                    }else if(action==MotionEvent.ACTION_UP && !moved)v.performClick();
                    return true;
                }
            });
        }
        // A transparent overlay misses UP after passing DOWN through to Unity. Observe the window
        // callback while armed and always forward the complete event to its original recipient.
        boolean watch(){
            Window w=host.getWindow();original=w.getCallback();
            if(original==null)return false;
            final Window.Callback delegate=original;
            try{
                observer=(Window.Callback)java.lang.reflect.Proxy.newProxyInstance(Window.Callback.class.getClassLoader(),
                    new Class<?>[]{Window.Callback.class},(proxy,method,args)->{
                        if(!closed && observer==proxy && !synthetic && method.getName().equals("dispatchTouchEvent")){
                            MotionEvent e=(MotionEvent)args[0];int action=e.getActionMasked();
                            if(action==MotionEvent.ACTION_DOWN){epoch++;gate.cancel();}
                            gate.touch(action);
                        }
                        try{return method.invoke(delegate,args);}
                        catch(java.lang.reflect.InvocationTargetException error){throw error.getCause();}
                    });
                w.setCallback(observer);return true;
            }catch(RuntimeException|LinkageError error){observer=null;return false;}
        }
        void unwatch(){
            Window w=host.getWindow();
            if(observer!=null && w.getCallback()==observer)w.setCallback(original);
            original=observer=null;
        }
        void record(String text){
            if(history.size()>=12)history.removeFirst();
            history.addLast(android.text.format.DateFormat.format("HH:mm:ss",System.currentTimeMillis())+"  "+text);
        }
        void attach(){
            root.addView(overlay,new ViewGroup.LayoutParams(-1,-1));
            root.getViewTreeObserver().addOnWindowFocusChangeListener(this);
            stop.setVisibility(gate.armed()?View.VISIBLE:View.GONE);
            handle.setText(gate.armed()?"运行":"助手");
        }
        void startPolling(){
            if(closed || !(preview || gate.armed()))return;
            ui.removeCallbacks(tick);
            ui.post(tick);
        }
        void invalidatePending(){epoch++;gate.cancel();}
        void halt(String why){
            ui.removeCallbacks(tick);
            running=null;invalidatePending();unwatch();gate.stop();preview=single=exitOnTimer=false;last=why;record(why);
            stop.setVisibility(View.GONE);handle.setText("助手");handle.setContentDescription(why);
        }
        public void onWindowFocusChanged(boolean focus){
            if(!focus && (gate.armed() || preview))halt("窗口失焦，已停止");
        }
        void close(){
            if(closed)return;
            closed=true;running=null;epoch++;gate.stop();preview=single=exitOnTimer=false;
            // Partial attachment is possible. A detached view must not prevent worker shutdown.
            cleanup("callbacks",()->ui.removeCallbacksAndMessages(null));
            cleanup("worker",worker::shutdownNow);
            if(observer!=null)cleanup("observer",this::unwatch);
            if(dialog!=null)cleanup("dialog",dialog::dismiss);
            cleanup("focus",()->{
                ViewTreeObserver tree=root.getViewTreeObserver();
                if(tree.isAlive())tree.removeOnWindowFocusChangeListener(this);
            });
            cleanup("overlay",()->{if(overlay.getParent()==root)root.removeView(overlay);});
            cleanup("bitmap",this::releaseFreeze);
        }
        void releaseFreeze(){
            if(editing){overlay.removeAllViews();overlay.addView(rail);editing=false;}
            if(frozen!=null){frozen.recycle();frozen=null;}
        }
        AtomicFile file(){return new AtomicFile(new File(host.getNoBackupFilesDir(),"rc-table-"+version+"-"+players+"-"+bounds.width()+"x"+bounds.height()+".bin"));}
        void load(){
            int w=Math.round(bounds.width()*540f/bounds.height());
            draft.clear();frameReport="此配置尚未取帧";recommendation="尚无手牌推荐";
            vision=null;if(w<540 || w>TableVision.MAX_WIDTH)return;
            try(DataInputStream in=new DataInputStream(new BufferedInputStream(file().openRead()))){vision=TableVision.load(in,w);}
            catch(IOException|RuntimeException invalid){vision=new TableVision(w);}
        }
        void save(){
            AtomicFile dest=file();FileOutputStream stream=null;
            try{
                stream=dest.startWrite();DataOutputStream out=new DataOutputStream(new BufferedOutputStream(stream));
                vision.save(out);out.flush();dest.finishWrite(stream);tell("校准已保存");
            }catch(IOException|RuntimeException error){dest.failWrite(stream);load();tell("保存失败，已重新读取校准");}
        }
        void tell(String message){last=message;Toast.makeText(host,message,Toast.LENGTH_SHORT).show();}
        boolean expired(long now){
            if(!gate.expire(now))return false;
            boolean exit=exitOnTimer && ready();
            halt("计时结束");tell(last);
            if(exit){try{host.finishAndRemoveTask();}catch(RuntimeException denied){tell("已停止，无法关闭游戏窗口");}}
            return true;
        }
        boolean ready(){return !closed && !host.isFinishing() && !host.isDestroyed() && overlay.isAttachedToWindow()
                && host.hasWindowFocus() && !editing && (dialog==null || !dialog.isShowing());}
        boolean locate(){
            SurfaceView s=surface(root);Rect r=new Rect();
            if(s==null || !s.getGlobalVisibleRect(r) || r.width()!=s.getWidth() || r.height()!=s.getHeight()){
                if(game!=null){game=null;vision=null;halt("游戏画面不可见");}return false;
            }
            if(s!=game || !r.equals(bounds)){
                if(game!=null || gate.armed() || preview)halt("画面已变化，请核对校准");
                game=s;bounds.set(r);load();
            }
            return vision!=null;
        }
        void poll(){
            if(closed || !(preview || gate.armed()))return;
            ui.postDelayed(tick,330);
            if(expired(SystemClock.elapsedRealtime()))return;
            if(gate.armed() && host.getWindow().getCallback()!=observer){halt("触摸观察已失效");return;}
            if(!ready() || !locate() || busy || !(preview || gate.armed()))return;
            if(gate.holding)return;
            capture(null);
        }
        void selfTest(TextView label){
            if(busy){tell("正在处理，请稍后");return;}
            busy=true;final int token=epoch;
            label.setText("正在自检两套模型…");
            worker.execute(()->{
                String result;
                try{
                    String[] sample="1m 9m 1p 2p 3p 0p 6p 7p 1s 2s 3s 4z 5z 7z".split(" ");
                    int a=policy.choose(3,sample),b=policy.choose(4,sample);
                    if(a!=13 || b!=11)throw new IOException();
                    result="自检通过 · 三麻切"+TablePolicy.tileName(sample[a])+"，四麻切"+TablePolicy.tileName(sample[b]);
                }catch(Exception|LinkageError|OutOfMemoryError failure){result="游戏内自检失败 · "+failure.getClass().getSimpleName();}
                final String report=result;
                ui.post(()->{busy=false;if(!closed){modelReport=report;record(report);
                    if(token==epoch && label.isAttachedToWindow())label.setText(report);}});
            });
        }
        // Only the single worker accesses this cache. Freeze one choice across repeated frames.
        private String cachedHand;
        private int cachedChoice;
        private int choose(int count,String[] faces,int level,int token)throws Exception{
            String key=token+"/"+count+"/"+level+"/"+String.join(" ",faces);
            if(!key.equals(cachedHand)){
                int choice=policy.choose(count,faces);
                if(choice>=0 && level>0 && random.nextInt(10)<level)choice=random.nextInt(faces.length);
                cachedChoice=choice;cachedHand=key;
            }
            return cachedChoice;
        }
        interface Calibration {void show(TableVision.Image im);}
        void capture(Calibration action){
            if(!ready() || !locate() || busy){if(action!=null)tell("画面未就绪，请重试");return;}
            final int token=epoch;final TableVision template=vision;final int count=players,level=TableVision.trialLevel(preview,randomness);
            final long start=SystemClock.elapsedRealtime();
            final Bitmap bitmap;
            try{bitmap=Bitmap.createBitmap(template.width,540,Bitmap.Config.ARGB_8888);}
            catch(OutOfMemoryError oom){halt("画面内存不足");return;}
            busy=true;
            try{
                PixelCopy.request(game,bitmap,result->{
                    if(token!=epoch || !ready() || !locate() || token!=epoch || result!=PixelCopy.SUCCESS){
                        busy=false;bitmap.recycle();
                        if(token==epoch && !closed)captureFailure(action,"取帧失败 · PixelCopy "+result);
                        return;
                    }
                    int[] rgb;
                    try{rgb=new int[template.width*540];bitmap.getPixels(rgb,0,template.width,0,0,template.width,540);}
                    catch(RuntimeException|OutOfMemoryError error){busy=false;bitmap.recycle();halt("取帧内存或图像异常");return;}
                    frameReport="取帧成功 · "+template.width+" × 540";
                    TableVision.Image image=new TableVision.Image(template.width,rgb);
                    if(action!=null){busy=false;frozen=bitmap;editing=true;action.show(image);return;}
                    bitmap.recycle();
                    worker.execute(()->{
                        try{
                            TableVision.Result frame=template.inspect(image,faces->choose(count,faces,level,token));
                            ui.post(()->finish(token,start,frame));
                        }catch(Exception|LinkageError|OutOfMemoryError failure){
                            ui.post(()->{busy=false;if(token==epoch){halt("模型或画面识别失败");tell(last);}});
                        }
                    });
                },ui);
            }catch(RuntimeException error){busy=false;bitmap.recycle();captureFailure(action,"取帧失败 · "+error.getClass().getSimpleName());}
        }
        void captureFailure(Calibration action,String message){
            gate.cancel();last=frameReport=message;
            if(action!=null)tell(message);
            else{handle.setText("取帧失败");handle.setContentDescription(message);}
        }
        void finish(int token,long start,TableVision.Result r){
            busy=false;
            if(token!=epoch || !ready() || !locate() || token!=epoch)return;
            if(gate.holding || (gate.armed() && host.getWindow().getCallback()!=observer)){gate.cancel();return;}
            long now=SystemClock.elapsedRealtime();
            if(now-start>700){gate.cancel();last=frameReport="画面过期 · "+(now-start)+" ms";handle.setText("画面过期");return;}
            frameReport="成功 · "+(now-start)+" ms · "+r.message;
            if(expired(now))return;
            if(r.frame!=null && r.frame.kind==Kind.DRAW){
                String[] hand=r.frame.key.substring(Kind.DRAW.name().length()+1).split(" ");
                StringBuilder names=new StringBuilder();
                for(String face:hand)names.append(TablePolicy.tileName(face)).append(' ');
                recommendation=r.frame.detail+(preview?" · 模型首选":" · 训练等级 "+randomness)+"\n"+names;
            }
            Frame send=preview || running==null ? null : running.observe(gate,r.frame,r.clear,now,low,high);
            last=preview || r.frame==null?r.message:gate.status;
            handle.setText(r.frame==null?(r.message.startsWith("手动确认")?r.message.replace(" · ","\n"):preview?"试读":"等待"):r.frame.detail.replace(" · ","\n"));handle.setContentDescription(last);
            if(send!=null && !preview && running!=null && running.allows(send.kind) && gate.enabled(send.kind))tap(send);
        }
        // PixelCopy sees the Surface only. Decline touches covered by a sibling Android view.
        boolean covered(int x,int y){
            Rect visible=new Rect();View child=game;
            while(child.getParent() instanceof ViewGroup){
                ViewGroup parent=(ViewGroup)child.getParent();int index=parent.indexOfChild(child);
                for(int i=0;i<parent.getChildCount();i++){
                    View v=parent.getChildAt(i);
                    if(v==overlay || v==child || !v.isShown() || v.getAlpha()==0)continue;
                    if((v.getZ()>child.getZ() || (v.getZ()==child.getZ() && i>index))
                            && v.getGlobalVisibleRect(visible) && visible.contains(x,y))return true;
                }
                child=parent;
            }
            return false;
        }
        void tap(Frame frame){
            float x=(frame.x+.5f)*game.getWidth()/vision.width,y=(frame.y+.5f)*game.getHeight()/540;
            int[] pos=new int[2];game.getLocationOnScreen(pos);x+=pos[0];y+=pos[1];
            Rect area=new Rect();if(rail.getGlobalVisibleRect(area) && area.contains((int)x,(int)y)){halt("按钮与助手重叠");return;}
            if(covered((int)x,(int)y)){halt("操作位置有遮挡，已停止");return;}
            if(!ready() || gate.holding || host.isInMultiWindowMode() || host.isInPictureInPictureMode()
                    || host.getWindow().getCallback()!=observer){halt("窗口状态变化，已停止");return;}
            View decor=host.getWindow().getDecorView();decor.getLocationOnScreen(pos);x-=pos[0];y-=pos[1];
            long t=SystemClock.uptimeMillis();
            MotionEvent down=MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,x,y,0);
            MotionEvent up=MotionEvent.obtain(t,t,MotionEvent.ACTION_UP,x,y,0);
            down.setSource(InputDevice.SOURCE_TOUCHSCREEN);up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try{
                synthetic=true;
                boolean accepted=host.dispatchTouchEvent(down);
                if(!accepted)up.setAction(MotionEvent.ACTION_CANCEL);
                if(!host.dispatchTouchEvent(up) || !accepted){halt("触摸未被接收，已停止");return;}
                attempt=frame.detail+" · 窗口已接收，游戏结果未确认";
                record(attempt);last=attempt;
                if(single)halt("单步结束 · "+attempt);
            }catch(RuntimeException failure){halt("触摸失败，已停止");}
            finally{synthetic=false;down.recycle();up.recycle();}
        }
        boolean synthetic;
        void menu(){
            if(closed || editing)return;
            String previous=last;halt("面板打开，已暂停");
            if(!locate()){dialog=ExitHistory.show(host,worker);return;}
            new TablePanel(this).open(previous);
        }
    }
}

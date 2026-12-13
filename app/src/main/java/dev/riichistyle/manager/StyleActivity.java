package dev.riichistyle.manager;

import android.app.*;
import android.os.*;
import android.content.*;
import android.graphics.*;
import android.graphics.drawable.*;
import android.view.*;
import android.widget.*;
import android.text.*;
import android.net.Uri;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import static android.view.ViewGroup.LayoutParams.*;
import static dev.riichistyle.manager.Wardrobe.*;

public final class StyleActivity extends Activity {
    static final int BG=0xfff5f5f0, INK=0xff143b35, MUTED=0xff506961, TEAL=0xff116756, LIGHT=0xffe2f1e9, GOLD=0xffffdda0, WHITE=Color.WHITE;
    static final int IMPORT=10,EXPORT=11,IMAGE=12,VOICE=13;
    static final ExecutorService IO=Executors.newSingleThreadExecutor();
    Catalog catalog; Wardrobe w; AtomicFile storage; int tab; String mediaKey;
    ScrollView scroll; LinearLayout page; SharedPreferences media;
    int dp(int i){return Math.round(i*getResources().getDisplayMetrics().density);}
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    GradientDrawable bg(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    <T extends View> T add(LinearLayout box,T v,int margin){
        boolean row=box.getOrientation()==LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(row?0:MATCH_PARENT,WRAP_CONTENT,row?1:0);
        if(row && box.getChildCount()>0)lp.leftMargin=dp(6);lp.topMargin=dp(margin);box.addView(v,lp);return v;
    }
    LinearLayout pane(LinearLayout p,int color){
        LinearLayout b=new LinearLayout(this);b.setOrientation(LinearLayout.VERTICAL);b.setPadding(dp(16),dp(14),dp(16),dp(16));b.setBackground(bg(color,20));return add(p,b,12);
    }
    LinearLayout row(LinearLayout p){LinearLayout b=new LinearLayout(this);b.setOrientation(LinearLayout.HORIZONTAL);return add(p,b,0);}
    TextView label(LinearLayout box,String s,int size,int color,int margin,boolean bold){
        TextView t=new TextView(this);t.setText(s);t.setTextColor(color);t.setTextSize(size);t.setLineSpacing(dp(2),1f);if(bold)t.setTypeface(Typeface.DEFAULT_BOLD);return add(box,t,margin);
    }
    TextView action(LinearLayout box,String s,boolean hot,Runnable run){
        TextView t=label(box,s,14,hot?WHITE:TEAL,8,true);t.setPadding(dp(6),dp(10),dp(6),dp(10));t.setMinHeight(dp(48));t.setGravity(Gravity.CENTER);
        t.setBackground(new RippleDrawable(android.content.res.ColorStateList.valueOf(0x30309883),bg(hot?TEAL:LIGHT,12),null));
        t.setOnClickListener(v->run.run());t.setFocusable(true);return t;
    }
    void note(LinearLayout box,String s){label(box,s,13,MUTED,6,false);}
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        if(state!=null){tab=state.getInt("tab");mediaKey=state.getString("mediaKey");}
        media=getSharedPreferences("local-media",MODE_PRIVATE);
        storage=new AtomicFile(new File(getFilesDir(),"wardrobe-v2.txt"));
        try{
            LuaStyle.init(getAssets().open("wardrobe.lua"));
            catalog=new Catalog(getAssets().open("catalog.tsv"));
            if(storage.getBaseFile().exists() || new File(storage.getBaseFile()+".bak").exists()) {
                try(InputStream in=storage.openRead()){w=Wardrobe.decode(catalog,Wardrobe.read(in));}
            }else w=new Wardrobe(catalog);
        }catch(Exception e){new AlertDialog.Builder(this).setTitle("无法读取本地档案").setMessage("已保留原数据。"+e.getMessage()).setCancelable(false).setPositiveButton("关闭",(d,i)->finish()).show();return;}
        scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        scroll.setOnApplyWindowInsetsListener((v,i)->{v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;});
        page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(dp(16),dp(13),dp(16),dp(30));
        scroll.addView(page,new ScrollView.LayoutParams(MATCH_PARENT,WRAP_CONTENT));setContentView(scroll);drawPage(false);
    }
    @Override protected void onSaveInstanceState(Bundle state){state.putInt("tab",tab);state.putString("mediaKey",mediaKey);super.onSaveInstanceState(state);}
    void change(Runnable update){
        String last=w.encode(false);
        try{
            update.run();String data=w.encode(false);Wardrobe.decode(catalog,data);
            FileOutputStream out=storage.startWrite();
            try{out.write(data.getBytes(StandardCharsets.UTF_8));storage.finishWrite(out);}
            catch(Exception ex){storage.failWrite(out);throw ex;}
        }catch(Exception ex){w=Wardrobe.decode(catalog,last);toast("未保存 · "+ex.getMessage());}
        drawPage(true);
    }
    void drawPage(boolean keep){
        int y=keep?scroll.getScrollY():0;page.removeAllViews();Profile p=w.current();Look look=p.now;
        label(page,"RIICHI CITY STYLE    /    04",12,TEAL,6,true).setLetterSpacing(.12f);
        TextView heading=label(page,"一番街装扮管理",25,INK,3,true);
        Drawable icon=getDrawable(R.drawable.tile);icon.setBounds(0,0,dp(34),dp(34));heading.setCompoundDrawables(null,null,icon,null);
        LinearLayout tabs=row(page);String[] names={"角色","装扮","方案","档案"};
        for(int i=0;i<4;i++){int j=i;action(tabs,names[i],tab==i,()->{tab=j;drawPage(false);});}
        LinearLayout hero=pane(page,INK);
        Studio studio=new Studio(this);
        label(hero,w.active+"   /   "+p.activePage,13,0xffbde0d1,0,false);
        label(hero,(p.stars.contains(look.role)?"★  ":"")+look.role,25,WHITE,7,true);
        label(hero,look.skin,17,GOLD,1,true);
        LinearLayout tools=row(hero);
        action(tools,"大厅管理",false,studio::pages);
        action(tools,"搭配预览",false,()->studio.preview(p.now,tab==1));
        if(tab==0) {
            String[] meta=catalog.roles.get(look.role);if(meta!=null)label(hero,meta[2]+"   ·   "+meta[4],13,0xffc1e2d5,6,false);
            character(p,hero);
        }else{
            label(hero,look.items.size()+" 项自选装扮   ·   "+p.plans.size()+" 套方案",13,0xffc1e2d5,6,false);
            if(tab==1)decorations(p);else if(tab==2)plans(p);else accounts();
        }
        note(page,"仅保存在本机，游戏内装扮不会改变。");
        action(page,"客户端状态与文件备份  ›",false,()->startActivity(new Intent(this,MainActivity.class)));
        scroll.post(()->scroll.scrollTo(0,y));
    }
    void character(Profile p,LinearLayout hero){
        String role=p.now.role,skin=p.now.skin,key="S"+role;
        LinearLayout controls=row(hero);
        action(controls,"切换角色",false,()->choose("切换角色", "R",p::select));
        action(controls,p.stars.contains(role)?"取消星标":"☆ 星标",false,()->change(p::star));
        LuaStyle.Display match=LuaStyle.view(p.now);
        label(hero,"对局  /  "+match.role+" · "+match.skin,14,WHITE,10,true);
        action(hero,p.now.matchRole==null?"跟随大厅  ·  设置独立角色":"独立对局  ·  更换角色或恢复跟随",false,()->matchOptions(p));
        LinearLayout skins=pane(page,WHITE);
        List<String> options=p.choices(catalog,key);
        label(skins,"角色造型  ·  "+options.size(),17,INK,0,true);
        for(String s:options)action(skins,(s.equals(skin)?"✓  ":"")+s,s.equals(skin),()->change(()->p.wear(s)));
        note(skins,"大厅与对局选择同一角色时，共用该角色最近穿戴的造型。");
        action(skins,"＋ 添加造型",false,()->custom(key,p::wear));
        LinearLayout previews=pane(page,WHITE);label(previews,"当前造型预览",17,INK,0,true);
        String pv=catalog.link(key,skin,true),news=catalog.link(key,skin,false);
        if(pv!=null)action(previews,"▶ 观看官方预览",true,()->openLink(pv));
        if(news!=null)action(previews,"查看 Steam 公告  ↗",false,()->openLink(news));
        else if(catalog.roles.containsKey(role))action(previews,"查看官网角色页  ↗",false,()->openLink("https://www.mahjong-jp.com/characters"));
        mediaPanel(previews,role,skin);
        LinearLayout more=pane(page,WHITE);label(more,"星标角色  ·  "+p.stars.size(),17,INK,0,true);
        if(p.stars.isEmpty())note(more,"添加星标后可以在这里快速切换。");
        for(String n:p.stars)action(more,"★  "+n,false,()->change(()->p.select(n)));
        action(more,"＋ 添加角色",false,()->custom("R",p::select));
    }
    void choose(String title,String key,Consumer<String> use){
        Profile p=w.current(); List<String> all=p.choices(catalog,key);
        LinearLayout box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setPadding(dp(14),0,dp(14),0);
        EditText filter=add(box,new EditText(this),0);filter.setSingleLine(true);filter.setHint("搜索 · "+all.size()+" 项");
        ListView list=new ListView(this);box.addView(list,new LinearLayout.LayoutParams(MATCH_PARENT,Math.min(dp(380),getResources().getDisplayMetrics().heightPixels/2)));
        List<String> visible=new ArrayList<>();ArrayAdapter<String> adapter=new ArrayAdapter<>(this,android.R.layout.simple_list_item_1,new ArrayList<String>());list.setAdapter(adapter);
        Runnable refresh=()->{
            String q=filter.getText().toString().toLowerCase(Locale.ROOT).trim();adapter.setNotifyOnChange(false);adapter.clear();visible.clear();
            for(String name:all){String[] r=key.equals("R")?catalog.roles.get(name):null;
                if(!(name+(r==null?"":" "+r[2]+" "+r[3])).toLowerCase(Locale.ROOT).contains(q))continue;
                visible.add(name);adapter.add((key.equals("R")&&p.stars.contains(name)?"★  ":"")+name);
            }adapter.notifyDataSetChanged();
        };
        filter.addTextChangedListener(new TextWatcher(){public void onTextChanged(CharSequence s,int a,int b,int c){refresh.run();}public void beforeTextChanged(CharSequence s,int a,int b,int c){} public void afterTextChanged(Editable e){}});refresh.run();
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(title).setView(box).setNegativeButton("取消",null).setPositiveButton("自定义",(d,i)->custom(key,use)).create();
        list.setOnItemClickListener((parent,v,index,id)->{dialog.dismiss();String name=visible.get(index);change(()->use.accept(name));});dialog.show();
    }
    void custom(String key,Consumer<String> apply){
        prompt("添加"+(key.equals("R")?"角色":key.startsWith("S")?"造型":key.substring(1)),"",n->{
            if(key.equals("R") && n.length()>79){toast("角色名最长 79 个字符");return;}
            change(()->{Profile p=w.current();if(!p.choices(catalog,key).contains(n))p.add(key,n);apply.accept(n);});
        });
    }
    void matchOptions(Profile p){
        LuaStyle.Display current=LuaStyle.view(p.now);
        new AlertDialog.Builder(this).setTitle("对局角色 · "+current.role)
            .setItems(new String[]{"跟随大厅角色与造型","选择独立角色","选择对局造型"},(d,i)->{
                if(i==0)change(p::sync);
                if(i==1)choose("对局角色","R",role->p.match(role,p.recent.getOrDefault(role,DEFAULT)));
                if(i==2)choose("对局造型 · "+current.role,"S"+current.role,skin->p.match(current.role,skin));
            }).setNegativeButton("取消",null).show();
    }
    void identity(Profile p,String slot){
        boolean frame=slot.equals("头像框");
        new AlertDialog.Builder(this).setTitle("对局"+slot).setItems(new String[]{"跟随大厅","独立设置"},(d,i)->{
            Consumer<String> set=name->{if(frame)p.now.matchFrame=name;else p.now.matchTitle=name;};
            if(i==0)change(()->set.accept(null));else choose("对局"+slot,"D"+slot,set);
        }).show();
    }
    void decorations(Profile p){
        LuaStyle.Display match=LuaStyle.view(p.now);
        LinearLayout overrides=pane(page,WHITE);label(overrides,"对局身份",17,INK,0,true);
        note(overrides,"头像  /  "+match.head);
        action(overrides,"称号  /  "+match.title+(p.now.matchTitle==null?" · 跟随大厅":" · 独立"),false,()->identity(p,"称号"));
        action(overrides,"头像框  /  "+match.frame+(p.now.matchFrame==null?" · 跟随大厅":" · 独立"),false,()->identity(p,"头像框"));
        Studio studio=new Studio(this);
        String[] names={"身份与大厅","牌桌","特效与音乐"};int[] starts={0,6,12,18};
        for(int i=0;i<3;i++){
            LinearLayout b=pane(page,WHITE);label(b,names[i],17,INK,0,true);
            for(String slot:SLOTS.subList(starts[i],starts[i+1])){
                String val=p.now.items.getOrDefault(slot,"默认");
                TextView row=action(b,slot+"   /   "+val,false,()->choose(slot,"D"+slot,v->{if(v.equals("默认"))p.now.items.remove(slot);else p.now.items.put(slot,v);}));row.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
                String link=catalog.link("D"+slot,val,false);
                if(!val.equals("默认")&&!val.equals(FOLLOW)){
                    LinearLayout links=row(b);
                    boolean bound=media.contains(Studio.artKey(slot,val));
                    action(links,bound?"查看 / 更换素材":slot.endsWith("音乐")?"关联音乐":"关联图片",false,()->studio.material(slot,val));
                    if(link!=null)action(links,"查看公告 ↗",false,()->openLink(link));
                }
                if(slot.equals("头像")&&val.equals(FOLLOW))note(b,p.now.value(slot));
            }
        }
        action(page,"恢复默认装扮",false,()->confirm("清空当前搭配的所有装扮？已保存方案不变。",()->change(()->{p.now.items.clear();p.now.matchFrame=null;p.now.matchTitle=null;})));
    }
    String summary(Look l){LuaStyle.Display m=LuaStyle.view(l);
        StringBuilder t=new StringBuilder("大厅   "+l.role+" · "+l.skin);
        t.append("\n对局   ").append(l.matchRole==null?"跟随大厅":m.role+" · "+m.skin);
        if(l.matchTitle!=null)t.append("\n对局称号   ").append(m.title);
        if(l.matchFrame!=null)t.append("\n对局头像框   ").append(m.frame);
        for(String k:SLOTS)if(l.items.containsKey(k))t.append("\n").append(k).append("   ").append(l.value(k));return t.toString();}
    void plans(Profile p){
        LinearLayout b=pane(page,WHITE);label(b,"当前搭配",17,INK,0,true);note(b,summary(p.now));
        action(b,"保存为方案",true,()->prompt("保存当前方案","",name->{Runnable save=()->change(()->p.save(name));if(p.plans.containsKey(name))confirm("覆盖「"+name+"」？",save);else save.run();}));
        Studio studio=new Studio(this);
        studio.randomPanel(b);
        action(b,"其他随机方式",false,()->new AlertDialog.Builder(this).setTitle("随机搭配范围").setItems(new String[]{"全部角色与造型","星标角色与造型","全部角色、造型和装扮","星标角色、造型和装扮","随机选用已保存方案"},(d,i)->change(()->{
            Random r=new Random();if(i==4){if(p.plans.isEmpty())throw new IllegalArgumentException("请先保存一套方案");p.apply(new ArrayList<>(p.plans.keySet()).get(r.nextInt(p.plans.size())));}else p.shuffle(catalog,r,i%2==1,i>=2);
        })).show());
        for(String name:p.plans.keySet()){
            LinearLayout box=pane(page,WHITE);label(box,name,17,INK,0,true);note(box,summary(p.plans.get(name)));
            LinearLayout main=row(box);
            action(main,"选用 / 局部",true,()->studio.apply(name));
            action(main,"预览",false,()->studio.preview(p.plans.get(name),false));
            LinearLayout buttons=row(box);
            action(buttons,"重命名",false,()->prompt("方案名称",name,n->change(()->{if(n.equals(name))return;if(p.plans.containsKey(n))throw new IllegalArgumentException("方案重名");p.plans.put(n,p.plans.remove(name));})));
            action(buttons,"删除",false,()->confirm("删除方案「"+name+"」？",()->change(()->p.plans.remove(name))));
        }
    }
    void prompt(String title,String initial,Consumer<String> done){
        EditText e=new EditText(this);e.setSingleLine(true);e.setHint("输入名称");e.setText(initial);e.selectAll();
        AlertDialog d=new AlertDialog.Builder(this).setTitle(title).setView(e).setNegativeButton("取消",null).setPositiveButton("确认",null).create();
        d.show();d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{String n=e.getText().toString().trim();if(!valid(n)){e.setError("请输入 1–80 个字符");return;}d.dismiss();done.accept(n);});
    }
    void confirm(String message,Runnable done){new AlertDialog.Builder(this).setMessage(message).setPositiveButton("确认",(d,i)->done.run()).setNegativeButton("取消",null).show();}
    void accounts(){
        LinearLayout b=pane(page,WHITE);label(b,"本地档案",17,INK,0,true);note(b,"可用昵称区分不同账号。星标、最近造型、装扮和方案分别保存，无需登录。");
        for(String name:w.profiles.keySet())action(b,(name.equals(w.active)?"✓  ":"")+name,name.equals(w.active),()->change(()->w.active=name));
        action(b,"＋ 新建档案",false,()->prompt("新建本地档案","",n->change(()->w.create(n,new Profile()))));
        action(b,"重命名当前档案",false,()->prompt("档案名",w.active,n->change(()->{if(n.equals(w.active))return;Profile p=w.profiles.remove(w.active);w.create(n,p);})));
        if(w.profiles.size()>1)action(b,"删除当前档案",false,()->confirm("删除「"+w.active+"」和其中的所有方案？",()->change(()->{w.profiles.remove(w.active);w.active=w.profiles.keySet().iterator().next();})));
        LinearLayout data=pane(page,WHITE);label(data,"配置备份",17,INK,0,true);
        note(data,"导出当前档案和全部方案。本机素材关联按造型或装扮名称共享，文件和授权不会导出。导入会创建新档案。");
        action(data,"导出当前档案",true,()->picker(EXPORT,"application/octet-stream"));
        action(data,"导入档案",false,()->picker(IMPORT,"*/*"));
        LinearLayout about=pane(page,WHITE);label(about,"目录来源",17,INK,0,true);
        note(about,"角色来自一番街官网。造型与装扮摘自 Steam 公开公告，保留英文原名，未覆盖全部内容。可在选择时添加自定义条目。视频和公告在外部应用打开。");
        action(about,"一番街官方新闻  ↗",false,()->openLink("https://store.steampowered.com/news/app/1954420"));
    }
    void openLink(String url){try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));}catch(RuntimeException ex){toast("没有可用的浏览器或播放器");}}
    void picker(int code,String type){
        Intent intent=new Intent(code==EXPORT?Intent.ACTION_CREATE_DOCUMENT:Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type);
        if(code==EXPORT)intent.putExtra(Intent.EXTRA_TITLE,"RiichiStyle-"+System.currentTimeMillis()+".rcs");
        if(code==IMAGE || code==VOICE)intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION|Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try{startActivityForResult(intent,code);}catch(ActivityNotFoundException e){toast("请启用系统文件选择器");}
    }
    void release(String prev){
        if(prev==null||media.getAll().containsValue(prev)||prev.equals(getSharedPreferences("manager",MODE_PRIVATE).getString("source",null)))return;
        try{getContentResolver().releasePersistableUriPermission(Uri.parse(prev),Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(RuntimeException ignored){}
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null||data.getData()==null||w==null)return;
        Uri uri=data.getData();if(!"content".equals(uri.getScheme())){toast("请选择系统文档");return;}
        if(request==IMAGE||request==VOICE){
            if(mediaKey==null)return;
            try{getContentResolver().takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION);}catch(SecurityException e){toast("当前文件仅临时可读，重启后可能需要重新关联");}
            String old=media.getString(mediaKey,null);media.edit().putString(mediaKey,uri.toString()).apply();release(old);drawPage(true);return;
        }
        final String content=w.encode(true);
        IO.execute(()->{
            try{
                if(request==EXPORT){
                    try(OutputStream out=getContentResolver().openOutputStream(uri,"wt")){if(out==null)throw new IOException("无法写入");out.write(content.getBytes(StandardCharsets.UTF_8));}
                    runOnUiThread(()->toast("当前档案已导出"));
                }else if(request==IMPORT){
                    Wardrobe incoming;
                    try(InputStream in=getContentResolver().openInputStream(uri)){incoming=Wardrobe.decode(catalog,Wardrobe.read(in));}
                    if(incoming.profiles.size()!=1)throw new IOException("请选择单个档案");
                    runOnUiThread(()->{if(!isDestroyed()&&!isFinishing()){
                        String name=incoming.active;
                        if(w.profiles.containsKey(name)){
                            int end=Math.min(67,name.length());if(Character.isHighSurrogate(name.charAt(end-1)))end--;
                            String base=name.substring(0,end);int suffix=1;
                            do{name=base+" (导入"+(suffix++)+")";}while(w.profiles.containsKey(name));
                        }
                        prompt("另存为新档案 · "+incoming.current().plans.size()+" 套方案",name,n->change(()->w.create(n,incoming.current())));
                    }});
                }
            }catch(Exception ex){runOnUiThread(()->toast("操作未完成 · "+ex.getMessage()));}
        });
    }
    void mediaPanel(LinearLayout box,String role,String skin){
        String id=role+"\t"+skin;String pic=media.getString("P"+id,null),voice=media.getString("V"+id,null);
        if(pic!=null){
            ImageView image=add(box,new ImageView(this),10);image.setAdjustViewBounds(true);image.setMaxHeight(dp(350));image.setScaleType(ImageView.ScaleType.FIT_CENTER);image.setContentDescription(role+" · "+skin);
            IO.execute(()->{
                try{
                    Uri uri=Uri.parse(pic);BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
                    try(InputStream in=getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(in,null,o);}
                    if(o.outWidth<=0||o.outHeight<=0)throw new IOException();
                    o.inJustDecodeBounds=false;o.inSampleSize=1;
                    while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>1600)o.inSampleSize*=2;
                    Bitmap bitmap;try(InputStream in=getContentResolver().openInputStream(uri)){bitmap=BitmapFactory.decodeStream(in,null,o);}
                    if(bitmap==null)throw new IOException();runOnUiThread(()->{if(image.isAttachedToWindow())image.setImageBitmap(bitmap);});
                }catch(Exception e){runOnUiThread(()->{if(image.isAttachedToWindow())toast("无法读取，请重新关联图片");});}
            });
        }
        if(voice!=null)action(box,"▶ 播放本地语音",true,()->{
            try{startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(voice),"audio/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}catch(RuntimeException e){toast("请检查音频授权和播放器");}
        });
        LinearLayout controls=row(box);
        action(controls,pic==null?"关联图片":"更换图片",false,()->{mediaKey="P"+id;picker(IMAGE,"image/*");});
        action(controls,voice==null?"关联语音":"更换语音",false,()->{mediaKey="V"+id;picker(VOICE,"audio/*");});
        if(pic!=null||voice!=null)action(box,"取消媒体关联",false,()->confirm("取消本机所有档案中此造型的图片和语音关联？原文件会保留。",()->{
            media.edit().remove("P"+id).remove("V"+id).apply();release(pic);release(voice);drawPage(true);
        }));
        note(box,"可关联本机图片和语音。官方公告及视频由外部应用打开。");
    }
}

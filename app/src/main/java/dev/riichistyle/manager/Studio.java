package dev.riichistyle.manager;

import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.*;
import android.net.Uri;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import static dev.riichistyle.manager.Wardrobe.*;
import static dev.riichistyle.manager.StyleActivity.*;
import static android.view.ViewGroup.LayoutParams.*;

/** The profile is resolved on every redraw, including after a failed edit. */
final class Studio {
    final StyleActivity a;
    final Profile p;
    Studio(StyleActivity a){this.a=a;p=a.w.current();}
    void pages(){
        List<String> entries=new ArrayList<>(p.pages.keySet());
        List<String> rows=new ArrayList<>();
        for(String name:entries){
            Look l=p.pages.get(name);
            boolean selected=l==null;
            if(selected)l=p.now;
            rows.add((selected?"✓  ":"")+name+"\n"+l.role+" · "+l.skin);
        }
        rows.add("＋ 复制为新大厅");rows.add("重命名当前大厅");
        if(entries.size()>1)rows.add("删除当前大厅");
        new AlertDialog.Builder(a).setTitle("切换大厅").setItems(rows.toArray(new String[0]),(d,i)->{
            int offset=i-entries.size();
            if(offset<0)a.change(()->p.switchPage(entries.get(i)));
            if(offset==0)a.prompt("新大厅名称","",n->a.change(()->p.createPage(n)));
            if(offset==1)a.prompt("重命名大厅",p.activePage,n->a.change(()->p.renamePage(n)));
            if(offset==2)a.confirm("删除「"+p.activePage+"」？已保存的方案会保留。",()->a.change(p::removePage));
        }).setNegativeButton("关闭",null).show();
    }
    void apply(String name){
        String[] labels={"整套选用","大厅角色、造型、背景和音乐","仅大厅角色与造型","仅对局角色、称号和头像框","身份与表情（含对局称号和头像框）","仅牌桌六项","仅特效与对局音乐","全部装扮，保留双方角色"};
        String[] parts={"all","page","portrait","matchOnly","identity","table","effects","gear"};
        new AlertDialog.Builder(a).setTitle("选用范围 · "+name).setItems(labels,(d,i)->a.change(()->{
            if(i==0)p.apply(name);else p.part(name,parts[i]);
        })).setNegativeButton("取消",null).show();
    }
    String poolTitle(String key){
        switch(key){case "R":return "大厅角色";case "M":return "独立对局角色";case "T":return "独立对局称号";case "F":return "独立对局头像框";}
        return key.startsWith("S")?key.substring(1)+" · 造型":key.substring(1);
    }
    void pools(){
        Set<String> groups=new LinkedHashSet<>(Arrays.asList("R","S"+p.now.role,"M","T","F"));
        for(String key:p.pools.keySet())if(key.startsWith("S"))groups.add(key);
        for(String slot:SLOTS)groups.add("D"+slot);
        List<String> keys=new ArrayList<>(groups);String[] rows=new String[keys.size()];
        for(int i=0;i<rows.length;i++){
            String key=keys.get(i);int n=p.pools.getOrDefault(key,Collections.emptySet()).size();
            rows[i]=poolTitle(key)+(n==0?"":"    ·    已选 "+n);
        }
        new AlertDialog.Builder(a).setTitle("随机池 · 未选项保持原样").setItems(rows,(d,i)->pool(keys.get(i)))
            .setNegativeButton("关闭",null).setNeutralButton("清空全部",(d,i)->a.confirm("清空当前档案的所有随机候选？",()->a.change(p.pools::clear))).show();
    }
    void pool(String key){
        List<String> choices=p.choices(a.catalog,Profile.poolSource(key));
        Set<String> selected=new LinkedHashSet<>(p.pools.getOrDefault(key,Collections.emptySet()));
        boolean[] marked=new boolean[choices.size()];for(int i=0;i<marked.length;i++)marked[i]=selected.contains(choices.get(i));
        AlertDialog dialog=new AlertDialog.Builder(a).setTitle(poolTitle(key))
            .setMultiChoiceItems(choices.toArray(new String[0]),marked,(d,i,yes)->{
                if(yes)selected.add(choices.get(i));else selected.remove(choices.get(i));
            }).setPositiveButton("保存",(d,i)->a.change(()->p.setPool(key,selected)))
            .setNeutralButton("全选 / 清空",null).setNegativeButton("取消",null).show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            boolean enable=selected.size()!=choices.size();selected.clear();if(enable)selected.addAll(choices);
            for(int i=0;i<choices.size();i++)dialog.getListView().setItemChecked(i,enable);
        });
    }
    void randomPanel(LinearLayout box){
        LinearLayout row=a.row(box);
        a.action(row,"随机池 · "+p.pools.size(),false,this::pools);
        a.action(row,"抽取搭配",true,()->{
            if(p.pools.isEmpty()){pools();return;}
            a.change(()->p.roll(new Random()));
        });
        a.note(box,"只抽取已勾选的候选。造型按大厅角色分组，多选时优先换成另一项。");
    }
    static String artKey(String slot,String name){return "ART\t"+slot+"\t"+name;}
    void bind(String key,boolean audio){a.mediaKey=key;a.picker(audio?VOICE:IMAGE,audio?"audio/*":"image/*");}
    void play(String path){
        try{a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(path),"audio/*").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));}
        catch(RuntimeException ex){a.toast("请检查音频授权和播放器");}
    }
    void material(String slot,String name){
        String key=artKey(slot,name),path=a.media.getString(key,null);
        boolean audio=slot.endsWith("音乐");
        if(path==null){bind(key,audio);return;}
        new AlertDialog.Builder(a).setTitle(slot+" · "+name).setItems(new String[]{audio?"播放音乐":"查看图片","更换素材","取消关联"},(d,i)->{
            if(i==0){if(audio)play(path);else{
                ImageView pic=new ImageView(a);pic.setAdjustViewBounds(true);pic.setScaleType(ImageView.ScaleType.FIT_CENTER);
                new AlertDialog.Builder(a).setView(pic).setNegativeButton("关闭",null).show();load(pic,path);
            }}
            if(i==1)bind(key,audio);
            if(i==2)a.confirm("移除本机各档案共用的此项关联？原文件将保留。",()->{a.media.edit().remove(key).apply();a.release(path);a.drawPage(true);});
        }).setNegativeButton("返回",null).show();
    }
    void load(ImageView target,String path){
        if(path==null)return;
        IO.execute(()->{
            try{
                Uri uri=Uri.parse(path);BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
                try(InputStream in=a.getContentResolver().openInputStream(uri)){BitmapFactory.decodeStream(in,null,o);}
                if(o.outWidth<=0||o.outHeight<=0)throw new IOException();
                o.inJustDecodeBounds=false;o.inSampleSize=1;
                while(Math.max(o.outWidth,o.outHeight)/o.inSampleSize>1280)o.inSampleSize*=2;
                Bitmap image;try(InputStream in=a.getContentResolver().openInputStream(uri)){image=BitmapFactory.decodeStream(in,null,o);}
                if(image==null)throw new IOException();
                a.runOnUiThread(()->{if(target.isAttachedToWindow())target.setImageBitmap(image);});
            }catch(Exception e){a.runOnUiThread(()->{if(target.isAttachedToWindow())a.toast("预览文件不可读，请重新关联");});}
        });
    }
    void layer(FrameLayout stage,String path,boolean fill,int gravity,int width,int height){
        if(path==null)return;
        ImageView image=new ImageView(a);image.setScaleType(fill?ImageView.ScaleType.CENTER_CROP:ImageView.ScaleType.FIT_CENTER);
        stage.addView(image,new FrameLayout.LayoutParams(width,height,gravity));load(image,path);
    }
    void preview(Look look,boolean table){
        LuaStyle.Display m=LuaStyle.view(look);
        String role=table?m.role:look.role,skin=table?m.skin:look.skin;
        Uri portrait=PortraitActivity.image(a,role,skin);
        String pic=portrait==null?a.media.getString("P"+role+"\t"+skin,null):portrait.toString();
        String backdrop=table?"桌布":"大厅背景";
        String back=a.media.getString(artKey(backdrop,look.value(backdrop)),null);
        ScrollView scroll=new ScrollView(a);LinearLayout root=new LinearLayout(a);root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(a.dp(14),0,a.dp(14),a.dp(16));scroll.addView(root);
        FrameLayout stage=new FrameLayout(a);stage.setBackground(a.bg(INK,16));stage.setClipToOutline(true);
        root.addView(stage,new LinearLayout.LayoutParams(MATCH_PARENT,a.dp(260)));
        layer(stage,back,true,Gravity.CENTER,MATCH_PARENT,MATCH_PARENT);
        if(pic!=null){
            layer(stage,pic,false,Gravity.TOP|Gravity.CENTER_HORIZONTAL,MATCH_PARENT,a.dp(table?170:260));
            if(portrait!=null){
                View image=stage.getChildAt(stage.getChildCount()-1);
                android.content.SharedPreferences p=PortraitActivity.prefs(a);
                String id=portrait.getPath();
                float scale=p.getInt("缩放"+id,100)/100f;
                image.setScaleX(scale);image.setScaleY(scale);
                image.setTranslationX((p.getInt("水平"+id,100)-100)*3);
                image.setTranslationY((p.getInt("垂直"+id,100)-100)*3);
            }
        }
        else{
            TextView title=new TextView(a);title.setGravity(Gravity.CENTER);title.setText(role+"\n"+skin);title.setTextSize(19);title.setTextColor(WHITE);title.setShadowLayer(5,0,2,Color.BLACK);
            stage.addView(title,new FrameLayout.LayoutParams(MATCH_PARENT,a.dp(table?170:260)));
        }
        if(table){
            LinearLayout tiles=new LinearLayout(a);tiles.setGravity(Gravity.CENTER);
            stage.addView(tiles,new FrameLayout.LayoutParams(MATCH_PARENT,a.dp(82),Gravity.BOTTOM));
            String tileBack=a.media.getString(artKey("牌背",look.value("牌背")),null);
            String tileFace=a.media.getString(artKey("牌面",look.value("牌面")),null);
            String[] faces={"東","南","西","北","中","發"};
            for(int i=0;i<8;i++){
                boolean face=i>0&&i<7;String path=face?tileFace:tileBack;
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,a.dp(44),1);lp.setMargins(a.dp(2),0,a.dp(2),0);
                View tile;
                if(path==null){TextView v=new TextView(a);v.setText(face?faces[i-1]:"◇");v.setTextSize(17);v.setGravity(Gravity.CENTER);v.setTextColor(i==5?0xffb6322a:INK);tile=v;}
                else{ImageView v=new ImageView(a);v.setScaleType(ImageView.ScaleType.CENTER_CROP);load(v,path);tile=v;}
                tile.setBackground(a.bg(face?0xfffff9e8:GOLD,5));tile.setClipToOutline(true);tiles.addView(tile,lp);
            }
        }
        a.label(root,role+" · "+skin,17,INK,12,true);
        a.note(root,"头像  "+m.head+"\n称号  "+(table?m.title:look.value("称号"))+"\n头像框  "+(table?m.frame:look.value("头像框")));
        for(String slot:SLOTS.subList(table?6:3,table?18:6)){
            String name=look.value(slot);String path=a.media.getString(artKey(slot,name),null);
            if(path!=null&&slot.endsWith("音乐"))a.action(root,"▶  "+slot+" · "+name,false,()->play(path));
            else a.note(root,slot+"   "+name);
        }
        String voice=a.media.getString("V"+role+"\t"+skin,null);
        if(voice!=null)a.action(root,"▶  播放角色语音",false,()->play(voice));
        a.note(root,"本地示意图。角色页可关联立绘，装扮页可关联背景、桌布、牌图和音乐。未关联时显示名称或示意牌。");
        new AlertDialog.Builder(a).setTitle(table?"牌桌预览":"大厅预览").setView(scroll)
            .setPositiveButton(table?"看大厅":"看牌桌",(d,i)->preview(look,!table)).setNegativeButton("关闭",null).show();
    }
}

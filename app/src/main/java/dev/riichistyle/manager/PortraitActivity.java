package dev.riichistyle.manager;

import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.graphics.*;
import android.net.Uri;
import android.os.Bundle;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;
import android.widget.*;
import java.io.*;
import java.util.*;

public final class PortraitActivity extends Activity {
    private static final String ANY="全部造型", PAUSE="restore";
    private static final String[] SCENE_NAMES={"大厅","宿舍","宿舍预览","房间","对局","结算"};
    private static final String[] SLIDERS={"水平","垂直","缩放"};
    SharedPreferences db;
    Wardrobe.Catalog catalog;
    String target;
    LinearLayout page;

    static SharedPreferences prefs(Context c){return c.getSharedPreferences("portrait-v1",0);}
    static String slot(String role,String skin){return role+" · "+skin;}
    public static Uri image(Context context,String role,String skin){
        SharedPreferences p=prefs(context);
        if(!p.getBoolean(PAUSE,false)) for(String s:new String[]{skin,ANY}){
            String id=p.getString("on:"+slot(role,s),null);
            if(id!=null && new File(id).isFile()) return Uri.fromFile(new File(id));
        }
        return null;
    }
    protected void onCreate(Bundle b){
        super.onCreate(b);
        db=prefs(this);
        try{catalog=new Wardrobe.Catalog(getAssets().open("catalog.tsv"));}
        catch(IOException e){note("目录读取失败");finish();return;}
        target=b==null?null:b.getString("target");
        if(b!=null)pendingPicker=PortraitPack.Picker.restore(b.getInt("pendingRequest",0),
                b.getString("pendingBinding"),b.getString("pendingImage"),b.getString("pendingName"),b.getString("pendingDestination"));
        if(b!=null){query=b.getString("query","");selectedOnly=b.getBoolean("selectedOnly");roleFilter=b.getString("roleFilter");}
        render();
    }
    private String query="", roleFilter;
    private static final int REPLACE_PNG=PortraitPack.Picker.REPLACE;
    private PortraitPack.Picker pendingPicker;
    private boolean selectedOnly;
    @Override public void onBackPressed(){
        if(roleFilter!=null){roleFilter=null;render();}
        else super.onBackPressed();
    }
    private PortraitPack.Listing listing;
    private final java.util.concurrent.ThreadPoolExecutor thumbnails=new java.util.concurrent.ThreadPoolExecutor(
            1,1,15,java.util.concurrent.TimeUnit.SECONDS,new java.util.concurrent.LinkedBlockingQueue<>(),
            r->new Thread(r,"PortraitCards"));
    private volatile int cardGeneration;
    @Override protected void onDestroy(){
        cardGeneration++;
        thumbnails.shutdownNow();
        super.onDestroy();
    }
    private void cardImage(Button card,List<String> paths){
        if(paths.isEmpty())return;
        final int generation=cardGeneration;
        final int side=Math.max(1,Math.round(56*getResources().getDisplayMetrics().density));
        thumbnails.execute(()->{
            for(String path:paths){
                if(cardGeneration!=generation || Thread.currentThread().isInterrupted())return;
                try{
                    Bitmap bitmap=load(path,Math.min(192,side));
                    runOnUiThread(()->{
                        if(cardGeneration!=generation || isDestroyed() || isFinishing()){
                            bitmap.recycle();return;
                        }
                        android.graphics.drawable.BitmapDrawable icon=new android.graphics.drawable.BitmapDrawable(getResources(),bitmap);
                        int w=bitmap.getWidth(),h=bitmap.getHeight(),max=Math.max(w,h);
                        icon.setBounds(0,0,Math.max(1,side*w/max),Math.max(1,side*h/max));
                        card.setCompoundDrawables(null,icon,null,null);
                    });
                    return;
                }catch(IOException|RuntimeException unreadable){ /* Try the next visible image. */ }
                catch(OutOfMemoryError exhausted){return;}
            }
        });
    }
    protected void onSaveInstanceState(Bundle b){
        super.onSaveInstanceState(b);b.putString("target",target);
        b.putString("query",query);b.putBoolean("selectedOnly",selectedOnly);b.putString("roleFilter",roleFilter);
        if(pendingPicker!=null){
            b.putInt("pendingRequest",pendingPicker.request);
            b.putString("pendingImage",pendingPicker.image);
            b.putString("pendingBinding",pendingPicker.binding);
            b.putString("pendingName",pendingPicker.name);
            b.putString("pendingDestination",pendingPicker.destination);
        }
    }
    private void filters(){
        LinearLayout form=box();
        EditText term=new EditText(this);term.setSingleLine();term.setHint("角色、造型、模组名或源 ID");
        term.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(96)});
        term.setText(query);term.setSelection(term.length());form.addView(term);
        CheckBox only=new CheckBox(this);only.setText("只看已选图片");only.setChecked(selectedOnly);form.addView(only);
        new AlertDialog.Builder(this).setTitle("筛选已导入的图片").setView(form)
            .setNegativeButton("取消",null).setNeutralButton("清除筛选",(d,i)->{query="";selectedOnly=false;render();})
            .setPositiveButton("应用",(d,i)->{query=term.getText().toString().trim();selectedOnly=only.isChecked();render();}).show();
    }
    private void batch(PortraitPack.Listing shown){
        new AlertDialog.Builder(this).setTitle("仅管理当前结果 · "+shown.slots.size()+" 张")
            .setItems(new String[]{"各造型补选一张，保留已有选择","停用结果中的已选图片","仅补选源配置 enabled=1 的图片"},(d,mode)->{
                if(shown!=listing || isFinishing() || isDestroyed())return;
                Map<String,String> changes=shown.changes(db.getAll(),mode,id->new File(id).isFile());
                SharedPreferences.Editor edit=db.edit();
                for(Map.Entry<String,String> change:changes.entrySet()){
                    if(change.getValue()==null)edit.remove(change.getKey());
                    else edit.putString(change.getKey(),change.getValue());
                }
                edit.apply();note("已修改 "+changes.size()+" 个目标");render();
            }).setNegativeButton("取消",null).show();
    }
    void note(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    LinearLayout box(){
        LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);
        int d=(int)(16*getResources().getDisplayMetrics().density);v.setPadding(d,d,d,d);return v;
    }
    void action(String s,Runnable task){
        Button b=new Button(this);b.setAllCaps(false);b.setText(s);b.setOnClickListener(v->task.run());page.addView(b);
    }
    String get(String key){return db.getString(key,"");}
    void choose(String id){
        String[] roles=catalog.roles.keySet().toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("选择角色").setItems(roles,(d,i)->chooseSkin(roles[i],id)).show();
    }
    private void chooseSkin(String role,String id){
        List<String> skins=new ArrayList<>(Arrays.asList(ANY,Wardrobe.DEFAULT));
        skins.addAll(catalog.group("S"+role).keySet());
        PortraitPack.Listing shown=listing;
        new AlertDialog.Builder(this).setTitle(role).setItems(skins.toArray(new String[0]),(a,j)->{
            String key=slot(role,skins.get(j));
            if(id==null)target=key;
            else {
                String old=get(id);
                if(shown!=listing || !old.equals(shown.slots.get(id)) ||
                        !Objects.equals(shown.selections.get(old),db.getString("on:"+old,null))){
                    note("图片绑定已变化，请重新选择");render();return;
                }
                SharedPreferences.Editor e=db.edit().putString(id,key);
                if(get("on:"+old).equals(id))e.remove("on:"+old);
                e.apply();
            }
            if(roleFilter!=null)roleFilter=role;
            render();
        }).show();
    }
    void render(){
        ScrollView scroll=new ScrollView(this);scroll.setFitsSystemWindows(true);page=box();scroll.addView(page);setContentView(scroll);
        boolean pause=db.getBoolean(PAUSE,false);
        TextView title=new TextView(this);title.setTextSize(19);
        title.setText("个人立绘  /  "+(pause?"已恢复原图":"本地预览")+"\n整包绑定到所选目标，源 ID 仅供参考。默认停用，点击条目管理。");page.addView(title);
        if(roleFilter!=null && (target==null || !target.startsWith(roleFilter+" · ")))target=null;
        if(roleFilter==null || catalog.roles.containsKey(roleFilter)){
            action("导入目标  ·  "+(target==null?"请选择造型":target),this::chooseTarget);
            action("＋ 导入图片包",this::importPack);
        }
        renderListing(pause);
    }
    private void chooseTarget(){
        if(roleFilter==null)choose(null);else chooseSkin(roleFilter,null);
    }
    private void importPack(){
        if(target==null){chooseTarget();return;}
        String binding=target;
        new AlertDialog.Builder(this).setItems(new String[]{"PNG","ZIP（支持 mod.ini）","文件夹（支持 mod.ini）"},(d,i)->{
            if(i==0)namePortrait(null,binding);
            else pickPortrait(10+i,binding,null,null);
        }).show();
    }
    private void namePortrait(String id,String binding){
        String previous=id==null?"":get("name"+id);
        EditText input=new EditText(this);input.setSingleLine();input.setHint("模组名，最多 96 个字符");
        input.setText(previous);input.selectAll();
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(id==null?"新建 PNG 模组":"修改模组名")
            .setMessage(binding).setView(input).setNegativeButton("取消",null)
            .setPositiveButton(id==null?"选择 PNG":"保存",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view->{
            String name;
            try{name=PortraitPack.displayName(input.getText().toString());}
            catch(IOException invalid){input.setError("请输入 1–96 个字符，不能含控制符");return;}
            dialog.dismiss();
            if(id==null)pickPortrait(10,binding,null,name);
            else if(binding.equals(get(id)) && previous.equals(get("name"+id))){
                db.edit().putString("name"+id,name).apply();render();
            }else {note("模组已变化，请重新选择");render();}
        });
    }
    private void pickPortrait(int code,String binding,String id,String name){pickPortrait(code,binding,id,name,null);}
    private void pickPortrait(int code,String binding,String id,String name,String destination){
        if(pendingPicker!=null)return;
        if(code==PortraitPack.Picker.REPLACE && destination==null)destination=id;
        PortraitPack.Picker picker=PortraitPack.Picker.restore(code,binding,id,name,destination);
        if(picker==null){note("请重新选择图片和导入目标");return;}
        boolean tree=code==PortraitPack.Picker.TREE;
        Intent pick=new Intent(tree?Intent.ACTION_OPEN_DOCUMENT_TREE:Intent.ACTION_OPEN_DOCUMENT);
        if(!tree)pick.setType(code==PortraitPack.Picker.ZIP?"*/*":"image/png").addCategory(Intent.CATEGORY_OPENABLE);
        pendingPicker=picker;
        try{startActivityForResult(pick,picker.request);}
        catch(ActivityNotFoundException|SecurityException e){
            pendingPicker=null;note("无法打开文件选择器");
        }
    }
    private void renderListing(boolean pause){
        action(pause?"恢复替换":"暂时恢复原图",()->{db.edit().putBoolean(PAUSE,!pause).apply();render();});
        if(roleFilter!=null)action("‹ 返回角色列表  ·  "+roleFilter,()->{roleFilter=null;render();});
        cardGeneration++;
        thumbnails.getQueue().clear();
        final Map<String,?> values=db.getAll();
        final PortraitPack.Listing shown=listing=new PortraitPack.Listing(values,query,selectedOnly,roleFilter,catalog.roles);
        action("搜索与筛选 · "+(query.isEmpty()?"全部关键词":query)+(selectedOnly?" · 只看已选":""),this::filters);
        TextView summary=new TextView(this);
        summary.setText("显示 "+shown.slots.size()+" / "+shown.total+" 张 · 结果中已选 "+shown.selected+" 张");
        page.addView(summary);
        if(!shown.slots.isEmpty())action("批量管理当前结果 · "+shown.slots.size()+" 张",()->batch(shown));
        if(roleFilter!=null){
            for(String id:shown.slots.keySet())portraitRow(shown,id);
            if(!shown.slots.isEmpty())return;
        }else{
            List<String> roles=shown.roles(catalog.roles.keySet(),query,selectedOnly);
            if(!roles.isEmpty()){
                int width=getResources().getConfiguration().screenWidthDp;
                int columns=width>=880?4:width>=600?3:2;
                LinearLayout row=null;
                for(int index=0;index<roles.size();index++){
                    if(index%columns==0){
                        row=new LinearLayout(this);row.setWeightSum(columns);page.addView(row,-1,-2);
                    }
                    String role=roles.get(index);
                    List<String> matches=shown.groups.getOrDefault(role,Collections.emptyList());
                    int count=0;
                    for(String id:matches)if(id.equals(shown.selections.get(shown.slots.get(id))))count++;
                    String styles=catalog.roles.containsKey(role)?(1+catalog.group("S"+role).size())+" 个造型":"旧绑定";
                    Button card=new Button(this);card.setAllCaps(false);
                    String ids=shown.sourceIds(role);
                    card.setText(role+"\n"+styles+" · 导入 "+shown.imported(role)
                            +"\n匹配 "+matches.size()+" · 已选 "+count+(ids.isEmpty()?"":"\n源 ID "+ids));
                    cardImage(card,shown.thumbnails(role,values));
                    card.setOnClickListener(v->{roleFilter=role;render();});
                    row.addView(card,new LinearLayout.LayoutParams(0,-1,1));
                }
                return;
            }
        }
        if(!query.isEmpty() || selectedOnly)action("没有匹配图片，清除筛选",()->{query="";selectedOnly=false;render();});
        else {TextView empty=new TextView(this);empty.setText("该角色尚未导入图片");page.addView(empty);}
    }
    private void portraitRow(PortraitPack.Listing shown,String id){
        String binding=shown.slots.get(id),key="on:"+binding;
        Object previous=shown.selections.get(binding);
        boolean on=id.equals(previous);
        String name=get("name"+id)+get("source"+id);
        String small=get("small"+id),big=get("big"+id);
        List<String> items=new ArrayList<>();
        items.add(on?"停用":"启用并取代同目标选择");
        items.add("立绘微调与头像预览");items.add("重新绑定并停用");
        items.add("编辑场景布局 · "+get("scene"+id));
        final int renameIndex=items.size();items.add("修改模组名");
        final int portraitIndex=items.size();items.add("替换主立绘 PNG");
        final int smallIndex=small.isEmpty()?-1:items.size();
        if(smallIndex>=0)items.add("替换小头像 PNG");
        final int bigIndex=big.isEmpty()?-1:items.size();
        if(bigIndex>=0)items.add("替换大头像 PNG");
        action((on?"● 已选  ":"○  ")+binding+"\n"+name,()->new AlertDialog.Builder(this).setTitle(name)
            .setItems(items.toArray(new String[0]),(d,i)->{
                String expected=i==smallIndex?small:i==bigIndex?big:null;
                String current=i==smallIndex?get("small"+id):i==bigIndex?get("big"+id):null;
                if(shown!=listing || !binding.equals(get(id)) || !Objects.equals(previous,db.getString(key,null))
                        || expected!=null && !expected.equals(current)){
                    note("图片选择已变化，请重新选择");render();return;
                }
                if(i==renameIndex)namePortrait(id,binding);
                else if(i==portraitIndex)new AlertDialog.Builder(this).setTitle("替换主立绘 PNG")
                    .setMessage(binding+"\n"+name+"\n\n验证通过后将替换管理器保存的主立绘。保留启用状态、头像、图集和布局。请自行保留原始文件。")
                    .setNegativeButton("取消",null).setPositiveButton("选择新图片",(dialog,which)->pickPortrait(REPLACE_PNG,binding,id,null)).show();
                else if(i==smallIndex || i==bigIndex){
                    boolean large=i==bigIndex;String avatar=large?big:small;
                    new AlertDialog.Builder(this).setTitle(large?"替换大头像 PNG":"替换小头像 PNG")
                        .setMessage(binding+"\n\n只为当前条目创建并使用一份新的私有头像副本，不修改主立绘、其他条目的引用或原头像文件。请自行保留原图。")
                        .setNegativeButton("取消",null).setPositiveButton("选择新图片",(dialog,which)->
                            pickPortrait(large?PortraitPack.Picker.BIG:PortraitPack.Picker.SMALL,binding,id,null,avatar)).show();
                }else if(i==2)choose(id);
                else if(i==3)new AlertDialog.Builder(this).setTitle("选择场景用于工作室预览").setItems(SCENE_NAMES,(dialog,index)->layout(id,index)).show();
                else if(i==1)preview(id);
                else {
                    if(on)db.edit().remove(key).apply();
                    else if(new File(id).isFile())db.edit().putString(key,id).apply();
                    else note("图片文件不可用，已保留原选择");
                    render();
                }
            }).show());
    }
    static void project(SharedPreferences.Editor e,String id,int scene,Map<String,String> values)throws IOException {
        for(int i=0;i<SLIDERS.length;i++){
            String key=PortraitPack.SCENES[scene]+"_"+PortraitPack.FIELDS[i];
            int projected=PortraitPack.studio(values.getOrDefault(key,""),i==2);
            e.putInt(SLIDERS[i]+id,projected);
        }
        e.putString("scene"+id,SCENE_NAMES[scene]);
    }
    void layout(String id,int scene){
        LinearLayout panel=box();ScrollView scroll=new ScrollView(this);scroll.addView(panel);
        TextView help=new TextView(this);
        help.setText("留空恢复默认。坐标 ±100000，高度大于 0 且不超过 100000。\n工作室仅预览所选场景，保存会覆盖微调。高度 900 约为 100%，预览限 1–200%、偏移 ±300 像素。");
        panel.addView(help);
        EditText[] inputs=new EditText[3];
        String prefix=PortraitPack.SCENES[scene]+"_";
        for(int i=0;i<inputs.length;i++){
            String key=prefix+PortraitPack.FIELDS[i];
            TextView label=new TextView(this);label.setText(key);panel.addView(label);
            EditText input=new EditText(this);input.setSingleLine();input.setHint(i==2?"自动":"0");
            input.setText(get(key+id));inputs[i]=input;panel.addView(input);
        }
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle(SCENE_NAMES[scene]+" · 场景布局").setView(scroll)
            .setNegativeButton("取消",null).setPositiveButton("保存并预览",null).show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button->{
            Map<String,String> values=new HashMap<>();SharedPreferences.Editor e=db.edit();
            for(int i=0;i<inputs.length;i++){
                String key=prefix+PortraitPack.FIELDS[i],value=inputs[i].getText().toString().trim();
                values.put(key,value);e.putString(key+id,value);
            }
            try{project(e,id,scene,values);}
            catch(IOException invalid){note("请检查坐标和高度范围");return;}
            e.apply();dialog.dismiss();render();preview(id);
        });
    }
    static Bitmap load(String path,int size)throws IOException {
        BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(path,o);o.inJustDecodeBounds=false;o.inSampleSize=1;
        while(Math.max(o.outWidth,o.outHeight)>size*o.inSampleSize)o.inSampleSize*=2;
        Bitmap b=BitmapFactory.decodeFile(path,o);PortraitPack.check(b!=null);return b;
    }
    private void atlasPicker(LinearLayout panel,String id){
        List<String> labels=new ArrayList<>(),paths=new ArrayList<>();
        for(int layer=1;layer<=32;layer++){
            String path=get("atlas"+layer+id);
            if(path.isEmpty())continue;
            labels.add("第 "+layer+" 层 · "+get("atlasName"+layer+id));
            paths.add(path);
        }
        if(paths.isEmpty())return;
        Button open=new Button(this);open.setAllCaps(false);open.setText("查看 Spine 原始图集 · "+paths.size()+" 层");
        open.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("选择图集层（静态预览）")
            .setItems(labels.toArray(new String[0]),(dialog,index)->{
                ImageView image=new ImageView(this);image.setAdjustViewBounds(true);
                image.setMaxHeight(getResources().getDisplayMetrics().heightPixels*2/3);
                image.setContentDescription(labels.get(index));
                AlertDialog viewer=new AlertDialog.Builder(this).setTitle(labels.get(index))
                    .setView(image).setPositiveButton("关闭",null).show();
                viewer.setOnDismissListener(d->image.setImageDrawable(null));
                new Thread(()->{
                    try{
                        Bitmap bitmap=load(paths.get(index),1024);
                        runOnUiThread(()->{
                            if(isFinishing() || isDestroyed() || !viewer.isShowing())bitmap.recycle();
                            else image.setImageBitmap(bitmap);
                        });
                    }catch(IOException|RuntimeException|OutOfMemoryError error){
                        runOnUiThread(()->{
                            if(isFinishing() || isDestroyed() || !viewer.isShowing())return;
                            viewer.dismiss();note("无法读取该层图集");
                        });
                    }
                },"PortraitAtlas").start();
            }).setNegativeButton("取消",null).show());
        panel.addView(open,-1,-2);
    }
    void preview(String id){
        LinearLayout panel=box();ScrollView scroll=new ScrollView(this);scroll.addView(panel);
        atlasPicker(panel,id);
        try{
            ImageView v=new ImageView(this);v.setImageBitmap(load(id,768));
            FrameLayout stage=new FrameLayout(this);stage.addView(v,-1,-1);panel.addView(stage,-1,getResources().getDisplayMetrics().heightPixels/3);
            LinearLayout heads=new LinearLayout(this);panel.addView(heads);
            for(String key:new String[]{"small","big"}){
                String path=get(key+id);if(path.isEmpty())continue;
                ImageView h=new ImageView(this);h.setImageBitmap(load(path,256));int side=key.equals("small")?100:180;heads.addView(h,side,side);
            }
            SharedPreferences.Editor e=db.edit();
            for(String label:new String[]{"缩放","水平","垂直"}){
                TextView t=new TextView(this);t.setText(label);panel.addView(t);
                SeekBar bar=new SeekBar(this);panel.addView(bar);bar.setMax(200);
                if(label.equals("缩放"))bar.setMin(1);
                bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                    public void onStartTrackingTouch(SeekBar s){}
                    public void onStopTrackingTouch(SeekBar s){}
                    public void onProgressChanged(SeekBar s,int n,boolean user){
                        if(label.equals("缩放")){v.setScaleX(n/100f);v.setScaleY(n/100f);}
                        else if(label.equals("水平"))v.setTranslationX((n-100)*3);else v.setTranslationY((n-100)*3);
                        e.putInt(label+id,n);
                    }
                });
                int initial=db.getInt(label+id,100);bar.setProgress(100);bar.setProgress(initial);
            }
            new AlertDialog.Builder(this).setView(scroll).setPositiveButton("保存预览布局",(d,i)->e.apply()).setNegativeButton("取消",null).show();
        }catch(IOException|OutOfMemoryError ex){note("无法显示图片");}
    }
    void tree(PortraitPack pack,Uri tree,String folder,String prefix)throws IOException {
        ContentResolver r=getContentResolver();
        Uri children=DocumentsContract.buildChildDocumentsUriUsingTree(tree,folder);
        try(Cursor c=r.query(children,new String[]{Document.COLUMN_DOCUMENT_ID,Document.COLUMN_DISPLAY_NAME,Document.COLUMN_MIME_TYPE},null,null,null)){
            PortraitPack.check(c!=null);
            while(c.moveToNext()){
                String id=c.getString(0),path=prefix+PortraitPack.part(c.getString(1));
                boolean directory=Document.MIME_TYPE_DIR.equals(c.getString(2));
                String key=pack.register(path,directory);
                if(directory)tree(pack,tree,id,path+"/");
                else if(PortraitPack.accepts(key))try(InputStream in=r.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree,id))){pack.add(key,in,-1);}
            }
        }
    }
    private static final PortraitPack.Replacements replacements=new PortraitPack.Replacements();
    protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        PortraitPack.Picker picker=pendingPicker;
        if(picker==null || !picker.matches(code))return;
        pendingPicker=null;
        if(result!=RESULT_OK || data==null || data.getData()==null)return;
        boolean avatarRequest=code==PortraitPack.Picker.SMALL || code==PortraitPack.Picker.BIG;
        String binding=picker.binding,replace=avatarRequest?picker.destination:picker.image,name=picker.name;
        String replacementKey=picker.replacementKey();
        Uri uri=data.getData();
        ClipData clip=data.getClipData();
        if(!"content".equals(uri.getScheme()) || uri.getAuthority()==null || uri.getAuthority().isEmpty()
                || (clip!=null && (clip.getItemCount()!=1 || !uri.equals(clip.getItemAt(0).getUri())))){
            note("请先选择导入目标并使用系统文件选择器");return;
        }
        final Object ticket=replace==null?null:replacements.begin(replacementKey);
        note("正在检查并复制图片…");
        new Thread(()->{
            PortraitPack pack=null;
            try{
                pack=new PortraitPack(getFilesDir());
                if(code==12)tree(pack,uri,DocumentsContract.getTreeDocumentId(uri),"");
                else try(InputStream in=getContentResolver().openInputStream(uri)){
                    if(code==11)pack.zip(in);else pack.add("custom.png",in,-1);
                }
                List<String> keys=pack.portraits();
                for(File f:pack.files.values())load(f.getPath(),256).recycle();
                if(replace!=null){
                    final PortraitPack staged=pack;
                    final boolean avatar=avatarRequest;
                    runOnUiThread(()->{
                        boolean keepStaged=false;
                        try{
                            if(!replacements.finish(replacementKey,ticket) || isDestroyed() || isFinishing())return;
                            Map<String,?> values=db.getAll();
                            if(!picker.targetMatches(values)){
                                note("角色、造型或头像目标已变化，已取消替换");return;
                            }
                            if(avatar)keepStaged=staged.replaceAvatar(picker,values,
                                    (key,path)->db.edit().putString(key,path).commit());
                            else staged.replacePortrait(new File(replace));
                        }catch(PortraitPack.RollbackFailed failure){
                            keepStaged=true;
                            AuditActivity.record(this,"PORTRAIT","REPLACE_FAILED",true);
                            note("保存和回滚均未确认，已保留两份图片，请重新打开页面核对");return;
                        }catch(IOException|RuntimeException failure){
                            AuditActivity.record(this,"PORTRAIT","REPLACE_FAILED",true);
                            note("替换失败，已保留原图片");return;
                        }finally{if(!keepStaged)staged.discard();}
                        AuditActivity.record(this,"PORTRAIT",avatar?"AVATAR_REPLACE_OK":"REPLACE_OK",false);
                        note(avatar?"已为当前条目替换头像":"已替换主立绘");render();
                    });
                    pack=null;
                    return;
                }
                SharedPreferences.Editor e=db.edit();
                for(String path:keys){
                    String id=pack.files.get(path).getPath();
                    String label=name==null?path+" · "+pack.root.getName().substring(9,13):PortraitPack.displayName(name);
                    e.putString(id,binding).putString("name"+id,label);
                    PortraitPack.Config config=pack.config(path);
                    if(config!=null){
                        e.putString("source"+id,"\n源 ID "+config.character+" / "+config.skin+" · enabled="+(config.enabled?1:0));
                        e.putBoolean("sourceOn"+id,config.enabled);
                        for(Map.Entry<String,String> field:config.layout.entrySet())e.putString(field.getKey()+id,field.getValue());
                        project(e,id,0,config.layout);
                    }
                    for(Map.Entry<Integer,String> layer:pack.layers(path).entrySet()){
                        String atlas=layer.getValue();
                        e.putString("atlas"+layer.getKey()+id,pack.files.get(atlas).getPath());
                        e.putString("atlasName"+layer.getKey()+id,atlas.substring(atlas.lastIndexOf('/')+1));
                    }
                    File s=pack.avatar(path,false),b=pack.avatar(path,true);
                    if(s!=null)e.putString("small"+id,s.getPath());
                    if(b!=null)e.putString("big"+id,b.getPath());
                }
                e.apply();pack=null;
                AuditActivity.record(this,"PORTRAIT","IMPORT_OK",false);
                runOnUiThread(()->{if(!isDestroyed()){note("已导入 "+keys.size()+" 张");render();}});
            }catch(Exception|OutOfMemoryError ex){
                if(replace!=null){
                    runOnUiThread(()->{
                        if(!replacements.finish(replacementKey,ticket))return;
                        AuditActivity.record(this,"PORTRAIT","REPLACE_FAILED",true);
                        if(!isDestroyed() && !isFinishing() && picker.targetMatches(db.getAll()))
                            note("新图片无法读取或未通过 PNG 校验，已保留原图片");
                    });
                    return;
                }
                AuditActivity.record(this,"PORTRAIT","IMPORT_FAILED",true);
                String reason=ex.getMessage();
                String detail=reason!=null && (reason.startsWith("mod.ini") || reason.startsWith("Spine 图集")
                        || "同一模组的 Spine 层有多张图集".equals(reason) || "未找到静态 PNG 立绘".equals(reason))
                        ?reason:"请检查 mod.ini、PNG、路径和大小限制";
                runOnUiThread(()->{if(!isDestroyed())note("导入失败，"+detail);});
            }finally{if(pack!=null)pack.discard();}
        }).start();
    }
}

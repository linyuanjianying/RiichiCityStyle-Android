package dev.riichistyle.manager;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;

/** JVM-only regression tests. Compile together with PortraitPack.java. */
public final class PortraitTest {
    private interface Attempt {void run()throws IOException;}
    private static void rejects(Attempt attempt)throws IOException{
        try{attempt.run();throw new AssertionError("expected IOException");}catch(IOException expected){}
    }
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    private static byte[] text(String s){return s.getBytes(StandardCharsets.UTF_8);}
    private static ByteArrayInputStream input(byte[] b){return new ByteArrayInputStream(b);}
    private static void add(PortraitPack p,String path,byte[] value)throws IOException{
        p.add(p.register(path),input(value),-1);
    }
    private static byte[] zip(Charset charset,Map<String,byte[]> entries)throws IOException{
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        try(ZipOutputStream z=new ZipOutputStream(out,charset)){
            for(Map.Entry<String,byte[]> item:entries.entrySet()){
                z.putNextEntry(new ZipEntry(item.getKey()));z.write(item.getValue());z.closeEntry();
            }
        }
        return out.toByteArray();
    }
    private static void config()throws IOException{
        String source="\ufeff# comment\r\n ; comment\n character = 123\nskin=9001\nenabled=0\nimage=Art/立绘.PNG\n";
        for(String scene:PortraitPack.SCENES)source+=scene+"_x=-100000\n"+scene+"_y=+2.5e1\n"+scene+"_height=.5\n";
        PortraitPack.Config c=PortraitPack.parse(text(source));
        check(c.character==123 && c.skin==9001 && !c.enabled && c.image.equals("art/立绘.png"));
        check(c.layout.size()==18 && c.layout.get("dorm_preview_height").equals(".5"));
        c=PortraitPack.parse(text("character_id=7"));
        check(c.enabled && c.skin==0 && c.image.equals("custom.png") && c.layout.isEmpty());
        check(PortraitPack.studio("",true)==100 && PortraitPack.studio("900",true)==100);
        check(PortraitPack.studio("-15",false)==95 && PortraitPack.studio("100000",false)==200);
        check(PortraitPack.studio("0.1",true)==1 && PortraitPack.studio("-100000",false)==0);
        for(String bad:new String[]{"", "character=0", "character=-3", "character_id=12345678901", "skin=0"})
            rejects(()->PortraitPack.parse(text(bad)));
        for(String bad:new String[]{"character_id=2","CHARACTER=1","skin_id=7\nskin=7","skin=-1","enabled=2",
                "enabled=1\nenabled=0","image=","image=../custom.png","image=/a.png","image=C:\\a.png","image=spine/test.png",
                "image=小头像.png","image=a.jpg","lobby_scale=2","match_y=Infinity","room_x=NaN","dorm_preview_x=0x1p0",
                "ending_height=0","room_height=-1","lobby_x=100001","dorm_y=1e900","lobby_x=1\nlobby_x=1","foo","foo=2","#\0"})
            rejects(()->PortraitPack.parse(text("character=1\n"+bad)));
        rejects(()->PortraitPack.parse(new byte[]{(byte)0xff}));
        rejects(()->PortraitPack.parse(new byte[65537]));
    }
    private static void folder(File tmp,byte[] png)throws IOException{
        PortraitPack p=new PortraitPack(tmp);
        try{
            p.register("A",true);
            add(p,"A/Art/Hero.PNG",png);add(p,"a/SmallHead.png",png);add(p,"a/小头像.png",png);
            add(p,"A/大头像.png",png);add(p,"A/preview.png",png);
            add(p,"a/spine/layer32/model-top.png",png);add(p,"A/Spine/Layer1/Model_1.PNG",png);
            add(p,"b/spine/layer1/model_1.png",png);
            add(p,"A/MOD.INI",text("character=7\nimage=art/hero.png\nmatch_x=7"));
            add(p,"b/custom.png",png);add(p,"b/bighead.png",png);add(p,"b/大头像.png",png);
            String hero="a/art/hero.png";
            check(p.portraits().equals(Arrays.asList(hero,"b/custom.png")));
            check(p.config(hero).layout.get("match_x").equals("7") && p.config("b/custom.png")==null);
            check(new ArrayList<>(p.layers(hero).keySet()).equals(Arrays.asList(1,32)));
            check(p.layers(hero).get(1).equals("a/spine/layer1/model_1.png"));
            check(p.layers("b/custom.png").get(1).equals("b/spine/layer1/model_1.png"));
            check(!p.files.get(p.layers(hero).get(1)).equals(p.files.get(p.layers("b/custom.png").get(1))));
            check(p.avatar(hero,false).equals(p.files.get("a/smallhead.png")));
            check(p.avatar(hero,true).equals(p.files.get("a/大头像.png")));
            check(p.avatar("b/custom.png",true).equals(p.files.get("b/bighead.png")));
            for(String path:new String[]{"../a","/x","a\\b","A/ART/HERO.PNG","a//x","b/custom.png/sub","a/art","a/./c","a/b/c/d/e/f/g/h/i/j/k/l/m"}){
                rejects(()->p.register(path));
            }
            rejects(()->add(p,"bad.png",new byte[12]));
            rejects(()->add(p,"large/mod.ini",new byte[65537]));
        }finally{p.discard();}
    }
    private static void archive(File tmp,byte[] png)throws IOException{
        Map<String,byte[]> entries=new LinkedHashMap<>();
        entries.put("角色/",new byte[0]);entries.put("角色/mod.ini",text("character_id=200001\n"));
        entries.put("角色/custom.png",png);entries.put("角色/大头像.png",png);
        entries.put("角色/B/mod.ini",text("character=1\nenabled=0\nimage=图.png"));entries.put("角色/B/图.png",png);
        entries.put("角色/spine/layer2/part.png",png);
        entries.put("角色/B/spine/layer2/part.png",png);
        for(Charset charset:new Charset[]{StandardCharsets.UTF_8,Charset.forName("GBK")}){
            PortraitPack p=new PortraitPack(tmp);
            try{
                p.zip(input(zip(charset,entries)));
                check(p.portraits().equals(Arrays.asList("角色/custom.png","角色/b/图.png")));
                check(p.avatar("角色/custom.png",true)!=null && p.avatar("角色/b/图.png",true)==null);
                check(!p.config("角色/b/图.png").enabled);
                check(p.layers("角色/custom.png").get(2).equals("角色/spine/layer2/part.png"));
                check(p.layers("角色/b/图.png").get(2).equals("角色/b/spine/layer2/part.png"));
            }finally{p.discard();}
        }
        for(String path:new String[]{"../bad.png","角色/CUSTOM.PNG","角色/evil.ini/sub/../file","角色/custom.png/x"}){
            PortraitPack p=new PortraitPack(tmp);entries.put(path,png);
            try{rejects(()->p.zip(input(zip(StandardCharsets.UTF_8,entries))));}
            finally{entries.remove(path);p.discard();}
        }
        byte[] link=zip(StandardCharsets.UTF_8,Collections.singletonMap("custom.png",png));
        int central=link.length-22-46-"custom.png".length();
        check(link[central]==0x50 && link[central+1]==0x4b);link[central+41]=(byte)0xa0;
        PortraitPack p=new PortraitPack(tmp);
        try{rejects(()->p.zip(input(link)));}finally{p.discard();}
    }
    private static void atlasBoundaries(File tmp,byte[] png)throws IOException{
        for(String invalid:new String[]{"layer0/a.png","layer01/a.png","layer33/a.png","layer1/a b.png",
                "layer2/a.b.png","layer1/deeper/a.png","layer3/立绘.png","a.png"}){
            PortraitPack p=new PortraitPack(tmp);
            try{rejects(()->add(p,"spine/"+invalid,png));}finally{p.discard();}
        }
        PortraitPack root=new PortraitPack(tmp);
        try{
            add(root,"spine/layer1/atlas.png",png);
            rejects(()->root.portraits());
            add(root,"custom.png",png);
            check(root.portraits().equals(Collections.singletonList("custom.png")));
            check(root.layers("custom.png").get(1).equals("spine/layer1/atlas.png"));
            add(root,"preview.png",png);
            rejects(()->root.portraits());
            add(root,"mod.ini",text("character=1"));
            check(root.portraits().equals(Collections.singletonList("custom.png")));
            rejects(()->add(root,"spine/layer1/second.png",png));
        }finally{root.discard();}
        Map<String,byte[]> bad=new LinkedHashMap<>();
        bad.put("a/custom.png",png);
        bad.put("a/spine/layer2/atlas.png",png);
        for(String problem:new String[]{"duplicate","corrupt","orphan"}){
            PortraitPack p=new PortraitPack(tmp);
            Map<String,byte[]> entries=new LinkedHashMap<>(bad);
            if(problem.equals("duplicate"))entries.put("a/spine/layer2/second.png",png);
            if(problem.equals("corrupt"))entries.put("a/spine/layer2/atlas.png",new byte[16]);
            if(problem.equals("orphan"))entries.put("b/spine/layer1/atlas.png",png);
            try{
                byte[] bytes=zip(StandardCharsets.UTF_8,entries);
                rejects(()->{p.zip(input(bytes));p.portraits();});
            }finally{p.discard();}
        }
    }
    private static void listing(){
        Map<String,Object> db=new HashMap<>();
        String a="/private/a", b="/private/b", c="/private/c", d="/private/d";
        String skin="小春 · 雪", other="小春 · 全部造型", third="明 · 夏";
        db.put(a,skin);db.put(b,skin);db.put(c,other);db.put(d,third);
        db.put("name"+a,"alpha.png");db.put("name"+b,"Beta.png");db.put("source"+b,"源 ID 1023 / 0");
        db.put("on:"+skin,a);db.put("on:"+third,d);db.put("sourceOn"+b,true);db.put("restore",true);
        PortraitPack.Listing all=new PortraitPack.Listing(db,"",false);
        check(all.total==4 && all.selected==2 && all.groups.size()==2);
        check(all.groups.get("小春").equals(Arrays.asList(a,b,c)));
        List<String> catalog=Arrays.asList("未配置","明","小春");
        check(all.roles(catalog,"",false).equals(Arrays.asList("小春","明","未配置")));
        check(new PortraitPack.Listing(db,"",true).roles(catalog,"",true).equals(Arrays.asList("小春","明")));
        check(new PortraitPack.Listing(db,"Beta",false).roles(catalog,"Beta",false).equals(Collections.singletonList("小春")));
        PortraitPack.Listing detail=new PortraitPack.Listing(db,"",false,"小春");
        check(detail.total==3 && detail.selected==1 && detail.groups.size()==1);
        check(detail.changes(db,1,id->true).keySet().equals(Collections.singleton("on:"+skin)));
        check(new PortraitPack.Listing(db,"",false,"未配置").changes(db,0,id->true).isEmpty());
        check(new PortraitPack.Listing(db,"雪",false).slots.size()==2);
        check(new PortraitPack.Listing(db,"小春",true).slots.keySet().equals(Collections.singleton(a)));
        check(new PortraitPack.Listing(db,"1023",false).slots.keySet().equals(Collections.singleton(b)));
        check(new PortraitPack.Listing(db,"private",false).slots.isEmpty());
        PortraitPack.Listing onlyB=new PortraitPack.Listing(db,"  BETA ",false);
        check(onlyB.slots.keySet().equals(Collections.singleton(b)) && onlyB.selected==0);
        Map<String,String[]> aliases=new LinkedHashMap<>();
        aliases.put("小春",new String[]{"R","小春","Koharu","こはる","CV 暖风"});
        aliases.put("明",new String[]{"R","明","Akira","あきら"});
        aliases.put("未配置",new String[]{"R","未配置","Unused"});
        db.put("small"+a,"/a-head");db.put("big"+a,"/a-big");
        db.put("small"+b,"/b-head");db.put("big"+b,"/b-head");
        db.put("source"+c,"\n源 ID 902 / 1 · enabled=1");
        PortraitPack.Listing english=new PortraitPack.Listing(db," KOHa ",false,null,aliases);
        check(english.imported("小春")==3 && english.slots.size()==3 && english.selected==1);
        check(english.sourceIds("小春").equals("1023 等 2 个"));
        check(english.thumbnails("小春",db).equals(Arrays.asList("/a-head","/a-big",a,"/b-head",b,c)));
        check(onlyB.thumbnails("小春",db).equals(Arrays.asList("/b-head",b)));
        check(onlyB.imported("小春")==3 && onlyB.sourceIds("小春").equals("1023"));
        check(onlyB.thumbnails("明",db).isEmpty() && onlyB.sourceIds("明").isEmpty());
        check(new PortraitPack.Listing(db,"こはる",true,"小春",aliases).slots.keySet().equals(Collections.singleton(a)));
        check(new PortraitPack.Listing(db,"暖风",false,null,aliases).slots.isEmpty());
        check(new PortraitPack.Listing(db,"unused",false,null,aliases).roles(catalog,"unused",false).equals(Collections.singletonList("未配置")));
        Map<String,Object> changed=new HashMap<>(db);changed.put(b,third);
        check(onlyB.thumbnails("小春",changed).isEmpty());
        changed.put(b,skin);changed.put("on:"+skin,b);
        check(new PortraitPack.Listing(changed,"",false).thumbnails("小春",changed).get(0).equals("/b-head"));
        for(int mode=0;mode<3;mode++){
            check(onlyB.changes(db,mode,id->true).isEmpty());
            check(onlyB.changes(db,mode,id->!a.equals(id)).isEmpty());
        }
        check(detail.changes(db,2,id->!a.equals(id)).equals(Collections.singletonMap("on:"+skin,b)));
        PortraitPack.Listing selected=new PortraitPack.Listing(db,"雪",true);
        Map<String,String> off=selected.changes(db,1,id->true);
        check(off.size()==1 && off.containsKey("on:"+skin) && off.get("on:"+skin)==null);
        db.put("on:"+skin,b);
        check(selected.changes(db,1,id->true).isEmpty() && onlyB.changes(db,1,id->true).isEmpty());
        db.remove("on:"+skin);
        check(onlyB.changes(db,0,id->true).isEmpty());
        PortraitPack.Listing fresh=new PortraitPack.Listing(db,"雪",false);
        check(fresh.changes(db,0,id->true).equals(Collections.singletonMap("on:"+skin,a)));
        check(fresh.changes(db,0,id->!a.equals(id)).equals(Collections.singletonMap("on:"+skin,b)));
        check(fresh.changes(db,2,id->true).equals(Collections.singletonMap("on:"+skin,b)));
        db.put(b,other);
        check(fresh.changes(db,2,id->true).isEmpty());
        System.out.println("Portrait filters OK (groups, hidden selections, stale dialogs, source defaults)");
    }
    private static void picker(){
        String binding="小春 · 雪", image="/private/portrait-123/main.png";
        for(int code=10;code<=15;code++){
            String selectedImage=code>=13?image:null;
            String name=code==10?"海风":null;
            String destination=code==13?image:code==14?"/private/portrait-123/old-small.png":
                    code==15?"/private/portrait-123/old-big.png":null;
            PortraitPack.Picker p=PortraitPack.Picker.restore(code,binding,selectedImage,name,destination);
            check(p!=null && binding.equals(p.binding) && Objects.equals(selectedImage,p.image)
                    && Objects.equals(name,p.name) && Objects.equals(destination,p.destination));
            String key=code==14?"small"+selectedImage:code==15?"big"+selectedImage:selectedImage;
            check(Objects.equals(key,p.replacementKey()));
            PortraitPack.Picker restored=PortraitPack.Picker.restore(p.request,p.binding,p.image,p.name,p.destination);
            check(restored!=null && Objects.equals(p.destination,restored.destination));
            for(int other=9;other<=16;other++)check(restored.matches(other)==(other==code));
            check(PortraitPack.Picker.restore(code," ",selectedImage,name,destination)==null);
            check(PortraitPack.Picker.restore(code,binding,selectedImage==null?"/other":null,name,destination)==null);
            check(PortraitPack.Picker.restore(code,binding,selectedImage,name==null?"extra":null,destination)==null);
        }
        check(PortraitPack.Picker.restore(13,binding,"relative",null,"relative")==null);
        check(PortraitPack.Picker.restore(10,binding,null,"\n",null)==null);
        check(PortraitPack.Picker.restore(14,binding,image,null,null)==null);
        check(PortraitPack.Picker.restore(14,binding,image,null,"relative")==null);
        check(PortraitPack.Picker.restore(15,binding,"relative",null,"/avatar.png")==null);
        check(PortraitPack.Picker.restore(13,binding,image,null,"/other.png")==null);
        check(PortraitPack.Picker.restore(13,binding,image,null)==null);
        check(PortraitPack.Picker.restore(14,binding,image,null)==null);
        check(PortraitPack.Picker.restore(15,binding,image,null)==null);
        Map<String,Object> state=new HashMap<>();
        state.put(image,binding);
        PortraitPack.Picker main=PortraitPack.Picker.restore(13,binding,image,null,image);
        check(main.targetMatches(state));
        state.put(image,"小春 · 夏");
        check(!main.targetMatches(state));
        state.put(image,binding);
        String shared="/private/shared-avatar.png", detached="/private/new-avatar.png";
        String otherImage="/private/portrait-456/main.png";
        PortraitPack.Picker small=PortraitPack.Picker.restore(14,binding,image,null,shared);
        state.put(small.replacementKey(),shared);
        state.put("small"+otherImage,shared);
        check(small.targetMatches(state));
        state.put("big"+image,"/private/big-avatar.png");
        check(small.targetMatches(state));
        Map<String,Object> changed=new HashMap<>(state);
        changed.put(small.replacementKey(),detached);
        check(!small.targetMatches(changed));
        changed=new HashMap<>(state);
        changed.put(image,"小春 · 夏");
        check(!small.targetMatches(changed));
        PortraitPack.Picker big=PortraitPack.Picker.restore(15,binding,image,null,"/private/big-avatar.png");
        check(big.targetMatches(state) && !big.replacementKey().equals(small.replacementKey()));
        check(PortraitPack.Picker.restore(9,binding,null,null,null)==null);
        check(PortraitPack.Picker.restore(16,binding,image,null,shared)==null);
        for(int code=10;code<=12;code++)
            check(PortraitPack.Picker.restore(code,binding,null,code==10?"海风":null,shared)==null);
    }
    private static void sharedAvatar(File tmp,byte[] original,byte[] updated)throws IOException{
        PortraitPack installed=new PortraitPack(tmp),first=new PortraitPack(tmp),next=new PortraitPack(tmp);
        PortraitPack failed=new PortraitPack(tmp),broken=new PortraitPack(tmp);
        try{
            add(installed,"a.png",original);add(installed,"b.png",original);
            add(installed,"smallhead.png",original);add(installed,"bighead.png",original);
            check(installed.portraits().size()==2);
            String a=installed.files.get("a.png").getPath(),b=installed.files.get("b.png").getPath();
            String binding="小春 · 雪",shared=installed.avatar("a.png",false).getPath();
            check(shared.equals(installed.avatar("b.png",false).getPath()));
            String large=installed.avatar("a.png",true).getPath();
            Map<String,String> db=new HashMap<>();
            for(String id:new String[]{a,b}){
                db.put(id,binding);db.put("small"+id,shared);db.put("big"+id,large);
            }
            db.put("on:"+binding,a);db.put("lobby_x"+a,"0.5");
            Map<String,String> expected=new HashMap<>(db);
            PortraitPack.Picker small=PortraitPack.Picker.restore(14,binding,a,null,shared);
            PortraitPack.Picker big=PortraitPack.Picker.restore(15,binding,a,null,large);
            PortraitPack.AvatarStore store=(key,path)->{db.put(key,path);return true;};
            add(first,"custom.png",updated);
            check(first.replaceAvatar(small,db,store));
            String detached=db.get("small"+a);
            check(!shared.equals(detached) && !small.targetMatches(db) && big.targetMatches(db));
            expected.put("small"+a,detached);
            check(db.equals(expected) && Arrays.equals(updated,Files.readAllBytes(new File(detached).toPath())));
            add(next,"custom.png",original);
            rejects(()->next.replaceAvatar(small,db,store));
            PortraitPack.Picker again=PortraitPack.Picker.restore(14,binding,a,null,detached);
            check(!next.replaceAvatar(again,db,(key,path)->{throw new AssertionError("unexpected rebind");}));
            check(Arrays.equals(original,Files.readAllBytes(new File(detached).toPath())));
            add(failed,"custom.png",updated);
            rejects(()->failed.replaceAvatar(big,db,(key,path)->{db.put(key,path);return path.equals(large);}));
            check(db.equals(expected));
            rejects(()->add(broken,"custom.png",new byte[12]));
            rejects(()->broken.replaceAvatar(big,db,store));
            check(db.equals(expected));
            for(boolean throwOnRollback:new boolean[]{false,true}){
                PortraitPack uncertain=new PortraitPack(tmp);
                try{
                    add(uncertain,"custom.png",updated);
                    List<String> writes=new ArrayList<>();
                    try{
                        uncertain.replaceAvatar(big,db,(key,path)->{
                            check(key.equals("big"+a));
                            writes.add(path);
                            if(throwOnRollback && writes.size()==2)throw new IllegalStateException();
                            return false;
                        });
                        throw new AssertionError("rollback failure not reported");
                    }catch(PortraitPack.RollbackFailed expectedFailure){
                        File copy=new File(uncertain.root,"avatar.png");
                        check(writes.equals(Arrays.asList(copy.getPath(),large)));
                        check(Arrays.equals(updated,Files.readAllBytes(copy.toPath())));
                        check(Arrays.equals(original,Files.readAllBytes(new File(large).toPath())));
                    }
                }finally{uncertain.discard();}
            }
            for(File image:installed.files.values())check(Arrays.equals(original,Files.readAllBytes(image.toPath())));
        }finally{broken.discard();failed.discard();next.discard();first.discard();installed.discard();}
    }
    private static void replacement(File tmp,byte[] original)throws IOException{
        picker();
        PortraitPack.Replacements queue=new PortraitPack.Replacements();
        Object old=queue.begin("A"),other=queue.begin("B"),latest=queue.begin("A");
        check(!queue.finish("A",old) && !queue.finish("B",latest));
        check(queue.finish("B",other) && queue.finish("A",latest));
        check(!queue.finish("A",latest) && !queue.finish("A",old));
        Object slower=queue.begin("A"),failed=queue.begin("A");
        check(queue.finish("A",failed) && !queue.finish("A",slower));
        check(PortraitPack.displayName("  海风 · A  ").equals("海风 · A"));
        for(String invalid:new String[]{null," ","A\nB","A\u202eB",String.join("",Collections.nCopies(97,"x"))})
            rejects(()->PortraitPack.displayName(invalid));
        PortraitPack installed=new PortraitPack(tmp);
        PortraitPack staged=new PortraitPack(tmp);
        PortraitPack broken=new PortraitPack(tmp);
        try{
            add(installed,"custom.png",original);
            add(installed,"smallhead.png",original);
            add(installed,"spine/layer1/hero.png",original);
            File target=installed.files.get("custom.png");
            rejects(()->add(broken,"custom.png",new byte[12]));
            rejects(()->broken.replacePortrait(target));
            check(Arrays.equals(original,Files.readAllBytes(target.toPath())));
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(2,3,BufferedImage.TYPE_INT_ARGB),"png",bytes);
            sharedAvatar(tmp,original,bytes.toByteArray());
            add(staged,"custom.png",bytes.toByteArray());
            rejects(()->staged.replacePortrait(new File(installed.root,"999.png")));
            rejects(()->staged.replacePortrait(staged.files.get("custom.png")));
            check(Arrays.equals(original,Files.readAllBytes(target.toPath())));
            staged.replacePortrait(target);
            check(Arrays.equals(bytes.toByteArray(),Files.readAllBytes(target.toPath())));
            check(Arrays.equals(original,Files.readAllBytes(installed.avatar("custom.png",false).toPath())));
            File atlas=installed.files.get(installed.layers("custom.png").get(1));
            check(Arrays.equals(original,Files.readAllBytes(atlas.toPath())));
        }finally{broken.discard();staged.discard();installed.discard();}
    }
    public static void main(String[] args)throws Exception{
        listing();
        File tmp=Files.createTempDirectory("portrait-test").toFile();
        try{
            ByteArrayOutputStream out=new ByteArrayOutputStream();
            ImageIO.write(new BufferedImage(1,1,BufferedImage.TYPE_INT_ARGB),"png",out);
            byte[] png=out.toByteArray();config();folder(tmp,png);archive(tmp,png);atlasBoundaries(tmp,png);
            replacement(tmp,png);
            PortraitPack p=new PortraitPack(tmp);
            try{
                add(p,"mod.ini",text("character=1"));add(p,"other.png",png);rejects(()->p.portraits());
                byte[] broken=png.clone();broken[20]^=1;rejects(()->add(p,"broken.png",broken));
            }finally{p.discard();}
        }finally{check(tmp.delete());}
        System.out.println("PortraitTest OK");
    }
}

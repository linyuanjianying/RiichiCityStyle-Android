package dev.riichistyle.manager;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.*;

/** Private staging area shared by SAF and ZIP imports. No source path becomes a disk path. */
final class PortraitPack {
    static final int MB=1048576, TOTAL=128*MB, INI_LIMIT=65536;
    static final String[] SCENES={"lobby","dorm","dorm_preview","room","match","ending"};
    static final String[] FIELDS={"x","y","height"};

    /** Snapshot of the visible rows. Never match a private storage path. */
    static final class Listing {
        final Map<String,List<String>> groups=new TreeMap<>();
        final Map<String,String> slots=new LinkedHashMap<>();
        final Map<String,Object> selections=new HashMap<>();
        int total, selected;
        private final Set<String> aliasMatches=new HashSet<>();
        private final Map<String,Integer> totals=new HashMap<>();
        private final Map<String,String> sources=new HashMap<>();
        private static final java.util.regex.Pattern SOURCE=java.util.regex.Pattern.compile(
                "源 ID ([1-9][0-9]{0,9}) / [0-9]{1,10}(?: · enabled=[01])?");

        Listing(Map<String,?> values,String query,boolean selectedOnly){
            this(values,query,selectedOnly,null);
        }
        Listing(Map<String,?> values,String query,boolean selectedOnly,String roleFilter){
            this(values,query,selectedOnly,roleFilter,Collections.emptyMap());
        }
        Listing(Map<String,?> values,String query,boolean selectedOnly,String roleFilter,Map<String,String[]> catalog){
            String term=query.trim().toLowerCase(Locale.ROOT);
            if(!term.isEmpty())for(Map.Entry<String,String[]> entry:catalog.entrySet()){
                String[] row=entry.getValue();
                // Only English and Japanese names. The last column is the voice actor.
                if((row.length>2 && matches(row[2],term)) || (row.length>3 && matches(row[3],term)))
                    aliasMatches.add(entry.getKey());
            }
            for(String id:new TreeSet<>(values.keySet())){
                if(!id.startsWith("/") || !(values.get(id) instanceof String))continue;
                String slot=(String)values.get(id);
                if(slot.isEmpty())continue;
                int split=slot.indexOf(" · ");
                String role=split<0?slot:slot.substring(0,split);
                if(roleFilter!=null && !roleFilter.equals(role))continue;
                total++;
                totals.merge(role,1,Integer::sum);
                Object choice=values.get("on:"+slot);
                boolean on=id.equals(choice);
                if(selectedOnly && !on)continue;
                Object source=values.get("source"+id);
                if(!term.isEmpty() && !aliasMatches.contains(role) && !matches(slot,term)
                        && !matches(values.get("name"+id),term) && !matches(source,term))continue;
                if(source instanceof String){
                    java.util.regex.Matcher m=SOURCE.matcher(((String)source).trim());
                    if(m.matches())sources.put(id,m.group(1));
                }
                groups.computeIfAbsent(role,k->new ArrayList<>()).add(id);
                slots.put(id,slot);
                selections.put(slot,choice);
                if(on)selected++;
            }
        }
        List<String> roles(Collection<String> catalog,String query,boolean selectedOnly){
            List<String> result=new ArrayList<>(groups.keySet());
            if(!selectedOnly){
                String term=query.trim().toLowerCase(Locale.ROOT);
                for(String role:catalog)if(!groups.containsKey(role) && (matches(role,term) || aliasMatches.contains(role)))result.add(role);
            }
            return result;
        }
        int imported(String role){return totals.getOrDefault(role,0);}
        String sourceIds(String role){
            Set<String> ids=new LinkedHashSet<>();
            for(String id:groups.getOrDefault(role,Collections.emptyList())){
                String source=sources.get(id);
                if(source!=null)ids.add(source);
            }
            if(ids.isEmpty())return "";
            return ids.iterator().next()+(ids.size()==1?"":" 等 "+ids.size()+" 个");
        }
        // Only use matching rows. A filtered-out image must not appear on the card.
        List<String> thumbnails(String role,Map<String,?> values){
            List<String> rows=groups.getOrDefault(role,Collections.emptyList());
            Set<String> paths=new LinkedHashSet<>();
            for(boolean selectedFirst:new boolean[]{true,false})for(String id:rows){
                String slot=slots.get(id);
                if(selectedFirst!=id.equals(selections.get(slot)) || !slot.equals(values.get(id)))continue;
                for(String key:new String[]{"small","big"}){
                    Object path=values.get(key+id);
                    if(path instanceof String && ((String)path).startsWith("/"))paths.add((String)path);
                }
                paths.add(id);
                if(paths.size()>=6)return new ArrayList<>(paths);
            }
            return new ArrayList<>(paths);
        }
        private static boolean matches(Object value,String term){
            return value instanceof String && ((String)value).toLowerCase(Locale.ROOT).contains(term);
        }
        // Null means remove only that exact selection. Preserve every other slot.
        Map<String,String> changes(Map<String,?> current,int mode,java.util.function.Predicate<String> exists){
            if(mode<0 || mode>2)throw new IllegalArgumentException("Unknown batch action");
            Map<String,String> updates=new LinkedHashMap<>();
            for(Map.Entry<String,String> entry:slots.entrySet()){
                String id=entry.getKey(),slot=entry.getValue(),key="on:"+slot;
                Object choice=current.get(key);
                if(!slot.equals(current.get(id)) || !Objects.equals(choice,selections.get(slot))
                        || updates.containsKey(key))continue;
                if(mode==1){
                    if(id.equals(choice))updates.put(key,null);
                }else if(mode==0 || Boolean.TRUE.equals(current.get("sourceOn"+id))){
                    // Only repair a missing selection when its row is also in scope.
                    if(choice!=null && (!(choice instanceof String) || !slot.equals(slots.get(choice))
                            || !slot.equals(current.get(choice)) || exists.test((String)choice)))continue;
                    if(exists.test(id))updates.put(key,id);
                }
            }
            return updates;
        }
    }
    final File root;
    final Map<String,File> files=new LinkedHashMap<>();
    private final Map<String,Config> configs=new LinkedHashMap<>();
    private final Set<String> names=new HashSet<>(), leaves=new HashSet<>(), parents=new HashSet<>();
    private final byte[] buf=new byte[16384];
    private int remaining=TOTAL;

    PortraitPack(File parent) throws IOException {
        root=Files.createTempDirectory(parent.toPath(),"portrait-").toFile();
    }
    void discard(){
        File[] children=root.listFiles();
        if(children!=null) for(File f:children) f.delete();
        root.delete();
    }
    static void check(boolean ok) throws IOException {
        if(!ok) throw new IOException("路径冲突、格式无效或超过导入限制");
    }
    static String displayName(String input)throws IOException {
        check(input!=null && input.length()<=96 && !input.matches("(?s).*[\\p{Cc}\\p{Cf}\\p{Zl}\\p{Zp}].*"));
        String value=input.trim();
        check(!value.isEmpty());
        return value;
    }
    /** Immutable picker state. The Activity saves only this metadata, never a URI grant. */
    static final class Picker {
        static final int PNG=10, ZIP=11, TREE=12, REPLACE=13, SMALL=14, BIG=15;
        final int request;
        final String binding,image,name,destination;
        private Picker(int request,String binding,String image,String name,String destination){
            this.request=request;this.binding=binding;this.image=image;this.name=name;this.destination=destination;
        }
        String replacementKey(){
            if(image==null)return null;
            return request==SMALL?"small"+image:request==BIG?"big"+image:image;
        }
        static Picker restore(int request,String binding,String image,String name){
            return restore(request,binding,image,name,null);
        }
        static Picker restore(int request,String binding,String image,String name,String destination){
            if(request<PNG || request>BIG || binding==null || binding.trim().isEmpty())return null;
            boolean replacement=request>=REPLACE;
            if(replacement!=(image!=null) || (request==PNG)!=(name!=null))return null;
            if(image!=null && !image.startsWith("/"))return null;
            if(replacement){
                if(destination==null || !destination.startsWith("/"))return null;
                if(request==REPLACE && !image.equals(destination))return null;
            }else if(destination!=null)return null;
            if(name!=null)try{displayName(name);}catch(IOException invalid){return null;}
            return new Picker(request,binding,image,name,destination);
        }
        boolean matches(int code){return request==code;}
        boolean targetMatches(Map<String,?> values){
            if(request<REPLACE || image==null || destination==null || values==null
                    || !binding.equals(values.get(image)))return false;
            return request==REPLACE ? image.equals(destination) : destination.equals(values.get(replacementKey()));
        }
    }
    /** A new selection supersedes earlier decodes of the same portrait only. */
    static final class Replacements {
        private final Map<String,Object> current=new HashMap<>();
        synchronized Object begin(String id){
            Object ticket=new Object();
            current.put(id,ticket);
            return ticket;
        }
        synchronized boolean finish(String id,Object ticket){
            return ticket!=null && current.remove(id,ticket);
        }
    }
    private File replacementImage(File target,boolean avatar)throws IOException {
        File dir=target.getParentFile();
        check(dir!=null && dir.getName().startsWith("portrait-") && !dir.equals(root)
            && root.getParentFile().equals(dir.getParentFile())
            && (target.getName().matches("[0-9]+\\.png") || avatar && target.getName().equals("avatar.png"))
            && target.equals(target.getCanonicalFile()) && target.isFile());
        File image=files.get("custom.png");
        check(files.size()==1 && image!=null && image.isFile() && configs.isEmpty());
        return image;
    }
    // Preserve the main image identity used by layout and selection keys.
    void replacePortrait(File target)throws IOException {
        Files.move(replacementImage(target,false).toPath(),target.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }
    interface AvatarStore { boolean commit(String key,String path); }
    static final class RollbackFailed extends IOException {}
    // Only detached copies are named avatar.png. Return true if the staged directory must be kept.
    boolean replaceAvatar(Picker picker,Map<String,?> values,AvatarStore store)throws IOException {
        check((picker.request==Picker.SMALL || picker.request==Picker.BIG) && picker.targetMatches(values));
        File old=new File(picker.destination);
        File image=replacementImage(old,true);
        if(old.getName().equals("avatar.png") && !values.containsKey(picker.destination)
                && Collections.frequency(values.values(),picker.destination)==1){
            Files.move(image.toPath(),old.toPath(),java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return false;
        }
        File copy=new File(root,"avatar.png");
        Files.move(image.toPath(),copy.toPath());
        String key=picker.replacementKey();
        // SharedPreferences can change in memory even when its disk commit fails.
        boolean saved=false;
        try{
            saved=store.commit(key,copy.getPath());
            check(saved);
            return true;
        }finally{
            if(!saved){
                try{if(!store.commit(key,picker.destination))throw new RollbackFailed();}
                catch(RuntimeException failure){throw new RollbackFailed();}
            }
        }
    }
    static String part(String s)throws IOException {
        check(s!=null && s.length()<=128 && !s.trim().isEmpty() && !s.equals(".") && !s.equals("..")
            && !s.matches("(?s).*[/:\\\\\\p{Cntrl}].*"));
        return s;
    }
    private static String normalize(String path)throws IOException {
        check(path!=null && path.length()<=512);
        String[] pieces=path.split("/",-1);
        check(pieces.length<=12);
        for(String s:pieces) part(s);
        return path.toLowerCase(Locale.ROOT);
    }
    String register(String path)throws IOException {return register(path,false);}
    String register(String path,boolean directory)throws IOException {
        String key=normalize(path);
        check(names.size()<1024 && names.add(key));
        for(int i=key.indexOf('/');i!=-1;i=key.indexOf('/',i+1)){
            String prefix=key.substring(0,i);
            check(!leaves.contains(prefix));
            parents.add(prefix);
        }
        if(!directory) check(!parents.contains(key) && leaves.add(key));
        return key;
    }
    private static String dir(String path){return path.substring(0,path.lastIndexOf('/')+1);}
    private static boolean ini(String path){return path.equals("mod.ini") || path.endsWith("/mod.ini");}
    private static boolean spine(String path){return ("/"+path).contains("/spine/");}
    static boolean accepts(String path){
        return path.endsWith(".png") || (!spine(path) && ini(path));
    }
    private static final java.util.regex.Pattern LAYER=java.util.regex.Pattern.compile(
        "spine/layer([1-9]|[12][0-9]|3[0-2])/([a-z0-9_-]+\\.png)");
    private final Map<String,SortedMap<Integer,String>> atlases=new HashMap<>();
    private void registerAtlas(String path)throws IOException{
        int start=("/"+path).indexOf("/spine/");
        java.util.regex.Matcher layer=LAYER.matcher(path.substring(start));
        if(!layer.matches())throw new IOException("Spine 图集路径或层号无效");
        SortedMap<Integer,String> layers=atlases.computeIfAbsent(path.substring(0,start),k->new TreeMap<>());
        int number=Integer.parseInt(layer.group(1));
        if(layers.containsKey(number))throw new IOException("同一模组的 Spine 层有多张图集");
        layers.put(number,path);
    }
    SortedMap<Integer,String> layers(String portrait){
        String prefix=owner(portrait);
        if(prefix==null)prefix=dir(portrait);
        SortedMap<Integer,String> layers=atlases.get(prefix);
        return layers==null?Collections.emptySortedMap():Collections.unmodifiableSortedMap(layers);
    }
    private static boolean head(String path){
        return path.substring(path.lastIndexOf('/')+1).matches("(smallhead|bighead|小头像|大头像)\\.png");
    }
    static final class Config {
        boolean enabled=true;
        int character,skin;
        String image="custom.png";
        final Map<String,String> layout=new HashMap<>();
    }
    static double number(String value,boolean height)throws IOException {
        check(value.length()<=48 && value.matches("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?"));
        try{
            double n=Double.parseDouble(value);
            check(Math.abs(n)<=100000 && (!height || n>0));
            return n;
        }catch(NumberFormatException e){throw new IOException("布局数值无效",e);}
    }
    // Studio stores percentage and 3-pixel offsets centred on 100. Keep exact INI values separately.
    static int studio(String value,boolean height)throws IOException {
        if(value.isEmpty())return 100;
        double n=number(value,height);
        return (int)Math.max(height?1:0,Math.min(200,Math.round(height?n/9:100+n/3)));
    }
    private static int id(String value)throws IOException {
        check(value.matches("[0-9]{1,10}"));
        long n=Long.parseLong(value);check(n<=Integer.MAX_VALUE);return (int)n;
    }
    private static String decode(byte[] bytes,Charset charset)throws IOException {
        return charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
    }
    static Config parse(byte[] bytes)throws IOException {
        check(bytes.length<=INI_LIMIT);
        String text=decode(bytes,StandardCharsets.UTF_8);
        if(text.startsWith("\ufeff"))text=text.substring(1);
        check(text.indexOf('\0')<0);
        Config c=new Config();Set<String> seen=new HashSet<>();
        int line=0;
        for(String raw:text.split("\\r\\n|\\r|\\n")){
            line++;
            String s=raw.trim();
            if(s.isEmpty() || s.startsWith("#") || s.startsWith(";"))continue;
            try{
                int i=s.indexOf('=');check(i>0);
                String key=s.substring(0,i).trim().toLowerCase(Locale.ROOT),value=s.substring(i+1).trim();
                if(key.equals("character"))key="character_id";
                if(key.equals("skin"))key="skin_id";
                check(seen.add(key) && !value.isEmpty());
                switch(key){
                    case "enabled":check(value.equals("0") || value.equals("1"));c.enabled=value.equals("1");break;
                    case "character_id":c.character=id(value);break;
                    case "skin_id":c.skin=id(value);break;
                    case "image":
                        c.image=normalize(value);
                        check(c.image.endsWith(".png") && !spine(c.image) && !head(c.image));break;
                    default:
                        int split=key.lastIndexOf('_');
                        check(split>0 && Arrays.asList(SCENES).contains(key.substring(0,split))
                            && Arrays.asList(FIELDS).contains(key.substring(split+1)));
                        number(value,key.endsWith("_height"));c.layout.put(key,value);
                }
            }catch(IOException e){throw new IOException("mod.ini 第 "+line+" 行有重复、未知或无效配置",e);}
        }
        if(c.character<=0)throw new IOException("mod.ini 缺少有效的 character_id");
        return c;
    }
    private long copy(InputStream in,File dest,int limit)throws IOException {
        check(in!=null);
        CRC32 crc=new CRC32();
        try(OutputStream out=new FileOutputStream(dest)){
            int n;
            while((n=in.read(buf))!=-1){
                check(n>0 && (limit-=n)>=0);
                crc.update(buf,0,n);out.write(buf,0,n);
            }
        }
        return crc.getValue();
    }
    void add(String key,InputStream in,long crc)throws IOException {
        key=normalize(key);
        if(!accepts(key))return;
        boolean config=ini(key);
        check(config?configs.size()<128:files.size()<128);
        File f=new File(root,config?"config.tmp":files.size()+".png");
        long actual=copy(in,f,Math.min(remaining,config?INI_LIMIT:32*MB));
        check(crc==-1 || actual==crc);
        remaining-=(int)f.length();
        if(config){
            check(configs.put(dir(key),parse(Files.readAllBytes(f.toPath())))==null);
            check(f.delete());
        }else{
            png(f);
            if(spine(key))registerAtlas(key);
            check(files.put(key,f)==null);
        }
    }

    private static int u16(byte[] a,int pos){return (a[pos]&255)|((a[pos+1]&255)<<8);}
    private static long u32(byte[] a,int pos){return u16(a,pos)|((long)u16(a,pos+2)<<16);}
    // ZipFile does not expose Unix mode bits. Bound and check the central directory before opening it.
    private static List<String> inspect(File archive)throws IOException {
        List<String> paths=new ArrayList<>();
        try(RandomAccessFile in=new RandomAccessFile(archive,"r")){
            byte[] tail=new byte[(int)Math.min(in.length(),65535+22)];
            in.seek(in.length()-tail.length);in.readFully(tail);
            int end=tail.length-22;
            while(end>=0 && (u32(tail,end)!=0x06054b50L || end+22+u16(tail,end+20)!=tail.length))end--;
            check(end>=0 && u32(tail,end+4)==0);
            int count=u16(tail,end+10);
            long start=u32(tail,end+16),stop=in.length()-tail.length+end;
            check(count>0 && count<=1024 && count==u16(tail,end+8) && start+u32(tail,end+12)==stop);
            in.seek(start);
            byte[] header=new byte[46];long total=0;
            Set<String> rawNames=new HashSet<>();
            for(int i=0;i<count;i++){
                in.readFully(header);
                int mode=u16(header,40)&0xf000;
                check(u32(header,0)==0x02014b50L && (u16(header,8)&1)==0 && u16(header,34)==0
                    && (mode==0 || mode==0x8000 || mode==0x4000) && u32(header,42)<start);
                total+=u32(header,24);check(total<=TOTAL && u16(header,28)<=2048);
                byte[] raw=new byte[u16(header,28)],extra=new byte[u16(header,30)];
                in.readFully(raw);in.readFully(extra);
                check(rawNames.add(new String(raw,StandardCharsets.ISO_8859_1)));
                String path=(u16(header,8)&0x800)!=0?decode(raw,StandardCharsets.UTF_8):zipName(raw,extra);
                check(path.length()<=513);
                paths.add(path);
                in.seek(in.getFilePointer()+u16(header,32));
            }
            check(in.getFilePointer()==stop);return paths;
        }
    }
    // For names without the UTF-8 flag prefer a verified Unicode path, then UTF-8, then GBK.
    private static String zipName(byte[] raw,byte[] extra)throws IOException {
        for(int i=0;i+4<=extra.length;){
            int tag=u16(extra,i),n=u16(extra,i+2);i+=4;
            check(i+n<=extra.length);
            if(tag==0x7075 && n>5 && extra[i]==1){
                CRC32 crc=new CRC32();crc.update(raw);
                if(crc.getValue()==u32(extra,i+1))return decode(Arrays.copyOfRange(extra,i+5,i+n),StandardCharsets.UTF_8);
            }
            i+=n;
        }
        try{return decode(raw,StandardCharsets.UTF_8);}
        catch(CharacterCodingException e){return decode(raw,Charset.forName("GBK"));}
    }
    void zip(InputStream in)throws IOException {
        File archive=new File(root,"in.zip");
        copy(in,archive,TOTAL);
        try{
            List<String> paths=inspect(archive);
            try(ZipFile zip=new ZipFile(archive,StandardCharsets.ISO_8859_1)){
                check(zip.size()==paths.size());
                Enumeration<? extends ZipEntry> entries=zip.entries();int index=0;
                while(entries.hasMoreElements()){
                    ZipEntry e=entries.nextElement();String path=paths.get(index++);
                    boolean directory=e.isDirectory();check(path.endsWith("/")==directory);
                    String key=register(directory?path.substring(0,path.length()-1):path,directory);
                    if(directory || !accepts(key)) continue;
                    check(e.getSize()>0 && e.getSize()<=Math.min(ini(key)?INI_LIMIT:32*MB,remaining) && e.getCrc()>=0);
                    int before=remaining;
                    try(InputStream data=zip.getInputStream(e)){
                        add(key,data,e.getCrc());check(before-remaining==e.getSize());
                    }
                }
            }
        }catch(IllegalArgumentException e){throw new IOException("ZIP 文件名或编码无效",e);}
        finally{archive.delete();}
    }
    // Check framing, dimensions and every chunk CRC before sampled decoding on Android.
    void png(File file)throws IOException {
        try(DataInputStream in=new DataInputStream(new BufferedInputStream(new FileInputStream(file)))){
            check(in.readLong()==0x89504e470d0a1a0aL);
            CRC32 crc=new CRC32();boolean pixels=false;
            for(int i=0;i<8192;i++){
                int length=in.readInt(), type=in.readInt();
                check(length>=0 && length<=file.length());
                crc.reset();
                for(int j=24;j>=0;j-=8) crc.update(type>>>j);
                if(i==0){
                    check(type==0x49484452 && length==13);
                    in.readFully(buf,0,13);crc.update(buf,0,13);
                    ByteBuffer b=ByteBuffer.wrap(buf);
                    int w=b.getInt(),h=b.getInt();
                    check(w>0 && w<=4096 && h>0 && h<=8192);
                }else{
                    check(type!=0x49484452);
                    for(int left=length;left>0;){
                        int n=Math.min(left,buf.length);
                        in.readFully(buf,0,n);crc.update(buf,0,n);left-=n;
                    }
                }
                check((int)crc.getValue()==in.readInt());
                if(type==0x49444154 && length>0)pixels=true;
                if(type==0x49454e44){check(pixels && length==0 && in.read()==-1);return;}
            }
            throw new IOException("PNG 分块过多");
        }
    }
    private String owner(String path){
        String prefix=dir(path);
        while(!configs.containsKey(prefix) && !prefix.isEmpty())prefix=dir(prefix.substring(0,prefix.length()-1));
        return configs.containsKey(prefix)?prefix:null;
    }
    Config config(String path){return configs.get(owner(path));}
    File avatar(String path,boolean big){
        String prefix=owner(path);if(prefix==null)prefix=dir(path);
        return files.getOrDefault(prefix+(big?"bighead":"smallhead")+".png",files.get(prefix+(big?"大头像":"小头像")+".png"));
    }
    List<String> portraits() throws IOException {
        List<String> out=new ArrayList<>();
        for(Map.Entry<String,Config> entry:configs.entrySet()){
            String path=normalize(entry.getKey()+entry.getValue().image);
            if(!files.containsKey(path) || !entry.getKey().equals(owner(path)))throw new IOException("mod.ini 指定的立绘缺失或属于其他模组");
            out.add(path);
        }
        for(String key:files.keySet())if(!spine(key) && !head(key) && owner(key)==null)out.add(key);
        if(out.isEmpty())throw new IOException("未找到静态 PNG 立绘");
        // Atlas pages belong to the directory with mod.ini, or the sole portrait
        // in that directory for packs without a config. Never guess between images.
        Map<String,Integer> counts=new HashMap<>();
        for(String key:out){
            String prefix=owner(key);
            counts.merge(prefix==null?dir(key):prefix,1,Integer::sum);
        }
        for(String prefix:atlases.keySet())if(counts.getOrDefault(prefix,0)!=1)
            throw new IOException("Spine 图集需要同目录的唯一立绘或 mod.ini");
        return out;
    }
}

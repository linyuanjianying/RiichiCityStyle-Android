package dev.riichistyle.manager;

import java.io.*;
import java.nio.*;
import java.nio.charset.*;
import java.util.*;

/** The local wardrobe is independent of game files and credentials. */
final class Wardrobe {
    static final String DEFAULT="默认造型", FOLLOW="跟随角色", START="一色清美";
    static final List<String> SLOTS=Collections.unmodifiableList(Arrays.asList(
        "头像","头像框","称号","表情","大厅背景","大厅音乐","桌布","牌背","牌面","牌桌边框","手部","立直棒",
        "立直特效","和牌特效","点击特效","鸣牌提示","对局音乐","立直音乐"));
    static final class Catalog {
        final Map<String,String[]> roles=new LinkedHashMap<>();
        final Map<String,LinkedHashMap<String,String[]>> lists=new LinkedHashMap<>();
        Catalog(InputStream stream) throws IOException {
            try(BufferedReader in=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8))) {
                String line;
                while((line=in.readLine())!=null) {
                    String[] a=line.trim().split("\t");
                    if(a[0].equals("R")) roles.put(a[1],a);
                    else lists.computeIfAbsent(a[0]+a[1],k->new LinkedHashMap<>()).put(a[2],a);
                }
            }
        }
        Map<String,String[]> group(String key) { return lists.getOrDefault(key,new LinkedHashMap<>()); }
        String link(String key,String name,boolean video) {
            String[] a=group(key).get(name);
            if(a==null) return null;
            if(video) return a.length==5 ? "https://www.youtube.com/watch?v="+a[4] : null;
            return "https://store.steampowered.com/news/app/1954420/view/"+a[3];
        }
    }
    static final class Look {
        String role=START, skin=DEFAULT;
        final Map<String,String> items=new LinkedHashMap<>();
        String matchRole,matchSkin,matchTitle,matchFrame;
        Look copy() {
            Look c=new Look(); c.role=role; c.skin=skin; c.items.putAll(items);
            c.matchRole=matchRole;c.matchSkin=matchSkin;c.matchTitle=matchTitle;c.matchFrame=matchFrame;
            return c;
        }
        String value(String slot) {
            String item=items.get(slot);
            if("头像".equals(slot) && FOLLOW.equals(item)) return LuaStyle.view(this).head;
            return item==null ? "默认" : item;
        }
    }
    static final class Profile {
        Look now=new Look();
        final Set<String> stars=new LinkedHashSet<>();
        final Map<String,String> recent=new LinkedHashMap<>();
        final Map<String,Look> plans=new LinkedHashMap<>();
        final Map<String,Set<String>> additions=new LinkedHashMap<>();
        // The active page lives in now. Inactive pages keep only the four hall fields.
        String activePage="大厅 1";
        final Map<String,Look> pages=new LinkedHashMap<>();
        final Map<String,Set<String>> pools=new LinkedHashMap<>();
        Profile(){pages.put(activePage,null);}
        Look hallSnapshot(){
            Look out=new Look();out.role=now.role;out.skin=now.skin;
            for(String k:SLOTS.subList(4,6))if(now.items.containsKey(k))out.items.put(k,now.items.get(k));
            return out;
        }
        void createPage(String name){
            if(!valid(name)||pages.containsKey(name))throw new IllegalArgumentException("大厅名称无效或已存在");
            pages.put(activePage,hallSnapshot());pages.put(name,null);activePage=name;
        }
        void switchPage(String name){
            if(name.equals(activePage))return;
            Look next=pages.get(name);require(next!=null);
            pages.put(activePage,hallSnapshot());
            LuaStyle.applyPart(this,next,"page");activePage=name;pages.put(name,null);
        }
        void renamePage(String name){
            if(activePage.equals(name))return;
            if(!valid(name)||pages.containsKey(name))throw new IllegalArgumentException("大厅名称无效或已存在");
            Map<String,Look> renamed=new LinkedHashMap<>();
            pages.forEach((k,v)->renamed.put(k.equals(activePage)?name:k,v));
            pages.clear();pages.putAll(renamed);activePage=name;
        }
        void removePage(){
            if(pages.size()==1)throw new IllegalArgumentException("至少保留一个大厅");
            String old=activePage;
            for(String name:pages.keySet())if(!old.equals(name)){switchPage(name);break;}
            pages.remove(old);
        }
        void part(String name,String part){
            require(plans.containsKey(name)&&Arrays.asList("page","portrait","identity","table","effects","gear","matchOnly").contains(part));
            LuaStyle.applyPart(this,plans.get(name),part);
        }
        static String poolSource(String key){
            if(key.equals("M"))return "R";
            if(key.equals("T"))return "D称号";
            if(key.equals("F"))return "D头像框";
            return key;
        }
        void setPool(String key,Collection<String> values){
            if(values.isEmpty())pools.remove(key);else pools.put(key,new LinkedHashSet<>(values));
        }
        String pick(String key,String previous,Random r){
            return LuaStyle.pick(pools.getOrDefault(key,Collections.emptySet()),previous,r);
        }
        void roll(Random r){
            if(pools.isEmpty())throw new IllegalArgumentException("请先选择随机候选");
            if(pools.containsKey("R"))select(pick("R",now.role,r));
            if(pools.containsKey("S"+now.role))wear(pick("S"+now.role,now.skin,r));
            for(String slot:SLOTS)if(pools.containsKey("D"+slot)){
                String v=pick("D"+slot,now.items.getOrDefault(slot,"默认"),r);
                if("默认".equals(v))now.items.remove(slot);else now.items.put(slot,v);
            }
            LuaStyle.Display match=LuaStyle.view(now);
            if(pools.containsKey("M")){
                String role=pick("M",match.role,r);match(role,recent.getOrDefault(role,DEFAULT));
            }
            if(pools.containsKey("T"))now.matchTitle=pick("T",match.title,r);
            if(pools.containsKey("F"))now.matchFrame=pick("F",match.frame,r);
        }
        void select(String role) { LuaStyle.update(this,"hall",role,recent.getOrDefault(role,DEFAULT)); }
        void wear(String skin) { LuaStyle.update(this,"wear",now.role,skin); }
        void match(String role,String skin) { LuaStyle.update(this,"match",role,skin); }
        void sync() { LuaStyle.update(this,"sync",now.role,now.skin); }
        void star() { LuaStyle.update(this,"star",now.role,now.skin); }
        void save(String name) { plans.put(name,now.copy()); }
        void apply(String name) { now=plans.get(name).copy(); LuaStyle.update(this,"suit",now.role,now.skin); }
        void add(String key,String value) { additions.computeIfAbsent(key,k->new LinkedHashSet<>()).add(value); }
        List<String> choices(Catalog c,String key) {
            Set<String> options=new LinkedHashSet<>();
            if(key.equals("R")) { options.addAll(stars); options.addAll(c.roles.keySet()); }
            else if(key.startsWith("S")) options.add(DEFAULT);
            else { options.add("默认"); if(key.equals("D头像")) options.add(FOLLOW); }
            options.addAll(c.group(key).keySet());
            options.addAll(additions.getOrDefault(key,Collections.emptySet()));
            return new ArrayList<>(options);
        }
        void shuffle(Catalog c, Random random, boolean onlyStars, boolean gear) {
            List<String> roles=onlyStars ? new ArrayList<>(stars) : choices(c,"R");
            if(roles.isEmpty()) throw new IllegalArgumentException("请先给角色加星标");
            select(roles.get(random.nextInt(roles.size())));
            List<String> skins=choices(c,"S"+now.role); wear(skins.get(random.nextInt(skins.size())));
            if(gear) for(String slot:SLOTS) {
                List<String> values=choices(c,"D"+slot);
                if(values.size()>1) now.items.put(slot,values.get(1+random.nextInt(values.size()-1)));
            }
        }
    }
    final Catalog catalog;
    String active="默认档案";
    final Map<String,Profile> profiles=new LinkedHashMap<>();
    Wardrobe(Catalog c) { catalog=c; profiles.put(active,new Profile()); }
    Profile current() { return profiles.get(active); }
    void create(String name,Profile p) {
        if(!valid(name)||profiles.containsKey(name)) throw new IllegalArgumentException("档案名无效或已存在");
        profiles.put(name,p); active=name;
    }
    static boolean valid(String s) {
        if(s==null || s.trim().isEmpty() || s.length()>80 || !s.trim().equals(s)) return false;
        for(int i=0;i<s.length();i++) if(Character.isISOControl(s.charAt(i))) return false;
        return StandardCharsets.UTF_8.newEncoder().canEncode(s);
    }
    static final int LIMIT=1024*1024;
    private static void line(StringBuilder b,String... fields) {
        for(int i=0;i<fields.length;i++) {
            if(!valid(fields[i])) throw new IllegalArgumentException("条目必须为 1–80 个字符且不能换行");
            if(i>0)b.append('\t'); b.append(fields[i]);
        }
        b.append('\n');
    }
    private static void writeLook(StringBuilder b,String key,String name,Look l) {
        line(b,key,name,l.role,l.skin);
        if(l.matchRole!=null)line(b,"MATCH",l.matchRole,l.matchSkin);
        if(l.matchTitle!=null)line(b,"TITLE",l.matchTitle);
        if(l.matchFrame!=null)line(b,"FRAME",l.matchFrame);
        l.items.forEach((slot,v)->line(b,"ITEM",slot,v));
    }
    String encode(boolean single) {
        StringBuilder b=new StringBuilder(); line(b,"RCS-ANDROID-4",active);
        profiles.forEach((name,p)->{
            if(single && !active.equals(name))return;
            line(b,"PROFILE",name);
            p.additions.forEach((k,s)->s.forEach(v->line(b,"ADD",k,v)));
            p.stars.forEach(v->line(b,"STAR",v));
            p.recent.forEach((k,v)->line(b,"RECENT",k,v));
            p.pools.forEach((k,set)->set.forEach(v->line(b,"POOL",k,v)));
            writeLook(b,"NOW","-",p.now);
            p.pages.forEach((k,h)->{
                if(k.equals(p.activePage))line(b,"ACTIVE",k);
                else writeLook(b,"PAGE",k,h);
            });
            p.plans.forEach((k,l)->writeLook(b,"PLAN",k,l));
        });
        b.append("END\n");
        if(b.toString().getBytes(StandardCharsets.UTF_8).length>LIMIT)throw new IllegalArgumentException("档案已达到 1 MB 上限");
        return b.toString();
    }
    static String read(InputStream input) throws IOException {
        if(input==null)throw new IOException("无法打开档案");
        ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;
        while((n=input.read(buf))!=-1) {
            if(b.size()+n>LIMIT)throw new IOException("档案超过 1 MB"); b.write(buf,0,n);
        }
        return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b.toByteArray())).toString();
    }
    static void require(boolean ok) { if(!ok)throw new IllegalArgumentException("档案不完整或含有不匹配的条目"); }
    private void validate(Profile p) {
        Set<String> roles=new HashSet<>(catalog.roles.keySet());
        roles.addAll(p.additions.getOrDefault("R",Collections.emptySet()));
        require(roles.containsAll(p.stars));
        for(String k:p.additions.keySet()) require(k.equals("R") || (k.startsWith("S")&&roles.contains(k.substring(1))) || (k.startsWith("D")&&SLOTS.contains(k.substring(1))));
        for(Map.Entry<String,String> entry:p.recent.entrySet())require(roles.contains(entry.getKey()) && known(p,"S"+entry.getKey(),entry.getValue()));
        List<Look> all=new ArrayList<>(p.plans.values());all.add(p.now);
        require(p.activePage!=null&&p.pages.containsKey(p.activePage)&&p.pages.get(p.activePage)==null);
        for(Look page:p.pages.values())if(page!=null){
            require(page.matchRole==null&&page.matchTitle==null&&page.matchFrame==null&&SLOTS.subList(4,6).containsAll(page.items.keySet()));
            all.add(page);
        }
        p.pools.forEach((key,values)->{
            String source=Profile.poolSource(key);
            if(source.equals("R")){require(roles.containsAll(values));return;}
            boolean skin=source.startsWith("S")&&roles.contains(source.substring(1));
            require(skin||(source.startsWith("D")&&SLOTS.contains(source.substring(1))));
            for(String v:values)require((!skin&&v.equals("默认"))||known(p,source,v));
        });
        for(Look l:all) {
            require(roles.contains(l.role)&&known(p,"S"+l.role,l.skin));
            if(l.matchRole!=null){
                require(roles.contains(l.matchRole)&&known(p,"S"+l.matchRole,l.matchSkin));
                require(!l.matchRole.equals(l.role)||l.matchSkin.equals(l.skin));
            }
            if(l.matchTitle!=null)require(l.matchTitle.equals("默认")||known(p,"D称号",l.matchTitle));
            if(l.matchFrame!=null)require(l.matchFrame.equals("默认")||known(p,"D头像框",l.matchFrame));
            l.items.forEach((k,v)->require(SLOTS.contains(k)&&known(p,"D"+k,v)));
        }
    }
    boolean known(Profile p,String key,String v) {
        return (key.startsWith("S")&&DEFAULT.equals(v)) || (key.equals("D头像")&&FOLLOW.equals(v)) || catalog.group(key).containsKey(v) || p.additions.getOrDefault(key,Collections.emptySet()).contains(v);
    }
    static Wardrobe decode(Catalog c,String text) {
        require(text.getBytes(StandardCharsets.UTF_8).length<=LIMIT && text.endsWith("END\n"));
        Wardrobe w=new Wardrobe(c); w.profiles.clear();
        String[] lines=text.split("\n");require(lines.length>=4 && lines[lines.length-1].equals("END"));
        Profile p=null; Look look=null;boolean v3=false,v4=false;
        for(int i=0;i<lines.length-1;i++) {
            String[] a=lines[i].split("\t",-1);for(String f:a)require(valid(f));
            if(i==0){v4=a[0].equals("RCS-ANDROID-4");v3=v4||a[0].equals("RCS-ANDROID-3");require(a.length==2&&(v3||a[0].equals("RCS-ANDROID-2")));w.active=a[1];continue;}
            if(a[0].equals("PROFILE")) {
                require(a.length==2 && (p==null||look!=null));p=new Profile();look=null;if(v4){p.activePage=null;p.pages.clear();}
                require(w.profiles.put(a[1],p)==null);continue;
            }
            require(p!=null);
            switch(a[0]) {
                case "ADD":require(a.length==3);p.add(a[1],a[2]);break;
                case "STAR":require(a.length==2);p.stars.add(a[1]);break;
                case "RECENT":require(a.length==3);require(p.recent.put(a[1],a[2])==null);break;
                case "POOL":require(v4&&a.length==3&&look==null);require(p.pools.computeIfAbsent(a[1],k->new LinkedHashSet<>()).add(a[2]));break;
                case "ACTIVE":require(v4&&a.length==2&&look!=null&&p.activePage==null&&!p.pages.containsKey(a[1]));
                    p.activePage=a[1];p.pages.put(a[1],null);break;
                case "PAGE":require(v4&&a.length==4&&look!=null&&!p.pages.containsKey(a[1]));
                    look=new Look();look.role=a[2];look.skin=a[3];p.pages.put(a[1],look);break;
                case "NOW":case "PLAN":
                    require(a.length==4);boolean now=a[0].equals("NOW");require(now==(look==null));
                    look=new Look();look.role=a[2];look.skin=a[3];
                    if(now)p.now=look;else require(p.plans.put(a[1],look)==null);break;
                case "MATCH":require(v3&&a.length==3&&look!=null&&look.matchRole==null);look.matchRole=a[1];look.matchSkin=a[2];break;
                case "TITLE":require(v3&&a.length==2&&look!=null&&look.matchTitle==null);look.matchTitle=a[1];break;
                case "FRAME":require(v3&&a.length==2&&look!=null&&look.matchFrame==null);look.matchFrame=a[1];break;
                case "ITEM":require(a.length==3&&look!=null);require(look.items.put(a[1],a[2])==null);break;
                default:require(false);
            }
        }
        require(look!=null&&w.profiles.containsKey(w.active));for(Profile profile:w.profiles.values())w.validate(profile);
        if(!v4)w.encode(false);
        return w;
    }
}

package dev.riichistyle.manager;
import java.io.*;
import java.util.*;
import static dev.riichistyle.manager.Wardrobe.*;
public final class WardrobeTest {
    static int count;
    static void check(boolean success) { if(!success) throw new AssertionError("Check #"+(count+1));count++; }
    interface Step {void run() throws Exception;}
    static void rejected(Step step) throws Exception {try{step.run();throw new AssertionError("Invalid data allowed");}catch(IOException|IllegalArgumentException expected){count++;}}
    public static void main(String[] args)throws Exception {
        LuaStyle.init(new FileInputStream(args[1]));
        Catalog c=new Catalog(new FileInputStream(args[0]));Wardrobe w=new Wardrobe(c);Profile p=w.current();
        check(c.roles.size()==48 && SLOTS.size()==18);
        int skins=0,media=0,items=0;
        for(String role:c.roles.keySet()) {
            p.select(role);check(p.now.skin.equals(DEFAULT));
            for(String name:c.group("S"+role).keySet()) {
                p.wear(name);skins++;check(decode(c,w.encode(true)).current().now.skin.equals(name));
                check(c.link("S"+role,name,false).matches("https://store.steampowered.com/news/app/1954420/view/[0-9]+"));
                String url=c.link("S"+role,name,true);if(url!=null){media++;check(url.matches("https://www.youtube.com/watch[?]v=[0-9a-zA-Z_-]{11}"));}
            }
        }
        for(String slot:SLOTS){
            check(!c.group("D"+slot).isEmpty());
            for(String name:c.group("D"+slot).keySet()){
                items++;p.now.items.put(slot,name);check(decode(c,w.encode(true)).current().now.value(slot).equals(name));
            }
        }
        System.out.println("Catalog: "+c.roles.size()+" roles, "+skins+" outfits, "+items+" decorations, "+media+" videos");
        check(skins==118&&items==421&&media==26);
        p.select(START);p.wear("Beach Date");p.star();p.now.items.put("头像",FOLLOW);p.save("夏日");
        p.select("三宅环奈");p.wear("Lucid Dream");p.now.items.clear();p.select(START);check(p.now.skin.equals("Beach Date"));
        p.apply("夏日");check(p.now.value("头像").equals(START+" · Beach Date"));
        p.now.items.remove("头像");check(p.plans.get("夏日").items.containsKey("头像"));
        p.add("R","新角色");p.add("S新角色","造型一");p.select("新角色");p.wear("造型一");p.add("D称号","自定称号");p.now.items.put("称号","自定称号");p.save("自定");
        String original=w.encode(true);check(decode(c,original).encode(true).equals(original));
        w.create("二号",new Profile());check(w.current().plans.isEmpty() && w.current().stars.isEmpty());
        check(!w.encode(true).contains("新角色"));rejected(()->w.create("二号",new Profile()));
        rejected(()->w.current().shuffle(c,new Random(),true,false));
        w.active="默认档案";check(w.encode(true).equals(original));
        Random r=new Random(1);
        for(int i=0;i<60;i++){
            p.shuffle(c,r,i%2==0,true);if(i%2==0)check(p.now.role.equals(START));
            String s=w.encode(false);check(decode(c,s).encode(false).equals(s));
        }
        rejected(()->decode(c,original.replace("Beach Date","Lucid Dream")));
        rejected(()->decode(c,original.replace("END\n","")));
        rejected(()->decode(c,original.replace("D称号","D错误")));
        rejected(()->decode(c,original.replace("STAR\t一色清美","STAR\t未知角色")));
        rejected(()->read(new ByteArrayInputStream(new byte[LIMIT+1])));
        rejected(()->read(new ByteArrayInputStream(new byte[]{(byte)255})));
        check(!valid("a\tb")&&!valid("\n")&&!valid(" "));
        System.out.println("Wardrobe checks passed: "+count);
    }
}

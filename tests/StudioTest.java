package dev.riichistyle.manager;
import java.io.*;
import java.util.*;
import static dev.riichistyle.manager.Wardrobe.*;
public final class StudioTest {
    static int checks;
    static void check(boolean ok){if(!ok)throw new AssertionError("Studio #"+(checks+1));checks++;}
    static void reject(Runnable r){try{r.run();throw new AssertionError("missing rejection #"+(checks+1));}catch(IllegalArgumentException expected){checks++;}}
    public static void main(String[] args)throws Exception{
        Catalog c=new Catalog(new FileInputStream(args[0]));LuaStyle.init(new FileInputStream(args[1]));
        String old="RCS-ANDROID-3\t档案\nPROFILE\t档案\nNOW\t-\t一色清美\tBeach Date\nMATCH\t三宅环奈\tLucid Dream\nITEM\t头像\t跟随角色\nPLAN\t旧\t一色清美\t默认造型\nEND\n";
        Wardrobe w=decode(c,old);Profile p=w.current();String home=p.activePage;
        check(p.pages.size()==1&&p.now.matchRole.equals("三宅环奈")&&p.plans.containsKey("旧"));
        reject(p::removePage);reject(()->p.roll(new Random()));
        for(String slot:SLOTS)p.now.items.put(slot,c.group("D"+slot).keySet().iterator().next());
        p.now.matchTitle="默认";p.save("初始");Look original=p.now.copy();
        p.createPage("二");p.select("三宅环奈");p.wear("Summer Break");p.now.items.clear();p.renamePage("二号厅");
        reject(()->p.renamePage(home));reject(()->p.createPage(home));reject(()->p.switchPage("不存在"));
        p.switchPage(home);check(p.now.skin.equals("Beach Date")&&p.now.matchSkin.equals("Summer Break"));
        check(p.now.items.keySet().equals(new HashSet<>(SLOTS.subList(4,6))));
        p.switchPage("二号厅");check(p.now.items.isEmpty()&&p.now.skin.equals("Summer Break"));
        p.part("初始","table");check(p.now.items.keySet().equals(new HashSet<>(SLOTS.subList(6,12))));
        p.part("初始","effects");check(p.now.items.size()==12&&p.now.role.equals("三宅环奈"));
        p.part("初始","identity");check(p.now.items.size()==16&&p.now.matchTitle.equals("默认"));
        p.part("初始","matchOnly");check(p.now.matchSkin.equals("Lucid Dream")&&p.now.skin.equals("Lucid Dream"));
        p.part("初始","portrait");check(p.now.role.equals(START)&&p.now.items.size()==16);
        p.part("初始","page");check(p.now.items.equals(original.items));
        p.part("旧","gear");check(p.now.items.isEmpty()&&p.now.matchTitle==null&&p.now.skin.equals("Beach Date"));
        p.part("旧","matchOnly");check(p.now.matchRole==null);reject(()->p.part("旧","bad"));
        Random random=new Random(144);
        p.setPool("S"+START,Arrays.asList("Beach Date","Radiant Prayers"));
        p.setPool("D牌背",Arrays.asList("默认",original.items.get("牌背")));
        p.setPool("M",Arrays.asList("三宅环奈"));p.setPool("T",Arrays.asList("默认"));p.setPool("F",Arrays.asList(original.items.get("头像框")));
        for(int i=0;i<20;i++){
            String last=p.now.skin,back=p.now.value("牌背");p.roll(random);
            check(!p.now.skin.equals(last)&&!p.now.value("牌背").equals(back));
            check(p.now.matchRole.equals("三宅环奈")&&p.now.matchFrame.equals(original.items.get("头像框")));
            String data=w.encode(false);check(decode(c,data).encode(false).equals(data));
        }
        p.setPool("M",Collections.emptyList());check(!p.pools.containsKey("M"));
        p.setPool("R",Arrays.asList(START,"三宅环奈"));p.roll(random);check(p.now.role.equals("三宅环奈"));
        w.create("另一个",new Profile());check(w.current().pools.isEmpty()&&w.current().pages.size()==1);
        check(!w.encode(true).contains("二号厅"));w.active="档案";
        String data=w.encode(false);Wardrobe copy=decode(c,data);check(copy.encode(false).equals(data));
        Profile q=copy.current();check(q.activePage.equals("二号厅"));q.removePage();check(q.activePage.equals(home)&&q.now.role.equals(START));
        reject(()->decode(c,data.replace("ACTIVE\t二号厅","ACTIVE\t"+home)));
        reject(()->decode(c,data.replace("POOL\tD牌背","POOL\tDxxx")));
        reject(()->decode(c,data.replace("POOL\tR\t三宅环奈","POOL\tR\t不存在")));
        reject(()->decode(c,data.replace("ACTIVE\t二号厅\n","")));
        reject(()->decode(c,data.replace("RCS-ANDROID-4","RCS-ANDROID-3")));
        check(LuaStyle.pick(Collections.emptyList(),"保持",random).equals("保持"));
        System.out.println("Studio checks passed: "+checks);
    }
}

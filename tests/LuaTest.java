package dev.riichistyle.manager;
import java.io.*;
import static dev.riichistyle.manager.Wardrobe.*;
public final class LuaTest {
    static int count;
    static void check(boolean ok){if(!ok)throw new AssertionError("Lua test "+(count+1));count++;}
    static void reject(Catalog c,String text){try{decode(c,text);throw new AssertionError("invalid accepted");}catch(IllegalArgumentException expected){count++;}}
    public static void main(String[] args)throws Exception{
        Catalog c=new Catalog(new FileInputStream(args[0]));LuaStyle.init(new FileInputStream(args[1]));
        String old="RCS-ANDROID-2\t旧档案\nPROFILE\t旧档案\nSTAR\t一色清美\nRECENT\t一色清美\tBeach Date\nNOW\t-\t一色清美\tBeach Date\nITEM\t头像\t跟随角色\nPLAN\t旧方案\t三宅环奈\tLucid Dream\nEND\n";
        Wardrobe w=decode(c,old);Profile p=w.current();LuaStyle.Display d=LuaStyle.view(p.now);
        check(d.role.equals(START)&&d.skin.equals("Beach Date"));check(d.head.equals("一色清美 · Beach Date"));
        check(p.stars.contains(START));p.star();check(p.stars.isEmpty());p.star();check(p.stars.contains(START));
        p.match("三宅环奈","Lucid Dream");p.wear("Radiant Prayers");d=LuaStyle.view(p.now);
        check(d.role.equals("三宅环奈")&&d.skin.equals("Lucid Dream"));check(d.head.equals("一色清美 · Radiant Prayers"));
        String frame=c.group("D头像框").keySet().iterator().next(), title=c.group("D称号").keySet().iterator().next();
        p.now.items.put("称号",title);p.now.items.put("头像框",frame);d=LuaStyle.view(p.now);check(d.title.equals(title)&&d.frame.equals(frame));
        p.now.matchTitle="默认";p.now.matchFrame="默认";p.save("联动");String text=w.encode(true);
        w=decode(c,text);p=w.current();check(w.encode(true).equals(text));d=LuaStyle.view(p.now);check(d.title.equals("默认")&&d.frame.equals("默认"));
        p.sync();check(LuaStyle.view(p.now).skin.equals("Radiant Prayers"));
        p.apply("旧方案");check(p.now.matchRole==null&&p.now.matchTitle==null&&p.now.skin.equals("Lucid Dream"));
        p.apply("联动");check(p.now.matchRole.equals("三宅环奈")&&p.now.role.equals(START));
        p.select("三宅环奈");p.wear("Summer Break");check(LuaStyle.view(p.now).skin.equals("Summer Break"));
        p.match("三宅环奈","Lucid Dream");check(p.now.skin.equals("Lucid Dream"));
        p.select(START);check(p.now.skin.equals("Radiant Prayers"));
        p.now.items.put("头像","Popuko");check(LuaStyle.view(p.now).head.equals("Popuko"));
        p.add("R","星🌟");p.select("星🌟");check(p.now.role.equals("星🌟"));
        reject(c,text.replace("MATCH\t三宅环奈\tLucid Dream","MATCH\t一色清美\tLucid Dream"));
        reject(c,text.replace("FRAME\t默认","FRAME\t不存在"));
        reject(c,text.replace("TITLE\t默认","TITLE\t默认\nTITLE\t默认"));
        reject(c,text.replace("RCS-ANDROID-4","RCS-ANDROID-2"));
        System.out.println("Lua checks passed: "+count);
    }
}

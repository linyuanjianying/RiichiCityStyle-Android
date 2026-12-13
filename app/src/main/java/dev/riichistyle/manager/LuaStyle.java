package dev.riichistyle.manager;

import java.io.*;
import org.luaj.vm2.*;
import org.luaj.vm2.compiler.LuaC;
import static dev.riichistyle.manager.Wardrobe.*;

/** Only the packaged script is compiled. Imported names are string data. */
final class LuaStyle {
    private static LuaValue dispatch;
    static synchronized void init(InputStream asset) throws IOException {
        try(InputStream in=asset) {
            if(dispatch!=null)return;
            Globals g=new Globals();
            LuaC.install(g);
            dispatch=g.load(in,"@wardrobe.lua","t",g).call().checkfunction();
        }
    }
    private static LuaTable pair(String role,String skin){
        LuaTable r=new LuaTable();r.set("role",role);r.set("skin",skin);return r;
    }
    private static LuaTable state(Look l){
        LuaTable s=new LuaTable();s.set("hall",pair(l.role,l.skin));
        if(l.matchRole!=null)s.set("match",pair(l.matchRole,l.matchSkin));
        return s;
    }
    private static void remember(Profile p,LuaValue r){
        if(!r.isnil())p.recent.put(r.get("role").checkjstring(),r.get("skin").checkjstring());
    }
    static synchronized void update(Profile p,String op,String role,String skin){
        Look l=p.now;LuaTable input=state(l);
        input.set("star",LuaValue.valueOf(p.stars.contains(l.role)));
        LuaValue s=dispatch.call(input,LuaValue.valueOf(op),pair(role,skin));
        if(op.equals("star")){
            if(s.get("star").toboolean())p.stars.add(l.role);else p.stars.remove(l.role);
            return;
        }
        LuaValue hall=s.get("hall"),match=s.get("match");
        l.role=hall.get("role").checkjstring();l.skin=hall.get("skin").checkjstring();
        l.matchRole=match.isnil()?null:match.get("role").checkjstring();
        l.matchSkin=match.isnil()?null:match.get("skin").checkjstring();
        remember(p,s.get("recent"));remember(p,s.get("otherRecent"));
    }
    private static LuaTable equipment(Look look){
        LuaTable slots=new LuaTable();
        for(int i=0;i<SLOTS.size();i++){
            String item=look.items.get(SLOTS.get(i));
            if(item!=null)slots.set(i+1,LuaValue.valueOf(item));
        }
        return slots;
    }
    static synchronized void applyPart(Profile p,Look source,String part){
        Look l=p.now;
        LuaTable s=state(l);
        s.set("items",equipment(l));s.set("sourceItems",equipment(source));
        s.set("source",pair(source.role,source.skin));
        if(source.matchRole!=null)s.set("sourceMatch",pair(source.matchRole,source.matchSkin));
        dispatch.call(s,LuaValue.valueOf("part"),LuaValue.valueOf(part));
        LuaValue hall=s.get("hall"),match=s.get("match");
        l.role=hall.get("role").checkjstring();l.skin=hall.get("skin").checkjstring();
        l.matchRole=match.isnil()?null:match.get("role").checkjstring();
        l.matchSkin=match.isnil()?null:match.get("skin").checkjstring();
        if(s.get("identity").toboolean()){l.matchTitle=source.matchTitle;l.matchFrame=source.matchFrame;}
        for(int i=0;i<SLOTS.size();i++){
            LuaValue item=s.get("items").get(i+1);
            if(item.isnil())l.items.remove(SLOTS.get(i));else l.items.put(SLOTS.get(i),item.checkjstring());
        }
        remember(p,s.get("recent"));
    }
    static synchronized String pick(java.util.Collection<String> options,String previous,java.util.Random random){
        LuaTable s=new LuaTable(), pool=new LuaTable();int index=1;
        for(String value:options)pool.set(index++,LuaValue.valueOf(value));
        s.set("options",pool);s.set("previous",previous);s.set("ticket",random.nextInt(Integer.MAX_VALUE));
        return dispatch.call(s,LuaValue.valueOf("pick")).checkjstring();
    }
    static final class Display {
        final String role,skin,head,title,frame;
        Display(LuaValue d){role=d.get("role").checkjstring();skin=d.get("skin").checkjstring();
            head=d.get("head").checkjstring();title=d.get("title").checkjstring();frame=d.get("frame").checkjstring();}
    }
    static synchronized Display view(Look l){
        LuaTable s=state(l);String head=l.items.getOrDefault("头像","默认");
        s.set("head",head);s.set("followHead",LuaValue.valueOf(FOLLOW.equals(head)));
        s.set("title",l.items.getOrDefault("称号","默认"));s.set("frame",l.items.getOrDefault("头像框","默认"));
        if(l.matchTitle!=null)s.set("matchTitle",l.matchTitle);
        if(l.matchFrame!=null)s.set("matchFrame",l.matchFrame);
        return new Display(dispatch.call(s,LuaValue.valueOf("view")).get("display"));
    }
}

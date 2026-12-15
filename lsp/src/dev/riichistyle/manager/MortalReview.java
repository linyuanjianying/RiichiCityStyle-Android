package dev.riichistyle.manager;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.json.*;

/** Offline second opinion. One durable slot per player count, independent of Akagi. */
final class MortalReview {
    private static native byte[] evaluate(byte[] request,MortalOnnx onnx) throws Exception;
    private static native void clear();
    private static boolean loaded;
    private static void load() throws IOException {
        if(loaded)return;
        try {System.loadLibrary("cityreview");loaded=true;}
        catch(LinkageError e){throw new IOException("当前平台无法加载 Mortal",e);}
    }
    static File slot(File dir,int players){return new File(dir,"mortal-"+players+"p.policy");}
    static synchronized void reset(File dir,int players) throws Exception {
        Files.deleteIfExists(slot(dir,players).toPath());
        if(loaded)clear();
    }
    private static boolean checkpoint(File f) throws IOException {
        try(DataInputStream in=new DataInputStream(new FileInputStream(f))){return in.readInt()==0x504b0304;}
    }
    static String status(File dir,int players){
        File file=slot(dir,players);
        if(!file.exists())return "未启用";
        try{return (checkpoint(file)?"PTH":"ONNX")+" · "+(file.length()+1023)/1024+" KiB";}
        catch(IOException e){return "模型不可读";}
    }
    private static String name(int t,boolean red){
        if(t>=27)return "ESWNPFC".substring(t-27,t-26);
        return Hand.name(t)+(red?"r":"");
    }
    static JSONObject request(Replay r,int channels,String path) throws Exception {
        Hand h=new Hand(r);
        JSONArray tiles=new JSONArray();
        for(int i=0;i<34;i++)for(int j=0;j<h.tiles[i];j++)tiles.put(name(i,j<h.red[i]));
        return new JSONObject().put("players",r.players).put("seat",r.absoluteSeat).put("wind",r.seatWind)
            .put("hand",tiles).put("channels",channels).put("path",path).put("events",r.prefix())
            .put("from",r.response()?(r.absoluteSeat+r.offeredBy)%r.players:-1)
            .put("tile",r.response()?name(r.lastDiscard,r.redDiscard):"");
    }
    static JSONArray run(JSONObject request,MortalOnnx model) throws Exception {
        load();
        byte[] out=evaluate(request.toString().getBytes(StandardCharsets.UTF_8),model);
        if(out==null)throw new IOException("模型、牌谱状态或可选动作不匹配");
        JSONArray values=new JSONArray(new String(out,StandardCharsets.UTF_8));
        if(values.length()==0)throw new IOException("没有可比较的动作");
        return values;
    }
    static synchronized JSONArray predict(File f,Replay r) throws Exception {
        if(checkpoint(f))return run(request(r,0,f.getAbsolutePath()),null);
        try(MortalOnnx model=new MortalOnnx(f,r.players)){
            return run(request(r,model.channels,""),model);
        }
    }
    // Validate against a real decision, including its legal mask, before replacing a model.
    static void install(File dir,InputStream input,Replay r)throws Exception{
        install(dir,input,r,null);
    }
    static synchronized void install(File dir,InputStream input,Replay r,ImportTrace trace)throws Exception{
        File temp=ImportTrace.stage(input,dir,PolicyStore.MAX,trace);
        try{
            if(r==null || r.afterCall || r.response())throw new IOException("请先选择本人摸牌的局面");
            if(loaded)clear();
            boolean pth=checkpoint(temp);
            if(trace!=null){
                trace.format(pth?ImportTrace.Format.PTH:ImportTrace.Format.ONNX);
                trace.step(ImportTrace.Stage.VALIDATE);
            }
            try(MortalOnnx model=pth?null:new MortalOnnx(temp,r.players)){
                JSONObject request=request(r,pth?0:model.channels,pth?temp.getAbsolutePath():"");
                if(trace!=null)trace.step(ImportTrace.Stage.INFER);
                run(request,model);
            }
            if(trace!=null)trace.step(ImportTrace.Stage.SAVE);
            Files.move(temp.toPath(),slot(dir,r.players).toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{if(loaded)clear();temp.delete();}
    }
    private static String describe(JSONObject a,int seat)throws Exception{
        String tile=a.optString("pai","");
        JSONArray used=a.optJSONArray("consumed");
        StringJoiner group=new StringJoiner(" ");
        if(used!=null)for(int i=0;i<used.length();i++)group.add(used.getString(i));
        switch(a.getString("type")){
            case "Dahai":return (a.getBoolean("tsumogiri")?"摸切 ":"手切 ")+tile;
            case "Reach":return "立直 "+tile;
            case "Kita":return "拔北";
            case "Kakan":return "加杠 "+tile;
            case "Ankan":return "暗杠 "+group;
            case "Daiminkan":return "明杠 "+tile;
            case "Chi":return "吃 "+tile+"（"+group+"）";
            case "Pon":return "碰 "+tile+"（"+group+"）";
            case "Hora":return a.getInt("target")==seat?"自摸":"荣和";
            case "Kyushu":return "九种九牌";
            case "Pass":return "跳过";
            default:throw new IOException("动作类型不明");
        }
    }
    static String comparison(File dir,Replay r){return comparison(dir,r,true);}
    static String comparison(File dir,Replay r,boolean enabled){
        if(!enabled || r==null)return "";
        File f=slot(dir,r.players);if(!f.isFile())return "";
        try{
            JSONArray rows=predict(f,r);
            StringBuilder out=new StringBuilder("Mortal · 实验性复盘参考\n");
            for(int i=0;i<rows.length();i++){
                JSONObject a=rows.getJSONArray(i).getJSONObject(0);
                if("Hora".equals(a.getString("type")) && r.response() && !new ResponseOptions(new Hand(r),r).canRon)
                    throw new IOException("荣和资格不一致");
                out.append(i+1).append(". ").append(describe(a,r.absoluteSeat)).append('\n');
            }
            return out.append('\n').toString();
        }catch(Exception|LinkageError|OutOfMemoryError e){return "Mortal 本局面不可用，保留下方常规复盘。\n\n";}
    }
}

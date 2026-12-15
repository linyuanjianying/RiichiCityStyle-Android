package dev.riichistyle.manager;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static dev.riichistyle.manager.ReplayTest.*;

public final class ResponseTest {
    private static final String READY="1p 2p 3p 4p 5p 6p 7p 8p 9p 1s 2s 3s E";
    private static String origin(boolean three,String tiles){
        return start(three).replace(hand("1m 9m 1p 2p 3p 5pr 6p 7p 1s 2s 3s E E"),hand(tiles));
    }
    static String play(int a,String t){return draw(a,"?")+cut(a,t);}
    static List<Replay> read(String data)throws Exception{
        return Replay.read(new ByteArrayInputStream(data.replace('\'', '"').getBytes(StandardCharsets.UTF_8)),1,true);
    }
    static void check(boolean b,String msg){if(!b)throw new AssertionError(msg);}
    static ResponseOptions options(Replay r){return new ResponseOptions(new Hand(r),r);}
    static String rank(Replay r,int idx){
        float[] y=new float[r.players==3?60:82]; y[idx]=20;
        return options(r).describe(y);
    }
    static String hora(int seat,int from){return "{'type':'hora','actor':"+seat+",'target':"+from+"}\n";}
    static void endings(boolean three)throws Exception{
        String first=origin(three,READY)+play(0,"E");
        Replay pending=read(first).get(0),pass=read(first+draw(1,"N")).get(0);
        Replay other=read(first+hora(2,0)).get(0);
        Replay win=read(first+hora(2,0)+hora(1,0)).get(0);
        check(pending.actual().isEmpty() && pass.actual().contains("无人响应"),"incomplete vs continued");
        check(other.actual().contains("选择未知") && win.actual().equals("荣和"),"double ron");
        check(read(first+hora(1,0)+hora(2,0)).get(0).actual().equals("荣和"),"reverse double ron");
        check(rank(win,three?56:79).startsWith("1. 荣和") && rank(win,three?58:81).startsWith("1. 跳过"),"ron/pass index");
        int n=three?3:4;
        try(InputStream weights=new FileInputStream("app/src/main/assets/akagi/akagi"+n+"p.safetensors")){
            Akagi model=new Akagi(n,weights);
            float[] baseline=null;String previous=null;
            for(Replay r:Arrays.asList(pending,other,pass,win)){
                Hand h=new Hand(r);float[] x=model.encode(h,r);int w=model.width;
                check(h.drawn==-1 && !r.afterCall && r.offeredBy==n-1,"relative seat");
                for(int i=5*w;i<6*w;i++)check(x[i]==0,"fake draw");
                check(x[6*w+model.index(27)]==1 && x[(9+5*n)*w+model.index(27)]==1,"wait/offer features");
                if(baseline==null)baseline=x;
                check(Arrays.equals(baseline,x),"future information leak");
                Review report=new Review(h,r,model,model::predict,"Akagi",new String[]{"上家","对家","下家"});
                String text=report.text.replaceFirst("(?m)^实战：.*\\n","");
                if(previous==null)previous=text;
                check(!report.fallback && text.equals(previous) && text.contains("响应排序"),text);
            }
        }
    }
    static void furiten()throws Exception{
        String begin=origin(false,READY)+play(0,"S")+draw(1,"9m");
        String cycle=play(2,"E")+play(3,"E")+play(0,"W")+draw(1,"1m")+cut(1,"1m")+play(2,"E");
        List<Replay> p=read(begin+cut(1,"9m")+cycle);
        check(p.size()==5 && options(p.get(1)).canRon && rank(p.get(2),79).contains("同巡振听"),"same turn");
        Replay fourth=p.get(4);
        check(new Hand(fourth).visible[27]==4 && options(fourth).canRon,"ron on last copy after own draw");
        List<Replay> locked=read(begin+"{'type':'reach','actor':1}\n"+cut(1,"9m")+"{'type':'reach_accepted','actor':1}\n"+cycle);
        check(rank(locked.get(4),79).contains("立直后振听") && !options(locked.get(4)).canRon,"permanent furiten");
        String accepted=begin+"{'type':'reach','actor':1}\n"+cut(1,"9m")+"{'type':'reach_accepted','actor':1}\n"+cycle;
        for(Replay frame:Arrays.asList(locked.get(3),load(accepted).get(1))){
            String card=new ScoreCard(new Hand(frame),frame).render();
            check(card.contains("立直荣和  立直后振听") && card.contains("立直自摸  "),card);
        }
        String own=origin(false,READY)+play(0,"N")+draw(1,"E")+cut(1,"E")+play(2,"E");
        Replay forbidden=read(own).get(1);
        check(!options(forbidden).canRon && rank(forbidden,79).contains("弃牌振听"),"discard furiten");
    }
    static void calls(boolean three)throws Exception{
        String base=origin(three,"5p 5p 5p 2p 3p 4p 6p 7p 8p 1s 3s E E")+play(0,"5pr");
        String kan="{'type':'daiminkan','actor':1,'target':0,'pai':'5pr','consumed':['5p','5p','5p']}\n";
        Replay r=read(base+kan+draw(1,"9s")).get(0);
        check(r.actual().equals("明杠 0p") && rank(r,three?35:55).startsWith("1. 明杠"),"kan identity");
        String s=rank(r,three?28:41);
        check(s.startsWith("1. 碰") && s.contains("吃")==!three,s);
        if(!three){
            check(rank(r,38).startsWith("1. 吃（6p、7p）"),"chi low");
            check(rank(r,39).startsWith("1. 吃（4p、6p）"),"chi middle");
            check(rank(r,40).startsWith("1. 吃（3p、4p）"),"chi high");
            String other=origin(false,"5p 5p 5p 2p 3p 4p 6p 7p 8p 1s 3s E E")+play(0,"S")+draw(1,"9m")+cut(1,"9m")+play(2,"5pr");
            check(!rank(read(other).get(1),38).contains("吃"),"chi from wrong seat");
            String stolen=origin(false,"1m 9m 1p 2p 3p 5pr 6p 7p 1s 2s 3s E E")+play(0,"4p")
                +"{'type':'pon','actor':2,'target':0,'pai':'4p','consumed':['4p','4p']}\n";
            check(read(stolen).get(0).actual().contains("他家碰，本人选择未知"),"other player's call");
        }
    }
    static List<Replay> city(String name,int seat,boolean responses)throws Exception{
        try(InputStream in=new FileInputStream("examples/riichi-city-"+name+".jsonl")){
            return CityRecord.read(in,seat,responses);
        }
    }
    static void examples()throws Exception{
        for(String name:new String[]{"calls","sanma"}){
            int seat=name.equals("calls")?1:0;
            List<Replay> base=city(name,seat,false),expanded=city(name,seat,true);
            int i=0;List<String> results=new ArrayList<>();
            for(Replay r:expanded){
                if(r.response()){results.add(r.actual());continue;}
                Replay old=base.get(i++);
                check(old.hand.equals(r.hand)&&old.title.equals(r.title)&&old.actual().equals(r.actual()),"changed base order");
            }
            check(i==base.size() && i==(seat==1?4:3),"default order");
            if(seat==1)check(results.contains("吃 1p") && results.contains("碰 5p"),results.toString());
        }
    }
    static void presentation() throws Exception {
        try(InputStream weights=new FileInputStream("app/src/main/assets/akagi/akagi4p.safetensors")){
            Akagi model=new Akagi(4,weights);
            String[] names={"上家","对家","下家"};
            String base=origin(false,"1m 2m 3m 4m 5m 6m 3p 4p 6s 7s 8s 2s 2s");
            for(boolean red:new boolean[]{false,true}){
                Replay r=read(base+play(0,red?"5pr":"5p")).get(0);
                Review report=new Review(new Hand(r),r,model,model::predict,"Akagi",names);
                String text=report.text;
                check(report.recordOnly.contains("牌河") && !report.recordOnly.contains("荣和参考")
                    && !report.recordOnly.contains("番") && !report.recordOnly.contains("符")
                    && !report.recordOnly.contains("响应排序"),report.recordOnly);
                String points=red?"2000点 · 2番30符":"1000点 · 1番30符";
                check(text.contains("荣和参考 · "+points) && text.contains("宝牌×1")==red,text);
                check(!text.contains("番点参考") && !text.contains("自摸") && text.indexOf("点 ·")==text.lastIndexOf("点 ·"),text);
            }
            String noYaku=origin(false,"1m 2m 3m 4m 5m 6m 4p 6p 6s 7s 8s 2s 2s")+play(0,"5pr");
            String missed=origin(false,READY)+play(0,"S")+draw(1,"9m")+cut(1,"9m")+play(2,"E")+play(3,"E");
            for(Replay r:Arrays.asList(read(noYaku).get(0),read(missed).get(2))){
                String text=new Review(new Hand(r),r,model,model::predict,"Akagi",names).text;
                check(text.contains(r.missedRon?"同巡振听":"无役") && !text.contains("荣和") && !text.contains("番点参考"),text);
            }
        }
    }
    public static void main(String[] args)throws Exception{
        endings(false);endings(true);furiten();calls(false);calls(true);examples();presentation();
        System.out.println("ResponseTest OK (both formats, pass/ron/calls, furiten, model isolation)");
    }
}

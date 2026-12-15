package dev.riichistyle.manager;

import java.io.*;
import java.util.*;
import static dev.riichistyle.manager.ReplayTest.*;

public final class TurnTest {
    static String startWith(int n,String tiles,String first){
        return start(n==3).replace(hand("1m 9m 1p 2p 3p 5pr 6p 7p 1s 2s 3s E E"),hand(tiles))
            +draw(0,"?")+cut(0,first);
    }
    static String report(Replay r,Akagi net,int action){
        try{
            return new Review(new Hand(r),r,net,x->{float[] y=new float[net.outputs];y[action]=12;return y;},"测试",new String[]{"上","对","下"}).text;
        }catch(Exception e){throw new AssertionError(e);}
    }
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static void run(int n)throws Exception{
        Akagi net;
        try(InputStream in=new FileInputStream("app/src/main/assets/akagi/akagi"+n+"p.safetensors")){net=new Akagi(n,in);}
        String ready="1p 2p 3p 4p 5p 6p 7p 8p 9p 1s 2s 3s E";
        Replay drawFrame=load(startWith(n,ready,"S")+draw(1,"N")).get(0);
        int reach=n==3?27:37;
        String text=report(drawFrame,net,reach);
        check(text.contains("按模型排序\n立直（"),text);
        check(text.contains("拔北")== (n==3),text);
        if(n==3)check(report(drawFrame,net,59).contains("按模型排序\n拔北"),"kita id");
        int[] calls={0};
        Hand candidate=new Hand(drawFrame);
        Review tied=new Review(candidate,drawFrame,net,x->new float[net.outputs],"tied",new String[]{"上","对","下"});
        check(tied.drill(0,null).equals("切 1p"),"equal scores must prefer the smaller action id");
        float[] original=net.encode(candidate,drawFrame);
        String[] aliases={"上家","对家","下家"};
        Review retry=new Review(candidate,drawFrame,net,x->{
            calls[0]++;
            if(calls[0]==2){
                check(x[(9+2*n)*net.width]==1 && x[(18+5*n)*net.width]==1,"declaration flags");
                throw new IOException("second pass failed");
            }
            float[] y=new float[net.outputs];y[net.index(9)]=100;
            return y;
        },"custom",aliases);
        Review baseline=new Review(candidate,drawFrame,net,net::predict,"内置 Akagi",aliases);
        check(calls[0]==2 && retry.fallback && retry.text.replace("自定义推理失败，已回退","").equals(baseline.text),"mixed model fallback");
        check(Arrays.equals(original,net.encode(candidate,drawFrame)) && !drawFrame.riichi[0],"mutated snapshot");
        String outside="1m 9m 1s 9s 1p 9p E S W 2s 3s 6p 7p";
        String opening=startWith(n,outside,"F")+draw(1,"5s");
        int abort=n==3?57:80;
        check(report(load(opening).get(0),net,abort).contains("按模型排序\n九种九牌"),"nine terminals");
        String later=opening+cut(1,"5s");
        for(int i=2;i<=n;i++)later+=draw(i%n,"?")+cut(i%n,"P");
        check(!report(load(later+draw(1,"8s")).get(1),net,abort).contains("九种九牌"),"not first turn");
        drawFrame.scores[0]=900;
        check(!report(drawFrame,net,reach).contains("立直（"),"low score");
        drawFrame.riichi[0]=true;
        Review locked=new Review(new Hand(drawFrame),drawFrame,net,x->{throw new AssertionError("ranked after riichi");},"test",aliases);
        check(locked.drill(10,null).isEmpty() && locked.text.contains("仅可摸切"),"practice changed riichi");
        String base="5p 5pr 5p 1p 2p 3p 1s 2s 3s 8s 9s E E";
        int kan=(n==3?29:42)+net.index(13);
        Replay four=load(startWith(n,base,"S")+draw(1,"5p")).get(0);
        check(report(four,net,kan).contains("按模型排序\n暗杠 5p"),"ankan index");
        Review special=new Review(new Hand(four),four,net,x->{
            float[] y=new float[net.outputs];y[kan]=10;return y;
        },"test",aliases);
        check(special.drill(10,new Random(7)).isEmpty(),"randomized a kan");
        Review drill=new Review(new Hand(four),four,net,x->{
            float[] y=new float[net.outputs];y[net.index(9)]=10;return y;
        },"test",aliases);
        check(drill.drill(0,null).equals("切 1p"),"lost model pick");
        Map<String,Integer> picks=new HashMap<>();
        for(int i=0;i<14;i++){
            final int position=i;
            Random controlled=new Random(){
                public int nextInt(int bound){
                    if(bound==10)return 9;
                    check(bound==14,"wrong physical hand size");return position;
                }
            };
            check(drill.drill(9,controlled).equals("切 1p"),"randomness threshold");
            String choice=drill.drill(10,controlled);
            picks.merge(choice,1,Integer::sum);
            check(choice.equals(drill.withNames(aliases,aliases).drill(10,controlled)),"rename changed drills");
        }
        check(Integer.valueOf(1).equals(picks.get("切 0p")) && Integer.valueOf(3).equals(picks.get("切 5p")),"red five sampling");
        check(drill.text.contains("1.  切 1p"),"drill changed original ranking");
        String pon=startWith(n,base,"5p")+"{'type':'pon','actor':1,'target':0,'pai':'5p','consumed':['5p','5pr']}\n";
        String next=pon+"{'type':'dahai','actor':1,'pai':'9s','tsumogiri':false}\n";
        for(int i=2;i<=n;i++)next+=draw(i%n,"?")+cut(i%n,"S");
        List<Replay> frames=load(next+draw(1,"9m"));
        Replay p=frames.get(0);
        check(p.afterCall && p.title.endsWith("碰5p后") && p.actual().equals("手切 9s"),p.title);
        Hand h=new Hand(p);check(h.drawn==-1 && h.tiles[13]==1,"pon hand");
        for(Hand.Choice c:h.choices)check(c.tile!=13,"pon kuikae");
        float[] x=net.encode(h,p);
        for(int j=5*net.width;j<7*net.width;j++)check(x[j]==0,"fictitious draw");
        check(Arrays.equals(x,net.encode(h,load(pon).get(0))),"future action changed features");
        String review=report(p,net,net.index(13));
        check(!review.contains("切 5p") && !review.contains("特殊动作") && !review.contains("当前自摸"),review);
        String kakan=report(frames.get(1),net,kan);
        check(kakan.contains("按模型排序\n加杠 5p") && !kakan.contains("立直（"),kakan);
        String chi=startWith(n,"1p 2p 3p 4p 5p 6p 7p 8p 9p 1s 2s 3s E","1p")
                +"{'type':'chi','actor':1,'target':0,'pai':'1p','consumed':['2p','3p']}\n";
        if(n==3){reject(chi);return;}
        Replay c=load(chi).get(0);
        check(c.title.endsWith("吃1p后") && c.forbidden(9) && c.forbidden(12) && !c.forbidden(13),c.title);
        for(Hand.Choice choice:new Hand(c).choices)check(choice.tile!=9 && choice.tile!=12,"chi kuikae");
        check(!report(c,net,12).contains("切 4p"),"filtered ranking");
        Review afterChi=new Review(new Hand(c),c,net,net::predict,"test",aliases);
        Random random=new Random(421);
        for(int i=0;i<1000;i++){
            String pick=afterChi.drill(10,random);
            check(!pick.isEmpty() && !pick.equals("切 1p") && !pick.equals("切 4p"),"practice ignored kuikae");
        }
    }
    private static void sample() throws Exception {
        try(InputStream file=new FileInputStream("examples/riichi-city-calls.jsonl");
            InputStream weights=new FileInputStream("app/src/main/assets/akagi/akagi4p.safetensors")){
            Akagi net=new Akagi(4,weights);
            List<Replay> frames=CityRecord.read(file,1);
            check(frames.size()==4,"expected four decisions");
            String[] actions={"手切 9m","手切 1m","加杠","手切 4p"};
            for(int i=0;i<frames.size();i++){
                Replay r=frames.get(i);
                check(r.afterCall==(i<2) && actions[i].equals(r.actual()),r.title+" / "+r.actual());
                Hand h=new Hand(r);
                Review review=new Review(h,r,net,net::predict,"Akagi",new String[]{"上家","对家","下家"});
                check(!review.fallback && review.text.contains("实战："+actions[i]),review.text);
                if(i==0)check(r.forbidden(9) && r.forbidden(12) && !review.text.contains("切 4p"),review.text);
                if(i==2)check(!r.ownGroups[1].kan && review.text.contains("加杠 5p"),review.text);
                if(i==3)check(r.ownGroups[1].kan && r.ownGroups[1].reds==1 && h.drawn==10,r.title);
            }
        }
    }
    public static void main(String[] args)throws Exception{run(3);run(4);sample();System.out.println("TurnTest OK (4 example frames)");}
}

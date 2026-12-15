package dev.riichistyle.manager;

import java.io.*;
import java.util.*;
import dev.riichistyle.manager.Replay.Group;

public final class ScoreTest {
    static void check(boolean ok,String detail){if(!ok)throw new AssertionError(detail);}
    static WaitScore.Score calc(String tiles,int win,int seat,boolean tsumo,boolean reach,Group... groups){
        Hand h=new Hand(4,tiles,"","");
        return new WaitScore(h.tiles,groups,win,4,seat,0,0,Arrays.stream(h.red).sum(),h.dora,tsumo,reach).evaluate();
    }
    static void expect(WaitScore.Score s,int han,int fu,int points){
        check(s.points==points && s.han==han && s.fu==fu,s+" expected "+han+"/"+fu+"/"+points);
    }
    static void reference() throws Exception {
        BufferedReader in=new BufferedReader(new InputStreamReader(System.in,"UTF-8"));
        int total=0,errors=0;
        for(String line;(line=in.readLine())!=null;){
            int[] p=Arrays.stream(line.split(" ")).mapToInt(Integer::parseInt).toArray();
            int[] counts=new int[34],markers=new int[34];
            for(int i=0;i<14;i++)counts[p[i]]++;
            if(p[18]>=0)markers[p[18]]=1;
            WaitScore.Score s=new WaitScore(counts,new Group[0],p[13],4,p[14],p[15],0,0,markers,p[16]!=0,p[17]!=0).evaluate();
            total++;
            if(s.points!=p[19] || (s.yakuman==0 && s.points!=0 && (s.han!=p[20]||s.fu!=p[21]))){
                if(errors++<8)System.err.println(line+" got "+s);
            }
        }
        System.out.println("Reference comparisons: "+total+", differences: "+errors);
        check(total>0 && errors==0,"differential test failed");
    }
    public static void main(String[] args)throws Exception{
        if(args.length>0){reference();return;}
        // Identical point caps, but one interpretation has more fu.
        Hand first=new Hand(4,"111123555m123p88s","","9m");
        expect(new WaitScore(first.tiles,new Group[0],0,4,0,1,0,0,first.dora,false,true).evaluate(),5,50,12000);
        Hand second=new Hand(4,"11123333444p555z","","9p");
        for(int reach=0;reach<=1;reach++)
            expect(new WaitScore(second.tiles,new Group[0],31,4,2,0,0,0,second.dora,true,reach==1).evaluate(),10+reach,50,reach==0?16000:24000);
        String pinfu="123456m456p678s22p";
        expect(calc(pinfu,23,1,false,false),1,30,1000);
        expect(calc(pinfu,23,0,true,false),2,20,2100);
        expect(calc(pinfu,23,0,false,true),2,30,2900);
        expect(calc(pinfu,24,1,false,false),0,0,0);
        expect(calc("1122m3344p5566s77z",33,1,false,false),2,25,1600);
        check(calc("19m19p19s12345677z",33,1,false,false).yakuman==1,"kokushi");
        check(calc("11123456789995m",4,1,false,false).yakuman==1,"nine gates");
        check(calc("111m222p333s44455z",31,0,false,false).yakuman==1,"suuankou");
        expect(calc("123m456p789s22z",0,2,false,false,new Group(31,0,false,false,true)),1,30,1000);
        expect(calc("123m406p789s22z",0,2,false,false,new Group(10,0,true,false,true)),0,0,0);
        expect(calc("123m456p789s22z",0,2,false,true,new Group(31,0,false,true,false)),2,70,4500);
        Hand three=new Hand(3,"123456789p123s11z","","");
        expect(new WaitScore(three.tiles,new Group[0],27,3,1,0,1,0,three.dora,true,false).evaluate(),4,30,5900);
        Hand dead=new Hand(4,"123456789m123p1z","111z","");
        check(new ScoreCard(dead,null).render().contains("仅列理论值"),"dead wait");
        Hand open=new Hand(4,"123456789m1z","","");
        check(new ScoreCard(open,null).render().contains("缺少"),"missing meld details");
        String own="1m 2m 3m 4m 5m 6m 4p 5p 6p 6s 7s 2p 2p";
        String initial=ReplayTest.start(false).replace("1m 9m 1p 2p 3p 5pr 6p 7p 1s 2s 3s E E".replace(" ","','"),own.replace(" ","','"));
        String seq=initial+ReplayTest.draw(0,"?")+ReplayTest.cut(0,"F")+ReplayTest.draw(1,"8s")+ReplayTest.cut(1,"8s");
        for(int i:new int[]{2,3,0})seq+=ReplayTest.draw(i,"?")+ReplayTest.cut(i,"S");
        Replay r=ReplayTest.load(seq+ReplayTest.draw(1,"9m")).get(1);
        String text=new ScoreCard(new Hand(4,r.hand,r.seen,r.dora),r).render();
        check(text.contains("弃牌振听") && text.contains("立直自摸"),text);
        String pon=ReplayTest.start(false).replace("'1m','9m'","'5p','5p'")
                +ReplayTest.draw(0,"?")+ReplayTest.cut(0,"5p")
                +"{'type':'pon','actor':1,'target':0,'pai':'5p','consumed':['5p','5pr']}\n"
                +"{'type':'dahai','actor':1,'pai':'E','tsumogiri':false}\n";
        for(int i:new int[]{2,3,0})pon+=ReplayTest.draw(i,"?")+ReplayTest.cut(i,"S");
        List<Replay> frames=ReplayTest.load(pon+ReplayTest.draw(1,"9m")
                +"{'type':'kakan','actor':1,'pai':'5p','consumed':['5p','5p','5pr']}\n"+ReplayTest.draw(1,"4p"));
        check(frames.size()==3 && frames.get(0).afterCall && frames.get(0).actual().equals("手切 1z"),"pon timing");
        Group before=frames.get(1).ownGroups[0],after=frames.get(2).ownGroups[0];
        check(before.open && !before.kan && before.reds==1 && after.open && after.kan && after.reds==1,"pon upgraded in earlier snapshot");
        check(frames.get(1).actual().equals("加杠") && frames.get(2).actual().isEmpty(),"kakan timing");
        expect(calc("123m789s55522z",0,2,false,false,before),2,30,2000);
        expect(calc("123m789s55522z",0,2,false,false,after),2,40,2600);
        String triple=TurnTest.startWith(4,"1m 2m 3m 4p 5p 6p 7s 8s 9s E E E N","E")
                +"{'type':'pon','actor':1,'target':0,'pai':'E','consumed':['E','E']}\n";
        Hand afterPon=new Hand(ReplayTest.load(triple).get(0));
        for(Hand.Choice choice:afterPon.choices)if(choice.tile==30)
            check(choice.shanten>0 && !choice.improves.contains(27),"cannot wait on a fifth East");
        for(String triplet:new String[]{"4m","P"}){
            String game=TurnTest.startWith(4,"1m 2m 3m 4p 5p 6p 7s 8s E E N "+triplet+" "+triplet,triplet)
                +"{'type':'pon','actor':1,'target':0,'pai':'"+triplet+"','consumed':['"+triplet+"','"+triplet+"']}\n"
                +"{'type':'dahai','actor':1,'pai':'N','tsumogiri':false}\n";
            for(int player:new int[]{2,3,0})game+=ReplayTest.draw(player,"?")+ReplayTest.cut(player,"W");
            Replay frame=ReplayTest.load(game+ReplayTest.draw(1,"9s")).get(1);
            Hand result=new Hand(frame);
            if(triplet.equals("4m"))check(result.shanten==0 && !result.choices.isEmpty()
                    && new ScoreCard(result,frame).render().contains("常规役种下无役"),"no yaku still needs discards");
            else check(result.shanten==-1 && result.choices.isEmpty(),"white dragon tsumo");
        }
        System.out.println("ScoreTest OK");
    }
}

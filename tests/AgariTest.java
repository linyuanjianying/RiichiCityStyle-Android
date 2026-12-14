package dev.riichistyle.manager;

import java.io.*;
import java.util.*;

public final class AgariTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static void near(double a,double b){check(Math.abs(a-b)<1e-7,a+" != "+b);}
    static AgariRate rate(String hand,String seen,String indicator,int... discards){
        Hand h=new Hand(4,hand,seen,indicator);
        int[] river=new int[34];for(int d:discards)river[d]++;
        return new AgariRate(h,h.choices.get(0),river);
    }
    static void compare() throws Exception {
        String start=ReplayTest.start(false)+ReplayTest.draw(0,"?")+ReplayTest.cut(0,"F")+ReplayTest.draw(1,"5sr");
        Replay a=ReplayTest.load(start+ReplayTest.cut(1,"5sr")).get(0);
        Replay b=ReplayTest.load(start+"{'type':'dahai','actor':1,'pai':'9m','tsumogiri':false}\n").get(0);
        Replay c=ReplayTest.load(start).get(0);
        check(a.actual().equals("摸切 0s") && b.actual().equals("手切 9m") && c.actual().isEmpty(),"actual discard");
        try(InputStream f=new FileInputStream("app/src/main/assets/akagi/akagi4p.safetensors")){
            Akagi net=new Akagi(4,f);
            String[] aliases={"上家","对家","下家"};
            float[] expected=null;
            String text=null;
            for(Replay frame:Arrays.asList(c,a,b)){
                Hand h=new Hand(frame.players,frame.hand,frame.seen,frame.dora);
                float[] obs=net.encode(h,frame);
                if(expected==null)expected=obs;
                check(Arrays.equals(expected,obs),"future action in features");
                Review report=new Review(h,frame,net,net::predict,"Akagi",aliases);
                if(text==null)text=report.text;
                check(text.equals(report.text.replaceFirst("(?m)^实战：.*\\n","")),"future action changed recommendation");
                if(frame!=c)check(report.text.contains("实战："+frame.actual()+" · 模型切牌排名第 "),"missing ranking");
            }
        }
        try(InputStream f=new FileInputStream("examples/riichi-city-sanma.jsonl")){
            List<Replay> frames=CityRecord.read(f,0);
            check(frames.get(0).actual().equals("摸切 0s") && frames.get(1).actual().equals("拔北") && frames.get(2).actual().isEmpty(),"kita attribution");
        }
    }
    public static void main(String[] args)throws Exception{
        String east="123456789m123p1z";
        near(rate(east,"","").percent,49.5);
        near(rate(east,"","4z").percent,49.5*35/48);
        near(rate(east,"1z","",27).percent,5.9+5.9-5.9*5.9/100);
        near(rate(east,"11z","").percent,47.5);
        Hand dead=new Hand(4,east,"111z","");
        check(!AgariRate.detail(dead,dead.choices.get(0),null).contains("和牌率"),"dead wait");
        Hand open=new Hand(4,"123456789m1z","","");
        check(!AgariRate.detail(open,open.choices.get(0),null).contains("和牌率"),"open hand");
        String two="123456789m56p11z";
        near(rate(two,"","").percent,(31+36.8-31*36.8/100)*.91);
        near(rate(two,"4444p","",12).percent,48.9);
        near(rate("123456789m46p11z","","4p").percent,31*26/38.0);
        Hand six=new Hand(4,"123456789m456p1z9s","","");
        for(Hand.Choice cut:six.choices)if(cut.tile==26)near(new AgariRate(six,cut,null).percent,49.5);
        check(Akagi.nextDora(0,3)==8 && Akagi.nextDora(8,3)==0 && Akagi.nextDora(33,4)==31,"indicator wrap");
        compare();
        System.out.println("AgariTest OK (rates, action attribution, feature isolation)");
    }
}

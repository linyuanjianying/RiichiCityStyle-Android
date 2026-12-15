package dev.riichistyle.manager;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

public final class RackDocumentTest {
    private static int checks;
    private static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    private static String read(RackDocument doc,String s)throws Exception{
        return doc.read(new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8)));
    }
    private static void reject(RackDocument doc,String s,Class<?> kind)throws Exception{
        try{read(doc,s);throw new AssertionError("unexpected success: "+s.length());}
        catch(Exception e){check(kind.isInstance(e),e.toString());}
    }
    private static List<String> example(String name)throws Exception{
        return Files.readAllLines(Paths.get("examples/riichi-city-"+name+".jsonl"),StandardCharsets.UTF_8);
    }
    private static void city()throws Exception{
        List<String> sanma=example("sanma");
        RackDocument doc=new RackDocument(0);
        String prefix="";
        int[] lengths={14,13,13,13,13,13,14,13,14};
        for(int i=0;i<sanma.size();i++){
            prefix+=sanma.get(i)+"\n";
            String value=read(doc,prefix);
            check(value.contains("手牌 "+lengths[i]+" 张")&&value.contains("赤五筒"),value);
            check(value.equals(read(doc,prefix)),"unchanged file");
            if(i==0)check(value.contains("合发")&&value.contains("赤五条")&&!value.contains(" + "),value);
            if(i>0)check(!value.contains("赤五条"),value);
            if(i==6)check(value.contains("摸牌  北"),value);
            if(i==7)check(value.contains("拔北 1")&&!value.contains("摸牌  北"),value);
            if(i==8)check(value.contains("拔北 1")&&value.contains("摸牌  一万"),value);
        }
        check(sanma.size()==lengths.length,"sanma fixture");
        String end="{\"cmd\":\"cmd_game_end\",\"data\":{}}\n";
        reject(doc,prefix+end.substring(0,12),IOException.class);
        String ended=read(doc,prefix+end);
        check(ended.contains("已结束")&&!ended.contains("赤五"),ended);
        check(read(doc,prefix+end+sanma.get(0)).contains("拔北 0"),"new round");
        reject(doc,prefix,RackDocument.Changed.class);
        reject(doc,prefix+end+sanma.get(0),RackDocument.Changed.class);
        String thirteen=sanma.get(0).replace(",277]","]")+"\n";
        doc=new RackDocument(0);
        check(read(doc,thirteen).contains("手牌 13 张"),"only opening");
        String masked=thirteen+sanma.get(2).replace("user_id\":2","user_id\":1")+"\n";
        String pending=read(doc,masked);
        check(pending.contains("等待补全")&&!pending.contains("手牌 13"),pending);
        String filled=masked+sanma.get(6)+"\n";
        check(read(doc,filled).contains("摸牌  北"),"filled draw");
        check(read(doc,filled+sanma.get(6)).contains("手牌 14 张"),"paired draw");
        reject(doc,filled+sanma.get(6)+"\n"+sanma.get(8),IOException.class);
        doc=new RackDocument(0);read(doc,thirteen);
        reject(doc,thirteen.replace("35000","36000"),RackDocument.Changed.class);
        reject(new RackDocument(3),thirteen,Exception.class);
        reject(new RackDocument(0),"",IOException.class);
        reject(new RackDocument(0),"{\"type\":\"none\"}\n",IllegalArgumentException.class);
        reject(new RackDocument(0),new String(new char[65537]).replace('\0',' '),IOException.class);
        try{new RackDocument(0).read(new ByteArrayInputStream(new byte[8*1024*1024+1]));throw new AssertionError();}
        catch(RackDocument.TooLarge expected){checks++;}
        List<String> four=example("calls");
        int[] counts={13,11,11,10,10,7,7,7,7,7,7,7,8,7,8,7};
        check(four.size()==counts.length,"calls fixture");
        prefix="";doc=new RackDocument(1);
        for(int i=0;i<four.size();i++){
            prefix+=four.get(i)+"\n";
            String v=read(doc,prefix);
            check(v.contains("手牌 "+counts[i]+" 张")&&v.contains("首局南家"),v);
            if(i>=1)check(v.contains("吃  一筒 二筒 三筒"),v);
            if(i==1)check(v.contains("吃碰后无摸牌"),v);
            if(i>=5 && i<13)check(v.contains("碰  赤五筒 五筒 五筒"),v);
            if(i>=13)check(v.contains("明杠  赤五筒 五筒 五筒 五筒")&&!v.contains("碰  "),v);
            if(i==14)check(v.contains("摸牌  二筒"),v);
            if(i==15)check(v.contains("已打出 3 张")&&!v.contains("摸牌  二筒"),v);
        }
    }
    private static void mjai()throws Exception{
        String hidden="[\"?\",\"?\",\"?\",\"?\",\"?\",\"?\",\"?\",\"?\",\"?\",\"?\",\"?\",\"?\",\"?\"]";
        String first="\ufeff{\"type\":\"start_kyoku\",\"bakaze\":\"S\",\"kyoku\":1,\"honba\":0,\"kyotaku\":0,\"oya\":0,\"dora_marker\":\"C\",\"scores\":[35000,35000,35000],\"tehais\":[[\"1m\",\"9m\",\"1p\",\"2p\",\"3p\",\"5pr\",\"5p\",\"7p\",\"1s\",\"2s\",\"E\",\"E\",\"E\"],"+hidden+","+hidden+"]}\r\n";
        RackDocument d=new RackDocument(0);
        String opening=read(d,first);
        check(opening.contains("MJAI")&&opening.contains("赤五筒 五筒")&&opening.contains("南1局"),opening);
        String draw=first+"{\"type\":\"tsumo\",\"actor\":0,\"pai\":\"E\"}\n";
        check(read(d,draw).contains("摸牌  东"),"MJAI draw");
        String kan=draw+"{\"type\":\"ankan\",\"actor\":0,\"consumed\":[\"E\",\"E\",\"E\",\"E\"]}\n";
        String v=read(d,kan);
        check(v.contains("暗杠  东风 东风 东风 东风")&&v.contains("手牌 10 张"),v);
        String replacement=kan+"{\"type\":\"tsumo\",\"actor\":0,\"pai\":\"P\"}\n";
        check(read(d,replacement).contains("摸牌  白"),"replacement");
        String cut=replacement+"{\"type\":\"dahai\",\"actor\":0,\"pai\":\"5pr\",\"tsumogiri\":false}\n";
        String after=read(d,cut);
        check(!after.contains("赤五筒")&&after.contains("五筒")&&after.contains("手牌 10 张"),after);
        check(read(d,cut+"{\"type\":\"ryukyoku\"}\n").contains("已结束"),"draw game");
        reject(new RackDocument(1),first,IOException.class);
        String header="{\"type\":\"start_game\",\"id\":0}\n";
        String round=first.substring(1);
        check(read(new RackDocument(0),header+round).contains("手牌 13 张"),"MJAI identity");
        reject(new RackDocument(0),header.replace(":0",":1")+round,IOException.class);
        reject(new RackDocument(0),first+example("sanma").get(0),IOException.class);
        reject(new RackDocument(0),example("sanma").get(0)+"\n"+round,IOException.class);
        reject(new RackDocument(0),first+"{\"type\":\"none\",\"cmd\":\"cmd_room_end\"}",IOException.class);
        reject(new RackDocument(0),example("sanma").get(0)+"\n{\"type\":\"none\",\"cmd\":\"cmd_game_end\"}",IOException.class);
    }
    public static void main(String[] args)throws Exception{
        city();mjai();System.out.println("RackDocumentTest PASS: "+checks+" checks, City 3p/4p + MJAI");
    }
}

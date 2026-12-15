package dev.riichistyle.manager;

import java.io.InputStream;
import java.util.*;

/** Offline file only. Positions refer to the sorted replay rack. */
public final class RecordView {
    private final List<Replay> frames;
    private final TablePolicy policy;
    public RecordView(InputStream input,int seat,String apk) throws Exception {
        frames=CityRecord.read(input,seat);
        if(frames.isEmpty())throw new IllegalArgumentException("没有可复盘的手牌");
        policy=new TablePolicy(apk);
    }
    public int size(){return frames.size();}
    public static String[] expand(String compact){
        List<String> result=new ArrayList<>();
        int start=0;
        for(int i=0;i<compact.length();i++){
            char suit=compact.charAt(i);
            if(Hand.SUITS.indexOf(suit)<0)continue;
            for(int j=start;j<i;j++)result.add(""+compact.charAt(j)+suit);
            start=i+1;
        }
        return result.toArray(new String[0]);
    }
    public String page(int index){
        Replay r=frames.get(index);
        String[] faces=expand(r.hand);
        StringBuilder text=new StringBuilder().append(index+1).append(" / ").append(size())
            .append(" · ").append(r.players).append(" 人 · 首局座位").append("东南西北".charAt(r.absoluteSeat))
            .append("\n").append("东南西北".charAt(r.roundWind)).append(r.kyoku).append("局 · ").append(r.honba).append("本场 · 第").append(r.turn).append("巡")
            .append("\n宝牌指示 ").append(TablePolicy.names(expand(r.dora))).append(" · 拔北 ").append(r.kita[0])
            .append("\n\n理牌顺序\n");
        for(String face:faces)text.append(TablePolicy.tileName(face)).append(' ');
        if(r.afterCall){
            Replay.Group last=r.ownGroups[r.ownGroups.length-1];
            text.append("\n").append(last.sequence?"吃":"碰").append(TablePolicy.tileName(Hand.name(r.lastDiscard))).append(" · 鸣牌后无摸牌");
        }else text.append("\n摸牌 ").append(TablePolicy.tileName(faces[faces.length-1]));
        text.append("\n\n");
        if(r.riichi[0])return text+"已立直，跳过切牌推荐";
        if(r.afterCall || faces.length!=14)return text+"鸣牌或杠后仅展示手牌";
        long start=System.nanoTime();
        try{
            int choice=policy.review(r,faces);
            if(choice<0)return text+"没有可推荐的切牌";
            return text+"Akagi · 建议切"+TablePolicy.tileName(faces[choice])+" · 第 "+(choice+1)+" 张 · "+(System.nanoTime()-start)/1000000+" ms";
        }catch(Exception | LinkageError e){return text+"模型或局面不可用，已跳过推荐";}
    }
}

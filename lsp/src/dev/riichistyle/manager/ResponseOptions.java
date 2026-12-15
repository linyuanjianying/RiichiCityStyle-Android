package dev.riichistyle.manager;

import java.util.*;

/** RiichiEnv / Akagi action indices. Only observations at the discard are used. */
final class ResponseOptions {
    private final Map<Integer,String> options=new TreeMap<>();
    private String reason="";
    final boolean canRon;
    ResponseOptions(Hand h,Replay r){
        if(!r.response() || h.drawn!=-1 || h.choices.size()!=1 || h.choices.get(0).tile!=-1)
            throw new IllegalArgumentException("缺少响应局面");
        int t=r.lastDiscard;
        boolean three=r.players==3;
        options.put(three?58:81,"跳过");
        Hand.Choice current=h.choices.get(0);
        boolean win=false;
        // The offered copy is already visible. Structural waits include the last copy.
        if(current.shanten==0 && current.improves.contains(t)){
            boolean discarded=false;
            for(int w:current.improves)if(r.rivers[0][w]>0 && h.tiles[w]+r.melds[0][w]<4)discarded=true;
            int[] complete=h.tiles.clone();complete[t]++;
            int reds=r.redDiscard?1:0;
            for(int red:h.red)reds+=red;
            WaitScore.Score score=new WaitScore(complete,r.ownGroups,t,r.players,r.seatWind,r.roundWind,
                    r.kita[0],reds,h.dora,false,r.riichi[0]).evaluate();
            if(discarded)reason="弃牌振听";
            else if(r.missedRon)reason=r.riichi[0]?"立直后振听":"同巡振听";
            else if(score.points==0)reason="常规役种下无役";
            else {win=true;options.put(three?56:79,"荣和");reason="荣和参考 · "+score;}
        }
        canRon=win;
        if(!r.riichi[0] && r.remainingDraws>0 && r.ownGroups.length<4){
            if(h.tiles[t]>=2 && canDiscard(h.tiles,t,-1))options.put(three?28:41,"碰");
            if(h.tiles[t]==3 && r.kans<4)options.put(three?29+(t==0?0:t-7):42+t,"明杠");
            if(!three && r.offeredBy==3 && t<27){
                for(int i=0;i<=2;i++){
                    int start=t-i;
                    if(t%9<i || start%9>6)continue;
                    int a=start+(i==0?1:0),b=start+(i==2?1:2);
                    if(h.tiles[a]>0 && h.tiles[b]>0 && canDiscard(h.tiles,t,start))
                        options.put(38+i,"吃（"+Hand.name(a)+"、"+Hand.name(b)+"）");
                }
            }
        }
    }
    // After taking the two tiles, at least one discard must survive kuikae.
    private static boolean canDiscard(int[] tiles,int called,int start){
        for(int t=0;t<34;t++){
            if(t==called || tiles[t]==0)continue;
            if(start>=0){
                if(t/9==called/9 && ((called==start && t==called+3)||(called==start+2 && t==called-3)))continue;
                if(t>=start && t<=start+2 && tiles[t]==1)continue;
            }
            return true;
        }
        return false;
    }
    boolean hasChoice(){return options.size()>1;}
    boolean relevant(){return hasChoice() || !reason.isEmpty();}
    String describe(float[] y){
        List<Integer> ids=new ArrayList<>(options.keySet());
        if(hasChoice())ids.sort((a,b)->Float.compare(y[b],y[a]));
        StringBuilder b=new StringBuilder();
        for(int i=0;i<ids.size();i++){
            if(i>0)b.append("  /  ");
            b.append(i+1).append(". ").append(options.get(ids.get(i)));
        }
        if(!reason.isEmpty())b.append('\n').append(reason);
        return b.toString();
    }
}

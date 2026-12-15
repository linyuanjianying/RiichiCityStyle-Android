package dev.riichistyle.manager;

/** Offline comparison of winning shapes, before honba, deposits and situational yaku. */
final class ScoreCard {
    private final Hand hand;
    private final Replay replay;
    private final Replay.Group[] groups;
    private final int seat,round,kita;
    private final boolean closed,locked;

    ScoreCard(Hand h, Replay r){
        hand=h;replay=r;groups=r==null?new Replay.Group[0]:r.ownGroups;
        seat=r==null?0:r.seatWind;round=r==null?0:r.roundWind;kita=r==null?0:r.kita[0];
        boolean hidden=true;for(Replay.Group g:groups)hidden&=!g.open;
        closed=hidden;locked=r!=null && r.riichi[0];
    }
    private WaitScore.Score score(int[] tiles,int win,int reds,boolean tsumo,boolean reach){
        return new WaitScore(tiles,groups,win,hand.players,seat,round,kita,reds,hand.dora,tsumo,reach).evaluate();
    }
    private void line(StringBuilder b,int[] tiles,int win,int reds,boolean reach,boolean furiten){
        b.append(reach?"立直":closed?"默听":"副露").append("荣和  ");
        if(furiten)b.append("弃牌振听");
        else if(locked && replay.missedRon)b.append("立直后振听");
        else b.append(score(tiles,win,reds,false,reach));
        b.append('\n').append(reach?"立直":"").append("自摸  ").append(score(tiles,win,reds,true,reach)).append('\n');
    }
    String render(){
        if(hand.shanten>0)return "";
        if(groups.length!=hand.open)return "\n手动输入缺少每组副露和杠的明细，暂不计算番点。\n";
        int reds=0;for(int n:hand.red)reds+=n;
        StringBuilder b=new StringBuilder("\n番点参考 · 自摸为合计，未计本场、供托或里宝\n");
        if(replay==null)b.append("按东一局庄家、此前无弃牌估算\n");
        if(hand.noStandardYaku)b.append("当前自摸  常规役种下无役，未计特殊和牌条件。\n");
        if(hand.shanten<0){
            b.append("当前自摸  ").append(score(hand.tiles,hand.drawn,reds,true,locked)).append('\n');
            return b.toString();
        }
        for(Hand.Choice c:hand.choices){
            if(c.shanten!=0 || (locked && c.tile!=hand.drawn))continue;
            int[] tiles=hand.tiles.clone();int kept=reds;
            String label=c.label();
            if(c.tile>=0){
                boolean red=locked?replay.hand.charAt(replay.hand.length()-2)=='0':hand.red[c.tile]==tiles[c.tile];
                if(red)kept--;
                tiles[c.tile]--;
                if(locked)label="摸切 "+replay.hand.substring(replay.hand.length()-2);
            }
            boolean furiten=false;
            for(int w:c.improves)if(c.tile==w || (replay!=null && replay.rivers[0][w]>0))furiten=true;
            for(int w:c.improves){
                if(tiles[w]+(replay==null?0:replay.melds[0][w])>=4)continue;
                int remain=4-hand.visible[w];
                b.append('\n').append(label).append(" → ").append(Hand.name(w));
                b.append(remain==0?" · 已见四张，仅列理论值":" · 剩 "+remain+" 张").append('\n');
                tiles[w]++;
                if(!locked)line(b,tiles,w,kept,false,furiten);
                if(closed)line(b,tiles,w,kept,true,furiten);
                tiles[w]--;
            }
        }
        return b.toString();
    }
}

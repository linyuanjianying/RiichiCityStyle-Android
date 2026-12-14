package dev.riichistyle.manager;

import java.util.*;

/** Presentation and discard filtering shared by the study screen and review window. */
final class Review {
    interface Policy { float[] run(float[] features) throws Exception; }
    final String text, overlayText, recordOnly;
    final boolean fallback;
    private final Replay frame;
    private final String analysis, record;
    private final String[] drillTiles;

    // Index zero is the original model pick. Remaining entries represent physical
    // tiles, including separate red fives, after applying discard restrictions.
    private static String[] drillTiles(Hand h,List<Hand.Choice> ordered){
        List<String> tiles=new ArrayList<>();
        tiles.add(ordered.get(0).label());
        for(Hand.Choice c:ordered){
            int t=c.tile;
            for(int j=0;j<h.tiles[t];j++)tiles.add("切 "+(j<h.red[t]?"0"+Hand.SUITS.charAt(t/9):Hand.name(t)));
        }
        return tiles.toArray(new String[0]);
    }
    String drill(int level,Random random){
        if(level<0 || level>10)throw new IllegalArgumentException("level");
        if(drillTiles==null)return "";
        if(level==0 || random.nextInt(10)>=level)return drillTiles[0];
        return drillTiles[1+random.nextInt(drillTiles.length-1)];
    }

    Review withNames(String[] aliases,String[] windowAliases){
        if(frame==null)return this;
        return new Review(this,aliases,windowAliases);
    }

    private Review(Review base,String[] aliases,String[] windowAliases){
        frame=base.frame;
        drillTiles=base.drillTiles;
        analysis=base.analysis;
        record=base.record;
        fallback=base.fallback;
        String safe=rivers(frame,windowAliases);
        overlayText=(analysis+safe).trim();
        recordOnly=(record+safe).trim();
        text=Arrays.equals(aliases,windowAliases)?overlayText:(analysis+rivers(frame,aliases)).trim();
    }

    private static TurnOptions.Ranking rank(Hand h,Replay r,Akagi net,Policy policy,List<Hand.Choice> ordered) throws Exception {
        float[] logits=policy.run(net.encode(h,r));
        ordered.sort(Comparator.comparingDouble((Hand.Choice c)->-logits[net.index(c.tile)])
                .thenComparingInt(c->c.tile));
        return TurnOptions.rank(h,r,net,logits,ordered.get(0),policy);
    }

    Review(Hand h, Replay r, Akagi net, Policy policy, String model, String[] aliases) throws Exception {
        this(h,r,net,policy,model,aliases,aliases);
    }

    Review(Hand h, Replay r, Akagi net, Policy policy, String model, String[] aliases,
           String[] windowAliases) throws Exception {
        StringBuilder b=new StringBuilder();
        b.append(r==null?"手动输入":r.title).append("  ·  ").append(h.players).append(" 人\n");
        StringBuilder record=new StringBuilder(b);
        if(r!=null && !r.actual().isEmpty())record.append("实战：").append(r.actual()).append('\n');
        boolean failed=false;
        int actualRank=0;
        String[] practice=null;
        if(r!=null && r.response()){
            ResponseOptions choices=new ResponseOptions(h,r);
            float[] logits=null;
            if(choices.hasChoice()){
                float[] features=net.encode(h,r);
                try{logits=policy.run(features);}
                catch(Exception e){logits=net.predict(features);failed=true;}
                b.append(failed?"自定义推理失败，已回退内置 Akagi":model).append(" · 响应排序\n");
            }
            b.append(choices.describe(logits)).append('\n');
        }else if(h.shanten<0)b.append("已成和牌形。\n");
        else if(h.choices.get(0).tile<0)b.append(AgariRate.detail(h,h.choices.get(0),r)).append('\n');
        else if(r!=null && r.riichi[0]){
            b.append("已立直 · 普通切牌仅可摸切\n");
            for(Hand.Choice choice:h.choices)if(choice.tile==h.drawn)
                b.append(AgariRate.detail(h,choice,r).replace(choice.label(),"摸切 "+r.hand.substring(r.hand.length()-2))).append('\n');
        }else{
            List<Hand.Choice> ordered=new ArrayList<>(h.choices);
            TurnOptions.Ranking actions;
            try{actions=rank(h,r,net,policy,ordered);}
            catch(Exception e){
                // Never combine custom discard logits with a bundled declaration pass.
                failed=true;
                actions=rank(h,r,net,net::predict,ordered);
            }
            if(r!=null && r.afterCall)b.append("吃碰后按标准食替规则过滤切牌\n");
            b.append(actions.text);
            if(actions.ordinary)practice=drillTiles(h,ordered);
            b.append(failed?"自定义推理失败，已回退内置 Akagi":model).append(" · 切牌排序\n");
            for(int i=0;i<ordered.size();i++){
                Hand.Choice c=ordered.get(i);
                if(i<3)b.append(i+1).append(".  ").append(AgariRate.detail(h,c,r)).append('\n');
                if(r!=null && c.tile==r.actualTile())actualRank=i+1;
            }
            b.append("\n牌效排序 · 向听优先，其次剩余进张\n");
            for(Hand.Choice c:h.choices)b.append(AgariRate.detail(h,c,r)).append('\n');
        }
        // ResponseOptions already scores the offered physical tile, including red fives.
        if(r==null || !r.response())b.append(new ScoreCard(h,r).render());
        if(r!=null){
            if(!r.actual().isEmpty()){
                String rank=actualRank>0?" · 模型切牌排名第 "+actualRank+" / "+h.choices.size():"";
                b.insert(b.indexOf("\n")+1,"实战："+r.actual()+rank+"\n");
            }
            if(!h.choices.isEmpty() && h.choices.get(0).tile>=0){
                String defense=Defense.summary(h,r);
                if(!defense.isEmpty())b.append('\n').append(defense).append('\n');
            }
        }
        frame=r;
        drillTiles=practice;
        analysis=b.toString();
        this.record=record.toString();
        String safe=r==null?"":rivers(r,windowAliases);
        overlayText=(analysis+safe).trim();
        text=r==null || Arrays.equals(aliases,windowAliases)?overlayText:(analysis+rivers(r,aliases)).trim();
        recordOnly=(this.record+safe).trim();
        fallback=failed;
    }

    private static final String RIVER_HEADER="\n牌河 · * 摸切，? 切牌方式未知，赤五合并为五\n";
    private static final java.util.regex.Pattern DRAW_DISCARD=java.util.regex.Pattern.compile(
            "(?<![^ ])(?:[1-9][mps]|[1-7]z)\\*(?= |$)");

    // Rendered reports alternate a player heading and a (possibly empty) river.
    // Only inspect tile rows. The same formatter emits the app and both overlay variants.
    static void highlightedCuts(String text, java.util.function.IntConsumer start){
        int header=text.lastIndexOf(RIVER_HEADER);
        if(header<0)return;
        int heading=header+RIVER_HEADER.length();
        java.util.regex.Matcher tile=DRAW_DISCARD.matcher(text);
        for(int seat=0;seat<4 && heading<text.length();seat++){
            int line=text.indexOf('\n',heading);
            if(line<0)return;
            int end=text.indexOf('\n',line+1);
            if(end<0)end=text.length();
            tile.region(line+1,end);
            while(tile.find())start.accept(tile.start());
            heading=end+1;
        }
    }

    private static String rivers(Replay r,String[] aliases){
            StringBuilder b=new StringBuilder(RIVER_HEADER);
            for(int i=0;i<r.players;i++){
                String who=i==0?"本人":aliases[r.players-i-1];
                b.append(who).append("  ").append(r.scores[i]);
                if(r.riichi[i])b.append("  立直");
                if(r.kita[i]>0)b.append("  拔北×").append(r.kita[i]);
                b.append('\n');
                for(int k=0;k<r.discards[i].length;k++)b.append(Hand.name(r.discards[i][k])).append(r.unknownCut[i][k]?"? ":r.tsumogiri[i][k]?"* ":" ");
                b.append('\n');
            }
            return b.toString();
    }
}

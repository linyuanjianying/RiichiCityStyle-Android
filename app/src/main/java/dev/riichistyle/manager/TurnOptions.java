package dev.riichistyle.manager;

import java.util.*;

/** Offline draw choices, using the Akagi native_bot action_codec indices.
 * No client action list is assumed. Only standard, unlocked draw turns are compared.
 */
final class TurnOptions {
    private static final class Option {
        final String label;
        final int index;
        Option(String label,int index){this.label=label;this.index=index;}
    }
    static boolean nineTerminals(Hand h,Replay r){
        if(r==null || r.turn!=1 || r.afterCall || r.response() || r.kans!=0 || h.drawn<0)return false;
        for(int i=0;i<r.players;i++){
            if(r.kita[i]!=0)return false;
            for(int count:r.melds[i])if(count!=0)return false;
        }
        int kinds=0;
        for(int t=0;t<34;t++)if(h.tiles[t]>0 && (t>=27 || t%9==0 || t%9==8))kinds++;
        return kinds>=9;
    }
    static final class Ranking {
        final String text;
        final boolean ordinary;
        Ranking(String text,boolean ordinary){this.text=text;this.ordinary=ordinary;}
    }
    static String describe(Hand h,Replay r,Akagi model,float[] logits,Hand.Choice top,Review.Policy secondPass) throws Exception {
        return rank(h,r,model,logits,top,secondPass).text;
    }
    static Ranking rank(Hand h,Replay r,Akagi model,float[] logits,Hand.Choice top,Review.Policy secondPass) throws Exception {
        if(r==null || r.riichi[0] || r.response() || h.shanten<0)return new Ranking("",false);
        if(r.afterCall || r.remainingDraws<=0)return new Ranking("",true);
        if(h.drawn<0)return new Ranking("",false);
        boolean closed=true;
        for(Replay.Group g:r.ownGroups)if(g.open)closed=false;
        List<Option> options=new ArrayList<>();
        boolean sanma=r.players==3;
        if(closed && r.remainingDraws>=4 && r.scores[0]>=1000){
            List<Hand.Choice> ready=new ArrayList<>();
            for(Hand.Choice c:h.choices)if(c.tile>=0 && c.shanten==0){
                for(int t:c.improves){
                    // A fifth copy tied up in our own kan cannot complete this hand.
                    if(h.tiles[t]-(t==c.tile?1:0)+r.melds[0][t]<4){ready.add(c);break;}
                }
            }
            if(!ready.isEmpty()){
                float[] y=secondPass.run(model.afterDeclaration(model.encode(h,r)));
                ready.sort(Comparator.comparingDouble((Hand.Choice c)->-y[model.index(c.tile)])
                        .thenComparingInt(c->c.tile));
                StringJoiner cuts=new StringJoiner("、");
                for(Hand.Choice c:ready)cuts.add(c.label());
                options.add(new Option("立直（"+cuts+"）",sanma?27:37));
            }
        }
        if(r.kans<4){
            int base=sanma?29:42;
            for(int t=0;t<34;t++)if(h.tiles[t]==4)
                options.add(new Option("暗杠 "+Hand.name(t),base+model.index(t)));
            for(Replay.Group g:r.ownGroups)if(g.open && !g.sequence && !g.kan && h.tiles[g.tile]>0)
                options.add(new Option("加杠 "+Hand.name(g.tile),base+model.index(g.tile)));
        }
        if(sanma && h.tiles[30]>0)options.add(new Option("拔北",59));
        if(nineTerminals(h,r))options.add(new Option("九种九牌",sanma?57:80));
        if(options.isEmpty())return new Ranking("",true);
        Option discard=new Option(top.label(),model.index(top.tile));
        options.add(discard);
        // Match native_bot action_codec even for equal logits from quantized models.
        options.sort((a,b)->logits[a.index]==logits[b.index]
                ? Integer.compare(a.index,b.index) : Float.compare(logits[b.index],logits[a.index]));
        StringJoiner names=new StringJoiner(" ＞ ");
        for(Option o:options)names.add(o.label);
        return new Ranking("特殊动作与首选切牌 · 按模型排序\n"+names+"\n按标准规则推算。立直括号内按模拟宣告后的模型得分排序。\n",
                options.get(0)==discard);
    }
}

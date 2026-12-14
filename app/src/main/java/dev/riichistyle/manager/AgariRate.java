package dev.riichistyle.manager;

import java.util.Locale;

/** Java adaptation of Akagi v3 analysis/agari_rate.rs and data/agari.rs.
 * Copyright 2026 Shinkuan (Apache-2.0), derived from mahjong-helper (MIT).
 * See assets/akagi/NOTICE. Equal rows of the original table are merged.
 */
final class AgariRate {
    private static final double[][] NUMBER={
        {0,11.8,20.3,26.7,31}, {0,14.8,25.5,32,36.8},
        {0,19.2,31.7,38.2,42}, {0,26.3,41.6,50.1,54},
        {0,12.9,24.7,30.9,35.4}, {0,17.2,33.1,43.5,48.9},
        {0,24.9,42.7,51.2,56.5}, {0,36.1,60,67.9,0},
        {0,16.5,35.5,45.4,50}
    };
    private static final double[] TANKI={0,47.5,58,49.5}, HONOR={0,34,52};
    private static int row(int t,boolean[] river){
        int rank=t%9, edge=Math.min(rank,8-rank);
        if(edge<3)return (river[t+(rank<3?3:-3)]?7:3)-edge;
        return (river[t-3]?4:0)+(river[t+3]?4:0);
    }
    private static double combine(double a,double b){return a+b-a*b/100;}

    final boolean furiten;
    final double percent;
    AgariRate(Hand h,Hand.Choice choice,int[] ownRiver){
        if(choice.shanten!=0)throw new IllegalArgumentException("听牌后才可估算");
        boolean[] river=new boolean[34],bonus=new boolean[34];
        for(int i=0;i<34;i++){
            river[i]=i==choice.tile || (ownRiver!=null && ownRiver[i]>0);
            if(h.dora[i]>0)bonus[Akagi.nextDora(i,h.players)]=true;
        }
        // Visible includes the contemplated discard. Do not subtract it a second time.
        int count=0,previous=-1;
        boolean ladder=true,hit=false;
        for(int t:choice.improves)if(h.visible[t]<4){
            hit|=river[t];
            if(t>=27 || (count>0 && (t!=previous+3 || t/9!=previous/9)))ladder=false;
            previous=t;count++;
        }
        furiten=hit;
        double total=0;
        if(furiten){
            for(int i=0;i<choice.left;i++)total=combine(total,5.9);
        }else{
            for(int t:choice.improves){
                int left=4-h.visible[t];
                if(left==0)continue;
                double rate=t<27?NUMBER[row(t,river)][left]:count==1?TANKI[Math.min(3,left)]:HONOR[Math.min(2,left)];
                if(bonus[t])rate*=t<27?26.0/38:35.0/48;
                total=combine(total,rate);
            }
            if(ladder && (count==2 || count==3))total*=.91;
        }
        percent=total;
    }

    static String detail(Hand h,Hand.Choice choice,Replay r){
        String line=choice.detail();
        if(choice.shanten!=0 || choice.left==0 || h.open!=0)return line;
        AgariRate rate=new AgariRate(h,choice,r==null?null:r.rivers[0]);
        return line+String.format(Locale.ROOT,"\n和牌率参考 %.1f%%",rate.percent)
                +(rate.furiten?" · 弃牌振听":"")+(r==null?" · 假设此前无弃牌":"");
    }
}

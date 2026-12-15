package dev.riichistyle.manager;

import java.util.*;
import dev.riichistyle.manager.Replay.Group;

/** Standard riichi scoring at a draw snapshot. No situational bonuses, honba or deposits. */
final class WaitScore {
    static final class Score {
        int han, fu, yakuman, points;
        final List<String> names=new ArrayList<>();
        void add(int value,String name){han+=value;names.add(name);}
        void limit(String name){yakuman++;names.add(name);}
        static int round(int v){return ((v+99)/100)*100;}
        void price(int players,boolean dealer,boolean tsumo){
            if(han==0 && yakuman==0)return;
            int base=yakuman>0?8000*yakuman:han>=13?8000:han>=11?6000:han>=8?4000:
                    han>=6?3000:han==5?2000:Math.min(2000,fu<<(han+2));
            points=!tsumo?round(base*(dealer?6:4)):dealer?round(2*base)*(players-1):
                    round(2*base)+round(base)*(players-2);
        }
        public String toString(){
            if(points==0)return "无役";
            return points+"点 · "+(yakuman>0?(yakuman==1?"役满":yakuman+"倍役满"):han+"番"+fu+"符")+" · "+String.join("、",names);
        }
    }
    private final int players,seat,round,win,kita,bonus,initial;
    private final boolean closed,tsumo,riichi;
    private final int[] left,all;
    private final Group[] groups=new Group[4];
    private Score best=new Score();

    WaitScore(int[] completed, Group[] fixed, int win, int players, int seat, int round,
              int kita,int reds,int[] markers,boolean tsumo,boolean riichi){
        this.win=win;this.players=players;this.seat=seat;this.round=round;this.kita=kita;
        this.tsumo=tsumo;this.riichi=riichi;initial=fixed.length;
        left=completed.clone();all=completed.clone();boolean hidden=true;
        for(int i=0;i<initial;i++){
            Group g=groups[i]=fixed[i];hidden&=!g.open;reds+=g.reds;
            if(g.sequence){for(int j=0;j<3;j++)all[g.tile+j]++;}
            else all[g.tile]+=g.kan?4:3;
        }
        closed=hidden;
        int extra=reds+kita;
        for(int i=0;i<34;i++)if(markers[i]>0){
            int d=Akagi.nextDora(i,players);
            extra+=markers[i]*(all[d]+(d==30?kita:0));
        }
        bonus=extra;
    }
    Score evaluate(){
        if((riichi && !closed)||left[win]==0)return best;
        int pairs=0,outer=0;
        for(int i=0;i<34;i++){
            if(left[i]==2)pairs++;
            if(left[i]>0 && outside(i))outer++;
            if(all[i]>4)return best;
        }
        if(initial==0 && outer==13 && pairs==1){Score s=new Score();s.limit("国士无双");accept(s);return best;}
        if(initial==0 && pairs==7)score(-1,-1,true);
        for(int i=0;i<34;i++)if(left[i]>=2){left[i]-=2;split(i,initial);left[i]+=2;}
        return best;
    }
    private void split(int head,int num){
        int t=0;while(t<34 && left[t]==0)t++;
        if(t==34){
            if(num!=4)return;
            if(head==win)score(head,-1,false);
            for(int i=initial;i<4;i++){
                Group g=groups[i];
                if(win==g.tile || (g.sequence && win>g.tile && win<=g.tile+2))score(head,i,false);
            }
            return;
        }
        if(num==4)return;
        if(left[t]>=3){
            left[t]-=3;groups[num]=new Group(t,0,false,false,false);
            split(head,num+1);left[t]+=3;
        }
        if(t<27 && t%9<7 && left[t+1]>0 && left[t+2]>0){
            left[t]--;left[t+1]--;left[t+2]--;groups[num]=new Group(t,0,true,false,false);
            split(head,num+1);left[t]++;left[t+1]++;left[t+2]++;
        }
    }
    private static boolean outside(int t){return t>=27 || t%9==0 || t%9==8;}
    private void accept(Score s){
        s.price(players,seat==0,tsumo);
        // Capped hands can have multiple interpretations at identical points and han.
        if(s.points>best.points || (s.points==best.points &&
                (s.han>best.han || (s.han==best.han && s.fu>best.fu))))best=s;
    }
    private boolean nineGates(int suit){
        if(initial>0)return false;
        for(int j=0;j<9;j++)if(all[suit*9+j]<(j==0||j==8?3:1))return false;
        return true;
    }
    private void score(int head,int winningGroup,boolean seven){
        Score s=new Score();int mask=0;
        boolean honors=false,onlyOutside=true,onlySimple=true,green=true;
        for(int t=0;t<34;t++)if(all[t]>0){
            if(t>=27)honors=true;else mask|=1<<(t/9);
            onlyOutside&=outside(t);onlySimple&=!outside(t);
            green&=(t==19||t==20||t==21||t==23||t==25||t==32);
        }
        if(mask==0)s.limit("字一色");
        if(onlyOutside && !honors)s.limit("清老头");
        if(green)s.limit("绿一色");
        boolean flush=Integer.bitCount(mask)==1;
        if(flush && !honors && nineGates(Integer.numberOfTrailingZeros(mask)))s.limit("九莲宝灯");
        int[] seq=new int[27];boolean[] sets=new boolean[34];
        int fu=20,concealed=0,kans=0,dragons=0,winds=0,sequences=0;
        boolean everyOuter=!seven && outside(head),twoSided=false;
        if(!seven){
            for(int i=0;i<4;i++){
                Group g=groups[i];int t=g.tile;
                if(g.sequence){
                    sequences++;seq[t]++;everyOuter&=t%9==0||t%9==6;
                    if(i==winningGroup)twoSided=(win==t && t%9!=6)||(win==t+2 && t%9!=0);
                }else{
                    sets[t]=true;everyOuter&=outside(t);
                    boolean dark=!g.open && (tsumo||winningGroup!=i);
                    if(dark)concealed++;if(g.kan)kans++;
                    if(t>=31)dragons++;else if(t>=27)winds++;
                    fu+=(dark?4:2)*(outside(t)?2:1)*(g.kan?4:1);
                }
            }
            if(concealed==4)s.limit("四暗刻");
            if(kans==4)s.limit("四杠子");
            if(dragons==3)s.limit("大三元");
            if(winds==4)s.limit("大四喜");
            if(winds==3 && head>=27 && head<31)s.limit("小四喜");
        }
        if(s.yakuman>0){accept(s);return;}
        if(riichi)s.add(1,"立直");
        if(closed && tsumo)s.add(1,"门前清自摸和");
        if(onlySimple)s.add(1,"断幺九");
        if(flush)s.add((honors?3:6)-(closed?0:1),honors?"混一色":"清一色");
        if(onlyOutside)s.add(2,"混老头");
        if(seven){s.add(2,"七对子");s.fu=25;}
        else{
            int pairFu=(head>=31?2:0)+(head==27+seat?2:0)+(head==27+round?2:0);
            boolean pinfu=closed && sequences==4 && pairFu==0 && twoSided;
            if(pinfu)s.add(1,"平和");
            fu+=pairFu;
            if(winningGroup<0 || (groups[winningGroup].sequence && !twoSided))fu+=2;
            if(tsumo && !pinfu)fu+=2;
            if(!tsumo && closed)fu+=10;
            if(!closed && fu==20)fu=30;
            s.fu=((fu+9)/10)*10;
            if(closed){
                int twins=0;for(int count:seq)twins+=count/2;
                if(twins==2)s.add(3,"二杯口");else if(twins==1)s.add(1,"一杯口");
            }
            if(sequences==0)s.add(2,"对对和");
            if(concealed==3)s.add(2,"三暗刻");
            if(kans==3)s.add(2,"三杠子");
            if(everyOuter && sequences>0)s.add((honors?2:3)-(closed?0:1),honors?"混全带幺九":"纯全带幺九");
            if(dragons==2 && head>=31)s.add(2,"小三元");
            if(sets[27+seat])s.add(1,"自风");
            if(sets[27+round])s.add(1,"场风");
            for(int i=31;i<34;i++)if(sets[i])s.add(1,"役牌"+"白发中".charAt(i-31));
            for(int i=0;i<9;i++){
                if(sets[i]&&sets[i+9]&&sets[i+18])s.add(2,"三色同刻");
                if(seq[i]>0&&seq[i+9]>0&&seq[i+18]>0)s.add(closed?2:1,"三色同顺");
            }
            for(int i=0;i<27;i+=9)if(seq[i]>0&&seq[i+3]>0&&seq[i+6]>0)s.add(closed?2:1,"一气通贯");
        }
        if(s.han==0)return;
        if(bonus>kita)s.add(bonus-kita,"宝牌×"+(bonus-kita));
        if(kita>0)s.add(kita,"拔北×"+kita);
        accept(s);
    }
}

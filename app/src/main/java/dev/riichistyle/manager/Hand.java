package dev.riichistyle.manager;

import java.util.*;

/** Tile efficiency, with public tiles counted once even after a call. */
final class Hand {
    static final String SUITS="mpsz";
    static int tileId(String face) {
        if (face == null || face.length() != 2) return -1;
        int rank = face.charAt(0) - '0';
        int suit = Hand.SUITS.indexOf(face.charAt(1));
        if (suit < 0 || rank < 0 || rank > 9 || (suit == 3 && (rank == 0 || rank > 7))) return -1;
        return suit * 9 + (rank == 0 ? 4 : rank - 1);
    }

    static final String[] HONORS={"东风","南风","西风","北风","白板","发财","红中"};
    /** Display a single observed face, preserving a red five. Unknown faces have no label. */
    static String tileName(String face) {
        int tile = tileId(face);
        if (tile < 0) return "";
        if (tile >= 27) return HONORS[tile-27];
        return (face.charAt(0) == '0' ? "赤" : "") + "一二三四五六七八九".charAt(tile % 9)
                + "万筒条".charAt(tile / 9);
    }

    static String[] expand(String compact){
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
    final int players,drawn,open,shanten;
    final int[] tiles=new int[34],red=new int[34],visible=new int[34],dora=new int[34];
    final List<Choice> choices=new ArrayList<>();
    final boolean noStandardYaku;
    private final int[] ownMelds;
    private boolean drawable(int t){return allowed(t) && tiles[t]+(ownMelds==null?0:ownMelds[t])<4;}
    private final Map<Integer,Long> cache=new HashMap<>();
    static String name(int t){return (1+t%9)+String.valueOf(SUITS.charAt(t/9));}
    boolean allowed(int t){return players==4 || t==0 || t>=8;}
    private static void check(boolean ok,String msg){if(!ok)throw new IllegalArgumentException(msg);}
    private int parse(String raw,int[] dest){
        String s=raw.toLowerCase(Locale.ROOT).replaceAll("\\s+","");
        int start=0,last=-1;
        for(int i=0;i<s.length();i++){
            char ch=s.charAt(i); if(ch>='0'&&ch<='9')continue;
            int suit=SUITS.indexOf(ch);check(suit>=0&&i>start,"请使用 123m、456p、789s、11z 格式");
            for(int j=start;j<i;j++){
                int rank=s.charAt(j)-'0';check(suit!=3||(rank>0&&rank<=7),"字牌只支持 1–7z");
                int t=9*suit+(rank==0?4:rank-1);check(allowed(t),"三麻没有二至八万");
                check(++visible[t]<=4,name(t)+" 超过四张");
                if(dest!=null)dest[t]++;
                if(rank==0&&dest==tiles)red[t]++;
                last=t;
            }
            start=i+1;
        }
        check(start==s.length(),"每组牌须以 m、p、s 或 z 结尾");return last;
    }
    Hand(int n,String hand,String seen,String markers){this(n,hand,seen,markers,null);}
    Hand(Replay r){this(r.players,r.hand,r.seen,r.dora,r);}
    private Hand(int n,String hand,String seen,String markers,Replay r){
        check(n==3||n==4,"人数须为三或四");players=n;
        ownMelds=r==null?null:r.melds[0];
        boolean call=r!=null && r.afterCall;
        int last=parse(hand,tiles);parse(seen,null);parse(markers,dora);
        drawn=call || (r!=null && r.response())?-1:last;
        int count=0,indicators=0;
        for(int t=0;t<34;t++){count+=tiles[t];indicators+=dora[t];}
        check(indicators<=5,"宝牌指示牌最多五张");
        check(count>=1&&count<=14&&count%3!=0,"手牌请填 13 或 14 张，每副露一组少填 3 张");
        open=(14-count)/3;
        boolean complete=count%3==2 && !call && distance()<0;
        // A complete open shape can still require a discard. Situational yaku are outside this estimate.
        noStandardYaku=complete && r!=null && open>0 && r.ownGroups.length==open
                && new WaitScore(tiles,r.ownGroups,drawn,players,r.seatWind,r.roundWind,r.kita[0],
                        Arrays.stream(red).sum(),dora,true,r.riichi[0]).evaluate().points==0;
        if(count%3==1)choices.add(new Choice(-1));
        else if(!complete || noStandardYaku)for(int i=0;i<34;i++)if(tiles[i]>0 && (!call || !r.forbidden(i))){
            tiles[i]--; choices.add(new Choice(i));tiles[i]++;
        }
        check(!call || !choices.isEmpty(),"按标准食替规则没有可切牌");
        choices.sort(Comparator.comparingInt((Choice c)->c.shanten).thenComparingInt(c->-c.left));
        shanten=choices.isEmpty()?-1:choices.get(0).shanten;
    }
    final class Choice {
        final int tile,shanten;
        final List<Integer> improves=new ArrayList<>(); int left;
        Choice(int discard){
            tile=discard;
            int base=distance();
            int[] after=new int[34];
            boolean canWin=false;
            for(int t=0;t<34;t++)if(drawable(t)){
                tiles[t]++;after[t]=distance();tiles[t]--;
                if(after[t]<0)canWin=true;
            }
            // A triplet plus a lone fourth copy cannot wait for a fifth.
            shanten=base==0 && !canWin?1:base;
            for(int t=0;t<34;t++)if(drawable(t) && after[t]<shanten){
                if(base!=shanten && !canReachAfter(t))continue;
                improves.add(t);left+=4-visible[t];
            }
        }
        private boolean canReachAfter(int t){
            tiles[t]++;
            try{
                for(int d=0;d<34;d++)if(d!=t && tiles[d]>0){
                    tiles[d]--;
                    try{
                        if(distance()!=0)continue;
                        for(int w=0;w<34;w++)if(drawable(w)){
                            tiles[w]++;int s=distance();tiles[w]--;
                            if(s<0)return true;
                        }
                    }finally{tiles[d]++;}
                }
                return false;
            }finally{tiles[t]--;}
        }
        String label(){return tile<0?"当前":red[tile]==tiles[tile]?"切 0"+SUITS.charAt(tile/9):"切 "+name(tile);}
        String detail(){
            StringBuilder out=new StringBuilder();
            for(int t:improves)if(visible[t]<4)out.append(name(t)).append('×').append(4-visible[t]).append(' ');
            return label()+"   ·   "+(shanten==0?"听牌":shanten+" 向听")+"   ·   "+left+" 张\n"+(left==0?"没有剩余进张":out.toString().trim());
        }
    }
    // A bit represents (complete groups, incomplete groups, head) packed as 10*m+2*t+p.
    // Exclude overflowing counts BEFORE shifting. A pair can serve as either a head or a taatsu.
    private static final long ALL=(1L<<50)-1;
    private static final long HEAD=0x1555555555555L & ALL;
    private static final long PART=0xffL|(0xffL<<10)|(0xffL<<20)|(0xffL<<30)|(0xffL<<40);
    private long shapes(int base){
        int end=Math.min(34,base+9),key=base==27?1:0,first=end;
        for(int i=end-1;i>=base;i--){key=key*5+tiles[i];if(tiles[i]>0)first=i;}
        if(first==end)return 1;
        if(base==27)key=-key;
        Long saved=cache.get(key);if(saved!=null)return saved;
        int i=first;tiles[i]--;
        long bits=shapes(base);
        if(tiles[i]>0){
            tiles[i]--;long sub=shapes(base);bits|=((sub&HEAD)<<1)|((sub&PART)<<2);
            if(tiles[i]>0){tiles[i]--;bits|=shapes(base)<<10;tiles[i]++;}
            tiles[i]++;
        }
        if(base<27)for(int j=i+1;j<end && j<=i+2;j++)if(tiles[j]>0){
            tiles[j]--; bits|=(shapes(base)&PART)<<2;
            if(j==i+1 && i+2<end && tiles[i+2]>0){tiles[i+2]--;bits|=shapes(base)<<10;tiles[i+2]++;}
            tiles[j]++;
        }
        tiles[i]++;bits&=ALL;cache.put(key,bits);return bits;
    }
    int distance(){
        int best=8;
        if(open==0){
            int types=0,pairs=0,outer=0,head=0;
            for(int t=0;t<34;t++)if(tiles[t]>0){
                types++;if(tiles[t]>=2)pairs++;
                if(t>=27||t%9==0||t%9==8){outer++;if(tiles[t]>=2)head=1;}
            }
            best=Math.min(6-pairs+Math.max(0,7-types),13-outer-head);
        }
        long options=1L<<(open*10);
        for(int s=0;s<=27;s+=9){
            long block=shapes(s),next=0;
            for(long a=options;a!=0;a&=a-1){
                int x=Long.numberOfTrailingZeros(a);
                for(long b=block;b!=0;b&=b-1){
                    int y=Long.numberOfTrailingZeros(b);
                    if((x&y&1)!=0 || x/10+y/10>4)continue;
                    int partial=Math.min(4,x%10/2+y%10/2);
                    next|=1L<<((x/10+y/10)*10+2*partial+((x|y)&1));
                }
            }
            options=next;
        }
        for(long a=options;a!=0;a&=a-1){
            int x=Long.numberOfTrailingZeros(a),m=x/10,t=x%10/2;
            best=Math.min(best,8-2*m-Math.min(4-m,t)-(x&1));
        }
        return best;
    }
}

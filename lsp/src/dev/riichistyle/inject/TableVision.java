package dev.riichistyle.inject;

import java.io.*;
import java.util.*;
import static dev.riichistyle.inject.TurnGate.Kind;
import static dev.riichistyle.inject.TurnGate.Frame;

/** Coordinates refer to a landscape game surface scaled to 540 pixels high. */
final class TableVision {
    static final int HEIGHT=540, MAX_WIDTH=1800, SIDE=16;
    static final class Image {
        final int w;
        final int[] rgb;
        Image(int w,int[] rgb){
            if(w<HEIGHT || w>MAX_WIDTH || rgb.length!=w*HEIGHT)throw new IllegalArgumentException("画面尺寸不支持");
            this.w=w;this.rgb=rgb;
        }
        int point(int x,int y){
            if(x<0 || x>=w || y<0 || y>=HEIGHT)throw new IllegalArgumentException("请点在游戏画面内");
            return y*w+x;
        }
    }
    // RGB averages of a small grid, retaining red-five colour and rejecting uniform regions.
    static final class Patch {
        final byte[] data=new byte[SIDE*SIDE*3];
        void sample(Image im,int p,int width,int height){
            int x=p%im.w-width/2,y=p/im.w-height/2;
            if(x<0 || y<0 || x+width>im.w || y+height>HEIGHT)throw new IllegalArgumentException("取样太靠边");
            int k=0;
            for(int i=0;i<SIDE;i++)for(int j=0;j<SIDE;j++){
                int red=0,green=0,blue=0,n=0;
                for(int dy=i*height/SIDE;dy<(i+1)*height/SIDE;dy++)for(int dx=j*width/SIDE;dx<(j+1)*width/SIDE;dx++){
                    int c=im.rgb[(y+dy)*im.w+x+dx];red+=(c>>16)&255;green+=(c>>8)&255;blue+=c&255;n++;
                }
                data[k++]=(byte)(red/n);data[k++]=(byte)(green/n);data[k++]=(byte)(blue/n);
            }
        }
        boolean textured(){
            long sum=0,squares=0;
            for(int i=0;i<data.length;i+=3){int l=((data[i]&255)+2*(data[i+1]&255)+(data[i+2]&255))/4;sum+=l;squares+=l*l;}
            int n=SIDE*SIDE;
            return squares*n-sum*sum>225L*n*n;
        }
        int difference(Patch other){
            int sum=0;
            for(int i=0;i<data.length;i++){
                int d=(data[i]&255)-(other.data[i]&255);sum+=d*d;
            }
            return sum/data.length;
        }
    }
    static final class Marker {
        final int button,anchor;
        final Patch a=new Patch(),b=new Patch();
        Marker(int button,int anchor){this.button=button;this.anchor=anchor;}
        void sample(Image im){a.sample(im,button,64,28);b.sample(im,anchor,48,28);}
        int match(Image im){
            Marker probe=new Marker(button,anchor);probe.sample(im);
            int d1=a.difference(probe.a),d2=b.difference(probe.b);
            return d1<=144 && d2<=144?2:d1<=324 || d2<=324?1:0;
        }
    }
    final EnumMap<Kind,Marker> markers=new EnumMap<>(Kind.class);
    final Map<String,List<Patch>> tiles=new TreeMap<>();
    int width,first,last,draw;
    TableVision(int width){this.width=width;}
    void mark(Kind kind,Image im,int button,int anchor){
        if(width!=im.w || Math.abs(button%width-anchor%width)<60 && Math.abs(button/width-anchor/width)<30)
            throw new IllegalArgumentException("两处标记需要分开");
        Marker m=new Marker(button,anchor);m.sample(im);
        if(!m.a.textured() || !m.b.textured())throw new IllegalArgumentException("请选有文字或图案的区域");
        markers.put(kind,m);
    }
    void layout(int a,int b,int c){
        int span=b%width-a%width;
        if(span<12*24 || span>12*85 || c%width-b%width<span/15 || Math.abs(a/width-b/width)>8
                || Math.abs(c/width-b/width)>14 || a/width<HEIGHT/2 || c/width>=HEIGHT)
            throw new IllegalArgumentException("请按第 1、13、摸牌的顺序点中心");
        first=a;last=b;draw=c;
    }
    int position(int i){
        if(i==13)return draw;
        return ((first/width*(12-i)+last/width*i+6)/12)*width+(first%width*(12-i)+last%width*i+6)/12;
    }
    private Patch face(Image im,int i){
        if(draw==0 || im.w!=width)throw new IllegalArgumentException("请先校准手牌位置");
        int step=(last%width-first%width)/12;
        Patch p=new Patch();p.sample(im,position(i),step*4/5,step);return p;
    }
    static boolean valid(String s){return s.matches("[0-9][mps]|[1-7]z");}
    void learn(Image im,String labels){
        String[] codes=labels.trim().toLowerCase(Locale.ROOT).split("\\s+");
        if(codes.length!=14)throw new IllegalArgumentException("需按位置填 14 张，未知用 -");
        List<Patch> samples=new ArrayList<>();
        for(int i=0;i<14;i++){
            if(!codes[i].equals("-") && !valid(codes[i]))throw new IllegalArgumentException("第 "+(i+1)+" 张牌名无效");
            Patch p=face(im,i); samples.add(p);
            if(!codes[i].equals("-") && !p.textured())throw new IllegalArgumentException("第 "+(i+1)+" 张缺少特征，先用 - 跳过");
        }
        if(Collections.frequency(Arrays.asList(codes),"-")==14)throw new IllegalArgumentException("至少录入一张已知牌面");
        for(int i=0;i<14;i++)if(!codes[i].equals("-")){
            List<Patch> list=tiles.computeIfAbsent(codes[i],unused->new ArrayList<>());
            if(list.size()>=6)list.remove(0);list.add(samples.get(i));
        }
    }
    String[] readHand(Image im){
        String[] hand=new String[14];
        for(int i=0;i<14;i++){
            Patch p=face(im,i);int best=Integer.MAX_VALUE,second=best;String label="-";
            for(Map.Entry<String,List<Patch>> e:tiles.entrySet()){
                int d=Integer.MAX_VALUE;
                for(Patch sample:e.getValue())d=Math.min(d,p.difference(sample));
                if(d<best){second=best;best=d;label=e.getKey();}else second=Math.min(second,d);
            }
            hand[i]=p.textured() && best<=256 && second>best*1.45+75?label:"-";
        }
        return hand;
    }
    // Stage both layout and markers on a separate copy until the user confirms the labels.
    TableVision quickDraft(Image im,int[] points){
        if(points==null || points.length!=5 || im.w!=width)throw new IllegalArgumentException("请重新定格");
        TableVision staged=new TableVision(width);
        staged.markers.putAll(markers);
        for(Map.Entry<String,List<Patch>> e:tiles.entrySet())staged.tiles.put(e.getKey(),new ArrayList<>(e.getValue()));
        staged.layout(points[0],points[1],points[2]);
        staged.mark(Kind.DRAW,im,points[3],points[4]);
        return staged;
    }
    boolean drawReady(){return draw!=0 && !tiles.isEmpty() && markers.containsKey(Kind.DRAW);}
    boolean playReady(){return drawReady() || markers.containsKey(Kind.WIN) || markers.containsKey(Kind.PASS);}
    String readiness(){
        StringJoiner missing=new StringJoiner("、");
        if(draw==0)missing.add("① 牌位");
        if(tiles.isEmpty())missing.add("② 牌面");
        if(!markers.containsKey(Kind.DRAW))missing.add("③ 摸牌回合双标记");
        if(drawReady())return "已完成切牌基础校准。先用仅识别核对当前 14 张牌。";
        String available=playReady()?"当前仅可用已校准的和牌或跳过。":"无人值守未就绪。";
        return available+"切牌还缺「"+missing+"」。";
    }
    static int trialLevel(boolean preview,int configured){return preview?0:configured;}
    interface Policy { int choose(String[] tiles)throws Exception; }
    static final class Result {
        final Frame frame;final boolean clear;final String message;
        Result(Frame f,boolean clear,String message){this.frame=f;this.clear=clear;this.message=message;}
    }
    Result inspect(Image im,Policy policy)throws Exception{
        if(im.w!=width || markers.isEmpty())return new Result(null,false,"请校准画面标记");
        boolean partial=false;EnumSet<Kind> matches=EnumSet.noneOf(Kind.class);
        for(Map.Entry<Kind,Marker> entry:markers.entrySet()){
            int match=entry.getValue().match(im);
            if(match==1)partial=true;
            if(match==2)matches.add(entry.getKey());
        }
        if(partial)return new Result(null,false,"标记部分匹配 · 暂停");
        // Never turn a special action marker into a coordinate request. Even a PASS or DRAW
        // alongside it requires human review until the legal choices are known.
        StringJoiner advice=new StringJoiner("、");
        for(Kind kind:matches)if(kind.readOnly())advice.add(kind.title);
        if(advice.length()!=0)return new Result(null,false,"手动确认 · "+advice);
        if(matches.contains(Kind.DRAW) && matches.size()>1)return new Result(null,false,"回合标记冲突");
        if(matches.size()>2 || matches.size()==2 && !(matches.contains(Kind.WIN)&&matches.contains(Kind.PASS)))
            return new Result(null,false,"多个按钮冲突");
        Kind selected=matches.contains(Kind.WIN)?Kind.WIN:matches.isEmpty()?null:matches.iterator().next();
        if(selected==null)return new Result(null,true,"等待已校准画面");
        int point=markers.get(selected).button;String key="",detail=selected.title;
        if(selected==Kind.DRAW){
            if(draw==0 || tiles.isEmpty())return new Result(null,false,"请先校准手牌并录入牌面");
            String[] hand=readHand(im);key=String.join(" ",hand);
            if(key.contains("-"))return new Result(null,false,"缺牌 · "+key);
            int index=policy.choose(hand);
            if(index<0 || index>=14)return new Result(null,false,"暂不切牌 · 请核对和牌或操作选项");
            point=position(index);detail="切 "+hand[index]+" · 第 "+(index+1)+" 张";
        }
        return new Result(new Frame(selected,key,detail,point%width,point/width),false,detail);
    }
    void save(DataOutputStream out)throws IOException{
        out.writeInt(0x52435631);out.writeInt(width);out.writeInt(first);out.writeInt(last);out.writeInt(draw);
        out.writeInt(markers.size());
        for(Map.Entry<Kind,Marker> e:markers.entrySet()){
            out.writeUTF(e.getKey().name());Marker m=e.getValue();out.writeInt(m.button);out.writeInt(m.anchor);
            out.write(m.a.data);out.write(m.b.data);
        }
        out.writeInt(tiles.size());
        for(Map.Entry<String,List<Patch>> e:tiles.entrySet()){
            out.writeUTF(e.getKey());out.writeInt(e.getValue().size());for(Patch p:e.getValue())out.write(p.data);
        }
    }
    static TableVision load(DataInputStream in,int w)throws IOException{
        if(in.readInt()!=0x52435631 || in.readInt()!=w)throw new IOException();
        TableVision v=new TableVision(w);int a=in.readInt(),b=in.readInt(),c=in.readInt();
        if(c!=0)v.layout(a,b,c);
        int count=in.readInt();if(count<0 || count>Kind.values().length)throw new IOException();
        for(int i=0;i<count;i++){
            Kind k=Kind.valueOf(in.readUTF());Marker m=new Marker(in.readInt(),in.readInt());
            in.readFully(m.a.data);in.readFully(m.b.data);
            if(!m.a.textured() || !m.b.textured() || v.markers.put(k,m)!=null)throw new IOException();
        }
        count=in.readInt();if(count<0 || count>37)throw new IOException();
        for(int i=0;i<count;i++){
            String name=in.readUTF();int n=in.readInt();if(!valid(name)|| n<1 || n>6)throw new IOException();
            List<Patch> list=new ArrayList<>();if(v.tiles.put(name,list)!=null)throw new IOException();
            for(int j=0;j<n;j++){Patch p=new Patch();in.readFully(p.data);list.add(p);}
        }
        if(in.read()!=-1)throw new IOException();return v;
    }
}

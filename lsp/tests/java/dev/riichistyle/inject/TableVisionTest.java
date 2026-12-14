package dev.riichistyle.inject;

import java.io.*;
import java.util.*;
import static dev.riichistyle.inject.TurnGate.*;

public final class TableVisionTest {
    static final int W=960;
    static final String[] LABELS="1m 2m 3m 4m 0m 6m 7p 8p 9p 1s 2s 3s 4z 5z".split(" ");
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static int button(Kind k){return (100+k.ordinal()/4*60)*W+100+k.ordinal()%4*200;}
    static int card(int i){return 440*W+100+i*50;}
    static void texture(TableVision.Image im,int p,int w,int h){
        Random random=new Random(p);
        for(int y=-h/2;y<h/2;y++)for(int x=-w/2;x<w/2;x++)
            im.rgb[p+y*W+x]=random.nextBoolean()?0xffeeeedd:0xff221100;
    }
    static TableVision.Image board(Kind... kinds){
        TableVision.Image im=new TableVision.Image(W,new int[W*540]);
        for(Kind k:kinds){texture(im,button(k),64,28);texture(im,button(k)+80,48,28);}
        for(int i=0;i<14;i++)texture(im,card(i),40,50);
        return im;
    }
    static final TableVision.Policy never=tiles->{throw new AssertionError("unexpected inference");};
    static void reject(TableVision v,TableVision.Image im,boolean clear)throws Exception{
        TableVision.Result r=v.inspect(im,never);check(r.frame==null && r.clear==clear);
    }
    public static void main(String[] args)throws Exception{
        TableVision v=new TableVision(W);
        TableVision.Image im=board(Kind.DRAW);
        v.layout(card(0),card(12),card(13));v.learn(im,String.join(" ",LABELS));
        for(Kind k:Kind.values())v.mark(k,board(k),button(k),button(k)+80);
        check(Arrays.equals(v.readHand(im),LABELS));
        for(int i=0;i<14;i++){
            final int index=i;
            Frame f=v.inspect(im,tiles->{check(Arrays.equals(tiles,LABELS));return index;}).frame;
            check(f!=null && f.kind==Kind.DRAW && f.x==card(i)%W && f.y==440 && f.detail.contains(LABELS[i]));
        }
        check(v.inspect(im,tiles->-1).frame==null && v.inspect(im,tiles->14).frame==null);
        reject(v,board(Kind.DRAW,Kind.WIN,Kind.PASS),false);reject(v,board(Kind.ROUND,Kind.NEXT),false);
        reject(v,board(),true);
        for(Kind k:Kind.values())if(k!=Kind.DRAW){
            if(k.readOnly()){
                reject(v,board(k),false);reject(v,board(k,Kind.DRAW),false);reject(v,board(k,Kind.PASS),false);
                check(v.inspect(board(k),never).message.contains(k.title));continue;
            }
            Frame f=v.inspect(board(k),never).frame;check(f.kind==k && f.y*W+f.x==button(k));
        }
        check(v.inspect(board(Kind.WIN,Kind.PASS),never).frame.kind==Kind.WIN);
        TableVision.Image part=board();texture(part,button(Kind.PASS),64,28);reject(v,part,false);
        part=board(Kind.PASS);texture(part,button(Kind.WIN),64,28);reject(v,part,false);
        TableVision.Image missing=board(Kind.DRAW);
        for(int y=-25;y<25;y++)Arrays.fill(missing.rgb,card(4)+y*W-20,card(4)+y*W+20,0);
        check(v.readHand(missing)[4].equals("-"));reject(v,missing,false);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();v.save(new DataOutputStream(bytes));
        TableVision restored=TableVision.load(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())),W);
        check(restored.markers.size()==Kind.values().length && Arrays.equals(restored.readHand(im),LABELS));
        check(restored.inspect(im,t->13).frame.x==card(13)%W);
        try{TableVision.load(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())),W+1);throw new AssertionError();}
        catch(IOException expected){}
        System.out.println("TableVisionTest OK");
    }
}

package dev.riichistyle.manager;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.json.*;

public final class AkagiParityTest {
    static void check(boolean b){if(!b)throw new AssertionError();}
    static void invalid(int players,String hand){
        try{new Hand(players,hand,"","");throw new AssertionError(hand);}catch(IllegalArgumentException expected){}
    }
    static void parity(int n) throws Exception {
        byte[] data=Files.readAllBytes(Paths.get("lsp/assets/akagi/akagi"+n+"p.safetensors"));
        Akagi net=new Akagi(n,new ByteArrayInputStream(data));
        JSONObject ref=new JSONObject(new String(Files.readAllBytes(Paths.get("lsp/tests/akagi/parity_"+n+"p.json")),"UTF-8"));
        JSONArray raw=ref.getJSONArray("input"), expected=ref.getJSONArray("logits");
        float[] in=new float[raw.length()];for(int i=0;i<in.length;i++)in[i]=(float)raw.getDouble(i);
        float[] y=net.predict(in);check(y.length==expected.length());int top=0;double worst=0;
        for(int i=0;i<y.length;i++){
            if(y[i]>y[top])top=i;
            worst=Math.max(worst,Math.abs(y[i]-expected.getDouble(i)));
        }
        System.out.println(n+"p Akagi logits="+y.length+" max error="+worst+" top="+top);
        check(worst<0.001 && top==ref.getInt("argmax"));
        try{new Akagi(7-n,new ByteArrayInputStream(data));throw new AssertionError();}catch(IOException expectedError){}
        try{new Akagi(n,new ByteArrayInputStream(data,0,data.length-1));throw new AssertionError();}catch(EOFException expectedError){}
        Arrays.fill(data,data.length-4,data.length,(byte)255);
        try{new Akagi(n,new ByteArrayInputStream(data));throw new AssertionError();}catch(IOException expectedError){}
        Replay r=ReplayTest.load(ReplayTest.start(n==3)+ReplayTest.draw(0,"?")+ReplayTest.cut(0,"F")+ReplayTest.draw(1,"5sr")).get(0);
        Hand h=new Hand(n,r.hand,r.seen,r.dora);
        float[] encoded=net.encode(h,r);int w=net.width;
        check(encoded.length==w*net.channels && encoded[4*w+net.index(13)]==1 && encoded[5*w+net.index(22)]==1);
        check(encoded[8*w+net.index(31)]==.25f && encoded[(9+n-1)*w+net.index(32)]==.25f);
        check(net.predict(encoded).length==net.outputs);
    }
    public static void main(String[] args)throws Exception{
        parity(3);parity(4);
        Hand a=new Hand(4,"123456789m123p1z","11z","2z");
        check(a.shanten==0 && a.choices.get(0).left==1);
        check(new Hand(4,"123456789m123p11z","","").shanten==-1);
        check(new Hand(4,"1122m3344p5566s7z","","").shanten==0);
        check(new Hand(4,"1122m3344p5566s77z","","").shanten==-1);
        check(new Hand(3,"19m19p19s1234567z","","").choices.get(0).left==39);
        check(new Hand(3,"19m19p19s12345677z","","").shanten==-1);
        check(new Hand(4,"123456s11z","","").shanten==-1);
        check(new Hand(4,"123456s1z","","").shanten==0);
        check(new Hand(4,"1111222233334p","","").shanten==0);
        check(new Hand(4,"1111m222p333s444z","","").shanten>0);
        invalid(4,"11111z");invalid(3,"123456789m123p11z");invalid(4,"0z");invalid(4,"123");invalid(4,"123m");
        System.out.println("AkagiParityTest OK");
    }
}

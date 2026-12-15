package dev.riichistyle.manager;

// Java adaptation of Akagi native_bot model.rs, obs.rs, tiles.rs (Apache-2.0).
// See assets/akagi/NOTICE. Only fixed-geometry float tensors are accepted.
import java.io.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

final class Akagi {
    final int players, width, channels, outputs;
    private final float[][] params = new float[18][];

    Akagi(int n, InputStream source) throws Exception {
        require(n==3 || n==4);
        players=n; width=n==3?27:34; channels=n==3?37:39; outputs=n==3?60:82;
        DataInputStream in=new DataInputStream(source);
        long length=Long.reverseBytes(in.readLong());
        require(length>0 && length<=8192);
        byte[] header=new byte[(int)length]; in.readFully(header);
        JSONObject tensors=new JSONObject(new String(header,StandardCharsets.UTF_8));
        tensors.remove("__metadata__");
        int size=4*(64+64*channels*3 + 256+256*64*width + outputs*257 + 6*(64+64*64*3));
        byte[] data=new byte[size]; in.readFully(data); require(in.read()==-1);
        ByteBuffer b=ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        BitSet used=new BitSet(size/4);
        for(int i=0;i<9;i++) {
            String prefix=i==0?"conv_in":i==7?"fc":i==8?"head":"res."+((i-1)/2)+".conv"+(1+(i-1)%2);
            int out=i==7?256:i==8?outputs:64;
            int inputs=i==0?channels:i==7?64*width:i==8?256:64;
            params[2*i]=tensor(b,used,tensors,prefix+".bias",out);
            params[2*i+1]=tensor(b,used,tensors,prefix+".weight",i<7?new int[]{out,inputs,3}:new int[]{out,inputs});
        }
        require(tensors.length()==0 && used.cardinality()==size/4);
    }
    private static void require(boolean ok) throws IOException {
        if(!ok) throw new IOException("Akagi 模型结构或数值不兼容");
    }
    private static float[] tensor(ByteBuffer b,BitSet used,JSONObject all,String name,int... dims) throws Exception {
        JSONObject t=all.getJSONObject(name); all.remove(name);
        JSONArray shape=t.getJSONArray("shape"), off=t.getJSONArray("data_offsets");
        require("F32".equals(t.getString("dtype")) && shape.length()==dims.length && off.length()==2);
        int count=1;
        for(int i=0;i<dims.length;i++){require(shape.getInt(i)==dims[i]);count*=dims[i];}
        int start=off.getInt(0),end=off.getInt(1);
        require(start>=0 && start%4==0 && end>=start && end<=b.limit() && end-start==count*4);
        used.set(start/4,end/4); b.position(start);
        float[] f=new float[count]; b.asFloatBuffer().get(f);
        for(float v:f)require(Float.isFinite(v));
        return f;
    }
    private float[] conv(int layer,float[] x,float[] skip) {
        float[] bias=params[layer*2], weights=params[layer*2+1];
        float[] out=new float[64*width]; int w=0;
        for(int o=0;o<out.length;o+=width){
            Arrays.fill(out,o,o+width,bias[o/width]);
            for(int c=0;c<x.length;c+=width){
                float left=weights[w++],middle=weights[w++],right=weights[w++];
                out[o]+=x[c]*middle+x[c+1]*right;
                for(int i=1;i<width-1;i++)out[o+i]+=x[c+i-1]*left+x[c+i]*middle+x[c+i+1]*right;
                out[o+width-1]+=x[c+width-2]*left+x[c+width-1]*middle;
            }
        }
        for(int i=0;i<out.length;i++)out[i]=Math.max(0,out[i]+(skip==null?0:skip[i]));
        return out;
    }
    private float[] dense(int layer,float[] x){
        float[] out=params[layer*2].clone(), weights=params[layer*2+1]; int w=0;
        for(int i=0;i<out.length;i++){
            float y=out[i]; for(float v:x)y+=v*weights[w++];
            out[i]=layer==7?Math.max(0,y):y;
        }
        return out;
    }
    float[] predict(float[] input) throws IOException {
        require(input.length==width*channels);
        float[] x=conv(0,input,null);
        for(int i=1;i<=5;i+=2)x=conv(i+1,conv(i,x,null),x);
        float[] logits=dense(8,dense(7,x));
        for(float v:logits)require(Float.isFinite(v));
        return logits;
    }
    int index(int t){return players==4 || t==0?t:t-7;}
    private int dora(int t){return nextDora(t, players);}
    static int nextDora(int t, int players){
        if(players==3 && (t==0 || t==8))return 8-t;
        return t<27?(t%9==8?t-8:t+1):t==30?27:t==33?31:t+1;
    }
    private void plane(float[] out,int c,float v){Arrays.fill(out,c*width,(c+1)*width,v);}
    // Between declaration and discard the deposit has not been accepted yet.
    float[] afterDeclaration(float[] observation){
        float[] declared=observation.clone();
        plane(declared,9+2*players,1);
        plane(declared,9+5*players+9,1);
        return declared;
    }
    float[] encode(Hand hand, Replay r){
        return observation(players,hand,r);
    }
    static float[] observation(int players, Hand hand, Replay r){
        if ((players!=3 && players!=4) || hand.players!=players || (r!=null && r.players!=players))
            throw new IllegalArgumentException("人数与局面不一致");
        return new Encoder(players).encode(hand,r);
    }
    private static final class Encoder {
        final int players,width,channels;
        Encoder(int n){players=n;width=n==3?27:34;channels=n==3?37:39;}
        int index(int t){return players==4 || t==0?t:t-7;}
        int dora(int t){return nextDora(t,players);}
        void plane(float[] out,int c,float v){Arrays.fill(out,c*width,(c+1)*width,v);}
        float[] encode(Hand hand, Replay r){
        float[] out=new float[channels*width];
        for(int t=0;t<34;t++)if(hand.allowed(t)){
            int j=index(t);
            for(int k=0;k<hand.tiles[t];k++)out[k*width+j]=1;
            if(hand.red[t]>0)out[4*width+j]=1;
            if(hand.dora[t]>0){out[7*width+j]+=hand.dora[t]*.25f;out[8*width+index(dora(t))]+=hand.dora[t]*.25f;}
        }
        boolean response=r!=null && r.response();
        boolean hasDraw=hand.drawn>=0 && !response && (r==null || !r.afterCall);
        if(hasDraw)out[5*width+index(hand.drawn)]=1;
        boolean ready=false;
        for(Hand.Choice c:hand.choices)if((response?c.tile==-1:hasDraw && c.tile==hand.drawn) && c.shanten==0){
            ready=true; for(int t:c.improves)out[6*width+index(t)]=1;
        }
        int n=players, g=9+5*n;
        for(int i=0;i<n;i++){
            int score=r==null?(n==3?35000:25000):r.scores[i];
            plane(out,9+4*n+i,Math.min(4,Math.max(0,score/50000f)));
            if(r==null)continue;
            for(int t=0;t<34;t++)if(hand.allowed(t)){
                out[(9+i)*width+index(t)]=r.rivers[i][t]*.25f;
                out[(9+n+i)*width+index(t)]=r.melds[i][t]*.25f;
            }
            if(r.riichi[i])plane(out,9+2*n+i,1);
            if(r.riichiTile[i]>=0)out[(9+3*n+i)*width+index(r.riichiTile[i])]=1;
            if(n==3)plane(out,g+10+i,Math.min(1,r.kita[i]*.25f));
        }
        if(r!=null && r.lastDiscard>=0)out[g*width+index(r.lastDiscard)]=1;
        out[(g+1)*width+index(27+(r==null?0:r.roundWind))]=1;
        out[(g+2)*width+index(27+(r==null?0:r.seatWind))]=1;
        if(r!=null){
            plane(out,g+3,Math.min(2,r.honba*.25f));plane(out,g+4,Math.min(2,r.sticks*.25f));
            plane(out,g+5,Math.min(1,r.turn/70f));plane(out,g+8,Math.min(1,(r.kyoku-1)/8f));
            if(r.riichi[0])plane(out,g+9,1);
        }
        if(ready)plane(out,g+6,1);
        if(r==null || r.seatWind==0)plane(out,g+7,1);
        return out;
        }
    }
}

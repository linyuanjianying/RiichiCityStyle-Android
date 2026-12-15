package dev.riichistyle.manager;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.json.JSONObject;

/** One user-selected JSONL document. Retains a digest and the last valid display only. */
public final class RackDocument {
    private static final int LIMIT=8*1024*1024;
    private final int seat;
    private byte[] digest;
    private int length;
    private String summary;
    private boolean replaced;

    public RackDocument(int seat){
        if(seat<0 || seat>3)throw new IllegalArgumentException("首局座位越界");
        this.seat=seat;
    }
    public static final class Changed extends IOException {}
    public static final class TooLarge extends IOException {}

    public String read(InputStream in) throws Exception {
        if(replaced)throw new Changed();
        if(in==null)throw new IOException("无法打开文档");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        byte[] buf=new byte[16384];
        for(int n;(n=in.read(buf))!=-1;){
            if(Thread.currentThread().isInterrupted() || n==0)throw new InterruptedIOException();
            if(n>LIMIT-out.size())throw new TooLarge();
            out.write(buf,0,n);
        }
        byte[] bytes=out.toByteArray();
        MessageDigest sha=MessageDigest.getInstance("SHA-256");
        if(digest!=null){
            if(bytes.length>=length)sha.update(bytes,0,length);
            if(bytes.length<length || !MessageDigest.isEqual(digest,sha.digest())){
                replaced=true; summary=null; throw new Changed();
            }
            if(bytes.length==length)return summary;
        }
        int start=0,records=0;boolean city=false;
        for(int i=0;i<=bytes.length;i++){
            if(i<bytes.length && bytes[i]!='\n')continue;
            if(i-start>65536)throw new IOException("单行过长");
            int p=start;start=i+1;
            if(p==0 && i>=3 && bytes[0]==(byte)0xef && bytes[1]==(byte)0xbb && bytes[2]==(byte)0xbf)p+=3;
            while(p<i && (bytes[p]==' ' || bytes[p]=='\r' || bytes[p]=='\t'))p++;
            if(p==i)continue;
            if(bytes[p]!='{')throw new IOException("需要 JSONL");
            if(records++==0){
                String first=StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes,p,i-p)).toString();
                JSONObject header=new JSONObject(first);
                city=header.has("cmd") || header.has("body");
                if(city==header.has("type"))throw new IOException("无法判断牌谱格式");
            }
        }
        if(records==0)throw new IOException("缺少开局");
        Replay.RackState state=new Replay.RackState();
        InputStream input=new ByteArrayInputStream(bytes);
        if(city)CityRecord.snapshot(input,seat,false,state);
        else Replay.read(input,seat,false,false,state);
        String source=(city?"一番街":"MJAI")+" · "+records+" 条记录 · 首局"+"东南西北".charAt(seat)+"家";
        summary=source+"\n"+format(state);
        digest=sha.digest(bytes);length=bytes.length;
        return summary;
    }

    private static String names(String compact){
        StringBuilder text=new StringBuilder();
        for(String face:RecordView.expand(compact)){
            if(text.length()>0)text.append(' ');
            text.append(TablePolicy.tileName(face));
        }
        return text.toString();
    }
    private static String format(Replay.RackState s){
        if(s.finished)return "本局已结束，等待下一局记录";
        String winds="东南西北";
        StringBuilder text=new StringBuilder().append(s.players).append(" 麻 · ").append(winds.charAt(s.wind))
            .append(s.kyoku).append("局 · ").append(s.honba).append("本场 · 自风").append(winds.charAt(s.seatWind));
        if(s.missingDraw)return text+"\n本人摸牌值尚未写入，等待补全";
        int n=RecordView.expand(s.hand).length+(s.draw.isEmpty()?0:1);
        text.append("\n\n手牌 ").append(n).append(" 张").append(s.riichi?" · 已立直":"").append("\n").append(names(s.hand));
        if(!s.draw.isEmpty())text.append("\n摸牌  ").append(names(s.draw));
        else if(s.combined)text.append("\n庄家起手合发，摸牌位置未知");
        else if(s.afterCall)text.append("\n吃碰后无摸牌");
        text.append("\n\n宝牌指示  ").append(names(s.markers)).append("\n已打出 ").append(s.discards).append(" 张");
        if(s.players==3)text.append(" · 拔北 ").append(s.north);
        for(Replay.Group group:s.groups){
            text.append("\n").append(group.sequence?"吃":group.kan?(group.open?"明杠":"暗杠"):"碰").append("  ");
            int reds=group.reds;
            for(int j=0;j<(group.kan?4:3);j++){
                int t=group.tile+(group.sequence?j:0),rank=t%9+1;
                if(rank==5 && t<27 && reds>0){rank=0;reds--;}
                text.append(TablePolicy.tileName(""+rank+"mpsz".charAt(t/9))).append(' ');
            }
        }
        return text.toString();
    }
}

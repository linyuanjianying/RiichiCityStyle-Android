package dev.riichistyle.inject;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** Main thread only. Entries contain local module events, never raw exception messages. */
final class RunLog {
    private static final int MAX_LINES=160,MAX_CHARS=24000;
    private final ArrayDeque<String> lines=new ArrayDeque<>();
    private final SimpleDateFormat clock=new SimpleDateFormat("MM-dd HH:mm:ss.SSS",Locale.ROOT);
    private int chars,frames;
    private long started,lastFrame;
    private String previous="",mode="待机",stop="";
    RunLog(String data,String lastStop){
        if(data!=null && data.length()<=MAX_CHARS)for(String line:data.split("\n"))if(!line.isEmpty())append(line);
        if(lastStop!=null && lastStop.length()<=512)stop=lastStop;
    }
    private void append(String line){
        if(line.length()>480)line=line.substring(0,479)+"…";
        while(!lines.isEmpty() && (lines.size()>=MAX_LINES || chars+line.length()+1>MAX_CHARS))chars-=lines.removeFirst().length()+1;
        lines.addLast(line);chars+=line.length()+1;
    }
    private String line(String text){return clock.format(new Date())+"  ["+mode+"] "+text.replace('\n',' ').replace('\r',' ');}
    void event(String text){append(line(text));}
    void begin(String name,long now,String config){
        mode=name;started=now;frames=0;previous="";lastFrame=-1;
        event("开始 · "+ModuleInfo.MODULE_VERSION+" · "+config);
    }
    boolean active(){return !mode.equals("待机");}
    void end(String reason,long now){
        if(!active())return;
        String value=line("停止 · "+reason+" · 已处理 "+frames+" 帧 · 运行 "+Math.max(0,now-started)+" ms");
        append(value);if(mode.equals("无人值守"))stop=value;
        mode="待机";previous="";
    }
    boolean frame(long now,long elapsed,String state,String details){
        if(!active())return false;
        frames++;
        String key=state+" / "+details;
        if(key.equals(previous) && now>=lastFrame && now-lastFrame<5000)return false;
        lastFrame=now;previous=key;
        event("第 "+frames+" 帧 · "+elapsed+" ms · "+state+(details.isEmpty()?"":" · "+details));return true;
    }
    String lastStop(){return stop;}
    String contents(){return String.join("\n",lines);}
    String report(){return "一番街助手 "+ModuleInfo.MODULE_VERSION+"\n"+(stop.isEmpty()?"暂无无人值守停止记录":"最近一次无人值守\n"+stop)+"\n\n"+(lines.isEmpty()?"暂无详细日志":contents());}
    void clear(){lines.clear();chars=0;stop=previous="";}
    static String error(String stage,Throwable error){
        StringBuilder s=new StringBuilder(stage).append(" · ").append(error.getClass().getSimpleName());
        int n=0;
        for(StackTraceElement e:error.getStackTrace()){
            if(!e.getClassName().startsWith("dev.riichistyle."))continue;
            s.append(" · ").append(e.getClassName().substring(e.getClassName().lastIndexOf('.')+1)).append('.').append(e.getMethodName()).append('#').append(e.getLineNumber());
            if(++n==3)break;
        }
        return s.toString();
    }
}

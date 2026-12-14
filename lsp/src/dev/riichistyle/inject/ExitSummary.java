package dev.riichistyle.inject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Formats only public numeric exit metadata. Never includes trace buffers or descriptions. */
final class ExitSummary {
    private final StringBuilder rows=new StringBuilder();
    private final SimpleDateFormat localTime=new SimpleDateFormat("MM-dd HH:mm:ss",Locale.ROOT);
    private int count;
    private static String type(int reason){
        switch(reason){
            case 0: return "原因不明";
            case 1: return "进程自行退出";
            case 2: return "收到信号退出";
            case 3: return "低内存回收";
            case 4: return "Java 崩溃";
            case 5: return "原生崩溃";
            case 6: return "应用无响应";
            case 7: return "初始化失败";
            case 8: return "权限变更";
            case 9: return "资源占用过高";
            case 10: return "用户请求停止";
            case 11: return "用户会话停止";
            case 12: return "依赖进程退出";
            case 13: return "其他原因";
            case 14: return "进程冻结";
            case 15: return "应用状态改变";
            case 16: return "应用更新";
            default: return "未识别的退出原因";
        }
    }
    void add(String process,long timestamp,int reason,int status){
        if(!ModuleInfo.TARGET_PACKAGE.equals(process) || count>=8)return;
        count++;
        rows.append(localTime.format(new Date(timestamp))).append("  ").append(type(reason))
            .append("  R").append(reason).append(" / S").append(status).append('\n');
    }
    String report(){
        if(count==0)return "系统未返回游戏主进程的历史记录，无法判断先前是否崩溃。";
        return "主进程最近退出 · 当地时间\n"+rows+"R 为退出原因，S 为系统状态码。历史可能包含旧版本和手动停止。";
    }
}

package dev.riichistyle.inject;

import java.util.TimeZone;

public final class ExitSummaryTest {
    static void check(boolean value){ if(!value) throw new AssertionError(); }
    public static void main(String[] args){
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
        ExitSummary summary=new ExitSummary();
        String game=ModuleInfo.TARGET_PACKAGE;
        summary.add(game+":web",0,5,11);
        summary.add(null,0,4,0);
        check(summary.report().contains("未返回"));
        summary.add(game,3000,5,11);
        summary.add(game,2000,10,0);
        summary.add(game,1000,4,0);
        String rows=summary.report();
        check(rows.contains("00:00:03  原生崩溃  R5 / S11"));
        check(rows.contains("00:00:02  用户请求停止  R10 / S0"));
        check(rows.contains("00:00:01  Java 崩溃  R4 / S0"));
        check(!rows.contains(":web") && rows.indexOf("R5 /")<rows.indexOf("R10 /") && rows.indexOf("R10 /")<rows.indexOf("R4 /"));
        for(int reason:new int[]{3,6,7,2,88,16})summary.add(game,0,reason,0);
        rows=summary.report();
        check(rows.contains("低内存") && rows.contains("无响应") && rows.contains("初始化失败"));
        check(rows.contains("收到信号") && rows.contains("R88 /") && !rows.contains("R16 /"));
        System.out.println("ExitSummaryTest PASS");
    }
}

package dev.riichistyle.inject;
import dev.riichistyle.manager.TablePolicy;
import java.util.HashSet;
public final class RunLogTest {
    private static int count;
    private static void check(boolean ok){if(!ok)throw new AssertionError("check "+count);count++;}
    public static void main(String[] args)throws Exception{
        RunLog log=new RunLog("","");
        log.begin("无人值守",100,"三麻");
        check(log.frame(110,10,"等待","手牌"));
        check(!log.frame(440,10,"等待","手牌"));
        check(log.frame(5110,12,"等待","手牌"));
        check(log.frame(5440,12,"确认中","西风"));
        log.end("出牌未确认，已停止",6000);
        String stop=log.lastStop();check(stop.contains("出牌未确认") && stop.contains("4 帧"));
        log.end("打开面板",6010);log.begin("读牌",6200,"三麻");log.end("窗口失焦",6300);
        check(stop.equals(log.lastStop()));
        for(int i=0;i<200;i++)log.event("状态 "+i);
        check(log.contents().split("\n").length==160);
        for(int i=0;i<101;i++)log.event(new String(new char[600]).replace('\0','牌'));
        check(log.contents().length()<=24000);
        log=new RunLog(log.contents(),log.lastStop());check(log.report().contains(stop));
        String error=RunLog.error("推理",new RuntimeException("fake-account-123"));
        check(error.contains("RuntimeException") && error.contains("RunLogTest.main") && !error.contains("fake-account"));
        log.clear();check(log.contents().isEmpty() && log.lastStop().isEmpty());
        HashSet<String> names=new HashSet<>();
        for(char s:"mpsz".toCharArray())for(int i=s=='z'?1:0;i<=(s=='z'?7:9);i++){
            String name=TablePolicy.tileName(""+i+s);check(name.matches("[一-龥]+") && names.add(name));
        }
        check(names.size()==37);check("一万 一筒 二条 西风 白板 发财 红中 赤五条 ？".equals(TablePolicy.names("1m 1p 2s 3z 5z 6z 7z 0s -".split(" "))));
        String[] f="1m 9m 1p 2p 3p 0p 5p 6s 7s 8s 1z 2z 3z 0s".split(" ");
        TableVision.Image im=RackReaderTest.board(f,12);
        TableVision.Result r=RackReader.inspect(im,a->12);StringBuilder trace=new StringBuilder();
        RackReader.Sample sample=RackReader.sample(im,3,a->12,trace);
        check(r.frame.detail.equals("建议打西风 · 第 13 张"));check(sample.draw.detail.contains("打西风"));
        check(!((r.message+trace+sample.draw.detail+r.frame.detail).matches("(?s).*[0-9][mpsz].*")));
        check(trace.toString().contains("摸牌 · 赤五条"));
        System.out.println("RunLogTest PASS: "+count+" checks");
    }
}

package dev.riichistyle.inject;
import dev.riichistyle.manager.HandTrial;
import dev.riichistyle.manager.TablePolicy;
public final class HandTrialTest {
    static void check(boolean valid){if(!valid)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        String apk=args[0];
        TablePolicy p=new TablePolicy(apk);
        String hand="1m 9m 1p 2p 3p 0p 6p 7p 1s 2s 3s 4z 5z 7z";
        check(HandTrial.evaluate(p,3,hand).contains("切红中 · 第 14 张"));
        check(HandTrial.evaluate(p,4,hand.replace(' ','，')).contains("切北风 · 第 12 张"));
        check(HandTrial.evaluate(p,3,hand.replace("9m","2m")).contains("三麻牌组"));
        check(HandTrial.evaluate(p,4,hand.replace("7z","-")).contains("未识别"));
        check(HandTrial.evaluate(p,4,hand.replace("1m 9m","9m 1m")).contains("顺序"));
        check(HandTrial.evaluate(p,4,hand.replace("7z","0p")).contains("重复"));
        check(HandTrial.evaluate(p,4,"1m").contains("需要 14 张"));
        String cn="一万 九万 一筒 二筒 三筒 赤五筒 六筒 七筒 一条 二条 三条 北风 白板 红中";
        String report=HandTrial.evaluate(p,3,cn);
        check(report.contains(cn) && report.equals(HandTrial.evaluate(p,3,hand)));
        check(!report.matches("(?s).*[0-9][mpsz].*"));
        System.out.println("Signed APK hand trials PASS");
    }
}

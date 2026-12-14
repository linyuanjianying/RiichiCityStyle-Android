package dev.riichistyle.inject;

import java.util.*;
import java.io.*;
import dev.riichistyle.inject.ActionPlan.Option;
import dev.riichistyle.manager.HandTrial;
import dev.riichistyle.manager.TablePolicy;
import static dev.riichistyle.inject.TurnGate.*;
import static dev.riichistyle.inject.TableVisionTest.*;

public final class ActionPlanTest {
    static final Kind[] ACTIONS={Kind.DRAW,Kind.WIN,Kind.PASS,Kind.ROUND,Kind.RESULT,Kind.REWARD,Kind.NEXT,Kind.RECONNECT};
    static final int[] SWITCH={1,1,1,2,4,4,8,16};
    static byte[] snapshot(TableVision v)throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();v.save(new DataOutputStream(out));return out.toByteArray();
    }
    static void matrix()throws Exception {
        TableVision base=new TableVision(W);
        for(Kind k:ACTIONS)base.mark(k,board(k),button(k),button(k)+80);
        TableVision.Image image=board(Kind.DRAW);
        TurnGate gate=new TurnGate(new Random(1));
        Option[] options={Option.PLAY,Option.ROUND,Option.RESULTS,Option.NEXT,Option.RECOVER};
        for(int mask=0;mask<256;mask++) {
            TableVision v=new TableVision(W);
            if((mask&1)!=0){v.layout(card(0),card(12),card(13));v.learn(image,String.join(" ",LABELS));}
            for(int i=0;i<8;i++)if((mask&(1<<i))!=0)v.markers.put(ACTIONS[i],base.markers.get(ACTIONS[i]));
            for(int bits=0;bits<32;bits++) {
                EnumSet<Option> draft=EnumSet.noneOf(Option.class);
                for(int i=0;i<5;i++)if((bits&(1<<i))!=0)draft.add(options[i]);
                ActionPlan plan=new ActionPlan(v,draft);draft.clear();
                boolean any=false;
                for(int i=0;i<8;i++) {
                    Kind k=ACTIONS[i];boolean expected=(bits&SWITCH[i])!=0 && (mask&(1<<i))!=0;
                    any|=expected;
                    check(plan.allows(k)==expected);
                    plan.arm(gate);
                    Frame frame=new Frame(k,"a","a",1,1);int sent=0;
                    for(int j=0;j<(k==Kind.RECONNECT?35:5);j++)if(plan.observe(gate,frame,false,j*330L,0,0)!=null)sent++;
                    if(sent!=(expected?1:0))throw new AssertionError(mask+"/"+bits+"/"+k+"/"+sent);
                    gate.stop();
                    for(int j=0;j<4;j++)check(plan.observe(gate,frame,false,20000+j*330L,0,0)==null);
                }
                check(plan.empty()!=any);
                for(Kind k:Kind.values())if(k.readOnly())check(!plan.allows(k));
            }
        }
        for(Option opt:options)check(opt.available(new TableVision(W)).equals("待校准"));
        TableVision partial=new TableVision(W);partial.markers.put(Kind.DRAW,base.markers.get(Kind.DRAW));
        check(!partial.drawReady());partial.layout(card(0),card(12),card(13));check(!partial.drawReady());
        partial.markers.put(Kind.PASS,base.markers.get(Kind.PASS));check(Option.PLAY.available(partial).equals("跳过"));
        check(new ActionPlan(partial,EnumSet.of(Option.PLAY)).summary.startsWith("可启动 · 跳过\n"));
        for(int level=0;level<=10;level++)check(TableVision.trialLevel(true,level)==0 && TableVision.trialLevel(false,level)==level);
        System.out.println("ActionPlan matrix PASS: 32 selections x 256 calibration states");
    }
    static void calibration()throws Exception {
        TableVision v=new TableVision(W);TableVision.Image im=board(Kind.DRAW);int b=button(Kind.DRAW);
        v.mark(Kind.ROUND,board(Kind.ROUND),button(Kind.ROUND),button(Kind.ROUND)+80);
        byte[] before=snapshot(v);
        int[] points={card(0),card(12),card(13),b,b+80};
        TableVision staged=v.quickDraft(im,points);
        try{staged.learn(im,"- - - - - - - - - - - - - -");throw new AssertionError();}catch(IllegalArgumentException expected){}
        check(!staged.drawReady());
        staged.learn(im,String.join(" ",LABELS));check(staged.drawReady());
        check(Arrays.equals(before,snapshot(v)));check(staged.markers.containsKey(Kind.ROUND));
        byte[] saved=snapshot(staged);
        TableVision next=staged.quickDraft(im,points);next.learn(im,String.join(" ",LABELS));
        check(Arrays.equals(saved,snapshot(staged)));
        points[4]=b;
        try{staged.quickDraft(im,points);throw new AssertionError();}catch(IllegalArgumentException expected){}
        check(Arrays.equals(saved,snapshot(staged)));
        TableVision restored=TableVision.load(new DataInputStream(new ByteArrayInputStream(saved)),W);
        check(restored.drawReady() && Arrays.equals(restored.readHand(im),LABELS));
        reject(v,im,true);
        System.out.println("Quick calibration, cancelled edits and restore PASS");
    }
    static void trial(String apk)throws Exception {
        TablePolicy p=new TablePolicy(apk);
        String hand="1m 9m 1p 2p 3p 0p 6p 7p 1s 2s 3s 4z 5z 7z";
        check(HandTrial.evaluate(p,3,hand).contains("切中（7z） · 第 14 张"));
        check(HandTrial.evaluate(p,4,hand.replace(' ','，')).contains("切北（4z） · 第 12 张"));
        check(HandTrial.evaluate(p,3,hand.replace("9m","2m")).contains("三麻牌组"));
        check(HandTrial.evaluate(p,4,hand.replace("7z","-")).contains("未识别"));
        check(HandTrial.evaluate(p,4,hand.replace("1m 9m","9m 1m")).contains("顺序"));
        check(HandTrial.evaluate(p,4,hand.replace("7z","0p")).contains("重复"));
        check(HandTrial.evaluate(p,4,"1m").contains("需要 14 张"));
        TableVision.Image im=board(Kind.DRAW);int b=button(Kind.DRAW);
        TableVision v=new TableVision(W).quickDraft(im,new int[]{card(0),card(12),card(13),b,b+80});
        v.learn(im,hand);
        for(int count:new int[]{3,4}){
            TableVision.Result r=v.inspect(im,tiles->p.choose(count,tiles));
            check(r.frame!=null && r.frame.x==card(count==3?13:11)%W);
        }
        System.out.println("Signed APK trial and synthetic board -> 3p/4p model PASS");
    }
    public static void main(String[] args)throws Exception {
        if(args.length==1)trial(args[0]);else {matrix();calibration();}
    }
}

package dev.riichistyle.inject;

import java.util.Random;
import static dev.riichistyle.inject.TurnGate.*;

public final class TurnGateTest {
    private final TurnGate gate=new TurnGate(new Random(1));
    private long now=10025;
    private final Frame lost=frame(Kind.RECONNECT,"network prompt"),draw=frame(Kind.DRAW,"A");
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    static Frame frame(Kind k,String key){return new Frame(k,key,k.name(),100,100);}
    Frame sample(Frame f){return gate.observe(f,f==null,now,0,0);}
    void quiet(Frame f,int n){for(int i=0;i<n;i++){now+=330;check(sample(f)==null);}}
    void expect(Frame f){quiet(f,2);now+=330;check(sample(f)==f);}
    void at(long target){
        while(now+330<target-1){now+=330;check(sample(lost)==null);}
        now=target-1;check(sample(lost)==null);now++;check(sample(lost)==lost);
        now++;check(sample(lost)==null);
    }
    void recovery(){
        gate.recover=true;check(sample(lost)==null);
        long due=now+10000;at(due);
        for(int wait:new int[]{30000,60000,120000,120000})at(due+=wait);
        // A stable calibrated table, even in read-only play mode, resets the retry cycle.
        quiet(draw,3);quiet(lost,1);at(now+10000);
        long retry=now-1+30000;quiet(null,3);quiet(lost,1);at(retry);
    }
    void gaps(){
        gate.recover=true;quiet(lost,26);now+=10000;check(sample(lost)==null);
        quiet(lost,23);quiet(null,1);quiet(lost,1);at(now+10000);
        long retry=now-1+30000;quiet(null,3);quiet(lost,1);at(retry);
        gate.stop();quiet(lost,40);check(!gate.armed());
        gate.recover=true;gate.deadline=now+5000;quiet(lost,32);check(!gate.armed());
    }
    void gestures(){
        gate.play=true;quiet(draw,2);quiet(frame(Kind.DRAW,"noise"),1);gate.touch(0);quiet(draw,8);
        for(int action:new int[]{5,2,6,2}){gate.touch(action);quiet(frame(Kind.DRAW,"B"),4);check(gate.holding);}
        gate.touch(1);check(!gate.holding);quiet(null,8);quiet(draw,6);
        Frame next=frame(Kind.DRAW,"B");expect(next);quiet(null,4);quiet(next,5);
        gate.touch(0);gate.touch(3);check(!gate.holding);quiet(next,4);expect(draw);
        gate.stop();gate.play=true;gate.touch(0);gate.touch(1);quiet(draw,4);expect(next);
    }
    void switches(){
        for(Kind k:new Kind[]{Kind.ROUND,Kind.RESULT,Kind.REWARD,Kind.NEXT}){
            gate.stop();gate.play=true;Frame f=frame(k,"");quiet(f,4);
            gate.round=k==Kind.ROUND;gate.results=k==Kind.RESULT||k==Kind.REWARD;gate.rematch=k==Kind.NEXT;
            check(gate.enabled(k));check(gate.enabled(Kind.NEXT)==(k==Kind.NEXT));
            check(gate.enabled(Kind.ROUND)==(k==Kind.ROUND));quiet(f,1);
            gate.round=gate.results=gate.rematch=false;quiet(f,4);
        }
        gate.round=gate.results=gate.rematch=true;
        for(Kind k:new Kind[]{Kind.ROUND,Kind.RESULT,Kind.REWARD,Kind.NEXT})expect(frame(k,""));
        gate.stop();check(!gate.armed());quiet(draw,4);
        gate.stop();gate.play=true;gate.deadline=now+990;quiet(draw,4);check(!gate.armed());
    }
    public static void main(String[] args){
        new TurnGateTest().recovery();new TurnGateTest().gaps();new TurnGateTest().gestures();new TurnGateTest().switches();
        System.out.println("TurnGateTest OK");
    }
}

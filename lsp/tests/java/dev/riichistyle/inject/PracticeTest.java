package dev.riichistyle.inject;

import java.util.Random;
import static dev.riichistyle.inject.RackReader.*;
import static dev.riichistyle.inject.TurnGate.*;

/** Offline checks. A returned frame represents an intention only. */
public final class PracticeTest {
    static int checks;
    static void expect(boolean ok,String why){checks++;if(!ok)throw new AssertionError(why);}
    static final Sample held=new Sample("A",null,null), other=new Sample("B",null,null);
    static final Sample draw=new Sample("A","A",new Frame(Kind.DRAW,"A+1","one",100,420));
    static final Sample change=new Sample("B","B",new Frame(Kind.DRAW,"B+1","two",100,420));
    final Practice run=new Practice();
    final TurnGate gate=new TurnGate(new Random(1));
    long now; int delay;
    PracticeTest(){gate.play=true;}
    void step(Sample sample,int dt,boolean emit){
        Frame actual=run.update(sample,now+=dt,gate,delay,delay);
        expect(emit ? actual!=null && actual==sample.draw : actual==null,"t="+now+" "+run.status);
    }
    void quiet(Sample sample,int count){for(int i=0;i<count;i++)step(sample,330,false);}
    void initial(){quiet(held,2);expect(run.base!=null,"missing base");}
    void send(){quiet(draw,2);step(draw,330,true);expect(run.expected!=null,"missing confirmation");}
    static void transitions(){
        for(int missing=0;missing<=3;missing++){
            PracticeTest t=new PracticeTest();t.initial();t.quiet(null,missing);
            if(missing<=2)t.send();else t.quiet(draw,6);
        }
        PracticeTest t=new PracticeTest();t.initial();t.step(null,510,false);t.step(draw,491,false);t.quiet(draw,5);
        t=new PracticeTest();t.quiet(held,1);t.quiet(null,1);t.quiet(held,1);t.quiet(draw,5);
        t=new PracticeTest();t.initial();t.quiet(null,1);t.quiet(change,4);t.quiet(draw,4);
        t=new PracticeTest();t.initial();t.delay=5;t.quiet(draw,2);t.quiet(null,1);t.quiet(draw,3);t.step(draw,330,true);
        t=new PracticeTest();t.initial();t.quiet(draw,2);t.gate.stop();t.quiet(draw,6);
        t=new PracticeTest();t.initial();t.gate.deadline=t.now+990;t.quiet(draw,6);expect(!t.gate.armed(),"deadline");
    }
    static void confirmations(){
        {
            PracticeTest t=new PracticeTest();t.initial();t.send();
            t.quiet(draw,2);t.quiet(held,1);t.quiet(null,1);t.quiet(held,1);
            expect(t.run.expected!=null && !t.run.done,"confirmation across obstruction");
            t.quiet(held,1);expect(t.run.expected==null && !t.run.done,"wrong finish state");
            t.send();t.quiet(draw,4);t.quiet(held,2);expect(t.run.expected==null,"second turn");
            t.gate.stop();t.quiet(draw,6);expect(!t.gate.armed(),"stop did not persist");
        }
        PracticeTest t=new PracticeTest();t.initial();t.send();t.quiet(other,2);
        expect(t.run.done && t.run.status.contains("不符"),"mismatched rack");t.quiet(draw,5);
        t=new PracticeTest();t.initial();t.send();t.quiet(null,12);t.step(held,539,false);t.step(held,1,false);
        expect(t.run.done && t.run.status.contains("未确认"),"timeout at 4500 ms");t.quiet(draw,6);
    }
    static void controls()throws Exception{
        TableVision.Policy never=tiles->{throw new AssertionError("unexpected inference");};
        String[] f="1m 2m 3m 0m 5m 6p 7p 8p 1s 2s 3s 4z 7z 5m".split(" ");
        expect(sample(RackReaderTest.board(f,12),3,never)==null,"invalid sanma");
        f[5]="5z";expect(sample(RackReaderTest.board(f,12),4,never)==null,"plain white obstruction");
    }
    public static void main(String[] args)throws Exception{
        transitions();confirmations();controls();System.out.println("PracticeTest PASS: "+checks+" checks");
    }
}

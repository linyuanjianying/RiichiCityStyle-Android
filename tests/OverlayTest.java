package dev.riichistyle.manager;

public final class OverlayTest {
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    private static void names() throws Exception {
        java.util.Map<String,Object> saved=new java.util.HashMap<>();
        OpponentNames session=new OpponentNames();
        check(session.mode(saved,3)==OpponentNames.SEATS);
        saved.put("alias1","legacy");
        check(session.mode(saved,4)==OpponentNames.CUSTOM && session.mode(saved,3)==OpponentNames.CUSTOM);
        saved.put(OpponentNames.key(3,1),"");
        check(OpponentNames.custom(saved,3)[1].isEmpty());
        check(OpponentNames.custom(saved,4)[1].equals("legacy"));
        saved.put(OpponentNames.key(3,1),"Three");
        saved.put(OpponentNames.modeKey(3),OpponentNames.PRESET);
        saved.put(OpponentNames.modeKey(4),OpponentNames.SEATS);
        for(int n:new int[]{3,4}){
            String[] seats=n==3?new String[]{"L","R"}:new String[]{"L","A","R"};
            String[] preset={"Sheep","Tiger","Eagle"}, custom=OpponentNames.custom(saved,n);
            String roster="{'type':'start_game','names':['PrivateLeft','PrivateSelf',null"+(n==3?"":",'PrivateAcross'")+"]}\n";
            String round=ReplayTest.start(n==3)+ReplayTest.draw(0,"?")+ReplayTest.cut(0,"F")+ReplayTest.draw(1,"5sr");
            Replay r=ReplayTest.load(roster+round).get(0);
            int stored=n==3?OpponentNames.PRESET:OpponentNames.SEATS;
            check(session.mode(saved,n)==stored);
            session.useOriginals(n,true);
            check(session.mode(saved,n)==OpponentNames.ORIGINAL);
            check(new OpponentNames().mode(saved,n)==stored);
            String[] app=OpponentNames.resolve(session.mode(saved,n),seats,preset,custom,r,false);
            String[] overlay=OpponentNames.resolve(session.mode(saved,n),seats,preset,custom,r,true);
            check(app[0].equals("PrivateLeft") && app[n-2].equals("R"));
            check(java.util.Arrays.equals(overlay,seats));
            check(OpponentNames.resolve(OpponentNames.CUSTOM,seats,preset,custom,r,false)[1].equals(n==3?"Three":"legacy"));
            check(OpponentNames.resolve(OpponentNames.PRESET,seats,preset,custom,r,true)[0].equals("Sheep"));
            try(java.io.InputStream in=new java.io.FileInputStream("app/src/main/assets/akagi/akagi"+n+"p.safetensors")){
                Akagi net=new Akagi(n,in);
                int[] calls={0};
                Review anonymous=new Review(new Hand(r),r,net,x->{calls[0]++;return net.predict(x);},"Akagi",seats);
                int before=calls[0];
                Review named=anonymous.withNames(app,overlay);
                Review restored=named.withNames(seats,seats);
                check(before>0 && calls[0]==before && restored.text.equals(anonymous.text));
                check(restored.recordOnly.equals(anonymous.recordOnly) && restored.fallback==anonymous.fallback);
                check(named.text.contains("PrivateLeft") && !named.text.contains("PrivateSelf"));
                check(named.overlayText.equals(anonymous.text) && named.recordOnly.equals(anonymous.recordOnly));
                check(!named.overlayText.contains("Private") && !named.recordOnly.contains("Private"));
            }
            session.useOriginals(n,false);
            check(session.mode(saved,n)==stored);
        }
        System.out.println("Name checks passed (legacy, independent modes, original names confined to app)");
    }
    private static void checkCuts(String text, Replay frame){
        java.util.List<String> tiles=new java.util.ArrayList<>();
        Review.highlightedCuts(text, i->tiles.add(text.substring(i,i+3)));
        java.util.List<String> expected=new java.util.ArrayList<>();
        for(int p=0;p<frame.players;p++)for(int k=0;k<frame.discards[p].length;k++){
            if(frame.tsumogiri[p][k] && !frame.unknownCut[p][k])
                expected.add(Hand.name(frame.discards[p][k])+"*");
        }
        check(tiles.equals(expected));
    }
    private static void reports() throws Exception {
        names();
        String sample="建议 2s*\n牌河 · * 摸切，? 切牌方式未知，赤五合并为五\n"
                +"本人  25000\n\n5p*  25000\n1m* 2p? 3s 4z* \n上家  25000\n7z*";
        java.util.List<Integer> spans=new java.util.ArrayList<>();
        Review.highlightedCuts(sample,spans::add);
        check(spans.equals(java.util.Arrays.asList(sample.indexOf("1m*"),sample.indexOf("4z*"),sample.indexOf("7z*"))));
        Review.highlightedCuts("手动输入 5p*", i->{throw new AssertionError();});
        OverlayState timer=new OverlayState(0,1,false,500);
        check(timer.start(100));
        String[] aliases={"上家","对家","下家"};
        int frames=0, responses=0, cuts=0;
        for(int n:new int[]{3,4}){
            Akagi net;
            try(java.io.InputStream in=new java.io.FileInputStream("app/src/main/assets/akagi/akagi"+n+"p.safetensors")){
                net=new Akagi(n,in);
            }
            int[] calls={0};
            Review.Policy policy=x->{calls[0]++;return net.predict(x);};
            for(Replay r:ResponseTest.city(n==3?"sanma":"calls",n==3?0:1,true)){
                Review review=new Review(new Hand(r),r,net,policy,"Akagi",aliases);
                int before=calls[0];
                String full="Mortal · 测试\n"+review.text;
                OverlayState.Report pair=new OverlayState.Report(full,review.recordOnly);
                checkCuts(pair.display(false),r);
                checkCuts(pair.display(true),r);
                String[] tileNames={"5p*","1m*","7z*"};
                Review renamed=review.withNames(tileNames,aliases);
                checkCuts(renamed.text,r);
                checkCuts(renamed.overlayText,r);
                String prefix=r.title+"  ·  "+n+" 人\n"+(r.actual().isEmpty()?"":"实战："+r.actual()+"\n");
                String expected=prefix+review.text.substring(review.text.indexOf("\n牌河 ·"));
                for(int i=0;i<20;i++){
                    check(pair.display(false).equals(expected));
                    check(pair.display(true).equals(full));
                }
                check(calls[0]==before && timer.left(1100)==59000);
                check(!pair.record.contains("排名") && !pair.record.contains("风险") && !pair.record.contains("番点"));
                if(r.response())responses++;
                if(review.text.contains("模型切牌排名"))cuts++;
                frames++;
            }
            check(calls[0]>0);
            Review manual=new Review(new Hand(n,"19m123067p123s11z0s","",""),null,net,policy,"Akagi",aliases);
            check(manual.recordOnly.equals("手动输入  ·  "+n+" 人"));
            check(manual.text.contains("切牌排序"));
        }
        check(frames==9 && responses==2 && cuts>0);
        for(String invalid:new String[]{null," ",new String(new char[16385]).replace('\0','x')}){
            try{new OverlayState.Report("full",invalid);throw new AssertionError();}catch(IllegalArgumentException expected){}
            try{new OverlayState.Report(invalid,"record");throw new AssertionError();}catch(IllegalArgumentException expected){}
        }
        System.out.println("Report checks passed: 9 frames, 2 manual hands, 180 toggle cycles");
    }
    private static void languages(){
        OverlayState state=new OverlayState(0,2,false,378);
        String[] off={"剩余时间  未开启","剩餘時間  未開啟","Time left  Off","残り時間  オフ"};
        for(int i=1;i<=4;i++)check(OverlayText.remaining(i,state,0).equals(off[i-1]));
        check(state.start(500));
        long version=state.revision();
        for(int lang:new int[]{1,2,3,4,1,0,99}){
            for(OverlayText key:OverlayText.values()){
                check(!key.get(lang).trim().isEmpty());
                if(lang==0 || lang==99)check(key.get(lang).equals(key.get(3)));
            }
            check(OverlayText.remaining(lang,state,1500).endsWith("  00:01:59"));
            check(state.revision()==version && state.left(1500)==119000 && !state.right && state.vertical==378);
        }
        System.out.println("Overlay language checks passed: "+OverlayText.values().length+" keys, 4 languages, fallback, timer and position");
    }
    private static void reportLink(){
        OverlayState.ReportLink link=new OverlayState.ReportLink();
        OverlayState a=new OverlayState(0,1,false,350),b=new OverlayState(0,1,true,900);
        OverlayState.Report one=new OverlayState.Report("rank one","record one");
        OverlayState.Report two=new OverlayState.Report("rank two","record two");
        OverlayState.Report[] view={one};
        check(link.connect(0)==null && !link.send(null,0,two));
        check(a.start(100));
        link.attach(a,r->view[0]=r);
        Object first=link.connect(100);
        check(link.send(first,101,null) && view[0]==null);
        check(link.send(first,102,two) && view[0].display(false).equals("record two"));
        check(view[0].display(true).equals("rank two") && a.left(102)==59998);
        check(link.capture(null,102)==null && !link.clearIfUnchanged(null,102));
        Object original=link.capture(first,102);
        check(original!=null && link.send(first,102,two));
        check(!link.clearIfUnchanged(original,102) && view[0]==two);
        Object current=link.capture(first,102);
        check(link.clearIfUnchanged(current,102) && view[0]==null);
        check(!link.clearIfUnchanged(current,102) && link.capture(first,102)==null);
        check(link.send(first,102,two) && a.left(102)==59998);
        Object beforeAttach=link.capture(first,102);
        link.attach(a,r->view[0]=r);
        check(!link.clearIfUnchanged(beforeAttach,103) && link.capture(first,103)==null);
        check(!link.send(first,103,one) && view[0]==two);
        Object second=link.connect(104);
        Object beforeExpiry=link.capture(second,104);
        check(beforeExpiry!=null && !link.clearIfUnchanged(beforeExpiry,60100) && view[0]==two);
        check(!link.send(second,60100,one) && link.connect(60100)==null);
        link.attach(b,r->view[0]=r);
        link.detach(a);
        check(!link.send(second,60200,null) && link.send(link.connect(60200),60200,one));
        Object last=link.connect(60201);
        link.detach(b);
        check(!link.send(last,60202,two) && view[0]==one);
        System.out.println("Overlay sync checks passed (clear, replacement, expiry, close and reopen)");
    }
    private static void safeArea(){
        OverlayState.Axis left=new OverlayState.Axis(900,80,20,64,44,4);
        check(left.start==4 && left.length==768);
        check(left.constrain(-100,200)==4 && left.constrain(999,200)==572);
        OverlayState.Axis right=new OverlayState.Axis(900,20,80,44,64,4);
        check(right.start==28 && right.length==left.length);
        OverlayState anchor=new OverlayState(0,1,true,750);
        for(int extent:new int[]{1,40,120,360,720,1080,2400}){
            for(int inset:new int[]{0,12,44,96}){
                OverlayState.Axis axis=new OverlayState.Axis(extent,inset,0,64,28,8);
                check(axis.start>=0 && axis.length>=1 && axis.start+axis.length<=Math.max(1,extent-inset));
                for(int height:new int[]{48,224,414}){
                    int size=Math.min(height,axis.length), travel=axis.travel(size);
                    int y=axis.start+anchor.y(travel);
                    check(axis.constrain(y,size)==y && y+size<=axis.start+axis.length);
                    check(axis.constrain(-1,size)==axis.start && axis.constrain(9999,size)==axis.start+travel);
                }
            }
        }
        check(anchor.vertical==750 && anchor.right);
        System.out.println("Safe area checks passed (asymmetric insets, folded, expanded, small displays)");
    }
    public static void main(String[] args) throws Exception {
        safeArea();
        reportLink();
        languages();
        reports();
        OverlayState.Visibility visibility = new OverlayState.Visibility();
        StringBuilder changes = new StringBuilder();
        Runnable listener = () -> changes.append(visibility.isShowing() ? '1' : '0');
        visibility.observe(listener);
        visibility.observe(listener);
        visibility.publish(false);
        visibility.publish(true);
        visibility.publish(true);
        visibility.publish(false);
        check(changes.toString().equals("10"));
        visibility.remove(listener);
        visibility.publish(true);
        check(visibility.isShowing() && changes.toString().equals("10"));
        visibility.observe(() -> visibility.remove(listener));
        visibility.observe(listener);
        visibility.publish(false);
        check(!visibility.isShowing() && changes.toString().equals("10"));
        int[] legacyOpacity={100,85,70,55,40,25};
        for(int i=0;i<legacyOpacity.length;i++)check(OverlayState.opacity(null,i)==legacyOpacity[i]);
        check(OverlayState.opacity(null,null)==100 && OverlayState.opacity("bad",2)==70);
        check(OverlayState.opacity(-1,0)==25 && OverlayState.opacity(101,5)==100);
        check(OverlayState.backgroundAlpha(25)==64 && OverlayState.backgroundAlpha(100)==255);
        check((OverlayState.backgroundColor(25)>>>24)==64 && (OverlayState.backgroundColor(100)>>>24)==255);
        for(int p=25;p<=100;p++){
            check(OverlayState.opacity(p,4)==p);
            if(p>25)check(OverlayState.backgroundAlpha(p)>OverlayState.backgroundAlpha(p-1));
        }
        for(Object pref:new Object[]{null,false,"true",1,true}){
            check(!OverlayState.hidden(false,pref));
            check(OverlayState.hidden(true,pref)==Boolean.TRUE.equals(pref));
        }
        OverlayState s = new OverlayState(0, 30, true, 180);
        long t = 3950000000L;
        check(!s.active() && !s.expired(t));
        check(s.start(t) && s.clock(t).equals("00:30:00"));
        check(s.clock(t+1).equals("00:30:00") && s.clock(t+1000).equals("00:29:59"));
        s.adjust(false, -30);
        check(!s.start(t+1300) && s.left(t+1300)==1798700);
        check(!s.expired(t+1799999) && s.expired(t+1800000));
        check(s.duration()==30 && !s.cancel(t+1800000,s.revision()));
        s=new OverlayState(0,0,true,180);
        check(!s.start(t) && !s.active());
        long stale=s.revision();
        s.adjust(true,-1);s.adjust(false,-1);
        check(!s.start(t,0,1,stale) && !s.start(t,100,0,s.revision()) && !s.start(t,0,60,s.revision()));
        check(s.duration()==5999 && s.start(t) && s.clock(t).equals("99:59:00"));
        s.adjust(true,1);s.adjust(false,2);
        check(s.clock(t+1000).equals("99:58:59"));
        check(s.duration()==5999 && !s.start(t+1000));
        long oldVersion=s.revision();
        check(s.cancel(t+1000,oldVersion) && !s.active());
        check(s.start(t+1000,0,1,s.revision()) && s.clock(t+1000).equals("00:01:00"));
        check(!s.cancel(t+1001,oldVersion));
        OverlayState.TimerControl controls=new OverlayState.TimerControl();
        int[] updates={0};
        check(controls.snapshot()==null);
        OverlayState first=new OverlayState(0,30,false,0);
        controls.attach(first,()->updates[0]++);
        OverlayState.TimerControl.Snapshot dialog=controls.snapshot();
        check(!controls.apply(dialog,t,0,0) && controls.apply(dialog,t,0,1));
        check(!controls.apply(dialog,t+1,1,0) && first.left(t+1)==59999);
        OverlayState.TimerControl.Snapshot cancel=controls.snapshot();
        check(cancel.running && cancel.remaining(t+1000).equals("00:00:59"));
        controls.detach(first);
        check(!controls.apply(cancel,t+2,0,0));
        OverlayState second=new OverlayState(0,1,true,0);
        controls.attach(second,()->updates[0]++);
        controls.detach(first);
        check(second.start(t) && !controls.apply(cancel,t+3,0,0));
        check(controls.apply(controls.snapshot(),t+4,0,0) && !second.active());
        dialog=controls.snapshot();
        second.adjust(false,1);
        check(!controls.apply(dialog,t+5,0,1) && updates[0]==2);
        check(controls.apply(controls.snapshot(),t+6,0,1));
        check(!controls.apply(controls.snapshot(),t+60006,0,0) && updates[0]==3);
        controls.detach(second);
        check(controls.snapshot()==null);
        System.out.println("Shared timer checks passed (stale dialogs, duplicate start, replacement, expiry)");
        s.dock(399,300,800,400);check(!s.right && s.y(800)==600);
        s.dock(0,0,0,0);check(!s.right && s.y(0)==0 && s.y(400)==300);
        s.dock(400,450,800,400);check(s.right && s.y(100)==100);
        s.dock(799,-10,800,400);check(s.right && s.y(100)==0);
        check(s.clock(t+60001).equals("00:00:01"));
        OverlayState restored=new OverlayState(s.hours(),s.minutes(),s.right,s.vertical);
        check(restored.duration()==1 && !restored.active() && restored.right && restored.y(500)==0);
        for(int i=0;i<6000;i++){
            OverlayState a=new OverlayState(i/60,i%60,false,1000-i%1001);
            check(a.start(t)==(i!=0));
            check(a.left(t)==i*60000L);
            check(a.y(317)>=0 && a.y(317)<=317);
        }
        System.out.println("OverlayTest OK (6000 settings, expiry, restart and docking)");
    }
}

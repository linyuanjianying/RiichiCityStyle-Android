package dev.riichistyle.manager;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class ReplayDocumentTest {
    private static void check(boolean ok) { if(!ok)throw new AssertionError(); }
    private static InputStream stream(String text){
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)) {
            @Override public int read(byte[] buf,int off,int n){return super.read(buf,off,Math.min(n,7));}
        };
    }
    private static void reject(ReplayDocument d,String text)throws Exception{
        try{d.refresh(stream(text));throw new AssertionError("invalid refresh succeeded");}
        catch(IOException|IllegalArgumentException expected){}
    }
    private static void same(List<Replay> reference,ReplayDocument current){
        check(reference.size()==current.frames.size());
        for(int i=0;i<reference.size();i++){
            Replay a=reference.get(i),b=current.frames.get(i);
            check(a.prefix().equals(b.prefix()) && a.title.equals(b.title) && a.hand.equals(b.hand)
                && a.actual().equals(b.actual()) && a.actualTile()==b.actualTile() && a.seen.equals(b.seen));
        }
    }
    private static void playback(ReplayDocument two,ReplayDocument one){
        for(int[] values:new int[][]{{-1,0,1},{11,1,2},{0,-1,1},{0,4,3},{0,0,51}}){
            try{new ReplayDocument.Playback(values[0],values[1],values[2]);throw new AssertionError();}
            catch(IllegalArgumentException expected){}
        }
        Random rng=new Random(144);
        for(int tick=0;tick<=50;tick++)check(new ReplayDocument.Playback(10,tick,tick).delayMillis(rng)==100*tick);
        ReplayDocument.Playback p=new ReplayDocument.Playback(0,20,50);
        Set<Integer> seen=new HashSet<>();
        for(int i=0;i<3000;i++){
            int ms=p.delayMillis(rng);check(ms>=2000 && ms<=5000 && ms%100==0);seen.add(ms);
        }
        check(seen.size()==31 && !p.active() && !p.start(one,0) && !p.start(two,1) && !p.start(two,-1));
        check(p.start(two,0) && !p.start(two,0));
        Object stale=p.queue(two,0);
        check(stale!=null && p.queue(two,0)==null);
        p.stop();check(!p.active() && p.advance(stale,two,0)==-1);
        check(p.start(two,0));
        Object current=p.queue(two,0);
        check(p.advance(stale,two,0)==-1 && p.advance(current,two,0)==1);
        check(p.advance(current,two,0)==-1 && p.queue(two,1)==null && !p.active());
        check(p.start(two,0) && p.advance(p.queue(two,0),one,0)==-1 && !p.active());
        check(p.start(two,0) && p.advance(p.queue(two,0),two,1)==-1 && !p.active());
        System.out.println("Playback checks passed (delay, replacement, stale callbacks, final frame)");
    }
    private static void city(String example,int seat,boolean responses,int firstLines)throws Exception {
        List<String> lines=Files.readAllLines(Paths.get("examples/riichi-city-"+example+".jsonl"));
        String text=String.join("\n",lines.subList(0,firstLines))+"\n";
        ReplayDocument d=ReplayDocument.open(stream(text),true,seat,responses);
        for(int i=firstLines;i<lines.size();i++){
            String next=lines.get(i);
            ReplayDocument partial=d.refresh(stream(text+next.substring(0,next.length()-1)));
            check(partial.pending && partial.frames==d.frames);
            text+=next;
            d=partial.refresh(stream(text));
            check(!d.pending && d.refresh(stream(text))==d);
            same(CityRecord.read(stream(text),seat,responses),d);
            text+="\n";
            d=d.refresh(stream(text));
        }
        check(d.frames.size()==(seat==0?3:responses?6:4));
    }
    private static void maskedDraw(String example,int seat,int beforeDraw,boolean responses)throws Exception{
        List<String> lines=Files.readAllLines(Paths.get("examples/riichi-city-"+example+".jsonl"));
        String prefix=String.join("\n",lines.subList(0,beforeDraw))+"\n";
        String masked="{\"cmd\":\"cmd_in_card_brc\",\"data\":{\"user_id\":"+(seat+1)+",\"card\":0}}\n";
        String prompt=lines.get(beforeDraw)+"\n";
        ReplayDocument base=ReplayDocument.open(stream(prefix),true,seat,responses);
        ReplayDocument waiting=base.refresh(stream(prefix+masked));
        check(!base.awaitingDraw && waiting.awaitingDraw && !waiting.pending && waiting.latestChanged(base));
        check(waiting.frames.size()==base.frames.size());
        ReplayDocument partial=waiting.refresh(stream(prefix+masked+prompt.substring(0,10)));
        check(partial.pending && partial.awaitingDraw && !partial.latestChanged(waiting));
        check(partial.refresh(stream(prefix+masked)).awaitingDraw);
        check(waiting.drawPlayers==(seat==0?3:4) && partial.drawPlayers==waiting.drawPlayers);
        reject(waiting,prefix+masked+"{\"cmd\":\"cmd_game_end\",\"data\":{}}\n");
        ReplayDocument complete=partial.refresh(stream(prefix+masked+prompt));
        check(!complete.pending && !complete.awaitingDraw && complete.latestChanged(partial));
        check(complete.frames.size()==base.frames.size()+1);
        same(CityRecord.read(stream(prefix+prompt),seat,responses),complete);
        ReplayDocument duplicate=complete.refresh(stream(prefix+masked+prompt+masked+prompt));
        check(!duplicate.awaitingDraw && !duplicate.latestChanged(complete));
        same(complete.frames,duplicate);
    }
    private static void firstDraw(int players,boolean responses)throws Exception{
        String example=players==3?"sanma":"calls";
        String opening=Files.readAllLines(Paths.get("examples/riichi-city-"+example+".jsonl")).get(0);
        if(players==3)opening=opening.replace(",277]","]");
        opening+="\n";
        String masked="{\"cmd\":\"cmd_in_card_brc\",\"data\":{\"user_id\":1,\"card\":0}}\n";
        String prompt="{\"cmd\":\"cmd_send_current_action\",\"data\":{\"in_card\":277}}\n";
        ReplayDocument first=ReplayDocument.open(stream(opening+masked),true,0,responses);
        check(first.frames.isEmpty() && first.awaitingDraw && first.drawPlayers==players && !first.pending);
        ReplayDocument again=first.refresh(stream(opening+masked+masked));
        check(again.frames.isEmpty() && !again.latestChanged(first));
        ReplayDocument partial=again.refresh(stream(opening+masked+masked+prompt.substring(0,9)));
        check(partial.pending && partial.awaitingDraw && partial.drawPlayers==players && !partial.latestChanged(again));
        reject(partial,opening+masked+masked+"{\"cmd\":\"cmd_game_end\",\"data\":{}}\n");
        ReplayDocument ready=partial.refresh(stream(opening+masked+masked+prompt));
        check(ready.latestChanged(partial) && !ready.awaitingDraw && ready.drawPlayers==0 && !ready.pending);
        check(ready.frames.size()==1 && ready.frames.get(0).players==players && ready.frames.get(0).hand.endsWith("0s"));
        same(CityRecord.read(stream(opening+prompt),0,responses),ready);
        try{ReplayDocument.open(stream(opening),true,0,responses);throw new AssertionError("empty opening accepted");}
        catch(IOException|IllegalArgumentException expected){}
    }
    public static void main(String[] args)throws Exception{
        for(boolean responses:new boolean[]{true,false}){
            firstDraw(3,responses);firstDraw(4,responses);
            maskedDraw("sanma",0,6,responses);
            maskedDraw("sanma",0,8,responses);
            maskedDraw("calls",1,12,responses);
            maskedDraw("calls",1,14,responses);
            city("sanma",0,responses,1);
            city("calls",1,responses,2);
        }
        String ready=ReplayTest.start(false).replace(ReplayTest.hand("1m 9m 1p 2p 3p 5pr 6p 7p 1s 2s 3s E E"),
                ReplayTest.hand("1p 2p 3p 4p 5p 6p 7p 8p 9p 1s 2s 3s E"));
        String drawn=(ready+ReplayTest.draw(0,"?")+ReplayTest.cut(0,"S")+ReplayTest.draw(1,"E")).replace('\'', '"');
        ReplayDocument beforeWin=ReplayDocument.open(stream(drawn),false,1,false);
        ReplayDocument afterWin=beforeWin.refresh(stream(drawn+"{\"type\":\"hora\",\"actor\":1,\"target\":1}\n"));
        check(afterWin.latestChanged(beforeWin) && afterWin.frames.get(0).actual().equals("自摸"));
        check(beforeWin.frames.get(0).actual().isEmpty() && afterWin.frames.get(0).prefix().equals(beforeWin.frames.get(0).prefix()));
        String round=(ReplayTest.start(false)+ReplayTest.draw(0,"?")+ReplayTest.cut(0,"F")+ReplayTest.draw(1,"5sr")).replace('\'', '"');
        String base="\ufeff"+round.replace("\n","\r\n");
        ReplayDocument original=ReplayDocument.open(stream(base),false,1,false);
        check(original.frames.size()==1 && original.frames.get(0).actual().isEmpty());
        String action=ReplayTest.cut(1,"5sr").replace('\'', '"');
        ReplayDocument tail=original.refresh(stream(base+action.substring(0,15)));
        check(tail.pending && tail.frames==original.frames);
        String more=base+action;
        ReplayDocument d=tail.refresh(stream(more));
        check(!d.pending && !d.frames.get(0).actual().isEmpty() && original.frames.get(0).actual().isEmpty());
        reject(d,base);reject(d,more.replace("25000","25001"));reject(d,more+"{bad}\n");reject(d,more+"{\n");
        reject(d,more+"\u0000");reject(d,more+"{"+new String(new char[65536]).replace('\0','x'));
        String second=more+"{\"type\":\"end_kyoku\"}\n"+round;
        ReplayDocument resumed=d.refresh(stream(second));
        same(Replay.read(stream(second),1,false),resumed);
        check(resumed.frames.size()==2);
        playback(resumed,d);
        ReplayDocument.Follow follow=new ReplayDocument.Follow();
        check(!follow.active() && follow.begin()==-1);
        long session=follow.start();
        check(follow.delay()==5000 && follow.changed(session));
        for(int i=0;i<100;i++)check(!follow.changed(session) && follow.delay()==350);
        long first=follow.begin();
        check(follow.valid(first) && follow.begin()==-1 && follow.delay()==5000);
        for(int i=0;i<100;i++)check(!follow.changed(session) && follow.begin()==-1);
        check(follow.finish(first) && follow.delay()==350);
        long catchUp=follow.begin();
        check(follow.delay()==5000 && follow.finish(catchUp) && !follow.finish(catchUp));
        long interrupted=follow.begin();
        check(!follow.changed(session) && follow.delay()==350);
        follow.stop();
        check(!follow.changed(session) && !follow.valid(interrupted) && !follow.finish(interrupted));
        long replacement=follow.start();
        check(!follow.changed(session) && follow.delay()==5000);
        long secondRead=follow.begin();
        check(!follow.finish(interrupted) && follow.begin()==-1 && follow.finish(secondRead));
        check(!follow.finish(secondRead) && follow.changed(replacement));
        follow.stop();
        check(!follow.changed(replacement) && follow.begin()==-1);
        System.out.println("Follow checks passed (notification bursts, catch-up, fallback, stale sessions)");
        check(!tail.latestChanged(original) && d.latestChanged(tail) && resumed.latestChanged(d));
        check(!resumed.refresh(stream(second+"{\"type\":\"none\"}\n")).latestChanged(resumed));
        String extra="{\"type\":\"none\",\"x\":\"\\\"}中文\"}";
        byte[] bytes=(second+extra).getBytes(StandardCharsets.UTF_8);
        ReplayDocument utf=resumed.refresh(new ByteArrayInputStream(bytes,0,bytes.length-4));
        check(utf.pending && utf.frames==resumed.frames);
        check(!utf.refresh(stream(second+extra)).pending);
        for(int i=1;i<extra.length();i++){
            ReplayDocument fragment=resumed.refresh(stream(second+extra.substring(0,i)));
            check(fragment.pending && fragment.frames==resumed.frames);
        }
        ReplayDocument noNewline=ReplayDocument.open(stream(base.trim()),false,1,false);
        check(!noNewline.pending && noNewline.frames.size()==1);
        check(!noNewline.refresh(stream(more)).frames.get(0).actual().isEmpty());
        reject(noNewline,base.trim()+"{}\n");
        reject(resumed,second+extra+"{}\n");
        System.out.println("ReplayDocumentTest OK (both formats, appended outcomes, EOF, truncation, partial UTF-8, new round)");
    }
}

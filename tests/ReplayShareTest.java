package dev.riichistyle.manager;

import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

public final class ReplayShareTest {
    private static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        String uri = "content://provider/game", other = "content://provider/other";
        for (int mask = 0; mask < 8; mask++) {
            String data = (mask & 1) == 0 ? null : uri;
            String stream = (mask & 2) == 0 ? null : new String(uri);
            String clip = (mask & 4) == 0 ? null : uri;
            int count = clip == null ? -1 : 1;
            check(Objects.equals(ReplayShare.singleFile(true, data, stream, count, clip), mask == 0 ? null : uri));
            check(ReplayShare.singleFile(false, data, stream, count, clip) == null);
        }
        check(ReplayShare.singleFile(true, uri, other, -1, null) == null);
        check(ReplayShare.singleFile(true, null, uri, 1, other) == null);
        check(ReplayShare.singleFile(true, uri, null, 1, null) == null);
        check(ReplayShare.singleFile(true, uri, uri, 2, uri) == null);
        check(ReplayShare.singleFile(true, uri, null, 0, null) == null);
        Set<Integer> codes = new HashSet<>();
        for (boolean city : new boolean[]{true,false}) for (boolean responses : new boolean[]{true,false}) {
            for (int seat=0;seat<4;seat++) {
                int code=ReplayShare.selection(city,seat,responses);
                check(codes.add(code) && ReplayShare.isReplay(code));
                check(ReplayShare.city(code)==city && ReplayShare.seat(code)==seat && ReplayShare.responses(code)==responses);
                check(ReplayShare.shouldOpen(code,false,false));
                check(!ReplayShare.shouldOpen(code,true,false));
                check(ReplayShare.shouldOpen(code,true,true));
            }
            if(city) {
                for(int seat:new int[]{0,1}){
                    int code=ReplayShare.selection(true,seat,responses);
                    String file="examples/riichi-city-"+(seat==0?"sanma":"calls")+".jsonl";
                    try(InputStream in=new FileInputStream(file)){
                        ReplayDocument doc=ReplayShare.open(in,code);
                        check(doc.frames.size()==(seat==0?3:responses?6:4));
                        check(doc.frames.get(0).absoluteSeat==seat && doc.frames.get(0).players==3+seat);
                        check(doc.frames.get(0).hand.equals(seat==0?"19m123067p123s11z0s":responses?"19m123405p123s11z":"19m1405p123s11z"));
                    }
                }
            } else {
                String text=ReplayTest.start(false)+ReplayTest.draw(0,"?")+ReplayTest.cut(0,"F")+ReplayTest.draw(1,"5sr");
                ReplayDocument doc=ReplayShare.open(new ByteArrayInputStream(text.replace('\'', '"').getBytes(StandardCharsets.UTF_8)), ReplayShare.selection(false,1,responses));
                check(doc.frames.get(0).hand.equals("19m123067p123s11z0s") && doc.responses==responses);
            }
        }
        for(int code:new int[]{Integer.MIN_VALUE,-1,3,4,9,26,30,Integer.MAX_VALUE}){
            check(!ReplayShare.isReplay(code) && !ReplayShare.shouldOpen(code,true,true));
            try{ReplayShare.open(null,code);throw new AssertionError();}catch(IllegalArgumentException expected){}
        }
        for(int seat:new int[]{-1,4})try{ReplayShare.selection(true,seat,false);throw new AssertionError();}catch(IllegalArgumentException expected){}
        for(String mime:new String[]{"application/json","application/jsonl","application/x-ndjson","application/jsonlines","text/json","text/plain","text/x-jsonl"})check(ReplayShare.accepts(mime));
        for(String mime:new String[]{null,"","image/png","application/zip","application/octet-stream","*/*"})check(!ReplayShare.accepts(mime));
        System.out.println("ReplayShareTest OK (16 selections, 3p/4p, MJAI, MIME and retry policy)");
    }
}

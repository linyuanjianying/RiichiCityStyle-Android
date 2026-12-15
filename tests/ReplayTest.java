package dev.riichistyle.manager;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.List;

public final class ReplayTest {
    static String hand(String s) { return "['" + s.replace(" ", "','") + "']"; }
    static String start(boolean three) {
        String unknown = hand("? ? ? ? ? ? ? ? ? ? ? ? ?");
        String own = hand("1m 9m 1p 2p 3p 5pr 6p 7p 1s 2s 3s E E");
        return "{'type':'start_kyoku','bakaze':'S','kyoku':2,'honba':1,'kyotaku':2,'oya':0,'dora_marker':'C','scores':"
                + (three ? "[35000,32000,36000]" : "[25000,22000,25000,26000]")
                + ",'tehais':[" + unknown + "," + own + "," + unknown + (three ? "" : "," + unknown) + "]}\n";
    }
    static String draw(int a, String t) { return "{'type':'tsumo','actor':" + a + ",'pai':'" + t + "'}\n"; }
    static String cut(int a, String t) { return "{'type':'dahai','actor':" + a + ",'pai':'" + t + "','tsumogiri':true}\n"; }
    static List<Replay> load(String s) throws Exception {
        return Replay.read(new ByteArrayInputStream(s.replace('\'', '"').getBytes(StandardCharsets.UTF_8)), 1);
    }
    static void reject(String s) throws Exception {
        try { load(s); } catch (IllegalArgumentException | IOException ok) { return; }
        throw new AssertionError("invalid replay accepted");
    }
    static void expect(boolean b) { if (!b) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        String first = start(false) + draw(0,"?") + "{'type':'reach','actor':0}\n" + cut(0,"F")
                + "{'type':'reach_accepted','actor':0}\n" + draw(1,"5sr");
        String game = first + cut(1,"5sr") + "{'type':'pon','actor':3,'target':1,'pai':'5sr','consumed':['5s','5s']}\n"
                + "{'type':'dahai','actor':3,'pai':'P','tsumogiri':false}\n" + draw(0,"?") + cut(0,"9p") + draw(1,"4p");
        List<Replay> all = load(game);
        expect(all.size() == 2);
        String roster="{'type':'start_game','names':['Left','Self','Right','Across']}\n";
        String end="{'type':'end_kyoku'}\n";
        List<Replay> named=load(roster+game+end+first+end+"{'type':'end_game'}\n"+first);
        expect(named.size()==4);
        for(int i=0;i<3;i++){
            Replay frame=named.get(i), original=all.get(i%2);
            expect(java.util.Arrays.equals(frame.opponentNames(),new String[]{"Left","Across","Right"}));
            expect(frame.prefix().equals(original.prefix()));
            expect(java.util.Arrays.equals(Akagi.observation(4,new Hand(frame),frame),
                    Akagi.observation(4,new Hand(original),original)));
        }
        named.get(0).opponentNames()[0]="changed";
        expect(named.get(0).opponentNames()[0].equals("Left"));
        expect(java.util.Arrays.equals(named.get(3).opponentNames(),new String[]{"","",""}));
        String threeRound=start(true)+draw(0,"?")+cut(0,"F")+draw(1,"5sr");
        String threeNames="{'type':'start_game','names':['L\\n\\u202e','Self',null]}\n";
        expect(java.util.Arrays.equals(load(threeNames+threeRound).get(0).opponentNames(),new String[]{"L",""}));
        expect(java.util.Arrays.equals(load(roster+threeRound).get(0).opponentNames(),new String[]{"",""}));
        expect(Replay.displayName(123).isEmpty() && Replay.displayName("12345678901234567890123😀").length()==23);
        System.out.println("MJAI nickname checks passed (3p/4p, missing names, isolation and reset)");
        Replay a = all.get(0), b = all.get(1);
        expect(a.roundWind == 1 && a.seatWind == 1 && a.turn == 1 && a.kyoku == 2 && a.honba == 1);
        expect(a.hand.equals("19m123067p123s11z0s") && a.seen.equals("6z") && a.dora.equals("7z"));
        expect(a.riichi[3] && a.riichiTile[3] == 32 && a.sticks == 3 && a.scores[3] == 24000 && a.scores[0] == 22000);
        expect(a.rivers[0][22] == 0 && b.rivers[0][22] == 1 && b.melds[2][22] == 3 && b.seen.equals("6z055s5z9p"));
        expect(b.turn == 2 && b.lastDiscard == 17 && !b.tsumogiri[2][0] && b.tsumogiri[0][0]);
        String sanma = start(true) + draw(0,"?") + cut(0,"9s") + draw(1,"N") + "{'type':'nukidora','actor':1}\n" + draw(1,"1m");
        Replay c = load(sanma).get(1);
        expect(c.players == 3 && c.kita[0] == 1 && c.seen.equals("9s4z") && c.hand.endsWith("1m"));
        String handCut=cut(1,"5sr").replace("true","false");
        reject(first+handCut);
        expect(load(first+handCut.replace("false","null")).get(0).actual().equals("切 0s"));
        expect(load(first.replace("5sr","1p")+handCut.replace("5sr","1p")).get(0).actual().equals("手切 1p"));
        expect(Hand.tileName("0s").equals("赤五条") && Hand.tileName("7z").equals("红中") && Hand.tileName("8z").isEmpty());
        reject(first + cut(1,"5s"));
        reject(first + draw(1,"2m"));
        reject(first.replace("5sr", "?"));
        reject(game.replace("'target':1", "'target':2"));
        reject(first.replace("'1m','9m','1p'", "'E','E','E'"));
        reject(sanma.replace("'9s'", "'3m'"));
        System.out.println("ReplayTest OK");
    }
}

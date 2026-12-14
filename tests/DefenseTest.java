package dev.riichistyle.manager;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Run with Hand, Replay, Defense and libs/android-json-test.jar on the classpath. */
public final class DefenseTest {
    private static final String UNKNOWN = "['?','?','?','?','?','?','?','?','?','?','?','?','?']";
    private static final String OWN = "['1m','9m','1p','2p','3p','4p','5pr','7p','8p','2s','3s','E','E']";

    private static String start(boolean three) {
        return "{'type':'start_kyoku','bakaze':'E','kyoku':1,'honba':0,'kyotaku':0,'oya':0,"
                + "'dora_marker':'C','scores':" + (three ? "[35000,35000,35000]" : "[25000,25000,25000,25000]")
                + ",'tehais':[" + UNKNOWN + "," + OWN + "," + UNKNOWN + (three ? "" : "," + UNKNOWN) + "]}\n";
    }

    private static String draw(int a, String t) {
        return "{'type':'tsumo','actor':" + a + ",'pai':'" + t + "'}\n";
    }

    private static String cut(int a, String t) {
        return "{'type':'dahai','actor':" + a + ",'pai':'" + t + "','tsumogiri':true}\n";
    }

    private static String declare(int a, String t) {
        return "{'type':'reach','actor':" + a + "}\n" + cut(a, t) + "{'type':'reach_accepted','actor':" + a + "}\n";
    }

    private static Replay load(String events) throws Exception {
        List<Replay> snapshots = Replay.read(new ByteArrayInputStream(events.replace('\'', '"')
                .getBytes(StandardCharsets.UTF_8)), 1);
        return snapshots.get(snapshots.size() - 1);
    }

    private static Hand hand(Replay r) { return new Hand(r.players, r.hand, r.seen, r.dora); }
    private static String summary(Replay r) { return Defense.summary(hand(r), r); }
    private static void check(boolean ok, String context) { if (!ok) throw new AssertionError(context); }

    private static String row(String summary, String tile) {
        for (String line : summary.split("\n")) if (line.startsWith("切 " + tile + " · ")) return line;
        throw new AssertionError(tile + " missing from " + summary);
    }

    private static int score(String summary, String tile) {
        return Integer.parseInt(row(summary, tile).split(" · ")[1]);
    }

    public static void main(String[] args) throws Exception {
        String first = start(false) + draw(0, "?");
        String draw = draw(1, "9s");
        Replay r = load(first + declare(0, "4p") + draw);
        Hand h = hand(r);
        check(Defense.summary(h, null).isEmpty(), "manual input");
        check(Defense.summary(new Hand(4, "123m456p789s1112z", "", ""), r).isEmpty(), "waiting for draw");
        check(Defense.summary(new Hand(4, "123m456p789s11122z", "", ""), r).isEmpty(), "complete hand");
        Hand.Choice best = h.choices.get(0);
        String s = Defense.summary(h, r);
        check(s.contains("非概率") && !s.contains("%") && s.contains("上家立直"), s);
        check(row(s, "4p").endsWith("现物") && score(s, "4p") > 0, "only safe against one seat: " + s);
        check(row(s, "1p").endsWith("筋") && score(s, "1p") < score(s, "0p"), s);
        check(h.choices.get(0) == best && s.equals(Defense.summary(h, r)), "mutated inputs");
        String[] lines = s.split("\n");
        check(lines.length == h.choices.size() + 2, s);
        for (int i = 3; i < lines.length; i++) {
            check(Integer.parseInt(lines[i - 1].split(" · ")[1]) <= Integer.parseInt(lines[i].split(" · ")[1]), s);
        }

        String calm = summary(load(first + cut(0, "4p") + draw));
        check(score(calm, "0p") < score(s, "0p"), "riichi pressure");
        check(calm.equals(summary(load(first.replace(UNKNOWN, UNKNOWN.replaceFirst("[?]", "6p"))
                + cut(0, "4p") + draw))), "hidden opponent tiles affected risk");
        String half = first + cut(0, "1p") + draw;
        String both = half + cut(1, "9s") + draw(2, "?") + cut(2, "F")
                + draw(3, "?") + cut(3, "S") + draw(0, "?") + cut(0, "7p") + draw;
        check(row(summary(load(half)), "4p").endsWith("半筋"), "single suji");
        check(row(summary(load(both)), "4p").endsWith("双筋"), "double suji");
        String startTurn = start(false) + draw(0, "?") + cut(0, "2p") + draw;
        String pon = "{'type':'pon','actor':3,'target':1,'pai':'2p','consumed':['2p','2p']}\n"
                + "{'type':'dahai','actor':3,'pai':'S','tsumogiri':false}\n";
        String table = start(false) + draw(0, "?") + cut(0, "W") + draw(1, "2p") + cut(1, "2p");
        String next = draw(0, "?") + cut(0, "N") + draw;
        String called = summary(load(table + pon + next));
        String quiet = summary(load(table + draw(2, "?") + cut(2, "F") + draw(3, "?") + cut(3, "S") + next));
        check(called.contains("对家副露") && score(called, "0p") > score(quiet, "0p"), called);
        check(row(called, "1p").contains("壁") && !row(quiet, "1p").contains("壁"), called);
        check(score(called, "1p") < score(quiet, "1p"), called);

        String sanma = summary(load(start(true) + draw(0, "?") + cut(0, "1m") + draw));
        check(!sanma.contains("对家") && row(sanma, "9m").contains("幺九") && !row(sanma, "9m").contains("筋"), sanma);
        String all = summary(load(startTurn + cut(1, "9s") + draw(2, "?") + cut(2, "2p")
                + draw(3, "?") + cut(3, "2p") + next));
        check(score(all, "2p") == 0 && row(all, "2p").endsWith("现物 / 现物 / 现物"), all);
        String locked = summary(load(first + cut(0, "4p") + draw + declare(1, "9s")
                + draw(2, "?") + cut(2, "9p") + draw(3, "?") + cut(3, "F")
                + draw(0, "?") + cut(0, "N") + draw(1, "5sr")));
        check(locked.contains("摸切 0s") && locked.split("\n").length == 3, locked);
        System.out.println("DefenseTest OK");
    }
}

package dev.riichistyle.inject;

import org.json.JSONObject;

import dev.riichistyle.inject.LiveTable.Snapshot;
import dev.riichistyle.inject.LiveTable.Tip;
import dev.riichistyle.manager.TablePolicy;

public final class UnattendedTest {
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
    private static Snapshot snap(Tip tip, String hand, int players) {
        return new Snapshot(1, 1, true, true, true, players, 0, 0, false, false,
                "status", "", "", hand, "", null, tip);
    }
    public static void main(String[] args) throws Exception {
        check(Unattended.rawFlag("1m") == 0x21, "1m");
        check(Unattended.rawFlag("9p") == 0x09, "9p");
        check(Unattended.rawFlag("0p") == 0x105, "red 5p");
        check(Unattended.rawFlag("1z") == 0x31, "east");
        check(Unattended.rawFlag("7z") == 0x91, "red dragon");
        check(Unattended.rawFlag("0s") == 0x115, "red 5s");
        check(Unattended.rawFlag("5m") == 0x25, "5m");

        Unattended auto = new Unattended(new java.io.File(System.getProperty("java.io.tmpdir")));
        TablePolicy policy = new TablePolicy("unused");
        Snapshot ron = snap(new Tip("other", 1, 0, 0x04, false, false, false, false, true,
                new int[0], new int[0], new int[0], new int[]{2, 5, 7}), "1m2m3m4p5p6p7s8s9s1z2z3z4z", 4);
        Unattended.Decision d = auto.decide(ron, policy);
        check(d != null && "choose".equals(d.command.getString("action"))
                && d.command.getInt("code") == 7, "ron first");
        Snapshot noCall = snap(new Tip("other", 2, 0, 0x04, false, false, false, false, true,
                new int[0], new int[0], new int[0], new int[]{5}), "1m2m3m4p6p6p7s8s9s1z2z3z4z", 4);
        d = auto.decide(noCall, policy);
        check(d != null && "pass".equals(d.command.getString("action")), "pass with no pair");

        // Action-button hint mapping keeps 自摸/和/吃碰杠/立直/跳过 on game slots.
        d = new Unattended.Decision(new JSONObject().put("action", "choose").put("code", 10), "自摸");
        java.util.List<TablePolicy.ActionHint> h = Unattended.actionHints(d);
        check(h.size() == 1 && h.get(0).idx == 2 && "自摸".equals(h.get(0).label), "tsumo hint");
        d = new Unattended.Decision(new JSONObject().put("action", "choose").put("code", 5), "碰");
        check(Unattended.actionHints(d).get(0).idx == 8, "pon hint");
        d = new Unattended.Decision(new JSONObject().put("action", "choose").put("code", 8), "暗杠");
        check(Unattended.actionHints(d).get(0).idx == 7, "kan hint");
        d = new Unattended.Decision(new JSONObject().put("action", "choose").put("code", 3), "吃");
        check(Unattended.actionHints(d).get(0).idx == 9, "chi hint");
        d = new Unattended.Decision(new JSONObject().put("action", "discard").put("riichi", true), "切");
        h = Unattended.actionHints(d);
        check(h.size() == 1 && h.get(0).idx == 4 && "立直".equals(h.get(0).label), "riichi hint");
        d = new Unattended.Decision(new JSONObject().put("action", "pass"), "跳过");
        h = Unattended.actionHints(d);
        check(h.size() == 1 && h.get(0).idx == 14 && h.get(0).alt == 1
                && "跳过".equals(h.get(0).label), "pass hint");
        h = Unattended.actionHints(auto.hintDecision(noCall, policy));
        check(h.size() == 1 && "跳过".equals(h.get(0).label), "advisory pass hint");

        // Mortal mjai tile names and ranked candidates map onto parser faces/hints.
        check("1m".equals(Unattended.faceFromMjai("1m")), "mortal 1m");
        check("0p".equals(Unattended.faceFromMjai("5pr")), "mortal red five");
        check("7z".equals(Unattended.faceFromMjai("C")), "mortal red dragon");
        check("5z".equals(Unattended.faceFromMjai("P")), "mortal white dragon");
        java.util.List<TablePolicy.MortalChoice> choices = java.util.Arrays.asList(
                new TablePolicy.MortalChoice("Dahai", "4p", true, 0.7),
                new TablePolicy.MortalChoice("Dahai", "1m", false, 0.3),
                new TablePolicy.MortalChoice("Pon", "5z", false, 0.2));
        java.util.List<TablePolicy.Recommendation> recs =
                Unattended.recommendationsFromMortal(choices, 4);
        check(recs != null && recs.size() == 2 && "4p".equals(recs.get(0).face)
                && Math.abs(recs.get(0).weight - 70.0) < 0.001 && recs.get(0).tsumogiri
                && "1m".equals(recs.get(1).face), "mortal discard hints");
        d = auto.decideWith(noCall, policy, java.util.Collections.singletonList(
                new TablePolicy.MortalChoice("Pon", "5z", false, 0.8)));
        check(d != null && "choose".equals(d.command.getString("action"))
                && d.command.getInt("code") == 5, "mortal pon choice");
        d = auto.decideWith(noCall, policy, java.util.Collections.singletonList(
                new TablePolicy.MortalChoice("Pass", "", false, 0.8)));
        check(d != null && "pass".equals(d.command.getString("action")), "mortal pass");
    }
}

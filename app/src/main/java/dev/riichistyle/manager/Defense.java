package dev.riichistyle.manager;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Offline adaptation of the risk ideas in Akagi v3, src/analysis/risk/{mod,base,wall}.rs
 * https://github.com/shinkuan/Akagi/tree/81f530639cf10740ca1876df827d3c08efbe1175/src/analysis
 * Copyright 2026 Shinkuan, Apache-2.0. Based in part on mahjong-helper,
 * Copyright (c) EndlessCheng, MIT. See assets/akagi/{LICENSE.txt,NOTICE}.
 * This Java version uses local ordinal weights instead of upstream rate and point tables.
 */
final class Defense {
    private Defense() {}

    static String summary(Hand h, Replay r) {
        if (r == null || h == null || h.players != r.players || h.choices.isEmpty()
                || h.choices.get(0).tile < 0) return "";

        int[] pressure = new int[r.players];
        StringBuilder out = new StringBuilder("进攻风险指数 · 仅供本局面比较，越低越稳（非概率）\n");
        for (int i = 1; i < r.players; i++) {
            // Replay merges all melds into tile counts, including concealed kans.
            int count = 0;
            for (int n : r.melds[i]) count += n;
            int groups = Math.min(4, count / 3);
            // Keep a small baseline for silent hands. One extra group adds two
            // pressure steps, five discards add one, and confirmed riichi gets the maximum.
            pressure[i] = r.riichi[i] ? 12 : 1 + Math.min(3, r.discards[i].length / 5) + 2 * groups;
            if (i > 1) out.append(" / ");
            out.append(i == 1 ? "下家" : i == 2 && r.players == 4 ? "对家" : "上家");
            if (r.riichi[i]) out.append("立直");
            else if (groups > 0) out.append("副露或杠约").append(groups).append("组");
        }

        List<Hand.Choice> cuts = new ArrayList<>();
        int[] scores = new int[34];
        String[] reasons = new String[34];
        for (Hand.Choice c : h.choices) {
            int t = c.tile;
            if (r.riichi[0] && t != h.drawn) continue;
            cuts.add(c);
            StringBuilder why = new StringBuilder();
            for (int i = 1; i < r.players; i++) {
                if (i > 1) why.append(" / ");
                scores[t] += pressure[i] * shape(h, r, i, t, why);
            }
            reasons[t] = why.toString();
        }
        // Stable sort preserves the hand's efficiency order on ties.
        cuts.sort(Comparator.comparingInt(c -> scores[c.tile]));
        for (Hand.Choice c : cuts) {
            String label = r.riichi[0] ? "摸切 " + r.hand.substring(r.hand.length() - 2) : c.label();
            out.append('\n').append(label).append(" · ").append(scores[c.tile])
                    .append(" · ").append(reasons[c.tile]);
        }
        return cuts.isEmpty() ? "" : out.toString();
    }

    private static int shape(Hand h, Replay r, int seat, int t, StringBuilder why) {
        // The snapshot has no reliable cross-seat chronology of passes after riichi.
        int[] river = r.rivers[seat];
        if (river[t] > 0) {
            why.append("现物");
            return 0;
        }
        // Hand.visible already includes our hand, indicators and called tiles exactly once.
        int unseen = 4 - h.visible[t];
        int risk = 1 + unseen; // Residual single/pair and special waits, even behind a wall.
        if (t >= 27 || (h.players == 3 && t < 9)) {
            boolean value = t >= 31 || t == 27 + r.roundWind || t == 27 + (r.seatWind + seat) % r.players;
            why.append(value ? "役牌" : t >= 27 ? "字牌" : "幺九").append("见").append(h.visible[t]);
            return risk + (value && unseen >= 2 ? 2 : 0);
        }

        // A two-sided wait uses t+d and t+2d, also winning on t+3d.
        // Each direction contributes once, even if both suji and a wall apply.
        int rank = t % 9, sides = 0, suji = 0, walls = 0, thin = 0;
        for (int d = -1; d <= 1; d += 2) {
            if (rank + 3 * d < 0 || rank + 3 * d > 8) continue;
            sides++;
            int seen = Math.max(h.visible[t + d], h.visible[t + 2 * d]);
            if (river[t + 3 * d] > 0) suji++;
            else if (seen == 4) walls++;
            else if (seen == 3) { thin++; risk += 2; }
            else risk += 4;
        }
        if (suji > 0) why.append(suji == 2 ? "双筋" : sides == 2 ? "半筋" : "筋");
        if (walls > 0) why.append(walls == sides ? "壁" : "单侧壁");
        if (thin > 0) why.append("薄壁");
        if (suji + walls + thin == 0) why.append("无筋");
        // Closed and edge waits survive suji, provided their supports remain unseen.
        if (rank > 0 && rank < 8 && h.visible[t - 1] < 4 && h.visible[t + 1] < 4) risk++;
        if (rank == 2 && h.visible[t - 2] < 4 && h.visible[t - 1] < 4) risk++;
        if (rank == 6 && h.visible[t + 1] < 4 && h.visible[t + 2] < 4) risk++;
        return risk;
    }
}

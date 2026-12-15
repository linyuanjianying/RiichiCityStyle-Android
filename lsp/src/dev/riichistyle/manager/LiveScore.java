package dev.riichistyle.manager;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Tenpai hand value for the live recommendation panel. Mirrors the manager's
 * ScoreCard rules for the current structured frame: winning waits after one
 * discard, ron/tsumo with and without riichi, no honba/deposits/ura/ippatsu.
 */
public final class LiveScore {
    public static final class Result {
        public final int shanten;
        public final List<String> lines;
        Result(int shanten, List<String> lines) {
            this.shanten = shanten;
            this.lines = lines;
        }
    }

    private static int tileId(String face) {
        if (face == null || face.length() != 2) return -1;
        int rank = face.charAt(0) - '0';
        int suit = Hand.SUITS.indexOf(face.charAt(1));
        if (suit < 0 || rank < 0 || rank > 9 || (suit == 3 && (rank == 0 || rank > 7))) return -1;
        return suit * 9 + (rank == 0 ? 4 : rank - 1);
    }

    private static String scoreText(WaitScore.Score s) {
        if (s == null || s.points == 0) return "无役";
        String kind;
        if (s.yakuman > 0) kind = s.yakuman == 1 ? "役满" : s.yakuman + "倍役满";
        else kind = s.han + "番" + s.fu + "符";
        return s.points + "点(" + kind + ")";
    }

    public static Result evaluate(Replay frame, List<TablePolicy.Recommendation> recs) {
        List<String> lines = new ArrayList<String>();
        if (frame == null) return new Result(99, lines);
        try {
            Hand hand = new Hand(frame);
            String topFace = recs != null && !recs.isEmpty() ? recs.get(0).face : null;
            int topTile = tileId(topFace);
            Hand.Choice target = null;
            for (Hand.Choice c : hand.choices) {
                if (c.tile >= 0 && c.tile == topTile) { target = c; break; }
            }
            if (target == null) {
                for (Hand.Choice c : hand.choices) if (c.tile >= 0) { target = c; break; }
            }
            if (target == null) {
                int best = hand.shanten;
                return new Result(best, lines);
            }
            if (target.shanten > 0) {
                lines.add(target.shanten + "向听 · 听牌后显示番点");
                return new Result(target.shanten, lines);
            }
            if (target.shanten < 0) return new Result(0, lines);
            lines.add("和牌番点");
            int[] tiles = hand.tiles.clone();
            int reds = 0;
            for (int r : hand.red) reds += r;
            boolean redDiscard = topFace != null && topFace.length() > 0 && topFace.charAt(0) == '0';
            if (redDiscard && reds > 0) reds--;
            if (tiles[target.tile] > 0) tiles[target.tile]--;
            boolean locked = frame.riichi != null && frame.riichi[0];
            boolean closed = hand.open == 0;
            int seat = frame.seatWind, round = frame.roundWind;
            int kita = frame.kita == null ? 0 : frame.kita[0];
            int count = 0;
            for (int w : target.improves) {
                if (tiles[w] >= 4) continue;
                if (count >= 3) {
                    lines.add("…另有其他听牌");
                    break;
                }
                tiles[w]++;
                try {
                    WaitScore.Score ron = new WaitScore(tiles, frame.ownGroups, w, hand.players,
                            seat, round, kita, reds, hand.dora, false, locked || false).evaluate();
                    WaitScore.Score tsumo = new WaitScore(tiles, frame.ownGroups, w, hand.players,
                            seat, round, kita, reds, hand.dora, true, locked || false).evaluate();
                    String name = TablePolicy.tileName(Hand.name(w));
                    lines.add("和 " + name + "  荣和 " + scoreText(ron) + " / 自摸 " + scoreText(tsumo));
                    if (closed && !locked) {
                        WaitScore.Score riichiRon = new WaitScore(tiles, frame.ownGroups, w, hand.players,
                                seat, round, kita, reds, hand.dora, false, true).evaluate();
                        WaitScore.Score riichiTsumo = new WaitScore(tiles, frame.ownGroups, w, hand.players,
                                seat, round, kita, reds, hand.dora, true, true).evaluate();
                        lines.add("立直 荣和 " + scoreText(riichiRon) + " / 自摸 " + scoreText(riichiTsumo));
                    }
                    count++;
                } finally {
                    tiles[w]--;
                }
            }
            if (count > 0) lines.add("基础估算 · 不含里宝/一发/本场/供托");
            return new Result(0, lines);
        } catch (Exception | LinkageError | OutOfMemoryError failure) {
            lines.clear();
            return new Result(99, lines);
        }
    }
}

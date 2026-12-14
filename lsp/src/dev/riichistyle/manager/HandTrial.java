package dev.riichistyle.manager;

import java.util.Locale;

/** Read-only evaluation for the launcher and the in-game calibration dialog. */
public final class HandTrial {
    private HandTrial() {}

    public static String evaluate(TablePolicy policy, int players, String input) {
        if (players != 3 && players != 4) return "请选择三麻或四麻";
        String text = input == null ? "" : input.trim().toLowerCase(Locale.ROOT);
        String[] hand = text.isEmpty() ? new String[0] : text.split("[\\s，,、　]+");
        if (hand.length != 14) return "已输入 " + hand.length + " 张，需要 14 张，空格分开";
        int previous = -1;
        int[] counts = new int[34];
        boolean[] red = new boolean[3];
        for (int i = 0; i < hand.length; i++) {
            String face = hand[i];
            String slot = "第 " + (i + 1) + " 张";
            if (face.equals("-")) return slot + "未识别，请补录牌面";
            if (TablePolicy.tileName(face).isEmpty()) return slot + "格式有误，请使用 1m、0p、7z 等牌名";
            int suit = "mpsz".indexOf(face.charAt(1));
            int rank = face.charAt(0) - '0';
            if (players == 3 && suit == 0 && rank != 1 && rank != 9) return slot + "不在三麻牌组内";
            if (rank == 0) {
                if (red[suit]) return slot + "与前面的赤五重复";
                red[suit] = true;
                rank = 5;
            }
            int id = suit * 9 + rank - 1;
            if (++counts[id] > 4) return slot + "同种牌超过四张，请核对赤五和普通五";
            if (i < 13 && id < previous) return slot + "顺序有误，前 13 张按万筒索字排序，摸牌放最后";
            previous = id;
        }
        try {
            int at = policy.choose(players, hand);
            if (at < 0 || at >= hand.length) return "没有可推荐的切牌，请核对是否已和牌或牌组不合法";
            return players + " 麻模型建议切" + TablePolicy.tileName(hand[at]) + "（" + hand[at] + "） · 第 "
                    + (at + 1) + " 张" + (at == 13 ? " · 摸牌位" : "") + "\n" + String.join(" ", hand);
        } catch (Exception | LinkageError | OutOfMemoryError failure) {
            return "本次模型试算失败 · " + failure.getClass().getSimpleName();
        }
    }
}

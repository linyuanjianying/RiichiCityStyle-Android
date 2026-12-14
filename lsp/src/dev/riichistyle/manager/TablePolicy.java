package dev.riichistyle.manager;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Bundled Akagi policy for a closed 14-tile hand. No invented river or opponent actions. */
public final class TablePolicy {
    // Same uncompressed assets as the build-time checks in build.sh.
    private static final String SHA3 = "4f858939577d0fadd23ca484224ba77e6e1890c898c7b74b350915924d90a895";
    private static final String SHA4 = "33c20aaba3f349ef689df73b726224804dc4aaff99922093d8f30cc38d709a1d";
    private final String apk;
    private Akagi net;

    public TablePolicy(String apk) { this.apk = apk; }

    private synchronized Akagi model(int players) throws Exception {
        if (net != null && net.players == players) return net;
        net = null;
        Akagi candidate;
        String path = "assets/akagi/akagi" + players + "p.safetensors";
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (ZipFile zip = new ZipFile(apk)) {
            ZipEntry entry = zip.getEntry(path);
            if (entry == null) throw new IOException("模型未打包: " + path);
            // Akagi reads the fixed-size tensors and requires EOF, so hash the same pass.
            try (InputStream in = new DigestInputStream(zip.getInputStream(entry), digest)) {
                candidate = new Akagi(players, in);
            }
        }
        String actual = String.format(Locale.ROOT, "%064x", new BigInteger(1, digest.digest()));
        if (!actual.equals(players == 3 ? SHA3 : SHA4)) throw new IOException("模型校验失败: " + path);
        net = candidate;
        return net;
    }

    private static int tileId(String face) {
        if (face == null || face.length() != 2) return -1;
        int rank = face.charAt(0) - '0';
        int suit = Hand.SUITS.indexOf(face.charAt(1));
        if (suit < 0 || rank < 0 || rank > 9 || (suit == 3 && (rank == 0 || rank > 7))) return -1;
        return suit * 9 + (rank == 0 ? 4 : rank - 1);
    }

    /** Display a single observed face, preserving a red five. Unknown faces have no label. */
    public static String tileName(String face) {
        int tile = tileId(face);
        if (tile < 0) return "";
        if (tile >= 27) return String.valueOf("东南西北白发中".charAt(tile - 27));
        return (face.charAt(0) == '0' ? "赤" : "") + "一二三四五六七八九".charAt(tile % 9)
                + "万筒索".charAt(tile / 9);
    }

    /** Invalid or complete hand: -1. Loading and inference errors propagate; never guess a discard. */
    public int choose(int players, String[] faces) throws Exception {
        if ((players != 3 && players != 4) || faces == null || faces.length != 14) return -1;
        int last = -1;
        for (int i = 0; i < faces.length; i++) {
            int tile = tileId(faces[i]);
            if (tile < 0 || (i < 13 && tile < last)) return -1;
            last = tile;
        }
        Hand hand;
        try {
            // Hand checks the three-player tile set and counts normal/red fives together.
            hand = new Hand(players, String.join("", faces), "", "");
        } catch (IllegalArgumentException invalid) {
            return -1;
        }
        for (int red : hand.red) if (red > 1) return -1;
        if (hand.choices.isEmpty()) return -1;
        Akagi model = model(players);
        float[] logits = model.predict(model.encode(hand, null));
        int best = -1;
        for (Hand.Choice choice : hand.choices) {
            if (best < 0 || logits[model.index(choice.tile)] > logits[model.index(best)]) best = choice.tile;
        }
        return discardIndex(faces, best);
    }

    // The model ranks tile types. Prefer an ordinary five, then the drawn copy of the same face.
    static int discardIndex(String[] faces, int best) {
        int red = -1;
        for (int i = faces.length - 1; i >= 0; i--) {
            if (tileId(faces[i]) != best) continue;
            if (faces[i].charAt(0) != '0') return i;
            red = i;
        }
        return red;
    }
}

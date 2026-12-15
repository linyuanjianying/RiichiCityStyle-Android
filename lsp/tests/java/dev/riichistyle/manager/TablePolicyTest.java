package dev.riichistyle.manager;

import java.io.DataInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** JVM regression suite. Pass the built APK as the only argument, with org.json on the classpath. */
public final class TablePolicyTest {
    private static final String ROOT = "assets/akagi/";
    private static final String THREE = ROOT + "akagi3p.safetensors";
    private static final String FOUR = ROOT + "akagi4p.safetensors";
    private static final String[] SANMA = "1m 9m 1p 2p 3p 0p 5p 6s 7s 8s 1z 2z 3z 0s".split(" ");
    private static final String[] YONMA = "1m 2m 3m 0m 5m 6p 7p 8p 1s 2s 3s 4z 7z 5m".split(" ");

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    private static void invalidHands() throws Exception {
        // Invalid and winning hands must stop before even trying to open the archive.
        TablePolicy policy = new TablePolicy("");
        check(policy.choose(2, SANMA) == -1 && policy.choose(5, SANMA) == -1, "invalid players");
        check(policy.choose(3, null) == -1, "null hand");
        check(policy.choose(4, new String[13]) == -1 && policy.choose(4, new String[15]) == -1, "length");
        check(policy.choose(3, YONMA) == -1, "sanma manzu");
        for (String face : new String[]{null, "", "0z", "8z", "1x", "10s", "1P", "１s", "5p "}) {
            String[] bad = SANMA.clone();
            bad[13] = face;
            check(policy.choose(4, bad) == -1 && TablePolicy.tileName(face).isEmpty(), "face " + face);
        }
        for (String face : new String[]{"2m", "8m", "0m", "0p"}) {
            String[] bad = SANMA.clone();
            bad[13] = face;
            check(policy.choose(3, bad) == -1, "forbidden tile or duplicate red: " + face);
        }
        for (String hand : new String[]{
                "9m 1m 1p 2p 3p 0p 5p 6s 7s 8s 1z 2z 3z 0s",
                "1m 9m 1p 2p 3p 0p 5p 5p 5p 8s 1z 2z 3z 5p",
                "1m 2m 3m 1p 2p 3p 4s 0s 6s 7s 8s 9s 1z 1z"}) {
            check(policy.choose(4, hand.split(" ")) == -1, "unsorted, fifth copy or win: " + hand);
        }
    }

    private static void redFives() {
        check("赤五万".equals(TablePolicy.tileName("0m")), "red man");
        check("赤五筒".equals(TablePolicy.tileName("0p")), "red pin");
        check("赤五条".equals(TablePolicy.tileName("0s")), "red sou");
        check("五筒".equals(TablePolicy.tileName("5p")), "normal five");
        check("东风".equals(TablePolicy.tileName("1z")) && "红中".equals(TablePolicy.tileName("7z")), "honors");
        check(TablePolicy.discardIndex(SANMA, 13) == 6, "keep red when ordinary five available");
        check(TablePolicy.discardIndex(SANMA, 22) == 13, "only red five available");
        check(TablePolicy.discardIndex(YONMA, 4) == 13, "prefer duplicate draw");
        String[] redDraw = YONMA.clone();
        redDraw[3] = "5m";
        redDraw[13] = "0m";
        check(TablePolicy.discardIndex(redDraw, 4) == 4, "keep drawn red five");
    }

    private static byte[] asset(ZipFile zip, String path) throws IOException {
        ZipEntry entry = zip.getEntry(path);
        check(entry != null && entry.getSize() > 0, "missing or empty " + path);
        byte[] bytes = new byte[Math.toIntExact(entry.getSize())];
        try (DataInputStream in = new DataInputStream(zip.getInputStream(entry))) {
            in.readFully(bytes);
        }
        return bytes;
    }

    // Compare against the APK's network directly, independently mapping sanma's missing 2m–8m.
    private static void inference(ZipFile zip, TablePolicy policy, int players, String[] faces) throws Exception {
        Hand hand = new Hand(players, String.join("", faces), "", "");
        Akagi model;
        try (InputStream in = zip.getInputStream(zip.getEntry(players == 3 ? THREE : FOUR))) {
            model = new Akagi(players, in);
        }
        float[] scores = model.predict(model.encode(hand, null));
        float max = Float.NEGATIVE_INFINITY;
        String expected = null;
        for (Hand.Choice choice : hand.choices) {
            int tile = choice.tile;
            float score = scores[players == 3 && tile >= 8 ? tile - 7 : tile];
            if (score <= max) continue;
            max = score;
            expected = Hand.name(tile);
            if (hand.red[tile] == hand.tiles[tile]) expected = "0" + expected.charAt(1);
        }
        int index = policy.choose(players, faces);
        check(index >= 0 && index < 14 && faces[index].equals(expected), players + "p expected " + expected);
        check(!expected.equals(faces[13]) || index == 13, "duplicate draw");
        check(policy.choose(players, faces) == index, "cached inference");
        System.out.println(players + "p: " + index + " " + TablePolicy.tileName(faces[index]));
    }

    private static void expectFailure(TablePolicy policy, int players) throws Exception {
        try {
            int index = policy.choose(players, players == 3 ? SANMA : YONMA);
            throw new AssertionError("expected load failure, got " + index);
        } catch (IOException expected) {
            // No discard or fallback from a failed load.
        }
    }

    private static void put(ZipOutputStream out, String name, byte[] bytes) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(bytes);
        out.closeEntry();
    }

    private static void loadFailures(ZipFile source) throws Exception {
        Path path = Files.createTempFile("table-policy-", ".apk");
        try {
            TablePolicy policy = new TablePolicy(path.toString());
            expectFailure(policy, 3); // Empty archive.
            try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(path))) {
                put(out, THREE, new byte[4]);
            }
            expectFailure(policy, 4); // Missing entry.
            expectFailure(policy, 3); // Truncated weights.
            byte[] changed = asset(source, FOUR);
            changed[changed.length - 4] ^= 1; // Flip a mantissa bit, preserving shape and finite values.
            try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(path))) {
                put(out, THREE, asset(source, THREE));
                put(out, FOUR, changed);
            }
            check(policy.choose(3, SANMA) >= 0, "valid model after failed loads");
            expectFailure(policy, 4); // Do not reuse the previous three-player model.
            expectFailure(policy, 4); // Do not cache a rejected four-player model.
            check(policy.choose(3, SANMA) >= 0, "return to sanma");
        } finally {
            Files.deleteIfExists(path);
        }
    }


    private static void recommendations(TablePolicy policy) throws Exception {
        try (InputStream in = new FileInputStream("examples/riichi-city-sanma.jsonl")) {
            List<Replay> frames = CityRecord.read(in, 0);
            check(!frames.isEmpty(), "example frames");
            Replay frame = frames.get(0);
            List<TablePolicy.Recommendation> recs = policy.liveRecommendations(frame, 4);
            check(!recs.isEmpty() && recs.size() <= 4, "recommendation count");
            int index = policy.liveDiscardIndex(frame);
            String[] faces = RecordView.expand(frame.hand);
            check(index >= 0 && recs.get(0).face.equals(faces[index]), "top recommendation equals advice");
            double sum = 0;
            for (TablePolicy.Recommendation rec : recs) {
                check(rec.weight > 0 && rec.weight <= 100 && !rec.face.isEmpty(), "weight bounds");
                sum += rec.weight;
            }
            check(sum <= 100.01, "softmax sum");
        }
    }
    public static void main(String[] args) throws Exception {
        check(args.length == 1, "usage: TablePolicyTest <apk>");
        invalidHands();
        redFives();
        try (ZipFile zip = new ZipFile(args[0])) {
            asset(zip, ROOT + "LICENSE.txt");
            asset(zip, ROOT + "NOTICE");
            TablePolicy policy = new TablePolicy(args[0]);
            inference(zip, policy, 3, SANMA);
            inference(zip, policy, 4, YONMA);
            inference(zip, policy, 3, SANMA);
            recommendations(policy);
            loadFailures(zip);
        }
        System.out.println("TablePolicyTest PASS");
    }
}

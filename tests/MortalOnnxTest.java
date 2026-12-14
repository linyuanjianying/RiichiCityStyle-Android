package dev.riichistyle.manager;

import java.io.File;
import java.io.IOException;
import java.util.Arrays;

/** Run with hook-probe/src/androidTest/assets/model-fixtures as the sole argument. */
public final class MortalOnnxTest {
    private interface Check { void run() throws Exception; }

    private static void reject(String label, Check check) throws Exception {
        try { check.run(); }
        catch (IOException expected) { return; }
        throw new AssertionError("Accepted " + label);
    }

    private static File fixture(File dir, String name) {
        File file = new File(dir, name + ".onnx");
        if (!file.isFile()) throw new AssertionError("Missing fixture " + file);
        return file;
    }

    private static void wrong(File dir, String name, int players) throws Exception {
        File file = fixture(dir, name);
        reject(name + " for " + players + "p", () -> {
            try (MortalOnnx ignored = new MortalOnnx(file, players)) { }
        });
    }

    private static void valid(File dir, String name, int players, int channels, int actions) throws Exception {
        int n = channels * 34;
        float[] input = new float[n + actions];
        MortalOnnx model = new MortalOnnx(fixture(dir, name), players);
        try (MortalOnnx m = model) {
            if (m.channels != channels || m.actions != actions) throw new AssertionError(name);
            reject("missing mask", () -> m.run(new float[n]));
            reject("extra mask entry", () -> m.run(new float[input.length + 1]));
            reject("empty mask", () -> m.run(input));
            input[n] = 1;
            for (float bad : new float[] {-1, 0.5f, 2, Float.NaN, Float.POSITIVE_INFINITY}) {
                input[n + 1] = bad;
                reject("mask value " + bad, () -> m.run(input));
            }
            input[n + 1] = 0;
            input[n - 1] = Float.NaN;
            reject("non-finite observation", () -> m.run(input));
            // Fixture adds ReduceSum(features) * 0 to each Q. Finite inputs can overflow the sum.
            Arrays.fill(input, 0, n, Float.MAX_VALUE);
            reject("non-finite legal score", () -> m.run(input));
            Arrays.fill(input, 0, n, 0.25f);
            for (int pass = 0; pass < 2; pass++) {
                for (int i = 0; i < actions; i++) input[n + i] = (i % 2 == pass) ? 1 : 0;
                float[] scores = m.run(input);
                if (scores.length != actions) throw new AssertionError(name + " output size");
                for (int i = 0; i < actions; i++) {
                    // The fixtures return the action index, or -infinity when masked by the graph.
                    if (!Float.isFinite(scores[i]) || (i % 2 == pass ? scores[i] != i : scores[i] >= -10000f))
                        throw new AssertionError(name + " action " + i + " got " + scores[i]);
                }
            }
        }
        model.close();
        reject("closed session", () -> model.run(input));
        wrong(dir, name, 7 - players);
    }

    public static void main(String[] args) throws Exception {
        File dir = new File(args[0]);
        for (String type : new String[] {"bool", "float"}) {
            valid(dir, "mortal-v3-" + type, 4, 934, 46);
            valid(dir, "mortal-" + type, 4, 1012, 46);
            valid(dir, "mortal-sanma-" + type, 3, 775, 44);
        }
        valid(dir, "mortal-sanma", 3, 775, 44);
        wrong(dir, "mortal-sanma-wrong-actions", 3);
        wrong(dir, "mortal-v3-wrong-actions", 4);
        wrong(dir, "mortal-four-wrong-actions", 4);
        wrong(dir, "mortal-old", 4);
        wrong(dir, "akagi-renamed", 4);
        wrong(dir, "akagi-no-contract", 4);
        wrong(dir, "mortal-bool", 2);
        System.out.println("MortalOnnxTest OK");
    }
}

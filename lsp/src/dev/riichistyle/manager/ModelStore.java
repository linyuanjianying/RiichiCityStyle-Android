package dev.riichistyle.manager;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Module-side custom policy storage plus game-process client.
 * Import/selection run in the module app; the game process syncs the active
 * model through the module's read-only ContentProvider.
 */
public final class ModelStore {
    private ModelStore() {}
    private static final String AUTHORITY = "dev.riichistyle.inject.modelstore";
    private static final String PREFS = "model_engine_v2";
    private static final String CLIENT_PREFS = "model_client_v1";
    private static final String AKAGI = "akagi";
    private static final String MORTAL = "mortal";
    public static final int MAX_BYTES = 300 * 1024 * 1024;

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
    private static String installedKind(Context c, int players) {
        return prefs(c).getString("kind_" + players, "");
    }
    private static boolean enabled(Context c, int players) {
        return prefs(c).getBoolean("enabled_" + players, false);
    }
    private static void setEnabled(Context c, int players, boolean value) {
        prefs(c).edit().putBoolean("enabled_" + players, value).apply();
    }
    private static File slot(Context c, int players, String kind) {
        return new File(c.getNoBackupFilesDir(), kind + "-" + players + "p.policy");
    }
    private static File customFile(Context c, int players) {
        String kind = installedKind(c, players);
        if (AKAGI.equals(kind) || MORTAL.equals(kind)) return slot(c, players, kind);
        return null;
    }

    /** Active custom engine for the module UI/provider; empty means built-in Akagi. */
    public static String activeEngine(Context c, int players) {
        String kind = installedKind(c, players);
        if (!enabled(c, players) || !(AKAGI.equals(kind) || MORTAL.equals(kind))) return "";
        File file = slot(c, players, kind);
        return file.isFile() ? kind : "";
    }

    public static File activeFile(Context c, int players) {
        if (activeEngine(c, players).isEmpty()) return null;
        File file = customFile(c, players);
        return file != null && file.isFile() ? file : null;
    }

    public static String status(Context c, int players) {
        try {
            String kind = installedKind(c, players);
            File file = customFile(c, players);
            boolean hasFile = file != null && file.isFile();
            String detail;
            if (hasFile) {
                String format;
                if (MORTAL.equals(kind)) format = checkpoint(file) ? "PTH" : "ONNX";
                else format = weights(file) ? "safetensors" : "ONNX";
                detail = (MORTAL.equals(kind) ? "Mortal" : "Akagi") + " · " + format
                        + " · " + ((file.length() + 1023) / 1024) + " KiB";
            } else {
                detail = "内置 Akagi";
            }
            if (!hasFile) return detail;
            return (enabled(c, players) ? "已启用 · " : "未启用 · ") + detail;
        } catch (Exception | LinkageError | OutOfMemoryError failure) {
            return "模型状态不可读";
        }
    }

    private static boolean checkpoint(File file) {
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            return in.readInt() == 0x504b0304;
        } catch (IOException failure) {
            return false;
        }
    }

    private static boolean weights(File file) {
        try (DataInputStream in = new DataInputStream(new FileInputStream(file))) {
            long length = Long.reverseBytes(in.readLong());
            return length > 0 && length <= 8192;
        } catch (IOException failure) {
            return false;
        }
    }

    public static void useBuiltIn(Context c, int players) {
        setEnabled(c, players, false);
    }

    public static void useCustom(Context c, int players) throws IOException {
        File file = customFile(c, players);
        if (file == null || !file.isFile()) throw new IOException("请先导入该人数的自定义模型");
        setEnabled(c, players, true);
    }

    public static void removeCustom(Context c, int players) throws IOException {
        setEnabled(c, players, false);
        String kind = installedKind(c, players);
        if (AKAGI.equals(kind) || MORTAL.equals(kind)) {
            Files.deleteIfExists(slot(c, players, kind).toPath());
        }
        prefs(c).edit().remove("kind_" + players).apply();
    }

    public static String install(Context c, int players, Uri uri) throws Exception {
        if (uri == null || !"content".equals(uri.getScheme())) {
            throw new IOException("请通过文件选择器选择模型");
        }
        File dir = c.getNoBackupFilesDir();
        ImportTrace.Sink sink = (code, error) -> android.util.Log.println(
                error ? android.util.Log.ERROR : android.util.Log.INFO, "RiichiInject", code);
        final String[] result = new String[1];
        ImportTrace.track(ImportTrace.Engine.AKAGI, players, sink, trace -> {
            File staged = ImportTrace.stage(c.getContentResolver().openInputStream(uri), dir,
                    MAX_BYTES, trace);
            try {
                boolean zip = false;
                try (DataInputStream in = new DataInputStream(new FileInputStream(staged))) {
                    int magic = in.readInt();
                    zip = magic == 0x504b0304 || magic == 0x504b0506;
                }
                boolean mortal = zip;
                if (!zip) {
                    try (MortalOnnx probe = new MortalOnnx(staged, players)) {
                        mortal = true;
                    } catch (Exception | LinkageError | OutOfMemoryError notMortal) {
                        mortal = false;
                    }
                }
                String kind;
                if (mortal) {
                    Replay sample = sample(players);
                    try (InputStream in = new FileInputStream(staged)) {
                        MortalReview.install(dir, in, sample, trace);
                    }
                    kind = MORTAL;
                    PolicyStore.select(c, players, false, false);
                } else {
                    File target = PolicyStore.slot(c, players);
                    try (InputStream in = new FileInputStream(staged)) {
                        PolicyStore.replace(target, players, in, trace);
                    }
                    // Old Mortal file no longer active; keep slot cleanup simple.
                    Files.deleteIfExists(slot(c, players, MORTAL).toPath());
                    kind = AKAGI;
                    PolicyStore.select(c, players, false, false);
                }
                String old = installedKind(c, players);
                if (!kind.equals(old)) {
                    File oldFile = slot(c, players, old);
                    if (oldFile.exists()) Files.deleteIfExists(oldFile.toPath());
                }
                prefs(c).edit().putString("kind_" + players, kind)
                        .putBoolean("enabled_" + players, true).apply();
                result[0] = status(c, players);
            } finally {
                try { Files.deleteIfExists(staged.toPath()); } catch (IOException ignored) { }
            }
        });
        return result[0] == null ? status(c, players) : result[0];
    }

    /** Small built-in mjai replay used to forward-validate Mortal checkpoints in the module UI. */
    private static Replay sample(int players) throws Exception {
        JSONArray scores = new JSONArray(), hands = new JSONArray();
        String[] own = "1m 9m 1p 2p 3p 5pr 6p 7p 1s 2s 3s E E".split(" ");
        for (int i = 0; i < players; i++) {
            scores.put(players == 3 ? 35000 : 25000);
            JSONArray tiles = new JSONArray();
            for (String tile : own) tiles.put(i == 0 ? tile : "?");
            hands.put(tiles);
        }
        JSONObject start = new JSONObject().put("type", "start_kyoku").put("bakaze", "E")
                .put("kyoku", 1).put("oya", 0).put("honba", 0).put("kyotaku", 0)
                .put("num_players", players).put("dora_marker", "C")
                .put("scores", scores).put("tehais", hands);
        String lines = start + "\n{\"type\":\"tsumo\",\"actor\":0,\"pai\":\"5sr\"}\n";
        return Replay.read(new ByteArrayInputStream(lines.getBytes(StandardCharsets.UTF_8)), 0).get(0);
    }

    /** Game process: copy the currently selected model through the module provider. */
    private static File syncActive(Context c, int players, String wantedKind) {
        try {
            Uri authority = Uri.parse("content://" + AUTHORITY);
            Bundle active = c.getContentResolver().call(authority, "active", String.valueOf(players), null);
            String engine = active == null ? "" : active.getString("engine", "");
            long size = active == null ? 0 : active.getLong("size", 0);
            long mtime = active == null ? 0 : active.getLong("mtime", 0);
            if (!wantedKind.equals(engine) || size <= 0 || size > MAX_BYTES) return null;
            String token = size + ":" + mtime;
            SharedPreferences prefs = c.getSharedPreferences(CLIENT_PREFS, Context.MODE_PRIVATE);
            File dir = new File(c.getNoBackupFilesDir(), "model-client");
            File target = new File(dir, "model-" + players + ".policy");
            if (token.equals(prefs.getString("token_" + players, ""))
                    && wantedKind.equals(prefs.getString("kind_" + players, ""))
                    && target.isFile() && target.length() == size) return target;
            if (!dir.isDirectory() && !dir.mkdirs()) return null;
            File temp = new File(dir, "model-" + players + ".tmp");
            Uri model = Uri.parse("content://" + AUTHORITY + "/model/" + players);
            long total = 0;
            try (InputStream in = c.getContentResolver().openInputStream(model);
                 OutputStream out = new FileOutputStream(temp)) {
                if (in == null) throw new IOException("无法读取模型");
                byte[] buffer = new byte[1024 * 1024];
                int count;
                while ((count = in.read(buffer)) > 0) {
                    total += count;
                    if (total > size || total > MAX_BYTES) throw new IOException("模型大小异常");
                    out.write(buffer, 0, count);
                }
            }
            if (total != size) throw new IOException("模型传输不完整");
            if (target.exists() && !target.delete()) throw new IOException("无法替换旧模型");
            if (!temp.renameTo(target)) {
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            prefs.edit().putString("token_" + players, token)
                    .putString("kind_" + players, wantedKind).apply();
            return target;
        } catch (Exception | LinkageError | OutOfMemoryError failure) {
            return null;
        }
    }

    /** Returns null when built-in Akagi should be used. */
    public static float[] inferSelected(Context c, int players, float[] input) throws Exception {
        File file = syncActive(c, players, AKAGI);
        if (file == null) return null;
        int expected = (players == 3 ? 37 : 39) * (players == 3 ? 27 : 34);
        if (input == null || input.length != expected) {
            throw new IllegalArgumentException("模型输入尺寸不匹配");
        }
        return PolicyStore.predict(file, players, input);
    }

    /** Full Mortal candidate list for one live frame, or null when Mortal is not active. */
    public static List<TablePolicy.MortalChoice> mortalChoices(Context c, int framePlayers, Replay frame)
            throws Exception {
        if (frame == null) return null;
        File file = syncActive(c, framePlayers, MORTAL);
        if (file == null) return null;
        JSONArray rows = MortalReview.predict(file, frame);
        List<TablePolicy.MortalChoice> out = new ArrayList<TablePolicy.MortalChoice>();
        for (int i = 0; i < rows.length(); i++) {
            JSONArray row = rows.optJSONArray(i);
            if (row == null || row.length() == 0) continue;
            JSONObject action = row.optJSONObject(0);
            if (action == null) continue;
            String type = action.optString("type", "");
            String pai = action.optString("pai", "");
            boolean tsumogiri = action.optBoolean("tsumogiri", false);
            double probability = row.length() > 1 ? row.optDouble(1, 0.0) : 0.0;
            out.add(new TablePolicy.MortalChoice(type, pai, tsumogiri, probability));
        }
        return out;
    }
}

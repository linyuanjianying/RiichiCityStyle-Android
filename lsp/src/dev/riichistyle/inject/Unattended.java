package dev.riichistyle.inject;


import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import org.json.JSONObject;

import dev.riichistyle.inject.LiveTable.Snapshot;
import dev.riichistyle.inject.LiveTable.Tip;
import dev.riichistyle.manager.RecordView;
import dev.riichistyle.manager.Replay;
import dev.riichistyle.manager.TablePolicy;

/**
 * One live unattended decision per action window. The Java side owns model
 * policy and timing; the Lua adapter inside the game only validates and invokes
 * the game's own normal operation methods from the command file.
 */
final class Unattended {
    static final class Decision {
        final JSONObject command;
        final String label;
        Decision(JSONObject command, String label) {
            this.command = command;
            this.label = label;
        }
    }

    private static final int PASS = 1, PON = 5, MINGGANG = 6, CHIHU = 7, ANGANG = 8,
            BUGANG = 9, ZIMO = 10, ENDGAME = 12, PULLNORTH = 13, QIANGHUA = 15;

    private final File cmdFile, ackFile, tmpFile;
    private boolean enabled;
    private String status = "无人值守已关闭";
    private String note = "";
    private Decision pending;
    private long pendingRevision = -1, dueAt;
    private long sentRevision = -1, sentAt;
    private String sentId;
    private String sentLabel = "";
    private String waitReason = "";
    private boolean sentAcked;
    private long serial;
    int delayMin = 20, delayMax = 50, randomLevel = 0;
    final java.util.Random random = new java.util.Random();

    Unattended(File base) {
        if (base == null) base = new File("/data/local/tmp");
        cmdFile = new File(base, "riichi_auto_cmd.json");
        ackFile = new File(base, "riichi_auto_ack.json");
        tmpFile = new File(base, "riichi_auto_cmd.tmp");
    }

    boolean enabled() { return enabled; }
    String status() { return status; }
    String note() { return note; }
    String waitReason() { return waitReason; }
    void setWaitReason(String value) { waitReason = value == null ? "" : value; }
    boolean hasPending() { return pending != null || sentId != null; }
    long pendingRevision() { return pending == null ? -1 : pendingRevision; }

    void setStatus(String value) { status = value; }

    void start() {
        enabled = true;
        pending = null; sentId = null; sentRevision = -1;
        note = ""; waitReason = "";
        status = "已开启 · 等待实时牌局";
        delete(cmdFile); delete(ackFile); delete(tmpFile);
    }

    void stop(String why) {
        enabled = false;
        pending = null; sentId = null; sentRevision = -1;
        waitReason = "";
        status = why == null ? "无人值守已关闭" : why;
        delete(cmdFile); delete(tmpFile);
    }

    private static void delete(File file) {
        try { if (file != null && file.exists()) file.delete(); } catch (RuntimeException ignored) { }
    }

    /** Same decision with training randomness disabled, for advisory button hints. */
    Decision hintDecision(Snapshot snap, TablePolicy policy) {
        return hintDecision(snap, policy, mortalChoices(snap, policy));
    }
    Decision hintDecision(Snapshot snap, TablePolicy policy, List<TablePolicy.MortalChoice> mortal) {
        int saved = randomLevel;
        randomLevel = 0;
        try { return decideWith(snap, policy, mortal); }
        finally { randomLevel = saved; }
    }
    private static List<TablePolicy.MortalChoice> mortalChoices(Snapshot snap, TablePolicy policy) {
        if (snap == null || snap.frame == null || policy == null) return null;
        try { return policy.mortalChoices(snap.frame); }
        catch (Exception | LinkageError | OutOfMemoryError failure) { return null; }
    }
    /** Convert Mortal's ranked candidates into tile-head hints; null if Mortal is inactive. */
    static List<TablePolicy.Recommendation> recommendationsFromMortal(
            List<TablePolicy.MortalChoice> choices, int limit) {
        if (choices == null) return null;
        List<TablePolicy.Recommendation> out = new ArrayList<TablePolicy.Recommendation>();
        for (TablePolicy.MortalChoice choice : choices) {
            if (choice == null || !("Dahai".equals(choice.type) || "Reach".equals(choice.type))) continue;
            String face = faceFromMjai(choice.pai);
            if (face == null) continue;
            double weight = choice.probability;
            if (!Double.isFinite(weight) || weight <= 0) continue;
            if (weight <= 1.0) weight *= 100.0;
            out.add(new TablePolicy.Recommendation(face, weight, choice.tsumogiri));
            if (out.size() >= limit) break;
        }
        return out;
    }
    static String faceFromMjai(String pai) {
        if (pai == null) return null;
        String s = pai.trim();
        if (s.isEmpty()) return null;
        boolean red = false;
        if (s.length() >= 2 && (s.endsWith("r") || s.endsWith("R"))) {
            red = true;
            s = s.substring(0, s.length() - 1);
        }
        if (s.length() == 1) {
            int index = "ESWNPFC".indexOf(s.charAt(0));
            if (index < 0) return null;
            return (index + 1) + "z";
        }
        if (s.length() != 2) return null;
        char rankChar = s.charAt(0), suit = s.charAt(1);
        if (suit != 'm' && suit != 'p' && suit != 's') return null;
        if (rankChar == '0') return "0" + suit;
        if (rankChar < '1' || rankChar > '9') return null;
        if (red) {
            if (rankChar != '5') return null;
            return "0" + suit;
        }
        return s;
    }

    /** Map a decided action to game button slots (PlayerOperView.operList 1..14). */
    static List<TablePolicy.ActionHint> actionHints(Decision decision) {
        List<TablePolicy.ActionHint> out = new ArrayList<TablePolicy.ActionHint>();
        if (decision == null || decision.command == null) return out;
        String action = decision.command.optString("action", "");
        if ("discard".equals(action)) {
            if (decision.command.optBoolean("riichi", false)) {
                out.add(new TablePolicy.ActionHint(4, -1, "立直", 0));
            }
        } else if ("choose".equals(action)) {
            int code = decision.command.optInt("code", 0);
            if (code == ZIMO) out.add(new TablePolicy.ActionHint(2, -1, "自摸", 0));
            else if (code == CHIHU || code == QIANGHUA) out.add(new TablePolicy.ActionHint(3, -1, "和", 0));
            else if (code == PON) out.add(new TablePolicy.ActionHint(8, -1, "碰", 0));
            else if (code == MINGGANG || code == ANGANG || code == BUGANG) {
                out.add(new TablePolicy.ActionHint(7, -1, "杠", 0));
            } else if (code >= 2 && code <= 4) out.add(new TablePolicy.ActionHint(9, -1, "吃", 0));
            else if (code == ENDGAME) out.add(new TablePolicy.ActionHint(6, -1, "九种", 0));
            else if (code == PULLNORTH) out.add(new TablePolicy.ActionHint(10, -1, "拔北", 0));
        } else if ("pass".equals(action)) {
            // Response skip may be ActionPass (slot 14) or ActionCheck (slot 1).
            out.add(new TablePolicy.ActionHint(14, 1, "跳过", 1));
        }
        return out;
    }

    /** Compute a command for a fresh action window. Runs on the model worker. */
    Decision decide(Snapshot snap, TablePolicy policy) {
        return decideWith(snap, policy, mortalChoices(snap, policy));
    }

    Decision decideWith(Snapshot snap, TablePolicy policy, List<TablePolicy.MortalChoice> mortal) {
        note = "";
        if (snap == null || snap.tip == null) return null;
        Tip tip = snap.tip;
        if (tip.kind.equals("current")) return decideCurrent(snap, tip, policy, mortal);
        if (tip.kind.equals("other")) return decideOther(snap, tip, policy, mortal);
        return null;
    }

    private Decision decideCurrent(Snapshot snap, Tip tip, TablePolicy policy,
                                   List<TablePolicy.MortalChoice> mortal) {
        if (tip.canTsumo) return choose(ZIMO, "自摸和牌");
        if (snap.riichi) { note = "已立直 · 等待游戏自动摸切"; return null; }
        if (tip.gangCards.length > 0) return choose(ANGANG, "暗杠");
        if (tip.buGangCards.length > 0) return choose(BUGANG, "补杠");
        if (tip.pullNorth) return choose(PULLNORTH, "拔北");
        if (tip.nineCards) return choose(ENDGAME, "九种九牌");
        Decision mortalDecision = mortalCurrent(snap, tip, mortal);
        if (mortalDecision != null) return mortalDecision;
        Replay frame = snap.frame;
        if (frame == null) { note = "等待当前完整局面"; return null; }
        String[] faces = RecordView.expand(frame.hand);
        if (faces.length == 0) { note = "当前手牌为空"; return null; }
        int index = policy.liveDiscardIndex(frame, randomLevel, random);
        if (index < 0 || index >= faces.length) {
            note = policy.diagnosis();
            return null;
        }
        String face = faces[index];
        int raw = rawFlag(face);
        int low = raw & 0xFF;
        boolean tsumogiri = !frame.afterCall && index == faces.length - 1;
        boolean riichi = tip.canRiichi && containsLow(tip.riichiDiscards, low)
                && !frame.afterCall;
        try {
            JSONObject command = new JSONObject();
            command.put("action", "discard");
            command.put("flag", raw);
            command.put("low", low);
            command.put("face", face);
            command.put("tsumogiri", tsumogiri);
            command.put("riichi", riichi);
            String label = "切" + TablePolicy.tileName(face)
                    + (riichi ? " · 立直" : "") + (tsumogiri ? " · 摸切" : " · 手切");
            return new Decision(command, label);
        } catch (Exception failure) {
            note = "指令构造失败";
            return null;
        }
    }

    private Decision decideOther(Snapshot snap, Tip tip, TablePolicy policy,
                                 List<TablePolicy.MortalChoice> mortal) {
        if (tip.hasAction(CHIHU)) return choose(CHIHU, "荣和");
        if (tip.hasAction(QIANGHUA)) return choose(QIANGHUA, "抢花胡");
        Decision mortalDecision = mortalOther(tip, mortal);
        if (mortalDecision != null) return mortalDecision;
        int before = policy.shantenOf(snap.players, snap.hand);
        int bestCode = -1, bestAfter = 99;
        // Candidate calls in priority order: kan, pon, then chi variants.
        int[] candidates = {MINGGANG, PON, 2, 3, 4};
        for (int code : candidates) {
            if (!tip.hasAction(code)) continue;
            int after = afterCallShanten(snap, tip.outCard, code, policy);
            if (after < bestAfter) {
                bestAfter = after;
                bestCode = code;
            }
        }
        if (bestCode >= 0 && bestAfter < 99
                && (bestAfter < before || (bestCode == MINGGANG && bestAfter <= before))) {
            String label = bestCode == MINGGANG ? "明杠" : bestCode == PON ? "碰" : "吃";
            return choose(bestCode, label);
        }
        try {
            JSONObject command = new JSONObject();
            command.put("action", "pass");
            return new Decision(command, "跳过");
        } catch (Exception failure) {
            note = "指令构造失败";
            return null;
        }
    }

    private Decision mortalCurrent(Snapshot snap, Tip tip, List<TablePolicy.MortalChoice> mortal) {
        if (mortal == null || snap == null || snap.frame == null) return null;
        for (TablePolicy.MortalChoice choice : mortal) {
            if (choice == null || choice.type == null) continue;
            if ("Dahai".equals(choice.type)) {
                Decision d = discardFromChoice(snap, tip, choice, false);
                if (d != null) return d;
            } else if ("Reach".equals(choice.type)) {
                Decision d = discardFromChoice(snap, tip, choice, true);
                if (d != null) return d;
            } else if ("Hora".equals(choice.type)) {
                return choose(ZIMO, "自摸和牌");
            } else if ("Ankan".equals(choice.type) && tip.gangCards.length > 0) {
                return choose(ANGANG, "暗杠");
            } else if ("Kakan".equals(choice.type) && tip.buGangCards.length > 0) {
                return choose(BUGANG, "补杠");
            } else if ("Daiminkan".equals(choice.type) && tip.gangCards.length > 0) {
                return choose(MINGGANG, "明杠");
            } else if ("Kita".equals(choice.type) && tip.pullNorth) {
                return choose(PULLNORTH, "拔北");
            } else if ("Kyushu".equals(choice.type) && tip.nineCards) {
                return choose(ENDGAME, "九种九牌");
            }
        }
        return null;
    }

    private Decision mortalOther(Tip tip, List<TablePolicy.MortalChoice> mortal) {
        if (mortal == null) return null;
        for (TablePolicy.MortalChoice choice : mortal) {
            if (choice == null || choice.type == null) continue;
            if ("Hora".equals(choice.type)) {
                if (tip.hasAction(CHIHU)) return choose(CHIHU, "荣和");
                if (tip.hasAction(QIANGHUA)) return choose(QIANGHUA, "抢花胡");
            } else if ("Pon".equals(choice.type) && tip.hasAction(PON)) {
                return choose(PON, "碰");
            } else if ("Chi".equals(choice.type)) {
                int code = firstChi(tip);
                if (code >= 0) return choose(code, "吃");
            } else if ("Daiminkan".equals(choice.type) && tip.hasAction(MINGGANG)) {
                return choose(MINGGANG, "明杠");
            } else if ("Kita".equals(choice.type) && tip.hasAction(PULLNORTH)) {
                return choose(PULLNORTH, "拔北");
            } else if ("Kyushu".equals(choice.type) && tip.hasAction(ENDGAME)) {
                return choose(ENDGAME, "九种九牌");
            } else if ("Pass".equals(choice.type)) {
                return passDecision();
            }
        }
        return null;
    }

    private static int firstChi(Tip tip) {
        if (tip.hasAction(2)) return 2;
        if (tip.hasAction(3)) return 3;
        if (tip.hasAction(4)) return 4;
        return -1;
    }

    private Decision discardFromChoice(Snapshot snap, Tip tip, TablePolicy.MortalChoice choice,
                                       boolean riichi) {
        if (choice == null || snap == null || snap.frame == null) return null;
        Replay frame = snap.frame;
        if (frame.riichi[0]) return null;
        String face = faceFromMjai(choice.pai);
        if (face == null) return null;
        String[] faces = RecordView.expand(frame.hand);
        int index = -1;
        for (int i = 0; i < faces.length; i++) {
            if (!faces[i].equals(face)) continue;
            if (choice.tsumogiri && !frame.afterCall && i == faces.length - 1) { index = i; break; }
            if (index < 0) index = i;
        }
        if (index < 0) return null;
        int raw = rawFlag(face);
        if (raw == 0) return null;
        int low = raw & 0xFF;
        boolean tsumogiri = !frame.afterCall && index == faces.length - 1;
        if (riichi) {
            if (!tip.canRiichi || !containsLow(tip.riichiDiscards, low) || frame.afterCall) return null;
        }
        try {
            JSONObject command = new JSONObject();
            command.put("action", "discard");
            command.put("flag", raw);
            command.put("low", low);
            command.put("face", face);
            command.put("tsumogiri", tsumogiri);
            command.put("riichi", riichi);
            String label = "切" + TablePolicy.tileName(face)
                    + (riichi ? " · 立直" : "") + (tsumogiri ? " · 摸切" : " · 手切");
            return new Decision(command, label);
        } catch (Exception failure) {
            return null;
        }
    }

    private static Decision passDecision() {
        try {
            JSONObject command = new JSONObject();
            command.put("action", "pass");
            return new Decision(command, "跳过");
        } catch (Exception failure) {
            return null;
        }
    }

    private static Decision choose(int code, String label) {
        try {
            JSONObject command = new JSONObject();
            command.put("action", "choose");
            command.put("code", code);
            command.put("label", label);
            return new Decision(command, label);
        } catch (Exception failure) {
            return null;
        }
    }

    private static boolean containsLow(int[] list, int low) {
        for (int value : list) if ((value & 0xFF) == low) return true;
        return false;
    }

    /** Convert compact face (mpsz, 0 = red five) to the in-game card flag. */
    static int rawFlag(String face) {
        if (face == null || face.length() != 2) return 0;
        int rank = face.charAt(0) - '0';
        char suit = face.charAt(1);
        if (suit == 'z') {
            if (rank < 1 || rank > 7) return 0;
            return ((rank + 2) << 4) | 1;
        }
        int base = suit == 'p' ? 0x00 : suit == 's' ? 0x10 : suit == 'm' ? 0x20 : -1;
        if (base < 0 || rank > 9) return 0;
        if (rank == 0) return 0x100 | (base | 5);
        if (rank < 1) return 0;
        return base | rank;
    }

    private static String faceOfRaw(int low) {
        low &= 0xFF;
        if (low == 0) return "";
        int suit = low >> 4, rank = low & 15;
        if (suit < 3 && rank >= 1 && rank <= 9) {
            char sc = suit == 0 ? 'p' : suit == 1 ? 's' : 'm';
            return "" + rank + sc;
        }
        if (suit >= 3 && suit <= 9 && rank == 1) return "" + (suit - 2) + "z";
        return "";
    }

    private static int tileIndex(String face) {
        if (face == null || face.length() != 2) return -1;
        int rank = face.charAt(0) - '0';
        if (rank == 0) rank = 5;
        char suit = face.charAt(1);
        int offset;
        if (suit == 'm') offset = 0;
        else if (suit == 'p') offset = 9;
        else if (suit == 's') offset = 18;
        else if (suit == 'z') offset = 27;
        else return -1;
        if (rank < 1 || rank > 9 || (offset == 27 && rank > 7)) return -1;
        return offset + rank - 1;
    }

    private static String compactFromCounts(int[] counts) {
        StringBuilder out = new StringBuilder();
        char[] suits = {'m', 'p', 's', 'z'};
        for (int suit = 0; suit < 4; suit++) {
            int start = suit * 9, end = suit == 3 ? 34 : start + 9;
            boolean any = false;
            for (int t = start; t < end; t++) {
                for (int c = 0; c < counts[t]; c++) {
                    out.append(t % 9 + 1);
                    any = true;
                }
            }
            if (any) out.append(suits[suit]);
        }
        return out.toString();
    }

    /** Shanten after consuming the indicated tiles for this call, or 99 if impossible. */
    private static int afterCallShanten(Snapshot snap, int outCard, int code, TablePolicy policy) {
        int outLow = outCard & 0xFF;
        int[] need;
        if (code == 2) need = new int[]{outLow + 1, outLow + 2};
        else if (code == 3) need = new int[]{outLow - 1, outLow + 1};
        else if (code == 4) need = new int[]{outLow - 2, outLow - 1};
        else if (code == PON) need = new int[]{outLow, outLow};
        else if (code == MINGGANG) need = new int[]{outLow, outLow, outLow};
        else return 99;
        int[] counts = new int[34];
        for (String face : RecordView.expand(snap.hand)) {
            int index = tileIndex(face);
            if (index < 0) return 99;
            counts[index]++;
        }
        for (int raw : need) {
            String face = faceOfRaw(raw);
            int index = tileIndex(face);
            if (index < 0 || counts[index] <= 0) return 99;
            counts[index]--;
        }
        return policy.shantenOf(snap.players, compactFromCounts(counts));
    }

    /** Next unique command id; epoch-based so it never collides across sessions. */
    private long nextId() {
        // Keep ids small enough that Lua 5.1-style number formatting and f32
        // conversions never round-trip them to a different decimal string.
        return ((System.currentTimeMillis() / 1000L) % 10_000_000L) * 1000L
                + (serial++ % 1000L);
    }

    /** Store a decided command to wait for the configured delay. */
    void queue(Decision decision, long revision, long due) {
        pending = decision;
        pendingRevision = revision;
        dueAt = due;
        waitReason = "";
        status = "已排队 · " + decision.label;
    }

    void cancelPending(String why) {
        if (pending != null) {
            pending = null;
            note = why;
        }
    }

    /** Write due command. Returns true when a file was written. */
    boolean flushDue(long now) {
        if (!enabled || pending == null || now < dueAt) return false;
        try {
            long id = nextId();
            JSONObject command = new JSONObject(pending.command.toString());
            command.put("id", id);
            command.put("expire", System.currentTimeMillis() / 1000L + 8);
            byte[] bytes = command.toString().getBytes(StandardCharsets.UTF_8);
            File parent = tmpFile.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            FileOutputStream out = new FileOutputStream(tmpFile);
            try {
                out.write(bytes);
                out.getFD().sync();
            } finally {
                out.close();
            }
            if (cmdFile.exists()) cmdFile.delete();
            if (!tmpFile.renameTo(cmdFile)) {
                // Some external filesystems refuse rename; write directly once.
                FileOutputStream direct = new FileOutputStream(cmdFile);
                try { direct.write(bytes); } finally { direct.close(); }
                delete(tmpFile);
            }
            sentId = Long.toString(id);
            sentRevision = pendingRevision;
            sentAt = now;
            sentLabel = pending.label;
            sentAcked = false;
            waitReason = "";
            status = "已发送 · " + sentLabel + " · 等待游戏确认";
            pending = null;
            return true;
        } catch (Exception failure) {
            status = "指令写入失败 · " + failure.getClass().getSimpleName();
            pending = null;
            return false;
        }
    }

    /** Read a Lua acknowledgement matching the in-flight command, if any. */
    JSONObject readAck() {
        if (sentId == null || !ackFile.isFile() || ackFile.length() <= 0 || ackFile.length() > 4096) return null;
        FileInputStream in = null;
        try {
            in = new FileInputStream(ackFile);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[512];
            int n;
            while ((n = in.read(buffer)) > 0 && out.size() < 4096) out.write(buffer, 0, n);
            JSONObject ack = new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8));
            return sentId.equals(ack.optString("id", "")) ? ack : null;
        } catch (Exception ignored) {
            return null;
        } finally {
            try { if (in != null) in.close(); } catch (Exception ignored) { }
        }
    }

    void markAcked() { sentAcked = true; }
    boolean sentAcked() { return sentAcked; }
    long sentAt() { return sentAt; }
    long sentRevision() { return sentRevision; }
    String sentId() { return sentId; }
    String sentLabel() { return sentLabel; }

    void clearSent(String nextStatus) {
        sentId = null;
        sentRevision = -1;
        sentAcked = false;
        sentLabel = "";
        waitReason = "";
        if (nextStatus != null) status = nextStatus;
    }
}

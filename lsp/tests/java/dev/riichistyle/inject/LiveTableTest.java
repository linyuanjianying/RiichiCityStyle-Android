package dev.riichistyle.inject;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

import org.json.JSONObject;

import dev.riichistyle.inject.LiveTable.Snapshot;

public final class LiveTableTest {
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
    private static byte[] packet(int index, int binaryCmd, String json) {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        int size = 15 + body.length;
        byte[] out = new byte[size];
        out[0] = (byte)(size >>> 24); out[1] = (byte)(size >>> 16);
        out[2] = (byte)(size >>> 8); out[3] = (byte)size;
        out[4] = 0; out[5] = 15; out[6] = 0; out[7] = 1;
        out[8] = (byte)(index >>> 24); out[9] = (byte)(index >>> 16);
        out[10] = (byte)(index >>> 8); out[11] = (byte)index;
        out[12] = (byte)(binaryCmd >>> 8); out[13] = (byte)binaryCmd;
        out[14] = (byte)(body.length == 0 ? 0 : 1);
        System.arraycopy(body, 0, out, 15, body.length);
        return out;
    }
    private static Snapshot waitFor(LiveTable live, long previous, String reason) throws Exception {
        long deadline = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < deadline) {
            Snapshot s = live.snapshot();
            if (s.generation != previous) return s;
            Thread.sleep(10);
        }
        throw new AssertionError("timeout: " + reason);
    }
    private static byte[] concat(byte[] a, byte[] b) {
        byte[] out = new byte[a.length + b.length];
        System.arraycopy(a, 0, out, 0, a.length);
        System.arraycopy(b, 0, out, a.length, b.length);
        return out;
    }
    public static void main(String[] args) throws Exception {
        LiveTable live = new LiveTable();
        live.open();
        try {
            // Ignore a malformed frame and non-matching magic.
            live.onFrame(0, new byte[]{1, 2, 3});
            byte[] badMagic = packet(1, 0, "{\"cmd\":\"cmd_room_end\"}");
            badMagic[5] = 14;
            live.onFrame(0, badMagic);

            // Auth handshake carries our uid (uplink binary cmd 1).
            long g = live.snapshot().generation;
            live.onFrame(1, packet(14, 1, "{\"platform\":\"android\",\"uid\":\"1\"}"));
            Snapshot s = waitFor(live, g, "auth status");
            check(s.status.contains("账号握手"), "auth status: " + s.status);

            // Enter a sanma room; roster order is user ids 1,2,3.
            g = s.generation;
            String room = "{\"cmd\":\"cmd_enter_room\",\"room_id\":\"rooms/42\",\"data\":{\"players\":["
                    + "{\"user\":{\"user_id\":1,\"nickname\":\"A\"}},"
                    + "{\"user\":{\"user_id\":2,\"nickname\":\"B\"}},"
                    + "{\"user\":{\"user_id\":3,\"nickname\":\"C\"}}]}}";
            live.onFrame(0, packet(1, 0, room));
            s = waitFor(live, g, "enter room");
            check(s.status.contains("进入房间"), "enter status: " + s.status);

            // Feed the published sanma example command bodies one packet at a time.
            List<String> lines = Files.readAllLines(Paths.get("examples/riichi-city-sanma.jsonl"),
                    StandardCharsets.UTF_8);
            check(lines.size() >= 9, "example exists");
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i).trim();
                if (line.isEmpty()) continue;
                JSONObject body = new JSONObject(line);
                g = s.generation;
                live.onFrame(0, packet(i + 2, 0, body.toString()));
                long deadline = System.currentTimeMillis() + 3000;
                while (live.snapshot().generation == g && System.currentTimeMillis() < deadline) {
                    Thread.sleep(10);
                }
                s = live.snapshot();
                if (i == 0) {
                    check(s.players == 3 && s.self == 0, "players/self");
                    check(s.rackText.contains("东1局") && s.rackText.contains("自风东"), "winds: " + s.rackText);
                    check(s.rackText.contains("手牌"), "hand text");
                    check(!s.myAction, "start is not my action");
                }
            }
            check(s.hasGame, "has game after example");
            check(s.frame != null, "latest decision frame");
            check(s.rackText.contains("拔北") || s.rackText.contains("宝牌"), "rack context: " + s.rackText);
            check(s.status.contains("本人可操作") && s.myAction, "action prompt state: " + s.status + "/" + s.lastCmd);
            check(s.frame.players == 3 && s.frame.roundWind == 0, "frame winds");
            check(s.frame.rivers != null && s.frame.rivers.length == 3, "rivers present");
            check(s.frame.title.contains("东"), "frame title");

            // Two concatenated WPackets in one WebSocket frame are both decoded.
            g = s.generation;
            byte[] both = concat(packet(50, 0, "{\"cmd\":\"cmd_game_action_brc\",\"data\":{\"action_info\":[{\"action\":11,\"user_id\":1,\"card\":33,\"move_cards_pos\":[14]}]}}"),
                    packet(51, 0, "{\"cmd\":\"cmd_send_current_action\",\"data\":{\"in_card\":0}}"));
            live.onFrame(0, both);
            long target = g + 2;
            long deadline = System.currentTimeMillis() + 3000;
            while (live.snapshot().generation < target
                    && System.currentTimeMillis() < deadline) Thread.sleep(10);
            check(live.snapshot().generation >= target
                    && live.snapshot().lastCmd.equals("cmd_send_current_action"),
                    "concatenated packets: " + live.snapshot().generation + "/" + target
                    + " " + live.snapshot().lastCmd + " " + live.snapshot().status);

            // Current action tip metadata drives riichi and special actions.
            g = live.snapshot().generation;
            String current = "{\"cmd\":\"cmd_send_current_action\",\"data\":{"
                    + "\"in_card\":0,\"is_zi_mo\":false,\"is_can_lizhi\":true,"
                    + "\"in_ting_info\":[{\"discard_card\":33}],"
                    + "\"gang_cards\":[49],\"bu_gang_cards\":[],"
                    + "\"is_pull_north\":false,\"is_nine_cards\":false}}";
            live.onFrame(0, packet(61, 0, current));
            long deadline2 = System.currentTimeMillis() + 3000;
            while (System.currentTimeMillis() < deadline2) {
                s = live.snapshot();
                if (s.generation != g && s.tip != null) break;
                Thread.sleep(10);
            }
            check(s.tip != null && "current".equals(s.tip.kind), "current tip");
            check(s.tip.revision == s.tipRevision,
                    "tip revision must match snapshot: " + s.tip.revision + "/" + s.tipRevision);
            check(s.tip.canRiichi && s.tip.riichiDiscards.length == 1
                    && s.tip.riichiDiscards[0] == 33, "riichi discard list");
            check(s.tip.gangCards.length == 1 && s.tip.gangCards[0] == 49, "gang list");
            check(s.myAction && s.status.contains("本人可操作"), "actionable current");

            // Response window metadata includes the server legal action list.
            g = s.generation;
            String other = "{\"cmd\":\"cmd_send_other_action\",\"data\":{"
                    + "\"out_card\":33,\"action_list\":[2,5,7]}}";
            live.onFrame(0, packet(62, 0, other));
            deadline2 = System.currentTimeMillis() + 3000;
            while (System.currentTimeMillis() < deadline2) {
                s = live.snapshot();
                if (s.generation != g && s.tip != null && "other".equals(s.tip.kind)) break;
                Thread.sleep(10);
            }
            check(s.tip != null && "other".equals(s.tip.kind), "other tip");
            check(s.tip.outCard == 33 && s.tip.hasAction(7) && !s.tip.hasAction(10), "action list");
            check(s.myAction && s.status.contains("等待响应"), "actionable response");

            // Unknown/garbage body does not crash the worker.
            g = live.snapshot().generation;
            live.onFrame(0, packet(60, 0, "{\"cmd\":\"cmd_unknown_ui\",\"data\":{}}"));
            Thread.sleep(60);
            check(live.snapshot().generation == g, "unrelated command ignored");
        } finally {
            live.close();
        }

        // Four-player example: uid 2 is seat 1 relative to the first dealer.
        LiveTable four = new LiveTable();
        four.open();
        try {
            four.onFrame(1, packet(1, 1, "{\"uid\":\"2\"}"));
            String room = "{\"cmd\":\"cmd_enter_room\",\"room_id\":\"rooms/77\",\"data\":{\"players\":["
                    + "{\"user_id\":1},{\"user_id\":2},{\"user_id\":3},{\"user_id\":4}]}}";
            four.onFrame(0, packet(2, 0, room));
            List<String> lines = Files.readAllLines(Paths.get("examples/riichi-city-calls.jsonl"),
                    StandardCharsets.UTF_8);
            long lastGeneration = four.snapshot().generation;
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i).trim();
                if (line.isEmpty()) continue;
                lastGeneration = four.snapshot().generation;
                four.onFrame(0, packet(i + 3, 0, new JSONObject(line).toString()));
                long deadline = System.currentTimeMillis() + 3000;
                while (four.snapshot().generation == lastGeneration
                        && System.currentTimeMillis() < deadline) Thread.sleep(10);
            }
            Snapshot s = four.snapshot();
            check(s.players == 4 && s.self == 1, "four-player seat " + s.players + "/" + s.self);
            check(s.hasGame && s.frame != null && s.frame.players == 4, "four-player frame");
            check(s.frame.rivers != null && s.frame.rivers.length == 4, "four-player rivers");
            check(s.frame.roundWind == 0 && s.frame.seatWind == 1, "four-player winds");
            check(!s.myAction && s.lastCmd.equals("cmd_game_action_brc"),
                    "four-player last action: " + s.lastCmd + " " + s.myAction);
        } finally {
            four.close();
        }
        System.out.println("LiveTableTest PASS");
    }
}

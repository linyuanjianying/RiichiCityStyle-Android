package dev.riichistyle.inject;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ArrayBlockingQueue;

import org.json.JSONArray;
import org.json.JSONObject;

import dev.riichistyle.manager.CityRecord;
import dev.riichistyle.manager.Replay;

/**
 * Decodes 一番街 WPacket WebSocket frames captured by the native observer and
 * keeps the current structured kyoku state. All parse and replay work runs on
 * this object's own background thread so the game thread only copies bytes.
 *
 * WPacket (big-endian): u32 packet_size | u16 header_size=15 | u16 version=1
 * | u32 message_index | u16 binary_cmd | u8 has_body | UTF-8 JSON body.
 * CMDAuth (binary cmd 1, client -> server) carries the player uid used to find
 * our seat in the room roster; gameplay messages carry JSON {"cmd","data"}.
 */
final class LiveTable implements LiveSocket.Sink {
    private static final int DIR_IN = 0, DIR_OUT = 1, DIR_CLOSE = 2;
    private static final int MAX_FRAME = 1024 * 1024;
    private static final Set<String> RELEVANT = new HashSet<String>(Arrays.asList(
            "cmd_game_start", "cmd_game_end", "cmd_room_end", "cmd_game_action_brc",
            "cmd_in_card_brc", "cmd_send_current_action", "cmd_send_other_action",
            "cmd_gang_bao_brc"));
    private static final int[] EMPTY = new int[0];
    private static final class Item {
        final int direction;
        final byte[] data;
        Item(int direction, byte[] data) { this.direction = direction; this.data = data; }
    }
    /** Server action window parsed from cmd_send_current_action or cmd_send_other_action. */
    static final class Tip {
        final String kind;
        final long revision;
        final int inCard, outCard;
        final boolean canTsumo, canRiichi, nineCards, pullNorth, canCheck;
        final int[] gangCards, buGangCards, riichiDiscards, actionList;
        Tip(String kind, long revision, int inCard, int outCard, boolean canTsumo,
            boolean canRiichi, boolean nineCards, boolean pullNorth, boolean canCheck,
            int[] gangCards, int[] buGangCards, int[] riichiDiscards, int[] actionList) {
            this.kind = kind; this.revision = revision; this.inCard = inCard; this.outCard = outCard;
            this.canTsumo = canTsumo; this.canRiichi = canRiichi; this.nineCards = nineCards;
            this.pullNorth = pullNorth; this.canCheck = canCheck;
            this.gangCards = gangCards; this.buGangCards = buGangCards;
            this.riichiDiscards = riichiDiscards; this.actionList = actionList;
        }
        boolean hasAction(int code) {
            for (int value : actionList) if (value == code) return true;
            return false;
        }
    }
    static final class Snapshot {
        final long generation, tipRevision;
        final boolean hasGame, myAction, playing, afterCall, riichi;
        final int players, self, groups;
        final String status, rackText, lastCmd, hand, draw;
        final Replay frame;
        final Tip tip;
        Snapshot(long generation, long tipRevision, boolean hasGame, boolean myAction,
                 boolean playing, int players, int self, int groups, boolean afterCall,
                 boolean riichi, String status, String rackText, String lastCmd,
                 String hand, String draw, Replay frame, Tip tip) {
            this.generation = generation; this.tipRevision = tipRevision;
            this.hasGame = hasGame; this.myAction = myAction; this.playing = playing;
            this.players = players; this.self = self; this.groups = groups;
            this.afterCall = afterCall; this.riichi = riichi;
            this.status = status; this.rackText = rackText; this.lastCmd = lastCmd;
            this.hand = hand; this.draw = draw; this.frame = frame; this.tip = tip;
        }
        static Snapshot idle(String status) {
            return new Snapshot(0, 0, false, false, false, 0, -1, 0, false, false,
                    status, "", "", "", "", null, null);
        }
    }

    private final ArrayBlockingQueue<Item> queue = new ArrayBlockingQueue<Item>(512);
    private volatile Snapshot snapshot = Snapshot.idle("正在连接实时牌局数据");
    private volatile boolean closed;
    private Thread worker;

    private String uid;
    private String roomId;
    private List<String> roomRoster = new ArrayList<String>();
    private final List<JSONObject> buffer = new ArrayList<JSONObject>();
    private CityRecord.Live live;
    private long generation;
    private Tip tip;
    private long tipRevision;

    void open() {
        LiveSocket.setSink(this);
        worker = new Thread(new Runnable() {
            @Override public void run() { loop(); }
        }, "riichi-live-data");
        worker.setDaemon(true);
        worker.start();
    }

    void close() {
        closed = true;
        LiveSocket.clearSink(this);
        if (worker != null) worker.interrupt();
        queue.clear();
    }

    Snapshot snapshot() { return snapshot; }

    private Snapshot idle(String status) {
        return new Snapshot(++generation, tipRevision, false, false, false, 0, -1, 0,
                false, false, status, "", "", "", "", null, null);
    }

    @Override public void onFrame(int direction, byte[] data) {
        if (closed || data == null || data.length == 0) return;
        if (!queue.offer(new Item(direction, data))) {
            queue.poll();
            queue.offer(new Item(direction, data));
        }
    }

    private void loop() {
        while (!closed) {
            final Item item;
            try { item = queue.take(); }
            catch (InterruptedException stop) { break; }
            try { decode(item); }
            catch (Exception | LinkageError | OutOfMemoryError failure) {
                // Keep only the type; never log raw traffic, JSON or account ids.
                resetLive();
                snapshot = idle("实时数据异常 · " + failure.getClass().getSimpleName());
            }
        }
    }

    private void resetLive() {
        live = null;
        buffer.clear();
        roomRoster = new ArrayList<String>();
        roomId = null;
        if (tip != null) { tip = null; tipRevision++; }
    }

    private void decode(Item item) throws Exception {
        if (item.direction == DIR_CLOSE) {
            resetLive();
            snapshot = idle("连接已关闭，等待重新进入牌局");
            return;
        }
        final byte[] b = item.data;
        int off = 0;
        while (off + 15 <= b.length) {
            int size = ((b[off] & 255) << 24) | ((b[off + 1] & 255) << 16)
                    | ((b[off + 2] & 255) << 8) | (b[off + 3] & 255);
            if (size < 15 || size > MAX_FRAME || off + size > b.length) return;
            if (b[off + 4] != 0 || b[off + 5] != 15 || b[off + 6] != 0 || b[off + 7] != 1) return;
            int binaryCmd = ((b[off + 12] & 255) << 8) | (b[off + 13] & 255);
            if (size > 15) {
                String json = new String(b, off + 15, size - 15, StandardCharsets.UTF_8);
                if (json.length() > 0 && json.charAt(0) == '{') {
                    JSONObject packet = new JSONObject(json);
                    packet(item.direction, binaryCmd, packet);
                }
            }
            off += size;
        }
    }

    private static int integer(JSONObject data, String name) {
        Object value = data.opt(name);
        if (value instanceof Number) return ((Number) value).intValue();
        if (value instanceof String) return Integer.parseInt((String) value);
        return 0;
    }

    private static String userIdOf(JSONObject player) {
        JSONObject user = player.optJSONObject("user");
        Object id = user != null ? user.opt("user_id") : player.opt("user_id");
        return id == null || JSONObject.NULL.equals(id) ? null : id.toString();
    }

    private static List<String> roster(JSONObject data) {
        List<String> ids = new ArrayList<String>();
        if (data == null) return ids;
        JSONArray players = data.optJSONArray("players");
        if (players != null) {
            for (int i = 0; i < players.length(); i++) {
                JSONObject p = players.optJSONObject(i);
                if (p == null) continue;
                String id = userIdOf(p);
                if (id != null) ids.add(id);
            }
            return ids;
        }
        JSONArray info = data.optJSONArray("user_info_list");
        if (info != null) {
            for (int i = 0; i < info.length(); i++) {
                JSONObject p = info.optJSONObject(i);
                if (p == null) continue;
                String id = userIdOf(p);
                if (id != null) ids.add(id);
            }
        }
        return ids;
    }

    private void packet(int direction, int binaryCmd, JSONObject obj) throws Exception {
        if (direction == DIR_OUT) {
            if (binaryCmd == 1) {
                Object id = obj.opt("uid");
                if (id != null && !JSONObject.NULL.equals(id)) {
                    uid = id.toString();
                    if (live == null) snapshot = idle("已取得账号握手，等待开局");
                }
            }
            return;
        }
        if (direction != DIR_IN) return;
        String cmd = obj.optString("cmd", "");
        if (cmd.isEmpty()) return;
        if (live == null && "正在连接实时牌局数据".equals(snapshot.status)) {
            // Frames are arriving but no enter-room/game-start event has been seen
            // since the observer attached; surface the command for diagnosis.
            snapshot = idle("已收到牌局数据 · " + cmd + " · 等待开局");
        }
        JSONObject data = obj.optJSONObject("data");
        if (cmd.equals("cmd_enter_room")) {
            String id = obj.isNull("room_id") ? null : obj.opt("room_id").toString();
            if (live != null && id != null && id.equals(roomId)) {
                live.feed(obj);            // duplicate room record: CityRecord dedups
                refresh();
                return;
            }
            resetLive();
            roomId = id;
            roomRoster = roster(data);
            buffer.add(obj);
            snapshot = idle("已进入房间，等待开局");
            return;
        }
        if (live == null) {
            if (cmd.equals("cmd_game_start")) {
                startLive(obj);
                return;
            }
            if (buffer.size() < 64 && !cmd.equals("cmd_room_end")) buffer.add(obj);
            return;
        }
        if (cmd.equals("cmd_room_end")) {
            live.feed(obj);
            resetLive();
            snapshot = idle("牌局结束，等待下一场");
            return;
        }
        if (cmd.equals("cmd_send_current_action")) {
            tip = parseCurrent(data);
            tipRevision++;
        } else if (cmd.equals("cmd_send_other_action")) {
            tip = parseOther(data);
            tipRevision++;
        } else if (cmd.equals("cmd_game_action_brc") || cmd.equals("cmd_in_card_brc")
                || cmd.equals("cmd_game_start") || cmd.equals("cmd_game_end")) {
            if (tip != null) { tip = null; tipRevision++; }
        }
        live.feed(obj);
        if (RELEVANT.contains(cmd)) refresh();
    }

    private void startLive(JSONObject startPacket) throws Exception {
        if (uid == null || uid.isEmpty()) {
            if (buffer.size() < 64) buffer.add(startPacket);
            snapshot = idle("等待账号握手（CMDAuth）");
            return;
        }
        JSONObject data = startPacket.getJSONObject("data");
        List<String> roster = new ArrayList<String>(roomRoster);
        if (roster.isEmpty()) roster = roster(data);
        int n = roster.size();
        if (n != 3 && n != 4) throw new IllegalArgumentException("房间人数无效");
        int index = roster.indexOf(uid);
        if (index < 0) throw new IllegalArgumentException("账号不在房间名单");
        int dealer = integer(data, "dealer_pos");
        if (dealer < 0 || dealer >= n) throw new IllegalArgumentException("庄家位置无效");
        int self = (index - dealer + n) % n;
        CityRecord.Live next = new CityRecord.Live(self);
        for (JSONObject buffered : buffer) next.feed(buffered);
        buffer.clear();
        next.feed(startPacket);
        live = next;
        refresh();
    }

    private void refresh() throws Exception {
        if (live == null) return;
        CityRecord.Live.View view = live.view();
        boolean hasGame = view.latest != null || !view.rackText.isEmpty() || view.playing;
        boolean actionable = tip != null;
        String status;
        if (!hasGame) status = "等待牌局数据";
        else if (view.rackText.startsWith("本局已结束")) status = "本局已结束 · 等待下一局";
        else if (actionable) {
            status = tip.kind.equals("current") ? "本人可操作 · 已进入行动回合"
                    : "等待响应 · 可吃碰杠、和牌或跳过";
        } else status = "等待本人回合";
        int players = view.players;
        if (players != 3 && players != 4) {
            if (view.latest != null) players = view.latest.players;
            else if (roomRoster.size() == 3 || roomRoster.size() == 4) players = roomRoster.size();
        }
        snapshot = new Snapshot(++generation, tipRevision, hasGame, actionable, view.playing,
                players, view.self, view.groups, view.afterCall, view.riichi, status,
                view.rackText == null ? "" : view.rackText,
                view.lastCmd == null ? "" : view.lastCmd,
                view.hand == null ? "" : view.hand,
                view.draw == null ? "" : view.draw,
                view.latest, tip);
    }

    private static boolean trueFlag(JSONObject data, String name) {
        Object value = data.opt(name);
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof Number) return ((Number) value).intValue() != 0;
        if (value instanceof String) return "1".equals(value) || "true".equalsIgnoreCase((String) value);
        return false;
    }

    private static int[] intArray(JSONObject data, String name) {
        JSONArray array = data.optJSONArray(name);
        if (array == null || array.length() == 0) return EMPTY;
        int[] out = new int[array.length()];
        for (int i = 0; i < out.length; i++) {
            Object value = array.opt(i);
            if (value instanceof Number) out[i] = ((Number) value).intValue();
            else if (value instanceof String) {
                try { out[i] = Integer.parseInt((String) value); } catch (NumberFormatException e) { out[i] = 0; }
            }
        }
        return out;
    }

    private Tip parseCurrent(JSONObject data) {
        if (data == null) data = new JSONObject();
        int[] gang = intArray(data, "gang_cards");
        int[] buGang = intArray(data, "bu_gang_cards");
        int[] riichiDiscards = EMPTY;
        JSONArray ting = data.optJSONArray("in_ting_info");
        if (ting != null && ting.length() > 0) {
            List<Integer> list = new ArrayList<Integer>();
            for (int i = 0; i < ting.length(); i++) {
                JSONObject info = ting.optJSONObject(i);
                if (info != null && info.has("discard_card")) {
                    int value = integer(info, "discard_card");
                    if (value != 0) list.add(value);
                }
            }
            riichiDiscards = new int[list.size()];
            for (int i = 0; i < riichiDiscards.length; i++) riichiDiscards[i] = list.get(i);
        }
        // packet() increments tipRevision once after parsing; keep Tip.revision equal
        // to the Snapshot.tipRevision produced by the refresh in the same packet.
        return new Tip("current", tipRevision + 1, integer(data, "in_card"), 0,
                trueFlag(data, "is_zi_mo"),
                trueFlag(data, "is_can_lizhi") && riichiDiscards.length > 0,
                trueFlag(data, "is_nine_cards"), trueFlag(data, "is_pull_north"),
                false, gang, buGang, riichiDiscards, EMPTY);
    }

    private Tip parseOther(JSONObject data) {
        if (data == null) data = new JSONObject();
        return new Tip("other", tipRevision + 1, 0, integer(data, "out_card"),
                false, false, false, false, trueFlag(data, "is_can_check"),
                EMPTY, EMPTY, EMPTY, intArray(data, "action_list"));
    }
}

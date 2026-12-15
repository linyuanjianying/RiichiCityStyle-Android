package dev.riichistyle.manager;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/**
 * Offline, decoded Riichi City command bodies (one JSON object per line).
 * Field and tile mapping based on Akagi's riichi_city bridge (Apache-2.0,
 * 81f530639cf10740ca1876df827d3c08efbe1175). Java adaptation for Replay.
 */
public final class CityRecord {
    private static final int MAX_BYTES = 8 * 1024 * 1024, MAX_LINE = 65536;
    private final ByteArrayOutputStream mjai = new ByteArrayOutputStream();
    private final int self;
    private final List<Long> seats = new ArrayList<>(); // fixed wire order
    private final List<String> nicknames = new ArrayList<>();
    private String room;
    private int shift = -1, drawn, drawnCode, last, reach;
    private boolean playing, combinedOpening;
    private final int[] melds = new int[4];
    private final List<String> markers = new ArrayList<>();

    private CityRecord(int self) { this.self = self; }

    /** self is the zero-based MJAI seat (first dealer = 0), fixed for the match. */
    public static List<Replay> read(InputStream in, int self) throws Exception {
        return read(in, self, false);
    }
    static List<Replay> read(InputStream in, int self, boolean responses) throws Exception {
        return snapshot(in,self,responses).frames;
    }
    static final class Snapshot {
        final List<Replay> frames;
        final int drawPlayers;
        Snapshot(List<Replay> frames,int drawPlayers){
            this.frames=frames;
            this.drawPlayers=drawPlayers;
        }
    }
    private boolean awaitingDraw(){return playing && drawn==self && drawnCode==0;}
    static Snapshot snapshot(InputStream in, int self, boolean responses) throws Exception {
        return snapshot(in,self,responses,null);
    }
    static Snapshot snapshot(InputStream in, int self, boolean responses, Replay.RackState tail) throws Exception {
        check(self >= 0 && self < 4, "座位越界");
        CityRecord city = new CityRecord(self);
        BufferedInputStream input = new BufferedInputStream(in);
        byte[] line = new byte[MAX_LINE];
        int number = 1, used = 0;
        try {
            for (int total = 0; ; total++) {
                int b = input.read();
                if (b != -1) check(total < MAX_BYTES, "文件超过 8 MiB");
                if (b != -1 && b != '\n') {
                    check(used < MAX_LINE, "单行超过 64 KiB");
                    check(b != 0, "包含空字节");
                    line[used++] = (byte)b;
                    continue;
                }
                String s = used == 0 ? "" : StandardCharsets.UTF_8.newDecoder()
                        .decode(ByteBuffer.wrap(line, 0, used)).toString();
                if (number == 1 && s.startsWith("\ufeff")) s = s.substring(1);
                if (!s.trim().isEmpty()) {
                    JSONTokener tok = new JSONTokener(s);
                    JSONObject packet = new JSONObject(tok);
                    check(tok.nextClean() == 0, "行尾有多余数据");
                    if(tail!=null)check(!packet.has("type"),"牌谱格式混用");
                    city.command(packet.has("cmd") ? packet : packet.getJSONObject("body"));
                }
                if (b == -1) break;
                number++;
                used = 0;
            }
        } catch (Exception | StackOverflowError e) {
            String reason = e instanceof IllegalArgumentException ? e.getMessage() : "无法读取 JSON 或字段错误";
            throw new IOException("一番街第 " + number + " 行：" + reason, e);
        }
        check(city.mjai.size() > 0, "没有一番街开局记录");
        boolean waiting=city.awaitingDraw();
        if(tail!=null)tail.combined=city.combinedOpening && city.drawn==self;
        List<Replay> frames=Replay.read(new ByteArrayInputStream(city.mjai.toByteArray()), self, responses, waiting,tail);
        return new Snapshot(frames,waiting ? city.seats.size() : 0);
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalArgumentException(message);
    }

    // IDs and integer fields can be decimal strings. Avoid org.json's lossy double coercion.
    private static long number(Object value) {
        check(value instanceof Number || value instanceof String, "需要整数");
        try { return Long.parseLong(value.toString()); }
        catch (NumberFormatException e) { throw new IllegalArgumentException("整数格式错误或越界"); }
    }

    private static int integer(Object value) {
        long v = number(value);
        check((int)v == v, "整数越界");
        return (int)v;
    }

    private static int field(JSONObject data, String name) throws JSONException {
        return data.has(name) ? integer(data.get(name)) : 0;
    }

    private static String tile(int code) {
        if (code == 0) return "?";
        int suit = (code & 255) >> 4, rank = code & 15;
        if (suit < 3 && rank >= 1 && rank <= 9 && (code >>> 8 == 0 || code >>> 8 == 1 && rank == 5))
            return "" + rank + "psm".charAt(suit) + (code > 255 ? "r" : "");
        if (code >= 49 && code <= 145 && rank == 1) return "ESWNPFC".substring(suit - 3, suit - 2);
        throw new IllegalArgumentException("未知牌码 " + code);
    }

    private static JSONArray tiles(JSONArray cards, int count) throws JSONException {
        check(cards.length() >= count, "牌数不足");
        JSONArray result = new JSONArray();
        for (int i = 0; i < count; i++) result.put(tile(integer(cards.get(i))));
        return result;
    }

    private void emit(String type, Object... fields) throws Exception {
        JSONObject e = new JSONObject().put("type", type);
        for (int i = 0; i < fields.length; i += 2) e.put((String)fields[i], fields[i + 1]);
        byte[] bytes = e.toString().getBytes(StandardCharsets.UTF_8);
        check(mjai.size() + bytes.length + 1 <= MAX_BYTES, "转换后牌谱过大");
        mjai.write(bytes);
        mjai.write('\n');
    }

    private void roster(JSONArray players) throws JSONException {
        int n = players.length();
        check((n == 3 || n == 4) && self < n, "座位或人数错误");
        for (int i = 0; i < n; i++) {
            JSONObject p = players.getJSONObject(i);
            if (p.has("user")) p = p.getJSONObject("user");
            long uid = number(p.get("user_id"));
            check(!seats.contains(uid), "座位用户重复");
            seats.add(uid);
            nicknames.add(Replay.displayName(p.opt("nickname")));
        }
    }

    private int actor(JSONObject p) throws JSONException {
        int i = seats.indexOf(number(p.get("user_id")));
        check(i >= 0, "未知用户");
        return (i + seats.size() - shift) % seats.size();
    }

    private void start(JSONObject d) throws Exception {
        check(!playing, "上一局未结束");
        JSONArray info = d.getJSONArray("user_info_list");
        if (seats.isEmpty()) roster(info);
        int n = seats.size(), pos = field(d, "dealer_pos");
        check(pos >= 0 && pos < n && info.length() == n, "庄家或点数人数错误");
        if (shift < 0) {
            shift = pos;
            JSONArray names = new JSONArray();
            for (int seat = 0; seat < n; seat++)
                names.put(seat == self ? "" : nicknames.get((seat + shift) % n));
            emit("start_game", "id", self, "num_players", n, "names", names);
        }
        int dealer = (pos + n - shift) % n;
        Integer[] points = new Integer[n];
        for (int i = 0; i < n; i++) {
            JSONObject p = info.getJSONObject(i);
            int a = actor(p);
            check(points[a] == null, "点数用户重复");
            points[a] = integer(p.get("hand_points"));
            check(Math.abs((long)points[a]) <= 10000000, "点数越界");
        }
        JSONArray cards = d.getJSONArray("hand_cards");
        check(cards.length() == 13 || cards.length() == 14 && dealer == self, "起手牌数与本人座位不符");
        JSONArray hands = new JSONArray(), hidden = new JSONArray(), scores = new JSONArray();
        for (int i = 0; i < 13; i++) hidden.put("?");
        for (int i = 0; i < n; i++) {
            hands.put(i == self ? tiles(cards, 13) : hidden);
            scores.put(points[i]);
        }
        int honba = field(d, "ben_chang_num"), sticks = field(d, "li_zhi_bang_num");
        check(honba >= 0 && honba <= 255 && sticks >= 0 && sticks <= 255, "本场或供托越界");
        emit("start_kyoku", "bakaze", tile(integer(d.get("quan_feng"))), "kyoku", dealer + 1,
                "honba", honba, "kyotaku", sticks, "oya", dealer, "num_players", n,
                "dora_marker", tile(integer(d.get("bao_pai_card"))), "scores", scores, "tehais", hands);
        playing = true;
        drawn = last = reach = -1;
        markers.clear();
        Arrays.fill(melds, 0);
        // A separate current-action message can supply the dealer's 14th tile.
        if (dealer != self || cards.length() == 14)
            draw(dealer, dealer == self ? integer(cards.get(13)) : 0);
        combinedOpening = dealer == self && cards.length() == 14;
    }

    private void draw(int who, int code) throws Exception {
        // A self broadcast and a current-action prompt can describe a single draw.
        // A masked broadcast has no tile to encode yet. Never infer it from a discard.
        if (who == self && drawn == self) {
            if (code == 0 || code == drawnCode) return;
            check(drawnCode == 0, "同一巡本人摸牌的牌值冲突");
        } else {
            check(drawn != self || drawnCode != 0, "本人摸牌缺少牌值");
        }
        combinedOpening = false;
        drawn = who;
        drawnCode = code;
        if (who != self || code != 0) emit("tsumo", "actor", who, "pai", tile(code));
    }

    private void acceptReach() throws Exception {
        if (reach != -1) emit("reach_accepted", "actor", reach);
        reach = -1;
    }

    private void discard(JSONObject action, int a, int code) throws Exception {
        JSONArray pos = action.isNull("move_cards_pos") ? null : action.getJSONArray("move_cards_pos");
        // The draw occupies the last 1-based rack slot. A chi/pon prompt has no draw.
        boolean hasPosition = pos != null && pos.length() > 0;
        int slot = hasPosition ? integer(pos.get(0)) : -1;
        int drawSlot = 14 - 3 * melds[a];
        if (hasPosition) check(slot >= 1 && slot <= drawSlot, "出牌位置越界");
        boolean cut = drawn == a && hasPosition && slot == drawSlot;
        // A dealer's combined rack may be sorted after dealing. Never infer a
        // draw from the next discard. Replay still checks the exact tile in hand.
        boolean unknown = drawn == a && (!hasPosition && (combinedOpening || drawnCode == 0 || drawnCode == code)
                || combinedOpening && cut && drawnCode != code);
        combinedOpening = false;
        Object flag = action.opt("is_li_zhi");
        boolean riichi = flag instanceof Boolean ? (Boolean)flag : field(action, "is_li_zhi") != 0;
        if (riichi) {
            emit("reach", "actor", a);
            reach = a;
        }
        emit("dahai", "actor", a, "pai", tile(code), "tsumogiri", unknown ? JSONObject.NULL : cut);
        drawn = -1;
        last = a;
        for (String marker : markers) emit("dora", "dora_marker", marker);
        markers.clear();
    }

    private void action(JSONObject act) throws Exception {
        int kind = integer(act.get("action"));
        // A pass or win/abort announcement does not change the hand. Settlement follows separately.
        if (kind == 0 || kind == 1 || kind == 7 || kind == 10 || kind == 12) return;
        check(!awaitingDraw(), "本人摸牌缺少牌值");
        check(kind >= 2 && kind <= 13, "不支持的动作 " + kind);
        acceptReach();
        int a = actor(act), code = integer(act.get("card"));
        String pai = tile(code);
        if (kind == 11) {
            discard(act, a, code);
            return;
        }
        drawn = -1;
        if (kind <= 6 || kind == 8) check(++melds[a] <= 4, "副露过多");
        if (kind <= 6) {
            JSONArray group = act.getJSONArray("group_cards");
            int count = kind == 6 ? 3 : 2;
            check(group.length() == count, "鸣牌数量错误");
            emit(kind <= 4 ? "chi" : kind == 5 ? "pon" : "daiminkan", "actor", a,
                    "target", last, "pai", pai, "consumed", tiles(group, count));
        } else if (kind == 13) {
            emit("kita", "actor", a, "pai", pai);
        } else {
            // Standard red-five rules: exactly one red among all four fives.
            String plain = tile(code & 255);
            String red = plain.startsWith("5") ? plain + "r" : plain;
            JSONArray group = new JSONArray().put(kind == 9 && code > 255 ? plain : red).put(plain).put(plain);
            if (kind == 8) emit("ankan", "actor", a, "consumed", group.put(plain));
            else emit("kakan", "actor", a, "pai", pai, "consumed", group);
        }
    }

    private void end(JSONObject data) throws Exception {
        check(!awaitingDraw(), "本人摸牌缺少牌值");
        acceptReach();
        JSONArray wins = data.optJSONArray("win_info");
        boolean won = false;
        if (wins != null) {
            check(wins.length() <= seats.size(), "结算人数错误");
            for (int i = 0; i < wins.length(); i++) {
                JSONObject win = wins.getJSONObject(i);
                if (field(win, "all_point") <= 0) continue; // tenpai on exhaustive draw
                int a = actor(win);
                emit("hora", "actor", a, "target", field(data, "end_type") == 1 || last < 0 ? a : last);
                won = true;
            }
        }
        // Replay only snapshots draws. Next round's points come from user_info_list.
        if (!won) emit("ryukyoku");
        emit("end_kyoku");
        playing = false;
    }

    private void command(JSONObject packet) throws Exception {
        String cmd = packet.getString("cmd");
        JSONObject d = packet.optJSONObject("data");
        switch (cmd) {
            case "cmd_enter_room":
                String id = packet.isNull("room_id") ? null : packet.get("room_id").toString();
                if (id != null && id.equals(room) && !seats.isEmpty()) return;
                check(!playing && d != null, "进房记录错误");
                room = id;
                shift = -1;
                seats.clear();
                nicknames.clear();
                roster(d.getJSONArray("players"));
                JSONObject options = d.optJSONObject("options");
                if (options != null && options.has("player_count"))
                    check(field(options, "player_count") == seats.size(), "进房人数不符");
                return;
            case "cmd_room_end":
                check(!playing, "牌局尚未结束");
                if (shift >= 0) emit("end_game");
                seats.clear();
                nicknames.clear();
                shift = -1;
                room = null;
                return;
            case "cmd_game_start": start(packet.getJSONObject("data")); return;
            case "cmd_game_end":
                check(playing, "缺少开局记录");
                end(d == null ? new JSONObject() : d);
                return;
            case "cmd_in_card_brc": case "cmd_send_current_action":
            case "cmd_game_action_brc": case "cmd_gang_bao_brc": break;
            default: return; // unrelated room/UI commands
        }
        check(playing && d != null, "缺少开局记录或动作数据");
        switch (cmd) {
            case "cmd_in_card_brc":
                acceptReach();
                draw(actor(d), field(d, "card"));
                break;
            case "cmd_send_current_action":
                acceptReach();
                int code = field(d, "in_card");
                if (code != 0) draw(self, code);
                break;
            case "cmd_game_action_brc":
                JSONArray actions = d.getJSONArray("action_info");
                for (int i = 0; i < actions.length(); i++) action(actions.getJSONObject(i));
                break;
            case "cmd_gang_bao_brc":
                JSONArray cards = d.getJSONArray("cards");
                check(cards.length() > 0 && cards.length() <= 5 && markers.size() < 4, "杠宝牌数量错误");
                markers.add(tile(integer(cards.get(cards.length() - 1))));
                break;
        }
    }
    /**
     * Incremental live adapter over the same wire command bodies used by the
     * offline reader.  Feed one decoded {"cmd":...,"data":...} object per packet.
     * Never guesses missing fields: a bad packet fails this call and the caller
     * resets its own session.
     */
    public static final class Live {
        private final CityRecord city;
        private final int self;
        private boolean myAction;
        private String lastCmd = "";
        public Live(int self) {
            check(self >= 0 && self < 4, "座位越界");
            this.self = self;
            city = new CityRecord(self);
        }
        public int self() { return self; }
        public boolean myAction() { return myAction; }
        public String lastCmd() { return lastCmd; }
        public synchronized void feed(JSONObject packet) throws Exception {
            String cmd = packet.optString("cmd", "");
            city.command(packet);
            lastCmd = cmd;
            if (cmd.equals("cmd_send_current_action")) myAction = true;
            else if (cmd.equals("cmd_game_action_brc") || cmd.equals("cmd_in_card_brc")
                    || cmd.equals("cmd_game_start") || cmd.equals("cmd_game_end")
                    || cmd.equals("cmd_room_end")) myAction = false;
        }
        public static final class View {
            public List<Replay> frames;
            public Replay latest;
            public boolean myAction, playing;
            public int self, players;
            public String lastCmd = "", rackText = "";
            public String hand = "", draw = "";
            public boolean afterCall, riichi;
            public int groups;
        }
        public synchronized View view() throws Exception {
            View out = new View();
            out.myAction = myAction;
            out.playing = city.playing;
            out.self = self;
            out.lastCmd = lastCmd;
            if (city.mjai.size() == 0) return out;
            Replay.RackState rack = new Replay.RackState();
            out.frames = Replay.read(new ByteArrayInputStream(city.mjai.toByteArray()),
                    self, false, city.awaitingDraw(), rack);
            out.latest = out.frames.isEmpty() ? null : out.frames.get(out.frames.size() - 1);
            out.players = rack.players;
            out.hand = rack.hand == null ? "" : rack.hand;
            out.draw = rack.draw == null ? "" : rack.draw;
            out.afterCall = rack.afterCall;
            out.riichi = rack.riichi;
            out.groups = rack.groups == null ? 0 : rack.groups.length;
            out.rackText = formatRack(rack);
            return out;
        }
        private static String names(String compact){
            StringBuilder text=new StringBuilder();
            for(String face:RecordView.expand(compact)){
                if(text.length()>0)text.append(' ');
                text.append(TablePolicy.tileName(face));
            }
            return text.toString();
        }
        private static String formatRack(Replay.RackState s){
            if(s.finished)return "本局已结束，等待下一局记录";
            String winds="东南西北";
            StringBuilder text=new StringBuilder().append(s.players).append(" 麻 · ").append(winds.charAt(s.wind))
                .append(s.kyoku).append("局 · ").append(s.honba).append("本场 · 自风").append(winds.charAt(s.seatWind));
            if(s.missingDraw)return text+"\n本人摸牌值尚未写入，等待补全";
            int n=RecordView.expand(s.hand).length+(s.draw.isEmpty()?0:1);
            text.append("\n\n手牌 ").append(n).append(" 张").append(s.riichi?" · 已立直":"").append("\n").append(names(s.hand));
            if(!s.draw.isEmpty())text.append("\n摸牌  ").append(names(s.draw));
            else if(s.combined)text.append("\n庄家起手合发，摸牌位置未知");
            else if(s.afterCall)text.append("\n吃碰后无摸牌");
            text.append("\n\n宝牌指示  ").append(names(s.markers)).append("\n已打出 ").append(s.discards).append(" 张");
            if(s.players==3)text.append(" · 拔北 ").append(s.north);
            for(Replay.Group group:s.groups){
                text.append("\n").append(group.sequence?"吃":group.kan?(group.open?"明杠":"暗杠"):"碰").append("  ");
                int reds=group.reds;
                for(int j=0;j<(group.kan?4:3);j++){
                    int t=group.tile+(group.sequence?j:0),rank=t%9+1;
                    if(rank==5 && t<27 && reds>0){rank=0;reds--;}
                    text.append(TablePolicy.tileName(""+rank+"mpsz".charAt(t/9))).append(' ');
                }
            }
            return text.toString();
        }
    }

}

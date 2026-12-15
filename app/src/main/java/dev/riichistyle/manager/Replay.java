package dev.riichistyle.manager;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.json.*;

/** One offline decision point after a draw, chi or pon by the selected player. */
public final class Replay {
    public final int players, roundWind, seatWind, honba, sticks, turn, kyoku, lastDiscard;
    public final String hand, seen, dora, title;
    public final int[] scores, kita, riichiTile;
    public final boolean[] riichi;
    public final int[][] rivers, melds, discards;
    public final boolean[][] tsumogiri, unknownCut;
    // Filled only after the snapshot was taken. Never used by the feature encoder.
    private String actual = "";
    private int actualTile = -1;
    String actual(){ return actual; }
    int actualTile(){ return actualTile; }

    // Immutable scoring groups are copied at draw time. A later kakan replaces its pon.
    static final class Group {
        final int tile, reds;
        final boolean sequence, kan, open;
        Group(int tile, int reds, boolean sequence, boolean kan, boolean open) {
            this.tile=tile; this.reds=reds; this.sequence=sequence; this.kan=kan; this.open=open;
        }
    }
    final Group[] ownGroups;
    public final boolean afterCall, redDiscard, missedRon;
    final int offeredBy; // relative seat, or -1 for our own turn
    boolean response() { return offeredBy > 0; }
    final int remainingDraws, kans;
    // Standard kuikae: reject the called kind, plus the opposite end of an edge call.
    boolean forbidden(int t) {
        if (!afterCall) return false;
        if (t == lastDiscard) return true;
        Group g = ownGroups[ownGroups.length - 1];
        if (!g.sequence || t/9 != lastDiscard/9) return false;
        return (lastDiscard == g.tile && t == lastDiscard+3)
                || (lastDiscard == g.tile+2 && t == lastDiscard-3);
    }
    // Only the prefix ending with this decision can leave the replay reader.
    private final StringBuilder events;
    private final int boundary;
    final int absoluteSeat;
    private final String[] opponents;
    // UI order runs from the previous seat to the next seat. Never add names to events.
    String[] opponentNames(){return opponents.clone();}
    static String displayName(Object raw){
        if(!(raw instanceof String))return "";
        String value=(String)raw;
        StringBuilder clean=new StringBuilder();
        for(int i=0;i<value.length() && clean.length()<24;){
            int cp=value.codePointAt(i);i+=Character.charCount(cp);
            int kind=Character.getType(cp);
            if(Character.isISOControl(cp)||kind==Character.FORMAT||kind==Character.SURROGATE
                    ||kind==Character.LINE_SEPARATOR||kind==Character.PARAGRAPH_SEPARATOR)continue;
            if(clean.length()+Character.charCount(cp)>24)break;
            clean.appendCodePoint(Character.isSpaceChar(cp)?' ':cp);
        }
        return clean.toString().trim();
    }
    String prefix() { return events.substring(0,boundary); }
    private Replay(Round r) { this(r,-1); }
    private Replay(Round r, int from) {
        absoluteSeat=r.self;
        opponents=r.opponents;
        events=r.events;
        boundary=events.length();
        offeredBy=from;
        redDiscard=from>0 && r.last>=34;
        missedRon=r.missedRon;
        afterCall=from<0 && !r.drawn;
        remainingDraws=(r.n==4?70:55)-r.draws;
        kans=r.kans;
        ownGroups=r.ownGroups.toArray(new Group[0]);
        players = r.n;
        roundWind = r.wind;
        seatWind = (players - r.dealer) % players;
        honba = r.honba;
        sticks = r.sticks;
        kyoku = r.kyoku;
        turn = r.history[0].size() + 1;
        lastDiscard = kind(r.last);
        scores = r.scores.clone();
        kita = r.kita.clone();
        riichiTile = r.declared.clone();
        riichi = r.accepted.clone();
        rivers = new int[players][34];
        melds = new int[players][];
        discards = new int[players][];
        tsumogiri = new boolean[players][];
        unknownCut = new boolean[players][];
        for (int i = 0; i < players; i++) {
            melds[i] = r.melds[i].clone();
            int size = r.history[i].size();
            discards[i] = new int[size];
            tsumogiri[i] = new boolean[size];
            unknownCut[i] = new boolean[size];
            for (int j = 0; j < size; j++) {
                int t = r.history[i].get(j);
                tsumogiri[i][j] = t < 0;
                unknownCut[i][j] = t >= 34;
                discards[i][j] = t < 0 ? ~t : t % 34;
                rivers[i][discards[i][j]]++;
            }
        }
        List<Integer> tiles = new ArrayList<>(r.hands[0]);
        int draw = afterCall || response() ? -1 : tiles.remove(tiles.size() - 1);
        tiles.sort(Comparator.comparingInt(Replay::kind));
        if (draw >= 0) tiles.add(draw);
        hand = compact(tiles);
        seen = compact(r.visible);
        dora = compact(r.markers);
        title = "东南西北".charAt(roundWind) + "" + kyoku + "局 · " + honba + "本场 · 第" + turn
                + "巡 · " + (response() ? (from==1?"下家":from==players-1?"上家":"对家") + "打出" + compact(Collections.singletonList(r.last))
                : afterCall ? (ownGroups[ownGroups.length-1].sequence ? "吃" : "碰")
                + compact(Collections.singletonList(r.last)) + "后" : "摸" + compact(Collections.singletonList(draw)));
    }

    private static void check(boolean ok, String message) {
        if (!ok) throw new IllegalArgumentException(message);
    }

    private static int kind(int t) { return t < 34 ? t : 4 + (t - 34) * 9; }

    private static String compact(List<Integer> tiles) {
        StringBuilder s = new StringBuilder();
        int suit = -1;
        for (int t : tiles) {
            int next = kind(t) / 9;
            if (suit >= 0 && suit != next) s.append("mpsz".charAt(suit));
            suit = next;
            s.append(t >= 34 ? 0 : t % 9 + 1);
        }
        if (suit >= 0) s.append("mpsz".charAt(suit));
        return s.toString();
    }

    private static final class Round {
        final int n, self, wind, dealer, kyoku, honba;
        final int[] scores, kita, declared, counts = new int[34];
        final boolean[] accepted, open;
        final int[][] melds;
        final boolean[][] pon;
        final List<Group> ownGroups = new ArrayList<>();
        final List<Integer>[] hands, history;
        final List<Integer> visible = new ArrayList<>(), markers = new ArrayList<>();
        int sticks, next, active = -1, last = -1, source = -1, pending = -1, draws, kans;
        boolean drawn, ended, missedRon, offeredWin;
        Replay offer, decision;
        final StringBuilder events = new StringBuilder();
        void appendVisible(JSONObject e,String type) throws Exception {
            JSONObject clean=new JSONObject().put("type",type);
            if(type.equals("start_kyoku")){
                for(String key:new String[]{"bakaze","kyoku","honba","kyotaku","oya","dora_marker","scores"})clean.put(key,e.get(key));
                JSONArray hands=new JSONArray();
                for(int i=0;i<n;i++){
                    JSONArray tiles=new JSONArray();
                    for(int j=0;j<13;j++)tiles.put(i==self?e.getJSONArray("tehais").getJSONArray(i).getString(j):"?");
                    hands.put(tiles);
                }
                clean.put("tehais",hands);
            }else{
                for(String key:new String[]{"actor","target","pai","consumed","tsumogiri","dora_marker"})
                    if(e.has(key))clean.put(key,e.get(key));
                if(type.equals("tsumo") && e.getInt("actor")!=self)clean.put("pai","?");
                if(type.equals("dahai") && e.isNull("tsumogiri"))clean.put("tsumogiri",accepted[seat(e.getInt("actor"))]);
            }
            events.append(clean).append('\n');
            check(events.length()<=262144,"单局事件过多");
        }
        private void resolveOffer(String outcome) {
            if (offer == null) return;
            offer.actual = outcome;
            if (offeredWin) missedRon = true;
            offer = null;
            offeredWin = false;
        }
        private void record(String action, int tile) {
            if (decision == null) return;
            decision.actual = action;
            decision.actualTile = tile;
            decision = null;
        }

        final String[] opponents;
        @SuppressWarnings("unchecked")
        Round(JSONObject e, int self, JSONArray names) throws Exception {
            JSONArray start = e.getJSONArray("tehais"), values = e.getJSONArray("scores");
            n = start.length();
            check((n == 3 || n == 4) && self >= 0 && self < n && values.length() == n, "座位或人数错误");
            this.self = self;
            opponents = new String[n-1];
            for (int i=0;i<opponents.length;i++) {
                int seat = (self+n-1-i)%n;
                opponents[i] = names!=null && names.length()==n ? displayName(names.opt(seat)) : "";
            }
            wind = tile(e.getString("bakaze"), false) - 27;
            kyoku = e.getInt("kyoku");
            honba = e.getInt("honba");
            sticks = e.getInt("kyotaku");
            check(wind >= 0 && wind < 4 && kyoku >= 1 && kyoku <= n && honba >= 0 && sticks >= 0, "场次错误");
            next = dealer = seat(e.getInt("oya"));
            scores = new int[n];
            kita = new int[n];
            accepted = new boolean[n];
            open = new boolean[n];
            declared = new int[n];
            Arrays.fill(declared, -1);
            melds = new int[n][34];
            pon = new boolean[n][34];
            hands = new List[n];
            history = new List[n];
            for (int j = 0; j < n; j++) {
                int a = seat(j);
                scores[a] = values.getInt(j);
                hands[a] = new ArrayList<>();
                history[a] = new ArrayList<>();
                JSONArray h = start.getJSONArray(j);
                check(h.length() == 13, "起手牌须为13张");
                for (int k = 0; k < 13; k++) hands[a].add(reveal(tile(h.getString(k), a != 0)));
            }
            marker(e);
        }

        int seat(int i) {
            check(i >= 0 && i < n, "座位越界");
            return (i - self + n) % n;
        }

        int tile(String s, boolean hidden) {
            if (hidden && s.equals("?")) return -1;
            int t = s.length() == 1 ? "ESWNPFC".indexOf(s) : -1;
            if (t >= 0) return 27 + t;
            check(s.length() == 2 || s.length() == 3, "未知牌或本人手牌不可见");
            int suit = "mps".indexOf(s.charAt(1)), digit = s.charAt(0) - '0';
            boolean red = s.length() == 3 || digit == 0;
            check(suit >= 0 && digit >= 0 && digit <= 9 && (s.length() == 2 || digit == 5 && s.endsWith("r")), "牌格式错误");
            check(n == 4 || suit != 0 || digit == 1 || digit == 9, "三麻无二至八万");
            return red ? 34 + suit : 9 * suit + digit - 1;
        }

        // Count a physical tile once, when it first becomes known.
        int reveal(int t) {
            if (t >= 0) check(++counts[kind(t)] <= 4, "同种牌超过四张");
            return t;
        }
        void marker(JSONObject e) throws Exception {
            check(markers.size() <= kans, "多余宝牌指示牌");
            markers.add(reveal(tile(e.getString("dora_marker"), false)));
        }
        void expose(int a, int t) {
            if (!hands[a].remove(Integer.valueOf(t))) {
                check(hands[a].remove(Integer.valueOf(-1)), "手牌缺少打出或鸣出的牌");
                reveal(t);
            }
            visible.add(t);
        }

        boolean canDraw(int actor) {
            return !ended && active < 0 && next == actor && pending < 0 && draws < (n == 4 ? 70 : 55);
        }

        void event(JSONObject e, String type, List<Replay> out, boolean responses) throws Exception {
            if (type.equals("hora") || type.equals("ryukyoku")) {
                if (!ended && active == 0 && drawn && type.equals("hora") && e.has("actor") && e.has("target")
                        && seat(e.getInt("actor")) == 0 && seat(e.getInt("target")) == 0) record("自摸", -1);
                // Keep the offer through consecutive hora records (double/triple ron).
                if (offer != null && type.equals("hora") && e.has("actor") && e.has("target")
                        && seat(e.getInt("target")) == offer.offeredBy) {
                    if (seat(e.getInt("actor")) == 0) offer.actual = "荣和";
                    else if (offer.actual.isEmpty()) offer.actual = "他家荣和，本人选择未知";
                }
                ended = true;
                return;
            }
            check(!ended, "终局后仍有动作");
            appendVisible(e,type);
            if (type.equals("dora")) { marker(e); return; }
            int a = seat(e.getInt("actor"));
            if (type.equals("reach_accepted")) {
                check(pending == a && declared[a] >= 0 && !accepted[a], "立直确认顺序错误");
                accepted[a] = true;
                pending = -1;
                if (e.has("scores")) {
                    JSONArray s = e.getJSONArray("scores");
                    check(s.length() == n, "点数人数错误");
                    for (int i = 0; i < n; i++) scores[seat(i)] = s.getInt(i);
                } else scores[a] -= 1000;
                sticks++;
                return;
            }
            if (type.equals("tsumo")) {
                check(canDraw(a), "摸牌顺序错误");
                draws++;
                resolveOffer("无人响应，牌局继续");
                if (a == 0 && !accepted[0]) missedRon = false;
                active = a;
                drawn = true;
                source = -1;
                hands[a].add(reveal(tile(e.getString("pai"), a != 0)));
                if (a == 0) {
                    check(out.size() < 2048, "牌谱局面过多");
                    decision = new Replay(this);
                    out.add(decision);
                }
                return;
            }
            if (type.equals("reach")) {
                check(active == a && drawn && !open[a] && pending < 0 && !accepted[a], "立直顺序错误");
                pending = a;
                return;
            }
            if (type.equals("dahai")) {
                check(active == a, "弃牌顺序错误");
                int t = tile(e.getString("pai"), false);
                boolean unknown = e.has("tsumogiri") && e.isNull("tsumogiri");
                boolean cut = unknown ? accepted[a] : e.getBoolean("tsumogiri");
                if (cut) {
                    check(drawn, "鸣牌后不能摸切");
                    int from = hands[a].remove(hands[a].size() - 1);
                    if (from == -1) reveal(t);
                    else check(from == t, "摸切牌不符");
                    visible.add(t);
                } else {
                    check(!accepted[a], "立直后手切");
                    // A known hand discard cannot use the just-drawn physical tile.
                    if (a == 0 && drawn && !unknown)
                        check(hands[a].subList(0, hands[a].size() - 1).contains(t), "手切牌不在原手牌中");
                    expose(a, t);
                }
                if (a == 0) {
                    String action = (pending == a ? "立直 · " : "") + (unknown ? "切 " : cut ? "摸切 " : "手切 ");
                    record(action + compact(Collections.singletonList(t)), kind(t));
                }
                if (pending == a) declared[a] = kind(t);
                // Negative for a known draw discard, 34..67 when the slot is missing.
                history[a].add(unknown ? 34 + kind(t) : cut ? ~kind(t) : kind(t));
                source = a;
                last = t;
                next = (a + 1) % n;
                active = -1;
                // A passed win after riichi persists even when response frames are hidden.
                if (a != 0 && (responses || (accepted[0] && !missedRon))) {
                    Replay frame = new Replay(this, a);
                    ResponseOptions options = new ResponseOptions(new Hand(frame), frame);
                    if (options.canRon || (responses && options.relevant())) {
                        offer = frame;
                        offeredWin = options.canRon;
                        if (responses) {
                            check(out.size() < 2048, "牌谱局面过多");
                            out.add(frame);
                        }
                    }
                }
                return;
            }
            if (type.equals("kita") || type.equals("nukidora")) {
                check(n == 3 && active == a && drawn && e.optString("pai", "N").equals("N"), "拔北错误");
                expose(a, 30);
                kita[a]++;
            } else if (type.equals("kakan")) {
                int t = tile(e.getString("pai"), false);
                check(active == a && drawn && pon[a][kind(t)], "加杠缺少碰牌");
                expose(a, t);
                pon[a][kind(t)] = false;
                if (a == 0) {
                    for (int i = 0; i < ownGroups.size(); i++) {
                        Group old = ownGroups.get(i);
                        if (!old.sequence && !old.kan && old.tile == kind(t)) {
                            ownGroups.set(i, new Group(old.tile, old.reds + (t >= 34 ? 1 : 0), false, true, true));
                            break;
                        }
                    }
                }
                melds[a][kind(t)]++;
                kans++;
            } else {
                boolean chi = type.equals("chi"), triplet = type.equals("pon"), concealed = type.equals("ankan");
                check(chi || triplet || concealed || type.equals("daiminkan"), "不支持的事件 " + type);
                JSONArray consumed = e.getJSONArray("consumed");
                int[] group = new int[chi || triplet ? 3 : 4];
                check(consumed.length() == group.length - (concealed ? 0 : 1), "鸣牌数量错误");
                if (concealed) check(active == a && drawn, "暗杠顺序错误");
                else {
                    check(active < 0 && source >= 0 && source != a && source == seat(e.getInt("target"))
                            && last == tile(e.getString("pai"), false) && !accepted[a], "鸣牌目标错误");
                    group[group.length - 1] = kind(last);
                    open[a] = true;
                }
                int reds = !concealed && last >= 34 ? 1 : 0;
                for (int i = 0; i < consumed.length(); i++) {
                    int t = tile(consumed.getString(i), false);
                    if (t >= 34) reds++;
                    expose(a, t);
                    group[i] = kind(t);
                }
                Arrays.sort(group);
                if (chi) check(n == 4 && a == next && group[2] < 27 && group[0]/9 == group[2]/9
                        && group[1] == group[0]+1 && group[2] == group[1]+1, "吃牌错误");
                else check(group[0] == group[group.length - 1], "碰杠牌不一致");
                if (!concealed) {
                    String action = chi ? "吃" : triplet ? "碰" : "明杠";
                    resolveOffer(a == 0 ? action + " " + compact(Collections.singletonList(last))
                            : "他家" + action + "，本人选择未知");
                }
                if (a == 0) ownGroups.add(new Group(group[0], reds, chi, group.length == 4, !concealed));
                for (int t : group) melds[a][t]++;
                if (triplet) pon[a][group[0]] = true;
                if (chi || triplet) {
                    active = a;
                    source = -1;
                    drawn = false;
                    if (a == 0) {
                        check(out.size() < 2048, "牌谱局面过多");
                        decision = new Replay(this);
                        out.add(decision);
                    }
                    return;
                }
                kans++;
            }
            check(kans <= 4, "过多杠牌");
            if (a == 0 && drawn && active == 0) {
                if (type.equals("ankan")) record("暗杠", -1);
                else if (type.equals("kakan")) record("加杠", -1);
                else if (type.equals("kita") || type.equals("nukidora")) record("拔北", -1);
            }
            active = source = -1;
            next = a;
        }
    }

    public static List<Replay> read(InputStream input, int self) throws Exception {
        return read(input, self, false);
    }

    public static List<Replay> read(InputStream input, int self, boolean responses) throws Exception {
        return read(input,self,responses,false);
    }

    // An incomplete City draw may end the input before the first decision.
    // Validate the draw order without fabricating a tile or changing the visible prefix.
    static List<Replay> read(InputStream input, int self, boolean responses, boolean awaitingDraw) throws Exception {
        return read(input,self,responses,awaitingDraw,null);
    }

    // A file can end between decisions. Copy only the selected player's rack, not the last decision.
    static final class RackState {
        int players, wind, kyoku, honba, north, seatWind, discards;
        String hand="", draw="", markers="";
        boolean finished, missingDraw, combined, afterCall, riichi;
        Group[] groups=new Group[0];
        private void capture(Round r,boolean pendingDraw){
            if(r==null || r.ended){finished=true;return;}
            players=r.n; wind=r.wind; kyoku=r.kyoku; honba=r.honba; north=r.kita[0];
            seatWind=(r.n-r.dealer)%r.n; discards=r.history[0].size();
            riichi=r.accepted[0] || r.declared[0]>=0;
            groups=r.ownGroups.toArray(new Group[0]);
            markers=compact(r.markers);
            missingDraw=pendingDraw;
            if(pendingDraw)return;
            List<Integer> tiles=new ArrayList<>(r.hands[0]);
            boolean active=r.active==0;
            check(tiles.size()==(active?14:13)-3*groups.length,"手牌与面子数不符");
            afterCall=active && !r.drawn;
            if(active && r.drawn && !combined)draw=compact(Collections.singletonList(tiles.remove(tiles.size()-1)));
            tiles.sort(Comparator.comparingInt(Replay::kind));
            hand=compact(tiles);
        }
    }
    static List<Replay> read(InputStream input, int self, boolean responses, boolean awaitingDraw, RackState tail) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8.newDecoder()));
        List<Replay> result = new ArrayList<>();
        Round round = null;
        JSONArray names = null;
        StringBuilder line = new StringBuilder();
        int number = 1, numberOfRounds = 0;
        try {
            for (int total = 0; ; total++) {
                int c = reader.read();
                check(total <= 8388608 && line.length() <= 65536, "文件或单行过长");
                if (total == 0 && c == 0xfeff) continue;
                if (c != '\n' && c >= 0) { line.append((char)c); continue; }
                String s = line.toString().trim();
                line.setLength(0);
                if (!s.isEmpty()) {
                    JSONTokener tok = new JSONTokener(s);
                    JSONObject e = new JSONObject(tok);
                    check(tok.nextClean() == 0, "多余数据");
                    String type = e.getString("type");
                    if(tail!=null){
                        check(!e.has("cmd") && !e.has("body"),"牌谱格式混用");
                        if(type.equals("start_game") && !e.isNull("id"))
                            check(Integer.toString(self).equals(e.get("id").toString()),"本人座位与牌谱不符");
                    }
                    switch (type) {
                        case "start_game": case "end_game":
                            check(round == null, "局未结束");
                            names = type.equals("start_game") ? e.optJSONArray("names") : null;
                            break;
                        case "start_kyoku":
                            check(round == null, "重复开局");
                            round = new Round(e, self, names);
                            numberOfRounds++;
                            round.appendVisible(e,type);
                            break;
                        case "end_kyoku": check(round != null, "未开局"); round = null; break;
                        case "none": break;
                        default: check(round != null, "缺少开局事件"); round.event(e, type, result, responses);
                    }
                }
                if (c < 0) break;
                number++;
            }
        } catch (StackOverflowError | Exception e) {
            throw new IOException("MJAI 第 " + number + " 行：" + e.getMessage(), e);
        }
        if (awaitingDraw) {
            check(round != null && round.canDraw(0), "等待中的本人摸牌顺序错误");
        } else if(tail==null)check(!result.isEmpty(), "没有本人可见的摸牌或吃碰局面");
        if(tail!=null){
            check(numberOfRounds>0,"没有开局记录");
            tail.capture(round,awaitingDraw);
        }
        return result;
    }
}

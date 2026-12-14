package dev.riichistyle.manager;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

/** Plain JVM main. Compile with CityRecord, Replay and org.json. */
public final class CityRecordTest {
    private static final String HAND = "33,41,1,2,3,261,6,7,17,18,19,49,49";
    private static final String ROOM = "{'cmd':'cmd_enter_room','room_id':'r','data':{"
            + "'options':{'player_count':'4'},'players':[{'user':{'user_id':1001}},"
            + "{'user':{'user_id':'1002'}},{'user':{'user_id':1003}},{'user':{'user_id':1004}}]}}\n";

    private static String start(int pos, String hand, boolean three) {
        return "{'cmd':'cmd_game_start','data':{'quan_feng':65,'bao_pai_card':145,'dealer_pos':" + pos
                + ",'ben_chang_num':1,'li_zhi_bang_num':'2','user_info_list':["
                + "{'user_id':1001,'hand_points':26000},{'user_id':1002,'hand_points':22000},"
                + "{'user_id':'1003','hand_points':'25000'}" + (three ? "" : ",{'user_id':1004,'hand_points':25000}")
                + "],'hand_cards':[" + hand + "]}}\n";
    }

    private static String actions(String entries) {
        return "{'cmd':'cmd_game_action_brc','data':{'action_info':[" + entries + "]}}\n";
    }
    private static String cut(int uid, int card, int pos) {
        return actions("{'action':11,'user_id':" + uid + ",'card':" + card + ",'move_cards_pos':[" + pos + "]}");
    }
    private static String mine(int card) {
        return "{'cmd':'cmd_send_current_action','data':{'in_card':" + card + "}}\n";
    }
    private static String other(int uid) {
        return "{'cmd':'cmd_in_card_brc','data':{'user_id':" + uid + ",'card':0}}\n";
    }
    private static List<Replay> read(String lines, int seat) throws Exception {
        byte[] bytes = lines.replace('\'', '"').getBytes(StandardCharsets.UTF_8);
        return CityRecord.read(new ByteArrayInputStream(bytes), seat);
    }
    private static void reject(String lines, int seat) throws Exception {
        try { read(lines, seat); }
        catch (IOException | IllegalArgumentException ok) { return; }
        throw new AssertionError("invalid record accepted");
    }
    private static void expect(boolean ok) { if (!ok) throw new AssertionError(); }

    private static void pairedDraws(boolean three) throws Exception {
        String opening=start(0,HAND,three);
        String masked=other(1001), known=masked.replace("'card':0", "'card':277");
        String prompt=mine(277);
        Replay reference=read(opening+prompt,0).get(0);
        for(String pair:new String[]{masked+prompt,known+prompt,prompt+masked,prompt+known,
                masked+masked+known+prompt,known+known, prompt+prompt}){
            List<Replay> frames=read(opening+pair,0);
            expect(frames.size()==1);
            Replay current=frames.get(0);
            expect(current.turn==reference.turn && current.hand.equals(reference.hand));
            expect(current.prefix().equals(reference.prefix()) && current.hand.endsWith("0s"));
            expect(Arrays.equals(Akagi.observation(current.players,new Hand(current),current),
                    Akagi.observation(reference.players,new Hand(reference),reference)));
        }
        // After the dealer discards, the next draw belongs to seat 1, not the dealer.
        String wrongTurn=opening+mine(4)+cut(1001,4,14);
        reject(wrongTurn+masked,0);
        reject(wrongTurn+known,0);
        reject(wrongTurn+prompt,0);
        reject(opening+known+mine(21),0);
        reject(opening+mine(21)+known,0);
        String next=opening+mine(4)+cut(1001,4,14)+other(1002)+cut(1002,9,14)
                +other(1003)+cut(1003,81,14)+(three?"":other(1004)+cut(1004,97,14));
        expect(read(next+masked,0).size()==1);
        List<Replay> repeated=read(next+masked+mine(4)+mine(4),0);
        expect(repeated.size()==2 && repeated.get(1).turn==2 && repeated.get(1).hand.endsWith("4p"));
        expect(repeated.get(1).prefix().equals(read(next+mine(4),0).get(1).prefix()));
        reject(next+masked+cut(1001,4,14),0);
        reject(next+masked+other(1002),0);
        reject(next+masked+"{'cmd':'cmd_game_end','data':{}}\n",0);
    }
    public static void main(String[] args) throws Exception {
        pairedDraws(true);pairedDraws(false);
        // Initial dealer is uid 1003. Self is uid 1004 throughout, including hand two.
        String first = "\ufeff" + ROOM + start(2, HAND, false) + ROOM
                + actions("{'action':11,'user_id':'1003','card':129,'is_li_zhi':1,'move_cards_pos':['14']}")
                + mine(277);
        String pon = cut(1004, 277, 14)
                + actions("{'action':5,'user_id':1002,'card':277,'group_cards':[21,21]},"
                        + "{'action':11,'user_id':1002,'card':113,'move_cards_pos':[11]}")
                + other(1003) + cut(1003, 9, 14) + mine(4);
        String game = first + pon + "{'cmd':'cmd_game_end','data':{'win_info':[{'all_point':0}]}}\n"
                + start(3, HAND + ",293", false)
                + "{'cmd':'cmd_game_end','data':{'end_type':1,'win_info':[{'user_id':1004,'all_point':8000}]}}\n"
                + "{'cmd':'cmd_room_end'}";
        List<Replay> all = read(game, 1);
        expect(all.size() == 3);
        String namedRoom = ROOM.replace("1001}","1001,'nickname':'Next'}")
                .replace("'1002'}","'1002','nickname':'Across'}")
                .replace("1003}","1003,'nickname':'Left'}")
                .replace("1004}","1004,'nickname':'Self'}");
        List<Replay> named = read(game.replace(ROOM,namedRoom)+"\n"+game.substring(1),1);
        expect(named.size()==6);
        for(int i=0;i<3;i++){
            Replay original=all.get(i), frame=named.get(i);
            expect(Arrays.equals(frame.opponentNames(),new String[]{"Left","Across","Next"}));
            expect(Arrays.equals(named.get(i+3).opponentNames(),new String[]{"","",""}));
            expect(original.prefix().equals(frame.prefix()) && original.hand.equals(frame.hand));
            expect(Arrays.equals(Akagi.observation(4,new Hand(original),original),
                    Akagi.observation(4,new Hand(frame),frame)));
        }
        System.out.println("City nickname checks passed (first dealer offset, seat 1, rotation, room reset, identical model inputs)");
        Replay missing = read(first.replace(",'move_cards_pos':['14']", ""), 1).get(0);
        expect(missing.unknownCut[3][0] && !missing.tsumogiri[3][0]);
        reject(first.replace("['14']", "['15']"), 1);
        Replay a = all.get(0), b = all.get(1), c = all.get(2);
        expect(a.players == 4 && a.roundWind == 1 && a.kyoku == 1 && a.honba == 1 && a.seatWind == 1);
        expect(a.hand.equals("19m123067p123s11z0s") && a.dora.equals("7z") && a.seen.equals("6z"));
        expect(a.riichi[3] && a.riichiTile[3] == 32 && a.sticks == 3 && a.tsumogiri[3][0]);
        expect(Arrays.equals(a.scores, new int[]{25000,26000,22000,24000}));
        expect(b.turn == 2 && b.melds[2][22] == 3 && !b.tsumogiri[2][0] && b.tsumogiri[0][0]);
        expect(b.seen.equals("6z055s5z9p") && b.lastDiscard == 17);
        expect(c.kyoku == 2 && c.seatWind == 0 && c.hand.endsWith("0m") && !c.riichi[3]);

        String sanma = start(0, HAND, true) + cut(1001, 25, 14) + mine(97)
                + actions("{'action':13,'user_id':1002,'card':97}") + mine(33);
        Replay s = read(sanma, 1).get(1);
        expect(s.players == 3 && s.kita[0] == 1 && s.seen.equals("9s4z") && s.hand.endsWith("1m"));

        // Some records show the dealer's whole starting rack sorted, including slot 14.
        for(boolean three:new boolean[]{true,false}){
            String opening=start(0,HAND+",4",three);
            String next=other(1002)+cut(1002,9,14)+other(1003)+cut(1003,81,14)
                    +(three?"":other(1004)+cut(1004,97,14))+mine(8);
            List<Replay> sorted=read(opening+cut(1001,261,14)+next,0);
            expect(sorted.get(0).actual().equals("切 0p"));
            Replay later=sorted.get(1);
            expect(later.unknownCut[0][0] && !later.tsumogiri[0][0] && !later.hand.contains("0p"));
            expect(read(opening+cut(1001,4,14),0).get(0).actual().equals("摸切 4p"));
            expect(read(opening+cut(1001,261,6),0).get(0).actual().equals("手切 0p"));
            reject(opening+cut(1001,5,14),0); // only the red five is present
            reject(opening+cut(1001,261,14)+next+cut(1001,4,14),0);
            reject(start(0,HAND,three)+mine(4)+cut(1001,261,14),0);
        }
        System.out.println("Dealer opening checks passed (3p/4p, combined vs separate draws, red five)");

        // No room message, separate dealer draw, then a chi with a zero-card prompt.
        String chi = start(0, HAND, false) + mine(4) + cut(1001, 4, 14)
                + actions("{'action':2,'user_id':1002,'card':4,'group_cards':[5,6]}") + mine(0)
                + cut(1002, 65, 11) + other(1003) + cut(1003, 81, 14) + other(1004) + cut(1004, 97, 14) + mine(8);
        Replay x = read(chi, 0).get(1);
        expect(x.melds[1][12] == 1 && x.melds[1][14] == 1 && !x.tsumogiri[1][0]);

        String kan = start(0, "33,41,1,2,3,261,5,5,17,18,19,49,49,5", false)
                + actions("{'action':8,'user_id':1001,'card':5}")
                + "{'cmd':'cmd_gang_bao_brc','data':{'cards':[145,65]}}\n" + mine(8) + cut(1001, 8, 11)
                + other(1002) + cut(1002, 9, 14) + other(1003) + cut(1003, 81, 14)
                + other(1004) + cut(1004, 97, 14) + mine(6);
        List<Replay> k = read(kan, 0);
        expect(k.size() == 3 && k.get(1).melds[0][13] == 4 && k.get(1).dora.equals("7z"));
        expect(k.get(0).actual().equals("暗杠") && k.get(1).actual().equals("摸切 8p"));
        expect(k.get(2).actual().isEmpty());
        expect(k.get(0).ownGroups.length == 0 && k.get(1).ownGroups.length == 1);
        Replay.Group concealed = k.get(1).ownGroups[0];
        expect(concealed.kan && !concealed.open && concealed.tile == 13 && concealed.reds == 1);
        expect(k.get(2).dora.equals("72z") && k.get(2).tsumogiri[0][0]);

        reject(first, -1);
        reject(sanma, 3);
        reject(first.replace("'in_card':277", "'in_card':999"), 1);
        reject(first.replace("'user_id':'1003','card'", "'user_id':9999,'card'"), 1);
        reject(first + cut(1004, 4, 14), 1);
        reject(first + mine(1), 1);
        reject(first + "{}{}", 1);
        reject(start(0, HAND + ",4", false), 1);
        reject(sanma.replace("33,41", "34,41"), 1);
        reject(first + new String(new char[65537]).replace('\0', ' '), 1);
        try (InputStream sample = new FileInputStream("examples/riichi-city-sanma.jsonl");
             InputStream weights = new FileInputStream("app/src/main/assets/akagi/akagi3p.safetensors")) {
            List<Replay> frames = CityRecord.read(sample, 0);
            expect(frames.size() == 3 && frames.get(0).hand.endsWith("0s"));
            expect(frames.get(1).unknownCut[2][0] && frames.get(1).hand.endsWith("4z"));
            expect(frames.get(2).kita[0] == 1 && frames.get(2).hand.endsWith("1m"));
            Akagi model = new Akagi(3, weights);
            for (Replay frame : frames) {
                Hand hand = new Hand(3, frame.hand, frame.seen, frame.dora);
                Review review = new Review(hand, frame, model, model::predict, "Akagi", new String[]{"上家", "下家"});
                expect(!review.fallback && review.text.contains("切牌排序") && review.text.contains("风险指数"));
            }
        }
        System.out.println("CityRecordTest OK (including 3 example frames)");
    }
}

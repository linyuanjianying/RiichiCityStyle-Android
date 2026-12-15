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
    private String diagnosis="尚未推理";
    public String diagnosis(){return diagnosis;}
    private int reject(String reason){diagnosis=reason;return -1;}

    /** Optional device-side custom policy, e.g. an imported Akagi ONNX model. */
    public interface CustomPolicy {
        /** Return null to use the built-in model, or logits for the given observation. */
        float[] infer(int players, float[] input) throws Exception;
    }
    private CustomPolicy custom;
    public void setCustomPolicy(CustomPolicy value) { custom = value; }

    /** One ranked Mortal action (mjai tile string, probability 0..1). */
    public static final class MortalChoice {
        public final String type, pai;
        public final boolean tsumogiri;
        public final double probability;
        public MortalChoice(String type, String pai, boolean tsumogiri, double probability) {
            this.type = type; this.pai = pai; this.tsumogiri = tsumogiri; this.probability = probability;
        }
    }
    public interface MortalPolicy {
        java.util.List<MortalChoice> choices(Replay frame) throws Exception;
    }
    private MortalPolicy mortal;
    public void setMortalPolicy(MortalPolicy value) { mortal = value; }

    /** Null when Mortal is not selected or unavailable; callers fall back to Akagi. */
    public java.util.List<MortalChoice> mortalChoices(Replay frame) {
        if (mortal == null || frame == null) return null;
        try {
            java.util.List<MortalChoice> choices = mortal.choices(frame);
            if (choices != null && !choices.isEmpty()) return choices;
            if (choices != null) diagnosis = "Mortal 无候选动作，回退内置";
            return null;
        } catch (Exception | LinkageError | OutOfMemoryError failure) {
            diagnosis = "Mortal 不可用，回退内置";
            return null;
        }
    }

    public TablePolicy(String apk) { this.apk = apk; }

    private float[] infer(Akagi model, int players, float[] input) throws Exception {
        if (custom != null) {
            try {
                float[] values = custom.infer(players, input);
                if (values != null) {
                    for (float v : values) if (!Float.isFinite(v)) throw new IOException("模型数值无效");
                    return values;
                }
            } catch (Exception | LinkageError | OutOfMemoryError failure) {
                diagnosis = "自定义模型不可用，回退内置";
            }
        }
        return model.predict(input);
    }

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

    private static final String[] HONORS={"东风","南风","西风","北风","白板","发财","红中"};
    public static String names(String[] faces){
        StringBuilder out=new StringBuilder();
        for(String f:faces){
            if(out.length()>0)out.append(' ');
            String name=tileName(f);out.append(name.isEmpty()?"？":name);
        }
        return out.toString();
    }
    static String inputFace(String token){
        if(!tileName(token).isEmpty() || token.equals("-"))return token;
        if(token.equals("？") || token.equals("?"))return "-";
        for(int i=0;i<HONORS.length;i++)if(HONORS[i].equals(token) || token.equals(""+"东南西北白发中".charAt(i)))return (i+1)+"z";
        String text=token.replace('索','条');
        boolean red=text.startsWith("赤");
        if(red)text=text.substring(1);
        if(text.length()!=2)return "";
        int rank="一二三四五六七八九".indexOf(text.charAt(0))+1,suit="万筒条".indexOf(text.charAt(1));
        if(rank==0 || suit<0 || (red && rank!=5))return "";
        return ""+(red?0:rank)+"mps".charAt(suit);
    }
    /** Display a single observed face, preserving a red five. Unknown faces have no label. */
    public static String tileName(String face) {
        int tile = tileId(face);
        if (tile < 0) return "";
        if (tile >= 27) return HONORS[tile-27];
        return (face.charAt(0) == '0' ? "赤" : "") + "一二三四五六七八九".charAt(tile % 9)
                + "万筒条".charAt(tile / 9);
    }

    /** Invalid or complete hand: -1. Loading and inference errors propagate; never guess a discard. */
    public int choose(int players, String[] faces) throws Exception {
        if ((players != 3 && players != 4) || faces == null || faces.length != 14) return reject("人数或手牌张数无效");
        int last = -1;
        for (int i = 0; i < faces.length; i++) {
            int tile = tileId(faces[i]);
            if(tile<0)return reject("第 "+(i+1)+" 张牌值无效");
            if(i<13 && tile<last)return reject("第 "+(i+1)+" 张与自动理牌顺序不符");
            last = tile;
        }
        Hand hand;
        try {
            // Hand checks the three-player tile set and counts normal/red fives together.
            hand = new Hand(players, String.join("", faces), "", "");
        } catch (IllegalArgumentException invalid) {
            return reject("牌种或张数与所选人数不符");
        }
        for (int red : hand.red) if (red > 1) return reject("同色赤五重复");
        if (hand.choices.isEmpty()) return reject("无可切牌，请核对和牌状态");
        diagnosis="加载或校验权重";
        int index=rank(hand,null,faces);
        if(index<0)return reject("推荐牌未在手牌中找到");
        diagnosis="建议打"+tileName(faces[index])+" · 第 "+(index+1)+" 张";
        return index;
    }

    public int review(Replay replay,String[] faces) throws Exception {
        Hand hand=new Hand(replay);
        if(hand.choices.isEmpty() || replay.response() || replay.riichi[0])return -1;
        return rank(hand,replay,faces);
    }

    private int rank(Hand hand,Replay replay,String[] faces) throws Exception {
        Akagi model = model(hand.players);
        diagnosis="编码与推理";
        float[] logits = infer(model, hand.players, model.encode(hand, replay));
        for(float v:logits)if(!Float.isFinite(v))throw new IOException("模型数值无效");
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
    /** Structured live decision point. Uses the full known river, melds, dora and winds. */
    public String liveAdvice(Replay frame) {
        if (frame == null) return "尚未取得可决策局面";
        if (frame.riichi[0]) return "已立直 · 仅可摸切";
        int choice = liveDiscardIndex(frame);
        if (choice < 0) return "当前没有可推荐的切牌 · " + diagnosis;
        String[] faces = RecordView.expand(frame.hand);
        return "Akagi · 建议切" + tileName(faces[choice]) + " · 第 " + (choice + 1) + " 张";
    }

    /** Index into RecordView.expand(frame.hand), or -1 when no safe discard exists. */
    public int liveDiscardIndex(Replay frame) {
        return liveDiscardIndex(frame, 0, null);
    }

    /** randomLevel 0 keeps the model first choice; 1-10 may sample another legal tile. */
    public int liveDiscardIndex(Replay frame, int randomLevel, java.util.Random random) {
        if (frame == null || frame.riichi[0]) { diagnosis = "当前不可推荐切牌"; return -1; }
        String[] faces = RecordView.expand(frame.hand);
        try {
            Hand hand = new Hand(frame);
            if (hand.choices.isEmpty() || frame.response()) { diagnosis = "当前没有可推荐的切牌"; return -1; }
            if (randomLevel > 0 && random != null && random.nextInt(10) < randomLevel) {
                java.util.List<Hand.Choice> legal = new java.util.ArrayList<Hand.Choice>();
                for (Hand.Choice c : hand.choices) if (c.tile >= 0) legal.add(c);
                if (!legal.isEmpty()) {
                    int tile = legal.get(random.nextInt(legal.size())).tile;
                    int index = discardIndex(faces, tile);
                    if (index >= 0) {
                        diagnosis = "训练随机切" + tileName(faces[index]) + " · 第 " + (index + 1) + " 张";
                        return index;
                    }
                }
            }
            int index = rank(hand, frame, faces);
            if (index >= 0) diagnosis = "建议打" + tileName(faces[index]) + " · 第 " + (index + 1) + " 张";
            return index;
        } catch (Exception | LinkageError | OutOfMemoryError failure) {
            diagnosis = "模型或局面不可用";
            return -1;
        }
    }

    /** Shanten of a concealed hand in mpsz compact form; 99 when the shape is invalid. */
    public int shantenOf(int players, String compact) {
        try {
            return new Hand(players, compact == null ? "" : compact, "", "").shanten;
        } catch (RuntimeException invalid) {
            return 99;
        }
    }

    /** One ranked discard hint with its softmax weight over legal discard choices. */
    public static final class Recommendation {
        public final String face;
        public final double weight;
        public final boolean tsumogiri;
        public Recommendation(String face, double weight, boolean tsumogiri) {
            this.face = face; this.weight = weight; this.tsumogiri = tsumogiri;
        }
    }

    /** One action-button hint (自摸/立直/吃碰杠/跳过). idx is the game's operList slot. */
    public static final class ActionHint {
        public final int idx, alt, rank;
        public final String label;
        public ActionHint(int idx, int alt, String label, int rank) {
            this.idx = idx; this.alt = alt; this.label = label; this.rank = rank;
        }
    }

    /** Top model-ranked discards for tile-head badges; empty when no safe decision. */
    public java.util.List<Recommendation> liveRecommendations(Replay frame, int limit) {
        java.util.List<Recommendation> out = new java.util.ArrayList<Recommendation>();
        if (frame == null || frame.riichi[0] || limit <= 0) return out;
        String[] faces = RecordView.expand(frame.hand);
        try {
            Hand hand = new Hand(frame);
            if (hand.choices.isEmpty() || frame.response()) return out;
            Akagi net = model(hand.players);
            float[] logits = infer(net, hand.players, net.encode(hand, frame));
            for (float v : logits) if (!Float.isFinite(v)) throw new IOException("模型数值无效");
            java.util.List<Hand.Choice> legal = new java.util.ArrayList<Hand.Choice>();
            for (Hand.Choice choice : hand.choices) if (choice.tile >= 0) legal.add(choice);
            if (legal.isEmpty()) return out;
            final double[] scores = new double[legal.size()];
            double max = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < legal.size(); i++) {
                scores[i] = logits[net.index(legal.get(i).tile)];
                if (scores[i] > max) max = scores[i];
            }
            double sum = 0;
            for (double score : scores) sum += Math.exp(score - max);
            if (!(sum > 0) || Double.isInfinite(sum)) return out;
            Integer[] order = new Integer[legal.size()];
            for (int i = 0; i < order.length; i++) order[i] = i;
            java.util.Arrays.sort(order, (a, b) -> Double.compare(scores[b], scores[a]));
            int count = Math.min(limit, order.length);
            for (int i = 0; i < count; i++) {
                int slot = order[i];
                int tile = legal.get(slot).tile;
                int index = discardIndex(faces, tile);
                if (index < 0) continue;
                double weight = 100.0 * Math.exp(scores[slot] - max) / sum;
                boolean tsumogiri = !frame.afterCall && index == faces.length - 1;
                out.add(new Recommendation(faces[index], weight, tsumogiri));
            }
        } catch (Exception | LinkageError | OutOfMemoryError failure) {
            diagnosis = "模型或局面不可用";
            return out;
        }
        return out;
    }

}

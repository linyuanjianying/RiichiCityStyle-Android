package dev.riichistyle.manager;

import ai.onnxruntime.*;
import android.content.Context;
import android.net.Uri;
import java.io.*;
import java.nio.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

/** Local, per-player-count policies. All entry points run on a worker thread. */
final class PolicyStore {
    private PolicyStore() {}
    static final int MAX = 300 * 1024 * 1024;
    private static final int MAX_WEIGHTS = 32 * 1024 * 1024;

    private static void require(boolean ok, String msg) throws IOException {
        if (!ok) throw new IOException(msg);
    }

    // A missing preference preserves the pre-v16 behaviour for existing installations.
    static String key(int players, boolean mortal) {
        if (players != 3 && players != 4) throw new IllegalArgumentException("players");
        return (mortal ? "mortal_" : "akagi_") + players;
    }
    static boolean enabled(Context c, int players, boolean mortal) {
        return c.getSharedPreferences("policy_selection", 0).getBoolean(key(players,mortal), true);
    }
    static void select(Context c, int players, boolean mortal, boolean use) {
        c.getSharedPreferences("policy_selection", 0).edit().putBoolean(key(players,mortal),use).apply();
    }
    static File slot(Context c, int players) throws IOException {
        require(players == 3 || players == 4, "仅支持三麻或四麻");
        File dir = c.getNoBackupFilesDir();
        require(dir != null && dir.isDirectory(), "无法访问模型目录");
        return new File(dir, "akagi-" + players + "p.policy");
    }

    private static boolean weights(byte[] header) {
        long len = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).getLong();
        return len > 0 && len <= 8192;
    }

    static synchronized String status(Context c, int players) {
        try {
            File f = slot(c, players);
            if (!enabled(c,players,false) || Files.notExists(f.toPath())) return "内置 Akagi";
            byte[] header = new byte[8];
            try (DataInputStream in = new DataInputStream(new FileInputStream(f))) {
                in.readFully(header);
            }
            return "自定义 Akagi · " + (weights(header) ? "safetensors" : "ONNX")
                    + " · " + (f.length() + 1023) / 1024 + " KiB";
        } catch (Exception e) { return "模型不可读，请重新导入或重置"; }
    }

    static synchronized void reset(Context c, int players) throws Exception {
        Files.deleteIfExists(slot(c, players).toPath());
    }

    static synchronized String install(Context c, int players, Uri uri, ImportTrace trace) throws Exception {
        File target = slot(c, players);
        require(uri != null && "content".equals(uri.getScheme()), "请通过文件选择器选择模型");
        replace(target, players, c.getContentResolver().openInputStream(uri), trace);
        select(c,players,false,true);
        return status(c, players);
    }

    static void replace(File target, int players, InputStream in) throws Exception {
        replace(target, players, in, null);
    }

    static void replace(File target, int players, InputStream in, ImportTrace trace) throws Exception {
        File staged = ImportTrace.stage(in, target.getParentFile(), MAX, trace);
        try {
            require(players == 3 || players == 4, "人数错误");
            float[] probe = new float[players == 3 ? 37 * 27 : 39 * 34];
            for (int i = 0; i < probe.length; i++) probe[i] = (i * 17 % 37 < 9) ? 1f : 0f;
            predict(staged, players, probe, trace);
            if (trace != null) trace.step(ImportTrace.Stage.SAVE);
            Files.move(staged.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } finally { staged.delete(); }
    }

    static synchronized float[] infer(Context c, Akagi bundled, float[] input) throws Exception {
        return inferSelected(slot(c,bundled.players),enabled(c,bundled.players,false),bundled,input);
    }

    static float[] inferSelected(File f, boolean use, Akagi bundled, float[] input) throws Exception {
        require(input != null && input.length == bundled.width * bundled.channels, "观察张量大小不匹配");
        finite(input);
        if (!use || Files.notExists(f.toPath())) return bundled.predict(input);
        return predict(f, bundled.players, input);
    }

    private static void finite(float[] values) throws IOException {
        for (float v : values) require(Float.isFinite(v), "模型输入或输出含有非有限值");
    }

    static float[] predict(File f, int players, float[] input) throws Exception {
        return predict(f, players, input, null);
    }

    private static float[] predict(File f, int players, float[] input, ImportTrace trace) throws Exception {
        long length = f.length();
        if (length <= 8) {
            if (trace != null) trace.step(ImportTrace.Stage.VALIDATE);
            throw new EOFException("模型文件不完整");
        }
        if (length > MAX) throw new ImportTrace.Limit("模型上限为 300 MiB");
        try (FileInputStream stream = new FileInputStream(f)) {
            byte[] header = new byte[8];
            new DataInputStream(stream).readFully(header);
            boolean tensors = weights(header);
            stream.getChannel().position(0);
            if (trace != null) {
                trace.format(tensors ? ImportTrace.Format.SAFETENSORS : ImportTrace.Format.ONNX);
                trace.step(ImportTrace.Stage.VALIDATE);
            }
            float[] logits;
            if (tensors) {
                if (stream.getChannel().size() > MAX_WEIGHTS) throw new ImportTrace.Limit("safetensors 上限为 32 MiB");
                Akagi model = new Akagi(players, stream);
                if (trace != null) trace.step(ImportTrace.Stage.INFER);
                logits = model.predict(input);
            } else {
                logits = onnx(checkedGraph(stream.getChannel()), players, input, trace);
            }
            require(logits.length == (players == 3 ? 60 : 82), "动作数量不匹配");
            finite(logits);
            return logits;
        } catch (LinkageError e) {
            throw new IOException("无法加载 ONNX Runtime，请检查当前设备支持", e);
        } catch (StackOverflowError e) {
            throw new IOException("模型嵌套过深", e);
        }
    }

    private static String tensor(Map<String, NodeInfo> nodes, long... shape) throws IOException {
        require(nodes.size() == 1, "Akagi 仅支持单输入单输出");
        Map.Entry<String, NodeInfo> node = nodes.entrySet().iterator().next();
        ValueInfo type = node.getValue().getInfo();
        require(type instanceof TensorInfo && ((TensorInfo)type).type == OnnxJavaType.FLOAT
                && Arrays.equals(((TensorInfo)type).getShape(), shape), "模型须为对应人数的固定形状 float32 张量");
        return node.getKey();
    }

    // Serialize cancellation with disarming, before RunOptions can be closed.
    static final class Deadline implements Runnable {
        private final OrtSession.RunOptions options;
        private boolean armed=true, expired;
        Deadline(OrtSession.RunOptions options) { this.options=options; }
        public synchronized void run() {
            if (!armed) return;
            expired=true;
            try { options.setTerminate(true); } catch (OrtException ignored) { }
        }
        synchronized boolean disarm() { armed=false; return expired; }
        Exception classify(OrtException failure) {
            if (!disarm()) return failure;
            TimeoutException timeout=new TimeoutException("ONNX 推理超时");
            timeout.initCause(failure);
            return timeout;
        }
    }

    // Only app-private staged or atomically installed files are mapped. The scanner
    // uses absolute reads so ORT receives the same bytes starting at position zero.
    static ByteBuffer checkedGraph(java.nio.channels.FileChannel channel) throws IOException {
        long size = channel.size();
        if (size == 0) throw new EOFException("ONNX 文件为空");
        if (size > MAX) throw new ImportTrace.Limit("ONNX 上限为 300 MiB");
        ByteBuffer data = channel.map(java.nio.channels.FileChannel.MapMode.READ_ONLY, 0, size);
        new Proto(data).scan(Proto.MODEL, data.limit(), 0);
        require(channel.size() == size, "读取期间模型文件已变化");
        return data;
    }

    private static float[] onnx(ByteBuffer data, int players, float[] input, ImportTrace trace) throws Exception {
        long[] shape = {1, players == 3 ? 37 : 39, players == 3 ? 27 : 34};
        int actions = players == 3 ? 60 : 82;
        OrtEnvironment env = OrtEnvironment.getEnvironment();
        // Default CPU provider, no custom-op libraries, no model path or sidecar files.
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(1);
            options.setInterOpNumThreads(1);
            try (OrtSession session = env.createSession(data, options)) {
                OnnxModelMetadata meta = session.getMetadata();
                require("akagi-policy-v1".equals(meta.getCustomMetadataValue("majmax.contract").orElse(""))
                        && Integer.toString(players).equals(meta.getCustomMetadataValue("majmax.players").orElse(""))
                        && "1".equals(meta.getCustomMetadataValue("majmax.obs_schema").orElse(""))
                        && "riichienv-core-0.4.8".equals(meta.getCustomMetadataValue("majmax.action_codec").orElse("")),
                        "Akagi ONNX 元数据或人数不匹配");
                String name = tensor(session.getInputInfo(), shape);
                String output = tensor(session.getOutputInfo(), 1, actions);
                if (trace != null) trace.step(ImportTrace.Stage.INFER);
                try (OnnxTensor x = OnnxTensor.createTensor(env, FloatBuffer.wrap(input), shape);
                     OrtSession.RunOptions run = new OrtSession.RunOptions()) {
                    ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
                    Deadline deadline = new Deadline(run);
                    ScheduledFuture<?> timeout = timer.schedule(deadline, 3, TimeUnit.SECONDS);
                    try (OrtSession.Result result = session.run(Collections.singletonMap(name, x),
                            Collections.singleton(output), run)) {
                        if (deadline.disarm()) throw new TimeoutException("Akagi 推理超时");
                        OnnxTensor y = (OnnxTensor)result.get(0);
                        require(Arrays.equals(y.getInfo().getShape(), new long[]{1, actions}), "实际输出形状错误");
                        FloatBuffer buf = y.getFloatBuffer();
                        require(buf.remaining() == actions, "ONNX 输出数量错误");
                        float[] values = new float[actions];
                        buf.get(values);
                        return values;
                    } catch (OrtException failure) {
                        throw deadline.classify(failure);
                    } finally {
                        deadline.disarm();
                        timeout.cancel(false);
                        timer.shutdownNow();
                    }
                }
            }
        }
    }

    /** Bounded walk of ONNX protobuf fields before any bytes reach the native loader. */
    static final class Proto {
        static final int MODEL = 1, GRAPH = 2, NODE = 3, ATTR = 4, TENSOR = 5, SPARSE = 6, OPSET = 7;
        final ByteBuffer bytes;
        int pos, fields;
        Proto(ByteBuffer data) { bytes = data; }

        private boolean standardDomain(int length) {
            if (length == 0) return true;
            String domain = "ai.onnx";
            if (length != domain.length()) return false;
            for (int i = 0; i < length; i++) {
                if (bytes.get(pos + i) != domain.charAt(i)) return false;
            }
            return true;
        }

        private int number(int end) throws IOException {
            int value = 0;
            for (int shift = 0; shift <= 28 && pos < end; shift += 7) {
                int b = bytes.get(pos++) & 255;
                if (shift == 28 && b > 7) break;
                value |= (b & 127) << shift;
                if (b < 128) return value;
            }
            throw new IOException("ONNX 字段编码错误");
        }

        private int child(int parent, int field) throws IOException {
            switch (parent) {
                case MODEL:
                    require(field != 20 && field != 25, "不接受训练图或本地函数");
                    if (field == 7) return GRAPH;
                    if (field == 8) return OPSET;
                    break;
                case GRAPH:
                    if (field == 1) return NODE;
                    if (field == 5) return TENSOR;
                    if (field == 15) return SPARSE;
                    break;
                case NODE: if (field == 5) return ATTR; break;
                case ATTR:
                    if (field == 5 || field == 10) return TENSOR;
                    if (field == 6 || field == 11) return GRAPH;
                    if (field == 22 || field == 23) return SPARSE;
                    break;
                case SPARSE: if (field == 1 || field == 2) return TENSOR; break;
                case TENSOR: require(field != 13, "不支持 ONNX 外部数据"); break;
            }
            return 0;
        }

        void scan(int type, int end, int depth) throws IOException {
            require(depth <= 32, "ONNX 嵌套过深");
            int graphs = 0;
            while (pos < end) {
                int key = number(end), field = key >>> 3, wire = key & 7;
                require(field > 0 && ++fields <= 500000, "ONNX 字段异常或过多");
                int nested = child(type, field);
                boolean domain = (type == NODE && field == 7) || (type == OPSET && field == 1);
                if (type == TENSOR && field == 14) {
                    require(wire == 0 && number(end) == 0, "不支持 ONNX 外部数据");
                    continue;
                }
                if (nested != 0 || domain) require(wire == 2, "ONNX 消息格式错误");
                if (wire == 2) {
                    int length = number(end);
                    require(length <= end - pos, "ONNX 数据截断");
                    int stop = pos + length;
                    if (domain) require(standardDomain(length), "不支持自定义算子域");
                    if (type == MODEL && nested == GRAPH) graphs++;
                    if (nested != 0) scan(nested, stop, depth + 1);
                    else pos = stop;
                } else if (wire == 0) {
                    int count = 0;
                    do { require(pos < end && ++count <= 10, "ONNX 数值编码错误"); }
                    while (bytes.get(pos++) < 0);
                } else {
                    int length = wire == 1 ? 8 : wire == 5 ? 4 : -1;
                    require(length > 0 && length <= end - pos, "ONNX 字段格式错误");
                    pos += length;
                }
            }
            if (type == MODEL) require(graphs == 1, "需要单个 Akagi ONNX 图或 safetensors 权重");
        }
    }
}

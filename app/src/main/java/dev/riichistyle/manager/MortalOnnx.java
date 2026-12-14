package dev.riichistyle.manager;

import ai.onnxruntime.*;
import java.io.*;
import java.nio.FloatBuffer;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.*;
import java.util.concurrent.*;

/** Reusable CPU session for a trusted, self-contained Mortal ONNX file. */
final class MortalOnnx implements AutoCloseable {
    private static final int TILES = 34;
    private static final float MAX_Q = 10000f;
    private static final float ILLEGAL = -1e9f;
    final int channels, actions;
    private final OrtEnvironment env;
    private final OrtSession session;
    private final String features, mask, output;
    private final boolean boolMask;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
    private boolean closed;

    private static void require(boolean valid, String message) throws IOException {
        if (!valid) throw new IOException(message);
    }

    private static TensorInfo tensor(NodeInfo node) throws IOException {
        ValueInfo info = node.getInfo();
        require(info instanceof TensorInfo, "Mortal 仅支持张量输入和输出");
        return (TensorInfo) info;
    }

    MortalOnnx(File model, int players) throws Exception {
        require(players == 3 || players == 4, "Mortal 仅支持三麻或四麻");
        require(model != null && Files.isRegularFile(model.toPath(), LinkOption.NOFOLLOW_LINKS),
                "请选择本地单文件 ONNX 模型");
        java.nio.ByteBuffer bytes;
        try (FileInputStream in = new FileInputStream(model)) {
            bytes = PolicyStore.checkedGraph(in.getChannel());
        }
        env = OrtEnvironment.getEnvironment();
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(1);
            options.setInterOpNumThreads(1);
            session = env.createSession(bytes, options);
        }
        boolean accepted = false;
        try {
            actions = players == 3 ? 44 : 46;
            long[] actionShape = {1, actions};
            Map<String, NodeInfo> inputs = session.getInputInfo();
            require(inputs.size() == 1 || inputs.size() == 2, "Mortal 需要观察输入及可选的合法动作 mask");
            String obsName = null, maskName = null;
            int count = 0;
            boolean isBool = false;
            for (Map.Entry<String, NodeInfo> entry : inputs.entrySet()) {
                TensorInfo info = tensor(entry.getValue());
                long[] shape = info.getShape();
                if (shape.length == 3) {
                    require(obsName == null && info.type == OnnxJavaType.FLOAT && shape[0] == 1
                            && shape[2] == TILES && (players == 3 ? shape[1] == 775
                            : shape[1] == 934 || shape[1] == 1012), "Mortal 观察形状、类型或人数不匹配");
                    obsName = entry.getKey();
                    count = (int) shape[1];
                } else {
                    isBool = info.type == OnnxJavaType.BOOL;
                    require(maskName == null && Arrays.equals(shape, actionShape)
                            && (isBool || info.type == OnnxJavaType.FLOAT), "Mortal mask 形状或类型不匹配");
                    maskName = entry.getKey();
                }
            }
            require(obsName != null, "缺少 Mortal 观察输入");
            channels = count;
            features = obsName;
            mask = maskName;
            boolMask = isBool;
            Map<String, NodeInfo> outputs = session.getOutputInfo();
            require(outputs.size() == 1, "Mortal 需要单个动作输出");
            output = outputs.keySet().iterator().next();
            TensorInfo scores = tensor(outputs.get(output));
            require(scores.type == OnnxJavaType.FLOAT && Arrays.equals(scores.getShape(), actionShape),
                    "Mortal 动作输出形状或类型不匹配");
            accepted = true;
        } finally {
            if (!accepted) session.close();
        }
    }

    private OnnxTensor maskTensor(boolean[] legal) throws OrtException {
        if (mask == null) return null;
        if (boolMask) return OnnxTensor.createTensor(env, new boolean[][] {legal});
        float[] values = new float[actions];
        for (int i = 0; i < actions; i++) values[i] = legal[i] ? 1f : 0f;
        return OnnxTensor.createTensor(env, FloatBuffer.wrap(values), new long[] {1, actions});
    }

    synchronized float[] run(float[] input) throws Exception {
        require(!closed, "Mortal 会话已关闭");
        int n = channels * TILES;
        require(input != null && input.length == n + actions, "Mortal 观察长度错误或缺少合法动作 mask");
        for (int i = 0; i < n; i++) require(Float.isFinite(input[i]), "Mortal 观察含非有限值");
        boolean[] legal = new boolean[actions];
        boolean any = false;
        for (int i = 0; i < actions; i++) {
            float bit = input[n + i];
            require(bit == 0f || bit == 1f, "Mortal mask 必须为 0 或 1");
            legal[i] = bit == 1f;
            any |= legal[i];
        }
        require(any, "Mortal mask 没有合法动作");
        try (OnnxTensor obs = OnnxTensor.createTensor(env, FloatBuffer.wrap(input, 0, n).slice(),
                     new long[] {1, channels, TILES});
             OnnxTensor aux = maskTensor(legal);
             OrtSession.RunOptions options = new OrtSession.RunOptions()) {
            Map<String, OnnxTensor> feed = new HashMap<>();
            feed.put(features, obs);
            if (aux != null) feed.put(mask, aux);
            PolicyStore.Deadline deadline = new PolicyStore.Deadline(options);
            ScheduledFuture<?> timeout = timer.schedule(deadline, 500, TimeUnit.MILLISECONDS);
            try (OrtSession.Result result = session.run(feed, Collections.singleton(output), options)) {
                if (deadline.disarm()) throw new TimeoutException("Mortal 推理超时");
                OnnxTensor y = (OnnxTensor) result.get(0);
                require(y.getInfo().type == OnnxJavaType.FLOAT
                        && Arrays.equals(y.getInfo().getShape(), new long[] {1, actions}), "Mortal 实际输出不匹配");
                FloatBuffer buffer = y.getFloatBuffer();
                require(buffer.remaining() == actions, "Mortal 输出长度错误");
                float[] scores = new float[actions];
                buffer.get(scores);
                for (int i = 0; i < actions; i++) {
                    if (!legal[i]) scores[i] = ILLEGAL; // Official graphs may return -infinity here.
                    else require(Float.isFinite(scores[i]) && Math.abs(scores[i]) <= MAX_Q,
                            "Mortal 合法动作分数无效");
                }
                return scores;
            } catch (OrtException failure) {
                throw deadline.classify(failure);
            } finally {
                deadline.disarm();
                timeout.cancel(false);
            }
        }
    }

    @Override public synchronized void close() throws OrtException {
        if (closed) return;
        closed = true;
        timer.shutdownNow();
        session.close();
    }
}

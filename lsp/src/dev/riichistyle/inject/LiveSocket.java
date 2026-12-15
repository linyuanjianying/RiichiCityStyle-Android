package dev.riichistyle.inject;

/**
 * JNI landing point for the native BestHTTP WebSocket observer.
 *
 * Only already-buffered frame bytes are offered; nothing is modified, written
 * to disk or sent anywhere. The account uid parsed by LiveTable stays in memory.
 */
final class LiveSocket {
    interface Sink { void onFrame(int direction, byte[] data); }
    private static volatile Sink sink;
    static void setSink(Sink next) { sink = next; }
    static void clearSink(Sink current) { if (sink == current) sink = null; }
    // direction: 0 server -> client, 1 client -> server, 2 closed
    static void onSocketData(int direction, byte[] data) {
        Sink current = sink;
        if (current != null && data != null) {
            try { current.onFrame(direction, data); }
            catch (RuntimeException ignored) { }
        }
    }
}

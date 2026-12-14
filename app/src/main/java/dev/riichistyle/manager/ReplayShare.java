package dev.riichistyle.manager;

/** Only replay selections can be passed from the share confirmation page. */
final class ReplayShare {
    private ReplayShare() {}
    static boolean accepts(String type) {
        if (type == null) return false;
        switch (type) {
            case "application/json": case "application/jsonl": case "application/x-ndjson":
            case "application/jsonlines": case "text/json": case "text/plain": case "text/x-jsonl":
                return true;
            default: return false;
        }
    }
    // Android senders may repeat one URI in data, EXTRA_STREAM and ClipData.
    // A missing clip is represented by -1, an empty clip by 0.
    static <T> T singleFile(boolean readFlag, T data, T stream, int clipCount, T clip) {
        if (!readFlag || (clipCount != -1 && clipCount != 1) || (clipCount == 1) != (clip != null)) return null;
        T file = data != null ? data : stream != null ? stream : clip;
        if (file == null || (stream != null && !file.equals(stream)) || (clip != null && !file.equals(clip))) return null;
        return file;
    }
    static int selection(boolean city, int seat, boolean responses) {
        if (seat < 0 || seat > 3) throw new IllegalArgumentException("Invalid seat");
        return (responses ? 18 : 10) + (city ? 4 : 0) + seat;
    }
    static boolean isReplay(int code) { return code >= 10 && code < 26; }
    private static int index(int code) {
        if (!isReplay(code)) throw new IllegalArgumentException("Invalid replay selection");
        return code - 10;
    }
    static int seat(int code) { return index(code) % 4; }
    static boolean city(int code) { return (index(code) & 4) != 0; }
    static boolean responses(int code) { return index(code) >= 8; }
    static boolean shouldOpen(int code, boolean restored, boolean interrupted) {
        return isReplay(code) && (!restored || interrupted);
    }
    static ReplayDocument open(java.io.InputStream in, int code) throws Exception {
        return ReplayDocument.open(in, city(code), seat(code), responses(code));
    }
}

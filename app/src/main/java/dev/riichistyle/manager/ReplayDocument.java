package dev.riichistyle.manager;

import java.io.*;
import java.security.MessageDigest;
import java.util.*;

/** Immutable snapshot of a user-selected JSONL document. SAF providers need not support seeking. */
final class ReplayDocument {
    static final int LIMIT = 8 * 1024 * 1024, LINE = 65536;
    final boolean city, responses, pending, awaitingDraw;
    final int seat, drawPlayers;
    final List<Replay> frames;
    private final int committed;
    private final byte[] fingerprint;

    private ReplayDocument(boolean city, int seat, boolean responses, List<Replay> frames,
                           int committed, byte[] fingerprint, boolean pending, int drawPlayers) {
        this.drawPlayers = drawPlayers;
        this.awaitingDraw = drawPlayers != 0;
        this.city = city;
        this.seat = seat;
        this.responses = responses;
        this.frames = frames;
        this.committed = committed;
        this.fingerprint = fingerprint;
        this.pending = pending;
    }

    static ReplayDocument open(InputStream in, boolean city, int seat, boolean responses) throws Exception {
        if (seat < 0 || seat > 3) throw new IOException("座位越界");
        return new ReplayDocument(city, seat, responses, Collections.emptyList(), 0, null, false, 0).refresh(in);
    }

    private static final class Buffer extends ByteArrayOutputStream {
        Buffer() { super(16384); }
        byte[] data() { return buf; }
    }

    ReplayDocument refresh(InputStream input) throws Exception {
        if (input == null) throw new IOException("文件不可读，请重新导入牌谱");
        Buffer bytes = new Buffer();
        byte[] chunk = new byte[16384];
        int line = 0, boundary = 0;
        boolean tailStarted = false, pendingLine = false;
        int last = -1;
        for (int n; (n = input.read(chunk)) != -1;) {
            if (n == 0) throw new IOException("读取中断");
            if (n > LIMIT - bytes.size()) throw new IOException("牌谱超过 8 MiB");
            for (int i = 0; i < n; i++) {
                int b = chunk[i] & 255;
                if (b == 0) throw new IOException("牌谱包含空字节");
                if (b == '\n') {
                    boundary = bytes.size() + i + 1;
                    line = 0;
                    last = -1;
                    tailStarted = false;
                } else {
                    if (++line > LINE) throw new IOException("牌谱单行超过 64 KiB");
                    if (b != ' ' && b != '\r' && b != '\t') {
                        if (!tailStarted && b != '{' && !(boundary == 0 && b == 0xef))
                            throw new IOException("牌谱行必须以 JSON 对象开始");
                        last = b;
                        tailStarted = true;
                    }
                }
            }
            bytes.write(chunk, 0, n);
        }
        byte[] data = bytes.data();
        int size = bytes.size();
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        if (fingerprint != null) {
            if (size < committed) throw changed();
            hash.update(data, 0, committed);
            if (!MessageDigest.isEqual(fingerprint, hash.digest())) throw changed();
        }
        // Writers can stop in the middle of a UTF-8 sequence or after a nested object.
        // Only commit a trailing object when its root closes, even with no newline at EOF.
        if (tailStarted && (last != '}' || !closed(data, boundary, size))) {
            pendingLine = true;
            size = boundary;
        }
        if (size < committed) throw changed();
        if (fingerprint != null && size == committed) {
            if (pending == pendingLine) return this;
            return new ReplayDocument(city, seat, responses, frames, committed, fingerprint, pendingLine, drawPlayers);
        }
        if (size == 0) throw new IOException("尚无完整牌谱记录");
        ByteArrayInputStream stream = new ByteArrayInputStream(data, 0, size);
        CityRecord.Snapshot snapshot = city ? CityRecord.snapshot(stream, seat, responses) : null;
        List<Replay> next = city ? snapshot.frames : Replay.read(stream, seat, responses);
        if (next.size() < frames.size()) throw changed();
        hash.update(data, 0, size);
        return new ReplayDocument(city, seat, responses, Collections.unmodifiableList(next), size, hash.digest(),
                pendingLine, city ? snapshot.drawPlayers : 0);
    }

    /** Foreground-only playback of the current immutable file snapshot. */
    static final class Playback {
        final int level,minimum,maximum;
        private ReplayDocument document;
        private int index;
        private Object ticket;
        Playback(int level,int minimum,int maximum){
            if(level<0 || level>10 || minimum<0 || minimum>maximum || maximum>50)
                throw new IllegalArgumentException("Invalid playback settings");
            this.level=level;this.minimum=minimum;this.maximum=maximum;
        }
        int delayMillis(Random random){return 100*(minimum+random.nextInt(maximum-minimum+1));}
        boolean active(){return document!=null;}
        boolean start(ReplayDocument next,int position){
            if(active() || next==null || position<0 || position>=next.frames.size()-1)return false;
            document=next;index=position;return true;
        }
        void stop(){document=null;ticket=null;}
        Object queue(ReplayDocument current,int position){
            if(ticket!=null || !active())return null;
            if(document!=current || index!=position || index>=document.frames.size()-1){stop();return null;}
            return ticket=new Object();
        }
        int advance(Object queued,ReplayDocument current,int position){
            if(queued==null || queued!=ticket)return -1;
            ticket=null;
            if(document!=current || position!=index){stop();return -1;}
            return ++index;
        }
    }

    /** A ticket belongs to one foreground session. A stopped read cannot update a later session. */
    static final class Follow {
        private volatile long generation;
        private volatile boolean enabled;
        private boolean reading, dirty;
        static final int CHANGE_MS=350, FALLBACK_MS=5000;
        long start(){generation++;enabled=true;reading=dirty=false;return generation;}
        void stop(){enabled=false;generation++;reading=dirty=false;}
        boolean active(){return enabled;}
        // Main thread only. Do not push the first notification's deadline back.
        boolean changed(long session){
            if(!valid(session) || dirty)return false;
            dirty=true;
            return !reading;
        }
        int delay(){return dirty?CHANGE_MS:FALLBACK_MS;}
        long begin(){
            if(!enabled || reading)return -1;
            reading=true;
            dirty=false;
            return generation;
        }
        boolean valid(long ticket){return enabled && generation==ticket;}
        boolean finish(long ticket){
            if(!valid(ticket) || !reading)return false;
            reading=false;
            return true;
        }
    }

    // An appended event can resolve an action without adding a new position.
    boolean latestChanged(ReplayDocument before){
        if(awaitingDraw!=before.awaitingDraw)return true;
        if(frames==before.frames)return false;
        if(frames.size()!=before.frames.size())return true;
        if(frames.isEmpty())return false;
        int last=frames.size()-1;
        Replay current=frames.get(last), old=before.frames.get(last);
        return current.actualTile()!=old.actualTile() || !current.actual().equals(old.actual());
    }

    private static boolean closed(byte[] data, int start, int end) {
        int depth = 0, quote = 0;
        boolean escape = false;
        for (int i = start; i < end; i++) {
            int b = data[i] & 255;
            if (quote != 0) {
                if (escape) escape = false;
                else if (b == '\\') escape = true;
                else if (b == quote) quote = 0;
            } else if (b == '"' || b == '\'') quote = b;
            else if (b == '{') depth++;
            else if (b == '}' && --depth == 0) return true;
        }
        return false;
    }

    private static IOException changed() {
        return new IOException("已读内容被修改或截断，已保留原复盘。请重新导入该文件");
    }
}

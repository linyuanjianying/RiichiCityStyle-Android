package dev.riichistyle.manager;

import java.util.Locale;

/** Session clock and position are independent of the current page and report. */
final class OverlayState {
    /** In-process service visibility. All calls run on the main thread. */
    static final class Visibility {
        private boolean showing;
        private final java.util.Set<Runnable> listeners = new java.util.LinkedHashSet<>();
        boolean isShowing() { return showing; }
        void observe(Runnable listener) { listeners.add(listener); }
        void remove(Runnable listener) { listeners.remove(listener); }
        void publish(boolean visible) {
            if (showing == visible) return;
            showing = visible;
            changed();
        }
        void changed() {
            for (Runnable listener : new java.util.ArrayList<>(listeners)) {
                if (listeners.contains(listener)) listener.run();
            }
        }
    }
    /** Main-thread control for the currently attached window. A dialog holds only a snapshot. */
    static final class TimerControl {
        private OverlayState state;
        private Runnable refresh;
        static final class Snapshot {
            private final OverlayState owner;
            private final long version;
            final int hours, minutes;
            final boolean running;
            Snapshot(OverlayState state) {
                owner = state;
                version = state.revision();
                hours = state.hours();
                minutes = state.minutes();
                running = state.active();
            }
            String remaining(long now) { return owner.clock(now); }
        }
        void attach(OverlayState current, Runnable changed) { state = current; refresh = changed; }
        void detach(OverlayState current) {
            if (state == current) { state = null; refresh = null; }
        }
        Snapshot snapshot() { return state == null ? null : new Snapshot(state); }
        boolean apply(Snapshot captured, long now, int hours, int minutes) {
            if (state == null || captured == null || captured.owner != state) return false;
            boolean changed = captured.running ? state.cancel(now, captured.version)
                    : state.start(now, hours, minutes, captured.version);
            if (changed) refresh.run();
            return changed;
        }
    }
    /** Main-thread only. Each explicit submission supersedes any previous publisher. */
    static final class ReportLink {
        private OverlayState owner;
        private Object session, revision;
        private java.util.function.Consumer<Report> receiver;
        // A file picker may outlive the publisher. Capture only a revision, never the report.
        Object capture(Object token,long now){
            return token!=null && token==connect(now)?revision:null;
        }
        boolean clearIfUnchanged(Object captured,long now){
            return captured!=null && captured==revision && send(session,now,null);
        }
        void attach(OverlayState state, java.util.function.Consumer<Report> target) {
            owner=state;
            receiver=target;
            session=new Object();
            revision=new Object();
        }
        void detach(OverlayState state) {
            if(owner==state){owner=null;receiver=null;session=revision=null;}
        }
        Object connect(long now){return owner==null || owner.expired(now)?null:session;}
        boolean send(Object token,long now,Report next){
            if(token==null || token!=connect(now))return false;
            revision=next==null?null:new Object();
            receiver.accept(next);
            return true;
        }
    }
    /** An immutable pair, replaced together when a new report arrives. */
    static final class Report {
        final String full, record;
        Report(String full, String record) {
            if (full == null || full.trim().isEmpty() || full.length() > 16384 ||
                record == null || record.trim().isEmpty() || record.length() > 16384)
                throw new IllegalArgumentException("Invalid review");
            this.full = full;
            this.record = record;
        }
        String display(boolean hints) { return hints ? full : record; }
    }
    static final int MIN_OPACITY=25, MAX_OPACITY=100;
    static int opacity(Object percent,Object legacy){
        if(percent instanceof Integer)return clamp((Integer)percent,MIN_OPACITY,MAX_OPACITY);
        return legacy instanceof Integer?100-15*clamp((Integer)legacy,0,5):MAX_OPACITY;
    }
    static int backgroundAlpha(int percent){
        return (clamp(percent,MIN_OPACITY,MAX_OPACITY)*255+50)/100;
    }
    static int backgroundColor(int percent){
        return (backgroundAlpha(percent)<<24)|0x18283A;
    }
    static boolean hidden(boolean folded,Object preference){
        return folded && Boolean.TRUE.equals(preference);
    }
    private long deadline = -1;
    private int hours, minutes;
    boolean right;
    int vertical;

    OverlayState(int hours, int minutes, boolean right, int vertical) {
        this.hours = clamp(hours, 0, 99);
        this.minutes = clamp(minutes, 0, 59);
        this.right = right;
        this.vertical = clamp(vertical, 0, 1000);
    }
    static int clamp(int n, int min, int max) { return Math.max(min, Math.min(n, max)); }
    int hours() { return hours; }
    int minutes() { return minutes; }
    int duration() { return 60 * hours + minutes; }
    private long revision;
    long revision() { return revision; }
    void adjust(boolean hour, int delta) {
        if (active()) return;
        if (hour) hours = Math.floorMod(hours + delta, 100);
        else minutes = Math.floorMod(minutes + delta, 60);
        revision++;
    }
    boolean start(long now) { return start(now, hours, minutes, revision); }
    boolean start(long now, int h, int m, long expected) {
        if (active() || expected != revision || h < 0 || h > 99 || m < 0 || m > 59 || h + m == 0) return false;
        hours = h;
        minutes = m;
        deadline = now + duration() * 60000L;
        revision++;
        return true;
    }
    boolean cancel(long now, long expected) {
        if (!active() || expired(now) || expected != revision) return false;
        deadline = -1;
        revision++;
        return true;
    }
    boolean active() { return deadline >= 0; }
    boolean expired(long now) { return active() && now >= deadline; }
    long left(long now) { return Math.max(0, deadline - now); }
    String clock(long now) {
        if (!active()) return "未开启";
        long seconds = (left(now) + 999) / 1000;
        return String.format(Locale.ROOT, "%02d:%02d:%02d", seconds/3600, seconds/60%60, seconds%60);
    }
    // Coordinates are relative to the frame already fitted by WindowManager.
    static final class Axis {
        final int start, length;
        Axis(int extent, int fittedStart, int fittedEnd, int avoidStart, int avoidEnd, int gap) {
            int available=Math.max(1,extent-fittedStart-fittedEnd);
            int before=clamp(avoidStart-fittedStart,0,available-1);
            int after=clamp(avoidEnd-fittedEnd,0,available-before-1);
            int margin=Math.min(gap,(available-before-after-1)/2);
            start=before+margin;
            length=available-before-after-2*margin;
        }
        int travel(int size){return Math.max(0,length-size);}
        int constrain(int coordinate,int size){return clamp(coordinate,start,start+travel(size));}
    }
    // Store a fraction of the free travel, so a resize never overwrites the old anchor.
    void dock(int x, int y, int travelX, int travelY) {
        if (travelX > 0) right = 2L*x >= travelX;
        if (travelY > 0) vertical = Math.round(1000f*clamp(y,0,travelY)/travelY);
    }
    int y(int travel) { return Math.round(Math.max(0,travel)*vertical/1000f); }
}

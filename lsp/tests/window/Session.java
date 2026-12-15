package dev.riichistyle.inject;

import android.app.Activity;
import com.happywoods.riichicity.GameMainActivity;

// Override only the UI session in a host-only classpath. The lifecycle callback is production bytecode.
final class TableWindow$Session {
    final Activity host;
    boolean closed;
    private final GameMainActivity state;
    TableWindow$Session(Activity host, String apk) {
        this.host = host;
        state = (GameMainActivity) host;
        state.attempts++;
        if (state.failCreate) throw new IllegalStateException("content unavailable");
    }
    void attach() {
        if (state.failAttach) throw new NullPointerException("simulated missing content on attach");
    }
    void close() {
        state.closes++;
        if (state.failClose) throw new NullPointerException("simulated missing content on cleanup");
    }
    boolean keepAcrossLifecycle() { return false; }
    void onResumedAfterPicker() {}
}

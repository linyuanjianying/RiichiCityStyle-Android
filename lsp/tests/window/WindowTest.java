package dev.riichistyle.inject;

import com.happywoods.riichicity.GameMainActivity;

public final class WindowTest {
    private static void check(boolean ok, String reason) {
        if (!ok) throw new AssertionError(reason);
    }
    public static void main(String[] args) {
        TableWindow callback = new TableWindow("unused");
        GameMainActivity a = new GameMainActivity(), b = new GameMainActivity();
        a.failAttach = a.failClose = true;
        callback.onActivityResumed(a);
        check(a.attempts == 1 && a.closes == 1, "partial session must be released once");
        callback.onActivityDestroyed(a);
        check(a.closes == 1, "released partial session is not closed again");
        a.failAttach = false;
        a.failClose = false;
        callback.onActivityResumed(a);
        check(a.attempts == 2 && a.closes == 1, "new session after attach failure");
        callback.onActivityPaused(a);
        callback.onActivityStopped(a);
        check(a.closes == 1, "background must keep session and live state");
        callback.onActivityResumed(a);
        check(a.attempts == 2 && a.closes == 1, "resume same host must not recreate");
        b.failCreate = true;
        callback.onActivityResumed(b);
        check(a.closes == 2 && b.attempts == 1 && b.closes == 0, "new host closes previous once");
        b.failCreate = false;
        callback.onActivityResumed(b);
        check(b.attempts == 2 && b.closes == 0, "create session for new host");
        callback.onActivityPaused(a);
        check(b.closes == 0 && b.attempts == 2, "late pause of old host is ignored");
        b.failClose = true;
        callback.onActivityDestroyed(b);
        check(b.closes == 1, "destroy releases session once");
        callback.onActivityPaused(b);
        callback.onActivityStopped(b);
        callback.onActivityDestroyed(b);
        check(b.closes == 1, "pause/stop/destroy releases once");
        b.failClose = false;
        b.finishing = true;
        callback.onActivityResumed(b);
        check(b.attempts == 2, "skip finishing host");
        b.finishing = false;
        b.destroyed = true;
        callback.onActivityResumed(b);
        check(b.attempts == 2, "skip destroyed host");
        check(android.util.Log.failures == 4, "expected failure breadcrumbs");
        System.out.println("WindowTest PASS");
    }
}

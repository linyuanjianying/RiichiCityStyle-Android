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
        callback.onActivityDestroyed(a);
        check(a.attempts == 1 && a.closes == 1, "partial session must be released once");
        a.failAttach = false;
        callback.onActivityResumed(a);
        b.failCreate = true;
        callback.onActivityResumed(b);
        check(a.closes == 2 && b.closes == 0, "failed creation must not re-close previous session");
        b.failCreate = false;
        callback.onActivityResumed(b);
        callback.onActivityPaused(a);
        check(b.attempts == 2 && b.closes == 0, "late pause must not close replacement");
        b.failClose = true;
        callback.onActivityPaused(b);
        callback.onActivityStopped(b);
        callback.onActivityDestroyed(b);
        check(b.closes == 1, "pause/stop/destroy must release once");
        b.finishing = true;
        callback.onActivityResumed(b);
        b.finishing = false;
        b.destroyed = true;
        callback.onActivityResumed(b);
        check(b.attempts == 2, "skip dying host");
        check(android.util.Log.failures == 5, "expected failure breadcrumbs");
        System.out.println("WindowTest PASS");
    }
}

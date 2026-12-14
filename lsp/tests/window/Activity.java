package android.app;

/** Minimal host-JVM fixture. Never compiled into the Android target. */
public class Activity {
    public String getPackageName() { return "com.riichicity.happywoods"; }
    public boolean isFinishing() { return false; }
    public boolean isDestroyed() { return false; }
}

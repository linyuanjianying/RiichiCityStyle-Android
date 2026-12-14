package com.happywoods.riichicity;

public final class GameMainActivity extends android.app.Activity {
    public int attempts, closes;
    public boolean finishing, destroyed, failCreate, failAttach, failClose;
    public boolean isFinishing() { return finishing; }
    public boolean isDestroyed() { return destroyed; }
}

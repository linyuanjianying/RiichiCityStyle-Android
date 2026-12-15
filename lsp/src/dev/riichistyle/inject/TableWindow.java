package dev.riichistyle.inject;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.File;
import java.io.IOException;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;
import dev.riichistyle.manager.LiveScore;
import dev.riichistyle.manager.ModelStore;
import dev.riichistyle.manager.RecordView;
import dev.riichistyle.manager.Replay;
import dev.riichistyle.manager.TablePolicy;
import dev.riichistyle.inject.LiveTable.Snapshot;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import android.net.Uri;

/**
 * One foreground session per GameMainActivity. All dimensions come from the
 * in-process WebSocket observer (LiveTable); no screenshots, surface capture or
 * tile calibration are used. The overlay only displays structured results.
 */
final class TableWindow implements Application.ActivityLifecycleCallbacks {
    private static final String GAME = "com.happywoods.riichicity.GameMainActivity";
    private final String apk;
    private Session active;
    TableWindow(String apk) { this.apk = apk; }
    public void onActivityCreated(Activity a, Bundle b) {}
    public void onActivityStarted(Activity a) {}
    public void onActivityStopped(Activity a) {}
    public void onActivityDestroyed(Activity a) {
        if (active != null && active.host == a) closeActive();
    }
    public void onActivitySaveInstanceState(Activity a, Bundle b) {}
    public void onActivityResumed(Activity a) {
        if (!GAME.equals(a.getClass().getName()) || !ModuleEntry.TARGET_PACKAGE.equals(a.getPackageName())) return;
        // Returning from background or a system picker must keep the live
        // WebSocket observer and its current game state instead of creating an
        // empty session that can never receive cmd_enter_room/cmd_game_start again.
        Session current = active;
        if (current != null && current.host == a && !current.closed) return;
        closeActive();
        if (a.isFinishing() || a.isDestroyed()) return;
        try {
            active = new Session(a, apk);
            active.attach();
        } catch (RuntimeException | LinkageError e) {
            android.util.Log.e("RiichiInject", "assistant attach failed", e);
            closeActive();
        }
    }
    private void closeActive() {
        Session previous = active;
        active = null;
        if (previous != null) cleanup("session", previous::close);
    }
    private static void cleanup(String part, Runnable action) {
        try { action.run(); }
        catch (RuntimeException | LinkageError e) {
            android.util.Log.e("RiichiInject", "assistant cleanup: " + part, e);
        }
    }
    public void onActivityPaused(Activity a) {
        // Keep the session (and its LiveTable state) when the game is in the
        // background; it is released on activity destruction.
    }

    static final class Session {
        final Activity host;
        final ViewGroup root;
        final Handler ui = new Handler(Looper.getMainLooper());
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        final TablePolicy policy;
        final SharedPreferences prefs;
        final FrameLayout overlay;
        final SideHandleView handle;
        final Runnable tick = this::poll;
        final LiveTable live = new LiveTable();
        final RunLog log;
        Dialog dialog;
        boolean closed, busy;
        int epoch, players, low, high, randomLevel;
        boolean hintsOn;
        int handleSide;
        float handleFrac;
        long seenGeneration = -1, handledTipRevision = -1;
        final Unattended auto;
        final File nextFile, nextStatusFile;
        final File extrasFile, stateFile;
        boolean nextOn;
        int nextPlayers = 4, nextStage = 1, nextRound = 1;
        final TileHintOverlay hints;
        final ScoreHud scoreHudView;
        int scoreHudMode = 1;
        boolean hideHandle;
        String selfName = "", opponentMode = "normal";
        final String[] opponentNames = new String[]{"", "", ""};
        int exitHours, exitMinutes;
        long exitDeadline, exitStateReadAt;
        boolean exitDue, exiting;
        String extrasSignature = "";
        String scoreHudSig = "";
        List<TablePolicy.Recommendation> currentHints = Collections.emptyList();
        List<TablePolicy.ActionHint> currentActionHints = Collections.emptyList();
        String hintContext = "";
        boolean deciding;
        String last = "未启动", liveStatus = "正在连接实时牌局数据";
        String recommendation = "尚无手牌推荐", modelReport = "游戏内模型尚未自检";
        String frameReport = "尚未取得牌局数据", attempt = "尚未跟踪", visibleReport;
        String adviceKey = "";
        private boolean dirty;
        private final Runnable flushLog = this::saveLog;

        Session(Activity host, String apk) {
            this.host = host;
            this.policy = new TablePolicy(apk);
            final Context appContext = host.getApplicationContext();
            this.policy.setCustomPolicy((players, input) -> ModelStore.inferSelected(appContext, players, input));
            this.policy.setMortalPolicy(frame -> ModelStore.mortalChoices(appContext, frame.players, frame));
            View content = host.findViewById(android.R.id.content);
            if (!(content instanceof ViewGroup)) throw new IllegalStateException("Activity content unavailable");
            root = (ViewGroup) content;
            prefs = host.getSharedPreferences("riichistyle.table.v1", Context.MODE_PRIVATE);
            log = new RunLog(prefs.getString("diag15", ""), prefs.getString("stop15", ""));
            players = prefs.getInt("players", 0);
            low = Math.min(50, Math.max(0, prefs.getInt("low", 20)));
            high = Math.min(50, Math.max(low, prefs.getInt("high", 50)));
            randomLevel = Math.max(0, Math.min(10, prefs.getInt("random", 0)));
            File external = host.getExternalFilesDir(null);
            File filesDir = external != null ? external : host.getFilesDir();
            auto = new Unattended(filesDir);
            auto.delayMin = low; auto.delayMax = high; auto.randomLevel = randomLevel;
            nextFile = new File(filesDir, "riichi_auto_next.json");
            nextStatusFile = new File(filesDir, "riichi_auto_next_status.json");
            nextOn = prefs.getBoolean("nextOn", false);
            nextPlayers = prefs.getInt("nextPlayers", 4) == 3 ? 3 : 4;
            nextStage = Math.max(1, Math.min(4, prefs.getInt("nextStage", 1)));
            nextRound = prefs.getInt("nextRound", 1) == 2 ? 2 : 1;
            extrasFile = new File(filesDir, "riichi_auto_extras.json");
            stateFile = new File(filesDir, "riichi_auto_state.json");
            if (prefs.contains("scoreHudMode")) {
                scoreHudMode = Math.max(0, Math.min(2, prefs.getInt("scoreHudMode", 1)));
            } else {
                scoreHudMode = prefs.getBoolean("scoreHud", true) ? 1 : 2;
            }
            hideHandle = prefs.getBoolean("hideHandle", false);
            selfName = sanitizeName(prefs.getString("selfName", ""));
            int mode = prefs.getInt("opponentMode", 0);
            opponentMode = mode == 1 ? "preset" : mode == 2 ? "custom" : "normal";
            for (int i = 0; i < opponentNames.length; i++)
                opponentNames[i] = sanitizeName(prefs.getString("opponentName" + i, ""));
            exitHours = Math.max(0, Math.min(99, prefs.getInt("exitHours", 0)));
            exitMinutes = Math.max(0, Math.min(59, prefs.getInt("exitMinutes", 0)));
            writeNext();
            overlay = new FrameLayout(host);
            overlay.setClipChildren(false);
            hints = new TileHintOverlay(host, overlay, new File(filesDir, "riichi_auto_coords.json"));
            scoreHudView = new ScoreHud(host, overlay);
            handle = new SideHandleView(host);
            handle.setConcealed(hideHandle);
            handleSide = prefs.getInt("handleSide", 0) == 1 ? 1 : 0;
            handleFrac = Math.max(0f, Math.min(0.94f, prefs.getFloat("handleFrac", 0.40f)));
            handle.setDockRight(handleSide == 1);
            final int handleSlop = ViewConfiguration.get(host).getScaledTouchSlop();
            FrameLayout.LayoutParams hp = new FrameLayout.LayoutParams(
                    dp(SideHandleView.TOUCH_WIDTH_DP), dp(SideHandleView.TOUCH_DP),
                    Gravity.TOP | Gravity.START);
            overlay.addView(handle, hp);
            handle.setOnClickListener(v -> menu());
            handle.setOnTouchListener(new View.OnTouchListener() {
                float downX, downY, startTx, startTy;
                int startLeft, startTop, startSide, maxLeft, maxTop;
                boolean moved, cancelled;
                @Override public boolean onTouch(View v, MotionEvent e) {
                    int action = e.getActionMasked();
                    if (action == MotionEvent.ACTION_DOWN) {
                        v.animate().cancel();
                        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
                        downX = e.getRawX(); downY = e.getRawY();
                        startLeft = lp.leftMargin; startTop = lp.topMargin;
                        startTx = v.getTranslationX(); startTy = v.getTranslationY();
                        startSide = handleSide;
                        maxLeft = Math.max(0, overlay.getWidth() - v.getWidth());
                        maxTop = Math.max(0, overlay.getHeight() - v.getHeight());
                        moved = false; cancelled = false;
                        v.setPressed(true);
                        if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
                        return true;
                    }
                    if (action == MotionEvent.ACTION_POINTER_DOWN || e.getPointerCount() > 1
                            || action == MotionEvent.ACTION_CANCEL) {
                        cancelled = true;
                        v.setPressed(false);
                        if (moved) {
                            handleSide = startSide;
                            handle.setDockRight(handleSide == 1);
                            v.animate().translationX(0f).translationY(0f)
                                    .setDuration(120).start();
                        }
                        return true;
                    }
                    if (cancelled) {
                        if (action == MotionEvent.ACTION_UP) cancelled = false;
                        return true;
                    }
                    if (action == MotionEvent.ACTION_MOVE) {
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        if (!moved && Math.max(Math.abs(dx), Math.abs(dy)) <= handleSlop) return true;
                        moved = true;
                        float visualLeft = startLeft + startTx + dx;
                        float visualTop = startTop + startTy + dy;
                        if (visualLeft < 0) visualLeft = 0;
                        else if (visualLeft > maxLeft) visualLeft = maxLeft;
                        if (visualTop < 0) visualTop = 0;
                        else if (visualTop > maxTop) visualTop = maxTop;
                        v.setTranslationX(visualLeft - startLeft);
                        v.setTranslationY(visualTop - startTop);
                        int side = visualLeft + v.getWidth() / 2f < overlay.getWidth() / 2f ? 0 : 1;
                        if (side != handleSide) {
                            handleSide = side;
                            handle.setDockRight(side == 1);
                        }
                        return true;
                    }
                    if (action == MotionEvent.ACTION_UP) {
                        v.setPressed(false);
                        if (!moved) { v.performClick(); return true; }
                        float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                        float visualLeft = startLeft + startTx + dx;
                        float visualTop = startTop + startTy + dy;
                        if (visualLeft < 0) visualLeft = 0;
                        else if (visualLeft > maxLeft) visualLeft = maxLeft;
                        if (visualTop < 0) visualTop = 0;
                        else if (visualTop > maxTop) visualTop = maxTop;
                        final int side = visualLeft + v.getWidth() / 2f < overlay.getWidth() / 2f ? 0 : 1;
                        handleSide = side;
                        handle.setDockRight(side == 1);
                        final int x = side == 1 ? maxLeft : 0;
                        final int y = clamp(Math.round(visualTop), 0, maxTop);
                        final int leftBase = startLeft, topBase = startTop;
                        v.animate().translationX(x - leftBase).translationY(y - topBase)
                                .setDuration(150)
                                .setInterpolator(new android.view.animation.DecelerateInterpolator())
                                .withEndAction(() -> {
                                    if (closed) return;
                                    dockHandle(x, y);
                                    v.setTranslationX(0f); v.setTranslationY(0f);
                                    handleFrac = overlay.getHeight() <= 0 ? .40f : (float) y / overlay.getHeight();
                                    prefs.edit().putInt("handleSide", handleSide)
                                            .putFloat("handleFrac", handleFrac).apply();
                                }).start();
                        return true;
                    }
                    return true;
                }
            });
            overlay.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> placeHandle());
        }

        int dp(int n) { return Math.round(host.getResources().getDisplayMetrics().density * n); }
        static int clamp(int value, int low, int high) { return Math.max(low, Math.min(high, value)); }

        /**
         * Moves the handle immediately. Follows the MajSoul assistant: when only
         * the position changes it offsets the live view bounds and keeps the
         * margins in sync, instead of waiting for a full layout pass, and asks
         * the parent to refresh the SurfaceView transparent region so Unity does
         * not paint over the moved handle until the gesture ends.
         */
        void dockHandle(int x, int y) {
            if (handle.getLayoutParams() == null
                    || !(handle.getLayoutParams() instanceof FrameLayout.LayoutParams)) return;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) handle.getLayoutParams();
            int width = lp.width > 0 ? lp.width : dp(SideHandleView.TOUCH_WIDTH_DP);
            int height = lp.height > 0 ? lp.height : dp(SideHandleView.TOUCH_DP);
            int dx = x - lp.leftMargin, dy = y - lp.topMargin;
            lp.width = width; lp.height = height;
            lp.gravity = Gravity.TOP | Gravity.START;
            lp.leftMargin = x; lp.topMargin = y;
            boolean positionOnly = !handle.isLayoutRequested()
                    && handle.getWidth() == width && handle.getHeight() == height;
            if (positionOnly) {
                if (dx != 0) handle.offsetLeftAndRight(dx);
                if (dy != 0) handle.offsetTopAndBottom(dy);
            } else {
                handle.setLayoutParams(lp);
            }
            try {
                ViewGroup parent = (ViewGroup) handle.getParent();
                if (parent != null) parent.requestTransparentRegion(handle);
            } catch (RuntimeException ignored) { }
        }

        void placeHandle() {
            if (overlay.getWidth() <= 0 || overlay.getHeight() <= 0) return;
            handle.animate().cancel();
            if (handle.getTranslationX() != 0f) handle.setTranslationX(0f);
            if (handle.getTranslationY() != 0f) handle.setTranslationY(0f);
            int width = handle.getWidth() > 0 ? handle.getWidth() : dp(SideHandleView.TOUCH_WIDTH_DP);
            int height = handle.getHeight() > 0 ? handle.getHeight() : dp(SideHandleView.TOUCH_DP);
            int maxLeft = Math.max(0, overlay.getWidth() - width);
            int maxTop = Math.max(0, overlay.getHeight() - height);
            dockHandle(handleSide == 1 ? maxLeft : 0,
                    clamp(Math.round(handleFrac * overlay.getHeight()), 0, maxTop));
        }

        void attach() {
            root.addView(overlay, new ViewGroup.LayoutParams(-1, -1));
            writeNext();
            writeExtras(true);
            live.open();
            ui.post(tick);
        }

        static String sanitizeName(String raw) {
            if (raw == null) return "";
            StringBuilder clean = new StringBuilder();
            for (int i = 0; i < raw.length() && clean.length() < 24; ) {
                int cp = raw.codePointAt(i);
                i += Character.charCount(cp);
                int kind = Character.getType(cp);
                if (Character.isISOControl(cp) || kind == Character.FORMAT
                        || kind == Character.SURROGATE
                        || kind == Character.LINE_SEPARATOR
                        || kind == Character.PARAGRAPH_SEPARATOR) continue;
                if (clean.length() + Character.charCount(cp) > 24) break;
                clean.appendCodePoint(Character.isSpaceChar(cp) ? ' ' : cp);
            }
            return clean.toString().trim();
        }

        void writeExtras(boolean force) {
            try {
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("selfName", selfName == null ? "" : selfName);
                o.put("opponentMode", opponentMode == null ? "normal" : opponentMode);
                org.json.JSONArray names = new org.json.JSONArray();
                for (String name : opponentNames) names.put(name == null ? "" : name);
                o.put("opponentNames", names);
                o.put("seq", System.currentTimeMillis());
                String text = o.toString();
                if (!force && text.equals(extrasSignature)) return;
                extrasSignature = text;
                java.io.FileOutputStream out = new java.io.FileOutputStream(extrasFile);
                try { out.write(text.getBytes("UTF-8")); } finally { out.close(); }
            } catch (Exception | LinkageError ignored) { }
        }

        void setHideHandle(boolean on) {
            if (hideHandle == on) return;
            hideHandle = on;
            prefs.edit().putBoolean("hideHandle", on).apply();
            handle.setConcealed(on);
            last = on ? "已隐藏把手 · 原位置仍可点击和拖动" : "已显示把手";
            refreshHints(live.snapshot());
        }

        void setScoreHudMode(int mode) {
            mode = Math.max(0, Math.min(2, mode));
            if (scoreHudMode == mode) return;
            scoreHudMode = mode;
            prefs.edit().putInt("scoreHudMode", mode).putBoolean("scoreHud", mode != 2).apply();
            scoreHudSig = "";
            scoreHudView.hide();
            last = mode == 0 ? "推荐番点 · 持续显示" : mode == 1 ? "推荐番点 · 轮到我时显示" : "推荐番点已关闭";
            refreshHints(live.snapshot());
        }

        void setSelfName(String value) {
            String next = sanitizeName(value);
            selfName = next;
            prefs.edit().putString("selfName", next).apply();
            writeExtras(true);
            last = next.isEmpty() ? "已恢复自己的原昵称" : "已设置自己的显示昵称";
            refreshNamingViews();
        }

        void setOpponentMode(String mode) {
            if (!"normal".equals(mode) && !"preset".equals(mode) && !"custom".equals(mode)) return;
            opponentMode = mode;
            prefs.edit().putInt("opponentMode", "preset".equals(mode) ? 1 : "custom".equals(mode) ? 2 : 0).apply();
            writeExtras(true);
            refreshNamingViews();
        }

        void setOpponentName(int index, String value) {
            if (index < 0 || index >= opponentNames.length) return;
            String next = sanitizeName(value);
            opponentNames[index] = next;
            prefs.edit().putString("opponentName" + index, next).apply();
            writeExtras(true);
            refreshNamingViews();
        }

        void refreshNamingViews() {
            writeExtras(true);
            last = "对手昵称与自己的昵称已更新";
        }

        void startTimedExit(int hours, int minutes) {
            exitHours = Math.max(0, Math.min(99, hours));
            exitMinutes = Math.max(0, Math.min(59, minutes));
            prefs.edit().putInt("exitHours", exitHours).putInt("exitMinutes", exitMinutes).apply();
            long total = (exitHours * 60L + exitMinutes) * 60000L;
            if (total <= 0) { tell("请设置大于 0 的退出时间"); return; }
            exitDeadline = SystemClock.elapsedRealtime() + total;
            exitDue = false;
            last = "定时退出已开启 · " + formatClock(total);
        }

        void stopTimedExit() {
            exitDeadline = 0;
            exitDue = false;
            last = "定时退出已关闭";
        }

        static String formatClock(long ms) {
            long total = Math.max(0, ms / 1000L);
            return String.format(Locale.ROOT, "%02d:%02d:%02d",
                    total / 3600, (total % 3600) / 60, total % 60);
        }

        String timedExitReport() {
            if (exitDeadline == 0) {
                if (exitDue) return "时间已到 · 等待本场结算或回到大厅后退出游戏";
                return "未开启 · 已选 " + exitHours + " 小时 " + exitMinutes + " 分钟";
            }
            long left = exitDeadline - SystemClock.elapsedRealtime();
            if (left <= 0 || exitDue) return "时间已到 · 等待本场结算或回到大厅后退出游戏";
            return "剩余 " + formatClock(left) + " · 到点后完成本场并退出游戏";
        }

        void tickTimedExit() {
            if (exiting || exitDeadline == 0) return;
            long now = SystemClock.elapsedRealtime();
            if (!exitDue && now >= exitDeadline) {
                exitDue = true;
                if (nextOn) {
                    nextOn = false;
                    saveNext();
                }
                record("定时退出 · 时间已到");
                last = "定时退出 · 时间已到，等待本场结算";
            }
            if (!exitDue) return;
            if (now - exitStateReadAt < 350) return;
            exitStateReadAt = now;
            try {
                byte[] buf = new byte[2048];
                int n = 0;
                java.io.FileInputStream in = new java.io.FileInputStream(stateFile);
                try {
                    int r;
                    while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
                } finally { in.close(); }
                org.json.JSONObject o = new org.json.JSONObject(new String(buf, 0, n, "UTF-8"));
                long at = o.optLong("at", 0L);
                long nowEpoch = System.currentTimeMillis() / 1000L;
                if (at > 0 && nowEpoch - at <= 6 && o.optBoolean("safe", false)) {
                    exitGameProcess();
                }
            } catch (Exception | LinkageError ignored) { }
        }

        void exitGameProcess() {
            if (exiting) return;
            exiting = true;
            last = "定时退出 · 正在退出游戏";
            if (auto.enabled()) auto.stop("定时退出");
            hints.hide();
            scoreHudView.hide();
            endLog("定时退出");
            try { if (dialog != null) dialog.dismiss(); } catch (RuntimeException ignored) { }
            try { host.finishAndRemoveTask(); }
            catch (RuntimeException error) { try { host.finish(); } catch (RuntimeException ignored) { } }
            ui.postDelayed(() -> {
                try { android.os.Process.killProcess(android.os.Process.myPid()); }
                catch (RuntimeException ignored) { }
            }, 500);
        }

        /** Writes the auto-next configuration for the in-game Lua adapter. */
        void writeNext() {
            try {
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("enabled", nextOn);
                o.put("players", nextPlayers);
                o.put("stage", nextStage);
                o.put("round", nextRound);
                o.put("seq", System.currentTimeMillis());
                byte[] data = o.toString().getBytes("UTF-8");
                java.io.FileOutputStream out = new java.io.FileOutputStream(nextFile);
                try { out.write(data); } finally { out.close(); }
            } catch (Exception ignored) { }
        }

        void saveNext() {
            prefs.edit().putBoolean("nextOn", nextOn).putInt("nextPlayers", nextPlayers)
                    .putInt("nextStage", nextStage).putInt("nextRound", nextRound).apply();
            writeNext();
        }

        void setNextOn(boolean on) {
            if (nextOn == on) return;
            nextOn = on;
            saveNext();
            last = on ? "自动下一局已开启" : "自动下一局已关闭";
        }

        void setNextChoice(int players, int stage, int round) {
            if (players != 3 && players != 4) return;
            if (stage < 1 || stage > 4) return;
            if (round != 1 && round != 2) return;
            if (players == nextPlayers && stage == nextStage && round == nextRound) return;
            nextPlayers = players; nextStage = stage; nextRound = round;
            saveNext();
        }

        String nextStatusReport() {
            String names = nextStageName(nextStage) + " · " + (nextPlayers == 3 ? "三麻" : "四麻")
                    + " · " + (nextRound == 2 ? "半庄战" : "东风战");
            if (!nextOn) return "未开启（" + names + "）";
            try {
                byte[] buf = new byte[1024];
                int n = 0;
                java.io.FileInputStream in = new java.io.FileInputStream(nextStatusFile);
                try {
                    int r;
                    while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
                } finally { in.close(); }
                org.json.JSONObject o = new org.json.JSONObject(new String(buf, 0, n, "UTF-8"));
                String text = o.optString("text", "");
                if (!text.isEmpty()) return text + "（" + names + "）";
            } catch (Exception | LinkageError ignored) { }
            return "已开启 · 等待结算或大厅（" + names + "）";
        }

        String nextStageName(int stage) {
            switch (stage) {
                case 2: return "霞月场";
                case 3: return "炎阳场";
                case 4: return "银河场";
                default: return "新星场";
            }
        }

        void close() {
            if (closed) return;
            endLog("离开前台或窗口关闭");
            closed = true;
            hintsOn = false;
            epoch++;
            if (auto.enabled()) auto.stop("会话结束");
            currentHints = Collections.emptyList();
            currentActionHints = Collections.emptyList();
            hintContext = "";
            cleanup("hints", hints::close);
            try { scoreHudView.hide(); } catch (RuntimeException | LinkageError ignored) { }
            live.close();
            cleanup("callbacks", () -> ui.removeCallbacksAndMessages(null));
            cleanup("worker", worker::shutdownNow);
            if (dialog != null) cleanup("dialog", dialog::dismiss);
            cleanup("overlay", () -> { if (overlay.getParent() == root) root.removeView(overlay); });
        }

        private static void cleanup(String part, Runnable action) {
            try { action.run(); }
            catch (RuntimeException | LinkageError e) {
                android.util.Log.e("RiichiInject", "assistant cleanup: " + part, e);
            }
        }

        void saveLog() {
            ui.removeCallbacks(flushLog);
            dirty = false;
            try { prefs.edit().putString("diag15", log.contents()).putString("stop15", log.lastStop()).apply(); }
            catch (RuntimeException ignored) { android.util.Log.w("RiichiInject", "Diagnostic storage unavailable"); }
        }
        void clearLog() { log.clear(); saveLog(); }
        void record(String text) { log.event(text); saveLog(); }
        void beginLog(String name) {
            log.begin(name, SystemClock.elapsedRealtime(),
                    tableLabel() + " · 自动识别牌桌 · 系统版本 " + Build.VERSION.SDK_INT);
            saveLog();
        }
        void endLog(String reason) {
            if (log.active()) { log.end(reason, SystemClock.elapsedRealtime()); saveLog(); }
        }
        String tableLabel() {
            return players == 3 ? "三麻" : players == 4 ? "四麻" : "等待牌局";
        }
        void tell(String message) { last = message; Toast.makeText(host, message, Toast.LENGTH_SHORT).show(); }

        boolean ready() {
            return !closed && !host.isFinishing() && !host.isDestroyed() && overlay.isAttachedToWindow();
        }
        boolean active() { return hintsOn || auto.enabled(); }
        boolean hintsVisible() { return hintsOn || auto.enabled(); }
        /** 出牌提示开关：只开启/关闭牌头徽章与建议，不影响已打开的菜单。 */
        void setHints(boolean on) {
            if (!ready()) { tell("窗口未就绪"); return; }
            if (hintsOn == on) return;
            hintsOn = on;
            adviceKey = "";
            if (on) {
                if (!log.active()) beginLog("出牌提示");
                last = "出牌提示已开启";
                applySnapshot(live.snapshot());
            } else {
                if (!auto.enabled()) {
                    endLog("关闭出牌提示");
                    clearHints();
                }
                last = "出牌提示已关闭";
            }
        }

        /** 无人值守开关：开启后自动决策并操作，同时继续显示牌头提示。 */
        void setUnattended(boolean on) {
            if (!ready()) { tell("窗口未就绪"); return; }
            if (auto.enabled() == on) return;
            if (on) {
                auto.delayMin = low; auto.delayMax = high; auto.randomLevel = randomLevel;
                auto.start();
                handledTipRevision = -1; adviceKey = "";
                attempt = "本次尚未操作";
                if (!log.active()) beginLog("无人值守");
                last = auto.status();
                applySnapshot(live.snapshot());
            } else {
                stopAuto("已关闭无人值守");
                last = "无人值守已关闭";
            }
        }

        void stopAuto(String why) {
            if (auto.enabled()) auto.stop(why);
            deciding = false; handledTipRevision = -1; adviceKey = "";
            currentHints = Collections.emptyList(); currentActionHints = Collections.emptyList();
            hintContext = ""; hints.hide();
            if (!hintsOn) endLog(why);
            else {
                applySnapshot(live.snapshot());
                refreshHints(live.snapshot());
            }
        }

        void halt(String why) {
            endLog(why);
            hintsOn = false;
            if (auto.enabled()) auto.stop("已停止 · " + why);
            epoch++; adviceKey = ""; deciding = false; handledTipRevision = -1;
            currentHints = Collections.emptyList(); currentActionHints = Collections.emptyList();
            hintContext = "";
            hints.hide();
            scoreHudView.hide();
            scoreHudSig = "";
            last = why;
        }

        void poll() {
            if (closed) return;
            ui.postDelayed(tick, 330);
            long now = SystemClock.elapsedRealtime();
            tickTimedExit();
            if (exiting) return;
            Snapshot snap = live.snapshot();
            if (snap.generation != seenGeneration) {
                seenGeneration = snap.generation;
                applySnapshot(snap);
            }
            if (auto.enabled()) {
                tickUnattended(now, snap);
                if (snap.myAction && snap.tip != null && selfIdleForUnattended()
                        && handledTipRevision != snap.tip.revision) {
                    handleUnattendedSnapshot(snap);
                }
            } else if (hintsOn && !busy && snap.myAction && snap.frame != null
                    && snap.tip != null) {
                String key = contextKey(snap);
                if (!key.equals(adviceKey)) requestAdvice(snap);
            }
            refreshHints(snap);
        }

        static String contextKey(Snapshot snap) {
            return snap.generation + "|" + snap.tipRevision + "|" + (snap.hand == null ? "" : snap.hand);
        }

        void clearHints() {
            currentHints = Collections.emptyList();
            currentActionHints = Collections.emptyList();
            hintContext = "";
            hints.hide();
            if (scoreHudMode != 0 || !hintsVisible()) {
                scoreHudView.hide();
                scoreHudSig = "";
            }
        }

        void refreshHints(Snapshot snap) {
            boolean show = hintsVisible() && snap != null
                    && !(currentHints.isEmpty() && currentActionHints.isEmpty())
                    && hintContext.equals(contextKey(snap));
            if (show) hints.update(currentHints, currentActionHints);
            else hints.hide();
            updateScoreHud(snap);
        }

        void updateScoreHud(Snapshot snap) {
            if (scoreHudMode == 2 || snap == null || !hintsVisible()) {
                scoreHudView.hide();
                scoreHudSig = "";
                return;
            }
            boolean actionable = snap.frame != null && !currentHints.isEmpty()
                    && snap.myAction && snap.tip != null
                    && "current".equals(snap.tip.kind) && !snap.riichi;
            if (!actionable) {
                if (scoreHudMode == 1 || scoreHudSig.isEmpty()) {
                    scoreHudView.hide();
                    scoreHudSig = "";
                }
                return;
            }
            StringBuilder key = new StringBuilder(contextKey(snap));
            for (TablePolicy.Recommendation rec : currentHints) {
                key.append('|').append(rec.face).append(':')
                        .append(Math.round(rec.weight * 10));
            }
            String sig = key.toString();
            if (sig.equals(scoreHudSig)) return;
            scoreHudSig = sig;
            StringBuilder out = new StringBuilder("推荐切牌 · 决策概率");
            int shown = 0;
            for (TablePolicy.Recommendation rec : currentHints) {
                if (shown >= 4) break;
                String face = TablePolicy.tileName(rec.face);
                if (face.isEmpty()) continue;
                out.append("\n切 ").append(face).append("  ")
                        .append(rec.weight > 0 ? String.format(Locale.ROOT, "%.0f%%", rec.weight) : "—");
                shown++;
            }
            try {
                LiveScore.Result score = LiveScore.evaluate(snap.frame, currentHints);
                for (String line : score.lines) out.append('\n').append(line);
            } catch (RuntimeException | LinkageError ignored) { }
            scoreHudView.update(sig, out.toString());
        }

        void applySnapshot(Snapshot snap) {
            if (snap == null) return;
            liveStatus = snap.status;
            if (snap.players == 3 || snap.players == 4) {
                if (players != snap.players) {
                    players = snap.players;
                    prefs.edit().putInt("players", players).apply();
                }
            }
            if (snap.rackText != null && !snap.rackText.isEmpty()) visibleReport = snap.rackText;
            if (!active()) return;
            if (auto.enabled()) {
                handleUnattendedSnapshot(snap);
                return;
            }
            boolean usable = snap.myAction && snap.frame != null && snap.tip != null;
            if (usable) {
                requestAdvice(snap);
            } else {
                recommendation = snap.status;
                frameReport = snap.status;
                last = snap.status;
                if (!hintContext.equals(contextKey(snap))) clearHints();
            }
        }

        void handleUnattendedSnapshot(final Snapshot snap) {
            if (closed || !auto.enabled() || snap == null) return;
            // Cancel a queued command if its action window closed before sending.
            if (auto.hasPending() && auto.sentId() == null) {
                if (!snap.myAction || snap.tip == null || snap.tip.revision != auto.pendingRevision()) {
                    auto.cancelPending("操作窗口已变化，已取消排队");
                    record("取消 · " + auto.note());
                }
            }
            if (!snap.myAction || snap.tip == null) {
                if (!hintContext.equals(contextKey(snap))) clearHints();
                last = snap.status;
                return;
            }
            if (!"current".equals(snap.tip.kind) || snap.riichi) {
                if (!hintContext.equals(contextKey(snap))) clearHints();
            }
            if (auto.sentId() != null || auto.hasPending() || deciding || busy) return;
            final long revision = snap.tip.revision;
            if (revision == handledTipRevision) return;
            handledTipRevision = revision;
            deciding = true; busy = true;
            final int token = epoch;
            final Snapshot copy = snap;
            worker.execute(() -> {
                Unattended.Decision decision;
                String note;
                List<TablePolicy.Recommendation> recs = Collections.emptyList();
                List<TablePolicy.ActionHint> actionHints = Collections.emptyList();
                try {
                    List<TablePolicy.MortalChoice> mortal =
                            copy.frame == null ? null : policy.mortalChoices(copy.frame);
                    decision = auto.decideWith(copy, policy, mortal);
                    note = auto.note();
                    actionHints = Unattended.actionHints(decision);
                    if (copy.tip != null && "current".equals(copy.tip.kind) && !copy.riichi
                            && copy.frame != null
                            && (decision == null || "discard".equals(decision.command.optString("action")))) {
                        List<TablePolicy.Recommendation> mortalRecs =
                                Unattended.recommendationsFromMortal(mortal, 4);
                        recs = mortalRecs != null ? mortalRecs : policy.liveRecommendations(copy.frame, 4);
                    }
                } catch (Exception | LinkageError | OutOfMemoryError failure) {
                    decision = null;
                    note = "决策失败 · " + failure.getClass().getSimpleName();
                }
                final Unattended.Decision result = decision;
                final String why = note;
                final List<TablePolicy.Recommendation> hintList = recs;
                final List<TablePolicy.ActionHint> actionList = actionHints;
                ui.post(() -> {
                    deciding = false; busy = false;
                    if (closed || token != epoch || !auto.enabled()) return;
                    Snapshot now = live.snapshot();
                    if (now.tipRevision != revision || !now.myAction || now.tip == null) {
                        record("取消 · 操作窗口已变化");
                        handledTipRevision = -1;
                        if (!hintContext.equals(contextKey(now))) clearHints();
                        last = now.status;
                        if (now.myAction && now.tip != null
                                && auto.sentId() == null && !auto.hasPending()) {
                            handleUnattendedSnapshot(now);
                        }
                        return;
                    }
                    currentHints = hintList;
                    currentActionHints = actionList;
                    hintContext = contextKey(now);
                    refreshHints(now);
                    if (result == null) {
                        auto.setStatus("等待 · " + (why == null || why.isEmpty() ? "当前不可操作" : why));
                        last = auto.status();
                        return;
                    }
                    long lo = auto.delayMin * 100L, hi = auto.delayMax * 100L;
                    long delay = lo + (hi > lo ? auto.random.nextInt((int) (hi - lo + 1)) : 0);
                    auto.queue(result, revision, SystemClock.elapsedRealtime() + delay);
                    attempt = "已排队 · " + result.label;
                    record("排队 · " + result.label + " · 延迟 " + delay + " ms");
                    last = auto.status();
                });
            });
        }

        boolean selfIdleForUnattended() {
            return auto.sentId() == null && !auto.hasPending() && !deciding && !busy;
        }

        void tickUnattended(long now, Snapshot snap) {
            if (!auto.enabled()) return;
            if (auto.sentId() != null) {
                if (!auto.sentAcked()) {
                    org.json.JSONObject ack = auto.readAck();
                    if (ack != null) {
                        String state = ack.optString("state", "");
                        if ("submitted".equals(state)) {
                            auto.markAcked();
                            auto.setWaitReason("");
                            record("游戏已提交 · " + auto.sentLabel());
                            auto.setStatus("已提交 · 等待服务器确认");
                        } else if ("rejected".equals(state)) {
                            String reason = ack.optString("reason", "未说明");
                            record("游戏未接受 · " + reason);
                            stopAuto("游戏未接受操作 · " + reason);
                            tell("无人值守已停止 · " + reason);
                            last = auto.status();
                            return;
                        } else if ("retry".equals(state)) {
                            String reason = ack.optString("reason", "等待");
                            if (!reason.equals(auto.waitReason())) {
                                auto.setWaitReason(reason);
                                record("等待游戏 · " + reason);
                            }
                            auto.setStatus("等待游戏 · " + reason);
                        }
                    }
                }
                long age = now - auto.sentAt();
                boolean windowClosed = !snap.myAction || snap.tip == null || snap.tipRevision != auto.sentRevision();
                if (windowClosed) {
                    if (auto.sentAcked() || age > 1500) {
                        String label = auto.sentLabel();
                        String id = auto.sentId();
                        auto.clearSent("已确认 · 等待下一次行动");
                        attempt = label + " · 已确认";
                        record("完成 · " + label + " · " + id);
                        last = auto.status();
                        Snapshot current = live.snapshot();
                        if (auto.enabled() && current.myAction && current.tip != null
                                && selfIdleForUnattended()) {
                            handledTipRevision = -1;
                            handleUnattendedSnapshot(current);
                        }
                    }
                } else if (age > 6000) {
                    record("超时 · " + auto.sentLabel());
                    stopAuto("操作超时，未确认");
                    tell("无人值守已停止 · 操作超时");
                    last = auto.status();
                    return;
                }
                if (auto.sentId() != null) {
                    last = auto.status();
                    return;
                }
            }
            if (auto.flushDue(now)) {
                record("发送 · " + auto.sentLabel());
                attempt = auto.sentLabel() + " · 已发送";
                last = auto.status();
                record("状态 · " + last);
            }
        }

        void requestAdvice(final Snapshot snap) {
            if (busy || closed) return;
            final int token = epoch;
            final Replay frame = snap.frame;
            final LiveTable.Tip tip = snap.tip;
            final String key = contextKey(snap);
            if (key.equals(adviceKey)) return;
            adviceKey = key;
            busy = true;
            final String context = describe(frame);
            worker.execute(() -> {
                String advice;
                List<TablePolicy.Recommendation> recs = Collections.emptyList();
                List<TablePolicy.ActionHint> actions = Collections.emptyList();
                try {
                    boolean currentDiscard = tip != null && "current".equals(tip.kind) && !snap.riichi;
                    List<TablePolicy.MortalChoice> mortal =
                            frame == null ? null : policy.mortalChoices(frame);
                    if (currentDiscard) {
                        List<TablePolicy.Recommendation> mortalRecs =
                                Unattended.recommendationsFromMortal(mortal, 4);
                        if (mortalRecs != null) {
                            recs = mortalRecs;
                            advice = "Mortal 实时建议";
                        } else {
                            advice = policy.liveAdvice(frame);
                            recs = policy.liveRecommendations(frame, 4);
                        }
                    } else {
                        advice = "当前操作建议";
                    }
                    Unattended.Decision decision = auto.hintDecision(snap, policy, mortal);
                    actions = Unattended.actionHints(decision);
                    if (decision != null && decision.label != null && !decision.label.isEmpty()) {
                        if (mortal != null) advice = "Mortal · " + decision.label;
                        else if (!currentDiscard) advice = "建议 · " + decision.label;
                    }
                } catch (Exception | LinkageError | OutOfMemoryError failure) {
                    advice = "模型建议失败 · " + failure.getClass().getSimpleName();
                }
                final String result = advice;
                final List<TablePolicy.Recommendation> hintList = recs;
                final List<TablePolicy.ActionHint> actionList = actions;
                ui.post(() -> {
                    busy = false;
                    if (closed || token != epoch) return;
                    Snapshot now = live.snapshot();
                    if (!hintsVisible() || !key.equals(contextKey(now))) {
                        if (key.equals(adviceKey)) adviceKey = "";
                        refreshHints(now);
                        return;
                    }
                    recommendation = result;
                    frameReport = context;
                    last = result;
                    currentHints = hintList;
                    currentActionHints = actionList;
                    hintContext = key;
                    record("实时建议 · " + result + " · " + context);
                    refreshHints(now);
                });
            });
        }

        static String describe(Replay r) {
            StringBuilder s = new StringBuilder(r.title);
            s.append(" · 宝牌 ");
            String[] dora = RecordView.expand(r.dora);
            s.append(dora.length == 0 ? "无" : TablePolicy.names(dora));
            s.append(" · 已读取牌河、副露、场风与自风");
            return s.toString();
        }

        void selfTest(TextView label) {
            if (busy) { tell("正在处理，请稍后"); return; }
            busy = true;
            final int token = epoch;
            label.setText("正在自检两套模型…");
            worker.execute(() -> {
                String result;
                try {
                    String[] sample = "1m 9m 1p 2p 3p 0p 6p 7p 1s 2s 3s 4z 5z 7z".split(" ");
                    int a = policy.choose(3, sample), b = policy.choose(4, sample);
                    if (a != 13 || b != 11) throw new IOException();
                    result = "自检通过 · 三麻切" + TablePolicy.tileName(sample[a]) + "，四麻切" + TablePolicy.tileName(sample[b]);
                } catch (Exception | LinkageError | OutOfMemoryError failure) {
                    result = "游戏内自检失败 · " + failure.getClass().getSimpleName();
                }
                final String report = result;
                ui.post(() -> {
                    busy = false;
                    if (!closed) {
                        modelReport = report;
                        record(report);
                        if (token == epoch && label.isAttachedToWindow()) label.setText(report);
                    }
                });
            });
        }

        void menu() {
            if (closed || (dialog != null && dialog.isShowing())) return;
            new TablePanel(this).open(last);
        }
    }
}

package dev.riichistyle.inject;

import android.app.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.text.*;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import dev.riichistyle.inject.TableWindow.Session;
import dev.riichistyle.inject.LiveTable.Snapshot;

/** Game-local, resource-independent controls for the structured live assistant. */
final class TablePanel {
    private static final int TOP=0xff19263a, BOTTOM=0xff101c2e, CARD=0xff202e43,
        EDGE=0xff35435a, TRACK=0xff141d2e, GOLD=0xffe8bf79, WHITE=0xfff5f7fc,
        MUTED=0xffb8c3d5, INK=0xff172236, SOFT=0xff33415a;
    private static final int[] TIMES={0,5,15,30,60,120};
    private final Session s;
    private final Activity a;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Runnable> refreshers = new ArrayList<Runnable>();
    private Dialog panel;
    private ScrollView scroll;
    private LinearLayout body;
    private TextView[] tabs;
    private boolean wide;
    private int current;
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            if (panel == null || !panel.isShowing()) return;
            for (int i = 0; i < refreshers.size(); i++) {
                try { refreshers.get(i).run(); }
                catch (RuntimeException ignored) { }
            }
            ui.postDelayed(this, 400);
        }
    };

    private interface Pick { void set(int index); }
    private interface Flag { boolean on(); void set(boolean on); }
    private interface Text { String get(); }

    TablePanel(Session session) { s = session; a = s.host; }
    private int dp(int v) { return s.dp(v); }
    private GradientDrawable shape(int fill, int corner, int edge) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(corner));
        if (edge != 0) d.setStroke(Math.max(1, dp(1)), edge);
        return d;
    }
    private LinearLayout group(boolean horizontal) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(horizontal ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        if (horizontal) box.setGravity(Gravity.CENTER_VERTICAL);
        return box;
    }
    private void add(LinearLayout parent, View v, int gap, boolean flex) {
        boolean row = parent.getOrientation() == LinearLayout.HORIZONTAL;
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(row ? (flex ? 0 : -2) : -1, row ? -2 : (flex ? 0 : -2), flex ? 1 : 0);
        if (row) p.setMarginStart(dp(gap)); else p.topMargin = dp(gap);
        parent.addView(v, p);
    }
    private TextView label(String title, int size, int color, boolean bold) {
        TextView t = new TextView(a);
        t.setText(title); t.setTextSize(size); t.setTextColor(color);
        t.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        return t;
    }
    private void paint(TextView v, int fill, int color, int corner, int border) {
        v.setTextColor(color);
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x355ea6e2),
                shape(fill, corner, border), shape(Color.WHITE, corner, 0)));
    }
    private TextView control(String title, boolean primary, Runnable click) {
        TextView t = label(title, 14, WHITE, true);
        t.setGravity(Gravity.CENTER);
        t.setMinHeight(dp(48));
        t.setPadding(dp(6), dp(6), dp(6), dp(6));
        t.setFocusable(true); t.setClickable(true);
        t.setOnClickListener(v -> click.run());
        paint(t, primary ? GOLD : CARD, primary ? INK : WHITE, 12, primary ? 0 : EDGE);
        return t;
    }
    private void select(TextView[] items, int index, boolean main) {
        for (int i = 0; i < items.length; i++) {
            boolean on = i == index;
            TextView v = items[i]; v.setSelected(on);
            paint(v, on ? (main ? GOLD : SOFT) : Color.TRANSPARENT,
                    on ? (main ? INK : GOLD) : MUTED, 10, 0);
        }
    }
    private TextView[] segments(LinearLayout parent, String[] names, int initial, boolean main, Pick pick) {
        LinearLayout bar = group(true);
        bar.setBackground(shape(TRACK, 13, 0));
        bar.setPadding(dp(3), dp(3), dp(3), dp(3));
        add(parent, bar, main ? 4 : 0, false);
        TextView[] items = new TextView[names.length];
        for (int i = 0; i < items.length; i++) {
            final int index = i;
            TextView t = control(names[i], false, () -> { select(items, index, main); pick.set(index); });
            t.setTextSize(13); t.setMinHeight(dp(44)); items[i] = t;
            add(bar, t, i == 0 ? 0 : 4, true);
        }
        select(items, initial, main);
        return items;
    }
    private LinearLayout card() {
        LinearLayout box = group(false);
        box.setBackground(shape(CARD, 14, EDGE));
        box.setPadding(dp(12), dp(10), dp(12), dp(10));
        add(body, box, 8, false);
        return box;
    }
    private TextView detail(String title, Text value) {
        LinearLayout box = card();
        add(box, label(title, 12, GOLD, true), 0, false);
        TextView t = label(value.get(), 14, WHITE, false);
        t.setLineSpacing(dp(2), 1); t.setTextIsSelectable(true);
        add(box, t, 5, false);
        refreshers.add(() -> {
            String next = value.get();
            if (next == null) next = "";
            if (!next.equals(String.valueOf(t.getText()))) t.setText(next);
        });
        return t;
    }
    private TextView detail(String title, String value) { return detail(title, () -> value); }

    void open(String previous) {
        wide = s.root.getWidth() >= dp(492) && s.root.getHeight() < dp(410);
        panel = new Dialog(a, android.R.style.Theme_Material_Dialog_NoActionBar);
        panel.requestWindowFeature(Window.FEATURE_NO_TITLE);
        s.dialog = panel;
        panel.setOnDismissListener(d -> {
            ui.removeCallbacks(ticker);
            refreshers.clear();
            if (s.dialog == panel) s.dialog = null;
        });
        LinearLayout root = group(false);
        GradientDrawable surface = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{TOP, BOTTOM});
        surface.setCornerRadius(dp(23));
        surface.setStroke(Math.max(1, dp(1)), 0xff86734f);
        root.setBackground(surface);
        root.setPadding(dp(14), dp(7), dp(14), dp(12));
        LinearLayout header = group(true);
        add(root, header, 0, false);
        TextView icon = label("一", 18, GOLD, true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(shape(0xff393742, 10, 0xff786444));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(icon, dp(32), dp(35));
        LinearLayout title = group(false);
        add(header, title, 9, true);
        add(title, label("一番街助手", 17, WHITE, true), 0, false);
        if (!wide && s.root.getHeight() >= dp(435)) {
            TextView sub = label("RIICHI CITY", 9, MUTED, true);
            sub.setLetterSpacing(.17f);
            add(title, sub, 2, false);
        }
        TextView state = label("实时牌局", 12, MUTED, false);
        state.setBackground(shape(TRACK, 13, 0));
        state.setPadding(dp(9), dp(5), dp(9), dp(5));
        add(header, state, 4, false);
        TextView hide = control("−", false, panel::dismiss);
        hide.setTextSize(22); hide.setContentDescription("收起面板");
        paint(hide, Color.TRANSPARENT, WHITE, 12, 0);
        header.addView(hide, dp(48), dp(48));
        tabs = segments(root, new String[]{"控制", "状态", "设置", "更多"}, 0, true, this::show);
        scroll = new ScrollView(a);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(true);
        body = group(false);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        add(root, scroll, 0, true);
        panel.setContentView(root);
        panel.setCanceledOnTouchOutside(true);
        Window w = panel.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.setDimAmount(.34f);
        w.setGravity(Gravity.CENTER);
        w.setTitle("一番街助手");
        show(0);
        panel.show();
        int width = Math.min(dp(wide ? 468 : 384), s.root.getWidth() - dp(24));
        int height = Math.min(dp(404), s.root.getHeight() - dp(20));
        w.setLayout(Math.max(1, width), Math.max(1, height));
        ui.postDelayed(ticker, 400);
    }

    private void show(int next) {
        current = next;
        refreshers.clear();
        body.removeAllViews();
        select(tabs, next, true);
        if (next == 0) controls(); else if (next == 1) status();
        else if (next == 2) settings(); else more();
        scroll.scrollTo(0, 0);
    }

    private String tableSummary() {
        Snapshot snap = s.live.snapshot();
        if (snap != null && snap.players == 3) return "三麻 · 已自动调用三麻模型";
        if (snap != null && snap.players == 4) return "四麻 · 已自动调用四麻模型";
        return "等待实时牌局 · 自动识别三麻/四麻";
    }

    private void toggleCard(String title, String subtitle, Flag flag) {
        LinearLayout box = card();
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout text = group(false);
        add(box, text, 0, true);
        add(text, label(title, 15, WHITE, true), 0, false);
        TextView sub = label(subtitle, 11, MUTED, false);
        sub.setLineSpacing(dp(1), 1);
        add(text, sub, 3, false);
        TextView pill = label("", 12, WHITE, true);
        pill.setGravity(Gravity.CENTER);
        pill.setMinWidth(dp(62));
        pill.setMinHeight(dp(34));
        add(box, pill, 10, false);
        Runnable update = () -> {
            boolean on = flag.on();
            pill.setText(on ? "已开启" : "已关闭");
            paint(pill, on ? GOLD : TRACK, on ? INK : MUTED, 17, on ? 0 : EDGE);
        };
        update.run();
        refreshers.add(update);
        box.setFocusable(true);
        box.setClickable(true);
        box.setOnClickListener(v -> { flag.set(!flag.on()); update.run(); });
    }

    private void controls() {
        LinearLayout table = card();
        add(table, label("当前牌桌 · 自动识别", 12, GOLD, true), 0, false);
        TextView tableText = label(tableSummary(), 15, WHITE, true);
        add(table, tableText, 5, false);
        refreshers.add(() -> {
            String next = tableSummary();
            if (!next.equals(String.valueOf(tableText.getText()))) tableText.setText(next);
        });

        toggleCard("出牌提示", "在推荐切牌的牌头显示猫头徽章与模型建议",
                new Flag() {
                    public boolean on() { return s.hintsOn || s.auto.enabled(); }
                    public void set(boolean on) {
                        if (s.auto.enabled()) { s.tell("无人值守开启时自动显示出牌提示"); return; }
                        s.setHints(on);
                    }
                });
        toggleCard("无人值守", "模型自动切牌、立直、吃碰杠、和牌与跳过",
                new Flag() {
                    public boolean on() { return s.auto.enabled(); }
                    public void set(boolean on) { s.setUnattended(on); }
                });
        toggleCard("自动下一局", "结算确认回大厅后，按下方场次自动开始段位匹配",
                new Flag() {
                    public boolean on() { return s.nextOn; }
                    public void set(boolean on) { s.setNextOn(on); }
                });
        LinearLayout next = card();
        add(next, label("自动下一局 · 段位场次", 12, GOLD, true), 0, false);
        segments(next, new String[]{"四人", "三人"}, s.nextPlayers == 3 ? 1 : 0, false,
                new Pick() { public void set(int index) {
                    s.setNextChoice(index == 0 ? 4 : 3, s.nextStage, s.nextRound);
                } });
        segments(next, new String[]{"新星", "霞月", "炎阳", "银河"}, s.nextStage - 1, false,
                new Pick() { public void set(int index) {
                    s.setNextChoice(s.nextPlayers, index + 1, s.nextRound);
                } });
        segments(next, new String[]{"东风战", "半庄战"}, s.nextRound - 1, false,
                new Pick() { public void set(int index) {
                    s.setNextChoice(s.nextPlayers, s.nextStage, index + 1);
                } });
        TextView nnext = label("自动确认结算、段位升级与奖励弹窗，回到大厅后按所选人数、场次和东风/半庄开始匹配；不修改通信。", 11, MUTED, false);
        add(next, nnext, 5, false);
        TextView note = label("自动确认当前牌局并调用对应模型\n三麻/四麻模型请在「模块首页」导入与切换\n出牌提示、无人值守与自动下一局可同时开启 · 仅练习桌使用", 12, MUTED, false);
        note.setGravity(Gravity.CENTER);
        add(body, note, 8, false);
    }

    private void status() {
        add(body, control("详细日志", false, this::logs), 8, false);
        detail("当前可操作状态", () -> s.liveStatus + (s.live.snapshot().myAction ? "\n本人回合 · 可决策" : ""));
        detail("当前结构化牌局", () -> {
            String rack = s.visibleReport;
            if (rack != null && !rack.isEmpty()) return rack;
            return s.frameReport;
        });
        detail("无人值守状态", () -> s.auto.status() + (s.auto.note().isEmpty() ? "" : "\n" + s.auto.note()));
        detail("自动下一局", () -> s.nextStatusReport());
        final String stop = s.log.lastStop();
        if (!stop.isEmpty()) detail("最近一次停止原因", stop);
        detail("上次建议", () -> s.recommendation.equals("尚无手牌推荐") ? "尚无手牌推荐" : s.recommendation + (s.frameReport.isEmpty() ? "" : "\n" + s.frameReport));
        detail("无人值守记录", () -> s.attempt);
        TextView model = detail("模型 · 依据完整实时局面", () -> s.modelReport);
        add(body, control("检查模型", false, () -> s.selfTest(model)), 8, false);
        add(body, control("查看退出记录", false, () -> { panel.dismiss(); s.dialog = ExitHistory.show(a, s.worker); }), 8, false);
        TextView version = label(ModuleInfo.MODULE_VERSION + "   ·   实时协议数据", 12, MUTED, false);
        version.setGravity(Gravity.CENTER);
        add(body, version, 10, false);
    }

    private void logs() {
        refreshers.clear();
        body.removeAllViews();
        scroll.scrollTo(0, 0);
        LinearLayout row = group(true);
        add(body, row, 8, false);
        add(row, control("返回状态", false, () -> show(1)), 0, true);
        add(row, control("复制日志", true, () -> {
            try {
                android.content.ClipData clip = android.content.ClipData.newPlainText("一番街诊断", s.log.report());
                android.os.PersistableBundle extras = new android.os.PersistableBundle();
                extras.putBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, true);
                clip.getDescription().setExtras(extras);
                a.getSystemService(android.content.ClipboardManager.class).setPrimaryClip(clip);
                Toast.makeText(a, "日志已复制", Toast.LENGTH_SHORT).show();
            } catch (RuntimeException e) { s.tell("无法复制，请长按日志选择文字"); }
        }), 8, true);
        add(body, label("仅存本机，含手牌和建议。不记录原始通信帧或账号信息。", 12, MUTED, false), 8, false);
        add(body, control("清空日志", false, () -> {
            body.removeAllViews(); scroll.scrollTo(0, 0);
            detail("清空日志？", "将移除本机详细日志和最近停止原因。");
            add(body, control("取消", false, this::logs), 8, false);
            add(body, control("确认清空", false, () -> { s.clearLog(); logs(); }), 8, false);
        }), 6, false);
        detail("运行诊断", s.log.report());
    }

    private void settings() {
        LinearLayout timing = card();
        add(timing, label("无人值守定时停止", 14, WHITE, true), 0, false);
        add(timing, label(duration(), 13, GOLD, true), 4, false);
        LinearLayout line = group(true);
        add(timing, line, 6, false);
        add(line, label("操作延迟", 14, WHITE, true), 0, true);
        TextView delay = label("", 13, GOLD, true);
        add(line, delay, 0, false);
        SeekBar min = new SeekBar(a), max = new SeekBar(a);
        Runnable updateDelay = () -> delay.setText(String.format(Locale.ROOT, "%.1f – %.1f 秒", s.low / 10f, s.high / 10f));
        updateDelay.run();
        for (SeekBar bar : new SeekBar[]{min, max}) {
            boolean lower = bar == min;
            LinearLayout row = group(true);
            add(timing, row, 0, false);
            String name = lower ? "最短" : "最长";
            add(row, label(name, 12, MUTED, false), 0, false);
            bar.setContentDescription(name + "操作延迟，单位为十分之一秒");
            bar.setMax(50);
            bar.setProgress(lower ? s.low : s.high);
            bar.setProgressTintList(ColorStateList.valueOf(GOLD));
            bar.setThumbTintList(ColorStateList.valueOf(GOLD));
            bar.setMinimumHeight(dp(44));
            add(row, bar, 4, true);
            bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onStartTrackingTouch(SeekBar v) {}
                public void onStopTrackingTouch(SeekBar v) {}
                public void onProgressChanged(SeekBar v, int value, boolean user) {
                    if (!user) return;
                    if (lower) { s.low = value; s.high = Math.max(s.low, s.high); max.setProgress(s.high); }
                    else { s.high = value; s.low = Math.min(s.low, s.high); min.setProgress(s.low); }
                    s.auto.delayMin = s.low; s.auto.delayMax = s.high;
                    s.prefs.edit().putInt("low", s.low).putInt("high", s.high).apply();
                    updateDelay.run();
                }
            });
        }
        LinearLayout randomRow = group(true);
        add(timing, randomRow, 4, false);
        add(randomRow, label("训练随机性", 14, WHITE, true), 0, true);
        TextView randomValue = label(s.randomLevel + " 级", 13, GOLD, true);
        add(randomRow, randomValue, 0, false);
        SeekBar randomBar = new SeekBar(a);
        randomBar.setContentDescription("训练随机性，0 到 10 级");
        randomBar.setMax(10);
        randomBar.setProgress(s.randomLevel);
        randomBar.setProgressTintList(ColorStateList.valueOf(GOLD));
        randomBar.setThumbTintList(ColorStateList.valueOf(GOLD));
        randomBar.setMinimumHeight(dp(44));
        add(timing, randomBar, 0, false);
        randomBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onStartTrackingTouch(SeekBar v) {}
            public void onStopTrackingTouch(SeekBar v) {}
            public void onProgressChanged(SeekBar v, int value, boolean user) {
                if (!user) return;
                s.randomLevel = value; s.auto.randomLevel = value;
                s.prefs.edit().putInt("random", value).apply();
                randomValue.setText(value + " 级");
            }
        });
        add(body, control("定时停止  ·  " + duration(), false, () -> {
            body.removeAllViews(); scroll.scrollTo(0, 0);
            for (int i = 0; i < TIMES.length; i += 2) {
                LinearLayout row = group(true);
                add(body, row, 8, false);
                for (int j = i; j < i + 2; j++) {
                    final int value = TIMES[j];
                    add(row, control(value == 0 ? "不限时" : value + " 分钟", value == s.minutes, () -> {
                        s.minutes = value;
                        s.prefs.edit().putInt("minutes", value).apply();
                        show(2);
                    }), j == i ? 0 : 10, true);
                }
            }
        }), 8, false);
        add(body, label("延迟、随机性和定时用于无人值守。关闭开关或离开游戏即停止。", 12, MUTED, false), 10, false);
    }
    private interface SaveText { void save(String value); }

    private void editText(String title, String initial, final SaveText save) {
        final EditText input = new EditText(a);
        input.setSingleLine(true);
        input.setText(initial == null ? "" : initial);
        input.setSelection(input.length());
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});
        FrameLayout box = new FrameLayout(a);
        int pad = dp(18);
        box.setPadding(pad, dp(8), pad, 0);
        box.addView(input, new FrameLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(a).setTitle(title).setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", (dialog, which) -> {
                    save.save(input.getText().toString());
                    show(3);
                }).show();
    }

    private int opponentModeIndex() {
        if ("preset".equals(s.opponentMode)) return 1;
        if ("custom".equals(s.opponentMode)) return 2;
        return 0;
    }

    private void more() {
        toggleCard("推荐番点", "牌桌显示推荐切牌概率与听牌番点",
                new Flag() {
                    public boolean on() { return s.scoreHud; }
                    public void set(boolean on) { s.setScoreHud(on); }
                });
        toggleCard("隐藏把手", "只隐藏图案，原位置仍可点击打开与拖动",
                new Flag() {
                    public boolean on() { return s.hideHandle; }
                    public void set(boolean on) { s.setHideHandle(on); }
                });

        LinearLayout naming = card();
        add(naming, label("对手昵称", 14, WHITE, true), 0, false);
        segments(naming, new String[]{"正常", "预设昵称", "自定义"}, opponentModeIndex(), false,
                new Pick() {
                    public void set(int index) {
                        s.setOpponentMode(index == 0 ? "normal" : index == 1 ? "preset" : "custom");
                        show(3);
                    }
                });
        String modeNote;
        if ("preset".equals(s.opponentMode)) {
            modeNote = "左家 领头的羊 · 对家 镇山的虎 · 右家 远见的鹰\n三麻只用左家与右家两格；仅本地显示，不修改通信。";
        } else if ("custom".equals(s.opponentMode)) {
            modeNote = "点击座位编辑昵称，留空则保留服务器原名。三麻只用左家与右家两格。";
        } else {
            modeNote = "保留服务器昵称。改名只在本地显示，不修改通信或账号资料。";
        }
        TextView note = label(modeNote, 11, MUTED, false);
        note.setLineSpacing(dp(1), 1f);
        add(naming, note, 5, false);
        if ("custom".equals(s.opponentMode)) {
            final String[] seats = {"左家", "对家", "右家"};
            for (int i = 0; i < seats.length; i++) {
                final int index = i;
                String value = s.opponentNames[i];
                String label = seats[i] + "：" + (value.isEmpty() ? "留空 · 保留原名" : value);
                add(naming, control(label, false, () -> editText(
                        "编辑" + seats[index] + "昵称", s.opponentNames[index],
                        value2 -> s.setOpponentName(index, value2))), 6, false);
            }
        }

        LinearLayout me = card();
        add(me, label("自己的昵称", 14, WHITE, true), 0, false);
        TextView mine = label(s.selfName.isEmpty() ? "未设置 · 显示原昵称" : s.selfName,
                13, GOLD, true);
        add(me, mine, 4, false);
        LinearLayout meRow = group(true);
        add(me, meRow, 6, false);
        add(meRow, control("编辑", true, () -> editText("编辑自己的昵称",
                s.selfName, value -> s.setSelfName(value))), 0, true);
        add(meRow, control("恢复原昵称", false, () -> {
            s.setSelfName("");
            show(3);
        }), 8, true);
        add(me, label("仅在本机显示，不修改服务器账号昵称。", 11, MUTED, false), 5, false);

        LinearLayout exit = card();
        add(exit, label("定时退出游戏", 14, WHITE, true), 0, false);
        TextView exitState = label(s.timedExitReport(), 13, GOLD, true);
        add(exit, exitState, 4, false);
        refreshers.add(() -> {
            String next = s.timedExitReport();
            if (!next.equals(String.valueOf(exitState.getText()))) exitState.setText(next);
        });
        final boolean running = s.exitDeadline != 0 || s.exitDue;
        LinearLayout exitRow = group(true);
        add(exit, exitRow, 6, false);
        final EditText hours = exitField(s.exitHours, 2, true);
        final EditText minutes = exitField(s.exitMinutes, 2, true);
        add(exitRow, label("时", 12, MUTED, false), 0, false);
        add(exitRow, hours, 4, true);
        add(exitRow, label("分", 12, MUTED, false), 6, false);
        add(exitRow, minutes, 4, true);
        add(exit, control(running ? "停止定时退出" : "开始定时退出", true, () -> {
            if (s.exitDeadline != 0 || s.exitDue) {
                s.stopTimedExit();
                show(3);
                return;
            }
            int h = parseSmall(hours, 99), m = parseSmall(minutes, 59);
            s.startTimedExit(h, m);
            show(3);
        }), 6, false);
        add(exit, label("到点立即停止自动下一局；仍在牌局中则等本场结束或回到大厅后退出游戏。重启游戏后不会自动启用。",
                11, MUTED, false), 5, false);

        add(body, label("昵称、隐藏把手与定时退出会即时保存。\n三麻/四麻模型仍在「模块首页」导入与切换。",
                12, MUTED, false), 8, false);
    }

    private EditText exitField(int value, int max, boolean enabled) {
        EditText input = new EditText(a);
        input.setText(String.valueOf(value));
        input.setTextSize(15);
        input.setTextColor(WHITE);
        input.setSingleLine(true);
        input.setGravity(Gravity.CENTER);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(String.valueOf(max).length())});
        input.setEnabled(enabled);
        input.setBackground(shape(TRACK, 10, EDGE));
        input.setPadding(dp(6), dp(6), dp(6), dp(6));
        return input;
    }

    private int parseSmall(EditText field, int max) {
        try {
            int value = Integer.parseInt(field.getText().toString().trim());
            return Math.max(0, Math.min(max, value));
        } catch (RuntimeException invalid) {
            return 0;
        }
    }

    private String duration() { return s.minutes == 0 ? "不限时" : s.minutes + " 分钟"; }
}

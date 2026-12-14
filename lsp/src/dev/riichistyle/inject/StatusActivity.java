package dev.riichistyle.inject;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.InputStream;
import dev.riichistyle.manager.TablePolicy;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

/**
 * Status & guide screen matching the RiichiCityStyle-Android visual theme.
 */
public final class StatusActivity extends Activity {

    private static final int INK = 0xff153b34;
    private static final int MUTED = 0xff516b65;
    private static final int GREEN = 0xff116756;
    private static final int PALE = 0xffe3f2eb;
    private static final int PAPER = 0xfff4f5ef;

    private TextView gameStatusView;
    private TextView bridgeStatusView;
    private TextView payloadStatusView;
    private TextView modelStatusView;
    private boolean checkingModels;
    private static native String nativeSelfCheck();

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable surface(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }

    private <T extends View> T add(LinearLayout parent, T v, int top) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        p.topMargin = dp(top);
        parent.addView(v, p);
        return v;
    }

    private LinearLayout card(LinearLayout parent, int bg) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(17), dp(18), dp(18));
        box.setBackground(surface(bg, 20));
        return add(parent, box, 14);
    }

    private TextView text(LinearLayout parent, String value, int size, int color, int top, boolean strong) {
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setLineSpacing(dp(2), 1f);
        if (strong) v.setTypeface(Typeface.DEFAULT_BOLD);
        return add(parent, v, top);
    }

    private Button button(LinearLayout box, String title, boolean primary, final Runnable onClick) {
        Button b = new Button(this);
        b.setText(title);
        b.setAllCaps(false);
        b.setTextSize(15);
        b.setMinHeight(dp(48));
        b.setTextColor(primary ? Color.WHITE : GREEN);
        b.setPadding(dp(8), dp(10), dp(8), dp(10));
        b.setBackground(new RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x29126655),
                surface(primary ? GREEN : PALE, 13),
                null));
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onClick.run();
            }
        });
        return add(box, b, 10);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(PAPER);
        scroll.setFillViewport(true);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body, new ScrollView.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        body.setPadding(dp(18), dp(18), dp(18), dp(26));
        scroll.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public android.view.WindowInsets onApplyWindowInsets(View v, android.view.WindowInsets w) {
                v.setPadding(
                        w.getSystemWindowInsetLeft(),
                        w.getSystemWindowInsetTop(),
                        w.getSystemWindowInsetRight(),
                        w.getSystemWindowInsetBottom());
                return w;
            }
        });

        text(body, "RIICHI CITY STYLE    /    LSP INJECT", 12, GREEN, 6, true).setLetterSpacing(.11f);
        text(body, "一番街本机注入模块", 26, INK, 6, true);

        LinearLayout statusCard = card(body, INK);
        text(statusCard, "目标应用   ·   " + ModuleInfo.TARGET_PACKAGE, 13, 0xffb7dfcf, 0, true);
        gameStatusView = text(statusCard, "正在检查一番街安装状态…", 20, Color.WHITE, 6, true);
        bridgeStatusView = text(statusCard, "", 13, 0xffe2f7ed, 8, false);
        payloadStatusView = text(statusCard, "", 13, 0xffb7dfcf, 4, false);

        modelStatusView = text(statusCard, "", 13, 0xffe2f7ed, 6, false);
        text(statusCard, "游戏内原生装扮暂停。首页模型自检使用固定手牌。", 12, 0xffb7dfcf, 8, false);
        LinearLayout actionCard = card(body, Color.WHITE);
        text(actionCard, "手牌验证", 18, INK, 0, true);
        text(actionCard, "可直接试算自己的手牌。练习局的开关与画面校准在游戏内「助手」中。", 14, MUTED, 6, false);
        button(actionCard, "用我的手牌试算 · 只读", false, this::showTrial);
        text(actionCard, "快速操作", 18, INK, 0, true);
        button(actionCard, "启动麻雀一番街", true, new Runnable() {
            @Override
            public void run() {
                launchPackage(ModuleInfo.TARGET_PACKAGE);
            }
        });
        button(actionCard, "打开装扮管理（可选）", false, new Runnable() {
            @Override
            public void run() {
                launchPackage("dev.riichistyle.manager");
            }
        });
        button(actionCard, "刷新模块自检", false, new Runnable() {
            @Override
            public void run() {
                refreshStatus();
            }
        });

        LinearLayout guideCard = card(body, Color.WHITE);
        text(guideCard, "启用步骤（LSPosed / LSPatch）", 18, INK, 0, true);
        text(guideCard,
                "1. 在 LSPosed 管理器中启用「一番街本机注入」，勾选作用域「麻雀一番街」（com.riichicity.happywoods）；或使用 LSPatch 将本模块嵌入一番街 APK。\n" +
                "2. 强行停止并重新启动「麻雀一番街」。\n" +
                "3. 在允许的练习局点「助手」，选择人数，勾选需要的功能。轮到自己时使用「切牌快速校准」。\n" +
                "4. 先在「仅识别」中核对牌面和坐标，再单步核对已就绪项。不要在登录页校准。",
                14, MUTED, 8, false);

        text(body, "RiichiCityStyle Inject   ·   " + ModuleInfo.MODULE_VERSION, 12, MUTED, 20, false)
                .setGravity(Gravity.CENTER);
        setContentView(scroll);
        refreshStatus();
    }

    private void showTrial() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), 0, dp(20), dp(12));
        text(box, "前 13 张按万筒索字排序，摸牌放最后。用空格分开，赤五用 0，东南西北白发中用 1z 到 7z。只分析输入的手牌。", 14, MUTED, 4, false);
        android.widget.EditText hand = new android.widget.EditText(this);
        hand.setHint("1m 9m 1p 2p 3p 0p 6p 7p 1s 2s 3s 4z 5z 7z");
        hand.setMaxLines(4);
        hand.setTextColor(INK);
        hand.setHintTextColor(MUTED);
        hand.setSaveEnabled(false);
        add(box, hand, 10);
        TextView result = text(box, "", 15, GREEN, 8, true);
        result.setTextIsSelectable(true);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.WHITE);
        scroll.addView(box);
        android.app.AlertDialog dialog = new android.app.AlertDialog.Builder(this)
                .setTitle("我的手牌 · 本机试算").setView(scroll).setNegativeButton("关闭", null).create();
        Button[] buttons = new Button[2];
        final String path = getApplicationInfo().sourceDir;
        for (int i = 0; i < 2; i++) {
            final int count = 3 + i;
            buttons[i] = button(box, count == 3 ? "三麻试算" : "四麻试算", i == 0, () -> {
                String input = hand.getText().toString();
                for (Button b : buttons) b.setEnabled(false);
                hand.setEnabled(false);
                result.setText("正在试算…");
                new Thread(() -> {
                    String report = dev.riichistyle.manager.HandTrial.evaluate(new TablePolicy(path), count, input);
                    runOnUiThread(() -> {
                        if (!dialog.isShowing() || isFinishing() || isDestroyed()) return;
                        for (Button b : buttons) b.setEnabled(true);
                        hand.setEnabled(true);
                        result.setText(report);
                    });
                }, "hand-trial").start();
            });
        }
        dialog.show();
    }

    private void refreshStatus() {
        gameStatusView.setText(readGameVersion());
        payloadStatusView.setText(checkPayloadAsset());
        bridgeStatusView.setText(checkNativeBridge());
        if (checkingModels) return;
        checkingModels = true;
        modelStatusView.setText("正在检查三麻和四麻模型…");
        final String apk = getApplicationInfo().sourceDir;
        new Thread(() -> {
            TablePolicy policy = new TablePolicy(apk);
            String report = checkModel(policy, 3) + "\n" + checkModel(policy, 4);
            runOnUiThread(() -> {
                checkingModels = false;
                if (!isFinishing() && !isDestroyed()) modelStatusView.setText(report);
            });
        }, "model-self-test").start();
    }

    private static String checkModel(TablePolicy policy, int count) {
        String label = count == 3 ? "三麻" : "四麻";
        try {
            String[] hand = "1m 9m 1p 2p 3p 0p 6p 7p 1s 2s 3s 4z 5z 7z".split(" ");
            int index = policy.choose(count, hand);
            if (index != (count == 3 ? 13 : 11)) return label + "模型自检失败 · 样例结果异常";
            return label + "模型自检通过 · 示例切" + TablePolicy.tileName(hand[index]);
        } catch (Exception | LinkageError | OutOfMemoryError failure) {
            return label + "模型自检失败 · " + failure.getClass().getSimpleName();
        }
    }

    private String readGameVersion() {
        try {
            PackageInfo p = getPackageManager().getPackageInfo(ModuleInfo.TARGET_PACKAGE, 0);
            long code = Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
            return "已安装麻雀一番街  v" + p.versionName + " (" + code + ")";
        } catch (PackageManager.NameNotFoundException e) {
            return "未检测到麻雀一番街 (" + ModuleInfo.TARGET_PACKAGE + ")";
        }
    }

    private String checkPayloadAsset() {
        InputStream in = null;
        try {
            in = getAssets().open("local_cosmetics.lua");
            int total = 0;
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) total += n;
            return "装扮核心脚本：local_cosmetics.lua (v14 · " + total + " 字节)";
        } catch (Throwable t) {
            return "装扮核心脚本读取失败：" + t.getMessage();
        } finally {
            if (in != null) {
                try { in.close(); } catch (Throwable ignored) { }
            }
        }
    }

    private String checkNativeBridge() {
        try {
            System.loadLibrary("riichiinject");
            String check = nativeSelfCheck();
            return check != null && check.startsWith("ok|")
                    ? "原生库本机自检通过" : "原生库本机自检失败 · 样例异常";
        } catch (Throwable t) {
            return "原生注入桥自检异常：" + t.getClass().getSimpleName() + " - " + t.getMessage();
        }
    }

    private void launchPackage(String pkg) {
        try {
            Intent intent = getPackageManager().getLaunchIntentForPackage(pkg);
            if (intent != null) {
                startActivity(intent);
            }
        } catch (Throwable ignored) {
        }
    }
}

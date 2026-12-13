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
        text(statusCard, "目标应用   ·   " + ModuleEntry.TARGET_PACKAGE, 13, 0xffb7dfcf, 0, true);
        gameStatusView = text(statusCard, "正在检查一番街安装状态…", 20, Color.WHITE, 6, true);
        bridgeStatusView = text(statusCard, "", 13, 0xffe2f7ed, 8, false);
        payloadStatusView = text(statusCard, "", 13, 0xffb7dfcf, 4, false);

        LinearLayout actionCard = card(body, Color.WHITE);
        text(actionCard, "快速操作", 18, INK, 0, true);
        button(actionCard, "启动麻雀一番街", true, new Runnable() {
            @Override
            public void run() {
                launchPackage(ModuleEntry.TARGET_PACKAGE);
            }
        });
        button(actionCard, "打开一番街装扮管理", false, new Runnable() {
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
                "3. 进入游戏原有的角色、造型、背包与装扮方案页面即可直接选用全部角色、皮肤、牌背、桌布、立直棒、头像框与称号。\n" +
                "4. 本模块仅在内存解码层覆盖本机外观视图，不修改客户端安装包文件，不改动服务器抽卡/货币/契约进度。",
                14, MUTED, 8, false);

        text(body, "RiichiCityStyle Inject   ·   " + ModuleEntry.MODULE_VERSION, 12, MUTED, 20, false)
                .setGravity(Gravity.CENTER);
        setContentView(scroll);
        refreshStatus();
    }

    private void refreshStatus() {
        gameStatusView.setText(readGameVersion());
        payloadStatusView.setText(checkPayloadAsset());
        bridgeStatusView.setText(checkNativeBridge());
    }

    private String readGameVersion() {
        try {
            PackageInfo p = getPackageManager().getPackageInfo(ModuleEntry.TARGET_PACKAGE, 0);
            long code = Build.VERSION.SDK_INT >= 28 ? p.getLongVersionCode() : p.versionCode;
            return "已安装麻雀一番街  v" + p.versionName + " (" + code + ")";
        } catch (PackageManager.NameNotFoundException e) {
            return "未检测到麻雀一番街 (" + ModuleEntry.TARGET_PACKAGE + ")";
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
            String check = ModuleEntry.nativeSelfCheck();
            return "原生注入桥 (arm64-v8a) 自检通过：" + check;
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

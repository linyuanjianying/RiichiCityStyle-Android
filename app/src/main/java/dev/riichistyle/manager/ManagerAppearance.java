package dev.riichistyle.manager;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import java.util.Locale;

/** Per-screen snapshot of the language and theme selected in HubActivity. */
final class ManagerAppearance {
    final int lang, mode;
    final boolean dark;
    final int bg, card, ink, muted, accent, tint;

    ManagerAppearance(Context context) {
        SharedPreferences settings = context.getSharedPreferences("hub", Context.MODE_PRIVATE);
        Configuration config = context.getResources().getConfiguration();
        int language = settings.getInt("language", 0);
        lang = language == 0 ? systemLanguage(config.getLocales().get(0)) : language;
        mode = settings.getInt("mode", 0);
        dark = mode == 2 || (mode == 0 && (config.uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES);
        bg = dark ? 0xFF101A19 : 0xFFF3F5F0;
        card = dark ? 0xFF1C2B29 : 0xFFFFFFFF;
        ink = dark ? 0xFFE9F3EF : 0xFF162D29;
        muted = dark ? 0xFFADC4BD : 0xFF536963;
        accent = dark ? 0xFF95E4C8 : 0xFF096351;
        tint = dark ? 0xFF26473E : 0xFFE0F2E9;
    }

    private static int systemLanguage(Locale locale) {
        if ("ja".equals(locale.getLanguage())) return 4;
        if (!"zh".equals(locale.getLanguage())) return 3;
        String region = locale.getCountry();
        boolean traditional = "Hant".equals(locale.getScript()) || (locale.getScript().isEmpty()
                && ("HK".equals(region) || "TW".equals(region) || "MO".equals(region)));
        return traditional ? 2 : 1;
    }

    String t(String zh, String tw, String en, String ja) {
        switch (lang) {
            case 1: return zh;
            case 2: return tw;
            case 4: return ja;
            default: return en;
        }
    }

    // Both screens call this on a worker. A paused copy still belongs to its slot.
    String akagiStatus(Context context, int n) {
        String active = PolicyStore.status(context,n)
                .replace("内置",t("内置","內建","Built-in","内蔵"))
                .replace("自定义",t("自定义","自訂","Custom","カスタム"))
                .replace("模型不可读，请重新导入或重置",t("模型不可读，请重新导入或重置","模型無法讀取，請重新匯入或重設",
                        "Cannot read the model. Import it again or reset it.","モデルを読み込めません。再度読み込むか、リセットしてください。"));
        try {
            if (!PolicyStore.enabled(context,n,false) && PolicyStore.slot(context,n).isFile())
                active += t(" · 自定义已暂停"," · 自訂已暫停"," · Custom paused"," · カスタム停止中");
        } catch (java.io.IOException ignored) { /* status already indicates a read failure */ }
        return active;
    }
    String modelStatus(Context context, int n) {
        java.io.File dir = context.getNoBackupFilesDir();
        String mortal = MortalReview.status(dir,n)
                .replace("未启用",t("未启用","未啟用","Off","オフ"))
                .replace("模型不可读",t("模型不可读","模型無法讀取","Cannot read the model","モデルを読み込めません"));
        if (!PolicyStore.enabled(context,n,true) && MortalReview.slot(dir,n).isFile())
            mortal = t("已暂停","已暫停","Paused","一時停止中") + " · " + mortal;
        return akagiStatus(context,n) + "\nMortal · " + mortal;
    }

    /** Pass to Activity.setTheme before super.onCreate so native widgets use the same mode. */
    int theme() {
        return dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar;
    }

    void applyWindow(Activity activity) {
        Window window = activity.getWindow();
        window.setBackgroundDrawable(new ColorDrawable(bg));
        window.setStatusBarColor(bg);
        window.setNavigationBarColor(bg);
        View decor = window.getDecorView();
        if (Build.VERSION.SDK_INT >= 29) decor.setForceDarkAllowed(false);
        int lightBars = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        int flags = decor.getSystemUiVisibility();
        decor.setSystemUiVisibility(dark ? flags & ~lightBars : flags | lightBars);
    }

    AlertDialog.Builder dialog(Context context) {
        return new AlertDialog.Builder(context, dark ? android.R.style.Theme_Material_Dialog_Alert
                : android.R.style.Theme_Material_Light_Dialog_Alert);
    }
}

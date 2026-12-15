package dev.riichistyle.inject;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * Small read-only, touch-through HUD for the recommended discard and tenpai
 * hand value. Mirrors the MajSoul assistant's fixed recommendation panel.
 */
final class ScoreHud {
    private final Context context;
    private final FrameLayout layer;
    private final TextView text;
    private String signature = "";

    ScoreHud(Context context, FrameLayout overlay) {
        this.context = context;
        layer = new FrameLayout(context);
        layer.setClickable(false);
        layer.setFocusable(false);
        layer.setWillNotDraw(true);
        layer.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        layer.setVisibility(View.GONE);

        text = new TextView(context);
        text.setTextSize(11f);
        text.setTextColor(0xFFF5F7FC);
        text.setLineSpacing(dp(1), 1f);
        text.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        text.setGravity(Gravity.START);
        text.setClickable(false);
        text.setFocusable(false);
        text.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xCC141D2E);
        background.setCornerRadius(dp(10));
        background.setStroke(Math.max(1, dp(1)), 0x9976654F);
        text.setBackground(background);
        text.setPadding(dp(9), dp(7), dp(9), dp(7));
        text.setMaxWidth(Math.max(dp(170), Math.min(dp(320), context.getResources()
                .getDisplayMetrics().widthPixels / 3)));

        layer.addView(text, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        lp.leftMargin = dp(12);
        lp.topMargin = dp(12);
        overlay.addView(layer, lp);
    }

    private int dp(int value) {
        return Math.round(context.getResources().getDisplayMetrics().density * value);
    }

    void update(String sig, String content) {
        if (content == null || content.isEmpty()) { hide(); return; }
        if (layer.getVisibility() == View.VISIBLE && sig.equals(signature)
                && content.equals(String.valueOf(text.getText()))) return;
        signature = sig;
        text.setText(content);
        layer.setVisibility(View.VISIBLE);
    }

    void hide() {
        if (layer.getVisibility() == View.GONE && signature.isEmpty()) return;
        signature = "";
        text.setText("");
        layer.setVisibility(View.GONE);
    }
}

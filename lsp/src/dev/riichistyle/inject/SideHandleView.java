package dev.riichistyle.inject;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.View;

/**
 * Edge grip copied from the MajSoul assistant: a slim 16x64dp grip drawn inside
 * a 48x80dp touch target. The whole touch target is excluded from system edge
 * gestures, a tap opens the drawer immediately and a plain press-drag moves it
 * to either edge without any long-press delay.
 */
final class SideHandleView extends View {
    static final int WIDTH_DP = 16;
    static final int VISIBLE_DP = 64;
    static final int TOUCH_DP = 80;
    static final int TOUCH_WIDTH_DP = 48;

    /** MajSoul assistant handle palette. */
    private static final int PANEL_BG = 0xFF302A40;
    private static final int PANEL_STROKE = 0xFF76654F;
    private static final int ICON_GOLD = 0xFFF6AD35;
    private static final int STATE_AMBER = 0xFFE2A93B;

    private final GradientDrawable body;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path chevron = new Path();
    private boolean dockRight;
    /** Skip only the artwork; the 48x80dp touch target and gesture exclusion stay. */
    private boolean concealed;
    private int stateColor = STATE_AMBER;

    SideHandleView(Context context) {
        super(context);
        body = round(context, 10, PANEL_BG, PANEL_STROKE, 1);
        setClickable(true);
        setFocusable(true);
        setContentDescription("一番街助手");
        applyGestureExclusion(context);
    }

    private static int dp(Context context, float value) {
        float d = context.getResources().getDisplayMetrics().density;
        return Math.round(value * (d <= 0f ? 1f : d));
    }

    private static GradientDrawable round(Context context, float radiusDp, int fill,
                                          int stroke, float strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(context, radiusDp));
        d.setColor(fill);
        if (strokeDp > 0) d.setStroke(Math.max(1, dp(context, strokeDp)), stroke);
        return d;
    }

    private void applyGestureExclusion(Context context) {
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                setSystemGestureExclusionRects(java.util.Collections.singletonList(
                        new Rect(0, 0, Math.max(1, dp(context, TOUCH_WIDTH_DP)),
                                Math.max(1, dp(context, TOUCH_DP)))));
            } catch (RuntimeException ignored) { }
        }
    }

    void setDockRight(boolean value) {
        if (dockRight == value) return;
        dockRight = value;
        invalidate();
    }

    boolean dockRight() { return dockRight; }

    void setConcealed(boolean value) {
        if (concealed == value) return;
        concealed = value;
        invalidate();
    }

    boolean concealed() { return concealed; }

    void setStateColor(int color) {
        if (stateColor == color) return;
        stateColor = color;
        invalidate();
    }

    int stateColor() { return stateColor; }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(resolveSize(dp(getContext(), TOUCH_WIDTH_DP), widthSpec),
                resolveSize(dp(getContext(), TOUCH_DP), heightSpec));
    }

    @Override protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        if (Build.VERSION.SDK_INT >= 29) {
            try {
                setSystemGestureExclusionRects(java.util.Collections.singletonList(
                        new Rect(0, 0, Math.max(1, w), Math.max(1, h))));
            } catch (RuntimeException ignored) { }
        }
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (concealed) return;
        int width = getWidth(), height = getHeight();
        if (width <= 0 || height <= 0) return;
        Context context = getContext();
        int gripWidth = Math.min(width, dp(context, WIDTH_DP));
        int gripHeight = Math.min(height, dp(context, VISIBLE_DP));
        int top = (height - gripHeight) / 2;
        int x = dockRight ? width - gripWidth : 0;
        int hidden = dp(context, 12);
        body.setBounds(dockRight ? x : -hidden, top,
                dockRight ? width + hidden : gripWidth, top + gripHeight);
        body.draw(canvas);

        float cx = x + gripWidth / 2f;
        float cy = top + gripHeight / 2f;
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(stateColor);
        canvas.drawCircle(cx, cy - dp(context, 12), dp(context, 3), paint);

        float half = dp(context, 4);
        float direction = dockRight ? -1f : 1f;
        float y = cy + dp(context, 9);
        chevron.reset();
        chevron.moveTo(cx - direction * half / 2f, y - half);
        chevron.lineTo(cx + direction * half / 2f, y);
        chevron.lineTo(cx - direction * half / 2f, y + half);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(context, 1.8f));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(ICON_GOLD);
        canvas.drawPath(chevron, paint);
    }

    @Override public void setPressed(boolean pressed) {
        super.setPressed(pressed);
        setAlpha(pressed ? .7f : 1f);
    }
}

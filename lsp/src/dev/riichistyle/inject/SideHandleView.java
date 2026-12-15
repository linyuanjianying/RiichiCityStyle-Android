package dev.riichistyle.inject;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * 雀魂助手风格的左右边缘把手：贴着屏幕左/右边缘的竖向半圆拨片，
 * 中间三道握持纹。它只作为打开菜单的开关，不显示任何状态文字。
 */
final class SideHandleView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean dockRight;

    SideHandleView(Context context) {
        super(context);
        setClickable(true);
        setFocusable(true);
        setContentDescription("一番街助手");
    }

    void setDockRight(boolean value) {
        if (dockRight == value) return;
        dockRight = value;
        invalidate();
    }

    boolean dockRight() { return dockRight; }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth(), h = getHeight();
        if (w <= 0f || h <= 0f) return;
        float dense = getResources().getDisplayMetrics().density;
        float r = Math.min(w * 0.92f, h * 0.30f);
        Path body = new Path();
        if (dockRight) {
            body.moveTo(w, 0f);
            body.lineTo(r, 0f);
            body.quadTo(0f, 0f, 0f, r);
            body.lineTo(0f, h - r);
            body.quadTo(0f, h, r, h);
            body.lineTo(w, h);
        } else {
            body.moveTo(0f, 0f);
            body.lineTo(w - r, 0f);
            body.quadTo(w, 0f, w, r);
            body.lineTo(w, h - r);
            body.quadTo(w, h, w - r, h);
            body.lineTo(0f, h);
        }
        body.close();

        // soft drop shadow on the inner side
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(0x40071322);
        canvas.save();
        canvas.translate(dockRight ? -dense : dense, dense * 1.2f);
        canvas.drawPath(body, paint);
        canvas.restore();

        paint.setShader(new LinearGradient(dockRight ? w : 0f, 0f, dockRight ? 0f : w, 0f,
                0xFF263850, 0xFF182437, Shader.TileMode.CLAMP));
        canvas.drawPath(body, paint);
        paint.setShader(null);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, dense));
        paint.setColor(0xFFB99660);
        canvas.drawPath(body, paint);

        // three grip bars, 雀魂 style handle ribs
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFE8BF79);
        float barW = Math.max(dense * 1.5f, w * 0.30f);
        float barH = Math.max(1.5f, dense * 1.9f);
        float gap = h * 0.105f;
        float centerX = dockRight ? w * 0.56f : w * 0.44f;
        float cy = h * 0.5f;
        for (int i = -1; i <= 1; i++) {
            float top = cy + i * gap - barH * 0.5f;
            canvas.drawRoundRect(new RectF(centerX - barW * 0.5f, top, centerX + barW * 0.5f, top + barH),
                    barH * 0.5f, barH * 0.5f, paint);
        }
    }
}

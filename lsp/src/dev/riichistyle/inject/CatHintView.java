package dev.riichistyle.inject;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

/**
 * Cat-crest hint chip ported from the 雀魂 assistant (猫头素材.zip geometry,
 * viewBox 0 0 70 50). Gold for rank 0, navy for rank 1, cyan otherwise.
 */
final class CatHintView extends View {
    private static final Path FACE = new Path();
    static {
        FACE.moveTo(7f, 43f);
        FACE.cubicTo(3f, 39f, 3f, 32f, 6f, 25f);
        FACE.lineTo(9f, 18f); FACE.lineTo(12f, 8f);
        FACE.quadTo(14f, 3f, 18f, 7f); FACE.lineTo(24f, 14f);
        FACE.cubicTo(31f, 11f, 40f, 11f, 47f, 14f);
        FACE.lineTo(54f, 7f); FACE.quadTo(58f, 3f, 61f, 8f); FACE.lineTo(65f, 18f);
        FACE.cubicTo(69f, 24f, 71f, 32f, 68f, 39f);
        FACE.cubicTo(65f, 46f, 58f, 49f, 49f, 50f);
        FACE.lineTo(22f, 50f); FACE.cubicTo(15f, 50f, 10f, 48f, 7f, 43f);
        FACE.close();
    }

    static int paletteIndex(int rank, boolean hasWeight) {
        return !hasWeight ? 2 : Math.max(0, Math.min(2, rank));
    }

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private String action = "";
    private String percent = "";
    private int palette = 2;

    CatHintView(Context context) {
        super(context);
        textPaint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.NORMAL));
        textPaint.setTextAlign(Paint.Align.CENTER);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    CatHintView bind(String action, String percent, int rank, boolean hasWeight) {
        this.action = action == null ? "" : action;
        this.percent = percent == null ? "" : percent;
        this.palette = paletteIndex(rank, hasWeight);
        setContentDescription((this.action + " " + this.percent).trim());
        invalidate();
        return this;
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        float density = getResources().getDisplayMetrics().density;
        textPaint.setTextSize(10f * getResources().getDisplayMetrics().scaledDensity);
        int naturalWidth = Math.round(42f * density);
        setMeasuredDimension(resolveSize(naturalWidth, widthMeasureSpec),
                resolveSize(Math.round(35f * density), heightMeasureSpec));
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float crestInset = w * 0.20f;
        float h = getHeight() - crestInset;
        if (w <= 0f || h <= 0f) return;
        canvas.save();
        canvas.translate(0f, crestInset);
        boolean gold = palette == 0;
        int top = gold ? 0xFFFFE47A : 0xFF58AEEE;
        int bottom = gold ? 0xFFFFD258 : 0xFF2F79BD;
        int edge = gold ? 0xFFFFFBE4 : 0xFF9AD8FF;
        float crestW = w * 0.66f;
        float crestScale = crestW / 76f;
        float crestH = crestScale * 56f;
        float chipTop = h * 0.38f;
        float crestTop = chipTop - crestH + 2f;

        RectF rect = new RectF(1f, chipTop, w - 1f, h - 1f);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        paint.setColor(0x500B1726);
        canvas.drawRoundRect(new RectF(2f, chipTop + h * .045f, w - 2f, h - .5f), h * .10f, h * .10f, paint);
        paint.setColor(gold ? 0xFFAA7425 : 0xFF20517D);
        canvas.drawRoundRect(rect, h * .10f, h * .10f, paint);
        RectF front = new RectF(rect.left, rect.top, rect.right, rect.bottom - h * .045f);
        paint.setShader(new LinearGradient(0f, chipTop, 0f, h,
                new int[]{top, gold ? 0xFFFFD969 : 0xFF4598D6, bottom},
                new float[]{0f, .45f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawRoundRect(front, h * 0.10f, h * 0.10f, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(1f);
        paint.setColor(edge);
        canvas.drawRoundRect(rect, h * 0.10f, h * 0.10f, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f, h * .018f));
        paint.setColor(gold ? 0xBFFFFFF0 : 0x99D8F2FF);
        canvas.drawLine(w * .11f, chipTop + 2f, w * .65f, chipTop + 2f, paint);
        paint.setStyle(Paint.Style.FILL);

        canvas.save();
        float crestLeft = w - crestW - w * 0.025f;
        if (gold) {
            float pulse = (float) (0.5 + 0.5 * Math.sin(SystemClock.uptimeMillis() * Math.PI * 2.0 / 2100.0));
            float cx = crestLeft + crestW / 2f;
            float cy = crestTop + crestH * 0.60f;
            float radius = crestW * 0.80f;
            paint.setStyle(Paint.Style.FILL);
            paint.setShader(new RadialGradient(cx, cy, radius,
                    new int[]{Color.argb((int) (150 + 70 * pulse), 255, 255, 224),
                            Color.argb((int) (80 + 65 * pulse), 255, 192, 54), Color.TRANSPARENT},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, radius, paint);
            paint.setShader(null);
        }
        canvas.translate(crestLeft, crestTop);
        canvas.scale(crestScale, crestScale);
        canvas.translate(3f, 3f);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(palette == 0 ? 0xFFF2A52D : palette == 1 ? 0xFF3E568B : 0xFF53B6E2);
        int faceColor = paint.getColor();
        canvas.save();
        canvas.translate(0f, 2.8f);
        paint.setColor(gold ? 0xFF9B651F : 0xFF203B60);
        canvas.drawPath(FACE, paint);
        canvas.restore();
        paint.setShader(new LinearGradient(0f, 6f, 0f, 50f,
                new int[]{gold ? 0xFFFFD976 : palette == 1 ? 0xFF7195C3 : 0xFF93E2FA, faceColor,
                        gold ? 0xFFCF8527 : palette == 1 ? 0xFF2D416F : 0xFF3895C4},
                new float[]{0f, .52f, 1f}, Shader.TileMode.CLAMP));
        canvas.drawPath(FACE, paint);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(gold ? 5f : 2.5f);
        paint.setColor(gold ? 0xFFFFFDF3 : palette == 1 ? 0xFF75ACD5 : 0xFF8EDCFA);
        canvas.drawPath(FACE, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(26f, 30f, 5.5f, paint);
        canvas.drawCircle(49f, 30f, 5.5f, paint);
        canvas.restore();

        textPaint.setColor(gold ? 0xFF2B2C2E : 0xFFF4FBFF);
        String label = percent == null || percent.isEmpty() ? action : action + " " + percent;
        float bodyHeight = Math.max(1f, h - chipTop - 2f);
        textPaint.setTextSize(bodyHeight * 0.80f);
        float labelWidth = textPaint.measureText(label);
        float availableWidth = Math.max(1f, w - 8f);
        if (labelWidth > availableWidth) textPaint.setTextSize(textPaint.getTextSize() * availableWidth / labelWidth);
        float baselineOffset = -(textPaint.ascent() + textPaint.descent()) / 2f;
        canvas.drawText(label, w / 2f, chipTop + bodyHeight * 0.5f + baselineOffset, textPaint);
        canvas.restore();
        if (gold && isAttachedToWindow() && getWindowVisibility() == VISIBLE) postInvalidateDelayed(40L);
    }
}

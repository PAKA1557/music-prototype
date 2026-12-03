package com.oneuibook.prism;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Shader;
import android.view.View;

import java.util.List;

/** The Recap story's own drawings in the album-art look: a cover filling the top, the hours, the months. */
final class RecapViews {
    private RecapViews() {}

    static final int TEXT = 0xFFFFFFFF, SOFT = 0xD1FFFFFF;   // main text, and details at 82 %

    /**
     * A cover filling the top of the screen and fading into the page below, slowly pushing in (Ken Burns).
     */
    static final class FadeArt extends View {
        private Bitmap bmp;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint fade = new Paint();
        private final Matrix mx = new Matrix();
        private final long born = android.os.SystemClock.uptimeMillis();
        private final boolean round;
        /** Frozen clock for test screenshots (-1: live). */
        long at = -1;

        FadeArt(Context c, String url, boolean round) {
            super(c);
            this.round = round;
            fade.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
            setLayerType(LAYER_TYPE_HARDWARE, null);
            Img.load(url, 640, b -> { bmp = b; invalidate(); });
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (bmp == null || w <= 0 || h <= 0) return;
            long t = at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born;
            float k = Math.min(1f, t / 16000f);
            // artist photos are mostly faces in the middle: keep the upper part in view
            float s = Math.max(w / bmp.getWidth(), h / bmp.getHeight()) * (1.04f + 0.12f * k);
            float bw = bmp.getWidth() * s, bh = bmp.getHeight() * s;
            mx.setScale(s, s);
            mx.postTranslate((w - bw) / 2f - w * 0.02f * k, (h - bh) * (round ? 0.3f : 0.5f) + h * 0.015f * k);
            int save = cv.saveLayer(0, 0, w, h, null);
            cv.drawBitmap(bmp, mx, p);
            fade.setShader(new LinearGradient(0, h * 0.5f, 0, h, 0xFF000000, 0x00000000, Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, w, h, fade);
            cv.restoreToCount(save);
            if (at < 0 && t < 16000) postInvalidateDelayed(33);
        }
    }

    /** Listening across the 24 hours: thin bars, the busiest hour white, the rest faint; they rise in from the left. */
    static final class Hours extends View {
        private final long[] ms;
        private final int peak;
        private final String[] axis;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        Hours(Context c, long[] hourMs, int peak, String[] axisLabels) {
            super(c);
            ms = hourMs;
            this.peak = peak;
            axis = axisLabels;
            p.setTextSize(Ui.dpf(11));
            p.setTypeface(Ui.medium);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight() - Ui.dpf(20);
            if (w <= 0 || h <= 0) return;
            long max = 1;
            for (long v : ms) max = Math.max(max, v);
            long t = at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born;
            float gap = Ui.dpf(3), bw = (w - gap * 23) / 24f, r = Math.min(Ui.dpf(2), bw / 2);
            for (int i = 0; i < 24; i++) {
                float grow = Math.max(0f, Math.min(1f, (t - 150 - i * 30) / 500f));
                grow = 1 - (1 - grow) * (1 - grow);
                float bh = Math.max(Ui.dpf(3), h * (0.06f + 0.94f * ms[i] / (float) max)) * grow;
                float x = i * (bw + gap);
                p.setColor(i == peak ? TEXT : 0x59FFFFFF);
                cv.drawRoundRect(x, h - bh, x + bw, h, r, r, p);
            }
            p.setColor(SOFT);
            for (int k = 0; k < axis.length; k++) {
                int hour = k * 6 == 24 ? 23 : k * 6;
                float x = hour * (bw + gap);
                float tw = p.measureText(axis[k]);
                cv.drawText(axis[k], Math.min(w - tw, x), getHeight() - Ui.dpf(4), p);
            }
            if (at < 0 && t < 1500) postInvalidateOnAnimation();
        }
    }

    /**
     * The period in order: a thin line down the left, a dot per step, then the step's label, its picture and its
     * name (each month's top artist, or for one month its top songs).
     */
    static android.widget.LinearLayout timeline(Context c, List<String[]> rows, boolean round) {
        android.widget.LinearLayout l = new android.widget.LinearLayout(c) {
            private final Paint lp = new Paint(Paint.ANTI_ALIAS_FLAG);
            { setWillNotDraw(false); }
            @Override protected void onDraw(Canvas cv) {
                if (getChildCount() < 2) return;
                View a = getChildAt(0), b = getChildAt(getChildCount() - 1);
                float x = Ui.dpf(5.5f);
                lp.setColor(0x59FFFFFF);
                lp.setStrokeWidth(Ui.dpf(1));
                cv.drawLine(x, a.getTop() + a.getHeight() / 2f, x, b.getTop() + b.getHeight() / 2f, lp);
            }
        };
        l.setOrientation(android.widget.LinearLayout.VERTICAL);
        for (int i = 0; i < rows.size(); i++) {
            String[] r = rows.get(i);   // label, name, art
            android.widget.LinearLayout row = new android.widget.LinearLayout(c);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(0, Ui.dp(7), 0, Ui.dp(7));
            View dot = new View(c);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            g.setColor(TEXT);
            g.setStroke(Ui.dp(3), 0x33FFFFFF);
            dot.setBackground(g);
            row.addView(dot, new android.widget.LinearLayout.LayoutParams(Ui.dp(11), Ui.dp(11)));
            android.widget.TextView k = Ui.text(c, r[0], 13f, Ui.medium, SOFT);
            k.setMinWidth(Ui.dp(52));
            k.setPadding(Ui.dp(12), 0, 0, 0);
            row.addView(k);
            Img.ArtView a = new Img.ArtView(c, round ? 22 : 6);
            a.circle = round;
            a.setUrl(r[2]);
            row.addView(a, new android.widget.LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));
            android.widget.TextView n = Ui.text(c, r[1], 16f, Ui.semibold, TEXT);
            n.setPadding(Ui.dp(12), 0, 0, 0);
            row.addView(n, new android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            l.addView(row);
            row.setAlpha(0f);
            row.setTranslationY(Ui.dpf(12));
            row.animate().alpha(1f).translationY(0).setStartDelay(700 + i * 180L).setDuration(420).setInterpolator(Ui.DECEL).start();
        }
        return l;
    }

    /** A hairline under a row, as in a settings list. */
    static android.graphics.drawable.Drawable hairline() {
        android.graphics.drawable.ShapeDrawable line = new android.graphics.drawable.ShapeDrawable();
        line.getPaint().setColor(0x38FFFFFF);
        android.graphics.drawable.LayerDrawable d = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{line});
        d.setLayerGravity(0, android.view.Gravity.BOTTOM | android.view.Gravity.FILL_HORIZONTAL);
        d.setLayerHeight(0, Math.max(1, Ui.dp(1) / 2));
        return d;
    }
}

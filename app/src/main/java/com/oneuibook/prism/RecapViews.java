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

    /** A light of the page's own colours (0: the main one, 1: the second), for charts: text stays white, data takes colour. */
    static int tint(int k) {
        int c = RecapAura.live[k];
        float[] hsv = new float[3];
        android.graphics.Color.colorToHSV(c, hsv);
        hsv[1] = Math.min(1f, hsv[1] * 0.9f);
        hsv[2] = Math.max(0.92f, hsv[2]);
        return android.graphics.Color.HSVToColor(hsv);
    }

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

    /**
     * Listening across a row of slots (the 24 hours, or the days of the period): thin bars, the busiest white, the rest
     * faint; they rise in from the left. Axis labels are spread evenly under them.
     */
    static final class Hours extends View {
        private final long[] ms;
        private final int peak;
        private final String[] axis;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        Hours(Context c, long[] values, int peak, String[] axisLabels) {
            super(c);
            ms = values;
            this.peak = peak;
            axis = axisLabels;
            p.setTextSize(Ui.dpf(11));
            p.setTypeface(Ui.medium);
        }

        @Override protected void onDraw(Canvas cv) {
            int n = ms.length;
            float w = getWidth(), h = getHeight() - Ui.dpf(20);
            if (w <= 0 || h <= 0 || n == 0) return;
            long max = 1;
            for (long v : ms) max = Math.max(max, v);
            long t = at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born;
            float gap = n > 40 ? Ui.dpf(1) : n > 24 ? Ui.dpf(2) : Ui.dpf(3);
            float bw = Math.max(Ui.dpf(1), (w - gap * (n - 1)) / n), r = Math.min(Ui.dpf(2), bw / 2);
            float step = Math.min(30f, 720f / n);
            for (int i = 0; i < n; i++) {
                float grow = Math.max(0f, Math.min(1f, (t - 150 - i * step) / 500f));
                grow = 1 - (1 - grow) * (1 - grow);
                float bh = Math.max(Ui.dpf(3), h * (0.06f + 0.94f * ms[i] / (float) max)) * grow;
                float x = i * (bw + gap);
                p.setColor(i == peak ? tint(0) : Ui.alpha(tint(1), 0.42f));
                cv.drawRoundRect(x, h - bh, x + bw, h, r, r, p);
            }
            p.setColor(SOFT);
            for (int k = 0; k < axis.length; k++) {
                int at = n == 24 ? (k * 6 == 24 ? 23 : k * 6) : Math.round(k * (n - 1) / (float) Math.max(1, axis.length - 1));
                float x = at * (bw + gap);
                float tw = p.measureText(axis[k]);
                cv.drawText(axis[k], Math.max(0, Math.min(w - tw, x)), getHeight() - Ui.dpf(4), p);
            }
            if (this.at < 0 && t < 2600) postInvalidateOnAnimation();   // also follows the colours blending in
        }
    }

    /**
     * One month as a calendar of dots: days with listening light up, the longest run of days in a row white, lighting
     * up one day after another.
     */
    static final class Calendar extends View {
        private final int lead, days;
        private final boolean[] on, run;
        private final String[] heads;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        /** {@code lead}: empty places before the 1st (0 = it is a Monday). */
        Calendar(Context c, int lead, boolean[] on, boolean[] run, String[] weekdayHeads) {
            super(c);
            this.lead = lead;
            this.on = on;
            this.run = run;
            days = on.length;
            heads = weekdayHeads;
            p.setTextSize(Ui.dpf(11));
            p.setTypeface(Ui.medium);
            p.setTextAlign(Paint.Align.CENTER);
        }

        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws);
            int want = Math.round(Ui.dpf(22) + w / 7f * rows(lead, days));
            int h = MeasureSpec.getMode(hs) == MeasureSpec.UNSPECIFIED ? want : Math.min(want, MeasureSpec.getSize(hs));
            setMeasuredDimension(w, h);
        }

        /** Rows the month needs (for the view's height). */
        static int rows(int lead, int days) { return (lead + days + 6) / 7; }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth();
            if (w <= 0) return;
            long t = at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born;
            float head = Ui.dpf(22);
            float cell = Math.min(w / 7f, (getHeight() - head) / rows(lead, days)), d = Math.min(cell * 0.72f, Ui.dpf(30));
            float x0 = (w - cell * 7) / 2f;
            p.setColor(SOFT);
            for (int i = 0; i < 7; i++) cv.drawText(heads[i], x0 + cell * (i + 0.5f), Ui.dpf(13), p);
            for (int i = 0; i < days; i++) {
                int k = lead + i;
                float x = x0 + cell * (k % 7 + 0.5f), y = head + cell * (k / 7 + 0.5f);
                float lit = Math.max(0f, Math.min(1f, (t - 300 - i * 28) / 260f));
                p.setColor(0x24FFFFFF);
                cv.drawCircle(x, y, d / 2, p);
                if (on[i] || run[i]) {
                    p.setColor(Ui.alpha(run[i] ? tint(0) : Ui.alpha(tint(1), 0.5f), lit));
                    cv.drawCircle(x, y, d / 2 * (0.6f + 0.4f * lit), p);
                }
            }
            if (at < 0 && t < Math.max(2600, 300 + days * 28 + 400)) postInvalidateOnAnimation();
        }
    }

    /** A few covers in a grid, falling into place one after another, the lower rows fading out. */
    static android.widget.LinearLayout mosaic(Context c, List<String> urls, int cols) {
        android.widget.LinearLayout g = new android.widget.LinearLayout(c);
        g.setOrientation(android.widget.LinearLayout.VERTICAL);
        int rows = (urls.size() + cols - 1) / cols;
        for (int r = 0; r < rows; r++) {
            android.widget.LinearLayout row = new android.widget.LinearLayout(c);
            for (int k = 0; k < cols; k++) {
                int i = r * cols + k;
                android.widget.FrameLayout cellF = new android.widget.FrameLayout(c);
                android.widget.LinearLayout.LayoutParams cl = new android.widget.LinearLayout.LayoutParams(0, android.view.ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (k > 0) cl.leftMargin = Ui.dp(8);
                row.addView(cellF, cl);
                if (i >= urls.size()) continue;
                Img.ArtView a = new Img.ArtView(c, 6) {
                    @Override protected void onMeasure(int ws, int hs) { super.onMeasure(ws, ws); }
                };
                a.setUrl(urls.get(i));
                a.setElevation(Ui.dpf(6));
                cellF.addView(a, new android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT));
                float fade = rows <= 1 ? 1f : 1f - 0.6f * r / (rows - 1f);
                a.setAlpha(0f);
                a.setTranslationY(-Ui.dpf(18));
                a.animate().alpha(fade).translationY(0).setStartDelay(500 + i * 90L).setDuration(460).setInterpolator(Ui.DECEL).start();
            }
            android.widget.LinearLayout.LayoutParams rl = new android.widget.LinearLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            if (r > 0) rl.topMargin = Ui.dp(8);
            g.addView(row, rl);
        }
        return g;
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
            row.setPadding(0, Ui.dp(10), 0, Ui.dp(10));
            View dot = new View(c);
            android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            g.setColor(tint(0));
            g.setStroke(Ui.dp(3), 0x33FFFFFF);
            dot.setBackground(g);
            row.addView(dot, new android.widget.LinearLayout.LayoutParams(Ui.dp(11), Ui.dp(11)));
            android.widget.TextView k = Ui.text(c, r[0], 13f, Ui.medium, SOFT);
            k.setMinWidth(Ui.dp(52));
            k.setPadding(Ui.dp(12), 0, 0, 0);
            row.addView(k);
            Img.ArtView a = new Img.ArtView(c, round ? 28 : 7);
            a.circle = round;
            a.setUrl(r[2]);
            row.addView(a, new android.widget.LinearLayout.LayoutParams(Ui.dp(56), Ui.dp(56)));
            android.widget.TextView n = Ui.text(c, r[1], 18f, Ui.semibold, TEXT);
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

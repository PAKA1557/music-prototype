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
            setLayerType(LAYER_TYPE_SOFTWARE, null);   // for the glow round the run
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
                p.setColor(0x1AFFFFFF);
                cv.drawCircle(x, y, d / 2, p);
                if (on[i] || run[i]) {
                    if (run[i]) p.setShadowLayer(Ui.dpf(7), 0, 0, Ui.alpha(0xFFFFFFFF, 0.7f * lit));
                    p.setColor(Ui.alpha(run[i] ? 0xFFFFFFFF : 0x66FFFFFF, lit));
                    cv.drawCircle(x, y, d / 2 * (run[i] ? 0.55f + 0.2f * lit : 0.45f), p);
                    p.clearShadowLayer();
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
            android.widget.TextView k = Ui.text(c, r[0], 13f, light(), SOFT);
            k.setMinWidth(Ui.dp(52));
            k.setPadding(Ui.dp(12), 0, 0, 0);
            row.addView(k);
            Img.ArtView a = new Img.ArtView(c, round ? 34 : 8);
            a.circle = round;
            a.setUrl(r[2]);
            row.addView(a, new android.widget.LinearLayout.LayoutParams(Ui.dp(68), Ui.dp(68)));
            android.widget.TextView n = Ui.text(c, r[1], 20f, Ui.bold, TEXT);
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

    // ------------------------------------------------------------------ the story's look: covers, glass, light lines

    /** Small detail text: light weight. */
    static android.graphics.Typeface light() { return android.graphics.Typeface.create(Ui.regular, 300, false); }

    /** Frosted glass for cards: white at about 10 %, a faint rim. */
    static android.graphics.drawable.Drawable glass(float radiusDp) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Ui.dpf(radiusDp));
        g.setColor(0x1AFFFFFF);
        g.setStroke(Math.max(1, Ui.dp(1)), 0x2EFFFFFF);
        return g;
    }

    /** A soft light of the page's colour, breathing slowly, behind a cover. */
    static final class Halo extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        Halo(Context c) { super(c); }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            long t = at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born;
            float in = Math.min(1f, t / 1200f);
            float breathe = 1f + 0.04f * (float) Math.sin(t / 1800.0);
            float r = Math.min(w, h) / 2f * breathe;
            int col = tint(0) & 0xFFFFFF;
            int[] cs = {(Math.round(150 * in) << 24) | col, (Math.round(70 * in) << 24) | col, col};
            p.setShader(new android.graphics.RadialGradient(w / 2, h / 2, r, cs, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
            cv.drawCircle(w / 2, h / 2, r, p);
            p.setShader(null);
            if (at < 0) postInvalidateOnAnimation();
        }
    }

    /**
     * The page's cover as its only subject: a light of its colour behind it, a deep soft shadow under it; it comes into
     * focus as it appears and then very slowly comes closer. Round for an artist.
     */
    static android.widget.FrameLayout coverHero(Context c, String url, boolean round, float widthShare) {
        android.widget.FrameLayout f = new android.widget.FrameLayout(c);
        f.setClipChildren(false);
        int size = Math.round(Math.min(Ui.screenW > 0 ? Ui.screenW : Ui.dp(393), Ui.dp(520)) * widthShare);
        Halo halo = new Halo(c);
        f.addView(halo, new android.widget.FrameLayout.LayoutParams(Math.round(size * 1.7f), Math.round(size * 1.5f), android.view.Gravity.CENTER));
        Img.ArtView a = new Img.ArtView(c, round ? 0 : 10);
        a.circle = round;
        a.setUrl(url);
        a.setElevation(Ui.dpf(30));
        android.graphics.drawable.GradientDrawable o = new android.graphics.drawable.GradientDrawable();
        o.setShape(round ? android.graphics.drawable.GradientDrawable.OVAL : android.graphics.drawable.GradientDrawable.RECTANGLE);
        o.setCornerRadius(Ui.dpf(10));
        o.setColor(0x33000000);
        a.setBackground(o);
        a.setOutlineProvider(android.view.ViewOutlineProvider.BACKGROUND);
        f.addView(a, new android.widget.FrameLayout.LayoutParams(size, size, android.view.Gravity.CENTER));
        f.setMinimumHeight(Math.round(size * 1.12f));
        a.setScaleX(0.94f); a.setScaleY(0.94f);
        a.animate().scaleX(1f).scaleY(1f).setStartDelay(200).setDuration(900).setInterpolator(Ui.DECEL)
                .withEndAction(() -> a.animate().scaleX(1.04f).scaleY(1.04f).setStartDelay(0).setDuration(14000).setInterpolator(null).start()).start();
        return f;
    }

    /** Fades a view in while its blur clears, so it comes into focus. */
    static void focusIn(View v, long delay, long ms) {
        v.setAlpha(0f);
        android.animation.ValueAnimator a = android.animation.ValueAnimator.ofFloat(0f, 1f);
        a.setStartDelay(delay);
        a.setDuration(ms);
        a.setInterpolator(Ui.DECEL);
        a.addUpdateListener(x -> {
            float f = (float) x.getAnimatedValue();
            v.setAlpha(Math.min(1f, f * 1.6f));
            float r = (1f - f) * Ui.dpf(16);
            try {
                v.setRenderEffect(r > 0.5f ? android.graphics.RenderEffect.createBlurEffect(r, r, Shader.TileMode.DECAL) : null);
            } catch (Throwable ignored) {}
        });
        a.start();
    }

    private static float ease(float f) { f = Math.max(0f, Math.min(1f, f)); return 1 - (1 - f) * (1 - f) * (1 - f); }

    /** A thin glowing white stroke. */
    private static void lineStyle(Paint p, float widthDp, float glow) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Ui.dpf(widthDp));
        p.setStrokeCap(Paint.Cap.ROUND);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(0xFFFFFFFF);
        p.setShadowLayer(Ui.dpf(6), 0, 0, Ui.alpha(0xFFFFFFFF, glow));
    }

    /**
     * Listening day by day as one thin line of light that draws itself from the left, a faint wash under it and a
     * bright point on the busiest day.
     */
    static final class Line extends View {
        private final long[] v;
        private final int peak;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        Line(Context c, long[] values, int peak) {
            super(c);
            v = values;
            this.peak = peak;
            setLayerType(LAYER_TYPE_SOFTWARE, null);
        }

        @Override protected void onDraw(Canvas cv) {
            int n = v.length;
            float pad = Ui.dpf(8), w = getWidth() - 2 * pad, h = getHeight() - 2 * pad;
            if (w <= 0 || h <= 0 || n < 2) return;
            long max = 1;
            for (long x : v) max = Math.max(max, x);
            float[] xs = new float[n], ys = new float[n];
            for (int i = 0; i < n; i++) {
                xs[i] = pad + w * i / (n - 1f);
                ys[i] = pad + h * (1f - 0.08f - 0.84f * v[i] / (float) max);
            }
            android.graphics.Path path = new android.graphics.Path();
            path.moveTo(xs[0], ys[0]);
            for (int i = 1; i < n; i++) {
                float mx = (xs[i - 1] + xs[i]) / 2f;
                path.cubicTo(mx, ys[i - 1], mx, ys[i], xs[i], ys[i]);
            }
            long t = at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born;
            float k = ease((t - 300) / 1500f);
            cv.save();
            cv.clipRect(0, 0, pad + w * k + Ui.dpf(4), getHeight());
            android.graphics.Path area = new android.graphics.Path(path);
            area.lineTo(xs[n - 1], pad + h);
            area.lineTo(xs[0], pad + h);
            area.close();
            fill.setShader(new LinearGradient(0, pad, 0, pad + h, 0x2EFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            cv.drawPath(area, fill);
            lineStyle(p, 1.6f, 0.75f);
            cv.drawPath(path, p);
            cv.restore();
            float pk = ease((t - 300 - 1500 * (peak / (n - 1f))) / 400f);
            if (pk > 0) {
                p.setStyle(Paint.Style.FILL);
                p.setShadowLayer(Ui.dpf(10), 0, 0, Ui.alpha(0xFFFFFFFF, 0.9f * pk));
                p.setColor(Ui.alpha(0xFFFFFFFF, pk));
                cv.drawCircle(xs[peak], ys[peak], Ui.dpf(3.5f) * (0.6f + 0.4f * pk), p);
                p.clearShadowLayer();
            }
            if (at < 0 && t < 2600) postInvalidateOnAnimation();
        }
    }

    /** Two periods as two thin lines of light, the earlier one faint, each drawing to its length; small labels above. */
    static final class Pair extends View {
        private final String[] labels;
        private final long[] ms;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        Pair(Context c, String prevLabel, long prevMs, String curLabel, long curMs) {
            super(c);
            labels = new String[]{prevLabel + "  " + RecapUi.dur(c, prevMs), curLabel + "  " + RecapUi.dur(c, curMs)};
            ms = new long[]{prevMs, curMs};
            tp.setTypeface(light());
            tp.setTextSize(Ui.dpf(13));
            setLayerType(LAYER_TYPE_SOFTWARE, null);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth() - Ui.dpf(8), row = getHeight() / 2f;
            if (w <= 0) return;
            long max = Math.max(1, Math.max(ms[0], ms[1]));
            long t = at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born;
            for (int i = 0; i < 2; i++) {
                float k = ease((t - 400 - i * 650) / 900f);
                float y = i * row + row * 0.62f;
                tp.setColor(Ui.alpha(SOFT, Math.min(1f, k * 2)));
                cv.drawText(labels[i], Ui.dpf(4), y - Ui.dpf(14), tp);
                p.clearShadowLayer();
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeCap(Paint.Cap.ROUND);
                p.setStrokeWidth(Ui.dpf(1));
                p.setColor(0x1FFFFFFF);
                cv.drawLine(Ui.dpf(4), y, Ui.dpf(4) + w, y, p);
                if (k <= 0) continue;
                if (i == 1) lineStyle(p, 3f, 0.8f);
                else { p.setStrokeWidth(Ui.dpf(3f)); p.setColor(0x66FFFFFF); }
                cv.drawLine(Ui.dpf(4), y, Ui.dpf(4) + w * ms[i] / max * k, y, p);
            }
            if (at < 0 && t < 2600) postInvalidateOnAnimation();
        }
    }

    /**
     * A clock face of the 24 hours: a thin ring, a mark for every hour as long as the listening in it, the busiest
     * hour bright, and a fine hand sweeping round to it.
     */
    static final class Dial extends View {
        private final long[] ms;
        private final int peak;
        private final String[] marks;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final long born = android.os.SystemClock.uptimeMillis();
        long at = -1;

        /** {@code marks}: labels for 0, 6, 12 and 18 o'clock. */
        Dial(Context c, long[] hourMs, int peak, String[] marks) {
            super(c);
            ms = hourMs;
            this.peak = peak;
            this.marks = marks;
            tp.setTypeface(light());
            tp.setTextSize(Ui.dpf(11.5f));
            tp.setTextAlign(Paint.Align.CENTER);
            tp.setColor(SOFT);
            setLayerType(LAYER_TYPE_SOFTWARE, null);
        }

        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws);
            int s = Math.min(w, Ui.dp(280));
            setMeasuredDimension(w, s);
        }

        @Override protected void onDraw(Canvas cv) {
            float cx = getWidth() / 2f, cy = getHeight() / 2f, R = Math.min(cx, cy) - Ui.dpf(6);
            if (R <= 0) return;
            long t = at >= 0 ? at : android.os.SystemClock.uptimeMillis() - born;
            long max = 1;
            for (long v : ms) max = Math.max(max, v);
            p.clearShadowLayer();
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Ui.dpf(1));
            p.setColor(Ui.alpha(0x33FFFFFF, ease((t - 100) / 600f)));
            cv.drawCircle(cx, cy, R, p);
            float inner = R - Ui.dpf(10);
            for (int h = 0; h < 24; h++) {
                float k = ease((t - 300 - h * 40) / 500f);
                if (k <= 0) continue;
                double ang = Math.toRadians(h * 15 - 90);
                float len = (Ui.dpf(4) + R * 0.34f * ms[h] / (float) max) * k;
                float x0 = cx + (float) Math.cos(ang) * inner, y0 = cy + (float) Math.sin(ang) * inner;
                float x1 = cx + (float) Math.cos(ang) * (inner - len), y1 = cy + (float) Math.sin(ang) * (inner - len);
                if (h == peak) lineStyle(p, 3f, 0.9f);
                else { p.clearShadowLayer(); p.setStrokeWidth(Ui.dpf(2f)); p.setColor(0x59FFFFFF); }
                cv.drawLine(x0, y0, x1, y1, p);
            }
            float hk = ease((t - 1400) / 1100f);
            if (hk > 0) {
                double ang = Math.toRadians(peak * 15 * hk - 90);
                float L = (inner - R * 0.4f) * Math.min(1f, hk * 1.5f);
                lineStyle(p, 1.4f, 0.7f);
                cv.drawLine(cx, cy, cx + (float) Math.cos(ang) * L, cy + (float) Math.sin(ang) * L, p);
                p.setStyle(Paint.Style.FILL);
                cv.drawCircle(cx, cy, Ui.dpf(3), p);
                p.clearShadowLayer();
            }
            float lr = R * 0.5f, ty = -(tp.ascent() + tp.descent()) / 2f;
            for (int i = 0; i < 4 && i < marks.length; i++) {
                double ang = Math.toRadians(i * 90 - 90);
                tp.setAlpha(Math.round(0xD1 * ease((t - 500) / 600f)));
                cv.drawText(marks[i], cx + (float) Math.cos(ang) * lr, cy + (float) Math.sin(ang) * lr + ty, tp);
            }
            if (at < 0 && t < 3000) postInvalidateOnAnimation();
        }
    }
}

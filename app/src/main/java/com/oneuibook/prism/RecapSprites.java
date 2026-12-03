package com.oneuibook.prism;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;

/**
 * The small objects that keep a Recap page from looking empty, each with its own little movement: a vending machine
 * dropping a can, two cassettes drifting, a capsule machine giving out a capsule, an alarm clock whose hands turn to
 * the busiest hour, a telescope under twinkling stars. Every one is a picture of the object (square, transparent)
 * plus at most one moving part, laid out as fractions of the picture so it works at any size.
 */
final class RecapSprites {
    private RecapSprites() {}

    /** A square holder of {@code sizeDp}, centred, with the object's picture filling it. */
    private static FrameLayout holder(Context c, int res, int sizeDp, ImageView[] body) {
        FrameLayout f = new FrameLayout(c);
        f.setClipChildren(false);
        ImageView iv = new ImageView(c);
        iv.setImageBitmap(RecapProps.bitmap(c, res, Ui.dp(sizeDp)));
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        f.addView(iv, new FrameLayout.LayoutParams(Ui.dp(sizeDp), Ui.dp(sizeDp), Gravity.CENTER));
        body[0] = iv;
        // in: up a little and into focus
        iv.setAlpha(0f);
        iv.setTranslationY(Ui.dpf(14));
        iv.animate().alpha(1f).translationY(0).setStartDelay(350).setDuration(600).setInterpolator(Ui.DECEL).start();
        return f;
    }

    /** A repeating clock from 0 at {@code start} ms after now, ticking the view along (stops when it goes away). */
    private static void loop(View v, long start, java.util.function.LongConsumer frame) {
        long born = android.os.SystemClock.uptimeMillis() + start;
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(1000);
        a.setRepeatCount(ValueAnimator.INFINITE);
        a.addUpdateListener(x -> frame.accept(Math.max(-1, android.os.SystemClock.uptimeMillis() - born)));
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View w) { a.start(); }
            @Override public void onViewDetachedFromWindow(View w) { a.cancel(); }
        });
    }

    private static float clamp(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }

    // ------------------------------------------------------------------ the vending machine (minutes)

    /** Where the pickup opening is on the picture: left, right, top, bottom (fractions). */
    static float[] VEND_SLOT = {0.28f, 0.6f, 0.755f, 0.86f};

    /** The machine, a can dropping into its tray every few seconds with a little shake of the machine. */
    static View vending(Context c, int sizeDp) {
        ImageView[] b = new ImageView[1];
        FrameLayout f = holder(c, R.drawable.rc_vending, sizeDp, b);
        ImageView can = new ImageView(c);
        int cs = Math.round(Ui.dp(sizeDp) * 0.13f);
        can.setImageBitmap(RecapProps.bitmap(c, R.drawable.rc_can, cs));
        can.setAlpha(0f);
        f.addView(can, new FrameLayout.LayoutParams(cs, cs, Gravity.CENTER));
        float S = Ui.dp(sizeDp);
        loop(f, 1100, t -> {
            if (t < 0) return;
            long u = t % 2600;
            float x = S * ((VEND_SLOT[0] + VEND_SLOT[1]) / 2f - 0.5f);
            float top = S * (VEND_SLOT[2] - 0.5f) - cs * 0.6f, bottom = S * (VEND_SLOT[3] - 0.5f) - cs / 2f;
            float fall = clamp(u / 320f);
            float y = top + (bottom - top) * fall * fall;
            if (u > 320 && u < 520) y -= (float) Math.sin((u - 320) / 200f * Math.PI) * cs * 0.12f;   // a small bounce
            can.setTranslationX(x);
            can.setTranslationY(y);
            can.setAlpha(u < 60 ? u / 60f : u > 1900 ? 1 - clamp((u - 1900) / 300f) : 1f);
            // the machine gives a tiny jolt as the can lands
            float j = u > 320 && u < 470 ? (float) Math.sin((u - 320) / 150f * Math.PI * 3) * (1 - (u - 320) / 150f) : 0f;
            b[0].setTranslationX(j * Ui.dpf(1.6f));
        });
        return f;
    }

    // ------------------------------------------------------------------ the cassettes (comparison)

    /** Two tapes, one for each period, drifting gently. */
    static View cassettes(Context c, int sizeDp) {
        ImageView[] b = new ImageView[1];
        FrameLayout f = holder(c, R.drawable.rc_cassettes, sizeDp, b);
        loop(f, 0, t -> {
            if (t < 0) return;
            b[0].setRotation((float) Math.sin(t / 1600.0) * 2.2f);
            b[0].setTranslationY(Math.min(0f, 0f) + (float) Math.sin(t / 1100.0) * Ui.dpf(4));
        });
        return f;
    }

    // ------------------------------------------------------------------ the capsule machine (quiz)

    /** Where the exit chute is on the picture: centre x, y (fractions). */
    static float[] GACHA_OUT = {0.5f, 0.87f};

    /** The capsule machine: it rocks while you think, then a capsule rolls out; {@link Gacha#open} pops it. */
    static final class Gacha extends FrameLayout {
        private final ImageView body, cap;
        private final float S;
        private long opened = -1;

        Gacha(Context c, int sizeDp) {
            super(c);
            setClipChildren(false);
            ImageView[] b = new ImageView[1];
            FrameLayout f = holder(c, R.drawable.rc_gacha, sizeDp, b);
            addView(f, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER));
            body = b[0];
            S = Ui.dp(sizeDp);
            int cs = Math.round(S * 0.2f);
            cap = new ImageView(c);
            cap.setImageBitmap(RecapProps.bitmap(c, R.drawable.rc_capsule, cs));
            cap.setAlpha(0f);
            f.addView(cap, new FrameLayout.LayoutParams(cs, cs, Gravity.CENTER));
            loop(this, 0, t -> {
                if (t < 0) return;
                // a rock now and then, as if the knob were being turned
                long w = (t - 900) % 3200;
                body.setRotation(t > 900 && w < 600 ? (float) Math.sin(w / 600f * Math.PI * 4) * 2.4f * (1 - w / 600f) : 0f);
                // the capsule drops out after the first turn, rolls a little to the right and stays
                float d = clamp((t - 1500) / 500f);
                float x = S * (GACHA_OUT[0] - 0.5f) + S * 0.16f * (1 - (1 - d) * (1 - d));
                float y = S * (GACHA_OUT[1] - 0.5f) - (float) Math.abs(Math.sin(d * Math.PI * 1.5)) * S * 0.04f * (1 - d);
                cap.setTranslationX(x);
                cap.setTranslationY(y);
                cap.setRotation(d * 200f);
                if (opened < 0) { cap.setAlpha(clamp((t - 1500) / 120f)); cap.setScaleX(1f); cap.setScaleY(1f); }
                else {
                    float o = clamp((android.os.SystemClock.uptimeMillis() - opened) / 380f);
                    cap.setScaleX(1f + 0.5f * o); cap.setScaleY(1f + 0.5f * o);
                    cap.setAlpha(1f - o);
                }
            });
        }

        /** The answer is in: the capsule pops open. */
        void open() { if (opened < 0) opened = android.os.SystemClock.uptimeMillis(); }
    }

    // ------------------------------------------------------------------ the alarm clock (busiest hour)

    /** The clock face on the picture: centre x, y and radius (fractions of the picture). */
    static float[] CLOCK_FACE = {0.5f, 0.573f, 0.25f};

    /** The alarm clock: its hands sweep round to the busiest hour, then the bells give a short ring. */
    static View clock(Context c, int sizeDp, int hour) {
        ImageView[] b = new ImageView[1];
        FrameLayout f = holder(c, R.drawable.rc_clock, sizeDp, b);
        float S = Ui.dp(sizeDp);
        View hands = new View(c) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final long born = android.os.SystemClock.uptimeMillis();
            { p.setStrokeCap(Paint.Cap.ROUND); }
            @Override protected void onDraw(Canvas cv) {
                long t = android.os.SystemClock.uptimeMillis() - born;
                float k = clamp((t - 500) / 1600f);
                k = 1 - (1 - k) * (1 - k) * (1 - k);
                // the minute hand goes round once for each hour it passes; both land on the hour exactly
                float hourTo = (hour % 12) * 30f, turns = hour % 12 == 0 ? 12 : hour % 12;
                float hA = hourTo * k, mA = 360f * turns * k;
                float cx = getWidth() / 2f + S * (CLOCK_FACE[0] - 0.5f), cy = getHeight() / 2f + S * (CLOCK_FACE[1] - 0.5f), r = S * CLOCK_FACE[2];
                p.setColor(0xFF22283A);
                p.setStrokeWidth(r * 0.09f);
                line(cv, cx, cy, hA, r * 0.5f);
                p.setStrokeWidth(r * 0.055f);
                line(cv, cx, cy, mA, r * 0.78f);
                p.setStyle(Paint.Style.FILL);
                p.setColor(RecapViews.tint(0));
                cv.drawCircle(cx, cy, r * 0.075f, p);
                p.setStyle(Paint.Style.STROKE);
                // the ring: the whole clock shivers for a moment once it gets there
                float ring = (t - 2200) / 700f;
                b[0].setRotation(ring > 0 && ring < 1 ? (float) Math.sin(ring * Math.PI * 10) * 3f * (1 - ring) : 0f);
                setRotation(b[0].getRotation());
                if (t < 3200) postInvalidateOnAnimation();
            }
            private void line(Canvas cv, float cx, float cy, float deg, float len) {
                double a = Math.toRadians(deg - 90);
                cv.drawLine(cx, cy, cx + (float) Math.cos(a) * len, cy + (float) Math.sin(a) * len, p);
            }
        };
        f.addView(hands, new FrameLayout.LayoutParams(Ui.dp(sizeDp), Ui.dp(sizeDp), Gravity.CENTER));
        hands.setAlpha(0f);
        hands.animate().alpha(1f).setStartDelay(350).setDuration(600).start();
        return f;
    }

    // ------------------------------------------------------------------ the telescope (discovery)

    /** The telescope's eyepiece end: where the stars twinkle beyond (fractions of the picture). */
    static float[] SCOPE_TIP = {0.84f, 0.14f};

    /** The telescope, bobbing slightly, a few stars twinkling where it points. */
    static View telescope(Context c, int sizeDp) {
        ImageView[] b = new ImageView[1];
        FrameLayout f = holder(c, R.drawable.rc_telescope, sizeDp, b);
        float S = Ui.dp(sizeDp);
        View stars = new View(c) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final long born = android.os.SystemClock.uptimeMillis();
            private final float[][] at = {{0.07f, -0.08f, 1f}, {0.12f, 0.05f, 0.7f}, {-0.07f, -0.11f, 0.55f}, {0.11f, -0.12f, 0.8f}, {-0.17f, -0.07f, 0.5f}};
            @Override protected void onDraw(Canvas cv) {
                long t = android.os.SystemClock.uptimeMillis() - born;
                float cx = getWidth() / 2f + S * (SCOPE_TIP[0] - 0.5f), cy = getHeight() / 2f + S * (SCOPE_TIP[1] - 0.5f);
                for (int i = 0; i < at.length; i++) {
                    float tw = 0.5f + 0.5f * (float) Math.sin(t / 420.0 + i * 1.7);
                    float in = clamp((t - 900 - i * 160) / 400f);
                    float r = S * 0.028f * at[i][2] * (0.6f + 0.4f * tw);
                    p.setColor(Ui.alpha(RecapViews.tint(i % 2), in * (0.55f + 0.45f * tw)));
                    star(cv, cx + S * at[i][0], cy + S * at[i][1], r);
                }
                postInvalidateDelayed(33);
            }
            private void star(Canvas cv, float x, float y, float r) {
                android.graphics.Path s = new android.graphics.Path();
                s.moveTo(x, y - r); s.quadTo(x, y, x + r, y); s.quadTo(x, y, x, y + r); s.quadTo(x, y, x - r, y); s.quadTo(x, y, x, y - r);
                cv.drawPath(s, p);
            }
        };
        f.addView(stars, new FrameLayout.LayoutParams(Ui.dp(sizeDp), Ui.dp(sizeDp), Gravity.CENTER));
        loop(f, 0, t -> { if (t >= 0) b[0].setTranslationY((float) Math.sin(t / 1300.0) * Ui.dpf(3)); });
        return f;
    }
}

package com.oneuibook.prism;

import android.animation.ValueAnimator;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.animation.LinearInterpolator;

import java.util.Random;

/**
 * The opening of the story: specks pour down the page, then are drawn in, swirling, to one point (where the year
 * will stand), which glows once as they arrive. Drawn on the page's overlay, so the layout is not touched.
 */
final class RecapIntake extends Drawable {
    static final long MS = 1900;
    /** When the year may start to come into focus. */
    static final long ARRIVE = 1450;

    private static final int N = 200;
    private final float[] x0 = new float[N], y0 = new float[N], vy = new float[N], dx = new float[N],
            ts = new float[N], dur = new float[N], rad = new float[N], spin = new float[N];
    private final int[] col = new int[N];
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    float t; // ms
    private float tx, ty;

    /** Plays over {@code host}, drawing the specks into the centre of {@code target}. */
    static void play(View host, View target) {
        if (!target.isLaidOut()) {
            target.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override public void onLayoutChange(View v, int a, int b, int c, int d, int e, int f, int g, int h) {
                    target.removeOnLayoutChangeListener(this);
                    play(host, target);
                }
            });
            return;
        }
        host.post(() -> {
            int w = host.getWidth(), h = host.getHeight();
            if (w == 0 || h == 0) return;
            float[] at = centreIn(host, target);
            RecapIntake d = new RecapIntake(w, h, at[0], at[1]);
            d.setBounds(0, 0, w, h);
            host.getOverlay().add(d);
            ValueAnimator a = ValueAnimator.ofFloat(0f, MS);
            a.setDuration(MS);
            a.setInterpolator(new LinearInterpolator());
            a.addUpdateListener(v -> { d.t = (float) v.getAnimatedValue(); d.invalidateSelf(); });
            a.addListener(new android.animation.AnimatorListenerAdapter() {
                @Override public void onAnimationEnd(android.animation.Animator x) { host.getOverlay().remove(d); }
            });
            a.start();
        });
    }

    private static float[] centreIn(View host, View target) {
        float x = target.getWidth() / 2f, y = target.getHeight() / 2f;
        View v = target;
        while (v != null && v != host) {
            x += v.getLeft() + v.getTranslationX();
            y += v.getTop() + v.getTranslationY();
            v = v.getParent() instanceof View ? (View) v.getParent() : null;
        }
        return new float[] {x, y};
    }

    RecapIntake(int w, int h, float tx, float ty) {
        this.tx = tx;
        this.ty = ty;
        Random r = new Random(7);
        float d = Ui.density;
        for (int k = 0; k < N; k++) {
            x0[k] = r.nextFloat() * w;
            y0[k] = -r.nextFloat() * h * 0.55f - 8 * d;
            vy[k] = h * (0.55f + r.nextFloat() * 0.6f) / 1000f;      // px per ms
            dx[k] = (r.nextFloat() - 0.5f) * 0.06f * d;               // a little sideways drift
            ts[k] = 450 + r.nextFloat() * 650;                        // when the pull takes it
            dur[k] = 650 + r.nextFloat() * 300;
            rad[k] = (1.2f + r.nextFloat() * r.nextFloat() * 3f) * d;
            spin[k] = (r.nextBoolean() ? 1 : -1) * (0.8f + r.nextFloat() * 1.2f);
            col[k] = r.nextFloat() < 0.22f ? Ui.ACCENT : 0xFFFFFFFF;
        }
    }

    @Override
    public void draw(Canvas c) {
        for (int k = 0; k < N; k++) {
            float u = Math.min(t, ts[k]);
            float fx = x0[k] + dx[k] * u, fy = y0[k] + vy[k] * u;
            float q = t <= ts[k] ? 0f : Math.min(1f, (t - ts[k]) / dur[k]);
            if (q >= 1f) continue;
            float e = q * q * q;                     // slow to leave, quick at the end
            float ox = fx - tx, oy = fy - ty;
            float ang = spin[k] * q * q * 1.6f, cs = (float) Math.cos(ang), sn = (float) Math.sin(ang);
            float s = 1f - e;
            float x = tx + (ox * cs - oy * sn) * s, y = ty + (ox * sn + oy * cs) * s;
            float a = Math.min(1f, t / 180f) * (1f - q * q * 0.5f);
            int base = col[k];
            p.setColor((base & 0x00FFFFFF) | (Math.round(a * 230) << 24));
            c.drawCircle(x, y, rad[k] * (1f - e * 0.7f), p);
        }
        // the point glows once as they arrive
        float g = (t - 1150f) / 700f;
        if (g > 0f && g < 1f) {
            float rr = Ui.dpf(30 + 70 * g), al = (float) Math.sin(Math.PI * g) * 0.55f;
            glow.setShader(new RadialGradient(tx, ty, rr, (Math.round(al * 255) << 24) | 0xFFFFFF, 0, Shader.TileMode.CLAMP));
            c.drawCircle(tx, ty, rr, glow);
        }
    }

    @Override public void setAlpha(int a) {}
    @Override public void setColorFilter(ColorFilter f) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}

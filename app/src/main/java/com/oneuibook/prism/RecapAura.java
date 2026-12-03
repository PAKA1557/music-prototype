package com.oneuibook.prism;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

/**
 * The Recap story's background: three colours taken from the album art of the page's song, as soft blurred light
 * drifting slowly over a dark base of the same art. One view lives behind every page, so turning a page blends the
 * colours over to the next song's instead of cutting.
 */
final class RecapAura extends View {
    static final long BLEND_MS = 650;
    /** Fallback when no art is known yet: a neutral, slightly warm dark. */
    static final int[] NONE = {0xFF6B5A7A, 0xFF8A7A6A, 0xFF1C1A20};

    private final int[] from = NONE.clone(), to = NONE.clone(), now = NONE.clone();
    private long blendStart;
    private final long born = System.currentTimeMillis();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
    /** Frozen clock for test screenshots (-1: live). */
    long at = -1;

    RecapAura(Context c) { super(c); }

    /** Moves over to these colours (two lights and a base, as from {@link #palette}). */
    void set(int[] c) {
        if (c == null) return;
        if (c[0] == to[0] && c[1] == to[1] && c[2] == to[2]) return;
        System.arraycopy(now, 0, from, 0, 3);
        System.arraycopy(c, 0, to, 0, 3);
        blendStart = System.currentTimeMillis();
        invalidate();
    }

    /** Straight to these colours, no blend (the first page). */
    void jump(int[] c) {
        if (c == null) return;
        System.arraycopy(c, 0, from, 0, 3);
        System.arraycopy(c, 0, to, 0, 3);
        System.arraycopy(c, 0, now, 0, 3);
        blendStart = 0;
        invalidate();
    }

    int[] colors() { return to.clone(); }

    /** The colours on screen right now, for drawings on the page that follow the background. */
    static volatile int[] live = NONE.clone();

    @Override protected void onDraw(Canvas cv) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        long t = at >= 0 ? at : System.currentTimeMillis() - born;
        float b = blendStart == 0 ? 1f : Math.min(1f, (System.currentTimeMillis() - blendStart) / (float) BLEND_MS);
        b = b * b * (3 - 2 * b);
        for (int i = 0; i < 3; i++) now[i] = Ui.mix(from[i], to[i], b);
        live = now.clone();

        cv.drawColor(now[2]);
        float s = t / 1000f, r = Math.max(w, h) * 0.78f;
        // three lights wandering on slow, different loops
        light(cv, now[0], w * (0.25f + 0.22f * (float) Math.sin(s * 0.21)), h * (0.22f + 0.12f * (float) Math.cos(s * 0.17)), r, 0.95f);
        light(cv, now[1], w * (0.78f - 0.20f * (float) Math.sin(s * 0.15 + 1.3)), h * (0.55f + 0.16f * (float) Math.sin(s * 0.19 + 0.4)), r * 0.9f, 0.85f);
        light(cv, Ui.mix(now[0], now[1], 0.5f), w * (0.35f + 0.25f * (float) Math.cos(s * 0.12 + 2.1)), h * (0.92f - 0.08f * (float) Math.cos(s * 0.23)), r * 0.8f, 0.7f);
        // a shade at the top for the progress bar, a deeper one at the bottom where most text sits
        p.setShader(new LinearGradient(0, 0, 0, h * 0.18f, 0x47000000, 0x00000000, Shader.TileMode.CLAMP));
        cv.drawRect(0, 0, w, h * 0.18f, p);
        p.setShader(new LinearGradient(0, h * 0.35f, 0, h, 0x00000000, 0x80000000, Shader.TileMode.CLAMP));
        cv.drawRect(0, h * 0.35f, w, h, p);
        // a fine grain over everything, so the soft gradients don't band
        p.setShader(grain());
        cv.drawRect(0, 0, w, h, p);
        p.setShader(null);
        if (at < 0) postInvalidateDelayed(33);
    }

    private void light(Canvas cv, int col, float x, float y, float r, float a) {
        // a long, gaussian-like falloff: the light thins out well before its edge, so no rim shows
        int rgb = col & 0xFFFFFF;
        float[] k = {1f, 0.78f, 0.45f, 0.18f, 0.05f, 0f};
        int[] cs = new int[k.length];
        for (int i = 0; i < k.length; i++) cs[i] = (Math.round(255 * a * k[i]) << 24) | rgb;
        p.setShader(new RadialGradient(x, y, r, cs, new float[]{0f, 0.2f, 0.42f, 0.64f, 0.84f, 1f}, Shader.TileMode.CLAMP));
        cv.drawCircle(x, y, r, p);
        p.setShader(null);
    }

    private static android.graphics.BitmapShader grainShader;

    /** A 128 px tile of random light and dark specks at about 3 %, repeated over the page. */
    static Shader grain() {
        if (grainShader == null) {
            int n = 128;
            int[] px = new int[n * n];
            java.util.Random rnd = new java.util.Random(7);
            for (int i = 0; i < px.length; i++) {
                int v = rnd.nextInt(256);
                px[i] = (Math.round(Math.abs(v - 128) / 128f * 8) << 24) | (v < 128 ? 0x000000 : 0xFFFFFF);
            }
            Bitmap b = Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888);
            grainShader = new android.graphics.BitmapShader(b, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        }
        return grainShader;
    }

    // ------------------------------------------------------------------ colours from the art

    /**
     * Two lights and a dark base from a cover: the art is shrunk, its pixels sorted into twelve hue buckets weighted
     * by how colourful they are, and the two strongest buckets give the lights. The base is the art's own dark, kept
     * dark enough for white text. Null when the art has almost no colour (black and white covers): the caller then
     * borrows another song's colours rather than showing grey.
     */
    static int[] palette(Bitmap bmp) {
        if (bmp == null) return null;
        Bitmap s = Bitmap.createScaledBitmap(bmp, 24, 24, true);
        float[] wsum = new float[12];
        float[][] acc = new float[12][3];
        float dr = 0, dg = 0, db = 0, dw = 0, chroma = 0;
        float[] hsv = new float[3];
        for (int y = 0; y < 24; y++) for (int x = 0; x < 24; x++) {
            int c = s.getPixel(x, y);
            Color.colorToHSV(c, hsv);
            float wgt = hsv[1] * (0.25f + hsv[2]);
            chroma += hsv[1] * hsv[2];
            int k = Math.min(11, (int) (hsv[0] / 30f));
            wsum[k] += wgt;
            acc[k][0] += Color.red(c) * wgt; acc[k][1] += Color.green(c) * wgt; acc[k][2] += Color.blue(c) * wgt;
            float dk = 1f - hsv[2];
            dr += Color.red(c) * dk; dg += Color.green(c) * dk; db += Color.blue(c) * dk; dw += dk;
        }
        if (s != bmp) s.recycle();
        if (chroma / 576f < 0.06f) return null;
        int a = -1, b = -1;
        for (int k = 0; k < 12; k++) {
            if (a < 0 || wsum[k] > wsum[a]) { b = a; a = k; }
            else if (b < 0 || wsum[k] > wsum[b]) b = k;
        }
        int c0 = avg(acc[a], wsum[a]);
        // a second colour close in hue to the first reads as one: fall back to a lighter, shifted version of it
        int c1 = b >= 0 && wsum[b] > wsum[a] * 0.12f && Math.abs(a - b) % 11 > 0 ? avg(acc[b], wsum[b]) : shift(c0, 28f, 1.25f);
        int base = dw > 0 ? Color.rgb(Math.round(dr / dw), Math.round(dg / dw), Math.round(db / dw)) : 0xFF1C1A20;
        return new int[]{light(c0), light(c1), dark(base)};
    }

    private static int avg(float[] a, float w) {
        return w <= 0 ? 0xFF808080 : Color.rgb(Math.round(a[0] / w), Math.round(a[1] / w), Math.round(a[2] / w));
    }

    private static int shift(int c, float hue, float val) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[0] = (hsv[0] + hue) % 360f;
        hsv[2] = Math.min(1f, hsv[2] * val);
        return Color.HSVToColor(hsv);
    }

    /** A light: colourful, never so bright that white text over it washes out. */
    private static int light(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[1] = Math.min(1f, Math.max(0.35f, hsv[1] * 1.15f));
        hsv[2] = Math.max(0.45f, Math.min(0.78f, hsv[2]));
        return Color.HSVToColor(hsv);
    }

    /** The base: the art's dark, deep enough for white text. */
    private static int dark(int c) {
        float[] hsv = new float[3];
        Color.colorToHSV(c, hsv);
        hsv[1] = Math.min(0.7f, hsv[1]);
        hsv[2] = Math.max(0.08f, Math.min(0.22f, hsv[2]));
        return Color.HSVToColor(hsv);
    }
}

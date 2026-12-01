package com.oneuibook.prism;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * The most played hour pushed up from inside a silver snake's belly: the hour's digits become a height map under the
 * skin, and the picture is relit and stretched over it (light from the upper left), so the skin itself bulges.
 * Worked out once off the main thread; the plain snake shows first and the bulging one fades in over it.
 */
final class RecapSnake extends View {
    // picture: 1086 x 362, the belly's middle and the digits' size there
    private static final float CX = 580, CY = 202, SIZE = 250;

    private final Bitmap plain;
    private volatile Bitmap bulged;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF r = new RectF();
    private long born = -1, readyAt = -1, frozen = -1;

    RecapSnake(Context c, int hour) {
        super(c);
        Bitmap b = null;
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inMutable = false;
            b = BitmapFactory.decodeResource(c.getResources(), R.drawable.snake_smooth, o);
        } catch (Throwable ignored) {}
        plain = b;
        if (plain != null) {
            final String text = String.format(java.util.Locale.US, "%02d", Math.max(0, Math.min(23, hour)));
            Spotify.IO.execute(() -> {
                Bitmap out = null;
                try { out = bulge(plain, text); } catch (Throwable ignored) {}
                final Bitmap done = out;
                post(() -> { bulged = done; readyAt = -2; invalidate(); });
            });
        }
    }

    /** Stops the clock at {@code ms} (to look at one moment); negative lets it run. */
    void at(long ms) { frozen = ms; invalidate(); }

    /** Whether the bulging picture is ready (for tests). */
    boolean ready() { return bulged != null; }

    @Override protected void onDraw(Canvas cv) {
        if (plain == null) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (born < 0) born = now;
        if (readyAt == -2) readyAt = now;
        float k = Math.min(getWidth() / (float) plain.getWidth(), getHeight() / (float) plain.getHeight());
        float w = plain.getWidth() * k, h = plain.getHeight() * k;
        r.set((getWidth() - w) / 2f, (getHeight() - h) / 2f, (getWidth() + w) / 2f, (getHeight() + h) / 2f);
        p.setAlpha(255);
        cv.drawBitmap(plain, null, r, p);
        if (bulged != null) {
            // the digits rise up under the skin
            float a = frozen >= 0 ? 1f : Math.min(1f, (now - Math.max(readyAt, born + 500)) / 900f);
            if (a > 0) {
                p.setAlpha(Math.round(255 * a * a * (3 - 2 * a)));
                cv.drawBitmap(bulged, null, r, p);
            }
            if (a < 1f) postInvalidateOnAnimation();
        }
    }

    // ------------------------------------------------------------------ the bulge

    static Bitmap bulge(Bitmap src, String text) {
        int W = src.getWidth(), H = src.getHeight(), n = W * H;
        int[] px = new int[n];
        src.getPixels(px, 0, W, 0, 0, W, H);
        float[] al = new float[n];
        for (int i = 0; i < n; i++) al[i] = (px[i] >>> 24) / 255f;

        // the digits, fat and round
        Bitmap mb = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        Canvas mc = new Canvas(mb);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(0xFFFFFFFF);
        tp.setTypeface(android.graphics.Typeface.create(Ui.heavy != null ? Ui.heavy : android.graphics.Typeface.DEFAULT_BOLD, 900, false));
        tp.setTextSize(SIZE);
        tp.setStyle(Paint.Style.FILL_AND_STROKE);
        tp.setStrokeWidth(SIZE * 0.045f);
        tp.setStrokeJoin(Paint.Join.ROUND);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setLetterSpacing(0.08f);
        android.graphics.Rect tb = new android.graphics.Rect();
        tp.getTextBounds(text, 0, text.length(), tb);
        mc.drawText(text, CX, CY - tb.exactCenterY(), tp);
        int[] mp = new int[n];
        mb.getPixels(mp, 0, W, 0, 0, W, H);
        mb.recycle();
        float[] glyph = new float[n];
        for (int i = 0; i < n; i++) glyph[i] = ((mp[i] >>> 16) & 255) / 255f;
        fillPockets(glyph, W, H, Math.round(SIZE * SIZE * 0.006f));

        // height: a rounded tube across each stroke, plus the skin round the strokes lifted a little
        float[] dist = distance(glyph, W, H);
        float dmax = 1f;
        for (float d : dist) dmax = Math.max(dmax, d);
        float[] skin = blur(glyph, W, H, 20f);
        float[] h = new float[n];
        for (int i = 0; i < n; i++) {
            float u = Math.min(1f, dist[i] / dmax);
            h[i] = 0.75f * (float) Math.sqrt(u * (2 - u)) + 0.55f * skin[i];
        }
        h = blur(h, W, H, 5.5f);
        float[] hb = blur(h, W, H, 15f);
        // only well inside the body
        float[] inner = blur(erode(al, W, H, 15), W, H, 9f);
        for (int i = 0; i < n; i++) { h[i] *= inner[i]; hb[i] *= inner[i]; }

        // scale pattern from the side of the body, for the smooth middle of the belly
        float[] gray = new float[n];
        for (int i = 0; i < n; i++) { int c = px[i]; gray[i] = (((c >> 16) & 255) * 0.3f + ((c >> 8) & 255) * 0.59f + (c & 255) * 0.11f); }
        float[] gb = blur(gray, W, H, 1.5f);
        float[] own = new float[n];
        for (int i = 0; i < n; i++) own[i] = Math.abs(gray[i] - gb[i]);
        own = blur(own, W, H, 6f);
        int TX = 745, TY = 195, TS = 80;

        float depth = 31f, disp = 4f;
        float lx = -0.45f, ly = -0.6f, lz = 0.66f;
        float ll = (float) Math.sqrt(lx * lx + ly * ly + lz * lz); lx /= ll; ly /= ll; lz /= ll;
        float hx = lx, hy = ly, hz = lz + 1f;
        float hl = (float) Math.sqrt(hx * hx + hy * hy + hz * hz); hx /= hl; hy /= hl; hz /= hl;
        float flatSpec = (float) Math.pow(hz, 18);
        int[] out = new int[n];
        for (int y = 0; y < H; y++) {
            for (int x = 0; x < W; x++) {
                int i = y * W + x;
                if (px[i] >>> 24 == 0) { out[i] = 0; continue; }
                float gx = (h[y * W + Math.min(W - 1, x + 1)] - h[y * W + Math.max(0, x - 1)]) * 0.5f * depth;
                float gy = (h[Math.min(H - 1, y + 1) * W + x] - h[Math.max(0, y - 1) * W + x]) * 0.5f * depth;
                // the skin stretched over the bumps
                float sx = Math.max(0, Math.min(W - 1.001f, x - gx * disp)), sy = Math.max(0, Math.min(H - 1.001f, y - gy * disp));
                int x0 = (int) sx, y0 = (int) sy;
                float fx = sx - x0, fy = sy - y0;
                int c00 = px[y0 * W + x0], c10 = px[y0 * W + x0 + 1], c01 = px[(y0 + 1) * W + x0], c11 = px[(y0 + 1) * W + x0 + 1];
                float rr = lerp4((c00 >> 16) & 255, (c10 >> 16) & 255, (c01 >> 16) & 255, (c11 >> 16) & 255, fx, fy);
                float gg = lerp4((c00 >> 8) & 255, (c10 >> 8) & 255, (c01 >> 8) & 255, (c11 >> 8) & 255, fx, fy);
                float bb = lerp4(c00 & 255, c10 & 255, c01 & 255, c11 & 255, fx, fy);
                // scales where the picture has none
                float need = Math.max(0f, 1f - own[i] / 6f) * inner[i];
                if (need > 0) {
                    int tx = (int) sx % (TS * 2), ty = (int) sy % (TS * 2);
                    if (tx >= TS) tx = TS * 2 - 1 - tx;
                    if (ty >= TS) ty = TS * 2 - 1 - ty;
                    int j = (TY + ty) * W + TX + tx;
                    float d = (gray[j] - gb[j]) * 1.4f * need;
                    rr += d; gg += d; bb += d;
                }
                // light
                float nx = -gx, ny = -gy, nz = 1f;
                float nl = (float) Math.sqrt(nx * nx + ny * ny + 1f);
                nx /= nl; ny /= nl; nz /= nl;
                float lam = nx * lx + ny * ly + nz * lz - lz;
                float kk = lam < 0 ? 1 + 0.8f * lam : 1 + 0.45f * lam;
                float ao = Math.max(0f, Math.min(0.35f, (hb[i] - h[i]) * 1.4f));
                float spec = Math.max(0f, (float) Math.pow(Math.max(0f, nx * hx + ny * hy + nz * hz), 18) - flatSpec) * 255 * 0.12f;
                float m = kk * (1 - ao);
                int R = clamp(rr * m + spec), G = clamp(gg * m + spec), B = clamp(bb * m + spec);
                out[i] = (px[i] & 0xFF000000) | (R << 16) | (G << 8) | B;
            }
        }
        Bitmap res = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
        res.setPixels(out, 0, W, 0, 0, W, H);
        return res;
    }

    /**
     * Thickening the strokes can close off small gaps inside a digit (the waist of a 3, the top of a 4): those little
     * enclosed bits of background would show as dents, so they are filled. Real counters (inside a 0, 6, 8, 9) are big
     * and stay.
     */
    static void fillPockets(float[] g, int W, int H, int maxArea) {
        int n = W * H;
        int[] label = new int[n];
        int[] queue = new int[n];
        int next = 1;
        for (int s0 = 0; s0 < n; s0++) {
            if (g[s0] > 0.5f || label[s0] != 0) continue;
            int head = 0, tail = 0;
            queue[tail++] = s0;
            label[s0] = next;
            boolean edge = false;
            while (head < tail) {
                int i = queue[head++];
                int x = i % W, y = i / W;
                if (x == 0 || y == 0 || x == W - 1 || y == H - 1) edge = true;
                int[] nb = {x > 0 ? i - 1 : -1, x < W - 1 ? i + 1 : -1, y > 0 ? i - W : -1, y < H - 1 ? i + W : -1};
                for (int j : nb) if (j >= 0 && label[j] == 0 && g[j] <= 0.5f) { label[j] = next; queue[tail++] = j; }
            }
            if (!edge && tail <= maxArea) for (int k = 0; k < tail; k++) g[queue[k]] = 1f;
            next++;
        }
    }

    private static float lerp4(float a, float b, float c, float d, float fx, float fy) {
        return (a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy;
    }

    private static int clamp(float v) { return v < 0 ? 0 : v > 255 ? 255 : (int) v; }

    /** Distance (px) from each point inside the shape to its edge (two-pass chamfer). */
    static float[] distance(float[] m, int W, int H) {
        float[] d = new float[W * H];
        float INF = 1e9f, a = 1f, b = 1.4142f;
        for (int i = 0; i < d.length; i++) d[i] = m[i] > 0.5f ? INF : 0f;
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            int i = y * W + x;
            if (d[i] == 0) continue;
            float v = d[i];
            if (x > 0) v = Math.min(v, d[i - 1] + a);
            if (y > 0) {
                v = Math.min(v, d[i - W] + a);
                if (x > 0) v = Math.min(v, d[i - W - 1] + b);
                if (x < W - 1) v = Math.min(v, d[i - W + 1] + b);
            }
            if (x == 0 || y == 0) v = Math.min(v, 1f);
            d[i] = v;
        }
        for (int y = H - 1; y >= 0; y--) for (int x = W - 1; x >= 0; x--) {
            int i = y * W + x;
            if (d[i] == 0) continue;
            float v = d[i];
            if (x < W - 1) v = Math.min(v, d[i + 1] + a);
            if (y < H - 1) {
                v = Math.min(v, d[i + W] + a);
                if (x < W - 1) v = Math.min(v, d[i + W + 1] + b);
                if (x > 0) v = Math.min(v, d[i + W - 1] + b);
            }
            d[i] = v;
        }
        return d;
    }

    /** Gaussian-like blur: three box passes each way. */
    static float[] blur(float[] s, int W, int H, float sigma) {
        int r = Math.max(1, Math.round(sigma * 0.87f));
        float[] a = s.clone(), t = new float[s.length];
        for (int pass = 0; pass < 3; pass++) {
            boxH(a, t, W, H, r);
            boxV(t, a, W, H, r);
        }
        return a;
    }

    private static void boxH(float[] in, float[] out, int W, int H, int r) {
        float inv = 1f / (2 * r + 1);
        for (int y = 0; y < H; y++) {
            int o = y * W;
            float acc = 0;
            for (int x = -r; x <= r; x++) acc += in[o + Math.max(0, Math.min(W - 1, x))];
            for (int x = 0; x < W; x++) {
                out[o + x] = acc * inv;
                acc += in[o + Math.min(W - 1, x + r + 1)] - in[o + Math.max(0, x - r)];
            }
        }
    }

    private static void boxV(float[] in, float[] out, int W, int H, int r) {
        float inv = 1f / (2 * r + 1);
        for (int x = 0; x < W; x++) {
            float acc = 0;
            for (int y = -r; y <= r; y++) acc += in[Math.max(0, Math.min(H - 1, y)) * W + x];
            for (int y = 0; y < H; y++) {
                out[y * W + x] = acc * inv;
                acc += in[Math.min(H - 1, y + r + 1) * W + x] - in[Math.max(0, y - r) * W + x];
            }
        }
    }

    /** Shrinks the shape by {@code r} px (minimum over a square). */
    static float[] erode(float[] s, int W, int H, int r) {
        float[] t = new float[s.length], o = new float[s.length];
        for (int y = 0; y < H; y++) for (int x = 0; x < W; x++) {
            float m = 1f;
            for (int k = Math.max(0, x - r); k <= Math.min(W - 1, x + r); k++) m = Math.min(m, s[y * W + k]);
            t[y * W + x] = m;
        }
        for (int x = 0; x < W; x++) for (int y = 0; y < H; y++) {
            float m = 1f;
            for (int k = Math.max(0, y - r); k <= Math.min(H - 1, y + r); k++) m = Math.min(m, t[k * W + x]);
            o[y * W + x] = m > 0.5f ? 1f : 0f;
        }
        return o;
    }
}

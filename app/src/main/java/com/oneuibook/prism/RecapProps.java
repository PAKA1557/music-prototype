package com.oneuibook.prism;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.LruCache;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

import java.util.ArrayList;
import java.util.List;

/**
 * The Recap story's pictures: decoding with a shared cache, the listener-type characters, and the elevator panel
 * (a placeholder until the new props are made).
 */
final class RecapProps {
    private RecapProps() {}


    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(48 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getAllocationByteCount(); }
    };

    /** The prop picture decoded no smaller than {@code px} (pictures are 1254 px square). */
    static Bitmap bitmap(Context c, int res, int px) {
        int sample = 1;
        while (1254 / (sample * 2) >= px && sample < 8) sample *= 2;
        String key = res + "/" + sample;
        Bitmap b = CACHE.get(key);
        if (b != null) return b;
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inSampleSize = sample;
        try { b = BitmapFactory.decodeResource(c.getResources(), res, o); } catch (Throwable e) { b = null; }
        if (b != null) CACHE.put(key, b);
        return b;
    }

    /** Decodes ahead of time (off the main thread) so pages do not stall on their first frame. */
    static void preload(Context c, int[] res, int sizeDp) {
        for (int r : res) bitmap(c, r, Ui.dp(sizeDp));
    }

    /** A listener type's character; {@code k} as in {@link RecapStory#persona}. */
    static int typeRes(int k) {
        switch (k) {
            case 0: return R.drawable.prop_type_1;
            case 1: return R.drawable.prop_type_2;
            case 2: return R.drawable.prop_type_3;
            case 3: return R.drawable.prop_type_4;
            case 4: return R.drawable.prop_type_5;
            case 5: return R.drawable.prop_type_6;
            case 6: return R.drawable.prop_type_7;
            default: return R.drawable.prop_type_8;
        }
    }


    /**
     * The most played hour as an elevator panel: buttons 00 to 23 (numbers engraved by the app), the floor display
     * counting up to that hour, and on arrival a brass button pressed in over that hour's place.
     */
    static final class Elevator extends View {
        // picture coordinates (1024 x 1536)
        private static final float[] XS = {202, 409, 615, 822}, YS = {406, 591, 775, 956, 1139, 1316};
        private static final float W = 1024, H = 1536, BRASS = 168, DX0 = 300, DY0 = 132, DX1 = 724, DY1 = 258;
        private static final long COUNT_MS = 1500, START = 450;
        private final int peak;
        private final Bitmap panel, brass;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final android.graphics.RectF r = new android.graphics.RectF();
        private final android.graphics.Path seg = new android.graphics.Path();
        private final android.graphics.Typeface face = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL);
        private long born = -1, frozen = -1;

        /** Stops the clock at {@code ms} (to look at one moment); negative lets it run. */
        void at(long ms) { frozen = ms; invalidate(); }

        Elevator(Context c, int peak, int widthDp) {
            super(c);
            this.peak = Math.max(0, Math.min(23, peak));
            BitmapFactory.Options o = new BitmapFactory.Options();
            int px = Ui.dp(widthDp);
            o.inSampleSize = px * 2 <= 1024 ? 2 : 1;
            Bitmap a = null, b = null;
            try {
                a = BitmapFactory.decodeResource(c.getResources(), R.drawable.elev_panel, o);
                b = BitmapFactory.decodeResource(c.getResources(), R.drawable.elev_brass);
            } catch (Throwable ignored) {}
            panel = a; brass = b;
        }

        private static float clamp(float v) { return v < 0 ? 0 : v > 1 ? 1 : v; }

        @Override protected void onDraw(Canvas cv) {
            if (panel == null) return;
            long now = android.os.SystemClock.uptimeMillis();
            if (born < 0) born = now;
            long t = frozen >= 0 ? frozen : now - born;
            float k = Math.min(getWidth() / W, getHeight() / H);
            cv.save();
            cv.translate((getWidth() - W * k) / 2f, (getHeight() - H * k) / 2f);
            cv.scale(k, k);
            r.set(0, 0, W, H);
            cv.drawBitmap(panel, null, r, p);
            // where the car is: counting up from 00 to the hour, slowing as it arrives
            float u = clamp((t - START) / (float) COUNT_MS);
            float e = 1 - (1 - u) * (1 - u) * (1 - u);
            int floor = Math.round(peak * e);
            boolean arrived = u >= 1f;
            // the buttons
            p.setTypeface(face);
            p.setTextAlign(Paint.Align.CENTER);
            p.setTextSize(58);
            p.setLetterSpacing(0.02f);
            for (int h = 0; h < 24; h++) {
                float x = XS[h % 4], y = YS[h / 4];
                if (h == peak && arrived && brass != null) {
                    float a = clamp((t - START - COUNT_MS) / 260f);
                    // pressed in: a little smaller for a moment, then back
                    float press = 1f - 0.06f * (float) Math.sin(Math.min(1f, (t - START - COUNT_MS) / 420f) * Math.PI);
                    float s = BRASS * (0.9f + 0.1f * a) * press;
                    r.set(x - s / 2, y - s / 2, x + s / 2, y + s / 2);
                    p.setAlpha(Math.round(255 * a));
                    cv.drawBitmap(brass, null, r, p);
                    p.setAlpha(255);
                    if (a >= 1f) continue;
                }
                String n = String.format(java.util.Locale.US, "%02d", h);
                float by = y + 21;
                p.setColor(0x66FFFFFF);            // the lower lip of the engraving catches the light
                cv.drawText(n, x, by + 2.2f, p);
                p.setColor(0xF0221F1C);
                cv.drawText(n, x, by, p);
            }
            p.setLetterSpacing(0);
            // the floor display
            String d = String.format(java.util.Locale.US, "%02d", t < START ? 0 : floor);
            float dh = (DY1 - DY0) * 0.8f, dw = dh * 0.56f, gap = dh * 0.26f;
            float x0 = DX1 - 26 - (dw * 2 + gap), y0 = (DY0 + DY1) / 2f - dh / 2f;
            for (int i = 0; i < 2; i++) digit(cv, d.charAt(i) - '0', x0 + i * (dw + gap), y0, dw, dh);
            cv.restore();
            if (t < START + COUNT_MS + 600) postInvalidateOnAnimation();
        }

        // segments a..g as on/off for 0..9
        private static final int[] SEGS = {0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F};

        private void digit(Canvas cv, int n, float x, float y, float w, float h) {
            float th = w * 0.2f, sk = 0.1f * h;
            int on = SEGS[n];
            for (int pass = 0; pass < 2; pass++) {
                for (int sgi = 0; sgi < 7; sgi++) {
                    boolean lit = (on & (1 << sgi)) != 0;
                    if (pass == 0 && lit) continue;
                    if (pass == 1 && !lit) continue;
                    segment(sgi, x, y, w, h, th, sk);
                    if (lit) {
                        p.setColor(0x66FF2A2A);
                        p.setMaskFilter(new android.graphics.BlurMaskFilter(th * 0.9f, android.graphics.BlurMaskFilter.Blur.NORMAL));
                        cv.drawPath(seg, p);
                        p.setMaskFilter(null);
                        p.setColor(0xFFFF3B30);
                    } else p.setColor(0x12FF3B30);
                    cv.drawPath(seg, p);
                }
            }
        }

        /** One segment of a slanted seven-segment digit (a top, b top right, c bottom right, d bottom, e bottom left, f top left, g middle). */
        private void segment(int i, float x, float y, float w, float h, float th, float sk) {
            float m = y + h / 2f, g = th * 0.14f;
            float ax, ay, bx, by;   // from, to (centre line)
            switch (i) {
                case 0: ax = x; ay = y; bx = x + w; by = y; break;
                case 1: ax = x + w; ay = y; bx = x + w; by = m; break;
                case 2: ax = x + w; ay = m; bx = x + w; by = y + h; break;
                case 3: ax = x; ay = y + h; bx = x + w; by = y + h; break;
                case 4: ax = x; ay = m; bx = x; by = y + h; break;
                case 5: ax = x; ay = y; bx = x; by = m; break;
                default: ax = x; ay = m; bx = x + w; by = m;
            }
            seg.reset();
            float hw = th / 2f;
            boolean horiz = ay == by;
            if (horiz) {
                seg.moveTo(ax + g, ay); seg.lineTo(ax + hw + g, ay - hw); seg.lineTo(bx - hw - g, by - hw); seg.lineTo(bx - g, by);
                seg.lineTo(bx - hw - g, by + hw); seg.lineTo(ax + hw + g, ay + hw);
            } else {
                seg.moveTo(ax, ay + g); seg.lineTo(ax + hw, ay + hw + g); seg.lineTo(bx + hw, by - hw - g); seg.lineTo(bx, by - g);
                seg.lineTo(bx - hw, by - hw - g); seg.lineTo(ax - hw, ay + hw + g);
            }
            seg.close();
            // slant: shift each point right the higher it is
            android.graphics.Matrix mx = new android.graphics.Matrix();
            mx.setSkew(-sk / h, 0, x, y + h);
            seg.transform(mx);
        }
    }
}

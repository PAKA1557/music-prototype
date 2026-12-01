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
 * The Recap story's painted props (envelope, hourglass, LP, listener-type characters ...): each pops in, then floats
 * on its own; some carry the period's own album art in a slot of the picture (the LP's label and sleeve, the photo
 * frame), and the quiz card turns over.
 */
final class RecapProps {
    private RecapProps() {}

    /** Idle motions after the entrance. */
    static final int FLOAT = 0, SWAY = 1, PULSE = 2;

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
            default: return R.drawable.prop_mascot;   // the trendsetter, until its own picture comes
        }
    }

    /** Album art placed over a slot of the picture, in fractions of the picture's size. */
    private static final class Slot {
        final View v; final float cx, cy, w, h;
        Slot(View v, float cx, float cy, float w, float h) { this.v = v; this.cx = cx; this.cy = cy; this.w = w; this.h = h; }
    }

    /**
     * One prop. The outer frame is what the page lays out (and what the story's rise-in moves); the inner body does
     * the pop, the float and the flip, so the two never fight over the same property.
     */
    static final class Prop extends FrameLayout {
        final int sizePx;
        private final Body body;
        private final ImageView img;
        private ImageView back;
        private final int motion;
        private final float phase = (float) (Math.random() * Math.PI * 2);
        private final List<Animator> running = new ArrayList<>();
        private long delay = 120;

        Prop(Context c, int res, int sizeDp, int motion) {
            super(c);
            sizePx = Ui.dp(sizeDp);
            this.motion = motion;
            setClipChildren(false);
            setClipToPadding(false);
            body = new Body(c);
            body.setClipChildren(false);
            addView(body, new LayoutParams(sizePx, sizePx));
            img = new ImageView(c);
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            img.setImageBitmap(bitmap(c, res, sizePx));
            body.addView(img, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            setLayoutParams(new ViewGroup.LayoutParams(sizePx, sizePx));
        }

        Prop delay(long ms) { delay = ms; return this; }

        /** Album art over a rectangular slot, optionally turned by {@code deg}. */
        Prop art(String url, float cx, float cy, float w, float h, float radiusDp, float deg) {
            Img.ArtView a = new Img.ArtView(getContext(), radiusDp);
            a.setRotation(deg);
            body.slots.add(new Slot(a, cx, cy, w, h));
            body.addView(a);
            a.setUrl(url);
            return this;
        }

        /** Album art over a round slot (a record label) that turns like a playing record. */
        Prop label(String url, float cx, float cy, float d) {
            Img.ArtView a = new Img.ArtView(getContext(), 0);
            a.circle = true;
            a.radius = d * sizePx / 2f;
            body.slots.add(new Slot(a, cx, cy, d, d));
            body.addView(a);
            a.setUrl(url);
            ObjectAnimator spin = ObjectAnimator.ofFloat(a, View.ROTATION, 0f, 360f);
            spin.setDuration(5200);
            spin.setInterpolator(new LinearInterpolator());
            spin.setRepeatCount(ValueAnimator.INFINITE);
            running.add(spin);
            return this;
        }

        /** A second picture shown first (the card's back); {@link #flip} turns it over to the main picture. */
        Prop back(int res) {
            back = new ImageView(getContext());
            back.setScaleType(ImageView.ScaleType.FIT_CENTER);
            back.setImageBitmap(bitmap(getContext(), res, sizePx));
            body.addView(back, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            img.setVisibility(INVISIBLE);
            return this;
        }

        /** Turns the card over (back to front); {@code done} runs once the front faces the viewer. */
        void flip(Runnable done) {
            if (back == null || back.getVisibility() != VISIBLE) { if (done != null) done.run(); return; }
            body.setCameraDistance(sizePx * 12f);
            body.animate().rotationY(90f).setDuration(200).setInterpolator(Ui.ACCEL).withEndAction(() -> {
                back.setVisibility(INVISIBLE);
                img.setVisibility(VISIBLE);
                body.setRotationY(-90f);
                body.animate().rotationY(0f).setDuration(320).setInterpolator(new Ui.Overshoot(1.6f)).withEndAction(done).start();
            }).start();
        }

        /** A quick no-no shake (wrong answer). */
        void shake() {
            Ui.animate(0f, 1f, 420, new LinearInterpolator(), a -> {
                float t = (float) a.getAnimatedValue();
                body.setTranslationX((float) Math.sin(t * Math.PI * 6) * Ui.dpf(8) * (1 - t));
            });
        }

        /** A happy hop (right answer). */
        void hop() {
            body.animate().scaleX(1.12f).scaleY(1.12f).setDuration(140).setInterpolator(Ui.DECEL).withEndAction(() ->
                    body.animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(new Ui.Overshoot(2.2f)).start()).start();
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            body.setPivotX(sizePx / 2f);
            body.setPivotY(motion == SWAY ? sizePx * 0.92f : sizePx / 2f);
            body.setAlpha(0f);
            body.setScaleX(0.55f);
            body.setScaleY(0.55f);
            body.setRotation(-9f);
            body.animate().alpha(1f).scaleX(1f).scaleY(1f).rotation(0f).setStartDelay(delay).setDuration(620)
                    .setInterpolator(new Ui.Overshoot(1.8f)).setListener(new AnimatorListenerAdapter() {
                        @Override public void onAnimationEnd(Animator a) {
                            body.animate().setListener(null);
                            if (isAttachedToWindow()) idle();
                        }
                    }).start();
            for (Animator a : running) a.start();
        }

        @Override protected void onDetachedFromWindow() {
            for (Animator a : running) a.cancel();
            running.clear();
            body.animate().cancel();
            super.onDetachedFromWindow();
        }

        private void idle() {
            ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
            a.setDuration(motion == PULSE ? 1800 : 3400);
            a.setRepeatCount(ValueAnimator.INFINITE);
            a.setInterpolator(new LinearInterpolator());
            final float amp = Ui.dpf(Math.max(4f, sizePx / Ui.dpf(1) * 0.035f));
            a.addUpdateListener(v -> {
                double t = (float) v.getAnimatedValue() * Math.PI * 2 + phase;
                switch (motion) {
                    case SWAY:
                        body.setRotation((float) Math.sin(t) * 4.5f);
                        body.setTranslationY((float) Math.abs(Math.sin(t)) * -amp * 0.3f);
                        break;
                    case PULSE:
                        float s = 1f + 0.035f * (float) Math.sin(t);
                        body.setScaleX(s);
                        body.setScaleY(s);
                        body.setRotation((float) Math.sin(t * 0.5) * 2f);
                        break;
                    default:
                        body.setTranslationY((float) Math.sin(t) * amp);
                        body.setRotation((float) Math.sin(t + 1.1) * 2.2f);
                }
            });
            a.start();
            running.add(a);
        }
    }

    /** Lays the art slots out by their fractions of the picture. */
    private static final class Body extends FrameLayout {
        final List<Slot> slots = new ArrayList<>();

        Body(Context c) { super(c); }

        @Override protected void onMeasure(int w, int h) {
            super.onMeasure(w, h);
            int s = getMeasuredWidth();
            for (Slot sl : slots) sl.v.measure(MeasureSpec.makeMeasureSpec(Math.round(sl.w * s), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(Math.round(sl.h * s), MeasureSpec.EXACTLY));
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            super.onLayout(changed, l, t, r, b);
            int s = r - l;
            for (Slot sl : slots) {
                int w = Math.round(sl.w * s), h = Math.round(sl.h * s);
                int x = Math.round(sl.cx * s - w / 2f), y = Math.round(sl.cy * s - h / 2f);
                sl.v.layout(x, y, x + w, y + h);
            }
        }
    }

    // ------------------------------------------------------------------ the keyboard player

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

    /**
     * The keyboard player (prop_piano), playing: both forearms are cut out of the one picture and pressed in turn
     * around the elbows, the hands keeping their shape (like a rigged model); every press sends a note up off the keys.
     */
    static final class Player extends View {
        // picture coordinates (1254 px): where the arm cut-outs (prop_piano_l / _r, skin only) sit, and the elbow pivots
        private static final float LX = 227, LY = 575, RX = 608, RY = 563;
        /** Where the face patches (same face, other expressions) sit on the picture, and their size. */
        private static final float FX = 518, FY = 244, FW = 187;
        /**
         * The face on each beat of a 24-beat cycle: 0 the picture's own, 1 eyes closed, 2 singing, 3 eyes open. Each is
         * held for a while and they cross-fade, so the face never flickers.
         */
        private static final int[] FACES = {0, 0, 0, 0, 0, 0, 1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 1, 1, 1, 1, 3, 3, 3, 3};
        private static final long FADE_MS = 260;
        private static final float LPX = 250, LPY = 655, RPX = 598, RPY = 605;
        /** Which hands press on each beat: 1 left, 2 right, 3 both. */
        private static final int[] BEATS = {1, 2, 1, 2, 3, 2, 1, 2, 1, 1, 2, 3};
        private static final long BEAT_MS = 300;

        private final Bitmap base;
        private Bitmap left, right;
        private final Bitmap[] faces = new Bitmap[4];
        private final float k;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint np = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Matrix mx = new android.graphics.Matrix();
        private final long born = System.currentTimeMillis();
        private final List<float[]> notes = new ArrayList<>();   // x, y, born, kind
        private int lastBeat = -1;
        private final java.util.Random rnd = new java.util.Random(7);

        Player(Context c, int sizeDp) {
            super(c);
            base = bitmap(c, R.drawable.prop_piano, Ui.dp(sizeDp));
            k = base == null ? 1f : base.getWidth() / 1254f;
            // the cut-outs at the same scale as the picture
            left = bitmap(c, R.drawable.prop_piano_l, Math.round(Ui.dp(sizeDp) * 309 / 1254f));
            right = bitmap(c, R.drawable.prop_piano_r, Math.round(Ui.dp(sizeDp) * 297 / 1254f));
            int fpx = Math.round(Ui.dp(sizeDp) * FW / 1254f);
            faces[1] = bitmap(c, R.drawable.prop_piano_face_closed, fpx);
            faces[2] = bitmap(c, R.drawable.prop_piano_face_sing, fpx);
            faces[3] = bitmap(c, R.drawable.prop_piano_face_open, fpx);
            np.setTypeface(Ui.heavy);
            np.setTextAlign(Paint.Align.CENTER);
        }


        /** How far a hand is pressed (0..1) at {@code ms}: quick down, slower up. */
        private static float press(long ms, int hand) {
            long beat = ms / BEAT_MS;
            float f = (ms % BEAT_MS) / (float) BEAT_MS;
            if ((BEATS[(int) (beat % BEATS.length)] & hand) == 0) return 0f;
            return f < 0.25f ? f / 0.25f : (float) Math.pow(1 - (f - 0.25f) / 0.75f, 2);
        }

        @Override protected void onDraw(android.graphics.Canvas cv) {
            if (base == null) return;
            long ms = System.currentTimeMillis() - born;
            float s = Math.min(getWidth(), getHeight()) / (float) base.getWidth();
            float ox = (getWidth() - base.getWidth() * s) / 2f, oy = (getHeight() - base.getHeight() * s) / 2f;
            // a little nod with the beat
            float nod = (press(ms, 1) + press(ms, 2)) * 0.5f;
            cv.save();
            cv.translate(ox, oy + nod * Ui.dpf(1.5f));
            cv.scale(s, s);
            cv.drawBitmap(base, 0, 0, p);
            int beatNo = (int) (ms / BEAT_MS);
            int fi = FACES[beatNo % FACES.length];
            // the face held so far, and when this one began: fade from that to this
            int start = beatNo;
            while (start > 0 && FACES[(start - 1) % FACES.length] == fi && beatNo - start < FACES.length) start--;
            int pf = start > 0 ? FACES[(start - 1) % FACES.length] : 0;
            float a = Math.min(1f, (ms - start * BEAT_MS) / (float) FADE_MS);
            if (pf != fi && pf != 0) drawFace(cv, faces[pf], fi == 0 ? 1f - a : 1f);
            if (fi != 0) drawFace(cv, faces[fi], pf == fi ? 1f : a);
            drawArm(cv, left, LX, LY, 309, LPX, LPY, press(ms, 1));
            drawArm(cv, right, RX, RY, 297, RPX, RPY, press(ms, 2));
            cv.restore();
            int beat = (int) (ms / BEAT_MS);
            if (beat != lastBeat) {
                lastBeat = beat;
                int b = BEATS[beat % BEATS.length];
                if ((b & 1) != 0) spawn(470, 730);
                if ((b & 2) != 0) spawn(820, 670);
            }
            drawNotes(cv, ms, s, ox, oy);
            postInvalidateOnAnimation();
        }

        private final android.graphics.RectF dst = new android.graphics.RectF();

        private void drawFace(android.graphics.Canvas cv, Bitmap face, float alpha) {
            if (face == null || alpha <= 0f) return;
            dst.set(FX * k, FY * k, (FX + FW) * k, (FY + FW * face.getHeight() / face.getWidth()) * k);
            p.setAlpha(Math.round(255 * alpha));
            cv.drawBitmap(face, null, dst, p);
            p.setAlpha(255);
        }

        /** One forearm, turned down around the elbow and pushed onto the keys by {@code f} (0..1). */
        private void drawArm(android.graphics.Canvas cv, Bitmap arm, float x, float y, float w, float px, float py, float f) {
            if (arm == null) return;
            float h = w * arm.getHeight() / arm.getWidth();
            cv.save();
            cv.rotate(3.2f * f, px * k, py * k);
            cv.translate(0, 5f * k * f);
            dst.set(x * k, y * k, (x + w) * k, (y + h) * k);
            cv.drawBitmap(arm, null, dst, p);
            cv.restore();
        }

        private void spawn(float x, float y) {
            notes.add(new float[]{x + (rnd.nextFloat() - 0.5f) * 80, y, System.currentTimeMillis() - born, rnd.nextInt(3)});
            if (notes.size() > 14) notes.remove(0);
        }

        private static final int[] NOTE_COLORS = {0xFFE8304A, 0xFF9B7CFF, 0xFFFF8FA3};
        private static final String[] NOTE_GLYPHS = {"♪", "♫", "♩"};

        private void drawNotes(android.graphics.Canvas cv, long ms, float s, float ox, float oy) {
            for (int i = notes.size() - 1; i >= 0; i--) {
                float[] n = notes.get(i);
                float age = (ms - n[2]) / 1400f;
                if (age >= 1f) { notes.remove(i); continue; }
                float x = ox + (n[0] * k + (float) Math.sin(age * 6 + n[0]) * 18 * k) * s;
                float y = oy + (n[1] * k - age * 420 * k) * s;
                int kind = (int) n[3];
                np.setColor(NOTE_COLORS[kind]);
                np.setAlpha(Math.round(255 * (age < 0.15f ? age / 0.15f : 1f - (age - 0.15f) / 0.85f)));
                np.setTextSize(Ui.dpf(22 + kind * 3) * (0.8f + age * 0.5f));
                cv.drawText(NOTE_GLYPHS[kind], x, y, np);
            }
        }
    }

    // ------------------------------------------------------------------ slot positions in the pictures

    /** The LP (prop_top_song): sleeve front, and the record's label. */
    static Prop lp(Context c, String url, int sizeDp) {
        return new Prop(c, R.drawable.prop_top_song, sizeDp, FLOAT)
                .art(url, 0.319f, 0.512f, 0.35f, 0.35f, 6, -5f)
                .label(url, 0.682f, 0.500f, 0.204f);
    }

    /** The photo frame (prop_summary) holding a picture. */
    static Prop frame(Context c, String url, int sizeDp) {
        return new Prop(c, R.drawable.prop_summary, sizeDp, SWAY)
                .art(url, 0.483f, 0.442f, 0.445f, 0.412f, 3, 0f);
    }
}

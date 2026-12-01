package com.oneuibook.prism;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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
            default: return R.drawable.prop_type_7;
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

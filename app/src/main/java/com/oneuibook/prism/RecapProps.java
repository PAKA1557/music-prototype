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
            case 7: return R.drawable.prop_type_8;
            case 8: return R.drawable.prop_type_9;
            default: return R.drawable.prop_type_9;
        }
    }


    }

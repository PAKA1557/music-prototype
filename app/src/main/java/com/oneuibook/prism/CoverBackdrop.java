package com.oneuibook.prism;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Album covers as decoration at the top of a page: one across the whole width, or staggered columns of several.
 * They run out into the page's own colour and scroll away with it; nothing here can be tapped.
 */
final class CoverBackdrop extends Drawable {
    private static final float[] STAGGER = {-0.35f, -0.75f, -0.15f};
    private final boolean single;
    private final int width, height;
    private final List<RectF> cells = new ArrayList<>();
    private final BitmapShader[] art;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private Shader top, fade;
    private final float dimmed;
    private final int titleBottom;

    /** How tall the covers reach, from the very top of the screen. */
    static int height(boolean single, int width) {
        return single ? (int) Math.min(width, Ui.screenH * 0.6f) : Ui.statusInset + (int) Math.min(Ui.dp(400), Ui.screenH * 0.5f);
    }

    /** @param titleBottom the covers are dimmed down to here, for the title on them */
    CoverBackdrop(List<String> urls, boolean single, int width, int titleBottom) {
        this.single = single;
        this.width = width;
        height = height(single, width);
        if (single) {
            cells.add(new RectF(0, 0, width, height));
        } else {
            int cols = Math.max(3, Math.round(width / Ui.dpf(131)));
            float gap = Ui.dpf(8), w = (width - gap * (cols - 1)) / cols * 1.08f, x0 = (width - w * cols - gap * (cols - 1)) / 2;
            for (int row = 0; row * (w + gap) - 0.75f * w < height; row++) for (int col = 0; col < cols; col++) {
                float x = x0 + col * (w + gap), y = STAGGER[col % 3] * w + row * (w + gap);
                if (y < height) cells.add(new RectF(x, y, x + w, y + w));
            }
        }
        dimmed = titleBottom + Ui.dpf(64);
        this.titleBottom = titleBottom;
        setPageColor(Ui.bg());
        art = new BitmapShader[cells.size()];
        List<String> l = new ArrayList<>(new LinkedHashSet<>(urls));
        for (int i = 0; i < art.length && !l.isEmpty(); i++) {
            final int at = i;
            Img.load(l.get(i % l.size()), (int) cells.get(i).width(), b -> { if (b != null) { art[at] = shader(b, cells.get(at)); invalidateSelf(); } });
        }
    }

    /** The colour the covers run out into. */
    void setPageColor(int bg) {
        int clear = bg & 0xFFFFFF;
        top = new LinearGradient(0, 0, 0, dimmed, new int[]{0xB0000000 | clear, 0x80000000 | clear, clear}, new float[]{0f, titleBottom / dimmed, 1f}, Shader.TileMode.CLAMP);
        fade = new LinearGradient(0, height * 0.42f, 0, height, new int[]{clear, 0xC0000000 | clear, bg}, new float[]{0f, 0.62f, 1f}, Shader.TileMode.CLAMP);
        invalidateSelf();
    }

    /** The bitmap filling the cell, cropped around its centre. */
    private static BitmapShader shader(Bitmap b, RectF r) {
        float s = Math.max(r.width() / b.getWidth(), r.height() / b.getHeight());
        Matrix m = new Matrix();
        m.setScale(s, s);
        m.postTranslate(r.centerX() - b.getWidth() * s / 2, r.centerY() - b.getHeight() * s / 2);
        BitmapShader sh = new BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
        sh.setLocalMatrix(m);
        return sh;
    }

    @Override public void draw(Canvas c) {
        c.save();
        c.clipRect(0, 0, width, height);
        float r = single ? 0 : Ui.dpf(14);
        for (int i = 0; i < art.length; i++) {
            if (art[i] == null) continue;
            paint.setShader(art[i]);
            c.drawRoundRect(cells.get(i), r, r, paint);
        }
        paint.setShader(top);
        c.drawRect(0, 0, width, dimmed, paint);
        paint.setShader(fade);
        c.drawRect(0, height * 0.42f, width, height, paint);
        c.restore();
    }

    @Override public void setAlpha(int a) {}
    @Override public void setColorFilter(ColorFilter f) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}

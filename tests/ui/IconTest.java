package com.oneuibook.prism;

import static org.junit.Assert.*;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.drawable.AdaptiveIconDrawable;
import android.graphics.drawable.Drawable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import java.io.File;
import java.io.FileOutputStream;

/** Renders the launcher icon (circle + squircle masks, themed) to PNGs for a visual check. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class IconTest {
    @Test public void launcherIconRenders() throws Exception {
        File out = new File(System.getProperty("prism.output"));
        out.mkdirs();
        android.content.Context c = RuntimeEnvironment.getApplication();
        Drawable d = c.getDrawable(R.mipmap.ic_launcher_classic);
        assertTrue(d instanceof AdaptiveIconDrawable);
        AdaptiveIconDrawable a = (AdaptiveIconDrawable) d;
        int s = 432;
        for (String mask : new String[]{"circle", "squircle"}) {
            Bitmap b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(b);
            Path p = new Path();
            if (mask.equals("circle")) p.addCircle(s / 2f, s / 2f, s / 2f, Path.Direction.CW);
            else p.addRoundRect(0, 0, s, s, s * 0.225f, s * 0.225f, Path.Direction.CW);
            cv.clipPath(p);
            // adaptive layers are 108dp with the visible 72dp in the middle: draw at 1.5x and centre
            int full = s * 108 / 72, off = (full - s) / 2;
            a.getBackground().setBounds(-off, -off, full - off, full - off);
            a.getForeground().setBounds(-off, -off, full - off, full - off);
            a.getBackground().draw(cv);
            a.getForeground().draw(cv);
            try (FileOutputStream o = new FileOutputStream(new File(out, "icon_" + mask + ".png"))) { b.compress(Bitmap.CompressFormat.PNG, 100, o); }
        }
        Drawable mono = a.getMonochrome();
        assertNotNull(mono);
        Bitmap mb = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas mc = new Canvas(mb);
        mc.drawColor(0xFF3A4A5C);
        int full = s * 108 / 72, off = (full - s) / 2;
        mono.setBounds(-off, -off, full - off, full - off);
        mono.draw(mc);
        try (FileOutputStream o = new FileOutputStream(new File(out, "icon_themed.png"))) { mb.compress(Bitmap.CompressFormat.PNG, 100, o); }
    }
}

package com.oneuibook.prism;

import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.provider.MediaStore;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

/**
 * The year's nine artists as an altarpiece. The app cannot paint portraits, so it writes the request, the listener has a
 * picture made with any image AI from the sample, and picks the result here. The picture belongs to one year and to the
 * nine names it was made for: once the ranking says something else, it is not shown.
 */
final class RecapAltar {
    private RecapAltar() {}

    /** The size of the picture; the card lights its nine panels at fixed places in it. */
    static final int W = 1122, H = 1402;
    static final int REQUEST = 80;
    /** Where each artist's panel lies, first place first: {left, top, right, bottom}. */
    static final float[][] PANELS = {
            {372, 560, 750, 1210}, {48, 55, 345, 512}, {788, 55, 1076, 512}, {384, 60, 562, 300}, {562, 60, 750, 300},
            {48, 560, 300, 885}, {820, 560, 1076, 885}, {48, 926, 330, 1346}, {800, 926, 1076, 1346}};

    private static File file(Context c, int year) { return new File(c.getFilesDir(), "recap_altar_" + year + ".jpg"); }

    private static String key(int year) { return "recap_altar_" + year; }

    static boolean possible(RecapStats.Report r) { return r.period.kind == RecapStats.YEAR && r.topArtists.size() >= 9; }

    /** The picture made for this very ranking, or null. */
    static File picture(Context c, RecapStats.Report r) {
        if (!possible(r)) return null;
        File f = file(c, r.period.year);
        return f.exists() && String.join("\n", RecapData.nine(r)).equals(MainActivity.prefs(c).getString(key(r.period.year), "")) ? f : null;
    }

    /** There is a picture of this year, made for another ranking. */
    static boolean outdated(Context c, RecapStats.Report r) { return file(c, r.period.year).exists() && picture(c, r) == null; }

    static String request(Context c, List<String> nine) {
        Object[] n = nine.toArray();
        return c.getString(R.string.rc_altar_request, n);
    }

    static boolean save(Context c, int year, List<String> nine, Bitmap b) {
        File f = file(c, year), part = new File(f.getPath() + ".part");
        try (FileOutputStream o = new FileOutputStream(part)) {
            if (!b.compress(Bitmap.CompressFormat.JPEG, 92, o)) return false;
        } catch (Exception e) { part.delete(); return false; }
        if (!part.renameTo(f)) { part.delete(); return false; }
        MainActivity.prefs(c).edit().putString(key(year), String.join("\n", nine)).apply();
        return true;
    }

    static void remove(Context c, int year) {
        file(c, year).delete();
        MainActivity.prefs(c).edit().remove(key(year)).apply();
    }

    private static Bitmap sample(Context c) {
        try (InputStream in = c.getAssets().open("recap/" + RecapWeb.SAMPLE_ALTAR)) { return BitmapFactory.decodeStream(in); } catch (Exception e) { return null; }
    }

    /** The row on the year's report that leads here. */
    static View entry(MainActivity m, RecapStats.Report r) {
        LinearLayout box = RecapUi.card(m);
        boolean have = picture(m, r) != null;
        box.addView(Ui.text(m, m.getString(R.string.rc_altar_title), 16f, Ui.bold, Ui.text()));
        TextView note = RecapUi.wrap(Ui.text(m, m.getString(have ? R.string.rc_altar_have : outdated(m, r) ? R.string.rc_altar_outdated : R.string.rc_altar_entry), 13.5f, Ui.regular, Ui.text2()));
        note.setPadding(0, Ui.dp(4), 0, 0);
        box.addView(note);
        box.setLayoutParams(RecapUi.cardLp());
        Ui.press(box, 0.98f);
        box.setOnClickListener(v -> m.push(new MakePage(m, r)));
        return box;
    }

    /** The step to take, and the other one beside it. */
    private static View pair(Context c, int topDp, String a, View.OnClickListener onA, String b, View.OnClickListener onB) {
        LinearLayout r = new LinearLayout(c);
        r.setPadding(0, Ui.dp(topDp), 0, 0);
        for (int i = 0; i < 2; i++) {
            TextView p = RecapUi.pill(c, i == 0 ? a : b, i == 0 ? Ui.ACCENT : Ui.chip(), i == 0 ? 0xFFFFFFFF : Ui.text());
            p.setSingleLine(false);
            p.setMinHeight(Ui.dp(46));
            p.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(10), Ui.dp(6));
            p.setOnClickListener(i == 0 ? onA : onB);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i == 1) lp.leftMargin = Ui.dp(8);
            r.addView(p, lp);
        }
        return r;
    }

    // ------------------------------------------------------------------ the page

    static final class MakePage extends Page {
        private final RecapStats.Report rep;
        private final List<String> nine;

        MakePage(MainActivity m, RecapStats.Report r) {
            super(m, m.getString(R.string.rc_altar_title), true);
            rep = r;
            nine = RecapData.nine(r);
            back = true;
            headerIcons = new int[0];
        }

        private TextView step(LinearLayout box, int title, int text) {
            box.addView(Ui.text(main, main.getString(title), 16f, Ui.bold, Ui.text()));
            TextView t = RecapUi.wrap(Ui.text(main, main.getString(text), 14f, Ui.regular, Ui.text2()));
            t.setPadding(0, Ui.dp(4), 0, Ui.dp(12));
            box.addView(t);
            return t;
        }

        @Override void build() {
            MainActivity m = main;
            File have = picture(m, rep);
            if (have != null) {
                LinearLayout box = RecapUi.card(m);
                ImageView v = new ImageView(m);
                v.setAdjustViewBounds(true);
                v.setContentDescription(m.getString(R.string.rc_altar_title));
                box.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                Spotify.IO.execute(() -> { Bitmap b = BitmapFactory.decodeFile(have.getPath()); Spotify.MAIN.post(() -> v.setImageBitmap(b)); });
                TextView t = RecapUi.wrap(Ui.text(m, m.getString(R.string.rc_altar_have), 14f, Ui.regular, Ui.text2()));
                t.setPadding(0, Ui.dp(12), 0, 0);
                box.addView(t);
                box.addView(pair(m, 12, m.getString(R.string.rc_altar_play), x -> RecapStory.open(m, rep, null),
                        m.getString(R.string.rc_altar_remove), x -> { remove(m, rep.period.year); rebuild(); }));
                content.addView(box, RecapUi.cardLp());
            } else if (outdated(m, rep)) {
                LinearLayout box = RecapUi.card(m);
                box.addView(RecapUi.wrap(Ui.text(m, m.getString(R.string.rc_altar_outdated), 14f, Ui.medium, Ui.text())));
                content.addView(box, RecapUi.cardLp());
            }

            LinearLayout ask = RecapUi.card(m);
            step(ask, R.string.rc_altar_step1, R.string.rc_altar_step1_text);
            TextView text = RecapUi.wrap(Ui.text(m, request(m, nine), 13f, Ui.regular, Ui.text()));
            text.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
            text.setBackground(Ui.round(Ui.chip(), 16));
            text.setTextIsSelectable(true);
            ask.addView(text, Widgets.MW);
            ask.addView(pair(m, 12, m.getString(R.string.rc_altar_copy), v -> { copy(m); Toast.makeText(m, R.string.rc_altar_copied, Toast.LENGTH_SHORT).show(); },
                    m.getString(R.string.rc_altar_send), v -> send(m)));
            content.addView(ask, RecapUi.cardLp());

            LinearLayout get = RecapUi.card(m);
            step(get, R.string.rc_altar_step2, rep.ongoing ? R.string.rc_altar_step2_ongoing : R.string.rc_altar_step2_text);
            TextView pick = RecapUi.pill(m, m.getString(R.string.rc_altar_pick), Ui.ACCENT, 0xFFFFFFFF);
            pick.setOnClickListener(v -> m.pickImage(REQUEST, uri -> m.push(new FitPage(m, rep, uri, MakePage.this))));
            get.addView(pick, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(46)));
            content.addView(get, RecapUi.cardLp());
        }

        private void copy(MainActivity m) {
            ClipboardManager cm = (ClipboardManager) m.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText(m.getString(R.string.rc_altar_title), request(m, nine)));
        }

        /** The sample into Pictures/NowAndThen, and with the request to the app the listener chooses. */
        private void send(MainActivity m) {
            copy(m);   // many apps take only the picture
            Spotify.IO.execute(() -> {
                Uri uri = null;
                Bitmap b = sample(m);
                try {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Images.Media.DISPLAY_NAME, "recap-sample-" + System.currentTimeMillis() + ".png");
                    v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                    v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/NowAndThen");
                    if (b != null) uri = m.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                    if (uri != null) try (OutputStream os = m.getContentResolver().openOutputStream(uri)) { b.compress(Bitmap.CompressFormat.PNG, 100, os); }
                } catch (Exception e) { uri = null; }
                final Uri saved = uri;
                Spotify.MAIN.post(() -> {
                    if (m.isFinishing()) return;
                    if (saved == null) { Toast.makeText(m, R.string.action_failed, Toast.LENGTH_SHORT).show(); return; }
                    Toast.makeText(m, R.string.rc_altar_sent, Toast.LENGTH_LONG).show();
                    Intent i = new Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, saved).putExtra(Intent.EXTRA_TEXT, request(m, nine)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    try { m.startActivity(Intent.createChooser(i, m.getString(R.string.rc_altar_send))); } catch (Exception ignored) {}
                });
            });
        }
    }

    // ------------------------------------------------------------------ fitting the picture to the panels

    static final class FitPage extends Page {
        private final RecapStats.Report rep;
        private final Uri uri;
        private final MakePage from;

        FitPage(MainActivity m, RecapStats.Report r, Uri uri, MakePage from) {
            super(m, m.getString(R.string.rc_altar_fit), true);
            rep = r; this.uri = uri; this.from = from;
            back = true;
            headerIcons = new int[0];
        }

        @Override void build() {
            MainActivity m = main;
            TextView how = RecapUi.wrap(Ui.text(m, m.getString(R.string.rc_altar_fit_text), 14f, Ui.regular, Ui.text2()));
            how.setPadding(Ui.dp(18), 0, Ui.dp(18), Ui.dp(12));
            content.addView(how);
            FitView view = new FitView(m);
            int w = Math.min(Ui.dp(460), (getWidth() > 0 ? getWidth() : Ui.screenW) - Ui.dp(32));
            LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(w, Math.round(w * H / (float) W));
            vl.gravity = Gravity.CENTER_HORIZONTAL;
            content.addView(view, vl);
            LinearLayout row = new LinearLayout(m);
            row.setPadding(Ui.dp(16), 0, Ui.dp(16), 0);
            View b = pair(m, 14, m.getString(R.string.rc_altar_use), v -> use(m, view), m.getString(R.string.rc_altar_reset), v -> view.reset());
            row.addView(b, Widgets.MW);
            content.addView(row, Widgets.MW);
            Spotify.IO.execute(() -> {
                Bitmap p = null;
                try {
                    p = ImageDecoder.decodeBitmap(ImageDecoder.createSource(m.getContentResolver(), uri), (d, info, src) -> {
                        d.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                        int most = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                        if (most > 2400) d.setTargetSampleSize((most + 2399) / 2400);
                    });
                } catch (Exception | OutOfMemoryError ignored) {}
                final Bitmap got = p;
                Spotify.MAIN.post(() -> {
                    if (got == null) { Toast.makeText(m, R.string.action_failed, Toast.LENGTH_SHORT).show(); return; }
                    view.set(got);
                });
            });
        }

        private boolean busy;

        private void use(MainActivity m, FitView view) {
            if (busy || view.picture == null) return;
            busy = true;
            Bitmap out = view.result();
            Spotify.IO.execute(() -> {
                boolean ok = save(m, rep.period.year, RecapData.nine(rep), out);
                Spotify.MAIN.post(() -> {
                    busy = false;
                    Toast.makeText(m, ok ? R.string.rc_altar_done : R.string.action_failed, Toast.LENGTH_LONG).show();
                    if (!ok || m.currentPage() != this) return;
                    from.rebuild();
                    m.pop();
                });
            });
        }
    }

    /** The picture under the outlines of the nine panels: one finger moves it, two make it larger or smaller. */
    static final class FitView extends View {
        Bitmap picture;
        private final Paint pic = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG), num = new Paint(Paint.ANTI_ALIAS_FLAG);
        /** Picture to panels: scale and place, in the finished picture's pixels. */
        private float scale = 1, dx, dy;
        private float px, py, spread;
        private int fingers;

        FitView(Context c) {
            super(c);
            line.setStyle(Paint.Style.STROKE);
            num.setTypeface(Ui.bold);
            num.setTextAlign(Paint.Align.CENTER);
            setContentDescription(c.getString(R.string.rc_altar_fit_text));
        }

        void set(Bitmap b) { picture = b; reset(); }

        /** Covers the whole frame, centred: exactly right when the picture kept the sample's shape. */
        void reset() {
            if (picture == null) return;
            scale = Math.max(W / (float) picture.getWidth(), H / (float) picture.getHeight());
            dx = (W - picture.getWidth() * scale) / 2;
            dy = (H - picture.getHeight() * scale) / 2;
            invalidate();
        }

        private Matrix place() { Matrix m = new Matrix(); m.setScale(scale, scale); m.postTranslate(dx, dy); return m; }

        /** The picture never leaves a gap at the edge. */
        private void hold() {
            float least = Math.max(W / (float) picture.getWidth(), H / (float) picture.getHeight());
            scale = Math.max(least, Math.min(least * 3, scale));
            dx = Math.min(0, Math.max(W - picture.getWidth() * scale, dx));
            dy = Math.min(0, Math.max(H - picture.getHeight() * scale, dy));
        }

        Bitmap result() {
            Bitmap b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888);
            new Canvas(b).drawBitmap(picture, place(), pic);
            return b;
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (picture == null) return false;
            getParent().requestDisallowInterceptTouchEvent(true);
            int act = e.getActionMasked(), skip = act == MotionEvent.ACTION_POINTER_UP ? e.getActionIndex() : -1, n = 0;
            float x = 0, y = 0, d = 0, k = W / (float) getWidth();
            for (int i = 0; i < e.getPointerCount(); i++) if (i != skip) { x += e.getX(i) * k; y += e.getY(i) * k; n++; }
            if (n == 0) return true;
            x /= n; y /= n;
            for (int i = 0; i < e.getPointerCount(); i++) if (i != skip) d += Math.hypot(e.getX(i) * k - x, e.getY(i) * k - y) / n;
            if (act == MotionEvent.ACTION_MOVE && n == fingers) {
                float s = n > 1 && spread > 10 && d > 10 ? d / spread : 1, was = scale;
                scale *= s;
                float least = Math.max(W / (float) picture.getWidth(), H / (float) picture.getHeight());
                scale = Math.max(least, Math.min(least * 3, scale));
                s = scale / was;
                dx = x - (px - dx) * s;
                dy = y - (py - dy) * s;
                hold();
                invalidate();
            }
            px = x; py = y; spread = d; fingers = n;
            return true;
        }

        @Override protected void onDraw(Canvas cv) {
            float k = getWidth() / (float) W;
            cv.scale(k, k);
            cv.clipRect(0, 0, W, H);
            cv.drawColor(0xFF2A2620);
            if (picture != null) cv.drawBitmap(picture, place(), pic);
            RectF r = new RectF();
            for (int i = 0; i < PANELS.length; i++) {
                float[] p = PANELS[i];
                r.set(p[0], p[1], p[2], p[3]);
                line.setColor(0x99000000); line.setStrokeWidth(4.5f / k);
                cv.drawRoundRect(r, 26, 26, line);
                line.setColor(0xFFFFE9B0); line.setStrokeWidth(2 / k);
                cv.drawRoundRect(r, 26, 26, line);
                float cx = p[0] + 38, cy = (p[1] + p[3]) / 2;   // clear of the name plates
                num.setColor(0xE6201A12);
                cv.drawCircle(cx, cy, 30, num);
                num.setColor(0xFFFFE9B0);
                num.setTextSize(36);
                cv.drawText(String.valueOf(i + 1), cx, cy + 13, num);
            }
        }
    }
}

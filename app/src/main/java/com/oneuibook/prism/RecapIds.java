package com.oneuibook.prism;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Listener IDs: each time a month, season or year of listening ends, an ID card of that period's listener type is
 * issued (a year's one is the gold edition). Eight types to collect; the page shows them as a set and the history.
 */
final class RecapIds {
    private RecapIds() {}

    private static final String PREF = "rc_ids";

    static final class Entry {
        int kind, year, sub, type;
        long issued;

        String key() { return kind + ":" + year + ":" + sub; }

        RecapStats.Period period() {
            switch (kind) {
                case RecapStats.MONTH: return RecapStats.month(year, sub);
                case RecapStats.SEASON: return RecapStats.season(year, sub);
                default: return RecapStats.year(year);
            }
        }
    }

    static synchronized List<Entry> all(Context c) {
        List<Entry> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(MainActivity.prefs(c).getString(PREF, "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Entry e = new Entry();
                e.kind = o.getInt("kind"); e.year = o.getInt("y"); e.sub = o.getInt("s"); e.type = o.getInt("t");
                e.issued = o.optLong("at");
                if (e.type >= 0 && e.type < RecapStory.TYPES) out.add(e);
            }
        } catch (Exception ignored) {}
        out.sort((x, y) -> Long.compare(y.period().end, x.period().end));
        return out;
    }

    private static synchronized void save(Context c, List<Entry> list) {
        JSONArray a = new JSONArray();
        try {
            for (Entry e : list) a.put(new JSONObject().put("kind", e.kind).put("y", e.year).put("s", e.sub).put("t", e.type).put("at", e.issued));
        } catch (Exception ignored) {}
        MainActivity.prefs(c).edit().putString(PREF, a.toString()).apply();
    }

    /** Whether IDs are issued for this period: a month, season or year that is over. */
    static boolean issues(RecapStats.Period p, long now) {
        return p != null && p.kind != RecapStats.ALL && p.end <= now;
    }

    /** Issues (or re-issues) the ID of a period that is over. */
    static synchronized void issue(Context c, RecapStats.Period p, int type) {
        if (!issues(p, System.currentTimeMillis())) return;
        List<Entry> list = all(c);
        for (Entry e : list) if (e.key().equals(p.key())) { if (e.type == type) return; list.remove(e); break; }
        Entry e = new Entry();
        e.kind = p.kind; e.year = p.year; e.sub = p.sub; e.type = type; e.issued = System.currentTimeMillis();
        list.add(e);
        save(c, list);
    }

    /** Issues the IDs of every past month, season and year with listening that has none yet (off the main thread). */
    static synchronized List<Entry> sync(Context c, RecapStats.Data d) {
        List<Entry> list = all(c);
        java.util.HashSet<String> have = new java.util.HashSet<>();
        for (Entry e : list) have.add(e.key());
        long now = System.currentTimeMillis();
        boolean changed = false;
        for (int kind : new int[]{RecapStats.MONTH, RecapStats.SEASON, RecapStats.YEAR}) {
            for (RecapStats.Period p : RecapStats.periodsWithListening(d, kind)) {
                if (!issues(p, now) || have.contains(p.key())) continue;
                RecapStats.Report r = RecapStats.compute(d, p);
                if (r.empty()) continue;
                Entry e = new Entry();
                e.kind = p.kind; e.year = p.year; e.sub = p.sub; e.type = RecapStory.personaIndex(r);
                e.issued = p.end;
                list.add(e);
                have.add(p.key());
                changed = true;
            }
        }
        if (changed) save(c, list);
        list.sort((x, y) -> Long.compare(y.period().end, x.period().end));
        return list;
    }

    /** The type a period's ID was issued with, or -1. */
    static int typeOf(Context c, RecapStats.Period p) {
        for (Entry e : all(c)) if (e.key().equals(p.key())) return e.type;
        return -1;
    }

    static int collected(List<Entry> list) {
        boolean[] got = new boolean[RecapStory.TYPES];
        int n = 0;
        for (Entry e : list) if (e.type >= 0 && e.type < RecapStory.TYPES && !got[e.type]) { got[e.type] = true; n++; }
        return n;
    }

    /** True once every regular listener ID (0..TYPES-1) has been collected, unlocking the Hidden Card (Ahyeon). */
    static boolean allRegularCollected(List<Entry> list) {
        return collected(list) >= RecapStory.TYPES;
    }

    static boolean allRegularCollected(Context c) {
        return allRegularCollected(all(c));
    }

    // ------------------------------------------------------------------ the card

    /** The ID card of one type: a strip in the type's colour, the figure, the type, a barcode. Gold for a year's. */
    static final class Card extends View {
        static final int[] COL = {0xFF4A5368, 0xFF2F7DBF, 0xFF3446A8, 0xFF5B5566, 0xFF2B3E73, 0xFFB0406E, 0xFF8E3442, 0xFF527A48, 0xFF232833};
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF r = new RectF();
        private final String[] names;
        private final Bitmap[] art = new Bitmap[RecapStory.TOTAL_TYPES];
        private int k;
        private boolean gold, locked;

        Card(Context c) {
            super(c);
            names = c.getResources().getStringArray(R.array.rc_personas);
        }

        /** Without a fixed height it keeps the card's shape (a little taller than wide). */
        @Override protected void onMeasure(int ws, int hs) {
            int w = MeasureSpec.getSize(ws);
            int h = MeasureSpec.getMode(hs) == MeasureSpec.EXACTLY ? MeasureSpec.getSize(hs) : Math.round(w * 1.08f);
            setMeasuredDimension(w, h);
        }

        Card set(int k, boolean gold, boolean locked) {
            this.k = k; this.gold = gold; this.locked = locked;
            invalidate();
            return this;
        }

        private Bitmap art() {
            if (art[k] == null) art[k] = RecapProps.bitmap(getContext(), RecapProps.typeRes(k), Math.max(64, getWidth()));
            return art[k];
        }

        private void text(Canvas cv, String s, float x, float y, float size, int color, android.graphics.Typeface tf, float spacing) {
            p.setShader(null);
            p.setColorFilter(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(color);
            p.setTextSize(size);
            p.setTypeface(tf);
            p.setLetterSpacing(spacing);
            p.setTextAlign(Paint.Align.CENTER);
            cv.drawText(s, x, y, p);
            p.setLetterSpacing(0);
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0) return;
            boolean hidden = k == RecapStory.HIDDEN_TYPE && !locked;
            int col = locked ? 0xFF8A8D99 : COL[k];
            float rad = w * 0.07f;
            p.setStyle(Paint.Style.FILL);
            p.setShader(null);
            r.set(0, 0, w, h);
            if (hidden) {
                p.setShader(new LinearGradient(0, 0, w, h, new int[]{0xFF1A1E2A, 0xFF282E40, 0xFF141824}, null, Shader.TileMode.CLAMP));
                p.setColor(0xFFFFFFFF);
            } else {
                p.setColor(locked ? 0xFFE9EAEF : 0xFFF7F8FB);
            }
            cv.drawRoundRect(r, rad, rad, p);
            p.setShader(null);
            // the strip
            cv.save();
            cv.clipRect(0, 0, w, h * 0.17f);
            p.setColor(0xFFFFFFFF);
            if (hidden) p.setShader(new LinearGradient(0, 0, w, h * 0.17f, new int[]{0xFF8CA0C4, 0xFFE6EEFF, 0xFFA6B4D8}, null, Shader.TileMode.CLAMP));
            else if (gold && !locked) p.setShader(new LinearGradient(0, 0, w, h * 0.17f, new int[]{0xFFB07F25, 0xFFE8C76A, 0xFFB07F25}, null, Shader.TileMode.CLAMP));
            else p.setColor(col);
            cv.drawRoundRect(r, rad, rad, p);
            p.setShader(null);
            cv.restore();
            r.set(w * 0.4f, h * 0.03f, w * 0.6f, h * 0.055f);
            p.setColor(hidden ? 0xFF181C28 : (locked ? 0xFFE9EAEF : 0xFFF7F8FB));
            cv.drawRoundRect(r, h * 0.02f, h * 0.02f, p);
            String hdr = hidden ? "HIDDEN ID · SPECIAL" : (gold && !locked ? "LISTENER ID · GOLD" : "LISTENER ID");
            text(cv, hdr, w / 2, h * 0.125f, h * (hidden || gold ? 0.032f : 0.04f), hidden ? 0xFF121622 : 0xFFFFFFFF, Ui.heavy, 0.18f);
            // the photo
            r.set(w * 0.16f, h * 0.2f, w * 0.84f, h * 0.68f);
            p.setColor(hidden ? 0xFF2E3548 : (locked ? 0xFFD9DBE2 : mix(col, 0xFFFFFF, 0.85f)));
            cv.drawRoundRect(r, rad * 0.5f, rad * 0.5f, p);
            Bitmap bm = art();
            if (bm != null) {
                float s = Math.min(r.width() / bm.getWidth(), (r.height() - h * 0.01f) / bm.getHeight());
                float bw = bm.getWidth() * s, bh = bm.getHeight() * s;
                RectF d = new RectF(r.centerX() - bw / 2, r.centerY() - bh / 2, r.centerX() + bw / 2, r.centerY() + bh / 2);
                if (locked) {
                    ColorMatrix m = new ColorMatrix(new float[]{0, 0, 0, 0, 60, 0, 0, 0, 0, 64, 0, 0, 0, 0, 78, 0, 0, 0, 1, 0});
                    p.setColorFilter(new ColorMatrixColorFilter(m));
                }
                cv.drawBitmap(bm, null, d, p);
                p.setColorFilter(null);
            }
            text(cv, locked ? "???" : names[k], w / 2, h * 0.765f, h * 0.065f, hidden ? 0xFFF5F8FF : 0xFF1A1730, Ui.heavy, -0.02f);
            text(cv, (hidden ? "HIDDEN" : "No." + String.format(Locale.US, "%03d", k + 1)) + "  ·  NowAndThen", w / 2, h * 0.81f, h * 0.028f, hidden ? 0xFFA5B4D4 : 0xFF7A7F8F, Ui.medium, 0.05f);
            java.util.Random rnd = new java.util.Random(31 + k);
            p.setColor(hidden ? 0xFFDCE6FF : (locked ? 0xFFB5B8C2 : 0xFF1A1730));
            float x = w * 0.18f;
            while (x < w * 0.82f) {
                float bw = Math.max(1f, w * 0.006f * (1 + rnd.nextInt(3)));
                cv.drawRect(x, h * 0.85f, x + bw, h * 0.94f, p);
                x += bw + Math.max(1f, w * 0.006f * (1 + rnd.nextInt(3)));
            }
            if ((gold || hidden) && !locked) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Math.max(2f, w * 0.014f));
                p.setColor(hidden ? 0xFFC8D6F5 : 0xFFD9B35A);
                r.set(0, 0, w, h);
                r.inset(p.getStrokeWidth() / 2, p.getStrokeWidth() / 2);
                cv.drawRoundRect(r, rad, rad, p);
                p.setStyle(Paint.Style.FILL);
            }
        }

        static int mix(int a, int b, float t) {
            int ar = (a >> 16) & 255, ag = (a >> 8) & 255, ab = a & 255, br = (b >> 16) & 255, bg = (b >> 8) & 255, bb = b & 255;
            return 0xFF000000 | (Math.round(ar + (br - ar) * t) << 16) | (Math.round(ag + (bg - ag) * t) << 8) | Math.round(ab + (bb - ab) * t);
        }
    }

    // ------------------------------------------------------------------ the page

    /** "My listener IDs": the eight regular types as a 4x2 set, the Hidden Card once all 8 are collected, then history. */
    static final class IdsPage extends Page {
        IdsPage(MainActivity m) {
            super(m, m.getString(R.string.rc_ids_title), true);
            back = true;
            headerIcons = new int[0];
        }

        @Override void build() {
            MainActivity m = main;
            content.addView(Widgets.spinner(m, 160));
            Spotify.IO.execute(() -> {
                List<Entry> list = sync(m, RecapStats.load(m));
                Spotify.MAIN.post(() -> fill(list));
            });
        }

        private void fill(List<Entry> list) {
            MainActivity m = main;
            content.removeAllViews();
            int[] count = new int[RecapStory.TYPES];
            boolean[] gold = new boolean[RecapStory.TYPES];
            for (Entry e : list) if (e.type >= 0 && e.type < RecapStory.TYPES) {
                count[e.type]++;
                if (e.kind == RecapStats.YEAR) gold[e.type] = true;
            }
            int got = collected(list);
            int side = Ui.dp(18);
            TextView prog = Ui.text(m, m.getString(R.string.rc_ids_progress, got, RecapStory.TYPES), 22f, Ui.heavy, Ui.text());
            prog.setPadding(side, Ui.dp(4), side, 0);
            content.addView(prog, Widgets.MW);
            TextView hint = Ui.text(m, m.getString(R.string.rc_ids_hint), 13.5f, Ui.regular, Ui.text2());
            hint.setSingleLine(false);
            hint.setPadding(side, Ui.dp(4), side, Ui.dp(12));
            content.addView(hint, Widgets.MW);

            // regular 8 types in a crisp 4x2 grid
            int per = 4;
            LinearLayout row = null;
            for (int k = 0; k < RecapStory.TYPES; k++) {
                if (k % per == 0) {
                    row = new LinearLayout(m);
                    row.setPadding(side - Ui.dp(5), 0, side - Ui.dp(5), Ui.dp(8));
                    content.addView(row, Widgets.MW);
                }
                LinearLayout cell = new LinearLayout(m);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(Gravity.CENTER_HORIZONTAL);
                Card card = new Card(m).set(k, gold[k], count[k] == 0);
                card.setElevation(Ui.dpf(3));
                cell.addView(card, Widgets.MW);
                TextView n = Ui.text(m, count[k] == 0 ? " " : "×" + count[k], 12.5f, Ui.semibold, Ui.text2());
                n.setGravity(Gravity.CENTER);
                n.setPadding(0, Ui.dp(4), 0, 0);
                cell.addView(n, Widgets.MW);
                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                cl.leftMargin = cl.rightMargin = Ui.dp(5);
                row.addView(cell, cl);
            }
            for (int k = RecapStory.TYPES; k % per != 0; k++) row.addView(new View(m), new LinearLayout.LayoutParams(0, 1, 1f) {{ leftMargin = rightMargin = Ui.dp(5); }});

            // Hidden Listener ID (Trendsetter Ahyeon): unlocked strictly once all 8 regular IDs are collected.
            String[] names = m.getResources().getStringArray(R.array.rc_personas);
            String[] notes = m.getResources().getStringArray(R.array.rc_persona_notes);
            boolean unlocked = allRegularCollected(list);
            LinearLayout hiddenBox = new LinearLayout(m);
            hiddenBox.setGravity(Gravity.CENTER_VERTICAL);
            hiddenBox.setBackground(Ui.round(unlocked
                    ? (Ui.dark ? 0xFF1D2231 : 0xFFE9EEF8)
                    : (Ui.dark ? 0xFF17181E : 0xFFF1F2F6), 20));
            hiddenBox.setPadding(Ui.dp(16), Ui.dp(14), Ui.dp(14), Ui.dp(14));
            LinearLayout hTxt = new LinearLayout(m);
            hTxt.setOrientation(LinearLayout.VERTICAL);
            TextView ht1 = Ui.text(m, m.getString(R.string.rc_ids_hidden_title) + (unlocked ? " · " + names[RecapStory.HIDDEN_TYPE] : ""),
                    15.5f, Ui.bold, Ui.text());
            ht1.setSingleLine(false);
            hTxt.addView(ht1);
            TextView ht2 = Ui.text(m, unlocked ? m.getString(R.string.rc_ids_hidden_unlocked)
                    : m.getString(R.string.rc_ids_hidden_locked, got, RecapStory.TYPES), 13f, Ui.regular, Ui.text2());
            ht2.setSingleLine(false);
            ht2.setPadding(0, Ui.dp(4), 0, 0);
            hTxt.addView(ht2);
            if (unlocked) {
                TextView ht3 = Ui.text(m, notes[RecapStory.HIDDEN_TYPE], 13f, Ui.regular, Ui.text());
                ht3.setSingleLine(false);
                ht3.setPadding(0, Ui.dp(6), 0, 0);
                hTxt.addView(ht3);
            }
            hiddenBox.addView(hTxt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (unlocked) {
                Card hCard = new Card(m).set(RecapStory.HIDDEN_TYPE, true, false);
                hCard.setElevation(Ui.dpf(4));
                LinearLayout.LayoutParams hcl = new LinearLayout.LayoutParams(Ui.dp(74), Ui.dp(80));
                hcl.leftMargin = Ui.dp(12);
                hiddenBox.addView(hCard, hcl);
                // TODO(hidden-card-anim): open dedicated hidden ID card reveal animation when finalized.
            } else {
                TextView lockMark = Ui.text(m, "?", 24f, Ui.heavy, Ui.text2());
                lockMark.setGravity(Gravity.CENTER);
                lockMark.setBackground(Ui.round(Ui.dark ? 0xFF262834 : 0xFFE2E4EC, 14));
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(Ui.dp(54), Ui.dp(58));
                llp.leftMargin = Ui.dp(12);
                hiddenBox.addView(lockMark, llp);
            }
            LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hlp.setMargins(side - Ui.dp(4), Ui.dp(8), side - Ui.dp(4), Ui.dp(4));
            content.addView(hiddenBox, hlp);

            // the history
            TextView h = Ui.text(m, m.getString(R.string.rc_ids_history), 20.5f, Ui.bold, Ui.text());
            h.setPadding(side, Ui.dp(18), side, Ui.dp(8));
            content.addView(h, Widgets.MW);
            if (list.isEmpty()) {
                content.addView(Widgets.messageCard(m, Icons.RECAP, m.getString(R.string.rc_ids_empty), null, null));
                return;
            }
            java.text.DateFormat df = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM);
            for (Entry e : list) {
                LinearLayout b = new LinearLayout(m);
                b.setGravity(Gravity.CENTER_VERTICAL);
                b.setBackground(Ui.round(Card.mix(Card.COL[e.type], Ui.dark ? 0x101218 : 0xFFFFFF, Ui.dark ? 0.72f : 0.86f), 20));
                b.setPadding(Ui.dp(16), Ui.dp(14), Ui.dp(12), Ui.dp(14));
                LinearLayout txt = new LinearLayout(m);
                txt.setOrientation(LinearLayout.VERTICAL);
                TextView t1 = Ui.text(m, RecapUi.period(m, e.period()) + " · " + names[e.type], 16.5f, Ui.bold, Ui.text());
                t1.setSingleLine(false);
                txt.addView(t1);
                txt.addView(Ui.text(m, m.getString(R.string.rc_ids_issued, df.format(new java.util.Date(e.issued))), 12.5f, Ui.regular, Ui.text2()));
                TextView t3 = Ui.text(m, notes[e.type], 13.5f, Ui.regular, Ui.text());
                t3.setSingleLine(false);
                t3.setPadding(0, Ui.dp(6), 0, 0);
                txt.addView(t3);
                b.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                Card card = new Card(m).set(e.type, e.kind == RecapStats.YEAR, false);
                card.setElevation(Ui.dpf(2));
                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(Ui.dp(64), Ui.dp(69));
                cl.leftMargin = Ui.dp(10);
                b.addView(card, cl);
                Ui.press(b, 0.98f);
                b.setOnClickListener(v -> Spotify.IO.execute(() -> {
                    RecapStats.Report rep = RecapStats.compute(RecapStats.load(m), e.period());
                    Spotify.MAIN.post(() -> RecapStory.open(m, rep, null));
                }));
                LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                bl.setMargins(side - Ui.dp(4), 0, side - Ui.dp(4), Ui.dp(10));
                content.addView(b, bl);
            }
        }
    }

    /** The row on the Recap page that opens the IDs: "My listener IDs  3/7". */
    static View entryRow(MainActivity m, int got) {
        return Widgets.sectionMore(m, m.getString(R.string.rc_ids_entry) + "  " + got + "/" + RecapStory.TYPES, v -> m.push(new IdsPage(m)));
    }
}

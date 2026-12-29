package com.oneuibook.prism;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Recap hub: every figure for one period, always available (pick month / season / year / all time and any past
 * period), with the full-screen story one tap away.
 */
final class RecapUi {
    private RecapUi() {}

    // ------------------------------------------------------------------ formatting

    static String period(Context c, RecapStats.Period p) {
        switch (p.kind) {
            case RecapStats.MONTH: {
                String pat = android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "yMMMM");
                return new SimpleDateFormat(pat, Locale.getDefault()).format(new Date(p.start));
            }
            case RecapStats.SEASON:
                return c.getString(R.string.rc_season_label, p.year, c.getResources().getStringArray(R.array.rc_seasons)[p.sub - 1]);
            case RecapStats.YEAR: return c.getString(R.string.rc_year_label, p.year);
            default: return c.getString(R.string.rc_all_time);
        }
    }

    /** "2026 Winter Recap": what a period's Recap is called. */
    static String name(Context c, RecapStats.Period p) {
        return p.kind == RecapStats.YEAR ? c.getString(R.string.rc_year_name, p.year) : c.getString(R.string.recap_named, period(c, p));
    }

    /** The name on the ways into Recap: the season we are in, or in winter the year. */
    static String name(Context c) { return name(c, RecapStats.mainPeriod(System.currentTimeMillis())); }

    /** "Mar – May" style range under a season. */
    static String range(RecapStats.Period p) {
        if (p.kind != RecapStats.SEASON) return "";
        String pat = android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMM");
        SimpleDateFormat f = new SimpleDateFormat(pat, Locale.getDefault());
        return f.format(new Date(p.start)) + " – " + f.format(new Date(p.end - 86_400_000L));
    }

    static String day(long t) {
        String pat = android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "yMMMd");
        return new SimpleDateFormat(pat, Locale.getDefault()).format(new Date(t));
    }

    static String dayShort(long t) {
        String pat = android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "MMMdE");
        return new SimpleDateFormat(pat, Locale.getDefault()).format(new Date(t));
    }

    static String dur(Context c, long ms) {
        long min = Math.round(ms / 60_000.0);
        if (min < 60) return c.getString(R.string.rc_m, min);
        long h = min / 60, m = min % 60;
        return m == 0 ? c.getString(R.string.rc_h, h) : c.getString(R.string.rc_h_m, h, m);
    }

    static String minutes(long ms) { return String.format(Locale.getDefault(), "%,d", Math.round(ms / 60_000.0)); }

    static String pct(float f) { return Math.round(f * 100) + "%"; }

    static String delta(Context c, float d, RecapStats.Period p) {
        if (Float.isNaN(d) || p.kind == RecapStats.ALL) return "";
        int v = Math.round(d * 100);
        String vs = c.getResources().getStringArray(R.array.rc_vs_prev)[p.kind];
        return (v >= 0 ? "▲ " : "▼ ") + Math.abs(v) + "% " + vs;
    }

    // ------------------------------------------------------------------ building blocks

    static LinearLayout card(Context c) {
        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.round(surface(), Ui.cardRadius()));
        box.setPadding(Ui.dp(16), Ui.dp(14), Ui.dp(16), Ui.dp(14));
        box.setClipToOutline(true);
        return box;
    }

    /** Card fill that stands apart from the page also in light mode (where cards and page are both white). */
    static int surface() { return Ui.dark ? Ui.card() : Ui.mix(Ui.card(), 0xFF000000, Ui.card() == Ui.bg() ? 0.04f : 0f); }

    static LinearLayout.LayoutParams cardLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = lp.rightMargin = Ui.dp(16);
        lp.bottomMargin = Ui.dp(10);
        return lp;
    }

    /** Small label + big value + optional note (e.g. the change against the previous period). */
    static View tile(Context c, String label, String value, String note) {
        LinearLayout t = card(c);
        t.addView(Ui.text(c, label, 12.5f, Ui.medium, Ui.text2()));
        TextView v = Ui.text(c, value, 22f, Ui.heavy, Ui.text());
        v.setLetterSpacing(-0.02f);
        t.addView(v);
        if (note != null && !note.isEmpty()) {
            int col = note.startsWith("▲") ? 0xFF2FB67C : note.startsWith("▼") ? 0xFFFF6B5E : Ui.text2();
            t.addView(Ui.text(c, note, 11.5f, Ui.medium, col));
        }
        return t;
    }

    /** Tiles two per row. */
    static View grid(Context c, List<View> tiles) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(16), 0, Ui.dp(16), 0);
        for (int i = 0; i < tiles.size(); i += 2) {
            LinearLayout row = new LinearLayout(c);
            for (int j = i; j < Math.min(i + 2, tiles.size()); j++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (j == i + 1) lp.leftMargin = Ui.dp(10);
                row.addView(tiles.get(j), lp);
            }
            if (tiles.size() - i == 1) row.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rl.bottomMargin = Ui.dp(10);
            col.addView(row, rl);
        }
        return col;
    }

    /** "Label ........ value" row inside a card. */
    static View kv(Context c, String k, String v) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(7), 0, Ui.dp(7));
        TextView kt = Ui.text(c, k, 14.5f, Ui.regular, Ui.text());
        kt.setSingleLine(false);
        r.addView(kt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView vt = Ui.text(c, v, 14.5f, Ui.semibold, Ui.text());
        vt.setGravity(Gravity.END);
        vt.setSingleLine(false);
        vt.setMaxWidth(Math.round(Ui.screenW * 0.58f));   // a long value breaks instead of squeezing its label
        LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vl.leftMargin = Ui.dp(12);
        r.addView(vt, vl);
        return r;
    }

    static View note(Context c, String s) {
        TextView t = Ui.text(c, s, 12f, Ui.regular, Ui.text2());
        t.setSingleLine(false);
        t.setPadding(0, Ui.dp(6), 0, 0);
        return t;
    }

    static Player.Track track(RecapStats.Rank r) {
        Player.Track t = new Player.Track();
        t.id = r.id != null ? r.id : r.key;
        t.uri = r.uri;
        t.name = r.name;
        t.artist = r.sub == null ? "" : r.sub;
        t.art = r.art;
        t.artSmall = r.art;
        t.durationGuessed = true;
        t.duration = 200_000;
        return t;
    }

    static Widgets.Item trackItem(Context c, RecapStats.Rank r, String sub) {
        Widgets.Item it = new Widgets.Item();
        it.type = r.uri != null && r.uri.startsWith("ytm:") ? "ytm_track" : "ltrack";
        it.id = r.key; it.uri = r.uri; it.title = r.name; it.image = r.art;
        it.subtitle = sub;
        it.track = track(r);
        return it;
    }

    static List<Widgets.Item> trackItems(Context c, List<RecapStats.Rank> ranks) {
        List<Widgets.Item> out = new ArrayList<>();
        for (RecapStats.Rank r : ranks) out.add(trackItem(c, r, (r.sub == null ? "" : r.sub + " · ") + c.getString(R.string.recap_plays, r.plays)));
        return out;
    }

    /** Numbered track rows in a card; tapping plays the list from there. */
    static View trackCard(MainActivity m, List<Widgets.Item> items, int max, String ctx) {
        LinearLayout card = new LinearLayout(m);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(Ui.card(), Ui.cardRadius()));
        card.setClipToOutline(true);
        for (int i = 0; i < Math.min(max, items.size()); i++) {
            final int idx = i;
            Widgets.Item it = items.get(i);
            card.addView(Widgets.trackRow(m, it, i + 1, v -> m.playList(items, idx, ctx), v -> m.trackMenu(it, v)), Widgets.MW);
        }
        card.setLayoutParams(cardLp());
        return card;
    }

    static void openArtist(MainActivity m, RecapStats.Rank a) {
        if (a.uri != null && a.uri.startsWith("ytm:browse:")) { m.openUri(a.uri, a.name); return; }
        String local = "lartist:" + a.name;
        if (!LocalMusic.tracksFor(local).isEmpty()) { m.openUri(local, a.name); return; }
        m.openYtmArtistByName(a.name);
    }

    static void openAlbum(MainActivity m, RecapStats.Rank a) {
        if (a.uri != null && a.uri.startsWith("ytm:browse:")) { m.openUri(a.uri, a.name); return; }
        m.onSearch();
        m.onQuery(a.name + " " + (a.sub == null ? "" : a.sub), true);
    }

    static void artistRail(MainActivity m, LinearLayout out, List<RecapStats.Rank> list, int max, RecapStats.Report rep) {
        LinearLayout row = Widgets.rail(out, 10);
        int sz = Widgets.squareDp();
        for (int i = 0; i < Math.min(max, list.size()); i++) {
            RecapStats.Rank a = list.get(i);
            Widgets.Item it = new Widgets.Item();
            it.type = "ytm_artist";
            it.title = (i + 1) + ". " + a.name;
            it.subtitle = dur(m, a.ms) + (rep != null && rep.totalMs > 0 ? " · " + pct(rep.artistShare(a)) : "");
            it.image = a.art;
            Widgets.addToRail(row, Widgets.squareCard(m, it, sz, v -> openArtist(m, a)), Ui.dp(sz));
        }
    }

    static void albumRail(MainActivity m, LinearLayout out, List<RecapStats.Rank> list, int max) {
        LinearLayout row = Widgets.rail(out, 10);
        int sz = Widgets.squareDp();
        for (int i = 0; i < Math.min(max, list.size()); i++) {
            RecapStats.Rank a = list.get(i);
            Widgets.Item it = new Widgets.Item();
            it.type = "album";
            it.title = (i + 1) + ". " + a.name;
            it.subtitle = (a.sub == null ? "" : a.sub + " · ") + m.getString(R.string.recap_plays, a.plays);
            it.image = a.art;
            Widgets.addToRail(row, Widgets.squareCard(m, it, sz, v -> openAlbum(m, a)), Ui.dp(sz));
        }
    }

    /** The summary: the listener ID, the time, the number ones, and what can be done with them. */
    static View summary(MainActivity m, RecapStats.Report rep, android.graphics.Bitmap bg, RecapArt.Look look) {
        LinearLayout box = new LinearLayout(m) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF r = new RectF();
            { setWillNotDraw(false); }
            @Override protected void onDraw(Canvas cv) {
                float rad = Ui.dpf(Ui.gStyle ? 26 : 20);
                if (bg != null) { RecapArt.drawCard(cv, bg, getWidth(), getHeight(), rad, 0.45f); return; }
                r.set(0, 0, getWidth(), getHeight());
                p.setShader(new LinearGradient(0, 0, 0, getHeight(), new int[]{0xFF0B1636, 0xFF1D2C5A, 0xFF46447E}, null, Shader.TileMode.CLAMP));
                cv.drawRoundRect(r, rad, rad, p);
                p.setShader(null);
            }
        };
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(20), Ui.dp(20), Ui.dp(20), Ui.dp(18));
        boolean over = RecapIds.issues(rep.period, System.currentTimeMillis());
        int type = RecapStory.personaIndex(rep);
        LinearLayout top = new LinearLayout(m);
        top.setGravity(Gravity.CENTER_VERTICAL);
        RecapIds.Card id = new RecapIds.Card(m).set(type, rep.period.kind == RecapStats.YEAR, false);
        id.setElevation(Ui.dpf(3));
        top.addView(id, new LinearLayout.LayoutParams(Ui.dp(116), Ui.dp(125)));
        LinearLayout t = new LinearLayout(m);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setPadding(Ui.dp(16), 0, 0, 0);
        String r = range(rep.period);
        if (rep.period.kind == RecapStats.YEAR)
            r = m.getString(rep.ongoing ? R.string.rc_year_so_far : R.string.rc_year_complete);
        t.addView(wrap(Ui.text(m, period(m, rep.period) + (r.isEmpty() ? "" : " · " + r), 13f, Ui.semibold, 0xD9FFFFFF)));
        TextView mins = wrap(Ui.text(m, minutes(rep.totalMs) + " " + m.getString(R.string.rc_minutes_word), 27f, Ui.heavy, 0xFFFFFFFF));
        mins.setLetterSpacing(-0.03f);
        t.addView(mins);
        t.addView(wrap(Ui.text(m, RecapStory.persona(m, rep)[0], 15f, Ui.bold, 0xFFFFFFFF)));
        t.addView(wrap(Ui.text(m, RecapCards.reason(m, rep, type), 12.5f, Ui.regular, 0xD9FFFFFF)));
        if (!over && rep.period.kind != RecapStats.ALL) t.addView(wrap(Ui.text(m, m.getString(R.string.rc_ids_later), 12f, Ui.regular, 0xB3FFFFFF)));
        top.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(top, Widgets.MW);
        if (!rep.topTracks.isEmpty()) {
            RecapStats.Rank s = rep.topTracks.get(0);
            box.addView(first(m, m.getString(R.string.rcr_top_song), s.name + (s.sub == null || s.sub.isEmpty() ? "" : " · " + s.sub), 16));
        }
        if (!rep.topArtists.isEmpty()) box.addView(first(m, m.getString(R.string.rcr_top_artist), rep.topArtists.get(0).name + " · " + dur(m, rep.topArtists.get(0).ms), rep.topTracks.isEmpty() ? 16 : 6));
        String ctx = m.getString(R.string.rc_recap_of, period(m, rep.period));
        int n = Math.min(50, rep.topTracks.size());
        if (n > 0) {
            box.addView(buttons(m, 16, "▶  " + m.getString(R.string.rcr_play_top, n), 0xFFFFFFFF, 0xFF111111, v -> playPeriod(m, rep),
                    m.getString(R.string.rcr_save_top, n), v -> savePlaylist(m, rep, ctx)));
        }
        box.addView(buttons(m, n > 0 ? 8 : 16, m.getString(R.string.rc_watch_story), 0x33FFFFFF, 0xFFFFFFFF, v -> RecapStory.open(m, rep, look),
                m.getString(R.string.rc_share_card), v -> RecapStory.shareSummary(m, rep, bg)));
        box.setLayoutParams(cardLp());
        return box;
    }

    static TextView wrap(TextView t) { t.setSingleLine(false); return t; }

    private static View first(Context c, String label, String value, int topDp) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(topDp), 0, 0);
        r.addView(Ui.text(c, label, 13f, Ui.medium, 0xBFFFFFFF));
        TextView v = Ui.text(c, value, 14.5f, Ui.semibold, 0xFFFFFFFF);
        v.setPadding(Ui.dp(10), 0, 0, 0);
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        r.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return r;
    }

    /** Two buttons side by side; long labels break instead of being cut. */
    private static View buttons(Context c, int topDp, String a, int aBg, int aFg, View.OnClickListener onA, String b, View.OnClickListener onB) {
        LinearLayout r = new LinearLayout(c);
        r.setPadding(0, Ui.dp(topDp), 0, 0);
        for (int i = 0; i < 2; i++) {
            TextView p = pill(c, i == 0 ? a : b, i == 0 ? aBg : 0x33FFFFFF, i == 0 ? aFg : 0xFFFFFFFF);
            p.setSingleLine(false);
            p.setMinHeight(Ui.dp(42));
            p.setPadding(Ui.dp(10), Ui.dp(6), Ui.dp(10), Ui.dp(6));
            p.setOnClickListener(i == 0 ? onA : onB);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i == 1) lp.leftMargin = Ui.dp(8);
            r.addView(p, lp);
        }
        return r;
    }

    // ------------------------------------------------------------------ places and how they changed

    static final int UP = 0xFF2FB67C, DOWN = 0xFFFF6B5E;

    /** "▲ 3", "▼ 1", "–" or "NEW"; "" when nothing is known of the period before. */
    static String move(Context c, RecapStats.Report rep, RecapStats.Rank r, int place) {
        if (r.fresh) return c.getString(R.string.rcr_new);
        if (r.prevRank <= 0) return "";
        int d = r.prevRank - place;
        return d == 0 ? "–" : (d > 0 ? "▲ " : "▼ ") + Math.abs(d);
    }

    /** "was 87", or that it had no place; "" for all time and without records of the period before. */
    static String before(Context c, RecapStats.Report rep, RecapStats.Rank r) {
        if (rep.prev == null || !rep.prevKnown || r.fresh) return "";
        return r.prevRank > 0 ? c.getString(R.string.rcr_prev_rank, r.prevRank) : c.getString(R.string.rcr_out);
    }

    private static View moved(Context c, RecapStats.Report rep, RecapStats.Rank r, int place) {
        String a = move(c, rep, r, place), b = before(c, rep, r);
        if (a.isEmpty() && b.isEmpty()) return null;
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setGravity(Gravity.END);
        if (!a.isEmpty()) l.addView(Ui.text(c, a, 12.5f, Ui.bold, a.startsWith("▲") ? UP : a.startsWith("▼") ? DOWN : r.fresh ? Ui.ACCENT : Ui.text2()));
        if (!b.isEmpty()) l.addView(Ui.text(c, b, 11f, Ui.regular, Ui.text2()));
        return l;
    }

    /** Numbered rows in a card, each with its place in the period before. */
    static View rankCard(MainActivity m, RecapStats.Report rep, int what, int max, String ctx) {
        List<RecapStats.Rank> l = what == ListPage.TRACKS ? rep.topTracks : what == ListPage.NEW_TRACKS ? rep.newTracks : what == ListPage.ARTISTS ? rep.topArtists : what == ListPage.ALBUMS ? rep.topAlbums : rep.topGenres;
        List<Widgets.Item> songs = what == ListPage.TRACKS || what == ListPage.NEW_TRACKS ? trackItems(m, l) : null;
        LinearLayout card = new LinearLayout(m);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(Ui.card(), Ui.cardRadius()));
        card.setClipToOutline(true);
        for (int i = 0; i < Math.min(max, l.size()); i++) {
            final int idx = i;
            RecapStats.Rank a = l.get(i);
            LinearLayout row;
            if (songs != null) {
                Widgets.Item it = songs.get(i);
                row = (LinearLayout) Widgets.trackRow(m, it, i + 1, v -> m.playList(songs, idx, ctx), v -> m.trackMenu(it, v));
            } else {
                Widgets.Item it = new Widgets.Item();
                it.type = what == ListPage.ARTISTS ? "ytm_artist" : "album";
                it.title = what == ListPage.GENRES ? RecapCards.genre(m, a.name) : a.name;
                it.image = a.art;
                it.subtitle = what == ListPage.ARTISTS ? dur(m, a.ms) + " · " + pct(rep.artistShare(a)) + " · " + m.getString(R.string.recap_plays, a.plays)
                        : what == ListPage.ALBUMS ? (a.sub == null ? "" : a.sub + " · ") + dur(m, a.ms)
                        : dur(m, a.ms) + " · " + pct(rep.totalMs == 0 ? 0 : a.ms / (float) rep.totalMs);
                row = (LinearLayout) Widgets.trackRow(m, it, i + 1, what == ListPage.GENRES ? null : v -> { if (what == ListPage.ARTISTS) openArtist(m, a); else openAlbum(m, a); }, null);
                if (what == ListPage.GENRES) row.setClickable(false);
            }
            View mv = what == ListPage.NEW_TRACKS ? null : moved(m, rep, a, i + 1);
            if (mv != null) row.addView(mv, songs != null ? row.getChildCount() - 1 : row.getChildCount(), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            card.addView(row, Widgets.MW);
        }
        card.setLayoutParams(cardLp());
        return card;
    }

    static TextView pill(Context c, String s, int bg, int fg) {
        TextView t = Ui.text(c, s, 14f, Ui.bold, fg);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(18), 0, Ui.dp(18), 0);
        t.setBackground(Ui.round(bg, 20));
        Ui.press(t, 0.95f);
        return t;
    }

    static View legendRow(Context c, int color, String name, String value) {
        LinearLayout r = new LinearLayout(c);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(5), 0, Ui.dp(5));
        View dot = new View(c);
        dot.setBackground(Ui.round(color, 5));
        r.addView(dot, new LinearLayout.LayoutParams(Ui.dp(10), Ui.dp(10)));
        TextView n = Ui.text(c, name, 14f, Ui.regular, Ui.text());
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nl.leftMargin = Ui.dp(10);
        r.addView(n, nl);
        r.addView(Ui.text(c, value, 14f, Ui.semibold, Ui.text2()));
        return r;
    }

    static View scrollX(Context c, View v) {
        HorizontalScrollView hs = new HorizontalScrollView(c);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(v);
        hs.post(() -> hs.fullScroll(View.FOCUS_RIGHT));
        return hs;
    }

    // ------------------------------------------------------------------ the hub

    /** Draws the whole report of {@code rep} into {@code out}: summary, rankings, record, taste, discoveries, type. */
    static void render(MainActivity m, LinearLayout out, RecapStats.Report rep, RecapStats.Data d, RecapArt.Look look, Runnable reload) {
        String ctx = m.getString(R.string.rc_recap_of, period(m, rep.period));
        android.graphics.Bitmap bg = look == null ? null : look.bitmap(m, 0, null, RecapArt.screenW(m));
        out.addView(summary(m, rep, bg, look));
        if (RecapAltar.possible(rep)) out.addView(RecapAltar.entry(m, rep));
        ranks(m, out, rep, ctx);
        record(m, out, rep, d);
        taste(m, out, rep, reload);
        found(m, out, rep, d, ctx);
        type(m, out, rep);
        out.addView(Widgets.caption(m, m.getString(R.string.rc_scope, d.since > 0 ? day(d.since) : m.getString(R.string.rc_not_yet))));
    }

    private static TextView title(Context c, String s) { return wrap(Ui.text(c, s, 15f, Ui.semibold, Ui.text())); }

    private static void ranks(MainActivity m, LinearLayout out, RecapStats.Report rep, String ctx) {
        int[] what = {ListPage.TRACKS, ListPage.ARTISTS, ListPage.ALBUMS, ListPage.GENRES};
        int[] names = {R.string.rc_top_tracks, R.string.recap_top_artists, R.string.recap_top_albums, R.string.rcr_genres};
        List<List<RecapStats.Rank>> lists = java.util.Arrays.asList(rep.topTracks, rep.topArtists, rep.topAlbums, rep.topGenres);
        out.addView(Widgets.section(m, m.getString(R.string.rcr_ranks)));
        for (int i = 0; i < 4; i++) {
            if (lists.get(i).isEmpty()) continue;
            final int w = what[i], n = names[i];
            if (lists.get(i).size() > 5) out.addView(Widgets.sectionLabel(m, m.getString(n) + " · " + m.getString(R.string.rcr_more), Icons.RECAP,
                    v -> m.push(new ListPage(m, m.getString(n), ctx, rep, w))));
            else out.addView(Widgets.sectionLabel(m, m.getString(n), Icons.RECAP, null));
            out.addView(rankCard(m, rep, w, 5, ctx));
        }
        if (!rep.topArtists.isEmpty()) {
            // share of listening per artist
            LinearLayout sc = card(m);
            sc.addView(Ui.text(m, m.getString(R.string.rc_artist_share), 15f, Ui.semibold, Ui.text()));
            int n = Math.min(5, rep.topArtists.size());
            float[] parts = new float[n];
            float used = 0;
            List<RecapStats.Rank> who = new ArrayList<>(rep.topArtists.subList(0, n));
            who.sort((x, y) -> Float.compare(rep.artistPart(y), rep.artistPart(x)));
            for (int i = 0; i < n; i++) { parts[i] = rep.artistPart(who.get(i)); used += parts[i]; }
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(14));
            bl.topMargin = Ui.dp(10); bl.bottomMargin = Ui.dp(6);
            sc.addView(new RecapCharts.ShareBar(m, parts), bl);
            for (int i = 0; i < n; i++) sc.addView(legendRow(m, RecapCharts.series(i), who.get(i).name, pct(parts[i])));
            if (used < 0.995f) sc.addView(legendRow(m, Ui.alpha(Ui.text(), 0.18f), m.getString(R.string.rc_others), pct(Math.max(0, 1 - used))));
            sc.addView(note(m, m.getString(R.string.rcr_share_note)));
            out.addView(sc, cardLp());
        }
        if (rep.repeated != null && rep.repeatedRun >= 2) {
            out.addView(Widgets.section(m, m.getString(R.string.rc_most_repeated)));
            List<Widgets.Item> one = new ArrayList<>();
            one.add(trackItem(m, rep.repeated, m.getString(R.string.rc_in_a_row, rep.repeatedRun)));
            out.addView(trackCard(m, one, 1, ctx));
        }
        out.addView(Widgets.caption(m, m.getString(R.string.rcr_count_rule) + (rep.hasEstimate ? "\n" + m.getString(R.string.rc_estimate_note) : "")));
    }

    private static void record(MainActivity m, LinearLayout out, RecapStats.Report rep, RecapStats.Data d) {
        out.addView(Widgets.section(m, m.getString(R.string.rcr_log)));
        List<View> tiles = new ArrayList<>();
        tiles.add(tile(m, m.getString(R.string.rc_total_time), dur(m, rep.totalMs), delta(m, rep.deltaMs(), rep.period)));
        tiles.add(tile(m, m.getString(R.string.rc_plays), String.format(Locale.getDefault(), "%,d", rep.plays), delta(m, rep.deltaPlays(), rep.period)));
        tiles.add(tile(m, m.getString(R.string.rc_unique_tracks), String.format(Locale.getDefault(), "%,d", rep.uniqueTracks), null));
        tiles.add(tile(m, m.getString(R.string.rc_artists), String.format(Locale.getDefault(), "%,d", rep.artists), null));
        tiles.add(tile(m, m.getString(R.string.rc_albums), String.format(Locale.getDefault(), "%,d", rep.albums), null));
        tiles.add(tile(m, m.getString(R.string.rc_daily_avg), dur(m, rep.dailyAvgMs), m.getString(R.string.rc_over_days, rep.days)));
        out.addView(grid(m, tiles));
        if (rep.monthMs.size() >= 2) {
            LinearLayout mc = card(m);
            mc.addView(Ui.text(m, m.getString(R.string.rc_by_month), 15f, Ui.semibold, Ui.text()));
            List<String> keys = new ArrayList<>(rep.monthMs.keySet());
            if (keys.size() > 24) keys = keys.subList(keys.size() - 24, keys.size());
            long[] vals = new long[keys.size()];
            String[] labs = new String[keys.size()];
            for (int i = 0; i < keys.size(); i++) {
                vals[i] = rep.monthMs.get(keys.get(i));
                labs[i] = keys.size() <= 12 || i % 3 == 0 ? String.valueOf(Integer.parseInt(keys.get(i).substring(5))) : "";
            }
            LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ml.topMargin = Ui.dp(10);
            mc.addView(new RecapCharts.Bars(m, vals, labs), ml);
            out.addView(mc, cardLp());
        }

        // ---- patterns (exact records only)
        if (rep.exactEvents == 0) {
            LinearLayout pc = card(m);
            pc.addView(note(m, m.getString(R.string.rc_patterns_none)));
            out.addView(pc, cardLp());
        } else {
            LinearLayout hc = card(m);
            hc.addView(Ui.text(m, m.getString(R.string.rc_by_hour), 15f, Ui.semibold, Ui.text()));
            int peak = 0;
            for (int i = 0; i < 24; i++) if (rep.hourMs[i] > rep.hourMs[peak]) peak = i;
            hc.addView(Ui.text(m, m.getString(R.string.rc_peak_hour, hourLabel(m, peak)), 12.5f, Ui.regular, Ui.text2()));
            String[] hl = new String[24];
            for (int i = 0; i < 24; i += 6) hl[i] = String.valueOf(i);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.topMargin = Ui.dp(10);
            hc.addView(new RecapCharts.Bars(m, rep.hourMs, hl), cl);
            out.addView(hc, cardLp());

            LinearLayout wc = card(m);
            wc.addView(Ui.text(m, m.getString(R.string.rc_by_weekday), 15f, Ui.semibold, Ui.text()));
            String[] wd = m.getResources().getStringArray(R.array.rc_weekdays);
            int wpeak = 0;
            for (int i = 0; i < 7; i++) if (rep.weekdayMs[i] > rep.weekdayMs[wpeak]) wpeak = i;
            wc.addView(Ui.text(m, m.getString(R.string.rc_peak_weekday, m.getResources().getStringArray(R.array.rc_weekdays_long)[wpeak]), 12.5f, Ui.regular, Ui.text2()));
            LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wl.topMargin = Ui.dp(10);
            wc.addView(new RecapCharts.Bars(m, rep.weekdayMs, wd), wl);
            out.addView(wc, cardLp());

            LinearLayout dc = card(m);
            dc.addView(Ui.text(m, m.getString(R.string.rc_by_day), 15f, Ui.semibold, Ui.text()));
            long hs = rep.period.kind == RecapStats.ALL ? (rep.dayMs.isEmpty() ? d.now : rep.dayMs.firstKey()) : rep.period.start;
            if (rep.period.kind == RecapStats.ALL) hs = Math.max(hs, d.now - 371L * 86_400_000L);
            long he = Math.min(rep.period.end, d.now + 1);
            LinearLayout.LayoutParams hl2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            hl2.topMargin = Ui.dp(10);
            dc.addView(scrollX(m, new RecapCharts.Heatmap(m, rep.dayMs, hs, he)), hl2);
            out.addView(dc, cardLp());

            LinearLayout kc = card(m);
            if (rep.longestStreak > 0)
                kc.addView(kv(m, m.getString(R.string.rc_streak), m.getString(R.string.rc_days, rep.longestStreak)));
            if (rep.longestSession != null)
                kc.addView(kv(m, m.getString(R.string.rc_longest_session), dur(m, rep.longestSession.ms) + " · " + dayShort(rep.longestSession.start)));
            if (rep.topDay != 0)
                kc.addView(kv(m, m.getString(R.string.rc_top_day), dayShort(rep.topDay) + " · " + dur(m, rep.topDayMs)));
            kc.addView(kv(m, m.getString(R.string.rc_completion), pct(rep.completionRate())));
            kc.addView(kv(m, m.getString(R.string.rc_skip_rate), pct(rep.skipRate())));
            if (rep.shuffleShare() >= 0) kc.addView(kv(m, m.getString(R.string.rc_shuffle_share), pct(rep.shuffleShare())));
            if (rep.repeatShare() >= 0) kc.addView(kv(m, m.getString(R.string.rc_repeat_share), pct(rep.repeatShare())));
            kc.addView(note(m, m.getString(R.string.rcr_patterns_note, day(rep.exactFrom))));
            out.addView(kc, cardLp());
        }
        // ---- milestones
        if (!rep.milestones.isEmpty()) {
            out.addView(Widgets.section(m, m.getString(R.string.rc_milestones)));
            LinearLayout mc = card(m);
            for (RecapStats.Milestone ms : rep.milestones) mc.addView(kv(m, milestone(m, ms), day(ms.when)));
            out.addView(mc, cardLp());
        }
    }

    private static void taste(MainActivity m, LinearLayout out, RecapStats.Report rep, Runnable reload) {
        out.addView(Widgets.section(m, m.getString(R.string.rcr_taste)));
        // countries listening breakdown (world atlas + proportional country list)
        if (!rep.topCountries.isEmpty()) {
            LinearLayout wc = card(m);
            long countryKnownMs = 0;
            for (RecapStats.Rank cr : rep.topCountries) countryKnownMs += cr.ms;
            long denom = Math.max(1L, countryKnownMs);
            wc.addView(Ui.text(m, m.getString(R.string.rc_world_count, rep.topCountries.size()), 15f, Ui.semibold, Ui.text()));
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(168));
            mlp.topMargin = Ui.dp(10);
            mlp.bottomMargin = Ui.dp(10);
            wc.addView(new RecapWorld.WorldMapView(m, rep.topCountries, denom, RecapThemes.NEON), mlp);
            int maxShow = Math.min(6, rep.topCountries.size());
            for (int i = 0; i < maxShow; i++) {
                RecapStats.Rank cr = rep.topCountries.get(i);
                RecapWorld.CountryMeta cm = RecapWorld.metaOf(cr.key);
                String flag = cm != null ? cm.flag : "";
                int col = cm != null ? cm.color : RecapCharts.series(i);
                float share = cr.ms / (float) denom;
                LinearLayout row = new LinearLayout(m);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(0, Ui.dp(6), 0, Ui.dp(6));
                LinearLayout head = new LinearLayout(m);
                head.setGravity(Gravity.CENTER_VERTICAL);
                TextView left = Ui.text(m, flag + " " + cr.name, 14f, Ui.semibold, Ui.text());
                head.addView(left);
                if (cr.sub != null && !cr.sub.isEmpty()) {
                    TextView song = Ui.text(m, " · " + cr.sub, 12.5f, Ui.regular, Ui.text2());
                    song.setSingleLine(true);
                    song.setEllipsize(android.text.TextUtils.TruncateAt.END);
                    head.addView(song, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                } else {
                    head.addView(new View(m), new LinearLayout.LayoutParams(0, 1, 1f));
                }
                TextView pctV = Ui.text(m, pct(share), 13.5f, Ui.bold, col);
                pctV.setPadding(Ui.dp(8), 0, 0, 0);
                head.addView(pctV);
                row.addView(head, Widgets.MW);
                // Crisp proportional bar
                FrameLayout track = new FrameLayout(m);
                track.setBackground(Ui.round(Ui.alpha(Ui.text(), 0.08f), 4));
                View fill = new View(m);
                fill.setBackground(Ui.round(col, 4));
                int pctW = Math.max(4, Math.round(share * 100f));
                LinearLayout barWrap = new LinearLayout(m);
                barWrap.addView(fill, new LinearLayout.LayoutParams(0, Ui.dp(6), pctW));
                if (pctW < 100) barWrap.addView(new View(m), new LinearLayout.LayoutParams(0, Ui.dp(6), 100 - pctW));
                track.addView(barWrap, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(6)));
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(6));
                blp.topMargin = Ui.dp(5);
                row.addView(track, blp);
                wc.addView(row, Widgets.MW);
            }
            out.addView(wc, cardLp());
        }
        if (rep.history != null) {
            RecapPersonal.History h = rep.history;
            LinearLayout hc = card(m);
            hc.addView(title(m, m.getString(R.string.rc_monthly_genres)));
            hc.addView(wrap(Ui.text(m, RecapCards.historyTitle(m, h), 13f, Ui.regular, Ui.text2())));
            String[] labs = new String[h.months.size()];
            for (int i = 0; i < labs.length; i++) labs[i] = String.valueOf(RecapPersonal.monthOf(h.months.get(i)));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.topMargin = Ui.dp(10);
            hc.addView(new RecapCharts.Stack(m, h.shares, labs), cl);
            float rest = 0;
            for (float[] f : h.shares) if (f != null) rest = Math.max(rest, f[f.length - 1]);
            for (int i = 0; i < h.genres.size(); i++) hc.addView(legendRow(m, RecapCharts.series(i), RecapCards.genre(m, h.genres.get(i)), ""));
            if (rest > 0.005f) hc.addView(legendRow(m, Ui.alpha(Ui.text(), 0.18f), m.getString(R.string.rcs_other), ""));
            int from = 0;
            while (from < labs.length && h.top.get(from) == null) from++;   // before the first month with anything
            for (int i = from; i < labs.length; i++) hc.addView(kv(m, RecapCards.month(RecapPersonal.monthOf(h.months.get(i))),
                    h.top.get(i) == null ? m.getString(R.string.rcs_no_data) : RecapCards.genre(m, h.top.get(i)) + " " + pct(h.topShare.get(i))));
            hc.addView(note(m, m.getString(R.string.rcr_history_note, pct(h.known), h.genres.size())));
            out.addView(hc, cardLp());
        }
        if (!rep.yearMs.isEmpty()) {
            LinearLayout yc = card(m);
            yc.addView(title(m, m.getString(R.string.rcr_years)));
            int from = Math.max(rep.yearMs.firstKey(), rep.yearMs.lastKey() - 39), n = rep.yearMs.lastKey() - from + 1;
            long[] vals = new long[n];
            String[] labs = new String[n];
            for (int i = 0; i < n; i++) {
                vals[i] = rep.yearMs.getOrDefault(from + i, 0L);
                labs[i] = n <= 6 || (from + i) % (n <= 20 ? 5 : 10) == 0 ? String.valueOf(from + i) : "";
            }
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.topMargin = Ui.dp(10);
            yc.addView(new RecapCharts.Bars(m, vals, labs), cl);
            for (int i = 0; i < Math.min(3, rep.decades.size()); i++) {
                long known = 0;
                for (RecapStats.Rank r : rep.decades) known += r.ms;
                yc.addView(kv(m, (i + 1) + ". " + rep.decades.get(i).name, pct(known == 0 ? 0 : rep.decades.get(i).ms / (float) known)));
            }
            if (rep.age != null) {
                RecapPersonal.Age a = rep.age;
                yc.addView(kv(m, m.getString(R.string.rcr_age), m.getString(R.string.rcs_age_value, a.age)));
                yc.addView(note(m, m.getString(R.string.rcr_age_how, RecapRules.ageBase, a.refYear, a.midYear, a.age, RecapRules.ageWindow, a.from == a.to ? String.valueOf(a.from) : a.from + "–" + a.to)));
            } else yc.addView(note(m, m.getString(R.string.rcr_age_none)));
            yc.addView(note(m, m.getString(R.string.rc_year_known, pct(rep.knownYearShare))));
            out.addView(yc, cardLp());
        }
        if (rep.topGenres.isEmpty() && rep.yearMs.isEmpty() && !RecapMeta.lookupsOn(m)) {
            LinearLayout gc = card(m);
            gc.addView(note(m, m.getString(R.string.rc_genres_off)));
            TextView on = pill(m, m.getString(R.string.rc_genres_turn_on), Ui.ACCENT, 0xFFFFFFFF);
            on.setOnClickListener(v -> RecapMeta.askToEnable(m, reload));
            LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(38));
            ol.topMargin = Ui.dp(10);
            gc.addView(on, ol);
            out.addView(gc, cardLp());
        }
        else if (!rep.topGenres.isEmpty()) out.addView(Widgets.caption(m, m.getString(R.string.rc_genre_note)));
        if (!rep.seasonTops.isEmpty()) {
            LinearLayout sc = card(m);
            sc.addView(title(m, m.getString(R.string.rcs_seasons_title)));
            for (RecapPersonal.SeasonTop t : rep.seasonTops)
                sc.addView(kv(m, period(m, t.season), t.top == null ? m.getString(R.string.rcr_none) : t.top.name + " · " + m.getString(R.string.recap_plays, t.top.plays)));
            out.addView(sc, cardLp());
        }
        if (rep.rivals != null) {
            RecapPersonal.Rivals v = rep.rivals;
            LinearLayout rc = card(m);
            rc.addView(title(m, m.getString(R.string.rcr_rivals)));
            List<long[]> rows = new ArrayList<>();
            rows.add(v.sumA); rows.add(v.sumB);
            String[] labs = new String[v.sumA.length];
            java.util.Arrays.fill(labs, "");
            List<Long> months = RecapPersonal.months(rep.period, Math.min(rep.period.end, System.currentTimeMillis()));
            for (int i = 1; i < labs.length && i <= months.size(); i++) labs[i] = String.valueOf(RecapPersonal.monthOf(months.get(i - 1)));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            cl.topMargin = Ui.dp(10);
            rc.addView(new RecapCharts.Lines(m, rows, labs), cl);
            rc.addView(legendRow(m, RecapCharts.series(0), v.a.name, dur(m, v.a.ms)));
            rc.addView(legendRow(m, RecapCharts.series(1), v.b.name, dur(m, v.b.ms)));
            rc.addView(note(m, m.getString(R.string.rcr_rivals_turns, v.leadChanges)));
            out.addView(rc, cardLp());
        }
        LinearLayout tc = card(m);
        tc.addView(kv(m, m.getString(R.string.rc_concentration), pct(rep.concentration)));
        tc.addView(kv(m, m.getString(R.string.rc_diversity), Math.round(rep.diversity * 100) + " / 100"));
        if (rep.newMusicShare >= 0) tc.addView(kv(m, m.getString(R.string.rc_new_vs_old), pct(rep.newMusicShare) + " : " + pct(1 - rep.newMusicShare)));
        tc.addView(note(m, m.getString(R.string.rc_taste_note)));
        out.addView(tc, cardLp());
        if (rep.artistTrend.size() >= 1 && rep.monthMs.size() >= 2) {
            LinearLayout lc = card(m);
            lc.addView(Ui.text(m, m.getString(R.string.rc_artist_trend), 15f, Ui.semibold, Ui.text()));
            List<String> months = new ArrayList<>(rep.monthMs.keySet());
            if (months.size() > 12) months = months.subList(months.size() - 12, months.size());
            List<long[]> rows = new ArrayList<>();
            int si = 0;
            for (Map.Entry<String, java.util.LinkedHashMap<String, Long>> e : rep.artistTrend.entrySet()) {
                long[] r = new long[months.size()];
                for (int i = 0; i < months.size(); i++) { Long v = e.getValue().get(months.get(i)); r[i] = v == null ? 0 : v; }
                rows.add(r);
            }
            String[] labs = new String[months.size()];
            for (int i = 0; i < labs.length; i++) labs[i] = String.valueOf(Integer.parseInt(months.get(i).substring(5)));
            LinearLayout.LayoutParams ll = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ll.topMargin = Ui.dp(10);
            lc.addView(new RecapCharts.Lines(m, rows, labs), ll);
            for (String a : rep.artistTrend.keySet()) lc.addView(legendRow(m, RecapCharts.series(si++), a, ""));
            out.addView(lc, cardLp());
        }
        if (rep.monthlyArtists.size() >= 2) {
            LinearLayout rc = card(m);
            rc.addView(Ui.text(m, m.getString(R.string.rc_monthly_artists), 15f, Ui.semibold, Ui.text()));
            List<String> months = new ArrayList<>(rep.monthlyArtists.keySet());
            for (int i = months.size() - 1; i >= Math.max(0, months.size() - 12); i--) {
                String k = months.get(i);
                StringBuilder sb = new StringBuilder();
                List<RecapStats.Rank> l = rep.monthlyArtists.get(k);
                for (int j = 0; j < Math.min(3, l.size()); j++) sb.append(j == 0 ? "" : "  ").append(j + 1).append(".\u00A0").append(l.get(j).name.replace(' ', '\u00A0'));
                rc.addView(kv(m, monthShort(k), sb.toString()));
            }
            out.addView(rc, cardLp());
        }
        if (rep.history == null && rep.monthlyGenres.size() >= 2) {
            LinearLayout rc = card(m);
            rc.addView(Ui.text(m, m.getString(R.string.rc_monthly_genres), 15f, Ui.semibold, Ui.text()));
            List<String> months = new ArrayList<>(rep.monthlyGenres.keySet());
            for (int i = months.size() - 1; i >= Math.max(0, months.size() - 12); i--) {
                String k = months.get(i);
                StringBuilder sb = new StringBuilder();
                List<RecapStats.Rank> l = rep.monthlyGenres.get(k);
                for (int j = 0; j < Math.min(3, l.size()); j++) sb.append(j == 0 ? "" : ", ").append(RecapCards.genre(m, l.get(j).name));
                rc.addView(kv(m, monthShort(k), sb.toString()));
            }
            out.addView(rc, cardLp());
        }
    }

    private static void found(MainActivity m, LinearLayout out, RecapStats.Report rep, RecapStats.Data d, String ctx) {
        out.addView(Widgets.section(m, m.getString(R.string.rcr_found)));
        if (rep.firstPlay != null) {
            LinearLayout fc = card(m);
            fc.addView(kv(m, m.getString(R.string.rcr_first_play), song(rep.firstPlay)));
            if (rep.lastPlay != rep.firstPlay) fc.addView(kv(m, m.getString(rep.ongoing ? R.string.rcr_last_yet : R.string.rcr_last_play), song(rep.lastPlay)));
            if (rep.discovery != null) fc.addView(kv(m, m.getString(R.string.rcs_find_label), rep.discovery.artist.name + "\n" + dayTime(rep.discovery.first) + "\n" + dur(m, rep.discovery.artist.ms)));
            out.addView(fc, cardLp());
        }
        if (rep.firstDay != null) {
            out.addView(Widgets.sectionLabel(m, m.getString(R.string.rcr_first_day), Icons.RECAP, null));
            List<Widgets.Item> one = new ArrayList<>();
            one.add(trackItem(m, rep.firstDay.song, m.getString(R.string.rcr_first_day_sub, day(rep.firstDay.first), rep.firstDay.plays)));
            out.addView(trackCard(m, one, 1, ctx));
        }
        if (rep.climber != null) {
            out.addView(Widgets.sectionLabel(m, m.getString(R.string.rcs_climb_label), Icons.RECAP, null));
            List<Widgets.Item> one = new ArrayList<>();
            one.add(trackItem(m, rep.climber, m.getString(R.string.rcs_climb_detail, rep.climber.prevRank, RecapPersonal.place(rep.topTracks, rep.climber))));
            out.addView(trackCard(m, one, 1, ctx));
        }
        LinearLayout xc = card(m);
        xc.addView(kv(m, m.getString(R.string.rc_new_artists), String.valueOf(rep.newArtists.size())));
        xc.addView(kv(m, m.getString(R.string.rc_new_tracks), String.valueOf(rep.newTracks.size())));
        xc.addView(kv(m, m.getString(R.string.rc_discovery_share), pct(rep.discoveryShare)));
        if (rep.consistentArtist != null)
            xc.addView(kv(m, m.getString(R.string.rc_consistent), rep.consistentArtist.name + " · " + m.getString(R.string.rc_days_listened, rep.consistentDays)));
        out.addView(xc, cardLp());
        if (!rep.newTracks.isEmpty()) {
            out.addView(Widgets.sectionLabel(m, m.getString(R.string.rc_top_new_tracks), Icons.RECAP,
                    v -> m.push(new ListPage(m, m.getString(R.string.rc_new_tracks), ctx, rep, ListPage.NEW_TRACKS))));
            out.addView(trackCard(m, trackItems(m, rep.newTracks), 5, ctx));
        }
        if (!rep.newArtists.isEmpty()) {
            out.addView(Widgets.sectionLabel(m, m.getString(R.string.rc_new_artists), Icons.RECAP, null));
            artistRail(m, out, rep.newArtists, 15, null);
        }
        if (!rep.rediscovered.isEmpty()) {
            out.addView(Widgets.sectionLabel(m, m.getString(R.string.rc_rediscovered), Icons.RECAP, null));
            List<Widgets.Item> items = new ArrayList<>();
            for (RecapStats.Rank r : rep.rediscovered) items.add(trackItem(m, r, (r.sub == null ? "" : r.sub + " · ") + m.getString(R.string.rc_days_away, r.daysAway)));
            out.addView(trackCard(m, items, 10, ctx));
        }
        if (rep.logStart > 0) out.addView(Widgets.caption(m, m.getString(R.string.rcr_first_note, day(rep.logStart))));
    }

    private static String song(RecapStats.Row r) { return r.name + (r.artist == null || r.artist.isEmpty() ? "" : " · " + r.artist) + "\n" + dayTime(r.when); }

    /** Day and time of day. */
    static String dayTime(long t) {
        String pat = android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "yMMMdjmm");
        return new SimpleDateFormat(pat, Locale.getDefault()).format(new Date(t));
    }

    private static void type(MainActivity m, LinearLayout out, RecapStats.Report rep) {
        out.addView(Widgets.section(m, m.getString(R.string.rcr_type)));
        String[] names = m.getResources().getStringArray(R.array.rc_personas), notes = m.getResources().getStringArray(R.array.rc_persona_notes);
        int k = RecapStory.personaIndex(rep);
        LinearLayout tc = card(m);
        LinearLayout head = new LinearLayout(m);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout txt = new LinearLayout(m);
        txt.setOrientation(LinearLayout.VERTICAL);
        txt.addView(wrap(Ui.text(m, names[k], 20f, Ui.heavy, Ui.text())));
        txt.addView(wrap(Ui.text(m, notes[k], 13.5f, Ui.regular, Ui.text())));
        head.addView(txt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        RecapIds.Card id = new RecapIds.Card(m).set(k, rep.period.kind == RecapStats.YEAR, false);
        LinearLayout.LayoutParams il = new LinearLayout.LayoutParams(Ui.dp(74), Ui.dp(80));
        il.leftMargin = Ui.dp(12);
        head.addView(id, il);
        tc.addView(head, Widgets.MW);
        tc.addView(kv(m, m.getString(R.string.rcr_why), RecapCards.reason(m, rep, k)));
        if (rep.prev != null) {
            int was = RecapIds.typeOf(m, rep.prev);
            tc.addView(kv(m, m.getString(R.string.rcr_prev_type), was < 0 ? m.getString(R.string.rcr_none) : names[was]));
        }
        out.addView(tc, cardLp());

        LinearLayout mc = card(m);
        mc.addView(title(m, m.getString(R.string.rcr_mix)));
        float[] w = RecapStory.typeWeights(rep);
        float all = 0;
        for (float x : w) all += x;
        Integer[] by = new Integer[w.length];
        for (int i = 0; i < by.length; i++) by[i] = i;
        java.util.Arrays.sort(by, (a, b) -> w[a] != w[b] ? Float.compare(w[b], w[a]) : Integer.compare(a, b));
        for (int i : by) mc.addView(legendRow(m, RecapIds.Card.COL[i], names[i], pct(all <= 0 ? 0 : w[i] / all)));
        out.addView(mc, cardLp());

        List<RecapIds.Entry> got = RecapIds.all(m);
        out.addView(RecapIds.entryRow(m, RecapIds.collected(got)));
        out.addView(Widgets.caption(m, RecapIds.allRegularCollected(got) ? m.getString(R.string.rc_ids_hidden_unlocked)
                : m.getString(R.string.rc_ids_hidden_locked, RecapIds.collected(got), RecapStory.TYPES)));
    }

    static String monthShort(String ym) {
        try {
            int y = Integer.parseInt(ym.substring(0, 4)), mo = Integer.parseInt(ym.substring(5, 7));
            String pat = android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), "yMMM");
            return new SimpleDateFormat(pat, Locale.getDefault()).format(new Date(RecapStats.month(y, mo).start));
        } catch (Exception e) { return ym; }
    }

    static String hourLabel(Context c, int h) {
        Calendar k = Calendar.getInstance();
        k.set(Calendar.HOUR_OF_DAY, h);
        k.set(Calendar.MINUTE, 0);
        String pat = android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(),
                android.text.format.DateFormat.is24HourFormat(c) ? "H" : "ha");
        return new SimpleDateFormat(pat, Locale.getDefault()).format(k.getTime());
    }

    static String milestone(Context c, RecapStats.Milestone ms) {
        String v = String.format(Locale.getDefault(), "%,d", ms.value);
        switch (ms.kind) {
            case "plays": return c.getString(R.string.rc_ms_plays, v);
            case "hours": return c.getString(R.string.rc_ms_hours, v);
            default: return c.getString(R.string.rc_ms_artists, v);
        }
    }

    static void savePlaylist(MainActivity m, RecapStats.Report rep, String name) {
        UnifiedPlaylist.Playlist pl = periodPlaylist(m, rep);
        if (pl == null) { Toast.makeText(m, R.string.action_failed, Toast.LENGTH_SHORT).show(); return; }
        Toast.makeText(m, m.getString(R.string.rc_playlist_saved, pl.name), Toast.LENGTH_SHORT).show();
        m.push(new Pages.UnifiedPlaylistDetailPage(m, pl.id));
    }

    /**
     * The period's playlist: its 50 most played songs, most played first. One per period: made the first time,
     * refreshed after that (the songs of a period still running change), found again by the period's key.
     */
    static UnifiedPlaylist.Playlist periodPlaylist(Context c, RecapStats.Report rep) {
        if (rep == null || rep.topTracks.isEmpty()) return null;
        List<UnifiedPlaylist.Entry> entries = new ArrayList<>();
        for (int i = 0; i < Math.min(50, rep.topTracks.size()); i++)
            entries.add(UnifiedPlaylist.Entry.fromTrack(track(rep.topTracks.get(i))));
        String key = "rc_pl_" + rep.period.key();
        android.content.SharedPreferences sp = MainActivity.prefs(c);
        UnifiedPlaylist.Playlist pl = UnifiedPlaylist.get(c, sp.getString(key, ""));
        if (pl == null) {
            pl = UnifiedPlaylist.create(c, c.getString(R.string.rc_recap_of, period(c, rep.period)), c.getString(R.string.rc_playlist_desc));
            if (pl == null) return null;
            sp.edit().putString(key, pl.id).apply();
        }
        UnifiedPlaylist.replaceTracks(c, pl.id, entries);
        return pl;
    }

    /** Plays the period's 50 most played songs in order, from the most played (through its playlist). */
    static void playPeriod(MainActivity m, RecapStats.Report rep) {
        Spotify.IO.execute(() -> {
            UnifiedPlaylist.Playlist pl = periodPlaylist(m, rep);
            if (pl != null) Spotify.MAIN.post(() -> { if (!m.isFinishing()) UnifiedPlaylist.play(pl, 0, false); });
        });
    }

    // ------------------------------------------------------------------ full lists

    /** Top 100 songs / top 50 artists / top 50 albums / new songs, as a plain list. */
    static final class ListPage extends Page {
        static final int TRACKS = 0, ARTISTS = 1, ALBUMS = 2, NEW_TRACKS = 3, GENRES = 4;
        private final RecapStats.Report rep;
        private final int what;
        private final String ctx;

        ListPage(MainActivity m, String title, String ctx, RecapStats.Report rep, int what) {
            super(m, title, true);
            this.rep = rep; this.what = what; this.ctx = ctx;
            back = true;
            headerIcons = new int[0];
        }

        @Override void build() {
            MainActivity m = main;
            content.addView(Widgets.caption(m, period(m, rep.period)));
            content.addView(rankCard(m, rep, what, 100, ctx));
        }
    }
}

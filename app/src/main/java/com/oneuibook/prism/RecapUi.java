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
    static String name(Context c, RecapStats.Period p) { return c.getString(R.string.recap_named, period(c, p)); }

    /** The name on the ways into Recap: the season we are in. */
    static String name(Context c) { return name(c, RecapStats.current(RecapStats.SEASON, System.currentTimeMillis())); }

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

    /** Big gradient card that opens the story. */
    static View storyCard(MainActivity m, RecapStats.Report rep, android.graphics.Bitmap bg, View.OnClickListener open, View.OnClickListener share) {
        final int a = Ui.ACCENT, b = 0xFF5B4BFF;
        LinearLayout box = new LinearLayout(m) {
            private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            private final RectF r = new RectF();
            { setWillNotDraw(false); }
            @Override protected void onDraw(Canvas cv) {
                if (bg != null) { RecapArt.drawCard(cv, bg, getWidth(), getHeight(), Ui.dpf(Ui.gStyle ? 26 : 20), 0.25f); return; }
                r.set(0, 0, getWidth(), getHeight());
                p.setShader(new LinearGradient(0, 0, getWidth(), getHeight(), new int[]{a, Ui.mix(a, b, 0.55f), b}, null, Shader.TileMode.CLAMP));
                float rad = Ui.dpf(Ui.gStyle ? 26 : 20);
                cv.drawRoundRect(r, rad, rad, p);
                // soft rings
                p.setShader(null);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dpf(1.2f));
                p.setColor(0x33FFFFFF);
                for (int i = 1; i <= 4; i++) cv.drawCircle(getWidth() * 0.92f, getHeight() * 0.1f, Ui.dpf(38) * i, p);
                p.setStyle(Paint.Style.FILL);
            }
        };
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(20), Ui.dp(18), Ui.dp(20), Ui.dp(18));
        box.addView(Ui.text(m, m.getString(R.string.rc_your_recap), 13f, Ui.semibold, 0xCCFFFFFF));
        TextView title = Ui.text(m, period(m, rep.period), 28f, Ui.heavy, 0xFFFFFFFF);
        title.setLetterSpacing(-0.03f);
        box.addView(title);
        String r = range(rep.period);
        String line = minutes(rep.totalMs) + " " + m.getString(R.string.rc_minutes_word) + (r.isEmpty() ? "" : " · " + r);
        box.addView(Ui.text(m, line, 14f, Ui.medium, 0xE6FFFFFF));
        LinearLayout btns = new LinearLayout(m);
        btns.setPadding(0, Ui.dp(14), 0, 0);
        TextView play = pill(m, "▶  " + m.getString(R.string.rc_watch_story), 0xFFFFFFFF, 0xFF111111);
        play.setOnClickListener(open);
        btns.addView(play, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(40)));
        TextView sh = pill(m, m.getString(R.string.rc_share_card), 0x33FFFFFF, 0xFFFFFFFF);
        sh.setOnClickListener(share);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(40));
        sl.leftMargin = Ui.dp(8);
        btns.addView(sh, sl);
        box.addView(btns);
        box.setOnClickListener(open);
        Ui.press(box, 0.98f);
        box.setLayoutParams(cardLp());
        return box;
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

    /** Draws every section of {@code rep} into {@code out}. */
    static void render(MainActivity m, LinearLayout out, RecapStats.Report rep, RecapStats.Data d, RecapArt.Look look, Runnable reload) {
        String ctx = m.getString(R.string.rc_recap_of, period(m, rep.period));
        android.graphics.Bitmap bg = look == null ? null : look.bitmap(m, 0, null, RecapArt.screenW(m));
        out.addView(storyCard(m, rep, bg, v -> RecapStory.open(m, rep, look), v -> RecapStory.shareSummary(m, rep, bg)));

        // ---- basic figures
        out.addView(Widgets.section(m, m.getString(R.string.rc_basics)));
        List<View> tiles = new ArrayList<>();
        tiles.add(tile(m, m.getString(R.string.rc_total_time), dur(m, rep.totalMs), delta(m, rep.deltaMs(), rep.period)));
        tiles.add(tile(m, m.getString(R.string.rc_plays), String.format(Locale.getDefault(), "%,d", rep.plays), delta(m, rep.deltaPlays(), rep.period)));
        tiles.add(tile(m, m.getString(R.string.rc_unique_tracks), String.format(Locale.getDefault(), "%,d", rep.uniqueTracks), null));
        tiles.add(tile(m, m.getString(R.string.rc_artists), String.format(Locale.getDefault(), "%,d", rep.artists), null));
        tiles.add(tile(m, m.getString(R.string.rc_albums), String.format(Locale.getDefault(), "%,d", rep.albums), null));
        tiles.add(tile(m, m.getString(R.string.rc_daily_avg), dur(m, rep.dailyAvgMs), m.getString(R.string.rc_over_days, rep.days)));
        out.addView(grid(m, tiles));

        // ---- rankings
        if (!rep.topTracks.isEmpty()) {
            List<Widgets.Item> items = trackItems(m, rep.topTracks);
            out.addView(Widgets.sectionMore(m, m.getString(R.string.rc_top_tracks_n, rep.topTracks.size()),
                    v -> m.push(new ListPage(m, m.getString(R.string.rc_top_tracks), ctx, rep, ListPage.TRACKS))));
            out.addView(trackCard(m, items, 10, ctx));
        }
        if (!rep.topArtists.isEmpty()) {
            out.addView(Widgets.sectionMore(m, m.getString(R.string.rc_top_artists_n, rep.topArtists.size()),
                    v -> m.push(new ListPage(m, m.getString(R.string.recap_top_artists), ctx, rep, ListPage.ARTISTS))));
            artistRail(m, out, rep.topArtists, 10, rep);
            // share of listening per artist
            LinearLayout sc = card(m);
            sc.addView(Ui.text(m, m.getString(R.string.rc_artist_share), 15f, Ui.semibold, Ui.text()));
            int n = Math.min(5, rep.topArtists.size());
            float[] parts = new float[n];
            float used = 0;
            for (int i = 0; i < n; i++) { parts[i] = rep.artistShare(rep.topArtists.get(i)); used += parts[i]; }
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(14));
            bl.topMargin = Ui.dp(10); bl.bottomMargin = Ui.dp(6);
            sc.addView(new RecapCharts.ShareBar(m, parts), bl);
            for (int i = 0; i < n; i++) sc.addView(legendRow(m, RecapCharts.series(i), rep.topArtists.get(i).name, pct(parts[i])));
            if (used < 0.995f) sc.addView(legendRow(m, Ui.alpha(Ui.text(), 0.18f), m.getString(R.string.rc_others), pct(Math.max(0, 1 - used))));
            LinearLayout.LayoutParams sl = cardLp();
            sl.topMargin = Ui.dp(12);
            out.addView(sc, sl);
        }
        if (!rep.topAlbums.isEmpty()) {
            out.addView(Widgets.sectionMore(m, m.getString(R.string.rc_top_albums_n, rep.topAlbums.size()),
                    v -> m.push(new ListPage(m, m.getString(R.string.recap_top_albums), ctx, rep, ListPage.ALBUMS))));
            albumRail(m, out, rep.topAlbums, 10);
        }
        if (rep.mostRepeated != null && rep.mostRepeatedRun >= 2) {
            out.addView(Widgets.section(m, m.getString(R.string.rc_most_repeated)));
            List<Widgets.Item> one = new ArrayList<>();
            one.add(trackItem(m, rep.mostRepeated, m.getString(R.string.rc_in_a_row, rep.mostRepeatedRun)));
            out.addView(trackCard(m, one, 1, ctx));
        }
        // countries listening breakdown (world atlas + proportional country list)
        if (!rep.topCountries.isEmpty()) {
            out.addView(Widgets.section(m, m.getString(R.string.rc_countries)));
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
        // genres and release decades
        if (!rep.topGenres.isEmpty() || !rep.decades.isEmpty()) {
            out.addView(Widgets.section(m, m.getString(R.string.rc_genres_decades)));
            LinearLayout gc = card(m);
            if (!rep.topGenres.isEmpty()) {
                gc.addView(Ui.text(m, m.getString(R.string.rc_top_genres), 15f, Ui.semibold, Ui.text()));
                for (int i = 0; i < Math.min(8, rep.topGenres.size()); i++) {
                    RecapStats.Rank g = rep.topGenres.get(i);
                    gc.addView(kv(m, (i + 1) + ". " + g.name, pct(rep.totalMs == 0 ? 0 : g.ms / (float) rep.totalMs)));
                }
                gc.addView(note(m, m.getString(R.string.rc_genre_note)));
            }
            if (!rep.decades.isEmpty()) {
                if (!rep.topGenres.isEmpty()) gc.addView(new View(m), new LinearLayout.LayoutParams(1, Ui.dp(14)));
                gc.addView(Ui.text(m, m.getString(R.string.rc_decades), 15f, Ui.semibold, Ui.text()));
                long known = 0;
                for (RecapStats.Rank r : rep.decades) known += r.ms;
                for (int i = 0; i < rep.decades.size(); i++) {
                    RecapStats.Rank g = rep.decades.get(i);
                    gc.addView(kv(m, (i + 1) + ". " + g.name, pct(known == 0 ? 0 : g.ms / (float) known)));
                }
                gc.addView(note(m, m.getString(R.string.rc_year_known, pct(rep.knownYearShare))));
            }
            out.addView(gc, cardLp());
        } else if (!RecapMeta.lookupsOn(m)) {
            out.addView(Widgets.section(m, m.getString(R.string.rc_genres_decades)));
            LinearLayout gc = card(m);
            gc.addView(note(m, m.getString(R.string.rc_genres_off)));
            TextView on = pill(m, m.getString(R.string.rc_genres_turn_on), Ui.ACCENT, 0xFFFFFFFF);
            on.setOnClickListener(v -> RecapMeta.askToEnable(m, reload));
            LinearLayout.LayoutParams ol = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(38));
            ol.topMargin = Ui.dp(10);
            gc.addView(on, ol);
            out.addView(gc, cardLp());
        }

        // ---- patterns (exact records only)
        out.addView(Widgets.section(m, m.getString(R.string.rc_patterns)));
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
            kc.addView(note(m, m.getString(R.string.rc_patterns_note, day(rep.exactFrom))));
            out.addView(kc, cardLp());
        }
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

        // ---- taste
        out.addView(Widgets.section(m, m.getString(R.string.rc_taste)));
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
                for (int j = 0; j < Math.min(3, l.size()); j++) sb.append(j == 0 ? "" : "  ").append(j + 1).append(". ").append(l.get(j).name);
                rc.addView(kv(m, monthShort(k), sb.toString()));
            }
            out.addView(rc, cardLp());
        }
        if (rep.monthlyGenres.size() >= 2) {
            LinearLayout rc = card(m);
            rc.addView(Ui.text(m, m.getString(R.string.rc_monthly_genres), 15f, Ui.semibold, Ui.text()));
            List<String> months = new ArrayList<>(rep.monthlyGenres.keySet());
            for (int i = months.size() - 1; i >= Math.max(0, months.size() - 12); i--) {
                String k = months.get(i);
                StringBuilder sb = new StringBuilder();
                List<RecapStats.Rank> l = rep.monthlyGenres.get(k);
                for (int j = 0; j < Math.min(3, l.size()); j++) sb.append(j == 0 ? "" : ", ").append(l.get(j).name);
                rc.addView(kv(m, monthShort(k), sb.toString()));
            }
            out.addView(rc, cardLp());
        }

        // ---- discovery
        out.addView(Widgets.section(m, m.getString(R.string.rc_discovery)));
        LinearLayout xc = card(m);
        xc.addView(kv(m, m.getString(R.string.rc_new_artists), String.valueOf(rep.newArtists.size())));
        xc.addView(kv(m, m.getString(R.string.rc_new_tracks), String.valueOf(rep.newTracks.size())));
        xc.addView(kv(m, m.getString(R.string.rc_discovery_share), pct(rep.discoveryShare)));
        if (rep.consistentArtist != null)
            xc.addView(kv(m, m.getString(R.string.rc_consistent), rep.consistentArtist.name + " · " + m.getString(R.string.rc_days_listened, rep.consistentDays)));
        out.addView(xc, cardLp());
        if (!rep.newTracks.isEmpty()) {
            out.addView(Widgets.sectionMore(m, m.getString(R.string.rc_top_new_tracks),
                    v -> m.push(new ListPage(m, m.getString(R.string.rc_new_tracks), ctx, rep, ListPage.NEW_TRACKS))));
            out.addView(trackCard(m, trackItems(m, rep.newTracks), 5, ctx));
        }
        if (!rep.newArtists.isEmpty()) {
            out.addView(Widgets.section(m, m.getString(R.string.rc_new_artists)));
            artistRail(m, out, rep.newArtists, 15, null);
        }
        if (!rep.rediscovered.isEmpty()) {
            out.addView(Widgets.section(m, m.getString(R.string.rc_rediscovered)));
            List<Widgets.Item> items = new ArrayList<>();
            for (RecapStats.Rank r : rep.rediscovered) items.add(trackItem(m, r, (r.sub == null ? "" : r.sub + " · ") + m.getString(R.string.rc_days_away, r.daysAway)));
            out.addView(trackCard(m, items, 10, ctx));
        }

        // ---- milestones
        if (!rep.milestones.isEmpty()) {
            out.addView(Widgets.section(m, m.getString(R.string.rc_milestones)));
            LinearLayout mc = card(m);
            for (RecapStats.Milestone ms : rep.milestones) mc.addView(kv(m, milestone(m, ms), day(ms.when)));
            out.addView(mc, cardLp());
        }

        // ---- playlist + notes
        if (!rep.topTracks.isEmpty()) {
            out.addView(Widgets.section(m, m.getString(R.string.rc_playlist)));
            LinearLayout pc = card(m);
            pc.addView(note(m, m.getString(R.string.rc_playlist_note, Math.min(50, rep.topTracks.size()))));
            LinearLayout row = new LinearLayout(m);
            row.setPadding(0, Ui.dp(10), 0, 0);
            TextView play = pill(m, "▶  " + m.getString(R.string.rc_play_all), Ui.ACCENT, 0xFFFFFFFF);
            play.setOnClickListener(v -> playPeriod(m, rep));
            row.addView(play, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(38)));
            TextView save = pill(m, m.getString(R.string.rc_save_playlist), Ui.chip(), Ui.text());
            save.setOnClickListener(v -> savePlaylist(m, rep, ctx));
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(38));
            sl.leftMargin = Ui.dp(8);
            row.addView(save, sl);
            pc.addView(row);
            out.addView(pc, cardLp());
        }
        String scope = m.getString(R.string.rc_scope, d.since > 0 ? day(d.since) : m.getString(R.string.rc_not_yet));
        if (rep.hasEstimate) scope += "\n" + m.getString(R.string.rc_estimate_note);
        out.addView(Widgets.caption(m, scope));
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
        static final int TRACKS = 0, ARTISTS = 1, ALBUMS = 2, NEW_TRACKS = 3;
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
            if (what == TRACKS || what == NEW_TRACKS) {
                content.addView(trackCard(m, trackItems(m, what == TRACKS ? rep.topTracks : rep.newTracks), 100, ctx));
                return;
            }
            List<RecapStats.Rank> l = what == ARTISTS ? rep.topArtists : rep.topAlbums;
            LinearLayout card = new LinearLayout(m);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(Ui.round(Ui.card(), Ui.cardRadius()));
            card.setClipToOutline(true);
            for (int i = 0; i < l.size(); i++) {
                RecapStats.Rank a = l.get(i);
                Widgets.Item it = new Widgets.Item();
                it.type = what == ARTISTS ? "ytm_artist" : "album";
                it.title = a.name;
                it.image = a.art;
                it.subtitle = what == ARTISTS
                        ? dur(m, a.ms) + " · " + pct(rep.artistShare(a)) + " · " + m.getString(R.string.recap_plays, a.plays)
                        : (a.sub == null ? "" : a.sub + " · ") + m.getString(R.string.recap_plays, a.plays);
                card.addView(Widgets.trackRow(m, it, i + 1, v -> { if (what == ARTISTS) openArtist(m, a); else openAlbum(m, a); }, null), Widgets.MW);
            }
            card.setLayoutParams(cardLp());
            content.addView(card);
        }
    }
}

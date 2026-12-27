package com.oneuibook.prism;

import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

import java.util.ArrayList;
import java.util.List;

/** Screens for {@link Reco}: the mixes and the "New" shelf on Home, a mix's page, and the New (digging) page. */
final class RecoUi {
    private RecoUi() {}

    private static String mixTitle(MainActivity m, Reco.Mix x) {
        return m.getString(R.string.reco_mix_title, x.artists.isEmpty() ? "" : x.artists.get(0)).trim();
    }

    /** Home: the day's mixes. The "New" songs are on Explore. */
    static void home(Page p, LinearLayout slot) {
        MainActivity m = p.main;
        Reco.daily(m, false, d -> {
            slot.removeAllViews();
            if (d.mixes.isEmpty()) return;
            slot.addView(Widgets.sectionLabel(m, m.getString(R.string.reco_mixes), Icons.WAVE, null));
            LinearLayout row = Widgets.rail(slot, 8);
            int sz = Widgets.squareDp();
            for (Reco.Mix x : d.mixes) {
                Widgets.Item it = new Widgets.Item();
                it.type = "playlist";
                it.title = mixTitle(m, x);
                it.subtitle = m.getString(R.string.n_tracks, x.tracks.size());
                it.image = x.tracks.get(0).image;
                Widgets.addToRail(row, Widgets.squareCard(m, it, sz, v -> m.push(new MixPage(m, x))), Ui.dp(sz));
            }
        });
    }

    /** The list itself becomes the queue; the radio only takes over after its last song. */
    private static void play(MainActivity m, List<Widgets.Item> l, int i, String title) { m.playYtmList(l, i, null, title); }

    private static View playRow(MainActivity m, List<Widgets.Item> l, String title) {
        LinearLayout row = new LinearLayout(m);
        row.setPadding(Ui.dp(16), Ui.dp(6), Ui.dp(16), Ui.dp(10));
        row.addView(Pages.DetailPage.pillButton(m, Icons.PLAY_SMALL, m.getString(R.string.play), true, v -> play(m, l, 0, title)),
                new LinearLayout.LayoutParams(0, Ui.dp(46), 1f));
        row.addView(new View(m), new LinearLayout.LayoutParams(Ui.dp(10), 1));
        row.addView(Pages.DetailPage.pillButton(m, Icons.SHUFFLE, m.getString(R.string.shuffle), false, v -> {
            Player.shuffle = true;
            play(m, l, (int) (Math.random() * l.size()), title);
        }), new LinearLayout.LayoutParams(0, Ui.dp(46), 1f));
        return row;
    }

    /** One of the day's mixes. */
    static final class MixPage extends Page {
        final Reco.Mix mix;

        MixPage(MainActivity m, Reco.Mix x) {
            super(m, mixTitle(m, x), true);
            mix = x;
            back = true;
            headerIcons = new int[0];
        }

        @Override void build() {
            MainActivity m = main;
            content.addView(Widgets.caption(m, m.getString(R.string.reco_mix_note, String.join(", ", mix.artists))));
            content.addView(playRow(m, mix.tracks, title), Widgets.MW);
            for (int i = 0; i < mix.tracks.size(); i++) {
                final int idx = i;
                Widgets.Item it = mix.tracks.get(i);
                content.addView(Widgets.trackRow(m, it, 0, v -> play(m, mix.tracks, idx, title), v -> m.trackMenu(it, v)), Widgets.MW);
            }
        }
    }

    /** Explore: unheard music for the user's taste under a wall of its covers, then the genres. */
    static void explore(Pages.ExplorePage p, LinearLayout into, boolean again) {
        MainActivity m = p.main;
        into.removeAllViews();
        into.addView(Widgets.spinner(m, 260));
        Reco.daily(m, again, d -> {
            if (into.getParent() != p.content) return;
            into.removeAllViews();
            p.content.setBackground(null);
            if (d.isEmpty()) {
                into.addView(Widgets.retryCaption(m, () -> explore(p, into, false)));
                genres(m, into);
                return;
            }
            List<String> covers = new ArrayList<>();
            for (List<Widgets.Item> l : java.util.Arrays.asList(d.albums, d.picks, d.fresh, d.newArtists))
                for (Widgets.Item x : l.subList(0, Math.min(6, l.size()))) covers.add(x.image);
            p.backdrop(into, covers, false);
            if (!d.picks.isEmpty()) {
                String t = m.getString(R.string.reco_picks);
                LinearLayout head = (LinearLayout) Widgets.sectionLabel(m, t, Icons.STAR, null);
                head.addView(Pages.ExplorePage.makeRefreshChip(m, () -> explore(p, into, true)),
                        new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(32)));
                into.addView(head);
                Widgets.trackColumns(into, d.picks, i -> play(m, d.picks, i, t));
            }
            shelf(m, into, m.getString(R.string.reco_fresh), Icons.CLOCK, d.fresh);
            if (!d.albums.isEmpty()) {
                into.addView(Widgets.sectionLabel(m, m.getString(R.string.reco_albums), Icons.ALBUM, null));
                LinearLayout row = Widgets.rail(into, 8);
                int sz = Widgets.squareDp();
                for (Widgets.Item x : d.albums) Widgets.addToRail(row, Widgets.squareCard(m, x, sz, v -> m.openItem(x)), Ui.dp(sz));
            }
            shelf(m, into, m.getString(R.string.reco_new_artists), Icons.ARTIST, d.newArtists);
            genres(m, into);
        });
    }

    /** All genres at a glance; each opens its own page. */
    private static void genres(MainActivity m, LinearLayout into) {
        into.addView(Widgets.sectionLabel(m, m.getString(R.string.browse_genres), Icons.EXPLORE, null));
        String[] g = m.getResources().getStringArray(R.array.genres);
        int gap = Ui.dp(8), avail = Widgets.contentW(m) - Ui.dp(32), cols = Math.max(3, avail / Ui.dp(150)), w = (avail - gap * (cols - 1)) / cols;
        LinearLayout row = null;
        for (int i = 1; i < g.length; i++) {
            final int at = i;
            if ((i - 1) % cols == 0) {
                row = new LinearLayout(m);
                row.setBaselineAligned(false);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rl.setMargins(Ui.dp(16), 0, Ui.dp(16), gap);
                into.addView(row, rl);
            }
            android.widget.TextView t = Ui.text(m, g[i], 15, Ui.medium, Ui.text());
            t.setGravity(android.view.Gravity.CENTER);
            android.graphics.drawable.GradientDrawable bg = Ui.round(Ui.card(), 16);
            bg.setStroke(Math.max(1, Ui.dp(0.6f)), Ui.dark ? 0x18FFFFFF : 0x0E000000);
            t.setBackground(bg);
            t.setOnClickListener(v -> m.push(new Pages.ExplorePage(m, at, g[at])));
            Ui.press(t, 0.96f);
            LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(w, Ui.dp(52));
            if ((i - 1) % cols < cols - 1) tl.rightMargin = gap;
            row.addView(t, tl);
        }
    }

    private static void shelf(MainActivity m, LinearLayout into, String title, int icon, List<Widgets.Item> l) {
        if (l.isEmpty()) return;
        into.addView(Widgets.sectionLabel(m, title, icon, null));
        Widgets.trackColumns(into, new ArrayList<>(l), i -> play(m, l, i, title));
    }
}

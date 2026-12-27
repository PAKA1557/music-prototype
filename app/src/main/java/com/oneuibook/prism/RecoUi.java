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

    /** Home: the day's mixes. The "New" songs have their own page under Explore. */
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

    /** Songs never heard before, chosen from the user's taste. */
    static final class NewPage extends Page {
        NewPage(MainActivity m) {
            super(m, m.getString(R.string.reco_new), true);
            back = true;
            headerIcons = new int[0];
        }

        @Override void build() { fill(main, slot(), false); }
    }

    /** The content of New; also shown under Explore's "New" chip. */
    static void fill(MainActivity m, LinearLayout into, boolean again) {
        into.removeAllViews();
        into.addView(Widgets.spinner(m, 200));
        Reco.daily(m, again, d -> {
            into.removeAllViews();
            if (d.isEmpty()) { into.addView(Widgets.retryCaption(m, () -> fill(m, into, false))); return; }
            LinearLayout top = new LinearLayout(m);
            top.setGravity(android.view.Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            nl.rightMargin = Ui.dp(12);
            top.setPadding(Ui.dp(Ui.gStyle ? 24 : 20), Ui.dp(4), Ui.dp(16), Ui.dp(4));
            top.addView(Widgets.caption(m, m.getString(d.seeds >= 3 ? R.string.reco_new_note : R.string.reco_new_cold)), nl);
            top.addView(Pages.ExplorePage.makeRefreshChip(m, () -> fill(m, into, true)),
                    new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(34)));
            into.addView(top, Widgets.MW);

            if (!d.picks.isEmpty()) {
                String t = m.getString(R.string.reco_picks);
                into.addView(Widgets.sectionLabel(m, t, Icons.STAR, null));
                into.addView(playRow(m, d.picks, t), Widgets.MW);
                Widgets.trackColumns(into, d.picks, i -> play(m, d.picks, i, t));
            }
            shelf(m, into, m.getString(R.string.reco_fresh), Icons.CLOCK, d.fresh);
            shelf(m, into, m.getString(R.string.reco_new_artists), Icons.ARTIST, d.newArtists);
            if (!d.albums.isEmpty()) {
                into.addView(Widgets.sectionLabel(m, m.getString(R.string.reco_albums), Icons.ALBUM, null));
                LinearLayout row = Widgets.rail(into, 8);
                int sz = Widgets.squareDp();
                for (Widgets.Item x : d.albums) Widgets.addToRail(row, Widgets.squareCard(m, x, sz, v -> m.openItem(x)), Ui.dp(sz));
            }
            for (Reco.Mix x : d.because) shelf(m, into, m.getString(R.string.reco_because, x.title), Icons.WAVE, x.tracks);
        });
    }

    private static void shelf(MainActivity m, LinearLayout into, String title, int icon, List<Widgets.Item> l) {
        if (l.isEmpty()) return;
        into.addView(Widgets.sectionLabel(m, title, icon, null));
        Widgets.trackColumns(into, new ArrayList<>(l), i -> play(m, l, i, title));
    }
}

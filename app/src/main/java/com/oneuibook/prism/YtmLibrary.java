package com.oneuibook.prism;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * The Library tab for YouTube Music: Recap, the two lists opened most, then covers of the saved playlists, albums and
 * artists, each kind under its own label. Signed out, only what lives in the app is there, with a sign-in card.
 */
final class YtmLibrary {
    private static final int PLAYLISTS = 0, ALBUMS = 1, ARTISTS = 2;
    /** Covers of the account, for the card in settings. */
    static final String PREF_COVERS = "account_covers";
    static final String LIKED = "VLLM", HISTORY = "FEmusic_history", LIST_PLAYLISTS = "FEmusic_liked_playlists";
    private static final String[] IDS = {LIST_PLAYLISTS, "FEmusic_liked_albums", "FEmusic_library_corpus_track_artists"};
    private static final String[] TYPES = {"ytm_playlist", "ytm_album", "ytm_artist"};
    private static final int[] NAMES = {R.string.lib_playlists, R.string.lib_albums, R.string.lib_artists};
    private static final int[] ICONS = {Icons.LIST, Icons.ALBUM, Icons.ARTIST};
    /** Rows of covers per kind before the full list has to be opened. */
    private static final int[] ROWS = {1, 2, 1};
    private static final long FRESH_MS = 3 * 60_000L, RETRY_MS = 30_000L;

    private final Page page;
    private final MainActivity m;
    private final boolean authed;
    private final String recapName;
    private final LinearLayout[] slots = new LinearLayout[3];
    private final List<List<Widgets.Item>> got = new ArrayList<>();
    private List<Widgets.Item> liked = new ArrayList<>(), recent = new ArrayList<>();
    private Img.ArtView likedArt, recentArt;
    private CoverCard recapCard;
    private TextView recapNote;
    private int noteRequest;
    private LinearLayout note;
    private String mine;
    private long loadedAt;
    private int waiting;
    /** Something came back empty: nothing is saved, or it could not be loaded. */
    private boolean missing;

    YtmLibrary(Page page) {
        this.page = page;
        m = page.main;
        authed = YouTubeMusic.signedIn(m);
        recapName = RecapUi.name(m);
        for (int k = 0; k < 3; k++) got.add(authed ? null : new ArrayList<>());

        page.content.addView(recapCard());
        if (authed) {
            int w = (Widgets.contentW(m) - Ui.dp(32 + 10)) / 2;
            LinearLayout row = new LinearLayout(m);
            row.setBaselineAligned(false);
            row.addView(tile(R.string.lib_liked, likedArt = new Img.ArtView(m, 0), LIKED), new LinearLayout.LayoutParams(w, Ui.dp(64)));
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(w, Ui.dp(64));
            rl.leftMargin = Ui.dp(10);
            row.addView(tile(R.string.lib_recent, recentArt = new Img.ArtView(m, 0), HISTORY), rl);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(Ui.dp(16), Ui.dp(10), Ui.dp(16), 0);
            page.content.addView(row, lp);
        }
        for (int k = 0; k < 3; k++) {
            slots[k] = page.slot();
            render(k);
        }
        note = page.slot();
        if (authed) { load(); return; }
        View card = Widgets.messageCard(m, Icons.PROFILE, m.getString(R.string.ytm_lib_signin), m.getString(R.string.ytm_sign_in),
                v -> YouTubeMusic.showSignInDialog(m, page::rebuild));
        ((LinearLayout.LayoutParams) card.getLayoutParams()).topMargin = Ui.dp(20);
        note.addView(card);
    }

    /** The tab is on screen again: show what changed since, without moving the page. */
    void refresh() {
        if (authed != YouTubeMusic.signedIn(m) || !recapName.equals(RecapUi.name(m))) { page.rebuild(); return; }
        refreshRecapNote();
        if (!mineKey().equals(mine)) render(PLAYLISTS);
        long age = SystemClock.elapsedRealtime() - loadedAt;
        if (authed && waiting == 0 && age > (missing ? RETRY_MS : FRESH_MS)) load();
    }

    private void load() {
        loadedAt = SystemClock.elapsedRealtime();
        waiting = 5;
        missing = false;
        note.removeAllViews();
        for (int k = 0; k < 3; k++) {
            final int kind = k;
            YouTubeMusic.fetchBrowseList(IDS[k], l -> {
                List<Widgets.Item> f = only(l, kind);
                // an empty answer can also be a failed one, so it never clears what is already shown
                if (!f.isEmpty() || got.get(kind) == null) {
                    boolean same = keys(f).equals(keys(got.get(kind)));
                    got.set(kind, f);
                    if (!same || f.isEmpty()) render(kind);
                }
                arrived(f.isEmpty());
            });
        }
        YouTubeMusic.fetchBrowseList(LIKED, l -> { List<Widgets.Item> s = songs(l); if (!s.isEmpty()) liked = s; arrived(s.isEmpty()); });
        YouTubeMusic.fetchBrowseList(HISTORY, l -> { List<Widgets.Item> s = songs(l); if (!s.isEmpty()) recent = s; arrived(s.isEmpty()); });
    }

    private void arrived(boolean empty) {
        missing |= empty;
        waiting--;
        if (!liked.isEmpty()) likedArt.setUrl(liked.get(0).image);
        if (!recent.isEmpty()) recentArt.setUrl(recent.get(0).image);
        if (waiting > 0) return;
        recapCovers();
        boolean nothing = UnifiedPlaylist.list(m).isEmpty();
        for (List<Widgets.Item> l : got) nothing &= l == null || l.isEmpty();
        if (!nothing) return;
        note.addView(liked.isEmpty() && recent.isEmpty() ? Widgets.retryCaption(m, this::load) : Widgets.caption(m, m.getString(R.string.empty)));
    }

    // ---------------------------------------------------------------- what is shown

    private static List<Widgets.Item> songs(List<Widgets.Item> l) {
        List<Widgets.Item> out = new ArrayList<>();
        if (l != null) for (Widgets.Item x : l) if (x.track != null) out.add(x);
        return out;
    }

    private static List<Widgets.Item> only(List<Widgets.Item> l, int kind) {
        List<Widgets.Item> out = new ArrayList<>();
        if (l != null) for (Widgets.Item x : l) if (TYPES[kind].equals(x.type) && !(kind == PLAYLISTS && builtIn(x))) out.add(x);
        return out;
    }

    /** Lists YouTube makes itself: the liked songs, which have their own button, and saved podcast episodes. */
    static boolean builtIn(Widgets.Item x) { return LIKED.equals(x.id) || "VLSE".equals(x.id); }

    private static String keys(List<Widgets.Item> l) {
        if (l == null) return "-";
        StringBuilder b = new StringBuilder();
        for (Widgets.Item x : l) b.append(x.id).append('\t').append(x.title).append('\t').append(x.image).append('\n');
        return b.toString();
    }

    private String mineKey() { return keys(mine(m)); }

    /** The playlists made in this app, as cards that open their own page. */
    static List<Widgets.Item> mine(MainActivity m) {
        List<Widgets.Item> out = new ArrayList<>();
        for (UnifiedPlaylist.Playlist pl : UnifiedPlaylist.list(m)) {
            Widgets.Item it = new Widgets.Item();
            it.type = "playlist";
            it.id = pl.id;
            it.title = pl.name;
            it.subtitle = pl.desc;
            it.count = pl.tracks.size();
            it.image = pl.coverArt();
            it.action = () -> m.push(new Pages.UnifiedPlaylistDetailPage(m, pl.id));
            out.add(it);
        }
        return out;
    }

    /** One from each list in turn, so that a single row shows both the app's own playlists and the account's. */
    static List<Widgets.Item> inTurn(List<Widgets.Item> a, List<Widgets.Item> b) {
        List<Widgets.Item> out = new ArrayList<>();
        for (int i = 0; i < Math.max(a.size(), b.size()); i++) {
            if (i < a.size()) out.add(a.get(i));
            if (i < b.size()) out.add(b.get(i));
        }
        return out;
    }

    private void render(int kind) {
        List<Widgets.Item> l = got.get(kind);
        if (kind == PLAYLISTS) {
            mine = mineKey();
            if (l != null) l = inTurn(mine(m), l);
        }
        LinearLayout slot = slots[kind];
        slot.removeAllViews();
        if (l != null && l.isEmpty()) return;
        slot.addView(Widgets.sectionLabel(m, m.getString(NAMES[kind]), ICONS[kind], v -> m.push(kind == PLAYLISTS
                ? new Pages.UnifiedPlaylistsPage(m, true) : new Pages.YtmListPage(m, m.getString(NAMES[kind]), IDS[kind]))));
        int avail = Widgets.contentW(m) - Ui.dp(32), gap = Ui.dp(12);
        int cols = Math.max(3, Math.min(6, Math.round(avail / Ui.dpf(131)))), w = (avail - gap * (cols - 1)) / cols;
        int n = l == null ? cols * ROWS[kind] : Math.min(l.size(), cols * ROWS[kind]);
        LinearLayout row = null;
        for (int i = 0; i < n; i++) {
            if (i % cols == 0) {
                row = new LinearLayout(m);
                row.setBaselineAligned(false);
                LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                rl.setMargins(Ui.dp(16), i == 0 ? 0 : Ui.dp(16), Ui.dp(16), 0);
                slot.addView(row, rl);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i % cols > 0) lp.leftMargin = gap;
            row.addView(cell(l == null ? null : l.get(i), kind, w), lp);
        }
    }

    /** A cover with its name; without an item, the empty shape that keeps its place while loading. */
    private View cell(Widgets.Item it, int kind, int w) {
        LinearLayout v = new LinearLayout(m);
        v.setOrientation(LinearLayout.VERTICAL);
        Img.ArtView art = new Img.ArtView(m, Ui.gStyle ? 18 : 12);
        art.circle = kind == ARTISTS;
        art.placeholderIcon = ICONS[kind];
        v.addView(art, new LinearLayout.LayoutParams(w, w));
        TextView t = Ui.text(m, it == null ? "" : it.title, 13, Ui.medium, Ui.text());
        if (art.circle) t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT);
        tl.topMargin = Ui.dp(8);
        v.addView(t, tl);
        if (it == null) return v;
        art.setUrl(it.image);
        v.setOnClickListener(x -> m.openItem(it));
        Ui.press(v, 0.96f);
        return v;
    }

    private View tile(int name, Img.ArtView art, String browseId) {
        FrameLayout f = new Rounded(m, 16);
        art.placeholderIcon = LIKED.equals(browseId) ? Icons.HEART : Icons.CLOCK;
        f.addView(art, new FrameLayout.LayoutParams(Ui.dp(64), Ui.dp(64)));
        TextView t = Ui.text(m, m.getString(name), 14.5f, Ui.semibold, Ui.text());
        t.setSingleLine(false);
        t.setMaxLines(2);
        FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL);
        tl.setMargins(Ui.dp(64 + 12), 0, Ui.dp(8), 0);
        f.addView(t, tl);
        f.setOnClickListener(v -> m.push(new Pages.YtmListPage(m, m.getString(name), browseId)));
        Ui.press(f, 0.97f);
        return f;
    }

    // ---------------------------------------------------------------- Recap

    /** Recap's name in front of covers from the library, which come in once they are known. */
    private View recapCard() {
        LinearLayout text = new LinearLayout(m);
        text.setOrientation(LinearLayout.VERTICAL);
        text.addView(new Icons.IconView(m, Icons.RECAP, 20, Ui.ACCENT), new LinearLayout.LayoutParams(Ui.dp(24), Ui.dp(24)));
        TextView name = Ui.text(m, recapName, 20, Ui.bold, Ui.text());
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nl.topMargin = Ui.dp(8);
        text.addView(name, nl);
        LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        sl.topMargin = Ui.dp(3);
        recapNote = Ui.text(m, m.getString(R.string.recap_card_note), 13, Ui.regular, Ui.text2());
        text.addView(recapNote, sl);
        refreshRecapNote();
        recapCard = new CoverCard(m, text, 132);
        recapCard.setOnClickListener(v -> m.push(new Pages.RecapPage(m, 1)));
        return recapCard;
    }

    /** Signal the extra annual tab without changing where the seasonal card opens. */
    private void refreshRecapNote() {
        int request = ++noteRequest;
        RecapStats.Period year = RecapStats.featuredYear(System.currentTimeMillis());
        if (year == null) {
            recapNote.setText(R.string.recap_card_note);
            return;
        }
        Spotify.IO.execute(() -> {
            boolean available = RecapStats.hasPlays(RecapStats.load(m), year);
            Spotify.MAIN.post(() -> {
                if (request == noteRequest) recapNote.setText(available
                        ? m.getString(R.string.rc_featured_note, year.year) : m.getString(R.string.recap_card_note));
            });
        });
    }

    private void recapCovers() {
        List<Widgets.Item> all = inTurn(recent, got.get(ALBUMS) == null ? new ArrayList<>() : got.get(ALBUMS));
        all.addAll(liked);
        List<String> urls = covers(all);
        recapCard.show(urls);
        saveCovers(m, all);
    }

    private static List<String> covers(List<Widgets.Item> items) {
        java.util.LinkedHashSet<String> urls = new java.util.LinkedHashSet<>();
        for (Widgets.Item x : items) if (x.image != null && !x.image.isEmpty()) urls.add(x.image);
        return new ArrayList<>(urls);
    }

    /** Remembers a few covers of what the account plays. */
    static void saveCovers(Context c, List<Widgets.Item> items) {
        List<String> l = covers(items);
        if (l.size() < 4) return;
        MainActivity.prefs(c).edit().putString(PREF_COVERS, String.join("\n", l.subList(0, Math.min(12, l.size())))).apply();
    }

    static List<String> savedCovers(Context c) {
        String s = MainActivity.prefs(c).getString(PREF_COVERS, "");
        return s.isEmpty() ? new ArrayList<>() : java.util.Arrays.asList(s.split("\n"));
    }

    /** Words in front of covers that run in from the right; without covers a plain card. */
    static final class CoverCard extends Rounded {
        private final List<Img.ArtView> art = new ArrayList<>();
        private final LinearLayout covers;
        private final View shade;

        CoverCard(MainActivity m, View text, int heightDp) {
            super(m, 20);
            int w = Widgets.contentW(m) - Ui.dp(32), side = Ui.dp(92), gap = Ui.dp(6);
            covers = new LinearLayout(m);
            for (int i = 0; i * (side + gap) < w; i++) {
                LinearLayout col = new LinearLayout(m);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setTranslationY(-Ui.dp(i % 2 == 0 ? 40 : 14));
                for (int k = 0; k < 2; k++) {
                    Img.ArtView a = new Img.ArtView(m, 10);
                    art.add(a);
                    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(side, side);
                    p.bottomMargin = p.rightMargin = gap;
                    col.addView(a, p);
                }
                covers.addView(col);
            }
            // wider and taller than the card, which clips it
            addView(covers, new FrameLayout.LayoutParams(w + side, 2 * (side + gap)));
            shade = new View(m);
            int bg = Ui.card() | 0xFF000000, clear = bg & 0xFFFFFF;
            shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{bg, 0xE0000000 | clear, 0x40000000 | clear}));
            addView(shade, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            covers.setVisibility(View.INVISIBLE);
            shade.setVisibility(View.INVISIBLE);
            FrameLayout.LayoutParams tl = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER_VERTICAL);
            tl.leftMargin = tl.rightMargin = Ui.dp(18);
            addView(text, tl);
            Ui.press(this, 0.98f);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, Ui.dp(heightDp));
            lp.setMargins(Ui.dp(16), Ui.dp(14), Ui.dp(16), 0);
            setLayoutParams(lp);
        }

        void show(List<String> urls) {
            if (urls.isEmpty()) return;
            for (int i = 0; i < art.size(); i++) art.get(i).setUrl(urls.get(i % urls.size()));
            covers.setVisibility(View.VISIBLE);
            shade.setVisibility(View.VISIBLE);
        }
    }

    /** A card whose content is cut to its round corners. */
    static class Rounded extends FrameLayout {
        private final Path path = new Path();
        private final float radius;

        Rounded(Context c, float radiusDp) {
            super(c);
            radius = Ui.dpf(Ui.gStyle ? Math.max(radiusDp, 24) : radiusDp);
            GradientDrawable g = Ui.round(Ui.card(), 0);
            g.setCornerRadius(radius);
            g.setStroke(Math.max(1, Ui.dp(0.6f)), Ui.dark ? 0x18FFFFFF : 0x10000000);
            setBackground(g);
        }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            path.reset();
            path.addRoundRect(0, 0, w, h, radius, radius, Path.Direction.CW);
        }

        @Override protected void dispatchDraw(Canvas c) {
            int s = c.save();
            c.clipPath(path);
            super.dispatchDraw(c);
            c.restoreToCount(s);
        }
    }
}

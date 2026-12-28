package com.oneuibook.prism;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** Settings screens (grouped inset lists). */
final class Settings {
    private Settings() {}

    static boolean pref(Context c, String k, boolean def) { return MainActivity.prefs(c).getBoolean(k, def); }

    /** Has a hinge (Galaxy Z Fold…), or is showing a near-square unfolded screen right now. */
    static boolean isFoldable(Context c) {
        if (c.getPackageManager().hasSystemFeature("android.hardware.sensor.hinge_angle")) return true;
        float wd = Ui.screenW / Ui.density, hd = Ui.screenH / Ui.density;
        return Math.min(wd, hd) >= 600 && Math.max(wd, hd) / Math.max(1f, Math.min(wd, hd)) < 1.35f;
    }

    static String glassLabel(Context c, float t) {
        if (t <= 0.005f) return c.getString(R.string.glass_opaque);
        if (Math.abs(t - 0.5f) < 0.005f) return c.getString(R.string.glass_default);
        return Math.round(t * 100) + "%";
    }

    static View toggleRow(Widgets.Group g, int icon, String title, String key, boolean def, Runnable after) {
        View r = g.row(icon, Ui.ACCENT, title, null, false, null);
        Widgets.Toggle t = new Widgets.Toggle(g.getContext(), pref(g.getContext(), key, def));
        t.change = on -> {
            MainActivity.prefs(g.getContext()).edit().putBoolean(key, on).apply();
            if (after != null) after.run();
        };
        ((LinearLayout) r).addView(t);
        return r;
    }

    // ------------------------------------------------------------------ root
    static final class SettingsPage extends Page {
        SettingsPage(MainActivity m) {
            super(m, m.getString(R.string.tab_settings), true);
            headerIcons = new int[]{Icons.PROFILE};
            setGrouped(true);
        }

        /** What the page says right now; when it no longer holds, the page is built again. */
        private String shown;
        private static String cacheSize;

        @Override void show() {
            boolean back = started;
            super.show();
            if (back) refresh();
        }

        void refresh() {
            if (!started || state().equals(shown)) return;
            int y = scroll.getScrollY();
            rebuild();
            scroll.post(() -> scroll.scrollTo(0, y));
        }

        private String who() {
            return YouTubeMusic.signedIn(main) ? main.getString(R.string.set_account_on) : main.getString(R.string.not_connected);
        }

        private String onOff(int name, boolean on) { return main.getString(name) + " " + main.getString(on ? R.string.state_on : R.string.state_off); }

        private String look() {
            String k = Theme.chosen(main);
            String now = main.getString(Theme.label(Ui.themeKey));
            return Theme.AUTO.equals(k) ? main.getString(Theme.label(k)) + " · " + now : now;
        }

        private String[] values() {
            return new String[]{
                    onOff(R.string.set_ads_short, pref(main, YouTubeMusic.PREF_ADBLOCK, true)),
                    Tone.summary(main),
                    onOff(R.string.set_trans_short, pref(main, Lyrics.PREF_KO_TRANS, true)),
                    look(),
                    main.getString(MainActivity.ytmOnly(main) ? R.string.set_recap_log_note : R.string.set_content_note),
                    cacheSize == null ? " " : cacheSize,
                    GeneralPage.current(main),
                    MainActivity.VERSION};
        }

        private String state() {
            return String.join("|", values()) + who() + MainActivity.ytmOnly(main) + Spotify.loggedIn() + YtmLibrary.savedCovers(main);
        }

        @Override void build() {
            MainActivity m = main;
            shown = state();
            content.addView(accountCard());
            if (!MainActivity.ytmOnly(m)) {
                Widgets.Group acc = new Widgets.Group(m, null);
                String who = Spotify.loggedIn() ? Widgets.nonEmpty(Spotify.userName, m.getString(R.string.connected)) : m.getString(R.string.not_connected);
                acc.row(Icons.SPOTIFY, Ui.ACCENT, "Spotify", who, true, v -> m.push(new AccountPage(m)));
                content.addView(acc, Widgets.MW);
            }
            int[] icons = {Icons.PLAY, Icons.HEADPHONES, Icons.LYRICS, Icons.APPEARANCE, Icons.RECAP, Icons.STORAGE, Icons.GLOBE, Icons.INFO};
            int[] names = {R.string.set_playback, R.string.bpa_title, R.string.set_lyrics, R.string.set_appearance,
                    MainActivity.ytmOnly(m) ? R.string.set_recap_log : R.string.set_content, R.string.set_storage, R.string.set_language, R.string.set_about};
            List<java.util.function.Supplier<Page>> pages = java.util.Arrays.asList(() -> new PlaybackPage(m), () -> new EqualizerPage(m), () -> new LyricsPage(m),
                    () -> new AppearancePage(m), () -> new ContentPage(m), () -> new StoragePage(m), () -> new GeneralPage(m), () -> new AboutPage(m));
            String[] values = values();
            int cols = Widgets.contentW(m) >= Ui.dp(560) ? 4 : 2;
            LinearLayout row = null;
            for (int i = 0; i < icons.length; i++) {
                if (i % cols == 0) {
                    row = new LinearLayout(m);
                    row.setBaselineAligned(false);
                    LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    rl.setMargins(Ui.dp(16), Ui.dp(i == 0 && !MainActivity.ytmOnly(m) ? 14 : 10), Ui.dp(16), 0);
                    content.addView(row, rl);
                }
                final int at = i;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                if (i % cols > 0) lp.leftMargin = Ui.dp(10);
                TextView value = Ui.text(m, values[i], 12.5f, Ui.regular, Ui.text2());
                row.addView(tile(icons[i], m.getString(names[i]), value, v -> m.push(pages.get(at).get())), lp);
                if (names[i] == R.string.set_storage) measure(value);
            }
        }

        /** Counting the saved covers can take a moment, so it is done beside the screen. */
        private void measure(TextView value) {
            new Thread(() -> {
                String s = StoragePage.size(Img.dir);
                Spotify.MAIN.post(() -> {
                    cacheSize = s;
                    value.setText(s);
                    shown = state();
                });
            }, "cache-size").start();
        }

        private View tile(int icon, String name, TextView value, View.OnClickListener click) {
            LinearLayout t = new LinearLayout(main);
            t.setOrientation(LinearLayout.VERTICAL);
            android.graphics.drawable.GradientDrawable bg = Ui.round(Ui.card(), Ui.gStyle ? 24 : 18);
            bg.setStroke(Math.max(1, Ui.dp(0.6f)), Ui.dark ? 0x18FFFFFF : 0x10000000);
            t.setBackground(bg);
            t.setPadding(Ui.dp(16), Ui.dp(15), Ui.dp(12), Ui.dp(14));
            t.addView(new Icons.IconView(main, icon, 24, Ui.ACCENT), new LinearLayout.LayoutParams(Ui.dp(26), Ui.dp(26)));
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nl.topMargin = Ui.dp(13);
            t.addView(Ui.text(main, name, 16, Ui.semibold, Ui.text()), nl);
            LinearLayout.LayoutParams vl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            vl.topMargin = Ui.dp(3);
            t.addView(value, vl);
            t.setOnClickListener(click);
            Ui.press(t, 0.97f);
            return t;
        }

        private View accountCard() {
            MainActivity m = main;
            LinearLayout r = new LinearLayout(m);
            r.setGravity(android.view.Gravity.CENTER_VERTICAL);
            FrameLayout badge = new FrameLayout(m);
            badge.setBackground(Ui.round(Ui.alpha(Ui.ACCENT, 0.2f), 100));
            badge.addView(new Icons.IconView(m, Icons.PROFILE, 28, Ui.ACCENT), new FrameLayout.LayoutParams(Ui.dp(30), Ui.dp(30), android.view.Gravity.CENTER));
            r.addView(badge, new LinearLayout.LayoutParams(Ui.dp(50), Ui.dp(50)));
            LinearLayout x = new LinearLayout(m);
            x.setOrientation(LinearLayout.VERTICAL);
            x.addView(Ui.text(m, m.getString(R.string.set_account), 18, Ui.bold, Ui.text()));
            LinearLayout.LayoutParams wl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wl.topMargin = Ui.dp(3);
            x.addView(Ui.text(m, who(), 13, Ui.regular, Ui.text2()), wl);
            LinearLayout.LayoutParams xl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            xl.leftMargin = Ui.dp(14);
            r.addView(x, xl);
            YtmLibrary.CoverCard card = new YtmLibrary.CoverCard(m, r, 104);
            if (YouTubeMusic.signedIn(m)) card.show(YtmLibrary.savedCovers(m));
            card.setOnClickListener(v -> m.push(new YouTubeMusicAccountPage(m)));
            return card;
        }
    }

    abstract static class Sub extends Page {
        Sub(MainActivity m, int title) {
            super(m, m.getString(title), true);
            back = true;
            headerIcons = new int[0];
            setGrouped(true);
        }
    }

    // ------------------------------------------------------------------ account
    static final class AccountPage extends Sub {
        AccountPage(MainActivity m) { super(m, R.string.set_spotify_account); }

        @Override void build() {
            MainActivity m = main;
            Widgets.Group st = new Widgets.Group(m, m.getString(R.string.set_status));
            if (Spotify.loggedIn()) {
                String plan = Spotify.product == null ? "" : ("premium".equals(Spotify.product) ? "Premium" : "Free");
                st.row(Icons.PROFILE, Ui.ACCENT, Widgets.nonEmpty(Spotify.userName, m.getString(R.string.connected)), plan, false, null);
                st.row(Icons.LINK, Ui.ACCENT, m.getString(R.string.reconnect), Spotify.hasScope("streaming") ? null : m.getString(R.string.needed_for_inapp), true, v -> Spotify.login(m));
                st.row(Icons.LOGOUT, Ui.ACCENT, m.getString(R.string.logout), null, false, v -> {
                    Spotify.logout();
                    Player.track = null;
                    Player.notifyAll0();
                    m.reloadAll();
                    rebuild();
                });
            } else {
                st.row(Icons.PROFILE, Ui.ACCENT, m.getString(R.string.not_connected), null, false, null);
                st.row(Icons.LINK, Ui.ACCENT, m.getString(R.string.connect_spotify), null, true, v -> {
                    if (!Spotify.configured()) { editClientId(); return; }
                    Spotify.login(m);
                });
            }
            content.addView(st, Widgets.MW);
            if (Spotify.loggedIn() && !Spotify.isPremium())
                content.addView(Widgets.caption(m, m.getString(R.string.free_note)));

            Widgets.Group dev = new Widgets.Group(m, m.getString(R.string.set_developer));
            String id = Spotify.clientId();
            dev.row(Icons.KEY, Ui.ACCENT, "Client ID", id.isEmpty() ? m.getString(R.string.not_set) : mask(id), true, v -> editClientId());
            dev.row(Icons.LINK, Ui.ACCENT, "Redirect URI", Spotify.REDIRECT, false, v -> {
                ClipboardManager cm = (ClipboardManager) m.getSystemService(Context.CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("Redirect URI", Spotify.REDIRECT));
                Toast.makeText(m, R.string.copied, Toast.LENGTH_SHORT).show();
            });
            dev.row(Icons.GLOBE, Ui.ACCENT, m.getString(R.string.open_dashboard), null, true, v -> {
                try { m.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://developer.spotify.com/dashboard"))); } catch (Exception ignored) {}
            });
            content.addView(dev, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.setup_steps, Spotify.REDIRECT, m.getPackageName())));
        }

        private static String mask(String s) { return s.length() <= 8 ? s : s.substring(0, 4) + "…" + s.substring(s.length() - 4); }

        private void editClientId() {
            MainActivity m = main;
            EditText e = new EditText(m);
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setText(Spotify.clientId());
            e.setHint("0123456789abcdef…");
            FrameLayout f = new FrameLayout(m);
            f.setPadding(Ui.dp(22), Ui.dp(8), Ui.dp(22), 0);
            f.addView(e);
            new AlertDialog.Builder(m)
                    .setTitle("Spotify Client ID")
                    .setMessage(R.string.client_id_help)
                    .setView(f)
                    .setPositiveButton(R.string.save, (d, w) -> {
                        String v = e.getText().toString().trim().replaceAll("[^A-Za-z0-9]", "");
                        MainActivity.prefs(m).edit().putString("client_id", v).apply();
                        rebuild();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        }
    }

    // ------------------------------------------------------------------ YouTube Music Account & Built-in VPN
    static final class YouTubeMusicAccountPage extends Sub {
        private final Runnable vpnListener = () -> { if (isAttachedToWindow()) rebuild(); };

        YouTubeMusicAccountPage(MainActivity m) { super(m, R.string.ytm_account); }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            YtmVpn.listeners.add(vpnListener);
            YtmVpn.checkEgressRegion(main, false, null);
        }

        @Override protected void onDetachedFromWindow() {
            YtmVpn.listeners.remove(vpnListener);
            super.onDetachedFromWindow();
        }

        @Override void build() {
            MainActivity m = main;
            Widgets.Group st = new Widgets.Group(m, m.getString(R.string.set_status));
            if (YouTubeMusic.signedIn(m)) {
                st.row(Icons.YTM, 0xFFFF2D55, YouTubeMusic.accountLabel(m), m.getString(R.string.connected), false, null);
                st.row(Icons.LOGOUT, Ui.ACCENT, m.getString(R.string.logout), null, false, v -> {
                    YouTubeMusic.signOut(m);
                    rebuild();
                });
            } else {
                st.row(Icons.YTM, 0xFFFF2D55, m.getString(R.string.not_connected), null, false, null);
                st.row(Icons.LINK, Ui.ACCENT, m.getString(R.string.ytm_sign_in), null, true, v ->
                        YouTubeMusic.showSignInDialog(m, () -> { m.reloadAll(); rebuild(); }));
            }
            content.addView(st, Widgets.MW);

            // Built-in YouTube Music Regional VPN (US / Japan) + Accurate IP Check
            Widgets.Group vpn = new Widgets.Group(m, m.getString(R.string.ytm_vpn_group));
            String curReg = YtmVpn.region(m);
            vpn.row(Icons.GLOBE, Ui.ACCENT, m.getString(R.string.ytm_vpn_status), YtmVpn.summaryText(m), false, null);
            String[][] regOpts = {
                    {YtmVpn.REGION_OFF, m.getString(R.string.ytm_vpn_off)},
                    {YtmVpn.REGION_US, m.getString(R.string.ytm_vpn_us)},
                    {YtmVpn.REGION_JP, m.getString(R.string.ytm_vpn_jp)}
            };
            for (String[] o : regOpts) {
                final String target = o[0];
                vpn.option(o[1], target.equals(curReg), v -> {
                    if (target.equals(YtmVpn.region(m)) && (YtmVpn.REGION_OFF.equals(target) || YtmVpn.isBuiltInConnected())) return;
                    YtmVpn.setRegion(m, target, ok -> {
                        if (isAttachedToWindow()) rebuild();
                        if (!YtmVpn.REGION_OFF.equals(target)) {
                            Toast.makeText(m, ok
                                    ? m.getString(R.string.ytm_vpn_connected, YtmVpn.regionLabel(m, target))
                                    : m.getString(R.string.ytm_vpn_connect_failed, YtmVpn.regionLabel(m, target)), Toast.LENGTH_LONG).show();
                            if (ok) m.reloadContent();
                        } else {
                            m.reloadContent();
                        }
                    });
                    rebuild();
                });
            }
            vpn.row(Icons.REPEAT, Ui.ACCENT, m.getString(R.string.ytm_vpn_check_ip), null, false, v -> {
                Toast.makeText(m, R.string.loading, Toast.LENGTH_SHORT).show();
                YtmVpn.checkEgressRegion(m, true, ri -> {
                    if (isAttachedToWindow()) rebuild();
                    if (ri != null && !ri.country.isEmpty()) {
                        Toast.makeText(m, m.getString(R.string.ytm_kr_block_loc, ri.country, ri.ip.isEmpty() ? "-" : ri.ip), Toast.LENGTH_SHORT).show();
                    }
                });
            });
            String customReg = YtmVpn.REGION_JP.equals(curReg) ? YtmVpn.REGION_JP : YtmVpn.REGION_US;
            String curCustom = YtmVpn.customProxy(m, customReg);
            vpn.row(Icons.KEY, Ui.ACCENT, m.getString(R.string.ytm_vpn_custom_proxy) + " (" + customReg.toUpperCase(java.util.Locale.US) + ")",
                    curCustom.isEmpty() ? m.getString(R.string.not_set) : curCustom, true, v -> editCustomProxy(customReg));
            vpn.row(Icons.LINK, Ui.ACCENT, m.getString(R.string.ytm_vpn_open_external), null, true, v ->
                    YtmVpn.openExternalVpn(m, () -> { if (isAttachedToWindow()) rebuild(); m.reloadContent(); }));
            content.addView(vpn, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.ytm_vpn_note)));

            Widgets.Group pb = new Widgets.Group(m, m.getString(R.string.set_playback));
            toggleRow(pb, Icons.YTM, m.getString(R.string.ytm_adblock), YouTubeMusic.PREF_ADBLOCK, true, YouTubeMusic::syncAdBlock);
            content.addView(pb, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.ytm_adblock_note)));
            content.addView(Widgets.caption(m, m.getString(R.string.ytm_guest_note)));
        }

        private void editCustomProxy(String reg) {
            MainActivity m = main;
            EditText e = new EditText(m);
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setText(YtmVpn.customProxy(m, reg));
            e.setHint(R.string.ytm_vpn_custom_hint);
            FrameLayout f = new FrameLayout(m);
            f.setPadding(Ui.dp(22), Ui.dp(8), Ui.dp(22), 0);
            f.addView(e);
            new AlertDialog.Builder(m)
                    .setTitle(m.getString(R.string.ytm_vpn_custom_proxy) + " (" + reg.toUpperCase(java.util.Locale.US) + ")")
                    .setView(f)
                    .setPositiveButton(R.string.save, (d, w) -> {
                        YtmVpn.setCustomProxy(m, reg, e.getText().toString().trim());
                        if (reg.equals(YtmVpn.region(m))) YtmVpn.setRegion(m, reg, ok -> { if (isAttachedToWindow()) rebuild(); });
                        rebuild();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        }
    }

    // ------------------------------------------------------------------ language
    static final class GeneralPage extends Sub {
        GeneralPage(MainActivity m) { super(m, R.string.set_language); }

        private static String[][] options(Context c) {
            return new String[][]{{"system", c.getString(R.string.lang_system)}, {"ko", "한국어"}, {"en", "English"}, {"ja", "日本語"}};
        }

        static String current(Context c) {
            String cur = MainActivity.prefs(c).getString("lang", "system");
            for (String[] o : options(c)) if (o[0].equals(cur)) return o[1];
            return options(c)[0][1];
        }

        @Override void build() {
            MainActivity m = main;
            String cur = MainActivity.prefs(m).getString("lang", "system");
            Widgets.Group g = new Widgets.Group(m, null);
            for (String[] o : options(m)) g.option(o[1], o[0].equals(cur), v -> {
                MainActivity.prefs(m).edit().putString("lang", o[0]).apply();
                m.recreate();
            });
            content.addView(g, Widgets.MW);
        }
    }

    // ------------------------------------------------------------------ appearance
    static final class AppearancePage extends Sub {
        AppearancePage(MainActivity m) { super(m, R.string.set_appearance); }

        @Override void build() {
            MainActivity m = main;
            Widgets.Group g = new Widgets.Group(m, m.getString(R.string.set_theme));
            LinearLayout pick = new LinearLayout(m);
            pick.setOrientation(LinearLayout.VERTICAL);
            pick.setPadding(Ui.dp(10), Ui.dp(12), Ui.dp(10), Ui.dp(10));
            themes(pick, null, new String[]{Theme.AUTO, Theme.SYSTEM});
            themes(pick, m.getString(R.string.theme_dark_group), Theme.DARK);
            themes(pick, m.getString(R.string.theme_light_group), Theme.LIGHT);
            g.card.addView(pick, Widgets.MW);
            content.addView(g, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.theme_auto_note)));
            // a picture effect, not sound: a glow around the cover while playing
            Widgets.Group glow = new Widgets.Group(m, m.getString(R.string.set_player_screen));
            toggleRow(glow, Icons.APPEARANCE, m.getString(R.string.bpa_hires_glow), Tone.PREF_HIRES_GLOW, true, Player::notifyAll0);
            content.addView(glow, Widgets.MW);
            // app style: A (glass) or G (One UI 9.5 frosted translucent pills); motion is the same in both
            Widgets.Group sg = new Widgets.Group(m, m.getString(R.string.player_style));
            String curSt = MainActivity.prefs(m).getString("player_style", "prism");
            String[][] sts = {{"prism", m.getString(R.string.player_style_prism)}, {"oneui", m.getString(R.string.player_style_oneui)}};
            for (String[] o : sts) sg.option(o[1], o[0].equals(curSt), v -> {
                if (o[0].equals(MainActivity.prefs(m).getString("player_style", "prism"))) return;
                MainActivity.prefs(m).edit().putString("player_style", o[0]).apply();
                Ui.gStyle = "oneui".equals(o[0]);
                m.refreshAppearance();
            });
            content.addView(sg, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.style_note)));
            // accent color palette (the theme's own, 7 presets and the system dynamic color)
            Widgets.Group cg = new Widgets.Group(m, m.getString(R.string.set_accent));
            cg.card.addView(buildAccentPicker(m), Widgets.MW);
            content.addView(cg, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.accent_note)));
            // app launcher icon switcher (new Rainbow Prism default vs Classic Prism)
            Widgets.Group ig = new Widgets.Group(m, m.getString(R.string.set_app_icon));
            ig.card.addView(buildIconPicker(m), Widgets.MW);
            content.addView(ig, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.app_icon_note)));
            if (isFoldable(m)) {
                // unfolded inner screen: the foldable layout (right-hand tab rail) or the tablet one (top tabs + sidebar)
                Widgets.Group uf = new Widgets.Group(m, m.getString(R.string.unfold_ui));
                String curUf = MainActivity.prefs(m).getString("unfold_ui", "fold");
                String[][] ufs = {{"fold", m.getString(R.string.unfold_fold)}, {"tablet", m.getString(R.string.unfold_tablet)}};
                for (String[] o : ufs) uf.option(o[1], o[0].equals(curUf), v -> {
                    if (o[0].equals(MainActivity.prefs(m).getString("unfold_ui", "fold"))) return;
                    MainActivity.prefs(m).edit().putString("unfold_ui", o[0]).apply();
                    m.recreate();
                });
                content.addView(uf, Widgets.MW);
                content.addView(Widgets.caption(m, m.getString(R.string.unfold_note)));
            }
            Widgets.Group ui = new Widgets.Group(m, m.getString(R.string.set_interface));
            toggleRow(ui, Icons.CONTENT, m.getString(R.string.keep_expanded), "keep_expanded", false, () -> m.dock.setCollapsed(false));
            int raise = MainActivity.prefs(m).getInt("raise_dp", Dock.RAISE_DEFAULT);
            View rr = ui.row(Icons.CHEVRON_UP, Ui.ACCENT, m.getString(R.string.raise_controls), raise + " dp", false, null);
            Widgets.GlassSlider sl = new Widgets.GlassSlider(m, raise / 24f, 12);
            sl.change = v -> {
                int dp = Math.round(v * 24);
                MainActivity.prefs(m).edit().putInt("raise_dp", dp).apply();
                Object tv = rr.getTag();
                if (tv instanceof TextView) ((TextView) tv).setText(dp + " dp");
                m.dock.requestLayout();
                m.dock.invalidate();
            };
            ui.card.addView(sl, Widgets.MW);
            content.addView(ui, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.raise_note)));
            Widgets.Group lv = new Widgets.Group(m, null);
            View lr = lv.row(Icons.APPEARANCE, Ui.ACCENT, m.getString(R.string.glass_level), glassLabel(m, Ui.glassT), false, null);
            // 0 = opaque, middle = default, 1 = the old "high" transparency; snaps to the middle near it
            Widgets.GlassSlider gs = new Widgets.GlassSlider(m, Ui.glassT, 10);
            gs.change = v -> {
                float t = Math.abs(v - 0.5f) < 0.03f ? 0.5f : v;
                Ui.glassT = t;
                MainActivity.prefs(m).edit().putFloat("glass_t", t).apply();
                Object tv = lr.getTag();
                if (tv instanceof TextView) ((TextView) tv).setText(glassLabel(m, t));
                m.invalidateChrome();
            };
            lv.card.addView(gs, Widgets.MW);
            content.addView(lv, Widgets.MW);
            Widgets.Group fx = new Widgets.Group(m, m.getString(R.string.set_effects));
            toggleRow(fx, Icons.APPEARANCE, m.getString(R.string.glass_effect), "glass", true, () -> { Ui.glass = pref(m, "glass", true); m.invalidateChrome(); });
            content.addView(fx, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.glass_note)));
        }

        /** Small pictures of the themes, five to a row on a phone. */
        private void themes(LinearLayout to, String head, String[] keys) {
            MainActivity m = main;
            if (head != null) {
                TextView h = Ui.text(m, head, 13, Ui.regular, Ui.text2());
                h.setPadding(Ui.dp(6), Ui.dp(14), 0, Ui.dp(8));
                to.addView(h);
            }
            String cur = Theme.chosen(m);
            int cols = Math.max(5, Widgets.contentW(m) / Ui.dp(100));
            LinearLayout row = null;
            for (int i = 0; i < (keys.length + cols - 1) / cols * cols; i++) {
                if (i % cols == 0) {
                    row = new LinearLayout(m);
                    LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0) rl.topMargin = Ui.dp(10);
                    to.addView(row, rl);
                }
                LinearLayout cell = new LinearLayout(m);
                cell.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                cl.leftMargin = cl.rightMargin = Ui.dp(3);
                row.addView(cell, cl);
                if (i >= keys.length) continue;
                final String key = keys[i];
                boolean sel = key.equals(cur);
                cell.setTag("theme:" + key);
                cell.addView(new Theme.Swatch(m, key, sel), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(56)));
                TextView t = Ui.text(m, m.getString(Theme.label(key)), 12, sel ? Ui.semibold : Ui.regular, sel ? Ui.text() : Ui.text2());
                t.setGravity(android.view.Gravity.CENTER);
                LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                tl.topMargin = Ui.dp(4);
                cell.addView(t, tl);
                cell.setOnClickListener(v -> { if (!key.equals(Theme.chosen(m))) m.setTheme(key); });
                Ui.press(cell, 0.95f);
            }
        }

        private View buildIconPicker(MainActivity m) {
            String cur = MainActivity.prefs(m).getString("app_icon", "classic");
            if (!"classic".equals(cur) && !"neon".equals(cur) && !"bloom".equals(cur)) cur = "classic";
            LinearLayout row = new LinearLayout(m);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(Ui.dp(12), Ui.dp(14), Ui.dp(12), Ui.dp(14));
            String[][] icons = {
                    {"classic", m.getString(R.string.app_icon_classic)},
                    {"neon", m.getString(R.string.app_icon_neon)},
                    {"bloom", m.getString(R.string.app_icon_bloom)}
            };
            int[] resIds = {R.mipmap.ic_launcher_classic, R.mipmap.ic_launcher_neon, R.mipmap.ic_launcher_bloom};
            for (int i = 0; i < icons.length; i++) {
                final String key = icons[i][0];
                final boolean sel = key.equals(cur);
                LinearLayout card = new LinearLayout(m);
                card.setOrientation(LinearLayout.VERTICAL);
                card.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
                card.setPadding(Ui.dp(8), Ui.dp(13), Ui.dp(8), Ui.dp(11));
                android.graphics.drawable.GradientDrawable bg = Ui.round(sel ? Ui.alpha(Ui.ACCENT, 0.11f) : Ui.chip(), 18);
                bg.setStroke(Ui.dp(sel ? 2f : 0.8f), sel ? Ui.ACCENT : Ui.separator());
                card.setBackground(bg);

                android.widget.ImageView iv = new android.widget.ImageView(m);
                iv.setImageResource(resIds[i]);
                iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
                iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
                    @Override public void getOutline(View v, android.graphics.Outline o) {
                        o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dpf(16));
                    }
                });
                iv.setClipToOutline(true);
                iv.setElevation(Ui.dpf(4));
                card.addView(iv, new LinearLayout.LayoutParams(Ui.dp(56), Ui.dp(56)));

                TextView lbl = Ui.text(m, icons[i][1], 12.5f, sel ? Ui.semibold : Ui.medium, sel ? Ui.ACCENT : Ui.text());
                lbl.setGravity(android.view.Gravity.CENTER);
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                llp.topMargin = Ui.dp(8);
                card.addView(lbl, llp);

                card.setOnClickListener(v -> {
                    String saved = MainActivity.prefs(m).getString("app_icon", "classic");
                    if (key.equals(saved)) return;
                    applyAppIcon(m, key);
                    rebuild();
                });
                Ui.press(card, 0.96f);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (i < icons.length - 1) clp.rightMargin = Ui.dp(8);
                row.addView(card, clp);
            }
            return row;
        }

        static void applyAppIcon(Context c, String key) {
            if (!"neon".equals(key) && !"bloom".equals(key)) key = "classic";
            MainActivity.prefs(c).edit().putString("app_icon", key).apply();
            try {
                android.content.pm.PackageManager pm = c.getPackageManager();
                // class package, not the application id: aliases keep their class names when the app id is renamed
                String pkg = MainActivity.class.getPackage().getName();
                String appId = c.getPackageName();
                String[][] map = {
                        {"classic", pkg + ".LauncherClassic"},
                        {"neon", pkg + ".LauncherNeon"},
                        {"bloom", pkg + ".LauncherBloom"}
                };
                // Enable target alias FIRST before disabling the others so Android never sees 0 launcher activities
                for (String[] m : map) {
                    if (m[0].equals(key)) {
                        pm.setComponentEnabledSetting(new android.content.ComponentName(appId, m[1]),
                                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                                android.content.pm.PackageManager.DONT_KILL_APP);
                    }
                }
                for (String[] m : map) {
                    if (!m[0].equals(key)) {
                        pm.setComponentEnabledSetting(new android.content.ComponentName(appId, m[1]),
                                android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                                android.content.pm.PackageManager.DONT_KILL_APP);
                    }
                }
                Toast.makeText(c, R.string.app_icon_changed, Toast.LENGTH_SHORT).show();
            } catch (Throwable ignored) {}
        }

        private View buildAccentPicker(MainActivity m) {
            String curKey = Ui.accentKey(MainActivity.prefs(m));
            LinearLayout grid = new LinearLayout(m);
            grid.setOrientation(LinearLayout.VERTICAL);
            grid.setPadding(Ui.dp(10), Ui.dp(14), Ui.dp(10), Ui.dp(10));
            int cols = 5, n = Ui.ACCENT_KEYS.length;
            LinearLayout row = null;
            for (int i = 0; i < (n + cols - 1) / cols * cols; i++) {
                if (i % cols == 0) {
                    row = new LinearLayout(m);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    if (i > 0) rlp.topMargin = Ui.dp(10);
                    grid.addView(row, rlp);
                }
                if (i >= n) {
                    row.addView(new View(m), new LinearLayout.LayoutParams(0, 1, 1f));
                    continue;
                }
                final String key = Ui.ACCENT_KEYS[i];
                final int color = Ui.resolveAccent(m, key);
                final boolean sel = key.equals(curKey);
                LinearLayout cell = new LinearLayout(m);
                cell.setOrientation(LinearLayout.VERTICAL);
                cell.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
                cell.setPadding(Ui.dp(2), Ui.dp(4), Ui.dp(2), Ui.dp(4));
                cell.setTag("accent:" + key);

                FrameLayout ring = new FrameLayout(m);
                if (sel) {
                    android.graphics.drawable.GradientDrawable rg = Ui.round(0x00000000, 100);
                    rg.setStroke(Ui.dp(2.2f), color);
                    ring.setBackground(rg);
                }
                FrameLayout dot = new FrameLayout(m);
                dot.setBackground(Ui.round(color, 100));
                if (sel) {
                    Icons.IconView ck = new Icons.IconView(m, Icons.CHECK, 18, 0xFFFFFFFF);
                    dot.addView(ck, new FrameLayout.LayoutParams(Ui.dp(20), Ui.dp(20), android.view.Gravity.CENTER));
                }
                ring.addView(dot, new FrameLayout.LayoutParams(Ui.dp(36), Ui.dp(36), android.view.Gravity.CENTER));
                cell.addView(ring, new LinearLayout.LayoutParams(Ui.dp(44), Ui.dp(44)));

                TextView lbl = Ui.text(m, m.getString(Ui.ACCENT_LABELS[i]), 11.5f, sel ? Ui.semibold : Ui.regular, sel ? Ui.text() : Ui.text2());
                lbl.setGravity(android.view.Gravity.CENTER);
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                llp.topMargin = Ui.dp(4);
                cell.addView(lbl, llp);

                cell.setOnClickListener(v -> {
                    if (key.equals(Ui.accentKey(MainActivity.prefs(m)))) return;
                    MainActivity.prefs(m).edit().putString("accent_color", key).apply();
                    Ui.ACCENT = Ui.resolveAccent(m, key);
                    m.refreshAppearance();
                });
                Ui.press(cell, 0.92f);
                row.addView(cell, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            return grid;
        }
    }

    // ------------------------------------------------------------------ content
    static final class ContentPage extends Sub {
        ContentPage(MainActivity m) { super(m, MainActivity.ytmOnly(m) ? R.string.set_recap_log : R.string.set_content); }

        @Override void build() {
            MainActivity m = main;
            boolean ytmOnly = MainActivity.ytmOnly(m);   // the YouTube Music Home has one fixed layout
            if (!ytmOnly) {
                Widgets.Group g = new Widgets.Group(m, m.getString(R.string.set_home_sections));
                toggleRow(g, Icons.RECAP, m.getString(R.string.home_recap), "home_recap", true, m::reloadContent);
                toggleRow(g, Icons.ARTIST, m.getString(R.string.home_artists), "home_artists", true, m::reloadContent);
                content.addView(g, Widgets.MW);
            }

            // the listening log behind the Recap lives only on this phone: back it up / bring it back
            Widgets.Group bk = new Widgets.Group(m, ytmOnly ? null : m.getString(R.string.recap_title));
            bk.row(Icons.DOWNLOAD, Ui.ACCENT, m.getString(R.string.backup_export), null, true, v -> RecapBackup.export(m));
            bk.row(Icons.DOWNLOAD, Ui.ACCENT, m.getString(R.string.backup_import), null, true, v -> RecapBackup.pickImport(m));
            toggleRow(bk, Icons.INFO, m.getString(R.string.rc_genres_turn_on), RecapMeta.PREF_GENRES, true, () -> RecapMeta.fill(m, null));
            content.addView(bk, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.backup_note)));
            content.addView(Widgets.caption(m, m.getString(R.string.rc_genres_consent_short)));

            if (ytmOnly) return;
            // device music: albums tagged "Name Disc 1", "Name Disc 2"… shown as one album
            Widgets.Group dg = new Widgets.Group(m, m.getString(R.string.source_local));
            toggleRow(dg, Icons.ALBUM, m.getString(R.string.merge_discs), "merge_discs", true, () -> LocalMusic.reload(m, m::reloadContent));
            content.addView(dg, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.merge_discs_note)));

            // home order: each section with up / down buttons
            Widgets.Group og = new Widgets.Group(m, m.getString(R.string.home_order));
            String[] order = Pages.homeOrder(m);
            for (int i = 0; i < order.length; i++) {
                final int idx = i;
                View r = og.row(0, 0, m.getString(Pages.homeTitle(order[i])), null, false, null);
                LinearLayout row = (LinearLayout) r;
                row.addView(moveButton(m, true, idx > 0, () -> moveHome(order, idx, -1)));
                row.addView(moveButton(m, false, idx < order.length - 1, () -> moveHome(order, idx, 1)));
            }
            content.addView(og, Widgets.MW);
            Widgets.Group rg = new Widgets.Group(m, null);
            rg.row(Icons.REPEAT, Ui.ACCENT, m.getString(R.string.home_order_reset), null, false, v -> {
                MainActivity.prefs(m).edit().remove("home_order").apply();
                m.reloadContent();
                rebuild();
            });
            content.addView(rg, Widgets.MW);
        }

        private void moveHome(String[] order, int i, int d) {
            int j = i + d;
            if (j < 0 || j >= order.length) return;
            String t = order[i]; order[i] = order[j]; order[j] = t;
            MainActivity.prefs(main).edit().putString("home_order", String.join(",", order)).apply();
            main.reloadContent();
            rebuild();
        }

        private static View moveButton(MainActivity m, boolean up, boolean enabled, Runnable r) {
            Icons.IconView b = new Icons.IconView(m, Icons.CHEVRON_UP, 18, enabled ? Ui.ACCENT : Ui.text3());
            if (!up) b.setRotation(180);
            b.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(40), Ui.dp(40)));
            if (enabled) {
                b.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Ui.pressed()), null, Ui.round(0xFFFFFFFF, 100)));
                b.setOnClickListener(v -> r.run());
            }
            return b;
        }
    }

    // ------------------------------------------------------------------ playback (devices)
    static final class PlaybackPage extends Sub {
        PlaybackPage(MainActivity m) { super(m, R.string.set_playback); }

        @Override void build() {
            MainActivity m = main;
            if (!MainActivity.ytmOnly(m)) spotifyDevices(m);
            Widgets.Group fx = new Widgets.Group(m, m.getString(R.string.set_player_screen));
            toggleRow(fx, Icons.YTM, m.getString(R.string.ytm_adblock), YouTubeMusic.PREF_ADBLOCK, true, YouTubeMusic::syncAdBlock);
            toggleRow(fx, Icons.ALBUM, m.getString(R.string.shrink_paused), "shrink_paused", true, null);
            toggleRow(fx, Icons.CLOCK, m.getString(R.string.show_total), "show_total", false, Player::notifyAll0);
            content.addView(fx, Widgets.MW);
            Widgets.Group aodG = new Widgets.Group(m, m.getString(R.string.aod_title));
            aodG.row(Icons.AOD, Ui.ACCENT, m.getString(R.string.aod_open), null, true, v -> m.openAod());
            toggleRow(aodG, Icons.AOD, m.getString(R.string.aod_auto_screen_off), AodOverlay.PREF_AUTO_SCREEN_OFF, false, m::syncAutoAodReceiver);
            toggleRow(aodG, Icons.APPEARANCE, m.getString(R.string.aod_auto_bright), "aod_auto_bright", false, null);
            toggleRow(aodG, Icons.APPEARANCE, m.getString(R.string.aod_dim), "aod_dim", true, null);
            content.addView(aodG, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.aod_note)));
        }

        private void spotifyDevices(MainActivity m) {
            Widgets.Group g = new Widgets.Group(m, m.getString(R.string.devices));
            content.addView(g, Widgets.MW);
            View sp = Widgets.spinner(m, 80);
            content.addView(sp);
            if (!Spotify.loggedIn()) { content.removeView(sp); g.row(0, 0, m.getString(R.string.login_needed), null, false, null); }
            else Player.devices(new Spotify.Cb() {
                @Override public void ok(JSONObject o) {
                    content.removeView(sp);
                    JSONArray ds = o.optJSONArray("devices");
                    if (ds == null || ds.length() == 0) g.row(0, 0, m.getString(R.string.no_devices), null, false, null);
                    else for (int i = 0; i < ds.length(); i++) {
                        JSONObject d = ds.optJSONObject(i);
                        g.option(d.optString("name") + "  ·  " + d.optString("type"), d.optBoolean("is_active"), v -> { Player.transfer(d.optString("id")); m.pop(); });
                    }
                }
                @Override public void err(int c, String e) { content.removeView(sp); g.row(0, 0, m.getString(R.string.load_failed), null, false, null); }
            });
            Widgets.Group a = new Widgets.Group(m, null);
            a.row(Icons.LINK, Ui.ACCENT, m.getString(R.string.open_spotify_app), null, true, v -> Player.openInSpotify("spotify:"));
            content.addView(a, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.devices_note)));
        }
    }

    // ------------------------------------------------------------------ Equalizer (was "Bit-Perfect Assist")
    /**
     * One place for everything that changes the sound: the tone preset and its curve, the 10 bands, headphone
     * options, per-song level and balance, and USB DAC output. All of it applies to this app's playback only.
     */
    static final class EqualizerPage extends Sub {
        EqualizerPage(MainActivity m) { super(m, R.string.bpa_title); }

        @Override void build() {
            MainActivity m = main;
            boolean toneOn = Tone.enabled(m);

            // where it is applied right now
            Widgets.Group now = new Widgets.Group(m, null);
            nowRow = now.row(Icons.WAVE, Ui.ACCENT, Tone.status(m), null, false, null);
            View nowTitle = findTitle((ViewGroup) nowRow);
            if (nowTitle instanceof TextView) ((TextView) nowTitle).setSingleLine(false);
            content.addView(now, Widgets.MW);

            // the tone curve and A/B
            Tone.CurveView curveView = new Tone.CurveView(m);
            Widgets.Group cg = new Widgets.Group(m, m.getString(R.string.bpa_curve));
            cg.card.addView(curveView, Widgets.MW);
            if (toneOn) cg.card.addView(abButton(m, curveView), abLp());
            content.addView(cg, Widgets.MW);

            // tone preset, character and sliders
            Widgets.Group tg = new Widgets.Group(m, m.getString(R.string.bpa_profile));
            toggleRow(tg, Icons.HEADPHONES, m.getString(R.string.npu_title), Tone.PREF_ON, false, () -> {
                Tone.apply(m);
                Player.notifyAll0();
                Spotify.MAIN.postDelayed(() -> { if (isAttachedToWindow()) rebuild(); }, 350);
            });
            tg.card.addView(pillSelectorRow(m, Tone.PROFILES, Tone.PROFILE_NAMES, Tone.profile(m), true, val -> {
                for (int i = 0; i < Tone.PROFILES.length; i++) {
                    if (Tone.PROFILES[i].equals(val)) {
                        Tone.setProfile(m, i);
                        if (!Tone.enabled(m)) Tone.setEnabled(m, true);
                        Player.notifyAll0();
                        rebuild();
                        return;
                    }
                }
            }), Widgets.MW);
            tg.card.addView(pillSectionLabel(m, m.getString(R.string.bpa_harmonics)), Widgets.MW);
            tg.card.addView(pillSelectorRow(m, Tone.HARMONICS, Tone.HARMONIC_NAMES, Tone.harmonics(m), toneOn, val -> {
                Tone.setHarmonics(m, val);
                rebuild();
            }), Widgets.MW);
            content.addView(tg, Widgets.MW);

            Widgets.Group sg = new Widgets.Group(m, m.getString(R.string.bpa_tuning));
            addTuningSlider(sg, m, R.string.bpa_strength, Tone.PREF_STRENGTH, Tone.strength(m), toneOn, curveView);
            addTuningSlider(sg, m, R.string.bpa_air, Tone.PREF_AIR, Tone.air(m), toneOn, curveView);
            addTuningSlider(sg, m, R.string.bpa_vocal, Tone.PREF_VOCAL, Tone.vocal(m), toneOn, curveView);
            addTuningSlider(sg, m, R.string.bpa_bass, Tone.PREF_BASS, Tone.bass(m), toneOn, curveView);
            addTuningSlider(sg, m, R.string.bpa_dyn, Tone.PREF_DYN, Tone.dyn(m), toneOn, curveView);
            addTuningSlider(sg, m, R.string.bpa_space, Tone.PREF_SPACE, Tone.space(m), toneOn, curveView);
            toggleRow(sg, Icons.WAVE, m.getString(R.string.bpa_limiter), Tone.PREF_LIMITER, true, () -> Tone.apply(m, true));
            toggleRow(sg, Icons.DEVICE, m.getString(R.string.bpa_per_device), Tone.PREF_PER_DEVICE, true, null);
            content.addView(sg, Widgets.MW);

            // the 10 bands
            Widgets.Group bg = new Widgets.Group(m, m.getString(R.string.eq_bands_title));
            bg.row(Icons.SLIDERS, Ui.ACCENT, m.getString(R.string.eq_title_bands), bandsSummary(m), true, v -> m.push(new EqPage(m)));
            content.addView(bg, Widgets.MW);

            // headphones
            Widgets.Group hg = new Widgets.Group(m, m.getString(R.string.fx_headphones));
            toggleRow(hg, Icons.HEADPHONES, m.getString(R.string.bpa_crossfeed), BitPerfect.PREF_CROSSFEED, false, () -> Tone.apply(m, true));
            toggleRow(hg, Icons.VOLUME, m.getString(R.string.bpa_mono), BitPerfect.PREF_MONO, false, () -> Tone.apply(m, true));
            content.addView(hg, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.fx_headphones_note)));

            // level and balance
            Widgets.Group lg = new Widgets.Group(m, m.getString(R.string.fx_level));
            toggleRow(lg, Icons.WAVE, m.getString(R.string.bpa_replaygain), BitPerfect.PREF_REPLAYGAIN, false, () -> Tone.apply(m, true));
            levelRow = lg.row(0, 0, SoundFx.levelStatus(m), null, false, null);
            levelRow.setVisibility(SoundFx.levelStatus(m).isEmpty() ? View.GONE : View.VISIBLE);
            int curBal = BitPerfect.balance(m);
            View balRow = lg.row(Icons.SLIDERS, Ui.ACCENT, m.getString(R.string.bpa_balance), formatBalance(m, curBal), false, null);
            Widgets.GlassSlider balSl = new Widgets.GlassSlider(m, (curBal + 100) / 200f, 20);
            balSl.change = v -> {
                int b = Math.round(v * 200f) - 100;
                if (Math.abs(b) < 6) b = 0;
                MainActivity.prefs(m).edit().putInt(BitPerfect.PREF_BALANCE, b).apply();
                Object tv = balRow.getTag();
                if (tv instanceof TextView) ((TextView) tv).setText(formatBalance(m, b));
                LocalMusic.applyChannelBalance();
                YouTubeMusic.applyChannelBalance();
            };
            lg.card.addView(balSl, Widgets.MW);
            content.addView(lg, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.fx_level_note)));

            // USB DAC
            Widgets.Group dg = new Widgets.Group(m, m.getString(R.string.bpa_dac_section));
            dg.row(Icons.DAC, Ui.ACCENT, m.getString(R.string.bp_title), BitPerfect.status(m), true, v -> m.push(new BitPerfectDacPage(m)));
            content.addView(dg, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.fx_note)));
        }

        private static String bandsSummary(Context c) {
            if (!Eq.on(c)) return c.getString(R.string.eq_state_off);
            return Eq.presetName(c);
        }

        private View abButton(MainActivity m, Tone.CurveView curveView) {
            TextView abBtn = Ui.text(m, m.getString(R.string.bpa_ab_hold), 13.5f, Ui.semibold, Ui.ACCENT);
            abBtn.setClickable(true);
            abBtn.setGravity(android.view.Gravity.CENTER);
            abBtn.setPadding(Ui.dp(14), Ui.dp(12), Ui.dp(14), Ui.dp(12));
            abBtn.setBackground(Ui.round(Ui.alpha(Ui.ACCENT, 0.14f), 14));
            abBtn.setOnTouchListener((v, ev) -> {
                int act = ev.getActionMasked();
                if (act == android.view.MotionEvent.ACTION_DOWN) {
                    if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(true);
                    Tone.setBypassHold(m, true);
                    abBtn.setText(R.string.bpa_ab_bypassing);
                    abBtn.setBackground(Ui.round(Ui.alpha(0xFFFF9F0A, 0.28f), 14));
                    abBtn.setTextColor(0xFFFF9F0A);
                    curveView.invalidate();
                } else if (act == android.view.MotionEvent.ACTION_UP || act == android.view.MotionEvent.ACTION_CANCEL) {
                    if (v.getParent() != null) v.getParent().requestDisallowInterceptTouchEvent(false);
                    Tone.setBypassHold(m, false);
                    abBtn.setText(R.string.bpa_ab_hold);
                    abBtn.setBackground(Ui.round(Ui.alpha(Ui.ACCENT, 0.14f), 14));
                    abBtn.setTextColor(Ui.ACCENT);
                    curveView.invalidate();
                }
                return true;
            });
            return abBtn;
        }

        private static LinearLayout.LayoutParams abLp() {
            LinearLayout.LayoutParams abLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            abLp.setMargins(Ui.dp(14), Ui.dp(4), Ui.dp(14), Ui.dp(14));
            return abLp;
        }

        private View nowRow, levelRow;

        /** Keeps "지금 적용 상태" and "지금 곡: +x dB" current while the page is open. */
        private final Runnable live = () -> {
            View nt = nowRow instanceof ViewGroup ? findTitle((ViewGroup) nowRow) : null;
            if (nt instanceof TextView) {
                String st = Tone.status(main);
                if (!st.contentEquals(((TextView) nt).getText())) ((TextView) nt).setText(st);
            }
            if (levelRow != null) {
                String lv = SoundFx.levelStatus(main);
                View title = levelRow instanceof ViewGroup ? findTitle((ViewGroup) levelRow) : null;
                if (title instanceof TextView && !lv.contentEquals(((TextView) title).getText())) ((TextView) title).setText(lv);
                levelRow.setVisibility(lv.isEmpty() ? View.GONE : View.VISIBLE);
            }
        };

        /** The row's title text (the first TextView that is not its value). */
        private static View findTitle(ViewGroup row) {
            Object value = row.getTag();
            for (int i = 0; i < row.getChildCount(); i++) {
                View v = row.getChildAt(i);
                if (v instanceof TextView && v != value) return v;
                if (v instanceof ViewGroup) { View f = findTitle((ViewGroup) v); if (f != null && f != value) return f; }
            }
            return null;
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            if (!Player.listeners.contains(live)) Player.listeners.add(live);
        }

        @Override protected void onDetachedFromWindow() {
            super.onDetachedFromWindow();
            Player.listeners.remove(live);
            Tone.setBypassHold(main, false);
        }

        static String formatBalance(Context c, int b) {
            if (b == 0) return c.getString(R.string.bpa_balance_center);
            return b < 0 ? ("L " + (-b) + "%") : ("R " + b + "%");
        }

        static View pillSectionLabel(Context c, String label) {
            TextView tv = Ui.text(c, label, 12.5f, Ui.semibold, Ui.text2());
            tv.setPadding(Ui.dp(16), Ui.dp(12), Ui.dp(16), Ui.dp(4));
            return tv;
        }

        static View pillSelectorRow(Context c, String[] values, int[] labelRes, String current, boolean enabled, java.util.function.Consumer<String> onPick) {
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(c);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(c);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(Ui.dp(14), Ui.dp(4), Ui.dp(14), Ui.dp(10));
            for (int i = 0; i < values.length; i++) {
                final String val = values[i];
                boolean sel = val.equals(current);
                TextView pill = Ui.text(c, c.getString(labelRes[i]), 13f, sel ? Ui.bold : Ui.medium, sel ? 0xFFFFFFFF : Ui.text());
                pill.setGravity(android.view.Gravity.CENTER);
                pill.setPadding(Ui.dp(13), Ui.dp(8), Ui.dp(13), Ui.dp(8));
                pill.setBackground(Widgets.chipBg(sel ? Ui.ACCENT : Ui.chip()));
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) plp.leftMargin = Ui.dp(8);
                if (enabled) {
                    pill.setOnClickListener(v -> onPick.accept(val));
                    Ui.press(pill, 0.94f);
                } else {
                    pill.setAlpha(0.5f);
                }
                row.addView(pill, plp);
            }
            hs.addView(row);
            return hs;
        }

        static View sampleRateRow(MainActivity m, Runnable onChange) {
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(m);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout row = new LinearLayout(m);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(Ui.dp(14), Ui.dp(4), Ui.dp(14), Ui.dp(10));
            int cur = BitPerfect.targetSampleRate(m);
            for (int i = 0; i < BitPerfect.SAMPLE_RATES.length; i++) {
                final int rate = BitPerfect.SAMPLE_RATES[i];
                boolean sel = rate == cur;
                TextView pill = Ui.text(m, BitPerfect.formatRateLabel(m, rate), 13f, sel ? Ui.bold : Ui.medium, sel ? 0xFFFFFFFF : Ui.text());
                pill.setGravity(android.view.Gravity.CENTER);
                pill.setPadding(Ui.dp(13), Ui.dp(8), Ui.dp(13), Ui.dp(8));
                pill.setBackground(Widgets.chipBg(sel ? Ui.ACCENT : Ui.chip()));
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) plp.leftMargin = Ui.dp(8);
                pill.setOnClickListener(v -> {
                    MainActivity.prefs(m).edit().putInt(BitPerfect.PREF_SAMPLE_RATE, rate).apply();
                    LocalMusic.reopen();
                    if (onChange != null) onChange.run();
                });
                Ui.press(pill, 0.94f);
                row.addView(pill, plp);
            }
            hs.addView(row);
            return hs;
        }

        static void addTuningSlider(Widgets.Group g, MainActivity m, int titleRes, String key, int curPct, boolean interactive, Tone.CurveView curve) {
            View row = g.row(0, 0, m.getString(titleRes), curPct + "%", false, null);
            Widgets.GlassSlider sl = new Widgets.GlassSlider(m, curPct / 100f, 20);
            if (!interactive) {
                row.setAlpha(0.5f);
                sl.setAlpha(0.45f);
                sl.setEnabled(false);
            } else {
                sl.change = v -> {
                    int pct = Math.round(v * 100f);
                    Tone.setParam(m, key, pct);
                    Object tv = row.getTag();
                    if (tv instanceof TextView) ((TextView) tv).setText(pct + "%");
                    if (curve != null) curve.invalidate();
                };
            }
            g.card.addView(sl, Widgets.MW);
        }
    }

    // ---- USB DAC output (songs on the phone only) ----
    static final class BitPerfectDacPage extends Sub {
        BitPerfectDacPage(MainActivity m) { super(m, R.string.bpa_dac_section); }

        @Override void build() {
            MainActivity m = main;
            Widgets.Group dacG = new Widgets.Group(m, m.getString(R.string.bpa_dac_section));
            dacG.row(Icons.DAC, Ui.ACCENT, m.getString(R.string.bpa_dac_specs), BitPerfect.dacProfileSummary(m), false, null);
            toggleRow(dacG, Icons.DEVICE, m.getString(R.string.bp_title), BitPerfect.PREF, false, () -> {
                if (!BitPerfect.enabled(m)) BitPerfect.clear(m);
                LocalMusic.reopen();
                Spotify.MAIN.postDelayed(() -> { if (isAttachedToWindow()) rebuild(); }, 400);
            });
            content.addView(dacG, Widgets.MW);

            Widgets.Group cfgG = new Widgets.Group(m, m.getString(R.string.bpa_output_mode));
            cfgG.card.addView(EqualizerPage.pillSectionLabel(m, m.getString(R.string.bpa_output_mode)), Widgets.MW);
            cfgG.card.addView(EqualizerPage.pillSelectorRow(m, BitPerfect.OUTPUT_MODES, BitPerfect.OUTPUT_MODE_LABELS, BitPerfect.outputMode(m), true, val -> {
                MainActivity.prefs(m).edit().putString(BitPerfect.PREF_OUTPUT_MODE, val).apply();
                LocalMusic.reopen();
                rebuild();
            }), Widgets.MW);
            cfgG.card.addView(EqualizerPage.pillSectionLabel(m, m.getString(R.string.bpa_sample_rate)), Widgets.MW);
            cfgG.card.addView(EqualizerPage.sampleRateRow(m, this::rebuild), Widgets.MW);
            content.addView(cfgG, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.bp_note)));
        }
    }

    // ------------------------------------------------------------------ the 10 bands
    static final class EqPage extends Sub {
        EqPage(MainActivity m) { super(m, R.string.eq_title_bands); }

        @Override void build() {
            MainActivity m = main;
            Widgets.Group g = new Widgets.Group(m, null);
            toggleRow(g, Icons.WAVE, m.getString(R.string.eq_use), Eq.PREF_ON, false, () -> { Eq.apply(m); rebuildSoon(); });
            content.addView(g, Widgets.MW);
            // the ten bands in a card
            Widgets.Group bg = new Widgets.Group(m, m.getString(R.string.eq_bands));
            Eq.Bands bands = new Eq.Bands(m);
            bands.setPadding(0, Ui.dp(8), 0, Ui.dp(8));
            bands.changed = this::rebuildSoon;
            bg.card.addView(bands, Widgets.MW);
            content.addView(bg, Widgets.MW);
            Widgets.Group pg = new Widgets.Group(m, m.getString(R.string.eq_presets));
            int cur = MainActivity.prefs(m).getInt(Eq.PREF_PRESET, 0);
            for (int i = 0; i < Eq.PRESET_NAMES.length; i++) {
                final int idx = i;
                pg.option(m.getString(Eq.PRESET_NAMES[i]), i == cur, v -> {
                    Eq.setPreset(m, idx);
                    if (!Eq.on(m)) Eq.setOn(m, true);
                    rebuild();
                });
            }
            if (cur < 0) pg.option(m.getString(R.string.eq_custom), true, null);
            content.addView(pg, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.eq_note)));
        }

        /** Refresh the preset ticks once a slider or switch has settled (not mid-gesture). */
        private void rebuildSoon() { Spotify.MAIN.postDelayed(() -> { if (isAttachedToWindow()) rebuild(); }, 350); }
    }

    // ------------------------------------------------------------------ lyrics
    static final class LyricsPage extends Sub {
        LyricsPage(MainActivity m) { super(m, R.string.set_lyrics); }

        @Override void build() {
            MainActivity m = main;
            Widgets.Group g = new Widgets.Group(m, null);
            toggleRow(g, Icons.LYRICS, m.getString(R.string.lyrics_online), "lyrics", true, Lyrics::settingsChanged);
            toggleRow(g, Icons.GLOBE, m.getString(R.string.lyrics_ko_trans), Lyrics.PREF_KO_TRANS, true, () -> Lyrics.clearCache(m));
            content.addView(g, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.lyrics_ko_trans_note)));

            // 9.5.31: "Namuwiki first" became a general "ask this provider first"
            Widgets.Group prg = new Widgets.Group(m, m.getString(R.string.lyrics_priority));
            String prio = Lyrics.priority(m);
            prg.row(Icons.STAR, Ui.ACCENT, m.getString(R.string.lyrics_priority),
                    Lyrics.PRIORITY_AUTO.equals(prio) ? m.getString(R.string.lyrics_priority_auto) : Lyrics.providerName(prio), true, v -> pickPriority());
            content.addView(prg, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.lyrics_priority_note)));

            Widgets.Group pg = new Widgets.Group(m, m.getString(R.string.lyrics_providers));
            for (int i = 0; i < Lyrics.PROVIDER_IDS.length; i++) {
                String id = Lyrics.PROVIDER_IDS[i];
                String label = Lyrics.PROVIDER_NAMES[i];
                boolean def = Lyrics.isProviderEnabled(m, id);   // Namuwiki: off unless it was on in 9.5.30
                toggleRow(pg, Lyrics.SRC_NAMU.equals(id) ? Icons.LINK : Icons.NOTE, label, Lyrics.providerPrefKey(id), def, () -> { Lyrics.clearCache(m); rebuild(); });
            }
            pg.row(Icons.LINK, Ui.ACCENT, m.getString(R.string.mxm_key),
                    Lyrics.musixmatchKeySet(m) ? m.getString(R.string.key_set) : m.getString(R.string.not_set), true,
                    v -> editSecret(m.getString(R.string.mxm_key), m.getString(R.string.mxm_key_help), Lyrics.PREF_MXM_KEY));
            content.addView(pg, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.mxm_key_note)));
            content.addView(Widgets.caption(m, m.getString(R.string.lyrics_namuwiki_note)));

            // whole-song LLM lyrics translation (DeepSeek V4.1-Flash primary + Groq Qwen 3.8 27B / GPT-OSS fallback + SQLite cache)
            Widgets.Group mg = new Widgets.Group(m, m.getString(R.string.mt_group));
            String dsSub = LyricsTranslate.hasDeepSeekKey(m) ? m.getString(R.string.key_set) : m.getString(R.string.not_set);
            mg.row(Icons.LINK, Ui.ACCENT, m.getString(R.string.mt_deepseek_key), dsSub, true,
                    v -> editDeepSeekKey());
            String gqSub = LyricsTranslate.hasGroqKey(m) ? m.getString(R.string.key_set) : m.getString(R.string.not_set);
            mg.row(Icons.LINK, Ui.ACCENT, m.getString(R.string.mt_groq_key), gqSub, true,
                    v -> editGroqKey());
            int cachedSongs = LyricsTranslateDb.count(m);
            String cacheLabel = cachedSongs > 0 ? m.getString(R.string.mt_cache_count, cachedSongs) : m.getString(R.string.mt_cache_empty);
            mg.row(Icons.STORAGE, Ui.ACCENT, m.getString(R.string.mt_cache), cacheLabel, cachedSongs > 0, v -> {
                if (LyricsTranslateDb.count(m) <= 0) return;
                clearTranslationCacheDialog();
            });
            content.addView(mg, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.mt_note)));

            Widgets.Group cg = new Widgets.Group(m, null);
            cg.row(Icons.CLOSE, Ui.ACCENT, m.getString(R.string.lyrics_clear_cache), null, false, v -> {
                Lyrics.clearCache(m);
                Toast.makeText(m, R.string.cleared, Toast.LENGTH_SHORT).show();
            });
            content.addView(cg, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.lyrics_note)));
        }

        private String keyState(String key) {
            return SecureVault.has(MainActivity.prefs(main), key) ? main.getString(R.string.key_set) : main.getString(R.string.not_set);
        }

        private void pickPriority() {
            MainActivity m = main;
            List<String> ids = new ArrayList<>(), names = new ArrayList<>();
            ids.add(Lyrics.PRIORITY_AUTO); names.add(m.getString(R.string.lyrics_priority_auto));
            for (int i = 0; i < Lyrics.PROVIDER_IDS.length; i++) {
                if (!Lyrics.isProviderEnabled(m, Lyrics.PROVIDER_IDS[i])) continue;   // only providers that are switched on
                ids.add(Lyrics.PROVIDER_IDS[i]); names.add(Lyrics.PROVIDER_NAMES[i]);
            }
            int cur = Math.max(0, ids.indexOf(Lyrics.priority(m)));
            new AlertDialog.Builder(m)
                    .setTitle(R.string.lyrics_priority)
                    .setSingleChoiceItems(names.toArray(new String[0]), cur, (d, w) -> {
                        MainActivity.prefs(m).edit().putString(Lyrics.PREF_PRIORITY, ids.get(w)).apply();
                        d.dismiss();
                        Lyrics.clearCache(m);
                        rebuild();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        }

        private void editDeepSeekKey() {
            MainActivity m = main;
            EditText e = new EditText(m);
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setHint(LyricsTranslate.hasDeepSeekKey(m) ? m.getString(R.string.key_set) : "sk-...");
            LinearLayout box = new LinearLayout(m);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(Ui.dp(22), Ui.dp(8), Ui.dp(22), 0);
            box.addView(e);
            TextView link = new TextView(m);
            link.setText(R.string.mt_deepseek_get_key);
            link.setTextColor(Ui.ACCENT);
            link.setTextSize(13f);
            link.setPadding(0, Ui.dp(10), 0, Ui.dp(4));
            link.setOnClickListener(v -> {
                try { m.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(LyricsTranslate.DEEPSEEK_KEYS_URL))); } catch (Throwable ignored) {}
            });
            box.addView(link);
            new AlertDialog.Builder(m)
                    .setTitle(R.string.mt_deepseek_key)
                    .setMessage(R.string.mt_key_help_deepseek)
                    .setView(box)
                    .setPositiveButton(R.string.save, (d, w) -> {
                        String v = e.getText().toString().trim();
                        if (v.isEmpty()) return;
                        LyricsTranslate.saveDeepSeekKey(m, v);
                        rebuild();
                    })
                    .setNeutralButton(R.string.key_remove, (d, w) -> {
                        LyricsTranslate.removeDeepSeekKey(m);
                        rebuild();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        }

        private void editGroqKey() {
            MainActivity m = main;
            EditText e = new EditText(m);
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setHint(LyricsTranslate.hasGroqKey(m) ? m.getString(R.string.key_set) : "gsk_...");
            LinearLayout box = new LinearLayout(m);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setPadding(Ui.dp(22), Ui.dp(8), Ui.dp(22), 0);
            box.addView(e);
            TextView link = new TextView(m);
            link.setText(R.string.mt_groq_get_key);
            link.setTextColor(Ui.ACCENT);
            link.setTextSize(13f);
            link.setPadding(0, Ui.dp(10), 0, Ui.dp(4));
            link.setOnClickListener(v -> {
                try { m.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(LyricsTranslate.GROQ_KEYS_URL))); } catch (Throwable ignored) {}
            });
            box.addView(link);
            new AlertDialog.Builder(m)
                    .setTitle(R.string.mt_groq_key)
                    .setMessage(R.string.mt_key_help_groq)
                    .setView(box)
                    .setPositiveButton(R.string.save, (d, w) -> {
                        String v = e.getText().toString().trim();
                        if (v.isEmpty()) return;
                        LyricsTranslate.saveGroqKey(m, v);
                        rebuild();
                    })
                    .setNeutralButton(R.string.key_remove, (d, w) -> {
                        LyricsTranslate.removeGroqKey(m);
                        rebuild();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        }

        private void clearTranslationCacheDialog() {
            MainActivity m = main;
            new AlertDialog.Builder(m)
                    .setTitle(R.string.mt_cache)
                    .setMessage(R.string.mt_cache_clear_msg)
                    .setPositiveButton(R.string.mt_cache_clear, (d, w) -> {
                        Lyrics.clearTranslationCache(m);
                        Toast.makeText(m, R.string.cleared, Toast.LENGTH_SHORT).show();
                        rebuild();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        }

        /** API keys are stored encrypted (SecureVault) and never shown back in full. */
        private void editSecret(String title, String help, String key) {
            MainActivity m = main;
            EditText e = new EditText(m);
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            e.setHint(SecureVault.has(MainActivity.prefs(m), key) ? m.getString(R.string.key_set) : "");
            FrameLayout f = new FrameLayout(m);
            f.setPadding(Ui.dp(22), Ui.dp(8), Ui.dp(22), 0);
            f.addView(e);
            new AlertDialog.Builder(m)
                    .setTitle(title)
                    .setMessage(help)
                    .setView(f)
                    .setPositiveButton(R.string.save, (d, w) -> {
                        String v = e.getText().toString().trim();
                        if (v.isEmpty()) return;
                        SecureVault.put(MainActivity.prefs(m), key, v);
                        Lyrics.clearCache(m);
                        rebuild();
                    })
                    .setNeutralButton(R.string.key_remove, (d, w) -> {
                        SecureVault.remove(MainActivity.prefs(m), key);
                        Lyrics.clearCache(m);
                        rebuild();
                    })
                    .setNegativeButton(R.string.cancel, null)
                    .show();
        }
    }

    // ------------------------------------------------------------------ storage
    static final class StoragePage extends Sub {
        StoragePage(MainActivity m) { super(m, R.string.set_storage); }

        @Override void build() {
            MainActivity m = main;
            Widgets.Group g = new Widgets.Group(m, m.getString(R.string.image_cache));
            View r = g.row(Icons.STORAGE, Ui.ACCENT, m.getString(R.string.cache_size), size(Img.dir), false, null);
            g.row(Icons.CLOSE, Ui.ACCENT, m.getString(R.string.clear_cache), null, false, v -> {
                File[] fs = Img.dir.listFiles();
                if (fs != null) for (File f : fs) f.delete();
                Object tv = r.getTag();
                if (tv instanceof TextView) ((TextView) tv).setText(size(Img.dir));
                Toast.makeText(m, R.string.cleared, Toast.LENGTH_SHORT).show();
            });
            content.addView(g, Widgets.MW);
        }

        static String size(File dir) {
            long n = 0;
            File[] fs = dir == null ? null : dir.listFiles();
            if (fs != null) for (File f : fs) n += f.length();
            return n < 1024 * 1024 ? (n / 1024) + " KB" : String.format(java.util.Locale.US, "%.1f MB", n / 1048576.0);
        }
    }

    // ------------------------------------------------------------------ about
    static final class AboutPage extends Sub {
        AboutPage(MainActivity m) { super(m, R.string.set_about); }

        @Override void build() {
            MainActivity m = main;
            Widgets.Group g = new Widgets.Group(m, null);
            g.row(Icons.INFO, Ui.ACCENT, m.getString(R.string.version), MainActivity.VERSION, false, null);
            g.row(Icons.NOTE, Ui.ACCENT, m.getString(R.string.music_service), "Spotify · YouTube Music · " + m.getString(R.string.source_local), false, null);
            g.row(Icons.LYRICS, Ui.ACCENT, m.getString(R.string.lyrics_source), "LRCLIB · Bugs · NetEase · QQ · Kugou · SimpMusic · lyrics.ovh", false, null);
            content.addView(g, Widgets.MW);
            Widgets.Group src = new Widgets.Group(m, null);
            toggleRow(src, Icons.SPOTIFY, m.getString(R.string.ytm_only), "ytm_only", true, m::reloadAll);
            content.addView(src, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.ytm_only_note)));
            Widgets.Group dg = new Widgets.Group(m, m.getString(R.string.diag_group));
            toggleRow(dg, Icons.CLOCK, m.getString(R.string.frame_meter), FrameStats.PREF, false, () -> FrameStats.sync(m));
            dg.row(Icons.INFO, Ui.ACCENT, m.getString(R.string.frame_report), null, true, v -> Diagnostics.showFrames(m));
            dg.row(Icons.NOTE, Ui.ACCENT, m.getString(R.string.playback_log), null, true, v -> Diagnostics.showPlaybackLog(m));
            dg.row(Icons.DOWNLOAD, Ui.ACCENT, m.getString(R.string.diag_export), null, true, v -> Diagnostics.export(m));
            content.addView(dg, Widgets.MW);
            content.addView(Widgets.caption(m, m.getString(R.string.frame_meter_note)));
            content.addView(Widgets.caption(m, m.getString(R.string.diag_export_note)));
            TextView t = (TextView) Widgets.caption(m, m.getString(R.string.about_note));
            content.addView(t);
        }
    }
}

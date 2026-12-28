package com.oneuibook.prism;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Identify title cards before interpreting an artist prefix as a part label. */
final class LyricHeader {
    private static final Pattern TAG = Pattern.compile("(?im)^\\s*\\[(ar|ti):([^\\]\\r\\n]+)\\]");
    private static final Pattern SEPARATOR = Pattern.compile("[-‐‑‒–—―－﹣~～|｜/／:：·•]+");
    private static final Pattern ANNOTATION = Pattern.compile("[（(【\\[].*?[）)】\\]]");
    private static final Pattern HAN_NAME = Pattern.compile("[一-鿿]{2,5}");
    private static final Pattern PROPERTY = Pattern.compile("(?i)^(?:歌名|歌曲名?|曲名|标题|標題|艺人|藝人|演唱者|歌唱者|唱|ti|ar)\\s*[:：∶]\\s*\\S");
    private final Set<String> titles = new HashSet<>(), singers = new HashSet<>();
    private final boolean chineseProvider;

    LyricHeader(String title, String artist, String source) {
        String key = Lyrics.sourceKey(source);
        chineseProvider = "qq_music".equals(key) || Lyrics.SRC_NETEASE.equals(key) || Lyrics.SRC_KUGOU.equals(key);
        addTitle(title);
        addArtist(artist);
    }

    void addTags(String lyrics) {
        Matcher tag = TAG.matcher(lyrics);
        while (tag.find()) {
            if ("ar".equalsIgnoreCase(tag.group(1))) addArtist(tag.group(2));
            else addTitle(tag.group(2));
        }
    }

    void addTitle(String title) {
        if (title == null) return;
        titles.add(Lyrics.norm(Lyrics.cleanTitle(title)));
        titles.add(base(title));
        titles.remove("");
    }

    void addArtist(String artist) {
        if (artist == null) return;
        singers.add(Lyrics.norm(artist));
        for (String a : YouTubeMusic.splitArtists(artist)) singers.add(Lyrics.norm(a));
        singers.remove("");
    }

    private static String base(String s) {
        return Lyrics.norm(ANNOTATION.matcher(s).replaceAll(""));
    }

    private boolean title(String s) {
        return titles.contains(Lyrics.norm(s)) || titles.contains(base(s));
    }

    private boolean singer(String s) {
        return singers.contains(Lyrics.norm(s)) || singers.contains(base(s));
    }

    private boolean card(String s, boolean early) {
        if (PROPERTY.matcher(s).find()) return true;
        String compact = Lyrics.norm(s);
        for (String name : titles) for (String who : singers) {
            if (compact.equals(name + who) || compact.equals(who + name)) return true;
        }
        // Older cache entries retain the player spelling only. Some cards just put
        // the localized name in parentheses or after a space, with no dash.
        if (early && chineseProvider) {
            for (String name : titles) {
                if (name.length() < 2 || HAN_NAME.matcher(name).matches()) continue;
                if (compact.startsWith(name) && HAN_NAME.matcher(compact.substring(name.length())).matches()
                        && (s.contains("(") || s.contains("（") || s.matches(".*\\s[一-鿿]{2,5}$"))) return true;
                if (compact.endsWith(name) && HAN_NAME.matcher(compact.substring(0, compact.length() - name.length())).matches()
                        && s.matches("^[一-鿿]{2,5}\\s.*")) return true;
            }
        }
        Matcher sep = SEPARATOR.matcher(s);
        while (sep.find()) {
            String left = s.substring(0, sep.start()).trim(), right = s.substring(sep.end()).trim();
            if (left.isEmpty() || right.isEmpty()) continue;
            boolean spaced = chineseProvider && sep.start() > left.length() && s.length() - sep.end() > right.length();
            if (title(left) && (singer(right) || early && (spaced || HAN_NAME.matcher(base(right)).matches()))) return true;
            if (title(right) && (singer(left) || early && (spaced || HAN_NAME.matcher(base(left)).matches()))) return true;
        }
        return false;
    }

    /** A bare Han name on its own is not evidence. Require the adjacent title and a tight opening pair. */
    int rows(List<Lyrics.Line> lines, int i) {
        Lyrics.Line l = lines.get(i);
        String s = l.text.trim();
        boolean early = l.time < 8000L;
        if (s.length() > 300) return 0;
        if (card(s, early)) return 1;
        if (!early || i + 1 >= lines.size()) return 0;
        Lyrics.Line next = lines.get(i + 1);
        if (next.time - l.time > 2000L) return 0;
        String t = next.text.trim();
        String who = title(s) ? t : title(t) ? s : null;
        if (who == null || who.isEmpty()) return 0;
        if (singer(who)) return 2;
        if (chineseProvider && l.time <= 1500L && HAN_NAME.matcher(base(who)).matches()) {
            for (int j = i + 2; j < Math.min(lines.size(), i + 6); j++) {
                if (Lyrics.hasHangul(lines.get(j).text)) return 2;
            }
        }
        return 0;
    }
}
